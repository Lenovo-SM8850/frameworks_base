// SPDX-License-Identifier: Apache-2.0

package com.android.systemui.qs.panels.ui.compose

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.android.compose.animation.scene.ContentScope
import com.android.systemui.brightness.ui.viewmodel.BrightnessSliderViewModel
import com.android.systemui.qs.panels.shared.model.AxQsControl
import com.android.systemui.qs.panels.shared.model.BrightnessSliderPosition
import com.android.systemui.qs.panels.shared.model.QsSliderPlacement
import com.android.systemui.qs.panels.shared.model.QsSliderSettings
import com.android.systemui.qs.panels.ui.viewmodel.AxQsViewModel
import com.android.systemui.volume.panel.component.volume.slider.ui.viewmodel.AudioStreamSliderViewModel

/** The slider settings, for everything that a modular panel draws. */
val LocalQsSliderSettings = staticCompositionLocalOf { QsSliderSettings() }

/**
 * The slim sliders of [placement] at the [position] side of the tiles, if that is where they are.
 *
 * @param width the width of the tiles
 * @param collapsed whether this is the panel above the notifications of the combined shade
 */
@Composable
internal fun ContentScope.AxQsSlimSliders(
    position: BrightnessSliderPosition,
    placement: QsSliderPlacement,
    width: Dp,
    axQsViewModel: AxQsViewModel,
    brightnessSliderViewModel: BrightnessSliderViewModel,
    volumeSliderViewModel: AudioStreamSliderViewModel,
    collapsed: Boolean,
) {
    if (placement.position != position || !placement.brightness && !placement.volume) return
    val style = axQsViewModel.style

    @Composable
    fun Slider(control: AxQsControl, modifier: Modifier, content: @Composable () -> Unit) {
        AxQsElement(CONTROL_ELEMENTS.getValue(control), modifier.height(SlimSliderHeight)) {
            Box { content() }
        }
    }

    @Composable
    fun Brightness(modifier: Modifier) {
        Slider(AxQsControl.BRIGHTNESS_HORIZONTAL, modifier) {
            AxQsBrightnessControl(
                vertical = false,
                verticalStyle = style.sliderStyle,
                viewModel = brightnessSliderViewModel,
                entranceProgress = { 1f },
                modifier = Modifier.fillMaxSize(),
            )
            if (collapsed && style.collapsedPanel) {
                AxQsSliderDetailsButton(
                    viewModel = brightnessSliderViewModel,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }

    @Composable
    fun Volume(modifier: Modifier) {
        Slider(AxQsControl.VOLUME_HORIZONTAL, modifier) {
            AxQsVolumeControl(
                vertical = false,
                verticalStyle = style.sliderStyle,
                viewModel = volumeSliderViewModel,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }

    if (placement.brightness && placement.volume && placement.beside) {
        Row(
            modifier = Modifier.width(width),
            horizontalArrangement = Arrangement.spacedBy(SlimSliderSpacing),
        ) {
            Brightness(Modifier.weight(1f))
            Volume(Modifier.weight(1f))
        }
    } else {
        if (placement.brightness) Brightness(Modifier.width(width))
        if (placement.volume) Volume(Modifier.width(width))
    }
}

private val SlimSliderHeight = 48.dp
private val SlimSliderSpacing = 12.dp
