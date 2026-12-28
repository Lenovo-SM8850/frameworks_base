/*
 * SPDX-FileCopyrightText: Evolution X
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.synkaeon.scene.shade

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import com.android.compose.animation.scene.Edge
import com.android.compose.animation.scene.SwipeSource
import com.android.compose.animation.scene.SwipeSourceDetector

/** The part of the top edge from which a swipe down opens Quick Settings directly. */
data object QuickPulldownArea : SwipeSource, SwipeSource.Resolved {
    override fun resolve(layoutDirection: LayoutDirection): SwipeSource.Resolved = this
}

/**
 * Detects vertical swipes that start in [QuickPulldownArea] of the top edge, and leaves the others to [delegate].
 *
 * @param mode returns the current mode, [QuickPulldownMode.Off] where the scene has no quick
 *   pulldown.
 */
class QuickPulldownSwipeDetector(
    private val delegate: SwipeSourceDetector,
    private val layoutDirection: LayoutDirection,
    private val mode: () -> QuickPulldownMode,
) : SwipeSourceDetector {
    override fun source(
        layoutSize: IntSize,
        position: IntOffset,
        density: Density,
        orientation: Orientation,
    ): SwipeSource.Resolved? {
        val source = delegate.source(layoutSize, position, density, orientation)
        return if (source == Edge.Resolved.Top && isInArea(layoutSize.width, position.x)) {
            QuickPulldownArea
        } else {
            source
        }
    }

    private fun isInArea(width: Int, x: Int): Boolean {
        val fromStart = if (layoutDirection == LayoutDirection.Ltr) x else width - x
        return when (mode()) {
            QuickPulldownMode.Off -> false
            QuickPulldownMode.Start -> fromStart < width * SIDE_FRACTION
            QuickPulldownMode.End -> fromStart > width * (1 - SIDE_FRACTION)
            QuickPulldownMode.Anywhere -> true
        }
    }

    private companion object {
        /** The part of the width that belongs to a side, as in the legacy shade. */
        const val SIDE_FRACTION = 0.25f
    }
}
