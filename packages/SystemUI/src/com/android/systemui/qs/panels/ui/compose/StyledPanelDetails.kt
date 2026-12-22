/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.panels.ui.compose

import android.app.UiModeManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.display.ColorDisplayManager
import android.hardware.display.NightDisplayListener
import android.os.PowerManager
import android.os.UserHandle
import android.provider.Settings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.android.compose.PlatformButton
import com.android.compose.dialog.AlertDialogContent
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.res.R
import com.android.systemui.shade.domain.interactor.ShadeDialogContextInteractor
import com.android.systemui.statusbar.phone.SystemUIDialog
import com.android.systemui.statusbar.phone.SystemUIDialogFactory
import com.android.systemui.statusbar.phone.create
import com.android.systemui.volume.domain.interactor.VolumePanelNavigationInteractor
import com.android.systemui.volume.ui.navigation.VolumeNavigator
import javax.inject.Inject

/** What a long press on the sliders of the modular panel opens. */
class StyledPanelDetails(val onBrightness: () -> Unit, val onVolume: () -> Unit)

internal val LocalStyledPanelDetails = staticCompositionLocalOf<StyledPanelDetails?> { null }

/** Shows the dialogs of [StyledPanelDetails], one at a time. */
@SysUISingleton
class StyledPanelDetailsController
@Inject
constructor(
    private val dialogFactory: SystemUIDialogFactory,
    private val shadeDialogContextInteractor: ShadeDialogContextInteractor,
    private val volumeNavigator: VolumeNavigator,
    private val volumePanelNavigationInteractor: VolumePanelNavigationInteractor,
) {
    private var current: SystemUIDialog? = null

    fun showBrightness() = show { dialog ->
        AlertDialogContent(
            title = { Text(stringResource(R.string.quick_settings_brightness_dialog_title)) },
            content = { BrightnessDetails() },
            positiveButton = {
                PlatformButton(onClick = { dialog.dismiss() }) {
                    Text(stringResource(R.string.quick_settings_done))
                }
            },
        )
    }

    fun showVolume() {
        volumeNavigator.openVolumePanel(volumePanelNavigationInteractor.getVolumePanelRoute())
    }

    fun show(content: @Composable (SystemUIDialog) -> Unit) {
        current?.dismiss()
        val dialog =
            dialogFactory.create(context = shadeDialogContextInteractor.context) { content(it) }
        dialog.setOnDismissListener { if (current === dialog) current = null }
        current = dialog
        dialog.show()
    }
}

@Composable
private fun BrightnessDetails() {
    val context = LocalContext.current
    val uiModeManager = remember(context) { context.getSystemService(UiModeManager::class.java) }
    val colorDisplayManager =
        remember(context) { context.getSystemService(ColorDisplayManager::class.java) }
    // Battery Saver keeps the dark theme on, so its tile cannot be used either.
    val powerManager = remember(context) { context.getSystemService(PowerManager::class.java) }
    var powerSave by remember { mutableStateOf(powerManager?.isPowerSaveMode == true) }
    DisposableEffect(context) {
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    powerSave = powerManager?.isPowerSaveMode == true
                }
            }
        context.registerReceiver(
            receiver,
            IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
            Context.RECEIVER_NOT_EXPORTED,
        )
        powerSave = powerManager?.isPowerSaveMode == true
        onDispose { context.unregisterReceiver(receiver) }
    }
    Column(Modifier.fillMaxWidth()) {
        if (
            context.resources.getBoolean(
                com.android.internal.R.bool.config_automatic_brightness_available
            )
        ) {
            var automatic by remember {
                mutableStateOf(
                    Settings.System.getIntForUser(
                        context.contentResolver,
                        Settings.System.SCREEN_BRIGHTNESS_MODE,
                        Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL,
                        UserHandle.USER_CURRENT,
                    ) == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
                )
            }
            DetailToggle(
                label = stringResource(R.string.quick_settings_autobrightness_label),
                checked = automatic,
                onChange = {
                    Settings.System.putIntForUser(
                        context.contentResolver,
                        Settings.System.SCREEN_BRIGHTNESS_MODE,
                        if (it) Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
                        else Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL,
                        UserHandle.USER_CURRENT,
                    )
                    automatic = it
                },
            )
        }
        DetailToggle(
            label = stringResource(R.string.quick_settings_ui_mode_night_label),
            checked = isSystemInDarkTheme(),
            enabled = !powerSave,
            onChange = { uiModeManager?.setNightModeActivated(it) },
        )
        if (colorDisplayManager != null && ColorDisplayManager.isNightDisplayAvailable(context)) {
            var nightLight by remember {
                mutableStateOf(colorDisplayManager.isNightDisplayActivated)
            }
            DisposableEffect(context) {
                val listener = NightDisplayListener(context)
                listener.setCallback(
                    object : NightDisplayListener.Callback {
                        override fun onActivated(activated: Boolean) {
                            nightLight = activated
                        }
                    }
                )
                nightLight = colorDisplayManager.isNightDisplayActivated
                onDispose { listener.setCallback(null) }
            }
            DetailToggle(
                label = stringResource(R.string.quick_settings_night_display_label),
                checked = nightLight,
                onChange = {
                    if (colorDisplayManager.setNightDisplayActivated(it)) nightLight = it
                },
            )
        }
    }
}

@Composable
private fun DetailToggle(
    label: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    Row(
        modifier =
            Modifier.fillMaxWidth()
                .toggleable(
                    value = checked,
                    enabled = enabled,
                    role = Role.Switch,
                    onValueChange = onChange,
                )
                .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            color = MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f).padding(end = 16.dp),
        )
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

/** Calls [onLongPress] for a finger held still, and keeps the rest of that touch from the slider. */
internal fun Modifier.sliderLongPress(onLongPress: () -> Unit): Modifier =
    pointerInput(onLongPress) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val released =
                withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                    do {
                        val change =
                            awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull {
                                it.id == down.id
                            }
                    } while (
                        change != null &&
                            change.pressed &&
                            (change.position - down.position).getDistance() <
                                viewConfiguration.touchSlop
                    )
                    true
                }
            if (released == null) {
                onLongPress()
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    event.changes.forEach { it.consume() }
                } while (event.changes.any { it.pressed })
            }
        }
    }
