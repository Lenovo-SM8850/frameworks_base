// SPDX-License-Identifier: Apache-2.0
package com.android.wm.shell.pinnedlayer.phone

import android.animation.Animator
import android.animation.ValueAnimator
import android.graphics.Point
import android.graphics.Rect
import android.testing.TestableLooper
import android.util.Pair
import android.view.Choreographer
import android.view.SurfaceControl
import android.view.WindowManager.TRANSIT_CHANGE
import android.window.TransitionInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.TestRunningTaskInfoBuilder
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.common.DisplayLayout
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.clearInvocations
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@SmallTest
@TestableLooper.RunWithLooper
@RunWith(AndroidJUnit4::class)
class FloatingMiniControllerTest : ShellTestCase() {
    private val active = mutableListOf<Harness>()

    @org.junit.After
    fun clearInteractions() { active.forEach { it.controller.remove(it.task) } }
    private inner class Harness(val nextTransaction: SurfaceControl.Transaction? = null) {
        val organizer = mock<ShellTaskOrganizer>()
        val displays = mock<DisplayController>()
        val layout = mock<DisplayLayout>()
        val choreographer = mock<Choreographer>()
        val transaction = mock<SurfaceControl.Transaction>()
        val animator = mock<ValueAnimator>()
        val leash = mock<SurfaceControl>()
        val state = FloatingMiniState()
        val normal = Rect(100, 200, 700, 1100)
        val task = TestRunningTaskInfoBuilder().setTaskId(42).setDisplayId(0)
            .setBounds(Rect(0, 0, 800, 1200)).build().apply {
                isFloatingWindow = true
                floatingWindowScale = .45f
                floatingWindowPosition.set(8, 108)
                positionInParent = Point(8, 108)
            }
        val changes = mutableListOf<android.app.TaskInfo>()
        var allocations = 0
        lateinit var animatorListener: Animator.AnimatorListener
        lateinit var updateListener: ValueAnimator.AnimatorUpdateListener
        val controller: FloatingMiniController

        init {
            active += this
            whenever(organizer.initialTasks).thenReturn(listOf(Pair(task, leash)))
            whenever(organizer.getRunningTasks(0)).thenReturn(arrayListOf(task))
            whenever(displays.getDisplayLayout(0)).thenReturn(layout)
            val displayContext = mock<android.content.Context>()
            val resources = mock<android.content.res.Resources>()
            whenever(displayContext.resources).thenReturn(resources)
            whenever(resources.displayMetrics).thenReturn(android.util.DisplayMetrics().apply { density = 1f })
            whenever(resources.getDimensionPixelSize(com.android.wm.shell.R.dimen.handle_zone_mini_edge))
                .thenReturn(28)
            whenever(displays.getDisplayContext(0)).thenReturn(displayContext)
            whenever(layout.width()).thenReturn(1200)
            whenever(layout.height()).thenReturn(1920)
            doAnswer { it.getArgument<Rect>(0).set(0, 100, 1200, 1900); null }
                .whenever(layout).getStableBounds(any())
            whenever(leash.isValid).thenReturn(true)
            whenever(transaction.setMatrix(any(), any(), any(), any(), any())).thenReturn(transaction)
            whenever(transaction.setPosition(any(), any(), any())).thenReturn(transaction)
            whenever(transaction.setWindowCrop(any(), any<Int>(), any<Int>())).thenReturn(transaction)
            whenever(transaction.setCornerRadius(any(), any())).thenReturn(transaction)
            whenever(transaction.setFrameTimeline(any())).thenReturn(transaction)
            doAnswer { animatorListener = it.getArgument(0); null }.whenever(animator).addListener(any())
            doAnswer { updateListener = it.getArgument(0); null }.whenever(animator).addUpdateListener(any())
            doAnswer {
                if (::animatorListener.isInitialized) {
                    animatorListener.onAnimationCancel(animator)
                    animatorListener.onAnimationEnd(animator)
                }
                null
            }.whenever(animator).cancel()
            state.enter(task.userId, task.taskId,
                FloatingMiniState.Restore(normal, Rect(0, 0, 800, 1200), .75f),
                task.presentationBounds, .45f)
            controller = FloatingMiniController(organizer, displays, state, { choreographer },
                { if (allocations++ == 0) transaction else nextTransaction ?: transaction }, { animator }) { changes += it }
        }

        fun interrupt(mode: Int = TRANSIT_CHANGE): TransitionInfo.Change {
            val change = TransitionInfo.Change(task.token, leash).apply {
                taskInfo = task
                this.mode = mode
                setStartFloatingWindowBounds(task.presentationBounds)
            }
            val info = TransitionInfo(mode, 0).apply { addChange(change) }
            controller.onTransitionReady(info, transaction, transaction)
            return change
        }
    }

    @Test fun taskInfo_positionOnlyOverwriteRestoresStashedPresentation() {
        val h = Harness()
        val entry = requireNotNull(h.state.get(h.task.userId, h.task.taskId))
        entry.bounds.offsetTo(-332, 108)
        entry.edge = FloatingMiniState.Edge.LEFT
        h.task.floatingWindowPosition.set(420, 600)
        h.task.floatingWindowScale = .75f

        h.controller.onTaskInfoChanged(h.task)

        val wct = argumentCaptor<android.window.WindowContainerTransaction>()
        verify(h.organizer).applyTransaction(wct.capture())
        val change = requireNotNull(wct.firstValue.changes[h.task.token.asBinder()])
        assertThat(change.floatingWindowPosition).isEqualTo(Point(-332, 108))
        assertThat(change.floatingWindowScale).isEqualTo(.45f)
        assertThat(entry.edge).isEqualTo(FloatingMiniState.Edge.LEFT)
    }

    @Test fun launcherTransition_keepsSavedMiniTransformInBothTransactions() {
        val h = Harness()
        val entry = requireNotNull(h.state.get(h.task.userId, h.task.taskId))
        entry.bounds.offsetTo(-332, 108)
        entry.edge = FloatingMiniState.Edge.LEFT
        h.task.floatingWindowPosition.set(420, 600)
        h.task.positionInParent = Point(420, 600)

        h.interrupt()

        assertThat(h.task.floatingWindowPosition).isEqualTo(Point(-332, 108))
        assertThat(h.task.positionInParent).isEqualTo(Point(-332, 108))
        verify(h.transaction, times(2)).setPosition(h.leash, -332f, 108f)
    }

    @Test fun captionDrag_largeWindowEdgesAtACornerDoNotEnterMiniWithTheHandleOutsideTheZone() {
        val h = Harness()
        h.state.remove(h.task.userId, h.task.taskId)
        h.task.configuration.windowConfiguration.setBounds(Rect(0, 0, 2242, 1401))
        h.task.floatingWindowScale = 1f
        h.task.floatingWindowPosition.set(179, 73)
        whenever(h.layout.width()).thenReturn(2560)
        whenever(h.layout.height()).thenReturn(1600)
        doAnswer { it.getArgument<Rect>(0).set(0, 0, 2560, 1600); null }
            .whenever(h.layout).getStableBounds(any())
        val start = Rect(179, 73, 2421, 1474)
        val end = Rect(329, 183, 2571, 1584)
        assertThat(h.controller.getDragTarget(h.task, start, end)).isNull()

        assertThat(h.controller.onDragEnded(h.task, start, end,
            android.graphics.PointF(150f, 110f))).isFalse()

        assertThat(h.state.get(h.task.userId, h.task.taskId)).isNull()
        verify(h.animator, never()).start()
    }

