/*
 * Copyright (C) 2025-2026 AxionOS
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

package com.android.systemui.qs.panels.ui.compose

import android.content.Context
import android.content.res.Resources
import android.graphics.drawable.Drawable
import android.service.quicksettings.Tile.STATE_ACTIVE
import android.service.quicksettings.Tile.STATE_INACTIVE
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.android.compose.modifiers.thenIf
import com.android.systemui.Flags
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.qs.panels.shared.model.AxQsSpan
import com.android.systemui.qs.panels.ui.compose.infinitegrid.CommonTileDefaults
import com.android.systemui.qs.panels.ui.compose.infinitegrid.CommonTileDefaults.longPressLabelMoreDetails
import com.android.systemui.qs.panels.ui.compose.infinitegrid.TileColors
import com.android.systemui.qs.panels.ui.compose.infinitegrid.TileLabelLineBreak
import com.android.systemui.qs.panels.ui.viewmodel.AccessibilityUiState
import com.android.systemui.qs.ui.compose.borderOnFocus

val LocalTileScale = staticCompositionLocalOf { 1f }

@Composable
fun computeTileScale(): Float {
    val configuration = LocalConfiguration.current
    val density = LocalDensity.current.density
    val displayMetrics = Resources.getSystem().displayMetrics
    val physicalWidthPx = minOf(displayMetrics.widthPixels, displayMetrics.heightPixels)
    val qsRenderDensity = physicalWidthPx / 420f
    return if (configuration.smallestScreenWidthDp >= 600) {
        1.0f
    } else if (density > 0f) {
        (qsRenderDensity / density).coerceIn(0.85f, 1.15f)
    } else {
        1.0f
    }
}

object AxTileDefaults {
    val LargeIconSize = 24.dp
    val LargeIconContainerSize = 48.dp
    val IconSize = 24.dp
    val TileHeight = 72.dp
    val TileSpacing: Dp
        @Composable @ReadOnlyComposable get() = LocalModularQsLook.current.spacing
    val InactiveCornerRadius = 50.dp
    val DividerWidth = 1.dp
    val DividerHeight = 16.dp
    val IconDividerSpacing = 11.dp
    val DividerLabelSpacing = 11.dp
    val LargeTilePadding = 14.dp
    val PillIconContainerSize: Dp
        @Composable @ReadOnlyComposable get() = LocalModularQsLook.current.pillIconContainer

    val PillStartPadding: Dp
        @Composable @ReadOnlyComposable get() = LocalModularQsLook.current.pillStartPadding

    val PillLabelSpacing: Dp
        @Composable @ReadOnlyComposable get() = LocalModularQsLook.current.pillLabelSpacing

    val LargeTileEndPadding = 16.dp

    @Composable
    fun dividerColor(state: Int): Color {
        return when (state) {
            STATE_ACTIVE -> MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.2f)
            STATE_INACTIVE -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.15f)
            else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.1f)
        }
    }

    @Composable
    fun backgroundColor(): Color {
        return ModularQsColors.surface()
    }
}

/** The scale of what is in a wide tile of one row, which keeps its place in a lower tile. */
@Composable
@ReadOnlyComposable
internal fun pillContentScale(height: Dp): Float =
    minOf(LocalTileScale.current, height / AxTileDefaults.TileHeight)

/** Whether the page around a tile is the one that is shown, not one composed ahead of it. */
internal val LocalQsPageShown = staticCompositionLocalOf { { true } }

/** Scrolls a name that is longer than its space once, when it is shown. */
@Composable
internal fun Modifier.tileMarquee(isVisible: Boolean): Modifier =
    basicMarquee(iterations = if (isVisible && LocalQsPageShown.current()) 1 else 0, initialDelayMillis = 2000)

