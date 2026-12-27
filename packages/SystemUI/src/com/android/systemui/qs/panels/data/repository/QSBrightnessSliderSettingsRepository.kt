/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.panels.data.repository

import android.content.ContentResolver
import android.database.ContentObserver
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.qs.panels.shared.model.BrightnessSliderPosition
import com.android.systemui.qs.panels.shared.model.BrightnessSliderVisibility
import com.android.systemui.user.data.repository.UserRepository
import com.android.systemui.utils.coroutines.flow.conflatedCallbackFlow
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import lineageos.providers.LineageSettings

/** User settings for the brightness slider in Quick Settings, for the currently selected user. */
interface QSBrightnessSliderSettingsRepository {
    val visibility: Flow<BrightnessSliderVisibility>
    val position: Flow<BrightnessSliderPosition>

    /** Whether the sliders have a switch for automatic brightness. */
    val hasAutoSwitch: Flow<Boolean>
}

@SysUISingleton
class QSBrightnessSliderSettingsRepositoryImpl
@Inject
constructor(
    private val contentResolver: ContentResolver,
    private val userRepository: UserRepository,
    @Background private val backgroundDispatcher: CoroutineDispatcher,
) : QSBrightnessSliderSettingsRepository {

    override val visibility: Flow<BrightnessSliderVisibility> =
        secureIntSetting(LineageSettings.Secure.QS_SHOW_BRIGHTNESS_SLIDER, SHOW_SLIDER_QS)
            .map {
                when (it) {
                    SHOW_SLIDER_HIDDEN -> BrightnessSliderVisibility.HIDDEN
                    SHOW_SLIDER_QS_AND_QQS -> BrightnessSliderVisibility.QS_AND_QQS
                    else -> BrightnessSliderVisibility.QS_ONLY
                }
            }
            .distinctUntilChanged()

    override val position: Flow<BrightnessSliderPosition> =
        secureIntSetting(LineageSettings.Secure.QS_BRIGHTNESS_SLIDER_POSITION, POSITION_TOP)
            .map {
                if (it == POSITION_TOP) {
                    BrightnessSliderPosition.TOP
                } else {
                    BrightnessSliderPosition.BOTTOM
                }
            }
            .distinctUntilChanged()

    override val hasAutoSwitch: Flow<Boolean> =
        secureIntSetting(LineageSettings.Secure.QS_SHOW_AUTO_BRIGHTNESS, 1).map { it != 0 }

    private fun secureIntSetting(name: String, defaultValue: Int): Flow<Int> =
        userRepository.selectedUserInfo
            .flatMapLatest { userInfo ->
                secureSettingChanges(name, userInfo.id).map {
                    LineageSettings.Secure.getIntForUser(
                        contentResolver,
                        name,
                        defaultValue,
                        userInfo.id,
                    )
                }
            }
            .distinctUntilChanged()
            .flowOn(backgroundDispatcher)

    private fun secureSettingChanges(name: String, userId: Int): Flow<Unit> =
        conflatedCallbackFlow {
            val observer =
                object : ContentObserver(null) {
                    override fun onChange(selfChange: Boolean) {
                        trySend(Unit)
                    }
                }
            contentResolver.registerContentObserver(
                LineageSettings.Secure.getUriFor(name),
                /* notifyForDescendants = */ false,
                observer,
                userId,
            )
            // Read the first value only now, so that no change is lost.
            trySend(Unit)
            awaitClose { contentResolver.unregisterContentObserver(observer) }
        }

    private companion object {
        const val SHOW_SLIDER_HIDDEN = 0
        const val SHOW_SLIDER_QS = 1
        const val SHOW_SLIDER_QS_AND_QQS = 2
        const val POSITION_TOP = 0
    }
}