    @Test fun captionDrag_handleInsideACornerZoneEntersMiniAtThatCorner() {
        for (right in listOf(false, true)) {
            val h = Harness()
            h.state.remove(h.task.userId, h.task.taskId)
            h.task.floatingWindowScale = .75f
            h.task.floatingWindowPosition.set(100, 200)
            // The mini is 360x540: the bottom zones start at y 1352, x below 368 or from 832.
            val end = if (right) Rect(600, 1352, 1200, 2252) else Rect(-100, 1352, 500, 2252)
            val start = Rect(100, 200, 700, 1100)
            val travel = android.graphics.PointF(if (right) 500f else -200f, 1152f)

            val preview = requireNotNull(h.controller.getDragTarget(h.task, start, end))
            assertThat(h.controller.acceptsCaptionDrop(h.task, start, end, travel)).isTrue()
            assertThat(h.controller.onDragEnded(h.task, start, end, travel)).isTrue()

            val corner = if (right) FloatingMiniState.Corner.BOTTOM_RIGHT
                else FloatingMiniState.Corner.BOTTOM_LEFT
            assertThat(preview.corner).isEqualTo(corner)
            assertThat(requireNotNull(h.state.get(h.task.userId, h.task.taskId)).bounds)
                .isEqualTo(preview.bounds)
            verify(h.animator).start()
            h.animatorListener.onAnimationEnd(h.animator)
        }
    }

    @Test fun captionDrag_handleBeyondTheDisplayEdgeAtACornerEntersMini() {
        val h = Harness()
        h.state.remove(h.task.userId, h.task.taskId)
        h.task.floatingWindowScale = .75f
        val start = Rect(100, 200, 700, 1100)
        val end = Rect(1100, 1500, 1700, 2400)
        assertThat(requireNotNull(h.controller.getDragTarget(h.task, start, end)).corner)
            .isEqualTo(FloatingMiniState.Corner.BOTTOM_RIGHT)
        assertThat(h.controller.onDragEnded(h.task, start, end)).isTrue()
    }

    @Test fun captionDrag_startedInsideTheZoneNeedsTravelTowardTheCorner() {
        val h = Harness()
        h.state.remove(h.task.userId, h.task.taskId)
        h.task.floatingWindowScale = .75f
        val travel = android.graphics.PointF(0f, 0f)
        // Parked with the handle in the top-left zone: H0 is (250, 200).
        val start = Rect(-50, 200, 550, 1100)
        val away = Rect(start).apply { offset(20, 20) }
        val nudge = Rect(start).apply { offset(-14, -13) }
        val toward = Rect(start).apply { offset(-14, -14) }
        for (end in listOf(away, nudge)) {
            assertThat(h.controller.getDragTarget(h.task, start, end)).isNull()
            assertThat(h.controller.acceptsCaptionDrop(h.task, start, end, travel)).isFalse()
            assertThat(h.controller.onDragEnded(h.task, start, end, travel)).isFalse()
        }
        val preview = requireNotNull(h.controller.getDragTarget(h.task, start, toward))
        assertThat(preview.corner).isEqualTo(FloatingMiniState.Corner.TOP_LEFT)
        assertThat(h.controller.acceptsCaptionDrop(h.task, start, toward, travel)).isTrue()
        assertThat(h.controller.onDragEnded(h.task, start, toward, travel)).isTrue()
    }

    @Test fun cornerDropRestore_leavesExpandedGeometryAvailableForCornerResize() {
        val h = Harness()
        h.state.remove(h.task.userId, h.task.taskId)
        h.task.floatingWindowScale = .75f
        h.task.floatingWindowPosition.set(100, 200)
        val start = Rect(h.task.presentationBounds)
        val end = Rect(600, 1352, 1200, 2252)
        assertThat(h.controller.onDragEnded(h.task, start, end,
            android.graphics.PointF(500f, 1152f))).isTrue()
        h.animatorListener.onAnimationEnd(h.animator)
        h.controller.restore(h.task)
        h.animatorListener.onAnimationEnd(h.animator)
        val restored = h.changes.last()
        assertThat(h.state.get(h.task.userId, h.task.taskId)).isNull()
        assertThat(restored.floatingWindowScale).isEqualTo(.75f)
        // The restored corner sits at the stable bottom-right, so only the top-left has room.
        val resized = FloatingWindowGeometry.presetCorner(restored.presentationBounds,
            restored.configuration.windowConfiguration.bounds, Rect(0, 100, 1200, 1900),
            com.android.wm.shell.windowdecor.dragresize.DragPositioningCallback.CTRL_TYPE_LEFT or
                com.android.wm.shell.windowdecor.dragresize.DragPositioningCallback.CTRL_TYPE_TOP,
            -100f, -150f, 100, 100)
        assertThat(resized.visible).isNotEqualTo(restored.presentationBounds)
    }

    @Test fun largeCaptionDrag_previewAndReleaseShareTheHandleDecision() {
        val h = Harness()
        h.state.remove(h.task.userId, h.task.taskId)
        h.task.configuration.windowConfiguration.setBounds(Rect(0, 0, 1000, 1200))
        h.task.floatingWindowScale = 1f
        h.task.floatingWindowPosition.set(100, 300)
        val start = Rect(h.task.presentationBounds)
        // The edges reach the bottom-right corner, the handle (690, 690) is far from it.
        val early = Rect(190, 690, 1190, 1890)
        assertThat(h.controller.getDragTarget(h.task, start, early)).isNull()
        assertThat(h.controller.acceptsCaptionDrop(h.task, start, early, null)).isFalse()
        assertThat(h.controller.onDragEnded(h.task, start, early,
            android.graphics.PointF(10f, 10f))).isFalse()
        // The mini is 360x432: the bottom-right zone is x from 832 and y from 1460.
        val end = Rect(500, 1460, 1500, 2660)
        val preview = requireNotNull(h.controller.getDragTarget(h.task, start, end))
        assertThat(h.controller.acceptsCaptionDrop(h.task, start, end,
            android.graphics.PointF(400f, 1160f))).isTrue()
        assertThat(h.controller.onDragEnded(h.task, start, end,
            android.graphics.PointF(400f, 1160f))).isTrue()
        assertThat(requireNotNull(h.state.get(h.task.userId, h.task.taskId)).bounds)
            .isEqualTo(preview.bounds)
    }

    @Test fun miniPinch_rendersTiltAndForcedCancelRestoresUprightMini() =
        androidx.test.internal.runner.junit4.statement.UiThreadStatement.runOnUiThread {
            val h = Harness()
            val context = androidx.test.core.app.ApplicationProvider
                .getApplicationContext<android.content.Context>()
            whenever(h.displays.getDisplayContext(0)).thenReturn(context)
            assertThat(h.controller.beginPinch(h.task, 300f, 400f, 500f)).isTrue()
            h.controller.movePinch(h.task, 300f, 400f, 500f, 13f)
            val frame = org.mockito.kotlin.argumentCaptor<Choreographer.FrameCallback>()
            verify(h.choreographer).postFrameCallback(frame.capture())
            frame.firstValue.doFrame(0)
            val c = kotlin.math.cos(Math.toRadians(13.0)).toFloat()
            val s = kotlin.math.sin(Math.toRadians(13.0)).toFloat()
            verify(h.transaction).setMatrix(h.leash, .45f * c, .45f * s, -.45f * s, .45f * c)
            h.controller.cancel(h.task)
            verify(h.transaction).setMatrix(h.leash, .45f, 0f, 0f, .45f)
            assertThat(h.state.get(h.task.userId, h.task.taskId)!!.bounds)
                .isEqualTo(Rect(8, 108, 368, 648))
            assertThat(h.controller.isAnimating(h.task)).isFalse()
        }

