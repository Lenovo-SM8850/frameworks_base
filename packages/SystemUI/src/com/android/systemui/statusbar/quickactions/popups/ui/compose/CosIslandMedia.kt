/*
 * Copyright (C) 2026 The PenguinOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.quickactions.popups.ui.compose

import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.graphics.drawable.Drawable
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.Image
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.core.graphics.drawable.toBitmap
import androidx.palette.graphics.Palette
import kotlin.math.abs
import kotlin.math.pow
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun Modifier.cosAlbumShake(track: Any?): Modifier {
    val angle = remember { Animatable(0f) }
    var shown by remember { mutableStateOf(track) }
    LaunchedEffect(track) {
        if (shown == track) return@LaunchedEffect
        shown = track
        angle.animateTo(0f, spring(dampingRatio = 0.5f, stiffness = 93.4f), initialVelocity = -3140f)
    }
    return graphicsLayer { rotationZ = angle.value }
}

@Composable
internal fun CosCapsuleArtwork(artwork: Drawable, track: Any?, size: Dp) {
    val bitmap = remember(artwork) { artwork.toBitmap(96, 96).asImageBitmap() }
    Image(
        bitmap = bitmap,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = Modifier.size(size).clip(CircleShape).cosAlbumShake(track),
    )
}

@Composable
internal fun rememberCosArtTint(artwork: Drawable?): Color {
    var tint by remember { mutableStateOf(Color.Transparent) }
    LaunchedEffect(artwork) {
        if (artwork == null) {
            tint = Color.Transparent
            return@LaunchedEffect
        }
        tint =
            withContext(Dispatchers.Default) {
                runCatching {
                        val palette = Palette.from(artwork.toBitmap(64, 64)).generate()
                        val rgb = palette.dominantSwatch?.rgb ?: return@runCatching Color.Transparent
                        val hsv = FloatArray(3)
                        android.graphics.Color.colorToHSV(rgb, hsv)
                        hsv[1] = maxOf(hsv[1], 0.6f)
                        hsv[2] = 0.8f
                        Color(android.graphics.Color.HSVToColor(26, hsv))
                    }
                    .getOrDefault(Color.Transparent)
            }
    }
    return animateColorAsState(tint, tween(450), label = "cos_art_tint").value
}

@Composable
private fun rememberVoiceprintMotionEnabled(): Boolean {
    val context = LocalContext.current
    fun readEnabled() =
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        ) > 0f
    var enabled by remember(context) { mutableStateOf(readEnabled()) }
    DisposableEffect(context) {
        val observer =
            object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) {
                    enabled = readEnabled()
                }
            }
        context.contentResolver.registerContentObserver(
            Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE),
            false,
            observer,
        )
        enabled = readEnabled()
        onDispose { context.contentResolver.unregisterContentObserver(observer) }
    }
    return enabled
}

@Composable
internal fun CosVoicePrint(
    playing: Boolean,
    size: Dp,
    colors: Pair<Color, Color> = Color.White to Color(0xFFD9D9D9),
    reactive: Boolean = true,
) {
    @Suppress("NAME_SHADOWING") val playing = playing && rememberVoiceprintMotionEnabled()
    val minimum = 2.67f / 20f
    var heights by remember { mutableStateOf(FloatArray(6) { minimum }) }
    val velocities = remember { FloatArray(6) }
    val bands = rememberAudioBands(enabled = playing && reactive, bands = 6)
    LaunchedEffect(playing) {
        val targets = FloatArray(6) { minimum }
        val countdowns = FloatArray(6) { Random.nextFloat() / 3f }
        val bias = floatArrayOf(2.2f, 1.2f, 0.7f, 0.7f, 1.2f, 2.2f)
        var previousFrame = withFrameNanos { it }
        while (true) {
            val frame = withFrameNanos { it }
            val elapsed = ((frame - previousFrame) / 1_000_000_000f).coerceIn(0f, 0.05f)
            previousFrame = frame
            val next = heights.copyOf()
            for (i in next.indices) {
                val live = bands.value
                if (playing && live != null) {
                    targets[i] = minimum + (1f - minimum) * live[i]
                } else if (playing) {
                    countdowns[i] -= elapsed
                    if (countdowns[i] <= 0f) {
                        targets[i] = minimum + (1f - minimum) * Random.nextFloat().pow(bias[i])
                        countdowns[i] += 0.2f + Random.nextFloat() * (1f / 3f - 0.2f)
                    }
                }
                val target = if (playing) targets[i] else minimum
                val follow = playing && live != null
                val stiffness = if (follow) 700f else 180f
                val damping = if (follow) 42f else 24f
                /** Substeps keep the spring stable at both low and high display refresh rates. */
                repeat(4) {
                    val step = elapsed / 4f
                    velocities[i] += (stiffness * (target - next[i]) - damping * velocities[i]) * step
                    next[i] = (next[i] + velocities[i] * step).coerceIn(minimum, 1f)
                }
                if (!playing && abs(next[i] - minimum) < 0.001f && abs(velocities[i]) < 0.01f) {
                    next[i] = minimum
                    velocities[i] = 0f
                }
            }
            heights = next
            if (!playing && next.all { it == minimum } && velocities.all { it == 0f }) break
        }
    }
    Canvas(Modifier.size(width = size, height = size * (20f / 25.67f))) {
        val barWidth = this.size.width * (2.67f / 25.67f)
        val pitch = this.size.width * (4.6f / 25.67f)
        val brush =
            Brush.linearGradient(
                colors = listOf(colors.first, colors.second),
                start = Offset.Zero,
                end = Offset(this.size.width, this.size.height),
            )
        for (i in heights.indices) {
            val height = heights[i] * this.size.height
            drawRoundRect(
                brush = brush,
                topLeft = Offset(i * pitch, (this.size.height - height) / 2f),
                size = Size(barWidth, height),
                cornerRadius = CornerRadius(barWidth / 2f),
            )
        }
    }
}
