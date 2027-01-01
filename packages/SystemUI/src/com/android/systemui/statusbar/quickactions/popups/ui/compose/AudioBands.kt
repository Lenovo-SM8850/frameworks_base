/*
 * Copyright (C) 2026 Project PenguinOS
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

package com.android.systemui.statusbar.quickactions.popups.ui.compose

import android.media.audiofx.Visualizer
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

private const val TAG = "AudioBands"
private const val MIN_HZ = 60f
private const val MAX_HZ = 12_000f
private const val STALE_MS = 400L
/** Each bar spans this many dB under its band's recent peak. */
private const val RANGE_DB = 14f
/** How fast a band's peak falls back after a loud passage, in dB per capture (about 20/s). */
private const val PEAK_FALL_DB = 0.06f
/** How far under the loudest band the lowest and highest bands may sit and still fill their bar. */
private const val BASS_TILT_DB = 10f
private const val TREBLE_TILT_DB = 24f
/** Share of the way a bar falls per capture; it rises at once. */
private const val RELEASE = 0.5f

/** Whether the island can be seen. Apps in full screen hide the status bar and it with it. */
internal val LocalIslandOnScreen = compositionLocalOf { true }

/** Levels (0..1) of [bands] frequency bands, bass first, or null without audio. */
@Composable
internal fun rememberAudioBands(enabled: Boolean, bands: Int): State<FloatArray?> {
    val levels = remember(bands) { mutableStateOf<FloatArray?>(null) }
    DisposableEffect(enabled, bands) {
        if (!enabled) {
            levels.value = null
            return@DisposableEffect onDispose {}
        }
        val client = BandClient(bands, levels)
        client.start()
        onDispose { client.stop() }
    }
    return levels
}

/**
 * One output mix Visualizer for the process, as a second one could not set its capture size.
 * Creating and releasing it blocks for 15-20 ms, hence the worker and the delayed release.
 */
private object OutputMixCapture {
    private const val RELEASE_DELAY_MS = 2_000L

    private val worker = HandlerThread(TAG).apply { start() }
    private val handler = Handler(worker.looper)

    // Touched on the worker only, where capture callbacks arrive too.
    private val clients = LinkedHashSet<(FloatArray, Int) -> Unit>()
    private var visualizer: Visualizer? = null

    private val listener =
        object : Visualizer.OnDataCaptureListener {
            // The effect's own FFT has no window, which smears bass over the treble bins.
            override fun onWaveFormDataCapture(v: Visualizer?, waveform: ByteArray?, rate: Int) {
                val spectrum = powerSpectrum(waveform ?: return) ?: return
                clients.toList().forEach { it(spectrum, rate) }
            }

            override fun onFftDataCapture(v: Visualizer?, fft: ByteArray?, rate: Int) = Unit
        }

    private val releaseIdle = Runnable {
        if (clients.isEmpty()) {
            // Released, not disabled: another process may share the effect.
            runCatching { visualizer?.release() }
            visualizer = null
        }
    }

    fun add(client: (FloatArray, Int) -> Unit) {
        handler.post {
            handler.removeCallbacks(releaseIdle)
            clients += client
            val current = visualizer
            if (current == null) {
                visualizer = open()
            } else if (!current.enabled) {
                runCatching { current.enabled = true }
            }
        }
    }

    fun remove(client: (FloatArray, Int) -> Unit) {
        handler.post {
            clients -= client
            if (clients.isEmpty()) {
                handler.removeCallbacks(releaseIdle)
                handler.postDelayed(releaseIdle, RELEASE_DELAY_MS)
            }
        }
    }

    private fun open(): Visualizer? =
        runCatching {
                Visualizer(0).apply {
                    if (!enabled) {
                        captureSize = Visualizer.getCaptureSizeRange()[1].coerceAtMost(1024)
                    }
                    setDataCaptureListener(
                        listener,
                        Visualizer.getMaxCaptureRate(),
                        /* waveform = */ true,
                        /* fft = */ false,
                    )
                    enabled = true
                }
            }
            .onFailure { Log.w(TAG, "No output mix visualizer", it) }
            .getOrNull()
}