    @Test fun miniPinch_oldResetCannotDrawOrFinishTheNextOwner() =
        androidx.test.internal.runner.junit4.statement.UiThreadStatement.runOnUiThread {
            val next = mock<SurfaceControl.Transaction>()
            whenever(next.setMatrix(any(), any(), any(), any(), any())).thenReturn(next)
            whenever(next.setPosition(any(), any(), any())).thenReturn(next)
            whenever(next.setWindowCrop(any(), any<Int>(), any<Int>())).thenReturn(next)
            whenever(next.setCornerRadius(any(), any())).thenReturn(next)
            whenever(next.setFrameTimeline(any())).thenReturn(next)
            val h = Harness(next)
            val context = androidx.test.core.app.ApplicationProvider
                .getApplicationContext<android.content.Context>()
            whenever(h.displays.getDisplayContext(0)).thenReturn(context)
            assertThat(h.controller.beginPinch(h.task, 300f, 400f, 500f)).isTrue()
            h.controller.movePinch(h.task, 300f, 400f, 500f, 13f)
            val frames = h.controller.javaClass.getDeclaredField("dragFrames")
                .apply { isAccessible = true }.get(h.controller) as Map<*, *>
            val frame = frames.values.single()!!
            val rotation = frame.javaClass.getDeclaredField("rotation").apply { isAccessible = true }
                .get(frame) as com.android.wm.shell.windowdecor.FloatingPinchRotation
            val animator = com.android.wm.shell.shared.animation.PhysicsAnimator.getInstance(rotation)
            val start: () -> Unit = {}
            animator.javaClass.getDeclaredField("startAction").apply { isAccessible = true }
                .set(animator, start)
            h.controller.endPinch(h.task, false)
            @Suppress("UNCHECKED_CAST")
            val end = (animator.javaClass.getDeclaredField("endActions").apply { isAccessible = true }
                .get(animator) as List<() -> Unit>).last()
            h.interrupt()
            verify(h.transaction).close()
            assertThat(h.controller.beginPinch(h.task, 300f, 400f, 500f)).isTrue()
            h.controller.movePinch(h.task, 300f, 400f, 500f, -13f)
            clearInvocations(h.transaction, next, h.organizer, h.choreographer)
            end()
            frame.javaClass.getDeclaredMethod("draw").apply { isAccessible = true }.invoke(frame)
            verify(h.transaction, never()).apply()
            verify(next, never()).apply()
            verify(h.organizer, never()).applyTransaction(any())
            verify(h.choreographer, never()).postFrameCallback(any())
            assertThat(h.controller.isAnimating(h.task)).isTrue()
        }

    @Test fun miniPinch_releasedSurfaceDropsPendingFrameAndReset() =
        androidx.test.internal.runner.junit4.statement.UiThreadStatement.runOnUiThread {
            val h = Harness()
            val context = androidx.test.core.app.ApplicationProvider
                .getApplicationContext<android.content.Context>()
            whenever(h.displays.getDisplayContext(0)).thenReturn(context)
            assertThat(h.controller.beginPinch(h.task, 300f, 400f, 500f)).isTrue()
            h.controller.movePinch(h.task, 300f, 400f, 500f, 13f)
            val callback = argumentCaptor<Choreographer.FrameCallback>()
            verify(h.choreographer).postFrameCallback(callback.capture())
            whenever(h.leash.isValid).thenReturn(false)
            clearInvocations(h.transaction)
            callback.firstValue.doFrame(0)
            verify(h.transaction, never()).apply()
            verify(h.transaction).close()
            h.controller.endPinch(h.task, false)
            assertThat(h.controller.isAnimating(h.task)).isFalse()
            verify(h.transaction, never()).apply()
        }

    @Test fun prepareRestore_expandsMiniInCallerTransactionWithoutStartingAnimation() {
        val h = Harness()
        val wct = android.window.WindowContainerTransaction()
        clearInvocations(h.organizer, h.animator)
        assertThat(h.controller.prepareRestore(h.task, wct)).isTrue()
        val change = requireNotNull(wct.changes[h.task.token.asBinder()])
        assertThat(change.configuration.windowConfiguration.bounds)
            .isEqualTo(Rect(0, 0, 800, 1200))
        assertThat(change.floatingWindowScale).isEqualTo(.75f)
        assertThat(h.state.get(h.task.userId, h.task.taskId)).isNull()
        verify(h.organizer, never()).applyTransaction(any())
        verify(h.animator, never()).start()
    }

    @Test fun restore_usesCurrentMiniAspectWhenItChangedSinceEntry() {
        val h = Harness()
        h.task.configuration.windowConfiguration.setBounds(Rect(0, 0, 1200, 800))
        h.controller.restore(h.task)
        h.animatorListener.onAnimationEnd(h.animator)
        val restored = h.changes.last()
        val logical = restored.configuration.windowConfiguration.bounds
        assertThat(logical.width().toFloat() / logical.height()).isWithin(.002f).of(1.5f)
        assertThat(restored.presentationBounds.width())
            .isGreaterThan(restored.presentationBounds.height())
        assertThat(h.state.get(h.task.userId, h.task.taskId)).isNull()
    }

    @Test fun interruptedRestore_commitsTargetAndRemovesMiniOwnership() {
        val h = Harness()
        h.controller.restore(h.task)
        whenever(h.animator.animatedValue).thenReturn(.5f)
        h.updateListener.onAnimationUpdate(h.animator)
        h.interrupt()
        assertThat(h.state.get(h.task.userId, h.task.taskId)).isNull()
        assertThat(h.task.presentationBounds).isEqualTo(Rect(0, 100, 600, 1000))
        assertThat(h.task.floatingWindowScale).isEqualTo(.75f)
        assertThat(h.controller.isAnimating(h.task)).isFalse()
        verify(h.transaction).close()
    }

    @Test fun closeDuringRestore_keepsVisualStartAndCompletesOwnershipCleanup() {
        val h = Harness()
        h.controller.restore(h.task)
        whenever(h.animator.animatedValue).thenReturn(.5f)
        h.updateListener.onAnimationUpdate(h.animator)
        val current = Rect(requireNotNull(h.state.get(h.task.userId, h.task.taskId)).bounds)
        val change = h.interrupt(android.view.WindowManager.TRANSIT_CLOSE)
        assertThat(h.state.get(h.task.userId, h.task.taskId)).isNull()
        assertThat(change.startFloatingWindowBounds).isEqualTo(current)
        assertThat(h.controller.isAnimating(h.task)).isFalse()
    }

    @Test fun interruptedEntry_reachesMiniTarget() {
        val h = Harness()
        h.state.remove(h.task.userId, h.task.taskId)
        h.task.floatingWindowScale = .75f
        h.task.positionInParent = Point(100, 200)
        h.task.floatingWindowPosition.set(100, 200)
        h.controller.onDragEnded(h.task, h.task.presentationBounds, Rect(0, 100, 600, 1000))
        whenever(h.animator.animatedValue).thenReturn(.5f)
        h.updateListener.onAnimationUpdate(h.animator)
        h.interrupt()
        val entry = requireNotNull(h.state.get(h.task.userId, h.task.taskId))
        assertThat(entry.bounds).isEqualTo(Rect(8, 108, 368, 648))
        assertThat(h.task.presentationBounds).isEqualTo(entry.bounds)
        assertThat(h.task.floatingWindowScale).isEqualTo(.45f)
    }

    @Test fun interruptedStash_reachesTargetStrip() {
        val h = Harness()
        h.controller.onDragEnded(h.task, h.task.presentationBounds, Rect(-217, 200, 143, 740))
        whenever(h.animator.animatedValue).thenReturn(.5f)
        h.updateListener.onAnimationUpdate(h.animator)
        h.interrupt()
        val entry = requireNotNull(h.state.get(h.task.userId, h.task.taskId))
        assertThat(entry.bounds).isEqualTo(Rect(-332, 200, 28, 740))
        assertThat(entry.edge).isEqualTo(FloatingMiniState.Edge.LEFT)
        assertThat(h.task.presentationBounds).isEqualTo(entry.bounds)
    }

