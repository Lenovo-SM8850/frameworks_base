/*
 * SPDX-FileCopyrightText: Evolution X
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.panels.ui.compose

import android.media.AudioManager
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.painterResource
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.cos.CosTileLottie
import com.android.systemui.qs.tiles.ringer.RingerModeOption
import com.android.systemui.res.R
import com.android.systemui.statusbar.connectivity.WifiIcons

/** The icons of a style of the modular panel, for the tiles whose own icon looks different. */
enum class ModularTileIcons {
    COLOROS {
        override fun tile(spec: String?, active: Boolean, icon: Icon?): Int? =
            when (spec) {
                "battery" -> R.drawable.ic_coloros_tile_battery
                "controls" -> R.drawable.ic_coloros_tile_controls
                "screenrecord" -> R.drawable.ic_coloros_tile_screenrecord
                "cast" -> R.drawable.ic_coloros_tile_cast
                "wallet" -> R.drawable.ic_coloros_tile_wallet
                "screenshot" -> R.drawable.ic_coloros_tile_screenshot
                "autobrightness" -> R.drawable.ic_coloros_tile_auto_brightness
                "mictoggle" -> R.drawable.ic_coloros_tile_mic
                "cameratoggle" -> R.drawable.ic_coloros_tile_camera
                "ime" -> R.drawable.ic_coloros_tile_keyboard
                "sound" -> sound(icon)
                else -> null
            }

        override fun ringerMode(mode: Int): Int =
            when (mode) {
                AudioManager.RINGER_MODE_SILENT -> R.drawable.ic_coloros_tile_sound_mute
                AudioManager.RINGER_MODE_VIBRATE -> R.drawable.ic_coloros_tile_sound_vibrate
                else -> R.drawable.ic_coloros_tile_sound
            }
    },
    ONE_UI {
        override fun tile(spec: String?, active: Boolean, icon: Icon?): Int? =
            when (spec) {
                "wifi",
                "internet" ->
                    when {
                        icon?.resId in WifiIcons.WIFI_NO_INTERNET_ICONS.asList() ->
                            R.drawable.ic_oneui_tile_wifi_no_internet
                        // The signal strength of mobile data stays.
                        spec == "wifi" ||
                            icon?.let { CosTileLottie.internetSpec(it) } == "wifi" ->
                            R.drawable.ic_oneui_tile_wifi
                        else -> null
                    }
                "bt" ->
                    R.drawable.ic_oneui_tile_bluetooth.takeIf {
                        icon?.resId != R.drawable.qs_bluetooth_icon_search
                    }
                "cell" -> R.drawable.ic_oneui_tile_cell
                "airplane" -> R.drawable.ic_oneui_tile_airplane
                "rotation" ->
                    if (active) R.drawable.ic_oneui_tile_rotation_on
                    else R.drawable.ic_oneui_tile_rotation_off
                "flashlight" -> R.drawable.ic_oneui_tile_flashlight
                "hotspot" -> R.drawable.ic_oneui_tile_hotspot
                "battery" -> R.drawable.ic_oneui_tile_battery
                "night" -> R.drawable.ic_oneui_tile_night
                "controls" -> R.drawable.ic_oneui_tile_controls
                "screenrecord" -> R.drawable.ic_oneui_tile_screenrecord
                "sound" -> sound(icon)
                else -> null
            }

        override fun ringerMode(mode: Int): Int =
            when (mode) {
                AudioManager.RINGER_MODE_SILENT -> R.drawable.ic_oneui_tile_sound_mute
                AudioManager.RINGER_MODE_VIBRATE -> R.drawable.ic_oneui_tile_sound_vibrate
                else -> R.drawable.ic_oneui_tile_sound
            }
    };

    /** The icon of the tile [spec] that has [icon] in its state, null when it keeps that one. */
    @DrawableRes abstract fun tile(spec: String?, active: Boolean, icon: Icon? = null): Int?

    /** The icon of the ringer [mode]. */
    @DrawableRes abstract fun ringerMode(mode: Int): Int

    /** The icon of the sound tile, which tells its mode only by its own [icon]. */
    @DrawableRes
    protected fun sound(icon: Icon?): Int? =
        when (icon?.resId) {
            R.drawable.ic_qs_ringer_audible -> ringerMode(AudioManager.RINGER_MODE_NORMAL)
            R.drawable.ic_qs_ringer_vibrate -> ringerMode(AudioManager.RINGER_MODE_VIBRATE)
            R.drawable.ic_qs_ringer_silent -> ringerMode(AudioManager.RINGER_MODE_SILENT)
            else -> null
        }
}

/** The icon of a sound mode in the current style. */
@Composable
internal fun ringerModePainter(option: RingerModeOption): Painter =
    LocalModularQsLook.current.tileIcons?.let { painterResource(it.ringerMode(option.mode)) }
        ?: rememberVectorPainter(option.icon)
