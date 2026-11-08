/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.systemui.screencapture.record.data.repository

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.android.systemui.Prefs
import com.android.systemui.res.R
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.screencapture.common.ScreenCapture
import com.android.systemui.screencapture.common.ScreenCaptureScope
import com.android.systemui.screencapture.common.shared.model.ScreenCaptureUiParameters
import com.android.systemui.screencapture.record.control.shared.model.RecordingUiParameters
import com.android.systemui.screenrecord.ScreenRecordingAudioSource
import com.android.systemui.screenrecord.shared.model.ScreenRecordingParameters
import com.android.systemui.settings.UserTracker
import javax.inject.Inject

@ScreenCaptureScope
class ScreenCaptureRecordParametersRepository
@Inject
constructor(
    @ScreenCapture parameters: ScreenCaptureUiParameters.Record,
    @Application private val context: Context,
    private val userTracker: UserTracker,
) {

    private val recordingUiParameters: RecordingUiParameters = parameters.recordingUiParameters

    private val userContext: Context
        get() = context.createContextAsUser(userTracker.userHandle, 0)

    val maxFpsSupported: Boolean
        get() = context.resources.getBoolean(R.bool.config_screenRecorderHighRefreshRate)

    private val audioSourceState =
        mutableStateOf(loadAudioSource(userContext, recordingUiParameters))
    var audioSource: ScreenRecordingAudioSource
        get() = audioSourceState.value
        set(value) {
            audioSourceState.value = value
            saveAudioSource(value)
        }

    private val shouldShowTapsState =
        mutableStateOf(
            Prefs.getInt(
                userContext,
                PREF_TAPS,
                if (recordingUiParameters.touches.isEnabled) 1 else 0,
            ) == 1
        )
    var shouldShowTaps: Boolean
        get() = shouldShowTapsState.value
        set(value) {
            shouldShowTapsState.value = value
            Prefs.putInt(userContext, PREF_TAPS, if (value) 1 else 0)
        }

    var shouldShowFrontCamera: Boolean by mutableStateOf(recordingUiParameters.selfie.isEnabled)

    val blurControlSupported: Boolean
        get() = context.resources.getBoolean(R.bool.config_screenRecorderDisableBlur)

    private val keepBlurState =
        mutableStateOf(Prefs.getInt(userContext, PREF_KEEP_BLUR, 0) == 1)
    var keepBlur: Boolean
        get() = keepBlurState.value
        set(value) {
            keepBlurState.value = value
            Prefs.putInt(userContext, PREF_KEEP_BLUR, if (value) 1 else 0)
        }

    private val lowQualityState =
        mutableStateOf(
            Prefs.getInt(
                userContext,
                PREF_LOW,
                if (recordingUiParameters.lowQuality.isEnabled) 1 else 0,
            ) == 1
        )
    var lowQuality: Boolean
        get() = lowQualityState.value
        set(value) {
            lowQualityState.value = value
            Prefs.putInt(userContext, PREF_LOW, if (value) 1 else 0)
        }

    private val longerDurationState =
        mutableStateOf(
            Prefs.getInt(
                userContext,
                PREF_LONGER,
                if (recordingUiParameters.longerDuration.isEnabled) 1 else 0,
            ) == 1
        )
    var longerDuration: Boolean
        get() = longerDurationState.value
        set(value) {
            longerDurationState.value = value
            Prefs.putInt(userContext, PREF_LONGER, if (value) 1 else 0)
        }

    private val hevcState =
        mutableStateOf(
            Prefs.getInt(
                userContext,
                PREF_HEVC,
                if (recordingUiParameters.hevc.isEnabled) 1 else 0,
            ) == 1
        )
    var hevc: Boolean
        get() = hevcState.value
        set(value) {
            hevcState.value = value
            Prefs.putInt(userContext, PREF_HEVC, if (value) 1 else 0)
        }

    private val keepScreenAwakeState =
        mutableStateOf(Prefs.getInt(userContext, PREF_KEEP_AWAKE, 0) == 1)
    var keepScreenAwake: Boolean
        get() = keepScreenAwakeState.value
        set(value) {
            keepScreenAwakeState.value = value
            Prefs.putInt(userContext, PREF_KEEP_AWAKE, if (value) 1 else 0)
        }

    private val skipTimeState = mutableStateOf(Prefs.getInt(userContext, PREF_SKIP, 0) == 1)
    var skipTime: Boolean
        get() = skipTimeState.value
        set(value) {
            skipTimeState.value = value
            Prefs.putInt(userContext, PREF_SKIP, if (value) 1 else 0)
        }

    private val maxFpsState =
        mutableStateOf(Prefs.getInt(userContext, PREF_MAX_FPS, 1) == 1)
    var maxFps: Boolean
        get() = maxFpsState.value
        set(value) {
            maxFpsState.value = value
            Prefs.putInt(userContext, PREF_MAX_FPS, if (value) 1 else 0)
        }

    private fun saveAudioSource(value: ScreenRecordingAudioSource) {
        val useAudio = value != ScreenRecordingAudioSource.NONE
        Prefs.putInt(userContext, PREF_AUDIO, if (useAudio) 1 else 0)
        if (useAudio) {
            Prefs.putInt(userContext, PREF_AUDIO_SOURCE, value.ordinal)
        }
    }

    companion object {
        private const val PREF_KEEP_BLUR = "screenrecord_keep_blur"
        private const val PREF_TAPS = "screenrecord_show_taps"
        private const val PREF_LOW = "screenrecord_use_low_quality"
        private const val PREF_LONGER = "screenrecord_use_longer_timeout"
        private const val PREF_AUDIO = "screenrecord_use_audio"
        private const val PREF_AUDIO_SOURCE = "screenrecord_audio_source"
        private const val PREF_HEVC = "screenrecord_use_hevc"
        private const val PREF_KEEP_AWAKE = "screenrecord_keep_screen_awake"
        private const val PREF_SKIP = "screenrecord_skip_timer"
        private const val PREF_MAX_FPS = "screenrecord_max_fps"

        /** The options last chosen in the recording UI, for a recording started without it. */
        @JvmStatic
        fun lastParameters(userContext: Context, displayId: Int): ScreenRecordingParameters {
            val defaults = RecordingUiParameters()
            fun isOn(key: String, default: Boolean = false): Boolean =
                Prefs.getInt(userContext, key, if (default) 1 else 0) == 1
            val lowQuality = isOn(PREF_LOW, defaults.lowQuality.isEnabled)
            val maxFpsSupported =
                userContext.resources.getBoolean(R.bool.config_screenRecorderHighRefreshRate)
            return ScreenRecordingParameters(
                captureTarget = null,
                audioSource = loadAudioSource(userContext, defaults),
                displayId = displayId,
                shouldShowTaps = isOn(PREF_TAPS, defaults.touches.isEnabled),
                lowQuality = lowQuality,
                longerDuration = isOn(PREF_LONGER, defaults.longerDuration.isEnabled),
                hevc = isOn(PREF_HEVC, defaults.hevc.isEnabled),
                keepScreenAwake = isOn(PREF_KEEP_AWAKE),
                maxFps = maxFpsSupported && !lowQuality && isOn(PREF_MAX_FPS, default = true),
            )
        }

        /** Whether the recording UI was last set to start without the countdown. */
        @JvmStatic
        fun lastSkipTime(userContext: Context): Boolean =
            Prefs.getInt(userContext, PREF_SKIP, 0) == 1

        private fun loadAudioSource(
            userContext: Context,
            defaults: RecordingUiParameters,
        ): ScreenRecordingAudioSource {
            val useAudio = Prefs.getInt(userContext, PREF_AUDIO, -1)
            if (useAudio == -1) return defaultAudioSource(defaults)
            if (useAudio != 1) return ScreenRecordingAudioSource.NONE
            val pos = Prefs.getInt(userContext, PREF_AUDIO_SOURCE, 0)
            val values = ScreenRecordingAudioSource.values()
            return if (pos >= 0 && pos < values.size) values[pos]
            else ScreenRecordingAudioSource.NONE
        }

        private fun defaultAudioSource(
            parameters: RecordingUiParameters
        ): ScreenRecordingAudioSource =
            when {
                parameters.micAudio.isEnabled && parameters.deviceAudio.isEnabled ->
                    ScreenRecordingAudioSource.MIC_AND_INTERNAL

                parameters.micAudio.isEnabled -> ScreenRecordingAudioSource.MIC
                parameters.deviceAudio.isEnabled -> ScreenRecordingAudioSource.INTERNAL

                else -> ScreenRecordingAudioSource.NONE
            }
    }
}