    @Test fun drag_coalescesMovesAndReusesTransactionAndLeash() {
        val h = Harness()
        h.controller.beginDrag(h.task)
        clearInvocations(h.organizer, h.transaction, h.choreographer)
        repeat(20) { h.controller.move(h.task, Rect(it, 200, it + 360, 740)) }
        val callback = argumentCaptor<Choreographer.FrameCallback>()
        verify(h.choreographer).postFrameCallback(callback.capture())
        verify(h.transaction, never()).apply()
        callback.firstValue.doFrame(0)
        verify(h.transaction).setPosition(h.leash, 19f, 200f)
        verify(h.transaction).apply()
        h.controller.move(h.task, Rect(20, 200, 380, 740))
        callback.firstValue.doFrame(6_060_606)
        assertThat(h.allocations).isEqualTo(1)
        verify(h.transaction, times(2)).apply()
        verify(h.transaction, times(2)).setFrameTimeline(h.choreographer.vsyncId)
        verify(h.organizer, never()).initialTasks
    }
    @Test fun normalReleaseBeyondTopRight_entersMiniOnRealReleaseGeometry() {
        val h = Harness()
        h.state.remove(h.task.userId, h.task.taskId)
        h.task.floatingWindowScale = .75f
        h.task.positionInParent = Point(100, 200)
        h.task.floatingWindowPosition.set(100, 200)
        assertThat(h.controller.onDragEnded(h.task, h.task.presentationBounds,
            Rect(1100, 73, 1700, 973))).isTrue()
        val entry = requireNotNull(h.state.get(h.task.userId, h.task.taskId))
        assertThat(entry.bounds).isEqualTo(Rect(832, 108, 1192, 648))
    }

    @Test fun previewAndRelease_shareExactCornerTargets() {
        val corners = listOf(Rect(-20, 70, 340, 610), Rect(880, 70, 1240, 610),
            Rect(-20, 1400, 340, 1940), Rect(880, 1400, 1240, 1940))
        val outside = listOf(Rect(29, 129, 389, 669), Rect(811, 129, 1171, 669),
            Rect(29, 1331, 389, 1871), Rect(811, 1331, 1171, 1871))
        val boundary = listOf(Rect(28, 128, 388, 668), Rect(812, 128, 1172, 668),
            Rect(28, 1332, 388, 1872), Rect(812, 1332, 1172, 1872))
        corners.forEachIndexed { index, end ->
            val h = Harness()
            val start = Rect(300, 500, 660, 1040)
            assertThat(h.controller.getDragTarget(h.task, start, boundary[index])).isNotNull()
            assertThat(h.controller.getDragTarget(h.task, start, start)).isNull()
            assertThat(h.controller.getDragTarget(h.task, start, outside[index])).isNull()
            val target = requireNotNull(h.controller.getDragTarget(h.task, start, end))
            assertThat(h.controller.onDragEnded(h.task, start, end)).isTrue()
            val entry = requireNotNull(h.state.get(h.task.userId, h.task.taskId))
            assertThat(entry.bounds).isEqualTo(target.bounds)
            assertThat(entry.scale).isEqualTo(target.scale)
        }
    }

    @Test fun miniReleasedPastTopOrBottom_returnsFullyInsideWithoutStash() {
        listOf(Rect(300, -400, 660, 140), Rect(300, 1800, 660, 2340)).forEach { end ->
            val h = Harness()
            h.controller.onDragEnded(h.task, h.task.presentationBounds, end)
            h.interrupt()
            val entry = requireNotNull(h.state.get(h.task.userId, h.task.taskId))
            assertThat(entry.edge).isEqualTo(FloatingMiniState.Edge.NONE)
            assertThat(Rect(0, 100, 1200, 1900).contains(entry.bounds)).isTrue()
        }
    }

    @Test fun tapStashedStrip_unstashesAtMiniSizeAndKeepsNormalRestoreGeometry() {
        val h = Harness()
        val entry = requireNotNull(h.state.get(h.task.userId, h.task.taskId))
        entry.edge = FloatingMiniState.Edge.LEFT
        entry.bounds.set(-332, 300, 28, 840)
        assertThat(h.controller.isStashed(h.task)).isTrue()
        h.controller.unstash(h.task)
        h.interrupt()
        assertThat(entry.edge).isEqualTo(FloatingMiniState.Edge.NONE)
        assertThat(entry.bounds).isEqualTo(Rect(8, 300, 368, 840))
        assertThat(entry.scale).isEqualTo(.45f)
        assertThat(entry.restore.bounds).isEqualTo(h.normal)
        assertThat(h.state.get(h.task.userId, h.task.taskId)).isSameInstanceAs(entry)
    }

    private fun unstashingHarness(): Harness {
        val h = Harness()
        whenever(h.organizer.getRunningTaskInfo(42)).thenReturn(h.task)
        val entry = requireNotNull(h.state.get(h.task.userId, h.task.taskId))
        entry.edge = FloatingMiniState.Edge.LEFT
        entry.bounds.set(-332, 300, 28, 840)
        h.controller.unstash(h.task)
        assertThat(h.controller.isUnstashing(h.task)).isTrue()
        h.controller.restoreAfterUnstash(h.task)
        h.controller.restoreAfterUnstash(h.task)
        return h
    }

    @Test fun tapDuringUnstash_restoresOnceWhenItEnds() {
        val h = unstashingHarness()
        verify(h.animator).start()

        h.animatorListener.onAnimationEnd(h.animator)

        verify(h.animator, times(2)).start()
        assertThat(h.controller.isUnstashing(h.task)).isFalse()
        h.animatorListener.onAnimationEnd(h.animator)
        assertThat(h.state.get(h.task.userId, h.task.taskId)).isNull()
        verify(h.animator, times(2)).start()
    }

    @Test fun tapDuringUnstash_isDroppedWhenTheMiniMoves() {
        val h = unstashingHarness()

        h.controller.beginDrag(h.task)

        verify(h.animator).start()
        assertThat(h.state.get(h.task.userId, h.task.taskId)).isNotNull()
    }

    @Test fun dismissAfterShrink_commitsThePreviewScaleWithoutRestoringTheMini() {
        val h = Harness()
        val original = Rect(h.task.configuration.windowConfiguration.bounds)
        h.controller.beginDrag(h.task)
        clearInvocations(h.organizer)
        h.controller.move(h.task, Rect(400, 1700, 464, 1796))

        h.controller.finishDismiss(h.task)

        val wct = argumentCaptor<android.window.WindowContainerTransaction>()
        verify(h.organizer).applyTransaction(wct.capture())
        val change = wct.firstValue.changes[h.task.token.asBinder()]!!
        assertThat(change.floatingWindowScale).isWithin(.001f).of(.08f)
        assertThat(change.floatingWindowPosition).isEqualTo(Point(400, 1700))
        assertThat(h.task.configuration.windowConfiguration.bounds).isEqualTo(original)
        verify(h.transaction).setMatrix(h.leash, .08f, 0f, 0f, .08f)
    }

    @Test fun tapWithoutDrag_releasesInteractionOwner() {
        val h = Harness()
        h.controller.beginDrag(h.task)
        h.controller.endTap(h.task)
        assertThat(com.android.wm.shell.common.SurfaceFrameRate.isInteracting).isFalse()
        verify(h.transaction).close()
    }

    @Test fun removedMini_pendingFrameCannotUseClosedTransaction() {
        val h = Harness()
        h.controller.beginDrag(h.task)
        h.controller.move(h.task, Rect(20, 200, 380, 740))
        val callback = argumentCaptor<Choreographer.FrameCallback>()
        verify(h.choreographer).postFrameCallback(callback.capture())
        h.controller.remove(h.task)
        callback.firstValue.doFrame(6_060_606)
        verify(h.transaction).close()
        verify(h.transaction, never()).apply()
    }

    @Test fun restoreAtEachCorner_centersOnCurrentMiniThenClamps() {
        val minis = listOf(Rect(8, 108, 368, 648), Rect(832, 108, 1192, 648),
            Rect(8, 1352, 368, 1892), Rect(832, 1352, 1192, 1892))
        val restored = listOf(Rect(0, 100, 600, 1000), Rect(600, 100, 1200, 1000),
            Rect(0, 1000, 600, 1900), Rect(600, 1000, 1200, 1900))
        minis.zip(restored).forEach { (mini, expected) -> assertCenteredRestore(mini, expected) }
    }

