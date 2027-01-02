/*
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.media.controls.ui.compose

import android.os.UserHandle
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.platform.LocalContext
import com.android.systemui.media.remedia.ui.compose.MediaPresentationStyle
import com.android.systemui.util.settings.SharedSetting

private const val COMPACT_MEDIA_PLAYER = "qs_compact_media_player_mode"

/** Whether the player of Quick Settings is the lower one with two rows, updated when it changes. */
@Composable
fun rememberCompactMediaPlayer(): State<Boolean> =
    SharedSetting.state(
        LocalContext.current,
        COMPACT_MEDIA_PLAYER,
        listOf(Settings.System.getUriFor(COMPACT_MEDIA_PLAYER)),
    ) {
        Settings.System.getIntForUser(it, COMPACT_MEDIA_PLAYER, 0, UserHandle.USER_CURRENT) != 0
    }

/** The style of a player that has the whole width of the shade, or less of it if [isCompact]. */
fun shadeMediaStyle(isCompact: Boolean): MediaPresentationStyle =
    if (isCompact) MediaPresentationStyle.Compressed else MediaPresentationStyle.Default
