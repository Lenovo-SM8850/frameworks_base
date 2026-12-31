/*
 * Copyright (C) 2025-2026 AxionOS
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

package com.android.systemui.qs.panels.ui.media

import android.annotation.SuppressLint
import android.content.res.ColorStateList
import android.text.format.DateUtils
import android.view.MotionEvent
import android.view.View
import android.widget.SeekBar
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.android.systemui.media.remedia.domain.model.MediaSessionModel
import com.android.systemui.media.remedia.shared.model.MediaSessionState
import com.android.systemui.qs.panels.ui.compose.LocalModularQsLook
import com.android.systemui.qs.panels.ui.viewmodel.AxMediaViewModel
import com.android.systemui.res.R

private class SeekBarStateHolder {
    var lastColorArgb: Int = 0
    var lastPlaying: Boolean = false
    var lastThumbTintList: ColorStateList? = null
    var lastProgressBackgroundTintList: ColorStateList? = null
}

@Composable
@SuppressLint("ClickableViewAccessibility")
internal fun MediaSeekBar(
    session: MediaSessionModel?,
    viewModel: AxMediaViewModel,
    colors: AxMediaColors,
    dense: Boolean,
    interactive: Boolean,
    thumb: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val height = if (dense) 20.dp else 32.dp
    val currentSession by rememberUpdatedState(session)
    val currentViewModel by rememberUpdatedState(viewModel)
    val progress = session?.let(viewModel::progress) ?: 0f
    val seekDescription =
        session
            ?.let {
                stringResource(
                    R.string.controls_media_seekbar_description,
                    DateUtils.formatElapsedTime((progress * it.durationMs).toLong() / 1000L),
                    DateUtils.formatElapsedTime(it.durationMs / 1000L),
                )
            }
            .orEmpty()

    val stateHolder = remember { SeekBarStateHolder() }
    val wave = LocalModularQsLook.current.waveProgress
    var dragging by remember { mutableStateOf(false) }

    // Whether something behind the view takes the place of its track.
    val ownTrack = wave || !thumb

    Column(modifier = modifier) {
        Box {
            if (!thumb) {
                val trackHeight by
                    animateDpAsState(if (dragging) 6.dp else 4.dp, label = "AxMediaTrackHeight")
                Canvas(Modifier.matchParentSize()) {
                    val stroke = trackHeight.toPx()
                    val top = Offset(0f, (size.height - stroke) / 2)
                    val track = Size(size.width, stroke)
                    val corner = CornerRadius(stroke / 2)
                    drawRoundRect(colors.foreground.copy(alpha = 0.2f), top, track, corner)
                    clipRect(right = size.width * progress.coerceIn(0f, 1f)) {
                        drawRoundRect(colors.foreground, top, track, corner)
                    }
                }
            }
            if (wave && thumb) {
                AxMediaProgressWave(
                    progress = progress,
                    waving = session?.state == MediaSessionState.Playing && !dragging,
                    color = colors.primary,
                    trackColor = colors.foreground.copy(alpha = 0.3f),
                    modifier = Modifier.matchParentSize(),
                )
            }
            AndroidView(
                factory = { context ->
                    var start = Offset.Zero
                    var delta = Offset.Zero
                    SeekBar(context).apply {
                        layoutDirection = View.LAYOUT_DIRECTION_LTR
                        setPadding(0, 0, 0, 0)
                        thumbOffset = 0
                        if (!thumb) this.thumb = null
                        setOnTouchListener { view, event ->
                            val position = Offset(event.x, event.y)
                            when (event.actionMasked) {
                                MotionEvent.ACTION_DOWN -> {
                                    view.parent?.requestDisallowInterceptTouchEvent(true)
                                    start = position
                                    delta = Offset.Zero
                                }
                                MotionEvent.ACTION_MOVE -> delta = position - start
                                MotionEvent.ACTION_UP,
                                MotionEvent.ACTION_CANCEL -> {
                                    delta = position - start
                                    view.parent?.requestDisallowInterceptTouchEvent(false)
                                }
                            }
                            false
                        }
                        setOnSeekBarChangeListener(
                            object : SeekBar.OnSeekBarChangeListener {
                                override fun onProgressChanged(
                                    seekBar: SeekBar,
                                    progress: Int,
                                    fromUser: Boolean,
                                ) {
                                    val media = currentSession
                                    if (fromUser && media != null && seekBar.max > 0) {
                                        currentViewModel.onScrubChange(
                                            media,
                                            progress.toFloat() / seekBar.max,
                                        )
                                    }
                                }

                                override fun onStartTrackingTouch(seekBar: SeekBar) {
                                    dragging = true
                                }

                                override fun onStopTrackingTouch(seekBar: SeekBar) {
                                    dragging = false
                                    currentSession?.let { currentViewModel.onScrubFinished(it, delta) }
                                }
                            }
                        )
                    }
                },
                update = { seekBar ->
                    val duration =
                        session?.durationMs?.coerceIn(1L, Int.MAX_VALUE.toLong())?.toInt() ?: 1
                    if (seekBar.max != duration) {
                        seekBar.max = duration
                    }
                    if (!seekBar.isPressed) {
                        seekBar.progress = (progress * duration).toInt().coerceIn(0, duration)
                    }
                    val enabled = interactive && session?.canBeScrubbed == true
                    if (seekBar.isEnabled != enabled) {
                        seekBar.isEnabled = enabled
                    }
                    seekBar.contentDescription = seekDescription

                    val accent = colors.primary.toArgb()
                    val line = if (ownTrack) Color.Transparent.toArgb() else accent
                    if (stateHolder.lastColorArgb != accent || seekBar.progressTintList?.defaultColor != line) {
                        stateHolder.lastColorArgb = accent
                        val background =
                            if (ownTrack) Color.Transparent else colors.foreground.copy(alpha = 0.3f)
                        val bgTint = ColorStateList.valueOf(background.toArgb())
                        stateHolder.lastProgressBackgroundTintList = bgTint

                        seekBar.thumbTintList = ColorStateList.valueOf(accent)
                        seekBar.progressTintList = ColorStateList.valueOf(line)
                        seekBar.progressBackgroundTintList = bgTint
                    }
                },
                modifier = Modifier.fillMaxWidth().height(height),
            )
        }
    }
}