/** Null for silence, so muted or offloaded output falls back. */
private fun powerSpectrum(waveform: ByteArray): FloatArray? {
    val size = Integer.highestOneBit(waveform.size)
    if (size < 4) return null
    val re = FloatArray(size) { ((waveform[it].toInt() and 0xFF) - 128).toFloat() }
    val mean = re.average().toFloat()
    if (re.all { it == re[0] }) return null
    for (i in 0 until size) re[i] = (re[i] - mean) * (0.5f - 0.5f * cos(2 * PI * i / size).toFloat())
    val im = FloatArray(size)

    var j = 0
    for (i in 1 until size) {
        var bit = size shr 1
        while (j and bit != 0) {
            j = j xor bit
            bit = bit shr 1
        }
        j = j or bit
        if (i < j) re[i] = re[j].also { re[j] = re[i] }
    }
    var span = 2
    while (span <= size) {
        val half = span / 2
        for (k in 0 until half) {
            val angle = -2 * PI * k / span
            val wr = cos(angle).toFloat()
            val wi = sin(angle).toFloat()
            for (a in k until size step span) {
                val b = a + half
                val tr = re[b] * wr - im[b] * wi
                val ti = re[b] * wi + im[b] * wr
                re[b] = re[a] - tr
                im[b] = im[a] - ti
                re[a] += tr
                im[a] += ti
            }
        }
        span *= 2
    }
    return FloatArray(size / 2) { re[it] * re[it] + im[it] * im[it] }
}

private class BandClient(private val bands: Int, private val levels: MutableState<FloatArray?>) {
    private val handler = Handler(Looper.getMainLooper())
    private val peaks = FloatArray(bands)
    private val shown = FloatArray(bands)
    private var lastDataMs = 0L

    private val staleCheck =
        object : Runnable {
            override fun run() {
                if (SystemClock.uptimeMillis() - lastDataMs >= STALE_MS) levels.value = null
                handler.postDelayed(this, STALE_MS)
            }
        }

    @Volatile private var active = false

    // Runs on the capture worker; the levels are published on the main thread.
    private val onSpectrum: (FloatArray, Int) -> Unit = { power, rate ->
        val result = process(power, rate)
        if (result != null) {
            handler.post {
                if (active) {
                    lastDataMs = SystemClock.uptimeMillis()
                    levels.value = result
                }
            }
        }
    }

    fun start() {
        active = true
        OutputMixCapture.add(onSpectrum)
        handler.postDelayed(staleCheck, STALE_MS)
    }

    fun stop() {
        active = false
        handler.removeCallbacksAndMessages(null)
        OutputMixCapture.remove(onSpectrum)
        levels.value = null
    }

    private fun process(power: FloatArray, samplingRateMilliHz: Int): FloatArray? {
        val bins = power.size
        if (bins <= bands || samplingRateMilliHz <= 0) return null
        val binHz = samplingRateMilliHz / 1000f / (2 * bins)
        val db = FloatArray(bands)
        for (b in 0 until bands) {
            val first = if (b == 0) 1 else edgeBin(b, binHz).coerceIn(1, bins - 1)
            val end = edgeBin(b + 1, binHz).coerceIn(first + 1, bins)
            var sum = 0f
            for (k in first until end) sum += power[k]
            db[b] = 10f * log10(1f + sum)
            peaks[b] = max(db[b], peaks[b] - PEAK_FALL_DB)
        }
        val loudest = peaks.max()
        for (b in 0 until bands) {
            val tilt =
                BASS_TILT_DB + (TREBLE_TILT_DB - BASS_TILT_DB) * b / (bands - 1).coerceAtLeast(1)
            val full = max(peaks[b], loudest - tilt)
            val level = ((db[b] - full) / RANGE_DB + 1f).coerceIn(0f, 1f)
            shown[b] = if (level > shown[b]) level else shown[b] + (level - shown[b]) * RELEASE
        }
        return shown.copyOf()
    }

    private fun edgeBin(band: Int, binHz: Float): Int =
        (MIN_HZ * (MAX_HZ / MIN_HZ).pow(band / bands.toFloat()) / binHz).roundToInt()
}
