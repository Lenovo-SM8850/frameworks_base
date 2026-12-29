// SPDX-License-Identifier: Apache-2.0
package com.android.wm.shell.pinnedlayer.phone

import android.graphics.Rect
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.wm.shell.windowdecor.dragresize.DragPositioningCallback.CTRL_TYPE_BOTTOM
import com.android.wm.shell.windowdecor.dragresize.DragPositioningCallback.CTRL_TYPE_RIGHT
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class FloatingMiniStateTest {
    private val stable = Rect(0, 100, 1200, 1900)
    private val logical = Rect(100, 200, 900, 1400)

    private val area = Rect(0, 0, 1000, 1000)
    private val mini = Rect(0, 0, 300, 400)

    private fun handleCorner(start: Rect, end: Rect, area: Rect = this.area) =
        FloatingMiniState.handleCorner(start, end, mini, area, 10, 28)

    /** A window [w] wide whose handle, the top centre, is at ([x], [y]). */
    private fun held(x: Int, y: Int, w: Int = 800) = Rect(x - w / 2, y, x + w / 2, y + 900)

    @Test fun cornerZone_isTheSnappedMiniOpenPastTheDisplayEdges() {
        val tl = FloatingMiniState.Corner.TOP_LEFT
        val br = FloatingMiniState.Corner.BOTTOM_RIGHT
        assertThat(FloatingMiniState.inCornerZone(309, 409, mini, area, tl, 10)).isTrue()
        assertThat(FloatingMiniState.inCornerZone(310, 409, mini, area, tl, 10)).isFalse()
        assertThat(FloatingMiniState.inCornerZone(309, 410, mini, area, tl, 10)).isFalse()
        assertThat(FloatingMiniState.inCornerZone(-500, -500, mini, area, tl, 10)).isTrue()
        assertThat(FloatingMiniState.inCornerZone(690, 590, mini, area, br, 10)).isTrue()
        assertThat(FloatingMiniState.inCornerZone(689, 590, mini, area, br, 10)).isFalse()
        assertThat(FloatingMiniState.inCornerZone(1500, 1500, mini, area, br, 10)).isTrue()
    }

    @Test fun handleCorner_needsTheHandleInsideTheZoneNotTheWindowEdges() {
        // The window edges reach every corner, but the handle is at the top centre.
        val end = Rect(0, 0, 1000, 1000)
        assertThat(handleCorner(Rect(100, 100, 900, 900), end)).isNull()
        assertThat(handleCorner(Rect(100, 100, 900, 900), held(200, 300)))
            .isEqualTo(FloatingMiniState.Corner.TOP_LEFT)
        assertThat(handleCorner(Rect(100, 100, 900, 900), held(800, 300)))
            .isEqualTo(FloatingMiniState.Corner.TOP_RIGHT)
        assertThat(handleCorner(Rect(100, 100, 900, 900), held(200, 700)))
            .isEqualTo(FloatingMiniState.Corner.BOTTOM_LEFT)
        assertThat(handleCorner(Rect(100, 100, 900, 900), held(800, 700)))
            .isEqualTo(FloatingMiniState.Corner.BOTTOM_RIGHT)
    }

    @Test fun handleCorner_countsAHandleBeyondTheDisplayEdge() {
        val start = Rect(100, 100, 900, 900)
        assertThat(handleCorner(start, held(-300, -200)))
            .isEqualTo(FloatingMiniState.Corner.TOP_LEFT)
        assertThat(handleCorner(start, held(1400, 1300)))
            .isEqualTo(FloatingMiniState.Corner.BOTTOM_RIGHT)
    }

    @Test fun handleCorner_startedInsideTheZoneNeedsTravelTowardTheCorner() {
        val start = held(200, 300)
        assertThat(handleCorner(start, Rect(start).apply { offset(10, 10) })).isNull()
        assertThat(handleCorner(start, Rect(start).apply { offset(30, 0) })).isNull()
        assertThat(handleCorner(start, Rect(start).apply { offset(-14, -14) }))
            .isEqualTo(FloatingMiniState.Corner.TOP_LEFT)
        assertThat(handleCorner(start, Rect(start).apply { offset(-27, 0) })).isNull()
        assertThat(handleCorner(start, Rect(start).apply { offset(-28, 0) }))
            .isEqualTo(FloatingMiniState.Corner.TOP_LEFT)
        // Entering the zone from outside needs no travel beyond reaching it.
        assertThat(handleCorner(held(500, 500), held(200, 300)))
            .isEqualTo(FloatingMiniState.Corner.TOP_LEFT)
    }

    @Test fun handleCorner_overlappingZonesPickTheNearestStableCorner() {
        val area = Rect(0, 0, 500, 500)
        // The mini is wider and taller than half the area, so all zones overlap at the centre.
        val start = Rect(0, 0, 100, 100)
        assertThat(handleCorner(start, held(100, 100), area)).isEqualTo(FloatingMiniState.Corner.TOP_LEFT)
        assertThat(handleCorner(start, held(400, 100), area)).isEqualTo(FloatingMiniState.Corner.TOP_RIGHT)
        assertThat(handleCorner(start, held(100, 400), area)).isEqualTo(FloatingMiniState.Corner.BOTTOM_LEFT)
        assertThat(handleCorner(start, held(400, 400), area)).isEqualTo(FloatingMiniState.Corner.BOTTOM_RIGHT)
    }

    @Test fun handleCorner_emptyInputsHaveNoCorner() {
        val start = Rect(100, 100, 900, 900)
        assertThat(handleCorner(start, Rect())).isNull()
        assertThat(handleCorner(start, held(200, 300), Rect())).isNull()
    }

    @Test fun cornerThreshold_requiresBothEdgesAndIncludesBoundary() {
        assertThat(FloatingMiniState.corner(Rect(48, 148, 648, 1048), stable, 48))
            .isEqualTo(FloatingMiniState.Corner.TOP_LEFT)
        assertThat(FloatingMiniState.corner(Rect(49, 148, 649, 1048), stable, 48)).isNull()
        assertThat(FloatingMiniState.corner(Rect(0, 600, 600, 1500), stable, 48)).isNull()
        assertThat(FloatingMiniState.corner(Rect(552, 952, 1152, 1852), stable, 48))
            .isEqualTo(FloatingMiniState.Corner.BOTTOM_RIGHT)
    }

    @Test fun miniSize_targetsDisplayShortSideAndSnapsInsideMargin() {
        val scale = FloatingMiniState.scale(logical, stable, 1200, 8)
        assertThat(scale).isWithin(.0001f).of(.45f)
        val sized = FloatingMiniState.sized(logical, scale, 100, 200)
        assertThat(sized.width()).isEqualTo(360)
        assertThat(sized.height()).isEqualTo(540)
        assertThat(FloatingMiniState.snap(sized, stable, FloatingMiniState.Corner.TOP_LEFT, 8))
            .isEqualTo(Rect(8, 108, 368, 648))
        assertThat(FloatingMiniState.snap(sized, stable, FloatingMiniState.Corner.BOTTOM_RIGHT, 8))
            .isEqualTo(Rect(832, 1352, 1192, 1892))
        assertThat(logical).isEqualTo(Rect(100, 200, 900, 1400))
    }

    @Test fun miniSize_extremeAspectFitsStableArea() {
        val tall = Rect(0, 0, 300, 3000)
        val scale = FloatingMiniState.scale(tall, stable, 1200, 8)
        val sized = FloatingMiniState.sized(tall, scale, 8, 108)
        assertThat(stable.contains(sized)).isTrue()
        assertThat(sized.height()).isEqualTo(1784)
    }

    @Test fun restoreGeometry_isCopiedAndKeptAcrossMiniMovesAndStash() {
        val state = FloatingMiniState()
        val normal = Rect(200, 300, 800, 1200)
        val restore = FloatingMiniState.Restore(normal, logical, .75f)
        val entry = state.enter(10, 1, restore, Rect(8, 108, 368, 648), .45f)
        normal.offset(500, 500)
        entry.bounds.offset(200, 200)
        entry.edge = FloatingMiniState.Edge.LEFT
        state.enter(10, 1, FloatingMiniState.Restore(Rect(), Rect(), 1f), Rect(), 1f)
        assertThat(entry.restore.bounds).isEqualTo(Rect(200, 300, 800, 1200))
        assertThat(entry.restore.logical).isEqualTo(logical)
        assertThat(entry.restore.scale).isEqualTo(.75f)
        assertThat(state.canRemember(10, 1)).isFalse()
        assertThat(state.canRemember(11, 1)).isTrue()
        state.remove(10, 1)
        assertThat(state.canRemember(10, 1)).isTrue()
    }

    @Test fun stashThreshold_hasHysteresisAndKeepsVisibleStripOnHorizontalEdges() {
        assertThat(FloatingMiniState.stashEdge(Rect(-216, 300, 144, 840), stable))
            .isEqualTo(FloatingMiniState.Edge.NONE)
        assertThat(FloatingMiniState.stashEdge(Rect(-217, 300, 143, 840), stable))
            .isEqualTo(FloatingMiniState.Edge.LEFT)
        assertThat(FloatingMiniState.canUnstash(Rect(-180, 300, 180, 840), stable,
            FloatingMiniState.Edge.LEFT)).isFalse()
        assertThat(FloatingMiniState.canUnstash(Rect(-179, 300, 181, 840), stable,
            FloatingMiniState.Edge.LEFT)).isTrue()
        for (edge in FloatingMiniState.Edge.entries.filter { it != FloatingMiniState.Edge.NONE }) {
            val stashed = FloatingMiniState.stash(Rect(200, 300, 560, 840), stable, edge, 28)
            val intersection = Rect(stashed)
            assertThat(intersection.intersect(stable)).isTrue()
            if (edge == FloatingMiniState.Edge.LEFT || edge == FloatingMiniState.Edge.RIGHT) {
                assertThat(intersection.width()).isEqualTo(28)
            } else assertThat(intersection.height()).isEqualTo(28)
        }
    }

    @Test fun rotationRefit_keepsStashEdgeAndUserIsolation() {
        val state = FloatingMiniState()
        val restore = FloatingMiniState.Restore(Rect(200, 300, 800, 1200), logical, .75f)
        val entry = state.enter(10, 1, restore, Rect(-332, 300, 28, 840), .45f)
        entry.edge = FloatingMiniState.Edge.LEFT
        val rotated = Rect(0, 100, 1900, 1200)
        val refit = FloatingMiniState.refit(entry.bounds, stable, rotated)
        val stashed = FloatingMiniState.stash(refit, rotated, entry.edge, 28)
        assertThat(stashed.right).isEqualTo(28)
        assertThat(stashed.top).isAtLeast(rotated.top)
        assertThat(stashed.bottom).isAtMost(rotated.bottom)
        assertThat(state.get(11, 1)).isNull()
        state.removeUser(11)
        assertThat(state.get(10, 1)).isSameInstanceAs(entry)
    }

    @Test fun dynamicResizeFloor_keepsLogicalBoundsAtLimitAndCommitsPastLimit() {
        val start = Rect(200, 300, 800, 1200)
        val scale = FloatingMiniState.scale(logical, stable, 1200, 8)
        val atLimit = FloatingWindowGeometry.scaledCorner(start, logical, stable,
            CTRL_TYPE_BOTTOM or CTRL_TYPE_RIGHT, -240f, -360f, 10, 10, minimumScale = scale)
        assertThat(atLimit.scale).isWithin(.001f).of(.45f)
        assertThat(atLimit.logical).isEqualTo(logical)
        assertThat(atLimit.commitsBounds).isFalse()
        val beyond = FloatingWindowGeometry.scaledCorner(start, logical, stable,
            CTRL_TYPE_BOTTOM or CTRL_TYPE_RIGHT, -320f, -480f, 10, 10,
            minimumScale = scale, minimumVisibleShortSide = 360)
        assertThat(beyond.commitsBounds).isTrue()
        assertThat(beyond.atMinimum).isTrue()
        assertThat(beyond.visible.width()).isEqualTo(360)
        assertThat(beyond.visible.height()).isEqualTo(540)
        assertThat(beyond.scale).isGreaterThan(.45f)
    }
    @Test fun releaseBeyondCorner_stillSelectsCornerAndNormalReleaseClamps() {
        val area = Rect(0, 54, 2560, 1420)
        val released = Rect(2190, 27, 2849, 1082)
        assertThat(FloatingMiniState.corner(released, area, 48))
            .isEqualTo(FloatingMiniState.Corner.TOP_RIGHT)
        assertThat(FloatingMiniState.clamp(Rect(2300, 300, 2959, 1355), area))
            .isEqualTo(Rect(1901, 300, 2560, 1355))
    }

    @Test fun topAndBottomPushOut_neverStashAndRefitFullyInside() {
        for (bounds in listOf(Rect(300, -400, 660, 140), Rect(300, 1800, 660, 2340))) {
            assertThat(FloatingMiniState.stashEdge(bounds, stable)).isEqualTo(FloatingMiniState.Edge.NONE)
            assertThat(stable.contains(FloatingMiniState.clamp(bounds, stable, 8))).isTrue()
        }
    }

    @Test fun tidy_threeWindowsChooseNearestCornerAndStackVertically() {
        val occupied = mutableListOf<Rect>()
        repeat(3) {
            occupied += requireNotNull(FloatingMiniState.tidyBounds(Rect(600, 120, 1200, 1020),
                Rect(0, 0, 360, 540), stable, 8, occupied))
        }
        assertThat(occupied).containsExactly(Rect(832, 108, 1192, 648),
            Rect(832, 656, 1192, 1196), Rect(832, 1204, 1192, 1744)).inOrder()
    }

    @Test fun tidy_usesHorizontalEdgeAfterVerticalEdgeFills() {
        val area = Rect(0, 0, 1000, 800)
        val occupied = listOf(Rect(690, 10, 990, 310), Rect(690, 320, 990, 620))
        assertThat(FloatingMiniState.tidyBounds(Rect(700, 20, 990, 310),
            Rect(0, 0, 300, 300), area, 10, occupied)).isEqualTo(Rect(380, 10, 680, 310))
    }

    @Test fun tidy_fullCornerEdgesFallBackToAnotherCorner() {
        val area = Rect(0, 0, 1000, 800)
        val occupied = listOf(Rect(490, 10, 990, 310), Rect(690, 320, 990, 790),
            Rect(10, 10, 480, 310))
        val target = requireNotNull(FloatingMiniState.tidyBounds(Rect(700, 20, 990, 310),
            Rect(0, 0, 300, 300), area, 10, occupied))
        assertThat(target).isEqualTo(Rect(380, 490, 680, 790))
        occupied.forEach { assertThat(Rect.intersects(target, it)).isFalse() }
    }

    @Test fun clampAndSnap_shrinkOversizedBoundsAtTheirRatio() {
        val area = Rect(0, 0, 360, 700)
        val oversized = Rect(0, 0, 500, 600)
        assertThat(FloatingMiniState.clamp(oversized, area, 8)).isEqualTo(Rect(0, 8, 360, 440))
        assertThat(area.contains(FloatingMiniState.snap(oversized, area,
            FloatingMiniState.Corner.BOTTOM_RIGHT, 8))).isTrue()
    }
}
