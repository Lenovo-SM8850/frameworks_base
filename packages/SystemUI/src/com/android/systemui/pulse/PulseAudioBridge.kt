package com.android.systemui.pulse

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.util.ScrimUtils
import javax.inject.Inject

@SysUISingleton
class PulseAudioBridge @Inject constructor(
    private val context: Context,
    private val settingsRepository: PulseSettingsRepository,
) {
    private val pulseEnabledState = mutableStateOf(
    settingsRepository.isPulseEnabled() && settingsRepository.isPulseMediaEnabled()
    )
    val pulseEnabled: Boolean by pulseEnabledState

    /**
     * Whether a media player can be on screen: on the lock screen or in the open shade. The shade
     * stays composed while it is closed, so its players cannot tell themselves.
     */
    var isPlayerVisible: Boolean by mutableStateOf(readPlayerVisible())
        private set

    private fun readPlayerVisible(): Boolean =
        with(ScrimUtils.get(context)) {
            !isDozing() && (isKeyguardShowing() || !isPanelFullyCollapsed())
        }

    // Held here, as the listeners are weak
    private val visibilityListener =
        object : ScrimUtils.ScrimEventListener {
            override fun onDozingChanged(dozing: Boolean) = update()

            override fun onKeyguardShowingChanged(showing: Boolean) = update()

            override fun onExpandedFractionChanged(expandedFraction: Float) = update()

            override fun onQsVisibilityChanged(visible: Boolean) = update()

            override fun onBarStateChanged(state: Int) = update()

            private fun update() {
                isPlayerVisible = readPlayerVisible()
            }
        }

    private var activeClientCount = 0
    private var onPulseEnabledChanged: (() -> Unit)? = null

    val renderer: PulseRenderer by lazy { PulseRenderer(context, settingsRepository) }

    private val engine: PulseEngine by lazy {
        PulseEngine(context, settingsRepository) { heights ->
            renderer.updateHeights(heights)
        }
    }

    fun setOnPulseEnabledChangedListener(listener: () -> Unit) {
        onPulseEnabledChanged = listener
    }

    private val dataListener = object : PulseAudioDataProcessor.DataListener {
        override fun onDataUpdate(data: PulseData) {
            when (audioProcessor.captureMode) {
                PulseAudioDataProcessor.CaptureMode.FFT ->
                    data.fftBytes?.let { engine.processFFT(it) }
                PulseAudioDataProcessor.CaptureMode.WAVEFORM ->
                    data.waveformBytes?.let { engine.processWaveform(it) }
            }
        }
    }

    private val audioProcessor: PulseAudioDataProcessor by lazy {
        PulseAudioDataProcessor(context).apply {
            captureMode = settingsRepository.getCaptureMode()
            setDataListener(dataListener)
        }
    }

    init {
        settingsRepository.setOnSettingsChangedListener {
            val newEnabled = settingsRepository.isPulseEnabled() && settingsRepository.isPulseMediaEnabled()
            if (newEnabled != pulseEnabledState.value) {
                pulseEnabledState.value = newEnabled
                onPulseEnabledChanged?.invoke()
            }
            audioProcessor.captureMode = settingsRepository.getCaptureMode()
        }
        settingsRepository.startObserving()
        ScrimUtils.get(context).addListener(visibilityListener)
    }

    fun acquire() {
        activeClientCount++
        if (!pulseEnabled) return
        if (!audioProcessor.isCapturing()) audioProcessor.startCapture()
    }

    fun release() {
        activeClientCount = (activeClientCount - 1).coerceAtLeast(0)
        if (activeClientCount == 0) {
            audioProcessor.stopCapture()
        }
    }

    fun destroy() {
        engine.stop()
        audioProcessor.cleanup()
        renderer.cleanup()
    }

    fun onMediaColorsChanged(color: Int) {
        renderer.onMediaColorsChanged(color)
    }
}