    @Test fun restoreAtSideMidpoint_shiftsOnlyEnoughToFit() {
        assertCenteredRestore(Rect(8, 730, 368, 1270), Rect(0, 550, 600, 1450))
        assertCenteredRestore(Rect(832, 730, 1192, 1270), Rect(600, 550, 1200, 1450))
    }

    @Test fun restoreInMiddle_keepsCurrentCenterAndRemembersNewPosition() {
        val h = assertCenteredRestore(Rect(420, 730, 780, 1270), Rect(300, 550, 900, 1450))
        val restored = h.changes.last()
        restored.baseActivity = android.content.ComponentName("test.restore", "Main")
        val store = FloatingWindowGeometryStore({ null }, java.util.concurrent.Executor { it.run() },
            java.util.concurrent.Executor { it.run() })
        val presentation = PinnedLayerPresentationController(context, h.displays, mock(), store)
        presentation.rememberBounds(restored)
        val remembered = requireNotNull(store.restore("test.restore", restored.userId,
            android.content.res.Configuration.ORIENTATION_PORTRAIT, Rect(0, 100, 1200, 1900),
            1200, 1920, 0))
        assertThat(remembered.bounds).isEqualTo(Rect(300, 550, 900, 1450))
        assertThat(remembered.scale).isEqualTo(.75f)
    }

    @Test fun restoreAfterUnstash_usesUnstashedMiniCenter() {
        val h = Harness()
        val entry = requireNotNull(h.state.get(h.task.userId, h.task.taskId))
        entry.edge = FloatingMiniState.Edge.LEFT
        entry.bounds.set(-332, 730, 28, 1270)
        h.controller.unstash(h.task)
        h.interrupt()
        assertThat(entry.bounds).isEqualTo(Rect(8, 730, 368, 1270))
        h.controller.restore(h.task)
        h.animatorListener.onAnimationEnd(h.animator)
        assertThat(h.changes.last().presentationBounds).isEqualTo(Rect(0, 550, 600, 1450))
        assertThat(h.changes.last().floatingWindowScale).isEqualTo(.75f)
    }

    private fun assertCenteredRestore(mini: Rect, expected: Rect): Harness {
        val h = Harness()
        h.controller.onDragEnded(h.task, h.task.presentationBounds, mini)
        h.interrupt()
        assertThat(h.task.presentationBounds).isEqualTo(mini)
        clearInvocations(h.transaction)
        h.controller.restore(h.task)
        whenever(h.animator.animatedValue).thenReturn(0f)
        h.updateListener.onAnimationUpdate(h.animator)
        verify(h.transaction).setPosition(h.leash, mini.left.toFloat(), mini.top.toFloat())
        whenever(h.animator.animatedValue).thenReturn(.5f)
        h.updateListener.onAnimationUpdate(h.animator)
        verify(h.transaction).setPosition(h.leash,
            (mini.left + expected.left) / 2f, (mini.top + expected.top) / 2f)
        h.animatorListener.onAnimationEnd(h.animator)
        val restored = h.changes.last()
        assertThat(restored.presentationBounds).isEqualTo(expected)
        assertThat(restored.floatingWindowScale).isEqualTo(.75f)
        assertThat(restored.configuration.windowConfiguration.bounds)
            .isEqualTo(Rect(0, 0, 800, 1200))
        assertThat(h.state.canRemember(h.task.userId, h.task.taskId)).isTrue()
        assertThat(Rect(0, 100, 1200, 1900).contains(expected)).isTrue()
        return h
    }

    @Test fun tidy_oneExpandedWindowUsesNearestCornerAndNormalEntryAnimation() {
        val h = Harness()
        h.state.remove(h.task.userId, h.task.taskId)
        h.task.isVisible = true
        h.task.floatingWindowScale = .75f
        h.task.floatingWindowPosition.set(50, 950)
        h.task.positionInParent = Point(50, 950)
        h.controller.tidy(listOf(h.task))
        val entry = requireNotNull(h.state.get(h.task.userId, h.task.taskId))
        assertThat(entry.bounds).isEqualTo(Rect(8, 1352, 368, 1892))
        assertThat(entry.restore.bounds).isEqualTo(Rect(50, 950, 650, 1850))
        assertThat(entry.restore.scale).isEqualTo(.75f)
        verify(h.animator).setDuration(300)
        whenever(h.animator.animatedValue).thenReturn(0f)
        h.updateListener.onAnimationUpdate(h.animator)
        verify(h.transaction).setPosition(h.leash, 50f, 950f)
    }

    @Test fun enterAtCorner_entersMiniAtRequestedCornerWithNormalEntryAnimation() {
        val h = Harness()
        h.state.remove(h.task.userId, h.task.taskId)
        h.task.isVisible = true
        h.task.floatingWindowScale = .75f
        h.task.floatingWindowPosition.set(50, 950)
        h.task.positionInParent = Point(50, 950)
        assertThat(h.controller.enterAtCorner(h.task, FloatingMiniState.Corner.TOP_RIGHT)).isTrue()
        val entry = requireNotNull(h.state.get(h.task.userId, h.task.taskId))
        assertThat(entry.bounds).isEqualTo(Rect(832, 108, 1192, 648))
        assertThat(entry.restore.bounds).isEqualTo(Rect(50, 950, 650, 1850))
        assertThat(entry.restore.scale).isEqualTo(.75f)
        verify(h.animator).setDuration(300)
    }

    @Test fun enterAtCorner_existingMiniIsUntouched() {
        val h = Harness()
        val before = Rect(requireNotNull(h.state.get(h.task.userId, h.task.taskId)).bounds)
        assertThat(h.controller.enterAtCorner(h.task, FloatingMiniState.Corner.BOTTOM_LEFT)).isFalse()
        assertThat(h.state.get(h.task.userId, h.task.taskId)!!.bounds).isEqualTo(before)
    }

    @Test fun entryTarget_usesFloatingEntryGeometryBeforeTheTaskFloats() {
        val h = Harness()
        h.state.remove(h.task.userId, h.task.taskId)
        h.task.isFloatingWindow = false
        val target = requireNotNull(h.controller.getEntryTarget(h.task, Rect(300, 400, 900, 1300),
            .75f, FloatingMiniState.Corner.BOTTOM_LEFT))
        assertThat(target.bounds).isEqualTo(Rect(8, 1352, 368, 1892))
        assertThat(target.scale).isEqualTo(.45f)
        assertThat(target.corner).isEqualTo(FloatingMiniState.Corner.BOTTOM_LEFT)
        assertThat(h.state.get(h.task.userId, h.task.taskId)).isNull()
    }

    @Test fun tidy_threeExpandedWindowsAreMiniWithoutOverlap() {
        val h = Harness()
        h.state.remove(h.task.userId, h.task.taskId)
        doAnswer {
            h.animatorListener.onAnimationEnd(h.animator)
            null
        }.whenever(h.animator).start()
        val tasks = (0..2).map { index ->
            TestRunningTaskInfoBuilder().setTaskId(42 + index).setDisplayId(0)
                .setBounds(Rect(0, 0, 800, 1200)).build().apply {
                    isFloatingWindow = true
                    isVisible = true
                    floatingWindowScale = .75f
                    floatingWindowPosition.set(600, 120)
                    positionInParent = Point(600, 120)
                }
        }
        h.controller.tidy(tasks)
        val bounds = tasks.map { requireNotNull(h.state.get(it.userId, it.taskId)).bounds }
        assertThat(bounds).containsExactly(Rect(832, 108, 1192, 648),
            Rect(832, 656, 1192, 1196), Rect(832, 1204, 1192, 1744)).inOrder()
        bounds.forEachIndexed { i, a ->
            assertThat(Rect(0, 100, 1200, 1900).contains(a)).isTrue()
            bounds.drop(i + 1).forEach { b -> assertThat(Rect.intersects(a, b)).isFalse() }
        }
    }

