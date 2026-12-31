/*
 * Copyright (C) 2026 RisingOS Revived Android Project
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

package com.android.systemui.synkaeon.scene.shade

import android.content.Context
import android.graphics.drawable.Drawable
import android.provider.Settings
import com.android.systemui.android.header.StatusBarHeaderMachine
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.shade.ShadeDisplayAware
import com.android.systemui.tuner.TunerService
import com.android.systemui.utils.coroutines.flow.conflatedCallbackFlow
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** The QS header image options, as the legacy NotificationPanelViewController read them. */
data class QsHeaderImageConfig(
    val isEnabled: Boolean = false,
    /** Height of the image in dp. */
    val heightDp: Int = DEFAULT_HEIGHT_DP,
    /** 0 (no shadow) to 255 (image hidden). */
    val shadow: Int = 0,
    /** Zoom on top of the centre crop, 1 to 4. */
    val zoom: Float = 1f,
    /** Which part of the overflow is shown, 0 (left) to 1 (right). */
    val positionX: Float = 0.5f,
    /** Which part of the overflow is shown, 0 (top) to 1 (bottom). */
    val positionY: Float = 0.5f,
) {
    companion object {
        const val DEFAULT_HEIGHT_DP = 142
    }
}

/** The image to show and whether it must replace the previous one without a cross-fade. */
data class QsHeaderImage(val drawable: Drawable?, val force: Boolean)

/**
 * QS header image ("custom header") for the scene container. The images still come from
 * [StatusBarHeaderMachine] and its providers; this only turns its observer callbacks and the
 * header settings into flows for the shade scenes.
 */
@SysUISingleton
class QsHeaderImageInteractor
@Inject
constructor(
    @ShadeDisplayAware private val context: Context,
    @Application applicationScope: CoroutineScope,
    private val tunerService: TunerService,
) {
    private val headerMachine by lazy { StatusBarHeaderMachine(context) }

    /** Shared by all panels, so that the animation carries over between them. */
    val player = QsHeaderImagePlayer()

    val config: StateFlow<QsHeaderImageConfig> =
        conflatedCallbackFlow {
                var current = QsHeaderImageConfig()
                val tunable =
                    TunerService.Tunable { key, newValue ->
                        current =
                            when (key) {
                                STATUS_BAR_CUSTOM_HEADER ->
                                    current.copy(
                                        isEnabled =
                                            TunerService.parseIntegerSwitch(newValue, false)
                                    )
                                STATUS_BAR_CUSTOM_HEADER_HEIGHT ->
                                    current.copy(
                                        heightDp =
                                            TunerService.parseInteger(
                                                newValue,
                                                QsHeaderImageConfig.DEFAULT_HEIGHT_DP,
                                            )
                                    )
                                STATUS_BAR_CUSTOM_HEADER_SHADOW ->
                                    current.copy(
                                        shadow =
                                            TunerService.parseInteger(newValue, 0).coerceIn(0, 255)
                                    )
                                STATUS_BAR_CUSTOM_HEADER_ZOOM ->
                                    current.copy(
                                        zoom = TunerService.parseInteger(newValue, 100) / 100f
                                    )
                                STATUS_BAR_CUSTOM_HEADER_POSITION_X ->
                                    current.copy(
                                        positionX = TunerService.parseInteger(newValue, 500) / 1000f
                                    )
                                STATUS_BAR_CUSTOM_HEADER_POSITION_Y ->
                                    current.copy(
                                        positionY = TunerService.parseInteger(newValue, 500) / 1000f
                                    )
                                else -> current
                            }
                        trySend(current)
                    }
                tunerService.addTunable(
                    tunable,
                    STATUS_BAR_CUSTOM_HEADER,
                    STATUS_BAR_CUSTOM_HEADER_HEIGHT,
                    STATUS_BAR_CUSTOM_HEADER_SHADOW,
                    STATUS_BAR_CUSTOM_HEADER_ZOOM,
                    STATUS_BAR_CUSTOM_HEADER_POSITION_X,
                    STATUS_BAR_CUSTOM_HEADER_POSITION_Y,
                )
                awaitClose { tunerService.removeTunable(tunable) }
            }
            .stateIn(applicationScope, SharingStarted.Eagerly, QsHeaderImageConfig())

    /**
     * The current header image. It stays loaded while the option is on: decoding it only once the
     * shade opens is too late for the first half of the animation.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    val image: StateFlow<QsHeaderImage> =
        config
            .map { it.isEnabled }
            .distinctUntilChanged()
            .flatMapLatest { isEnabled -> if (isEnabled) headerImages() else flowOf(NO_IMAGE) }
            .stateIn(applicationScope, SharingStarted.Eagerly, NO_IMAGE)

    private fun headerImages(): Flow<QsHeaderImage> = conflatedCallbackFlow {
        var last: Drawable? = null
        val observer =
            object : StatusBarHeaderMachine.IStatusBarHeaderMachineObserver {
                override fun updateHeader(headerImage: Drawable?, force: Boolean) {
                    last = headerImage
                    trySend(QsHeaderImage(headerImage, force))
                }

                override fun disableHeader() {
                    last = null
                    trySend(QsHeaderImage(null, force = true))
                }

                override fun refreshHeader() {
                    trySend(QsHeaderImage(last, force = true))
                }
            }
        headerMachine.addObserver(observer)
        headerMachine.updateEnablement()
        awaitClose { headerMachine.removeObserver(observer) }
    }

    private companion object {
        val NO_IMAGE = QsHeaderImage(null, force = true)
        const val STATUS_BAR_CUSTOM_HEADER = "system:" + Settings.System.STATUS_BAR_CUSTOM_HEADER
        const val STATUS_BAR_CUSTOM_HEADER_HEIGHT =
            "system:" + Settings.System.STATUS_BAR_CUSTOM_HEADER_HEIGHT
        const val STATUS_BAR_CUSTOM_HEADER_SHADOW =
            "system:" + Settings.System.STATUS_BAR_CUSTOM_HEADER_SHADOW
        const val STATUS_BAR_CUSTOM_HEADER_ZOOM =
            "system:" + Settings.System.STATUS_BAR_CUSTOM_HEADER_ZOOM
        const val STATUS_BAR_CUSTOM_HEADER_POSITION_X =
            "system:" + Settings.System.STATUS_BAR_CUSTOM_HEADER_POSITION_X
        const val STATUS_BAR_CUSTOM_HEADER_POSITION_Y =
            "system:" + Settings.System.STATUS_BAR_CUSTOM_HEADER_POSITION_Y
    }
}
