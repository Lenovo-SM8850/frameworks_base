// SPDX-License-Identifier: Apache-2.0

package com.android.systemui.qs.panels.ui.compose

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.android.compose.animation.scene.content.state.TransitionState
import com.android.systemui.clock.ui.composable.Clock
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.shade.ui.viewmodel.ShadeHeaderViewModel

/** The smallest width of a large screen, in dp. */
internal const val LargeScreenWidthDp = 600

/**
 * The time and date at the start of the panel, with the date beside the time or under it where
 * there is no room.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ModularQsClock(
    viewModel: ShadeHeaderViewModel,
    modifier: Modifier = Modifier,
) {
    val compact = LocalConfiguration.current.smallestScreenWidthDp < LargeScreenWidthDp
    val type = MaterialTheme.typography
    FlowRow(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 12.dp),
        itemVerticalAlignment = Alignment.Bottom,
    ) {
        Clock(
            clockViewModel = viewModel.clockViewModel,
            textColor = ModularQsColors.onPanel(),
            textStyle =
                (if (compact) type.headlineSmall else type.headlineLarge)
                    .copy(fontWeight = FontWeight.SemiBold),
            modifier =
                Modifier.clickable(
                    interactionSource = null,
                    indication = null,
                    onClick = viewModel::onClockClicked,
                ),
        )
        Text(
            text = viewModel.clockViewModel.dateTexts.longerDateText,
            color = ModularQsColors.onPanel(),
            style = if (compact) type.bodyMedium else type.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier =
                Modifier.clickable(
                        interactionSource = null,
                        indication = null,
                        onClick = viewModel::onDateClicked,
                    )
                    .padding(bottom = if (compact) 2.dp else 4.dp),
        )
    }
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