    @Test fun tidy_existingMiniStashAndHiddenMinimizedWindowAreUntouched() {
        val h = Harness()
        h.task.isVisible = true
        val mini = requireNotNull(h.state.get(h.task.userId, h.task.taskId))
        val miniBounds = Rect(mini.bounds)
        val stash = TestRunningTaskInfoBuilder().setTaskId(43).setDisplayId(0)
            .setBounds(Rect(0, 0, 800, 1200)).build().apply {
                isFloatingWindow = true
                isVisible = true
            }
        val stashed = h.state.enter(stash.userId, stash.taskId, mini.restore,
            Rect(-332, 730, 28, 1270), .45f).apply { edge = FloatingMiniState.Edge.LEFT }
        val minimized = TestRunningTaskInfoBuilder().setTaskId(44).setDisplayId(0).build().apply {
            isFloatingWindow = true
            isVisible = false
        }
        h.controller.tidy(listOf(h.task, stash, minimized))
        assertThat(mini.bounds).isEqualTo(miniBounds)
        assertThat(stashed.bounds).isEqualTo(Rect(-332, 730, 28, 1270))
        assertThat(stashed.edge).isEqualTo(FloatingMiniState.Edge.LEFT)
        assertThat(h.state.get(minimized.userId, minimized.taskId)).isNull()
        assertThat(h.allocations).isEqualTo(0)
        verify(h.animator, never()).start()
    }

    @Test fun tidy_withoutExpandedWindowsDoesNothing() {
        val h = Harness()
        h.controller.tidy(emptyList())
        assertThat(h.allocations).isEqualTo(0)
        verify(h.organizer, never()).applyTransaction(any())
        verify(h.animator, never()).start()
    }

    @Test fun tidy_crowdedEdgesFitAllFiveWithoutOverlapping() {
        val h = Harness()
        h.state.remove(h.task.userId, h.task.taskId)
        doAnswer {
            h.animatorListener.onAnimationEnd(h.animator)
            null
        }.whenever(h.animator).start()
        val tasks = (0..4).map { index ->
            TestRunningTaskInfoBuilder().setTaskId(42 + index).setDisplayId(0)
                .setBounds(Rect(0, 0, 1200, 400)).build().apply {
                    isFloatingWindow = true
                    isVisible = true
                    floatingWindowScale = .95f
                    floatingWindowPosition.set(50, 120)
                    positionInParent = Point(50, 120)
                }
        }
        h.controller.tidy(tasks)
        val entries = tasks.map { requireNotNull(h.state.get(it.userId, it.taskId)) }
        assertThat(entries.last().scale).isLessThan(.9f)
        entries.forEachIndexed { i, a ->
            assertThat(Rect(8, 108, 1192, 1892).contains(a.bounds)).isTrue()
            entries.drop(i + 1).forEach { b ->
                assertThat(Rect.intersects(a.bounds, b.bounds)).isFalse()
            }
        }
    }


    @Test fun stashTargetQuery_usesExistingThresholdWithoutMutatingEntry() {
        val h = Harness()
        val entry = requireNotNull(h.state.get(h.task.userId, h.task.taskId))
        val before = Rect(entry.bounds)
        assertThat(h.controller.getStashTarget(h.task, Rect(-216, 200, 144, 740)))
            .isEqualTo(FloatingMiniState.Edge.NONE)
        assertThat(h.controller.getStashTarget(h.task, Rect(-217, 200, 143, 740)))
            .isEqualTo(FloatingMiniState.Edge.LEFT)
        assertThat(entry.bounds).isEqualTo(before)
        assertThat(entry.edge).isEqualTo(FloatingMiniState.Edge.NONE)
        assertThat(h.changes).isEmpty()
    }

    private fun Harness.occupy(bounds: Rect, id: Int = 43, user: Int = task.userId,
        display: Int = 0, visible: Boolean = true,
        edge: FloatingMiniState.Edge = FloatingMiniState.Edge.NONE): android.app.ActivityManager.RunningTaskInfo {
        val other = TestRunningTaskInfoBuilder().setTaskId(id).setDisplayId(display).build().apply {
            userId = user
            isFloatingWindow = true
            isVisible = visible
        }
        state.enter(user, id, FloatingMiniState.Restore(normal, Rect(0, 0, 800, 1200), .75f),
            bounds, .45f).edge = edge
        return other
    }

    @Test fun occupiedCorner_selectsNearestFreeSlotAtRequestedSizeAndDropMatchesPreview() {
        val h = Harness()
        h.state.remove(h.task.userId, h.task.taskId)
        h.task.floatingWindowScale = .75f
        val occupied = Rect(8, 108, 368, 648)
        val other = h.occupy(occupied)
        whenever(h.organizer.getRunningTasks(0)).thenReturn(arrayListOf(h.task, other))
        val start = Rect(300, 500, 900, 1400)
        val end = Rect(0, 100, 600, 1000)
        val target = requireNotNull(h.controller.getDragTarget(h.task, start, end))
        assertThat(target.bounds).isEqualTo(Rect(376, 108, 736, 648))
        assertThat(target.scale).isEqualTo(.45f)
        assertThat(h.state.get(h.task.userId, h.task.taskId)).isNull()
        assertThat(h.changes).isEmpty()
        h.controller.onDragEnded(h.task, start, end)
        assertThat(h.state.get(h.task.userId, h.task.taskId)!!.bounds).isEqualTo(target.bounds)
        assertThat(h.state.get(other.userId, other.taskId)!!.bounds).isEqualTo(occupied)
    }

    @Test fun miniCornerDrop_excludesItselfAndKeepsStationaryMinisAndSize() {
        val h = Harness()
        val occupied = Rect(8, 108, 508, 408)
        val other = h.occupy(occupied)
        whenever(h.organizer.getRunningTasks(0)).thenReturn(arrayListOf(h.task, other))
        val start = Rect(300, 500, 660, 1040)
        val end = Rect(0, 100, 360, 640)
        val target = requireNotNull(h.controller.getDragTarget(h.task, start, end))
        assertThat(target.bounds).isEqualTo(Rect(8, 416, 368, 956))
        h.controller.onDragEnded(h.task, start, end)
        h.interrupt()
        assertThat(h.state.get(h.task.userId, h.task.taskId)!!.bounds).isEqualTo(target.bounds)
        assertThat(h.state.get(other.userId, other.taskId)!!.bounds).isEqualTo(occupied)
        assertThat(target.scale).isEqualTo(.45f)
    }

    private fun release(end: Rect, velocityX: Float, velocityY: Float = 0f): Harness {
        val h = Harness()
        h.controller.onDragEnded(h.task, Rect(300, 500, 660, 1040), end, null, velocityX, velocityY)
        return h
    }

    @Test fun fastRelease_endsAtProjectedPositionWithDecelerationAndScaledDuration() {
        // 1890 / (3 * 4.2) = 150 px
        val h = release(Rect(300, 500, 660, 1040), 1890f)
        verify(h.animator).setDuration(350)
        verify(h.animator).setInterpolator(
            com.android.wm.shell.shared.animation.Interpolators.LINEAR_OUT_SLOW_IN)
        h.interrupt()
        val entry = requireNotNull(h.state.get(h.task.userId, h.task.taskId))
        assertThat(entry.bounds).isEqualTo(Rect(450, 500, 810, 1040))
        assertThat(entry.edge).isEqualTo(FloatingMiniState.Edge.NONE)
    }

    @Test fun fastRelease_projectionStaysInsideTheReleaseClampArea() {
        val h = release(Rect(300, 500, 660, 1040), 12600f)
        verify(h.animator).setDuration(400)
        h.interrupt()
        // The margin is 8 and the stable area is 0,100,1200,1900.
        assertThat(requireNotNull(h.state.get(h.task.userId, h.task.taskId)).bounds)
            .isEqualTo(Rect(832, 500, 1192, 1040))
    }