@Composable
fun AxLargeTileContent(
    label: String,
    secondaryLabel: String?,
    iconProvider: Context.() -> Icon,
    sideDrawable: Drawable?,
    colors: TileColors,
    squishiness: () -> Float,
    tileState: Int,
    span: AxQsSpan,
    modifier: Modifier = Modifier,
    isVisible: () -> Boolean = { true },
    accessibilityUiState: AccessibilityUiState? = null,
    iconShape: RoundedCornerShape = RoundedCornerShape(CommonTileDefaults.InactiveTileCornerRadius),
    textScale: () -> Float = { 1f },
    toggleClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    /** The tile, for the icon that its style may have. */
    spec: String? = null,
    isIconActive: Boolean = tileState == STATE_ACTIVE,
) {
    val scale = LocalTileScale.current
    val focusBorderColor = MaterialTheme.colorScheme.secondary
    val longPressLabel = longPressLabelMoreDetails().takeIf { onLongClick != null }
    val chipColor by
        animateColorAsState(
            targetValue = colors.iconBackground,
            label = "AxLargeTileChipColor",
        )

    if (span.rows == 1) {
        val isDualTarget = toggleClick != null
        BoxWithConstraints(modifier, Alignment.CenterStart, propagateMinConstraints = true) {
            val pillScale = pillContentScale(maxHeight)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier =
                    Modifier.padding(
                        start = AxTileDefaults.PillStartPadding * pillScale,
                        end = AxTileDefaults.LargeTileEndPadding * scale,
                    ),
            ) {
                Box(
                    modifier =
                        Modifier.size(AxTileDefaults.PillIconContainerSize * pillScale)
                            .background(chipColor, CircleShape)
                            .thenIf(isDualTarget) {
                                Modifier.borderOnFocus(color = focusBorderColor, CircleShape.topEnd)
                                    .clip(CircleShape)
                                    .combinedClickable(
                                        onClick = toggleClick!!,
                                        onLongClick = onLongClick,
                                        onLongClickLabel = longPressLabel,
                                        hapticFeedbackEnabled = !Flags.msdlFeedback(),
                                    )
                            },
                    contentAlignment = Alignment.Center,
                ) {
                    ModularTileIcon(
                        spec = spec,
                        active = isIconActive,
                        iconProvider = iconProvider,
                        color = colors.icon,
                        size = { LocalModularQsLook.current.pillIcon * pillScale },
                    )
                }

                Spacer(Modifier.width(AxTileDefaults.PillLabelSpacing * pillScale))

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.Center,
                ) {
                    // A name that wraps is cut at its end, one that has a single line scrolls.
                    val titleLines = LocalModularQsLook.current.tileTitleLines
                    val isScrolling = titleLines == 1
                    val overflow = if (isScrolling) TextOverflow.Clip else TextOverflow.Ellipsis
                    Text(
                        text = label,
                        style = MaterialTheme.typography.titleSmall.copy(lineBreak = TileLabelLineBreak),
                        color = colors.label,
                        maxLines = titleLines,
                        overflow = overflow,
                        modifier =
                            if (isScrolling) Modifier.tileMarquee(isVisible()) else Modifier,
                    )
                    if (!secondaryLabel.isNullOrBlank()) {
                        Text(
                            text = secondaryLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryLabel,
                            maxLines = 1,
                            overflow = overflow,
                            modifier =
                                if (isScrolling) Modifier.tileMarquee(isVisible()) else Modifier,
                        )
                    }
                }
            }
        }
        return
    }

    Column(
        modifier =
            modifier
                .fillMaxSize()
                .padding(AxTileDefaults.LargeTilePadding * scale),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
        ) {
            AxLargeTileIcon(
                spec = spec,
                iconProvider = iconProvider,
                colors = colors,
                scale = scale,
                toggleClick = toggleClick,
                onLongClick = onLongClick,
                isIconActive = isIconActive,
                modifier = Modifier.size(LocalModularQsLook.current.cardIconContainer * scale),
            )
        }
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall.copy(lineBreak = TileLabelLineBreak),
                color = colors.label,
                maxLines = LocalModularQsLook.current.tileTitleLines,
                overflow = TextOverflow.Ellipsis,
            )
            if (!secondaryLabel.isNullOrBlank()) {
                Text(
                    text = secondaryLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryLabel,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun AxLargeTileIcon(
    spec: String?,
    iconProvider: Context.() -> Icon,
    colors: TileColors,
    scale: Float,
    toggleClick: (() -> Unit)?,
    onLongClick: (() -> Unit)?,
    isIconActive: Boolean,
    modifier: Modifier = Modifier,
) {
    val longPressLabel = longPressLabelMoreDetails().takeIf { onLongClick != null }
    val focusBorderColor = MaterialTheme.colorScheme.secondary
    val chipColor by
        animateColorAsState(
            targetValue = colors.iconBackground,
            label = "AxLargeTileIconBackground",
        )
    Box(
        modifier =
            modifier.background(chipColor, CircleShape).thenIf(toggleClick != null) {
                Modifier.borderOnFocus(color = focusBorderColor, CircleShape.topEnd)
                    .clip(CircleShape)
                    .combinedClickable(
                        onClick = toggleClick!!,
                        onLongClick = onLongClick,
                        onLongClickLabel = longPressLabel,
                        hapticFeedbackEnabled = !Flags.msdlFeedback(),
                    )
            },
        contentAlignment = Alignment.Center,
    ) {
        ModularTileIcon(
            spec = spec,
            active = isIconActive,
            iconProvider = iconProvider,
            color = colors.icon,
            size = { LocalModularQsLook.current.pillIcon * scale },
        )
    }
}
