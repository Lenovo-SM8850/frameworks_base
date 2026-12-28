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
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.compose.animation.scene.DynamicSizeEdgeDetector
import com.android.compose.animation.scene.Edge
import com.android.compose.animation.scene.SwipeSource
import com.android.systemui.SysuiTestCase
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class QuickPulldownSwipeDetectorTest : SysuiTestCase() {

    @Test
    fun off_keepsTopEdge() {
        assertThat(source(QuickPulldownMode.Off, x = 790)).isEqualTo(Edge.Resolved.Top)
    }

    @Test
    fun end_isLastQuarter() {
        assertThat(source(QuickPulldownMode.End, x = 790)).isEqualTo(QuickPulldownArea)
        assertThat(source(QuickPulldownMode.End, x = 590)).isEqualTo(Edge.Resolved.Top)
        assertThat(source(QuickPulldownMode.End, x = 10, LayoutDirection.Rtl))
            .isEqualTo(QuickPulldownArea)
    }

    @Test
    fun start_isFirstQuarter() {
        assertThat(source(QuickPulldownMode.Start, x = 10)).isEqualTo(QuickPulldownArea)
        assertThat(source(QuickPulldownMode.Start, x = 210)).isEqualTo(Edge.Resolved.Top)
        assertThat(source(QuickPulldownMode.Start, x = 790, LayoutDirection.Rtl))
            .isEqualTo(QuickPulldownArea)
    }

    @Test
    fun anywhere_isWholeWidth() {
        assertThat(source(QuickPulldownMode.Anywhere, x = 10)).isEqualTo(QuickPulldownArea)
        assertThat(source(QuickPulldownMode.Anywhere, x = 400)).isEqualTo(QuickPulldownArea)
    }

    @Test
    fun horizontalSwipe_isLeftToDelegate() {
        assertThat(source(QuickPulldownMode.Anywhere, x = 1, orientation = Orientation.Horizontal))
            .isEqualTo(Edge.Resolved.Left)
    }

    @Test
    fun belowTopEdge_isLeftToDelegate() {
        assertThat(source(QuickPulldownMode.Anywhere, x = 400, y = 300)).isNull()
    }

    private fun source(
        mode: QuickPulldownMode,
        x: Int,
        layoutDirection: LayoutDirection = LayoutDirection.Ltr,
        orientation: Orientation = Orientation.Vertical,
        y: Int = 5,
    ): SwipeSource.Resolved? =
        QuickPulldownSwipeDetector(DynamicSizeEdgeDetector { 40 }, layoutDirection) { mode }
            .source(IntSize(800, 600), IntOffset(x, y), Density(1f), orientation)
}