    @Test fun slowRelease_endsAtReleasedPositionWithTheDefaultAnimation() {
        val h = release(Rect(300, 500, 660, 1040), 100f, 100f)
        verify(h.animator).setDuration(300)
        verify(h.animator).setInterpolator(
            com.android.wm.shell.shared.animation.Interpolators.FAST_OUT_SLOW_IN)
        h.interrupt()
        assertThat(requireNotNull(h.state.get(h.task.userId, h.task.taskId)).bounds)
            .isEqualTo(Rect(300, 500, 660, 1040))
    }

    @Test fun fastRelease_pastTheStashEdgeStillStashesOnTheReleasedRect() {
        val h = release(Rect(-217, 200, 143, 740), -3000f)
        verify(h.animator).setDuration(300)
        h.interrupt()
        val entry = requireNotNull(h.state.get(h.task.userId, h.task.taskId))
        assertThat(entry.bounds).isEqualTo(Rect(-332, 200, 28, 740))
        assertThat(entry.edge).isEqualTo(FloatingMiniState.Edge.LEFT)
    }

    @Test fun fastRelease_towardASideFromInsideFollowsTheStashRuleOnTheProjectedRect() {
        val h = release(Rect(100, 500, 460, 1040), -12600f)
        verify(h.animator).setDuration(292)
        h.interrupt()
        val entry = requireNotNull(h.state.get(h.task.userId, h.task.taskId))
        // The projected rect stops at the margin, short of the stash threshold.
        assertThat(entry.edge).isEqualTo(FloatingMiniState.Edge.NONE)
        assertThat(entry.bounds).isEqualTo(Rect(8, 500, 368, 1040))
    }

    @Test fun fastRelease_atACornerKeepsTheCornerDropAnimation() {
        val h = release(Rect(0, 100, 360, 640), 3000f)
        verify(h.animator).setDuration(300)
        h.interrupt()
        assertThat(requireNotNull(h.state.get(h.task.userId, h.task.taskId)).bounds)
            .isEqualTo(Rect(8, 108, 368, 648))
    }

    @Test fun placement_filtersDisplaysHiddenTasksAndStashedStrips() {
        val h = Harness()
        val bounds = Rect(8, 108, 368, 648)
        val others = listOf(h.occupy(bounds, id = 44, display = 2),
            h.occupy(bounds, id = 45, visible = false),
            h.occupy(bounds, id = 46, edge = FloatingMiniState.Edge.LEFT))
        whenever(h.organizer.getRunningTasks(0)).thenReturn(ArrayList(listOf(h.task) + others))
        val target = requireNotNull(h.controller.getDragTarget(h.task,
            Rect(300, 500, 660, 1040), Rect(0, 100, 360, 640)))
        assertThat(target.bounds).isEqualTo(bounds)
        assertThat(h.changes).isEmpty()
    }

    @Test fun crowdedEdges_noFitUsesDeterministicSnapWithoutShrinkingOrMovingOthers() {
        val h = Harness()
        val occupied = Rect(8, 108, 1192, 1892)
        val other = h.occupy(occupied)
        whenever(h.organizer.getRunningTasks(0)).thenReturn(arrayListOf(h.task, other))
        val start = Rect(300, 500, 660, 1040)
        val end = Rect(0, 100, 360, 640)
        val target = requireNotNull(h.controller.getDragTarget(h.task, start, end))
        assertThat(target.bounds).isEqualTo(Rect(8, 108, 368, 648))
        assertThat(h.controller.getDragTarget(h.task, start, end)).isEqualTo(target)
        h.controller.onDragEnded(h.task, start, end)
        h.interrupt()
        assertThat(h.state.get(h.task.userId, h.task.taskId)!!.scale).isEqualTo(.45f)
        assertThat(h.state.get(other.userId, other.taskId)!!.bounds).isEqualTo(occupied)
    }

    @Test fun drop_requeriesOccupancyAfterTaskVanishAndUsesCurrentDisplayGeometry() {
        val h = Harness()
        val other = h.occupy(Rect(8, 108, 368, 648))
        whenever(h.organizer.getRunningTasks(0)).thenReturn(arrayListOf(h.task, other))
        val start = Rect(300, 500, 660, 1040)
        val end = Rect(0, 100, 360, 640)
        val hovered = requireNotNull(h.controller.getDragTarget(h.task, start, end))
        whenever(h.organizer.getRunningTasks(0)).thenReturn(arrayListOf(h.task))
        h.controller.onDragEnded(h.task, start, end)
        h.interrupt()
        val entry = h.state.get(h.task.userId, h.task.taskId)!!
        assertThat(entry.bounds).isEqualTo(Rect(8, 108, 368, 648))
        assertThat(entry.bounds).isNotEqualTo(hovered.bounds)
        doAnswer { it.getArgument<Rect>(0).set(0, 100, 1920, 1200); null }
            .whenever(h.layout).getStableBounds(any())
        val rotatedEnd = Rect(1600, 800, 1960, 1340)
        val rotated = requireNotNull(h.controller.getDragTarget(h.task, start, rotatedEnd))
        h.controller.onDragEnded(h.task, start, rotatedEnd)
        h.interrupt()
        assertThat(entry.bounds).isEqualTo(rotated.bounds)
        assertThat(Rect(0, 100, 1920, 1200).contains(entry.bounds)).isTrue()
    }

    @Test fun vanishedMovingTask_cannotAcquirePreviewOrCommitPlacement() {
        val h = Harness()
        val listener = argumentCaptor<ShellTaskOrganizer.TaskVanishedListener>()
        verify(h.organizer).addTaskVanishedListener(listener.capture())
        listener.firstValue.onTaskVanished(h.task)
        val start = Rect(300, 500, 660, 1040)
        val end = Rect(0, 100, 360, 640)
        assertThat(h.controller.getDragTarget(h.task, start, end)).isNull()
        assertThat(h.controller.onDragEnded(h.task, start, end)).isFalse()
        assertThat(h.changes).isEmpty()
    }
    @Test fun floatingCornerAvoidsVisibleMiniFromAnotherProfileUsingItsUserKey() {
        val h = Harness()
        h.state.remove(h.task.userId, h.task.taskId)
        h.task.floatingWindowScale = .75f
        val occupied = Rect(8, 108, 368, 648)
        val other = h.occupy(occupied, user = h.task.userId + 10)
        whenever(h.organizer.getRunningTasks(0)).thenReturn(arrayListOf(h.task, other))
        val start = Rect(300, 500, 900, 1400)
        val end = Rect(0, 100, 600, 1000)
        val target = requireNotNull(h.controller.getDragTarget(h.task, start, end))
        assertThat(target.bounds).isEqualTo(Rect(376, 108, 736, 648))
        h.controller.onDragEnded(h.task, start, end)
        assertThat(h.state.get(h.task.userId, h.task.taskId)!!.bounds).isEqualTo(target.bounds)
        assertThat(h.state.get(other.userId, other.taskId)!!.bounds).isEqualTo(occupied)
    }

    @Test fun existingMiniAvoidsVisibleMiniFromAnotherProfileWithoutMovingIt() {
        val h = Harness()
        val occupied = Rect(8, 108, 508, 408)
        val other = h.occupy(occupied, user = h.task.userId + 10)
        whenever(h.organizer.getRunningTasks(0)).thenReturn(arrayListOf(h.task, other))
        val start = Rect(300, 500, 660, 1040)
        val end = Rect(0, 100, 360, 640)
        val target = requireNotNull(h.controller.getDragTarget(h.task, start, end))
        assertThat(target.bounds).isEqualTo(Rect(8, 416, 368, 956))
        h.controller.onDragEnded(h.task, start, end)
        h.interrupt()
        assertThat(h.state.get(h.task.userId, h.task.taskId)!!.bounds).isEqualTo(target.bounds)
        assertThat(h.state.get(other.userId, other.taskId)!!.bounds).isEqualTo(occupied)
    }

