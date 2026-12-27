// SPDX-License-Identifier: Apache-2.0

package com.android.systemui.qs.panels.ui.compose

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.android.compose.animation.scene.content.state.TransitionState
import com.android.systemui.clock.ui.composable.Clock
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.shade.ui.viewmodel.ShadeHeaderViewModel

/** The smallest width of a large screen, in dp. */
internal const val LargeScreenWidthDp = 600

private const val MaxOneLineFontScale = 1.3f

/**
 * The time and date at the start of the panel. The date is beside the time, and under it only where
 * the font is too large for one line.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ModularQsClock(
    viewModel: ShadeHeaderViewModel,
    modifier: Modifier = Modifier,
) {
    val spacing = Arrangement.spacedBy(6.dp)
    if (LocalDensity.current.fontScale > MaxOneLineFontScale) {
        FlowRow(
            modifier,
            horizontalArrangement = spacing,
            itemVerticalAlignment = Alignment.Bottom,
        ) {
            PanelTime(viewModel, Modifier.alignByBaseline())
            PanelDate(viewModel, Modifier.alignByBaseline())
        }
    } else {
        Row(modifier, horizontalArrangement = spacing) {
            PanelTime(viewModel, Modifier.alignByBaseline())
            PanelDate(viewModel, Modifier.alignByBaseline().weight(1f, fill = false))
        }
    }
}

@Composable
private fun PanelTime(viewModel: ShadeHeaderViewModel, modifier: Modifier) {
    Clock(
        clockViewModel = viewModel.clockViewModel,
        textColor = ModularQsColors.onPanel(),
        // The panel is as wide as a phone on large screens too.
        textStyle =
            MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
        modifier =
            modifier.clickable(
                interactionSource = null,
                indication = null,
                onClick = viewModel::onClockClicked,
            ),
    )
}

@Composable
private fun PanelDate(viewModel: ShadeHeaderViewModel, modifier: Modifier) {
    val style = MaterialTheme.typography.bodyMedium
    Text(
        text = viewModel.clockViewModel.dateTexts.longerDateText,
        color = ModularQsColors.onPanel(),
        style = style,
        maxLines = 1,
        // Seconds or a long name of the day leave little room.
        autoSize = TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = style.fontSize),
        overflow = TextOverflow.Ellipsis,
        modifier =
            modifier.clickable(
                interactionSource = null,
                indication = null,
                onClick = viewModel::onDateClicked,
            ),
    )
}

/**
 * How far the way from the notifications to Quick Settings is, 1 with Quick Settings open.
 *
 * @param transition the transition of the outer scene layout
 * @param inQuickSettings what holds while there is no transition between the two
 */
internal fun quickSettingsProgress(
    transition: TransitionState.Transition?,
    inQuickSettings: Boolean,
): Float =
    when {
        transition?.isTransitioningBetween(Scenes.Shade, Scenes.QuickSettings) == true ->
            if (transition.toContent == Scenes.QuickSettings) {
                transition.progress
            } else {
                1f - transition.progress
            }
        inQuickSettings -> 1f
        else -> 0f
    }
