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

package com.android.systemui.volume.dialog.sliders.ui.viewmodel

import android.content.Context
import android.media.AudioManager
import android.widget.Toast
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventType
import com.android.internal.logging.UiEventLogger
import com.android.systemui.res.R
import com.android.systemui.util.time.SystemClock
import com.android.systemui.volume.Events
import com.android.systemui.volume.dialog.dagger.scope.VolumeDialog
import com.android.systemui.volume.dialog.domain.interactor.VolumeDialogVisibilityInteractor
import com.android.systemui.volume.dialog.shared.VolumeDialogLogger
import com.android.systemui.volume.dialog.shared.model.VolumeDialogStreamModel
import com.android.systemui.volume.dialog.shared.model.streamLabel
import com.android.systemui.volume.dialog.sliders.dagger.VolumeDialogSliderScope
import com.android.systemui.volume.dialog.sliders.domain.interactor.VolumeDialogSliderInputEventsInteractor
import com.android.systemui.volume.dialog.sliders.domain.interactor.VolumeDialogSliderInteractor
import com.android.systemui.volume.dialog.sliders.domain.model.VolumeDialogSliderType
import com.android.systemui.volume.dialog.sliders.shared.model.SliderInputEvent
import com.android.systemui.volume.dialog.ui.VolumeDialogUiEvent
import javax.inject.Inject
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/*
 This prevents volume slider updates while user interacts with it. This is needed due to the
 flawed VolumeDialogControllerImpl. It has a single threaded message queue that handles all state
 updates and doesn't skip sequential updates of the same stream. This leads to a bottleneck when
 user rigorously adjusts the slider.

 Remove this when getting rid of the VolumeDialogControllerImpl as this doesn't happen in the
 Volume Panel that uses the new coroutine-backed AudioRepository.
*/
// TODO(b/375355785) remove this
private const val VOLUME_UPDATE_GRACE_PERIOD = 1000

