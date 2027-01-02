/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.notification.stack.domain.interactor

import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.keyguard.domain.interactor.KeyguardInteractor
import com.android.systemui.notifications.data.model.ActiveBundleModel
import com.android.systemui.notifications.data.model.ActiveNotificationGroupModel
import com.android.systemui.notifications.data.model.ActiveNotificationModel
import com.android.systemui.notifications.data.model.ActivePipelineEntryModel
import com.android.systemui.notifications.data.model.CallType
import com.android.systemui.notifications.data.repository.ActiveNotificationListRepository
import com.android.systemui.notifications.data.repository.ActiveNotificationsStore
import com.android.systemui.notifications.data.repository.get
import com.android.systemui.scene.domain.interactor.LegacySceneInteractor
import com.android.systemui.scene.shared.flag.SceneContainerFlag
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.shared.settings.data.repository.SecureSettingsRepository
import com.android.systemui.statusbar.notification.domain.interactor.HeadsUpNotificationInteractor
import com.android.systemui.statusbar.notification.stack.shared.model.LockscreenNotificationLayout
import dagger.Lazy
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn

/**
 * Whether the lock screen shows its notifications as cards, or as icons or a number that open the
 * cards. Icons and the number need the scene container, without it there are always cards.
 */
@SysUISingleton
class LockscreenNotificationLayoutInteractor
@Inject
constructor(
    @Application scope: CoroutineScope,
    settingsRepository: SecureSettingsRepository,
    private val activeNotificationsRepository: ActiveNotificationListRepository,
    headsUpNotificationInteractor: HeadsUpNotificationInteractor,
    keyguardInteractor: KeyguardInteractor,
    // While the scene container is off, creating this too early results in a crash.
    sceneInteractor: Lazy<LegacySceneInteractor>,
) {
    val layout: StateFlow<LockscreenNotificationLayout> =
        settingsRepository
            .intSetting(
                LockscreenNotificationLayout.SETTING,
                LockscreenNotificationLayout.CARDS.value,
            )
            .map { value ->
                LockscreenNotificationLayout.of(value).takeIf {
                    SceneContainerFlag.isEnabled || !it.isSummary
                } ?: LockscreenNotificationLayout.CARDS
            }
            .stateIn(scope, SharingStarted.Eagerly, LockscreenNotificationLayout.CARDS)

    private val isExpanded = MutableStateFlow(false)

    /** Whether the icons or the number are there instead of the cards. */
    val isCollapsed: StateFlow<Boolean> =
        combine(layout, isExpanded) { layout, isExpanded -> layout.isSummary && !isExpanded }
            .stateIn(scope, SharingStarted.Eagerly, false)

    private val headsUpKeys: Flow<Set<String>> =
        if (SceneContainerFlag.isEnabled) {
            headsUpNotificationInteractor.activeHeadsUpRowKeys.map { rows ->
                rows.map { headsUpNotificationInteractor.notificationKey(it) }.toSet()
            }
        } else {
            flowOf(emptySet())
        }

    /**
     * The notifications that are a card also while the others are not: heads-ups, calls and live
     * updates. The stack can only show its first ones, so it has those above them too.
     */
    val keptCards: StateFlow<List<String>> =
        combine(activeNotificationsRepository.activeNotifications, headsUpKeys, ::findKeptCards)
            .stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** Whether there are notifications, and room has to be made for their cards. */
    val areCardsPresent: Flow<Boolean> =
        combine(
                activeNotificationsRepository.activeNotifications,
                isCollapsed,
                keptCards,
                ::needsCards,
            )
            .distinctUntilChanged()

    /** The same as [areCardsPresent], but without flows, for a first value. */
    val areCardsPresentValue: Boolean
        get() =
            needsCards(
                activeNotificationsRepository.activeNotifications.value,
                isCollapsed.value,
                keptCards.value,
            )

    init {
        if (SceneContainerFlag.isEnabled) {
            combine(keyguardInteractor.isDozing, sceneInteractor.get().currentScene) {
                    isDozing,
                    scene ->
                    isDozing || scene != Scenes.Lockscreen
                }
                .filter { it }
                .onEach { collapse() }
                .launchIn(scope)
            // A tap next to the cards
            keyguardInteractor.lastRootViewTapPosition
                .drop(1)
                .onEach { collapse() }
                .launchIn(scope)
        }
    }

    /** Shows the cards until the lock screen is left, or there is a tap next to them. */
    fun expand() {
        isExpanded.value = true
    }

    fun collapse() {
        isExpanded.value = false
    }

    private fun needsCards(
        store: ActiveNotificationsStore,
        isCollapsed: Boolean,
        keptCards: List<String>,
    ): Boolean = store.renderList.isNotEmpty() && (!isCollapsed || keptCards.isNotEmpty())

    private fun findKeptCards(
        store: ActiveNotificationsStore,
        headsUpKeys: Set<String>,
    ): List<String> {
        val entries = store.renderList.mapNotNull { store[it] }
        val last = entries.indexOfLast { entry -> entry.notifications.any { it.stays(headsUpKeys) } }
        return entries.take(last + 1).map { it.representativeKey }
    }

    private val ActivePipelineEntryModel.notifications: List<ActiveNotificationModel>
        get() =
            when (this) {
                is ActiveNotificationModel -> listOf(this)
                is ActiveNotificationGroupModel -> children + summary
                is ActiveBundleModel -> emptyList()
            }

    /** The key that the icon of the entry has, see ActiveNotificationIconModel. */
    private val ActivePipelineEntryModel.representativeKey: String
        get() =
            when (this) {
                is ActiveNotificationModel -> key
                is ActiveNotificationGroupModel -> summary.key
                is ActiveBundleModel -> key
            }

    private fun ActiveNotificationModel.stays(headsUpKeys: Set<String>): Boolean =
        key in headsUpKeys || callType != CallType.None || promotedContent != null
}
