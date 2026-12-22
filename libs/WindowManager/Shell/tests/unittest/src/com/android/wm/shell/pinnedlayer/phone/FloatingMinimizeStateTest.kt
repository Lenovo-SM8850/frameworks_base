// SPDX-License-Identifier: Apache-2.0
package com.android.wm.shell.pinnedlayer.phone

import android.graphics.Rect
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class FloatingMinimizeStateTest {
    @Test fun minimize_snapshotsBoundsAndPreservesOrder() {
        val state = FloatingMinimizeState()
        val bounds = Rect(100, 100, 500, 900)
        state.minimize(1, 0, bounds, true, .25f)
        state.minimize(2, 10, bounds, false, .75f)
        bounds.setEmpty()
        assertThat(state.entries.keys.toList()).containsExactly(1, 2).inOrder()
        assertThat(state.entries[1]!!.bounds).isEqualTo(Rect(100, 100, 500, 900))
        assertThat(state.entries[2]!!.userId).isEqualTo(10)
    }

    @Test fun show_revealsWaitingHandlesOnceAndSurvivesRepeatedMinimize() {
        val state = FloatingMinimizeState()
        state.minimize(1, 0, Rect(), true, .5f)
        state.minimize(2, 0, Rect(), true, .5f)
        assertThat(state.entries.getValue(1).shown).isFalse()
        assertThat(state.show(listOf(1, 9))).isTrue()
        assertThat(state.show(listOf(1))).isFalse()
        assertThat(state.entries.getValue(2).shown).isFalse()
        state.minimize(1, 0, Rect(), false, .5f)
        assertThat(state.entries.getValue(1).shown).isTrue()
        state.remove(1)
        state.minimize(1, 0, Rect(), true, .5f)
        assertThat(state.entries.getValue(1).shown).isFalse()
        // A waiting handle already keeps its place in the stack.
        assertThat(state.positions(state.entries.values.toList(), Rect(0, 0, 1200, 1900),
            1200, 48, 24, 8).keys).containsExactly(1, 2)
    }

    @Test fun move_updatesEdgeAndRelativePositionAndClamps() {
        val state = FloatingMinimizeState()
        state.minimize(1, 0, Rect(0, 0, 400, 800), true, .3f)
        state.move(1, false, .8f)
        assertThat(state.entries[1]!!.right).isFalse()
        assertThat(state.entries[1]!!.fractionY).isEqualTo(.8f)
        state.move(1, true, 2f)
        assertThat(state.entries[1]!!.fractionY).isEqualTo(1f)
    }

    @Test fun restoreOrClose_removesOnlyThatHandleAndReturnsBounds() {
        val state = FloatingMinimizeState()
        val bounds = Rect(100, 100, 500, 900)
        for (id in 1..6) state.minimize(id, 0, bounds, true, .5f)
        val restored = state.remove(1)!!
        assertThat(restored.bounds).isEqualTo(bounds)
        assertThat(state.entries.keys).containsExactly(2, 3, 4, 5, 6)
        assertThat(state.remove(1)).isNull()
    }

    @Test fun stackPositions_separatesHandlesWithIdenticalRequestedPositions() {
        val state = FloatingMinimizeState()
        for (id in 1..5) state.minimize(id, 0, Rect(0, 0, 400, 800), true, .5f)
        val positions = state.stackPositions(state.entries.values.toList(), 100, 900, 48, 56)
        assertThat(positions.zipWithNext().all { (a, b) -> b - a >= 56 }).isTrue()
        assertThat(positions.first()).isAtLeast(100)
        assertThat(positions.last() + 48).isAtMost(900)
    }

    @Test fun stackPositions_packsWithinSmallDisplayAndKeepsRelativeState() {
        val state = FloatingMinimizeState()
        for (id in 1..5) state.minimize(id, 0, Rect(0, 0, 400, 800), true, .9f)
        val positions = state.stackPositions(state.entries.values.toList(), 0, 150, 48, 56)
        assertThat(positions.zipWithNext().all { (a, b) -> b > a }).isTrue()
        assertThat(positions.first()).isAtLeast(0)
        assertThat(positions.last() + 48).isAtMost(150)
        assertThat(state.entries.values.all { it.fractionY == .9f }).isTrue()
    }

    @Test fun positions_keepClearOfOccupiedEdgeAndReturnWhenItFrees() {
        val state = FloatingMinimizeState()
        val stable = Rect(0, 100, 1200, 1900)
        for (id in 1..4) state.minimize(id, 0, Rect(), true, .5f)
        state.minimize(5, 0, Rect(), false, .5f)
        val free = state.positions(state.entries.values.toList(), stable, 1200, 48, 24, 8)
        val bar = Rect(1100, 900, 1200, 1100)
        state.occupied = bar
        val moved = state.positions(state.entries.values.toList(), stable, 1200, 48, 24, 8)
        (1..4).forEach { id ->
            val bounds = moved.getValue(id)
            assertThat(bounds.bottom <= bar.top - 8 || bounds.top >= bar.bottom + 8).isTrue()
            assertThat(bounds.left).isEqualTo(1176)
            (1..4).filter { it != id }.forEach {
                assertThat(Rect.intersects(bounds, moved.getValue(it))).isFalse()
            }
        }
        // The other edge is unaffected.
        assertThat(moved.getValue(5)).isEqualTo(free.getValue(5))
        state.occupied = null
        assertThat(state.positions(state.entries.values.toList(), stable, 1200, 48, 24, 8))
            .isEqualTo(free)
    }

    @Test fun positions_overlapOccupiedEdgeOnlyWithoutRoomBesideIt() {
        val state = FloatingMinimizeState()
        val stable = Rect(0, 0, 1200, 300)
        for (id in 1..3) state.minimize(id, 0, Rect(), true, .5f)
        state.occupied = Rect(1100, 60, 1200, 180)
        val packed = state.positions(state.entries.values.toList(), stable, 1200, 48, 24, 8)
        // One fits above and two below, though all prefer the middle.
        assertThat((1..3).map { packed.getValue(it).top }).containsExactly(4, 188, 244).inOrder()
        state.occupied = Rect(1100, 20, 1200, 280)
        val whole = state.positions(state.entries.values.toList(), stable, 1200, 48, 24, 8)
        state.occupied = null
        assertThat(whole)
            .isEqualTo(state.positions(state.entries.values.toList(), stable, 1200, 48, 24, 8))
    }

    @Test fun drop_interiorPersistsBothAxesAndKeepsRestoreBounds() {
        val state = FloatingMinimizeState()
        val restore = Rect(100, 100, 500, 900)
        state.minimize(1, 0, restore, true, .5f)
        val stable = Rect(40, 100, 1160, 1900)
        val dropped = Rect(500, 400, 548, 448)
        state.drop(1, dropped, state.entries.values.toList(), stable, 1200, 48, 24, 8, 48)
        val entry = state.entries.getValue(1)
        assertThat(entry.fractionX).isNotNull()
        assertThat(state.positions(listOf(entry), stable, 1200, 48, 24, 8)[1]).isEqualTo(dropped)
        state.minimize(1, 0, restore, true, .5f)
        assertThat(state.handleBounds(state.entries.getValue(1), stable, 1200, 48, 24))
            .isEqualTo(dropped)
        assertThat(state.remove(1)!!.bounds).isEqualTo(restore)
    }

    @Test fun drop_edgeThresholdSnapsHalfHiddenWhileJustOutsideStaysFree() {
        val state = FloatingMinimizeState()
        val stable = Rect(0, 100, 1200, 1900)
        state.minimize(1, 0, Rect(), true, .5f)
        fun drop(left: Int): Boolean {
            return state.drop(1, Rect(left, 300, left + 48, 348), state.entries.values.toList(),
                stable, 1200, 48, 24, 8, 48)
        }
        assertThat(drop(24)).isTrue()
        assertThat(state.entries.getValue(1).fractionX).isNull()
        assertThat(state.handleBounds(state.entries.getValue(1), stable, 1200, 48, 24))
            .isEqualTo(Rect(-24, 300, 24, 348))
        assertThat(drop(25)).isFalse()
        assertThat(state.entries.getValue(1).fractionX).isNotNull()
        assertThat(state.handleBounds(state.entries.getValue(1), stable, 1200, 48, 24))
            .isEqualTo(Rect(25, 300, 73, 348))
        drop(1128)
        assertThat(state.entries.getValue(1).fractionX).isNull()
        assertThat(state.entries.getValue(1).right).isTrue()
        assertThat(state.handleBounds(state.entries.getValue(1), stable, 1200, 48, 24))
            .isEqualTo(Rect(1176, 300, 1224, 348))
    }

    @Test fun touchBounds_reachInwardWithoutCoveringNeighbours() {
        val state = FloatingMinimizeState()
        val stable = Rect(0, 100, 1200, 1900)
        state.minimize(1, 0, Rect(), true, .5f)
        state.minimize(2, 0, Rect(), true, .5f)
        state.minimize(3, 0, Rect(), false, .5f)
        state.minimize(4, 0, Rect(), true, .5f)
        state.entries.getValue(4).fractionX = .5f
        val positions = state.positions(state.entries.values.toList(), stable, 1200, 48, 24, 8)
        fun touch(id: Int, at: Map<Int, Rect> = positions) =
            state.touchBounds(state.entries.getValue(id), at, 16)
        val right = positions.getValue(1)
        assertThat(touch(1)).isEqualTo(Rect(right.left - 16, right.top, right.right, right.bottom))
        assertThat(Rect.intersects(touch(1), touch(2))).isFalse()
        assertThat(touch(3).right).isEqualTo(positions.getValue(3).right + 16)
        assertThat(touch(3).left).isEqualTo(positions.getValue(3).left)
        // Free handles keep their size, and stop an edge handle from reaching over them.
        assertThat(touch(4)).isEqualTo(positions.getValue(4))
        val near = Rect(right.left - 56, right.top + 10, right.left - 8, right.bottom + 10)
        assertThat(touch(1, positions + (4 to near)).left).isEqualTo(near.right)
    }

    @Test fun drag_edgeHandleSlidesAlongItsEdgeUntilPulledInward() {
        val state = FloatingMinimizeState()
        val stable = Rect(0, 100, 1200, 1900)
        state.minimize(1, 0, Rect(), true, .5f)
        state.minimize(2, 0, Rect(), false, .5f)
        val right = state.entries.getValue(1)
        val left = state.entries.getValue(2)
        assertThat(state.leavesEdge(right, -36, 36)).isFalse()
        assertThat(state.leavesEdge(right, -37, 36)).isTrue()
        assertThat(state.leavesEdge(right, 200, 36)).isFalse()
        assertThat(state.leavesEdge(left, 37, 36)).isTrue()
        assertThat(state.leavesEdge(left, -200, 36)).isFalse()
        val start = state.handleBounds(right, stable, 1200, 48, 24)
        val docked = state.dragBounds(start, -30, 40, true)
        assertThat(state.visibleDragBounds(docked, true, stable))
            .isEqualTo(Rect(1176, start.top + 40, 1224, start.top + 88))
        assertThat(state.visibleDragBounds(state.dragBounds(start, 0, 5000, true), true, stable))
            .isEqualTo(Rect(1176, 1852, 1224, 1900))
        assertThat(state.visibleDragBounds(state.dragBounds(start, -10, 40, false), false, stable))
            .isEqualTo(Rect(1152, start.top + 40, 1200, start.top + 88))
        right.fractionX = .5f
        assertThat(state.leavesEdge(right, -200, 36)).isFalse()
    }

    @Test fun drop_offsetsCollisionsWithFreeAndEdgeHandles() {
        val state = FloatingMinimizeState()
        val stable = Rect(0, 100, 1200, 1900)
        for (id in 1..6) state.minimize(id, 0, Rect(), false, .5f)
        state.drop(2, Rect(25, 976, 73, 1024), state.entries.values.take(2),
            stable, 1200, 48, 24, 8, 48)
        assertThat(state.handleBounds(state.entries.getValue(2), stable, 1200, 48, 24).left)
            .isEqualTo(32)
        for (id in 3..6) state.drop(id, Rect(500, 500, 548, 548), state.entries.values.toList(),
            stable, 1200, 48, 24, 8, 48)
        val positions = state.positions(state.entries.values.toList(), stable, 1200, 48, 24, 8)
        state.entries.values.filter { it.fractionX != null }.forEach { entry ->
            val bounds = positions.getValue(entry.taskId)
            assertThat(stable.contains(bounds)).isTrue()
            positions.filterKeys { it != entry.taskId }.values.forEach { other ->
                assertThat(Rect.intersects(bounds, Rect(other).apply { inset(-8, -8) })).isFalse()
            }
        }
    }

    @Test fun freePositions_dropGapBeforeAllowingOverlapOnSmallDisplay() {
        val state = FloatingMinimizeState()
        for (id in 1..2) {
            state.minimize(id, 0, Rect(), true, 0f)
            state.entries.getValue(id).fractionX = 0f
        }
        val stable = Rect(0, 0, 96, 48)
        val positions = state.positions(state.entries.values.toList(), stable, 96, 48, 24, 8)
        assertThat(positions.getValue(1)).isEqualTo(Rect(0, 0, 48, 48))
        assertThat(positions.getValue(2)).isEqualTo(Rect(48, 0, 96, 48))
        assertThat(Rect.intersects(positions.getValue(1), positions.getValue(2))).isFalse()
    }

    @Test fun freePosition_clampsToSafeAreaAndRescalesAcrossRotation() {
        val state = FloatingMinimizeState()
        val stable = Rect(40, 100, 1160, 1900)
        state.minimize(1, 0, Rect(100, 100, 500, 900), true, .5f)
        state.drop(1, Rect(500, -500, 548, -452), state.entries.values.toList(),
            stable, 1200, 48, 24, 8, 48)
        assertThat(state.entries.getValue(1).fractionY).isEqualTo(0f)
        assertThat(state.handleBounds(state.entries.getValue(1), stable, 1200, 48, 24).top)
            .isEqualTo(stable.top)
        state.drop(1, Rect(576, 976, 624, 1024), state.entries.values.toList(),
            stable, 1200, 48, 24, 8, 48)
        val entry = state.entries.getValue(1)
        assertThat(entry.fractionX).isEqualTo(.5f)
        assertThat(entry.fractionY).isEqualTo(.5f)
        val rotated = Rect(100, 40, 1900, 1160)
        val position = state.positions(listOf(entry), rotated, 2000, 48, 24, 8).getValue(1)
        assertThat(position).isEqualTo(Rect(976, 576, 1024, 624))
        assertThat(rotated.contains(position)).isTrue()
        assertThat(entry.fractionX).isEqualTo(.5f)
        assertThat(entry.fractionY).isEqualTo(.5f)
        state.move(1, false, .7f)
        assertThat(entry.fractionX).isNull()
    }

    @Test fun rotation_keepsNormalizedPositionAndAcceptsRefittedBounds() {
        val state = FloatingMinimizeState()
        state.minimize(1, 0, Rect(0, 0, 400, 800), true, .7f)
        state.entries[1]!!.bounds.set(200, 100, 1000, 500)
        assertThat(state.entries[1]!!.fractionY).isEqualTo(.7f)
        assertThat(state.remove(1)!!.bounds).isEqualTo(Rect(200, 100, 1000, 500))
    }
}
