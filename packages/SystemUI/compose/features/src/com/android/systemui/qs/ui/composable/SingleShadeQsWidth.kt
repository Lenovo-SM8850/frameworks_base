// SPDX-License-Identifier: Apache-2.0

package com.android.systemui.qs.ui.composable

import android.content.res.Configuration
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.android.systemui.res.R

/**
 * On a large screen, gives the panel of the combined shade the width that it has at the side of the
 * screen, in the middle. Content that has a [contentPadding] of its own gets that much more.
 */
@Composable
fun Modifier.singleShadeQsWidth(contentPadding: Dp = 0.dp): Modifier {
    if (LocalConfiguration.current.smallestScreenWidthDp < LARGE_SCREEN_WIDTH_DP) return this
    val width =
        dimensionResource(R.dimen.overlay_panel_width) -
            QuickSettingsShade.Dimensions.HorizontalPadding * 2 +
            contentPadding * 2
    return fillMaxWidth().wrapContentWidth(Alignment.CenterHorizontally).width(width)
}

/**
 * On a large screen, gives a card between the panel and the notifications of the combined shade the
 * width of the notifications, which NotificationStackScrollLayout sets by the same rule.
 */
@Composable
fun Modifier.singleShadeNotificationWidth(): Modifier {
    val configuration = LocalConfiguration.current
    if (configuration.smallestScreenWidthDp < LARGE_SCREEN_WIDTH_DP) return this
    val resources = LocalResources.current
    // In whole pixels like there, for the same rounding.
    val sidePadding = resources.getDimensionPixelSize(R.dimen.notification_side_paddings_single)
    // The list of notifications has a margin of its own around that padding.
    val margin = resources.getDimensionPixelSize(R.dimen.notification_panel_margin_horizontal)
    val innerWidth = LocalWindowInfo.current.containerSize.width - (margin + sidePadding) * 2
    val widthPx =
        if (configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) {
            // Notifications leave a small tile free at each side.
            val tileMargin = resources.getDimensionPixelOffset(R.dimen.qs_tile_margin_horizontal)
            innerWidth - (innerWidth + tileMargin) / 8 * 2
        } else {
            innerWidth
        }
    val width = with(LocalDensity.current) { widthPx.toDp() }
    return fillMaxWidth()
        .wrapContentWidth(Alignment.CenterHorizontally, unbounded = true)
        .requiredWidth(width)
}

private const val LARGE_SCREEN_WIDTH_DP = 600
