/*
 * SPDX-FileCopyrightText: The Evolution X Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.panels.ui.compose

import android.media.AudioAttributes
import android.media.AudioDeviceAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

private val ColorOSMediaAttributes =
    AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()

internal enum class ColorOSMediaOutput {
    Speaker,
    Wired,
    Bluetooth,
    Other,
}

private fun outputFor(devices: List<AudioDeviceAttributes>): ColorOSMediaOutput =
    when (devices.firstOrNull()?.type) {
        AudioDeviceInfo.TYPE_WIRED_HEADSET,
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
        AudioDeviceInfo.TYPE_USB_HEADSET,
        -> ColorOSMediaOutput.Wired
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
        AudioDeviceInfo.TYPE_BLE_HEADSET,
        AudioDeviceInfo.TYPE_BLE_SPEAKER,
        AudioDeviceInfo.TYPE_BLE_BROADCAST,
        -> ColorOSMediaOutput.Bluetooth
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> ColorOSMediaOutput.Speaker
        else -> ColorOSMediaOutput.Other
    }

// Switching between two attached devices doesn't add or remove either one.
@Composable
internal fun rememberColorOSMediaOutput(): ColorOSMediaOutput {
    val context = LocalContext.current
    val manager = remember(context) { context.getSystemService(AudioManager::class.java) }
    var output by remember(manager) { mutableStateOf(ColorOSMediaOutput.Other) }
    DisposableEffect(manager) {
        if (manager == null) return@DisposableEffect onDispose {}
        val listener =
            AudioManager.OnDevicesForAttributesChangedListener { _, devices ->
                output = outputFor(devices)
            }
        manager.addOnDevicesForAttributesChangedListener(
            ColorOSMediaAttributes,
            context.mainExecutor,
            listener,
        )
        output = outputFor(manager.getDevicesForAttributes(ColorOSMediaAttributes))
        onDispose { manager.removeOnDevicesForAttributesChangedListener(listener) }
    }
    return output
}
