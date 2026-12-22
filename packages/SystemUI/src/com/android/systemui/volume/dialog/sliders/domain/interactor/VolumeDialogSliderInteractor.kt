/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.systemui.volume.dialog.sliders.domain.interactor

import android.media.AudioManager
import com.android.settingslib.volume.shared.model.AudioStream
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.plugins.VolumeDialogController
import com.android.systemui.statusbar.policy.domain.interactor.ZenModeInteractor
import com.android.systemui.statusbar.policy.domain.model.ZenModeInfo
import com.android.systemui.volume.dialog.dagger.scope.VolumeDialog
import com.android.systemui.volume.dialog.domain.interactor.VolumeDialogStateInteractor
import com.android.systemui.volume.dialog.shared.model.VolumeDialogStreamModel
import com.android.systemui.volume.dialog.sliders.dagger.VolumeDialogSliderScope
import com.android.systemui.volume.dialog.sliders.domain.model.VolumeDialogSliderType
import javax.inject.Inject
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext

/** Operates a state of particular slider of the Volume Dialog. */
@VolumeDialogSliderScope
class VolumeDialogSliderInteractor
@Inject
constructor(
    private val sliderType: VolumeDialogSliderType,
    @Background private val backgroundContext: CoroutineContext,
    @VolumeDialog private val coroutineScope: CoroutineScope,
    volumeDialogStateInteractor: VolumeDialogStateInteractor,
    private val volumeDialogController: VolumeDialogController,
    zenModeInteractor: ZenModeInteractor,
) {

    /** The mode that blocks the stream, or null when none does. */
    val blockingZenMode: Flow<ZenModeInfo?> =
        if (zenModeInteractor.canBeBlockedByZenMode(sliderType)) {
            zenModeInteractor.activeModesBlockingStream(AudioStream(sliderType.audioStream)).map {
                it.main
            }
        } else {
            flowOf(null)
        }
    val isDisabledByZenMode: Flow<Boolean> = blockingZenMode.map { it != null }
    val slider: Flow<VolumeDialogStreamModel> =
        volumeDialogStateInteractor.volumeDialogState
            .mapNotNull {
                it.streamModels[sliderType.audioStream]?.run {
                    if (level < levelMin || level > levelMax) {
                        copy(level = level.coerceIn(levelMin, levelMax))
                    } else {
                        this
                    }
                }
            }
            .stateIn(coroutineScope, SharingStarted.Eagerly, null)
            .filterNotNull()

    /**
     * Mutes the stream, or unmutes it at the level it had, or at [level] when that was the lowest.
     * The ring slider goes between the ringer modes instead, and so does the notification slider
     * while the ringer mode is what mutes it.
     */
    suspend fun setMuted(audioManager: AudioManager, muted: Boolean, level: Int?) {
        val stream = sliderType.audioStream
        withContext(backgroundContext) {
            val byRingerMode =
                stream == AudioManager.STREAM_RING ||
                    (stream == AudioManager.STREAM_NOTIFICATION &&
                        !muted &&
                        audioManager.ringerModeInternal != AudioManager.RINGER_MODE_NORMAL)
            if (byRingerMode) {
                volumeDialogController.setRingerMode(
                    when {
                        !muted -> AudioManager.RINGER_MODE_NORMAL
                        volumeDialogController.hasVibrator() -> AudioManager.RINGER_MODE_VIBRATE
                        else -> AudioManager.RINGER_MODE_SILENT
                    },
                    false,
                )
            } else {
                audioManager.adjustStreamVolume(
                    stream,
                    if (muted) AudioManager.ADJUST_MUTE else AudioManager.ADJUST_UNMUTE,
                    0,
                )
            }
            if (!muted && level != null) {
                volumeDialogController.setStreamVolume(stream, level, true)
            }
            volumeDialogController.setActiveStream(stream, true)
        }
    }

    suspend fun setStreamVolume(userLevel: Int) {
        withContext(backgroundContext) {
            with(volumeDialogController) {
                setStreamVolume(sliderType.audioStream, userLevel, true)
                setActiveStream(sliderType.audioStream, true)
            }
        }
    }
}

private fun ZenModeInteractor.canBeBlockedByZenMode(sliderType: VolumeDialogSliderType): Boolean {
    return sliderType is VolumeDialogSliderType.Stream &&
        canBeBlockedByZenMode(AudioStream(sliderType.audioStream))
}
