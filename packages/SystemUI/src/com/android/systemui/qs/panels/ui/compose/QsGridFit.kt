// SPDX-License-Identifier: Apache-2.0

package com.android.systemui.qs.panels.ui.compose

import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged

/**
 * The room that a scrolling host has for its tile grid: its own height less what everything else in
 * it takes, so that the result does not depend on the rows of the grid.
 */
@Stable
class QsGridFit {
    var viewportHeightPx by mutableIntStateOf(0)
    var contentHeightPx by mutableIntStateOf(0)
    var gridHeightPx by mutableIntStateOf(0)

    /** Height in pixels for the grid with its pager footer or dots, 0 until it is measured. */
    val availableHeightPx: Int
        get() =
            if (viewportHeightPx > 0 && contentHeightPx > 0 && gridHeightPx > 0) {
                (viewportHeightPx - (contentHeightPx - gridHeightPx)).coerceAtLeast(0)
            } else {
                0
            }
}

/** The fit of the host, null where the grid has to use its configured rows. */
val LocalQsGridFit = compositionLocalOf<QsGridFit?> { null }

/** For the scroll container, ahead of its scroll modifier: reports the height that it may take. */
fun Modifier.qsGridViewport(fit: QsGridFit?): Modifier =
    if (fit == null) {
        this
    } else {
        layout { measurable, constraints ->
            if (constraints.hasBoundedHeight) fit.viewportHeightPx = constraints.maxHeight
            val placeable = measurable.measure(constraints)
            layout(placeable.width, placeable.height) { placeable.place(0, 0) }
        }
    }

/** For the scrolled content, behind the scroll modifier: reports the height that it takes. */
fun Modifier.qsGridContent(fit: QsGridFit?): Modifier =
    if (fit == null) this else onSizeChanged { fit.contentHeightPx = it.height }

internal fun fitGridRows(availableHeightPx: Int, rowHeightPx: Int, rowSpacingPx: Int): Int {
    if (availableHeightPx <= 0 || rowHeightPx <= 0) return 0
    val step = rowHeightPx + rowSpacingPx
    if (step <= 0) return 0
    return ((availableHeightPx + rowSpacingPx) / step).coerceAtLeast(0)
}
