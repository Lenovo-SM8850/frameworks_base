/*
 * Copyright (C) 2024-2026 Lunaris AOSP
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.systemui.statusbar.quickactions.dynamicisland.media.ui.compose

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.widget.SeekBar
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.drawable.toBitmap
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.media.controls.shared.MediaSeekBarStyle
import com.android.systemui.media.controls.shared.model.MediaAction
import com.android.systemui.media.controls.shared.model.MediaDeviceData
import com.android.systemui.media.controls.ui.drawable.SquigglyProgress
import com.android.systemui.media.controls.ui.view.CometTrailSeekBar
import com.android.systemui.media.controls.ui.view.CosSeekBar
import com.android.systemui.media.controls.ui.view.GlowingSeekBar
import com.android.systemui.media.controls.ui.view.GradientWaveSeekBar
import com.android.systemui.media.controls.ui.view.WaveformSeekBar
import com.android.systemui.res.R
import com.android.systemui.statusbar.quickactions.dynamicisland.media.shared.model.MediaControlChipModel
import com.android.systemui.statusbar.quickactions.dynamicisland.media.ui.view.RedesignedMediaView
import com.android.systemui.statusbar.quickactions.popups.ui.compose.LocalIslandCardPadding
import com.android.systemui.statusbar.quickactions.popups.ui.compose.LocalLaunchAfterPopupHidden
import com.android.systemui.statusbar.quickactions.popups.ui.compose.PopupSurface
import com.android.systemui.statusbar.quickactions.popups.ui.compose.rememberAlbumArtAccent
import com.android.systemui.statusbar.quickactions.popups.ui.compose.rememberPopupLaunchAction

@Composable
internal fun redesignedMediaMaxWidth() =
    if (LocalConfiguration.current.smallestScreenWidthDp >= 600) 380.dp else 420.dp

@Composable
fun RedesignedMediaPopup(
    model: MediaControlChipModel,
    seekBarStyle: MediaSeekBarStyle,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val appIcon =
        remember(model.packageName, model.appIcon, context) {
            model.packageName?.let { packageName ->
                runCatching { context.packageManager.getApplicationIcon(packageName) }.getOrNull()
            } ?: model.appIcon.drawable(context)
        }
    val artwork =
        remember(model.artworkIcon, appIcon, context) {
            model.artworkIcon.drawable(context)
                ?: appIcon
                ?: context.getDrawable(com.android.internal.R.drawable.ic_audio_media)
        }
    val accent =
        rememberAlbumArtAccent(artwork, fallback = androidx.compose.ui.graphics.Color.White).toArgb()
    val launchAfterHide = LocalLaunchAfterPopupHidden.current
    val openApp = rememberPopupLaunchAction(model.openApp)
    val configuration = LocalConfiguration.current
    val state =
        remember(model, artwork, appIcon, launchAfterHide, configuration) {
            RedesignedMediaView.State(
                title = model.songName,
                artist = model.artistName,
                artwork = artwork,
                appIcon = appIcon,
                trackKey = "${model.packageName}\u0000${model.songName}\u0000${model.artistName}",
                playing = model.isPlaying,
                position = model.positionMs,
                duration = model.durationMs,
                playbackSpeed = model.playbackSpeed,
                canSeek = model.canBeScrubbed,
                seekTo = model.seekTo,
                previous =
                    model.previousAction
                        .toViewAction(context.getString(R.string.controls_media_button_prev)),
                playPause =
                    model.playOrPause.toViewAction(
                        context.getString(
                            if (model.isPlaying) R.string.controls_media_button_pause
                            else R.string.controls_media_button_play
                        )
                    ),
                next =
                    model.nextAction
                        .toViewAction(context.getString(R.string.controls_media_button_next)),
                custom =
                    model.openOutputSwitcher?.let { open ->
                        // The switcher takes the right slot; the slot on the left holds the
                        // first app action, or stays empty so the switcher keeps its place.
                        listOf(
                            model.customActions.firstOrNull { it.action != null }?.toViewAction()
                                ?: RedesignedMediaView.Action(null, null, null),
                            model.outputDevice.toOutputAction(
                                context,
                                context.getString(R.string.media_seamless_other_device),
                            ) {
                                open(launchAfterHide)
                            },
                        )
                    } ?: model.customActions.take(2).map { it.toViewAction() },
            )
        }
    val reveal = Float.POSITIVE_INFINITY
    val maxWidth = redesignedMediaMaxWidth()
    val inset = with(LocalDensity.current) { LocalIslandCardPadding.current.roundToPx() }
    PopupSurface(
        shape = RoundedCornerShape(28.dp),
        modifier = modifier.widthIn(max = maxWidth),
        applyCardPadding = false,
        // The card draws its text and controls white, so its surface stays dark in light theme.
        forceDark = true,
    ) {
    AndroidView(
        factory = { RedesignedMediaView(it) },
        update = { view ->
            view.seekDescription = { position, duration ->
                context.getString(R.string.controls_media_seekbar_description, position, duration)
            }
            view.setSeekBar(seekBarStyle, { createSeekBar(context, seekBarStyle) }) {
                bar,
                playing,
                scrubbing ->
                when (bar) {
                    is GradientWaveSeekBar -> {
                        bar.setTrackColor(accent)
                        bar.setArtwork(artwork)
                        bar.isScrubbing = scrubbing
                        bar.setPlaybackState(playing)
                    }
                    is GlowingSeekBar -> {
                        bar.setBarColor(accent)
                        bar.setArtwork(artwork)
                        bar.isScrubbing = scrubbing
                        bar.setPlaybackState(playing)
                    }
                    is CometTrailSeekBar -> {
                        bar.setBarColor(accent)
                        bar.setArtwork(artwork)
                        bar.isScrubbing = scrubbing
                        bar.setPlaybackState(playing)
                    }
                    is CosSeekBar -> {
                        bar.setBarColor(accent)
                        bar.setArtwork(artwork)
                        bar.isScrubbing = scrubbing
                        bar.setPlaybackState(playing)
                    }
                    is WaveformSeekBar -> {
                        if (playing && !bar.isPlaying) bar.startWaveAnimation()
                        else if (!playing && bar.isPlaying) bar.stopWaveAnimation()
                    }
                }
                (bar.progressDrawable as? SquigglyProgress)?.animate =
                    playing && !scrubbing && bar.isEnabled
            }
            view.inset = inset
            view.bind(state, reveal)
        },
        modifier =
            Modifier.fillMaxWidth().clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = openApp != null,
            ) {
                openApp?.invoke()
            },
    )
    }
}

private fun Icon?.drawable(context: Context): Drawable? {
    val drawable =
        when (this) {
            is Icon.Loaded -> drawable
            is Icon.Resource -> context.getDrawable(resId)
            null -> null
        }
    return drawable?.let { (it.constantState?.newDrawable(context.resources) ?: it).mutate() }
}

private fun MediaAction?.toViewAction(fallbackLabel: String? = null): RedesignedMediaView.Action =
    RedesignedMediaView.Action(
        icon =
            this?.icon?.let {
                (it.constantState?.newDrawable() ?: it).mutate().apply { setTint(Color.WHITE) }
            },
        label = this?.contentDescription ?: fallbackLabel,
        run = this?.action,
    )

private fun MediaDeviceData?.toOutputAction(
    context: Context,
    fallbackLabel: String,
    run: Runnable,
): RedesignedMediaView.Action {
    val deviceIcon = this?.icon
    val source =
        (if (deviceIcon is AdaptiveIconDrawable) deviceIcon.foreground else deviceIcon)
            ?: context.getDrawable(R.drawable.ic_media_home_devices)
    return RedesignedMediaView.Action(
        icon =
            source?.let {
                // The source is shared, so tint a copy; snapshot it when it cannot be copied.
                (it.constantState?.newDrawable(context.resources)?.mutate()
                        ?: BitmapDrawable(
                            context.resources,
                            it.toBitmap(
                                it.intrinsicWidth.takeIf { w -> w > 0 } ?: 96,
                                it.intrinsicHeight.takeIf { h -> h > 0 } ?: 96,
                            ),
                        ))
                    .apply { setTint(Color.WHITE) }
            },
        label = this?.name ?: fallbackLabel,
        run = run,
    )
}

private fun createSeekBar(context: Context, style: MediaSeekBarStyle): SeekBar =
    when (style) {
        MediaSeekBarStyle.GRADIENT_WAVE -> GradientWaveSeekBar(context)
        MediaSeekBarStyle.GLOWING -> GlowingSeekBar(context)
        MediaSeekBarStyle.COMET_TRAIL -> CometTrailSeekBar(context)
        MediaSeekBarStyle.COS -> CosSeekBar(context)
        MediaSeekBarStyle.WAVEFORM ->
            WaveformSeekBar(context).apply {
                followsMediaColors = false
                setWaveformColor(Color.WHITE)
                setThumbColor(Color.WHITE)
            }
        MediaSeekBarStyle.DEFAULT ->
            SeekBar(context, null, 0, R.style.MediaPlayer_ProgressBar).apply {
                thumbTintList = ColorStateList.valueOf(Color.WHITE)
                progressTintList = ColorStateList.valueOf(Color.WHITE)
                progressBackgroundTintList = ColorStateList.valueOf(0x33ffffff)
                (progressDrawable as? SquigglyProgress)?.apply {
                    waveLength =
                        resources.getDimension(R.dimen.qs_media_seekbar_progress_wavelength)
                    lineAmplitude =
                        resources.getDimension(R.dimen.qs_media_seekbar_progress_amplitude)
                    phaseSpeed = resources.getDimension(R.dimen.qs_media_seekbar_progress_phase)
                    strokeWidth =
                        resources.getDimension(R.dimen.qs_media_seekbar_progress_stroke_width)
                    setTint(Color.WHITE)
                }
            }
    }
