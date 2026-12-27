// SPDX-License-Identifier: Apache-2.0

package com.android.systemui.qs.panels.data.repository

import android.content.ContentResolver
import android.provider.Settings
import android.view.Display
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.display.data.repository.DisplayTypeRepository
import com.android.systemui.qs.panels.shared.model.ModularQsStyle
import com.android.systemui.qs.panels.shared.model.QsSliderMode
import com.android.systemui.qs.panels.shared.model.QsSliderSettings
import com.android.systemui.qs.panels.shared.model.QsSliderShape
import com.android.systemui.qs.panels.shared.model.qsSliderDefaults
import com.android.systemui.shade.ShadeDisplayAware
import com.android.systemui.user.data.repository.UserRepository
import com.android.systemui.util.settings.SecureSettings
import com.android.systemui.util.settings.SettingsProxyExt.observerFlow
import com.android.systemui.util.settings.SystemSettings
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext
import lineageos.providers.LineageSettings

/** All settings of the sliders in Quick Settings, for the current user. */
@OptIn(ExperimentalCoroutinesApi::class)
@SysUISingleton
class QsSliderSettingsRepository
@Inject
constructor(
    private val contentResolver: ContentResolver,
    private val systemSettings: SystemSettings,
    private val secureSettings: SecureSettings,
    private val userRepository: UserRepository,
    brightnessSettings: QSBrightnessSliderSettingsRepository,
    @ShadeDisplayAware displayTypeRepository: DisplayTypeRepository,
    @Application scope: CoroutineScope,
    @Background private val backgroundDispatcher: CoroutineDispatcher,
) {
    /** Changes after each write of defaults, which can come before the settings are observed. */
    private val defaultsApplied = MutableStateFlow(0)

    val settings: StateFlow<QsSliderSettings> =
        combine(
                systemInts(),
                brightnessSettings.visibility,
                brightnessSettings.position,
                brightnessSettings.hasAutoSwitch,
                displayTypeRepository.displayType,
            ) { (mode, shape, haptics, ringer), visibility, position, autoSwitch, displayType ->
                QsSliderSettings(
                    visibility = visibility,
                    mode = QsSliderMode.fromSetting(mode),
                    shape = QsSliderShape.entries.getOrElse(shape) { QsSliderShape.STYLE },
                    position = position,
                    haptics = haptics != 0,
                    autoSwitch = autoSwitch,
                    ringer = ringer != 0,
                    // The shade can be on a display that has no brightness to set.
                    hasBrightness = displayType == Display.TYPE_INTERNAL,
                )
            }
            .stateIn(scope, SharingStarted.Eagerly, QsSliderSettings())

    private fun systemInts(): Flow<List<Int>> =
        userRepository.selectedUserInfo
            .map { it.id }
            .distinctUntilChanged()
            .flatMapLatest { userId ->
                merge(
                        defaultsApplied,
                        systemSettings.observerFlow(userId, *DEFAULTS.keys.toTypedArray()),
                    )
                    .map {
                        DEFAULTS.map { (key, default) ->
                            systemSettings.getIntForUser(key, default, userId)
                        }
                    }
            }
            .flowOn(backgroundDispatcher)

    /** Gives the settings the defaults of each panel style that the current user changes to. */
    suspend fun followPanelStyle() {
        userRepository.selectedUserInfo
            .map { it.id }
            .distinctUntilChanged()
            .flatMapLatest { userId ->
                systemSettings
                    .observerFlow(userId, Settings.System.QS_PANEL_STYLE)
                    .onStart { emit(Unit) }
                    .map { userId }
            }
            .collect { userId -> withContext(backgroundDispatcher) { applyDefaults(userId) } }
    }

    private fun applyDefaults(userId: Int) {
        val panelStyle = systemSettings.getIntForUser(Settings.System.QS_PANEL_STYLE, 0, userId)
        val lastStyle = secureSettings.getIntForUser(DEFAULTS_STYLE, NO_STYLE, userId)
        if (panelStyle == lastStyle) return
        val style = ModularQsStyle.fromSetting(panelStyle)
        // The AOSP panel always followed the settings, so there they are the choice of the user.
        if (lastStyle != NO_STYLE || style != null) {
            val defaults = qsSliderDefaults(style)
            val stored =
                listOf(
                    putLineage(
                        LineageSettings.Secure.QS_SHOW_BRIGHTNESS_SLIDER,
                        defaults.visibility.ordinal,
                        userId,
                    ),
                    putLineage(
                        LineageSettings.Secure.QS_BRIGHTNESS_SLIDER_POSITION,
                        defaults.position.ordinal,
                        userId,
                    ),
                    systemSettings.putIntForUser(
                        Settings.System.QS_SHOW_VOLUME_SLIDER,
                        defaults.mode.settingValue,
                        userId,
                    ),
                    systemSettings.putIntForUser(
                        Settings.System.QS_BRIGHTNESS_SLIDER_SHAPE,
                        defaults.shape.ordinal,
                        userId,
                    ),
                )
            // Try again the next time.
            if (false in stored) return
        }
        secureSettings.putIntForUser(DEFAULTS_STYLE, panelStyle, userId)
        defaultsApplied.value++
    }

    private fun putLineage(name: String, value: Int, userId: Int): Boolean =
        LineageSettings.Secure.putIntForUser(contentResolver, name, value, userId)

    private companion object {
        /** The panel style that the settings last got the defaults of. */
        const val DEFAULTS_STYLE = "qs_slider_defaults_style"
        const val NO_STYLE = -1

        /** In the order that the values are read in. */
        val DEFAULTS =
            linkedMapOf(
                Settings.System.QS_SHOW_VOLUME_SLIDER to 0,
                Settings.System.QS_BRIGHTNESS_SLIDER_SHAPE to 0,
                Settings.System.QS_BRIGHTNESS_SLIDER_HAPTIC to 1,
                Settings.System.QS_SHOW_RINGER_MODE to 1,
            )
    }
}