    @Test fun customRatio_miniRoundTripKeepsLogicalGeometry() {
        val h = Harness()
        h.controller.remove(h.task)
        val logical = Rect(100, 200, 1300, 1100)
        val normal = Rect(100, 200, 1000, 875)
        h.task.configuration.windowConfiguration.setBounds(logical)
        h.task.floatingWindowScale = .75f
        h.task.floatingWindowPosition.set(normal.left, normal.top)
        val mini = FloatingMiniState.sized(logical, .3f, 8, 108)
        h.controller.enterAfterResize(h.task, normal, logical, .75f, mini, .3f)
        val entry = requireNotNull(h.state.get(h.task.userId, h.task.taskId))
        assertThat(entry.bounds.width().toFloat() / entry.bounds.height())
            .isWithin(.005f).of(4f / 3f)
        assertThat(entry.restore.logical).isEqualTo(logical)
        h.task.floatingWindowScale = .3f
        h.task.floatingWindowPosition.set(mini.left, mini.top)
        h.controller.restore(h.task)
        h.animatorListener.onAnimationEnd(h.animator)
        assertThat(h.state.get(h.task.userId, h.task.taskId)).isNull()
        assertThat(h.changes.last().configuration.windowConfiguration.bounds).isEqualTo(logical)
        assertThat(h.changes.last().floatingWindowScale).isEqualTo(.75f)
    }

    @Test fun customRatio_roundedMiniCommitDoesNotBlockLaterTaskChanges() {
        val h = Harness()
        h.controller.remove(h.task)
        val logical = Rect(100, 200, 1299, 1099)
        val normal = FloatingMiniState.sized(logical, .75f, 100, 200)
        val mini = FloatingMiniState.sized(logical, .3f, 8, 108)
        h.controller.enterAfterResize(h.task, normal, logical, .75f, mini, .3f)
        h.task.configuration.windowConfiguration.setBounds(logical)
        h.task.floatingWindowScale = .3f
        h.task.floatingWindowPosition.set(mini.left, mini.top)
        h.controller.onTaskInfoChanged(h.task)
        h.task.configuration.windowConfiguration.setBounds(Rect(100, 200, 1400, 1000))
        clearInvocations(h.organizer)
        h.controller.onTaskInfoChanged(h.task)
        verify(h.organizer).applyTransaction(any())
        val entry = requireNotNull(h.state.get(h.task.userId, h.task.taskId))
        assertThat(entry.bounds.width().toFloat() / entry.bounds.height())
            .isWithin(.005f).of(1300f / 800f)
    }


    private fun occupiedMini(h: Harness, user: Int = h.task.userId,
        display: Int = 0, visible: Boolean = true): FloatingMiniState.Entry {
        val other = TestRunningTaskInfoBuilder().setTaskId(43).setDisplayId(display).build().apply {
            userId = user
            isFloatingWindow = true
            isVisible = visible
        }
        whenever(h.organizer.getRunningTasks(0)).thenReturn(arrayListOf(h.task, other))
        val restore = requireNotNull(h.state.get(h.task.userId, h.task.taskId)).restore
        return h.state.enter(other.userId, other.taskId, restore, Rect(8, 300, 368, 840), .45f)
    }

    @Test fun tapStashedStrip_avoidsVisibleMiniFromAnotherProfile() {
        val h = Harness()
        val other = occupiedMini(h, user = h.task.userId + 10)
        val entry = requireNotNull(h.state.get(h.task.userId, h.task.taskId))
        entry.edge = FloatingMiniState.Edge.LEFT
        entry.bounds.set(-332, 300, 28, 840)
        h.controller.unstash(h.task)
        h.interrupt()
        assertThat(Rect.intersects(entry.bounds, other.bounds)).isFalse()
        assertThat(Rect(8, 108, 1192, 1892).contains(entry.bounds)).isTrue()
        assertThat(entry.edge).isEqualTo(FloatingMiniState.Edge.NONE)
        assertThat(entry.scale).isEqualTo(.45f)
        assertThat(entry.restore.bounds).isEqualTo(h.normal)
        assertThat(other.bounds).isEqualTo(Rect(8, 300, 368, 840))
    }

    @Test fun miniReleaseAwayFromCorner_avoidsOccupiedMini() {
        val h = Harness()
        val other = occupiedMini(h)
        other.bounds.set(420, 730, 780, 1270)
        h.controller.onDragEnded(h.task, h.task.presentationBounds, Rect(other.bounds))
        h.interrupt()
        val entry = requireNotNull(h.state.get(h.task.userId, h.task.taskId))
        assertThat(Rect.intersects(entry.bounds, other.bounds)).isFalse()
        assertThat(entry.scale).isEqualTo(.45f)
        assertThat(entry.restore.bounds).isEqualTo(h.normal)
        assertThat(other.bounds).isEqualTo(Rect(420, 730, 780, 1270))
    }

    @Test fun dragStashedMiniOnscreen_avoidsOccupiedMini() {
        val h = Harness()
        val other = occupiedMini(h)
        val entry = requireNotNull(h.state.get(h.task.userId, h.task.taskId))
        entry.edge = FloatingMiniState.Edge.LEFT
        entry.bounds.set(-332, 300, 28, 840)
        h.controller.onDragEnded(h.task, Rect(entry.bounds), Rect(other.bounds))
        h.interrupt()
        assertThat(entry.edge).isEqualTo(FloatingMiniState.Edge.NONE)
        assertThat(Rect.intersects(entry.bounds, other.bounds)).isFalse()
        assertThat(entry.scale).isEqualTo(.45f)
    }

    @Test fun tapStashedStrip_ignoresHiddenAndOtherDisplayMinis() {
        for ((display, visible) in listOf(0 to false, 1 to true)) {
            val h = Harness()
            occupiedMini(h, display = display, visible = visible)
            val entry = requireNotNull(h.state.get(h.task.userId, h.task.taskId))
            entry.edge = FloatingMiniState.Edge.LEFT
            entry.bounds.set(-332, 300, 28, 840)
            h.controller.unstash(h.task)
            h.interrupt()
            assertThat(entry.bounds).isEqualTo(Rect(8, 300, 368, 840))
        }
    }

    private fun Harness.shrinkStable(): Rect {
        val stable = Rect(0, 100, 900, 1900)
        doAnswer { it.getArgument<Rect>(0).set(stable); null }
            .whenever(layout).getStableBounds(any())
        return stable
    }

    @Test fun refit_keepsMiniInItsCornerAndAddsNothingTwice() {
        val h = Harness()
        val entry = h.state.get(h.task.userId, h.task.taskId)!!
        entry.bounds.set(832, 108, 1192, 648)
        val stable = h.shrinkStable()
        val wct = android.window.WindowContainerTransaction()

        assertThat(h.controller.refit(h.task, Rect(0, 100, 1200, 1900), wct)).isTrue()

        assertThat(entry.bounds).isEqualTo(Rect(532, 108, 892, 648))
        assertThat(wct.changes[h.task.token.asBinder()]!!.floatingWindowPosition)
            .isEqualTo(Point(532, 108))
        assertThat(stable.contains(entry.restore.bounds)).isTrue()
        val again = android.window.WindowContainerTransaction()
        assertThat(h.controller.refit(h.task, stable, again)).isTrue()
        assertThat(again.isEmpty).isTrue()
    }

    @Test fun refit_endsRunningDragAndIgnoresItsStaleRelease() {
        val h = Harness()
        val start = h.controller.beginDrag(h.task)
        h.shrinkStable()
        h.controller.refit(h.task, Rect(0, 100, 1200, 1900),
            android.window.WindowContainerTransaction())
        val entry = h.state.get(h.task.userId, h.task.taskId)!!
        val fitted = Rect(entry.bounds)
        val end = Rect(start).apply { offset(900, 900) }

        h.controller.move(h.task, end)
        assertThat(h.controller.onDragEnded(h.task, start, end)).isTrue()

        assertThat(entry.bounds).isEqualTo(fitted)
        assertThat(h.controller.isAnimating(h.task)).isFalse()
    }
}