@VolumeDialogSliderScope
class VolumeDialogSliderViewModel
@Inject
constructor(
    private val context: Context,
    private val sliderType: VolumeDialogSliderType,
    private val interactor: VolumeDialogSliderInteractor,
    private val visibilityInteractor: VolumeDialogVisibilityInteractor,
    @VolumeDialog private val coroutineScope: CoroutineScope,
    private val volumeDialogSliderIconProvider: VolumeDialogSliderIconProvider,
    private val inputEventsInteractor: VolumeDialogSliderInputEventsInteractor,
    private val systemClock: SystemClock,
    private val logger: VolumeDialogLogger,
    private val uiEventLogger: UiEventLogger,
) {

    /** The last level above the lowest one. */
    private var audibleLevel: Int? = null
    private val userVolumeUpdates = MutableStateFlow<VolumeUpdate?>(null)
    private val model: Flow<VolumeDialogStreamModel> = interactor.slider

    val state: Flow<VolumeDialogSliderStateModel> =
        combine(
                interactor.blockingZenMode,
                model,
                model.flatMapLatest { streamModel ->
                    with(streamModel) {
                        val isMuted = muteSupported && muted
                        when (sliderType) {
                            is VolumeDialogSliderType.Stream ->
                                volumeDialogSliderIconProvider.getStreamIcon(
                                    stream = sliderType.audioStream,
                                    level = level,
                                    levelMin = levelMin,
                                    levelMax = levelMax,
                                    isMuted = isMuted,
                                    isRoutedToBluetooth = routedToBluetooth,
                                )
                            is VolumeDialogSliderType.RemoteMediaStream -> {
                                volumeDialogSliderIconProvider.getCastIcon(isMuted)
                            }
                            is VolumeDialogSliderType.AudioSharingStream -> {
                                volumeDialogSliderIconProvider.getAudioSharingIcon(isMuted)
                            }
                        }
                    }
                },
                userVolumeUpdates,
            ) { blockingZenMode, model, icon, currentVolumeUpdate ->
                if (!model.muted && model.level > model.levelMin) audibleLevel = model.level
                val isInGracePeriod =
                    currentVolumeUpdate != null &&
                        getTimestampMillis() - currentVolumeUpdate.timestampMillis <
                            VOLUME_UPDATE_GRACE_PERIOD
                val isMinimumVolume = model.levelMin == currentVolumeUpdate?.level
                VolumeDialogSliderStateModel(
                    value =
                        if (currentVolumeUpdate != null && isInGracePeriod) {
                            if (isMinimumVolume) {
                                model.levelMin.toFloat()
                            } else {
                                currentVolumeUpdate.volume
                            }
                        } else {
                            if (model.muted) {
                                model.levelMin.toFloat()
                            } else {
                                model.level.toFloat()
                            }
                        },
                    isDisabled = blockingZenMode != null,
                    valueRange = model.levelMin.toFloat()..model.levelMax.toFloat(),
                    icon = icon,
                    label = model.streamLabel(context),
                    isMutable =
                        model.muteSupported && sliderType is VolumeDialogSliderType.Stream,
                    disabledMessage =
                        blockingZenMode?.let {
                            context.getString(R.string.stream_unavailable_by_modes, it.name)
                        },
                )
            }
            .stateIn(coroutineScope, SharingStarted.Eagerly, null)
            .filterNotNull()

    init {
        userVolumeUpdates
            .map { it?.level }
            .distinctUntilChanged()
            .filterNotNull()
            .onEach { volume ->
                interactor.setStreamVolume(volume)
                Events.writeEvent(Events.EVENT_TOUCH_LEVEL_CHANGED, model.first().stream, volume)
            }
            .launchIn(coroutineScope)
    }

    fun setStreamVolume(volume: Float, fromUser: Boolean) {
        if (fromUser) {
            visibilityInteractor.resetDismissTimeout()
            userVolumeUpdates.value =
                VolumeUpdate(volume = volume, timestampMillis = getTimestampMillis())
        }
    }

    /** Mutes the stream, or brings back the level it had before. */
    fun toggleMute() {
        coroutineScope.launch {
            val current = model.first()
            val muted = current.muted || current.level <= current.levelMin
            visibilityInteractor.resetDismissTimeout()
            // Without this the slider stays at the dragged value for the grace period.
            userVolumeUpdates.value = null
            interactor.setMuted(
                context.getSystemService(AudioManager::class.java)!!,
                !muted,
                // A muted stream still has the level from before.
                if (current.level > current.levelMin) null
                else audibleLevel ?: (current.levelMin + 1),
            )
        }
    }

    /** Tells why the slider does not move. */
    fun showDisabledMessage(message: String) {
        visibilityInteractor.resetDismissTimeout()
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }

    fun onSliderDragStarted() {
        uiEventLogger.log(VolumeDialogUiEvent.VOLUME_DIALOG_SLIDER_STARTED_TRACKING_TOUCH)
    }

    fun onSliderDragFinished() {
        uiEventLogger.log(VolumeDialogUiEvent.VOLUME_DIALOG_SLIDER_STOPPED_TRACKING_TOUCH)
    }

    fun onSliderChangeFinished(volume: Float) {
        logger.onVolumeSliderAdjustmentFinished(
            volume = volume.roundToInt(),
            stream = sliderType.audioStream,
        )
    }

    fun onTouchEvent(pointerEvent: PointerEvent) {
        val position: Offset = pointerEvent.changes.first().position
        when (pointerEvent.type) {
            PointerEventType.Press ->
                inputEventsInteractor.onTouchEvent(
                    SliderInputEvent.Touch.Start(position.x, position.y)
                )

            PointerEventType.Move ->
                inputEventsInteractor.onTouchEvent(
                    SliderInputEvent.Touch.Move(position.x, position.y)
                )

            PointerEventType.Scroll ->
                inputEventsInteractor.onTouchEvent(
                    SliderInputEvent.Touch.Move(position.x, position.y)
                )

            PointerEventType.Release ->
                inputEventsInteractor.onTouchEvent(
                    SliderInputEvent.Touch.End(position.x, position.y)
                )
        }
    }

    private fun getTimestampMillis(): Long = systemClock.uptimeMillis()

    private data class VolumeUpdate(val volume: Float, val timestampMillis: Long) {

        val level: Int
            get() = volume.roundToInt()
    }
}
