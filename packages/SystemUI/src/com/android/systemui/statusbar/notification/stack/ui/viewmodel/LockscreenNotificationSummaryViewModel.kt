/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.notification.stack.ui.viewmodel

import android.annotation.SuppressLint
import android.content.res.Resources
import com.android.systemui.axdynamicbar.domain.AxDynamicBarSettings
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.keyguard.domain.interactor.KeyguardInteractor
import com.android.systemui.res.R
import com.android.systemui.shade.ShadeDisplayAware
import com.android.systemui.statusbar.notification.icon.domain.interactor.ActiveNotificationIconModel
import com.android.systemui.statusbar.notification.icon.domain.interactor.AlwaysOnDisplayNotificationIconsInteractor
import com.android.systemui.statusbar.notification.icon.domain.interactor.NotificationIconsInteractor
import com.android.systemui.statusbar.notification.icon.ui.viewmodel.NotificationIconsViewData
import com.android.systemui.statusbar.notification.icon.ui.viewmodel.toIconInfo
import com.android.systemui.statusbar.notification.stack.domain.interactor.LockscreenNotificationLayoutInteractor
import com.android.systemui.statusbar.notification.stack.shared.model.LockscreenNotificationLayout
import javax.inject.Inject
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

/** The icons or the number that stand for the notifications, on the lock screen and the AOD. */
@SuppressLint("FlowExposedFromViewModel") // The icons are bound to a View
@SysUISingleton
@OptIn(ExperimentalCoroutinesApi::class)
class LockscreenNotificationSummaryViewModel
@Inject
constructor(
    @Background bgContext: CoroutineContext,
    private val layoutInteractor: LockscreenNotificationLayoutInteractor,
    iconsInteractor: NotificationIconsInteractor,
    aodIconsInteractor: AlwaysOnDisplayNotificationIconsInteractor,
    keyguardInteractor: KeyguardInteractor,
    dynamicBarSettings: AxDynamicBarSettings,
    @ShadeDisplayAware resources: Resources,
) {
    private val maxIcons = resources.getInteger(R.integer.max_notif_icons_on_lockscreen)

    private enum class Source {
        NONE,
        LOCK_SCREEN,
        ALWAYS_ON,
    }

    private val source: Flow<Source> =
        combine(
                layoutInteractor.isCollapsed,
                keyguardInteractor.isDozing,
                dynamicBarSettings.isKeyguardCardOpen,
            ) { isCollapsed, isDozing, isDynamicBarOpen ->
                when {
                    !isCollapsed || isDynamicBarOpen -> Source.NONE
                    isDozing -> Source.ALWAYS_ON
                    else -> Source.LOCK_SCREEN
                }
            }
            .distinctUntilChanged()

    /** What is not there as a card. The always-on display has no cards, and its own rules. */
    private val notifications: Flow<List<ActiveNotificationIconModel>> =
        source
            .flatMapLatest { source ->
                when (source) {
                    Source.NONE -> flowOf(emptyList())
                    Source.ALWAYS_ON -> aodIconsInteractor.aodNotifs.map { it.toList() }
                    Source.LOCK_SCREEN ->
                        combine(
                            iconsInteractor.filteredNotifSet(showDismissed = false),
                            layoutInteractor.keptCards,
                        ) { notifications, keptCards ->
                            notifications.filter { it.notifKey !in keptCards }
                        }
                }
            }
            .flowOn(bgContext)

    val layout: StateFlow<LockscreenNotificationLayout> = layoutInteractor.layout

    /** How many notifications there are, 0 while their cards are open. */
    val count: Flow<Int> = notifications.map { it.size }.distinctUntilChanged()

    val icons: Flow<NotificationIconsViewData> =
        notifications
            .map { entries ->
                NotificationIconsViewData(
                    visibleIcons = entries.mapNotNull { it.toIconInfo(it.aodIcon) },
                    iconLimit = maxIcons,
                )
            }
            .distinctUntilChanged()

    val isDozing: StateFlow<Boolean> = keyguardInteractor.isDozing

    fun onClick() {
        layoutInteractor.expand()
    }
}
