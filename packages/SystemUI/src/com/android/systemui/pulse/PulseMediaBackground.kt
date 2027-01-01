/*
 * Copyright (C) 2027 Synkaeon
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
package com.android.systemui.pulse

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb

/** Pulse on the background of a media player, while that player plays and can be seen. */
@Composable
fun PulseMediaBackground(
    pulse: PulseAudioBridge,
    isPlaying: Boolean,
    color: Color?,
    modifier: Modifier = Modifier,
) {
    val running = isPlaying && pulse.pulseEnabled && pulse.isPlayerVisible
    val alpha by animateFloatAsState(if (running) 1f else 0f, tween(300), label = "PulseAlpha")

    DisposableEffect(running) {
        if (running) pulse.acquire()
        onDispose { if (running) pulse.release() }
    }
    if (!running && alpha == 0f) return

    LaunchedEffect(color) { color?.let { pulse.onMediaColorsChanged(it.toArgb()) } }

    var frame by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) { while (true) withFrameNanos { frame = it } }

    Spacer(
        modifier
            .graphicsLayer { this.alpha = alpha }
            .drawBehind {
                // Reading the frame time draws the next frame
                if (frame == 0L) return@drawBehind
                drawIntoCanvas {
                    pulse.renderer.onDraw(
                        it.nativeCanvas,
                        size.width.toInt(),
                        size.height.toInt(),
                    )
                }
            }
    )
}
