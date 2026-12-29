// SPDX-License-Identifier: Apache-2.0
package com.android.wm.shell.windowdecor

import android.graphics.Rect
import android.os.SystemClock
import android.testing.TestableLooper
import android.view.MotionEvent
import android.view.ViewConfiguration
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.TestRunningTaskInfoBuilder
import com.android.wm.shell.pinnedlayer.phone.PinnedLayerController
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@SmallTest
@TestableLooper.RunWithLooper
@RunWith(AndroidJUnit4::class)
class FloatingMiniInputTest : ShellTestCase() {
    private val controller = mock<PinnedLayerController>()
    private val task = TestRunningTaskInfoBuilder().build()
    private val input = FloatingMiniInput({ mContext }, controller)
    private fun view() = input.createInputView(mContext, task).also {
        whenever(controller.beginMiniDrag(task)).thenReturn(Rect(100, 100, 460, 640))
    }
    private fun tap(view: android.view.View, time: Long) {
        listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP).forEachIndexed { index, action ->
            MotionEvent.obtain(time, time + index * 20, action, 20f, 20f, 0).also {
                view.dispatchTouchEvent(it)
                it.recycle()
            }
        }
    }

    @Test fun dismissPreview_fitsPortraitAndLandscapeWindowsAtTheTargetCenter() {
        val center = android.graphics.PointF(500f, 1800f)
        for (original in listOf(Rect(100, 200, 1300, 1000), Rect(100, 200, 900, 1400),
            Rect(100, 200, 700, 800))) {
            val target = com.android.wm.shell.windowdecor.FloatingDismissTarget.dismissBounds(
                original, center, 80)
            org.junit.Assert.assertTrue(target.width() <= 68 && target.height() <= 68)
            org.junit.Assert.assertTrue(kotlin.math.hypot(target.width().toFloat(),
                target.height().toFloat()) <= 69f)
            org.junit.Assert.assertEquals(center.x, target.exactCenterX(), .5f)
            org.junit.Assert.assertEquals(center.y, target.exactCenterY(), .5f)
            org.junit.Assert.assertEquals(original.width().toFloat() / original.height(),
                target.width().toFloat() / target.height(), .025f)
        }
    }

    private fun send(view: android.view.View, downTime: Long, eventTime: Long, action: Int,
        x: Float = 20f) {
        MotionEvent.obtain(downTime, eventTime, action, x, 20f, 0).also {
            view.dispatchTouchEvent(it)
            it.recycle()
        }
    }

    @Test fun singleTap_restoresOnce() {
        tap(view(), SystemClock.uptimeMillis())
        verify(controller).restoreMini(task)
        verify(controller).endMiniTap(task)
    }

    @Test fun doubleTap_restoresOnceAndSwallowsTheSecondTap() {
        val view = view()
        val time = SystemClock.uptimeMillis()
        tap(view, time)
        tap(view, time + ViewConfiguration.getDoubleTapMinTime() + 25)
        verify(controller).restoreMini(task)
        verify(controller).beginMiniDrag(task)
        verify(controller).endMiniTap(task)
        tap(view, time + ViewConfiguration.getDoubleTapTimeout() + 30)
        verify(controller, times(2)).restoreMini(task)
    }

    @Test fun longPress_doesNotRestore() {
        val view = view()
        val time = SystemClock.uptimeMillis()
        send(view, time, time, MotionEvent.ACTION_DOWN)
        send(view, time, time + ViewConfiguration.getLongPressTimeout(), MotionEvent.ACTION_UP)
        verify(controller, never()).restoreMini(task)
    }

    @Test fun cancelledTouch_doesNotRestore() {
        val view = view()
        val time = SystemClock.uptimeMillis()
        send(view, time, time, MotionEvent.ACTION_DOWN)
        send(view, time, time + 20, MotionEvent.ACTION_CANCEL)
        verify(controller, never()).restoreMini(task)
    }

    @Test fun tapAfterDrag_restores() {
        val view = view()
        val time = SystemClock.uptimeMillis()
        val end = 20f + ViewConfiguration.get(mContext).scaledTouchSlop + 30
        send(view, time, time, MotionEvent.ACTION_DOWN)
        send(view, time, time + 10, MotionEvent.ACTION_MOVE, end)
        send(view, time, time + 20, MotionEvent.ACTION_UP, end)
        verify(controller, never()).restoreMini(task)
        tap(view, time + 40)
        verify(controller).restoreMini(task)
    }

    @Test fun stashedMini_slidesOutThenTheNextTapRestores() {
        val view = view()
        val time = SystemClock.uptimeMillis()
        whenever(controller.isMiniStashed(task)).thenReturn(true)
        tap(view, time)
        verify(controller).restoreMini(task)
        whenever(controller.isMiniStashed(task)).thenReturn(false)
        whenever(controller.isMiniAnimating(task)).thenReturn(true)
        tap(view, time + 40)
        verify(controller).restoreMini(task)
        whenever(controller.isMiniAnimating(task)).thenReturn(false)
        tap(view, time + 80)
        verify(controller, times(2)).restoreMini(task)
    }

    @Test fun upOutsideRadialSlop_doesNotRestore() {
        val view = view()
        val time = SystemClock.uptimeMillis()
        // Inside the slop on each axis, outside it on the diagonal.
        val end = 20f + ViewConfiguration.get(mContext).scaledTouchSlop * .8f
        send(view, time, time, MotionEvent.ACTION_DOWN)
        MotionEvent.obtain(time, time + 20, MotionEvent.ACTION_UP, end, end, 0).also {
            view.dispatchTouchEvent(it)
            it.recycle()
        }
        verify(controller, never()).restoreMini(task)
        verify(controller).endMiniTap(task)
    }

    @Test fun tapWhileUnstashing_queuesTheRestoreWithoutMovingTheMini() {
        val view = view()
        whenever(controller.isMiniUnstashing(task)).thenReturn(true)
        whenever(controller.isMiniAnimating(task)).thenReturn(true)
        tap(view, SystemClock.uptimeMillis())
        verify(controller).restoreMiniAfterUnstash(task)
        verify(controller, never()).restoreMini(task)
        verify(controller, never()).beginMiniDrag(task)
    }

    @Test fun dragWhileUnstashing_queuesNothing() {
        val view = view()
        whenever(controller.isMiniUnstashing(task)).thenReturn(true)
        val time = SystemClock.uptimeMillis()
        val end = 20f + ViewConfiguration.get(mContext).scaledTouchSlop + 30
        send(view, time, time, MotionEvent.ACTION_DOWN)
        send(view, time, time + 10, MotionEvent.ACTION_MOVE, end)
        send(view, time, time + 20, MotionEvent.ACTION_UP)
        verify(controller, never()).restoreMiniAfterUnstash(task)
        verify(controller, never()).beginMiniDrag(task)
    }

    @Test fun twoFingersAnywhere_pinchTheMiniWithoutRestoring() {
        val view = view()
        view.layout(0, 0, 360, 540)
        val time = SystemClock.uptimeMillis()
        val pointers = Array(2) { index ->
            MotionEvent.PointerProperties().apply {
                id = index
                toolType = MotionEvent.TOOL_TYPE_FINGER
            }
        }
        val coords = Array(2) { index ->
            MotionEvent.PointerCoords().apply { x = 100f + index * 100; y = 300f + index * 100 }
        }
        val second = 1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT
        listOf(MotionEvent.ACTION_DOWN to 1, (MotionEvent.ACTION_POINTER_DOWN or second) to 2,
            (MotionEvent.ACTION_POINTER_UP or second) to 2, MotionEvent.ACTION_UP to 1)
            .forEachIndexed { index, (action, count) ->
                MotionEvent.obtain(time, time + index * 10, action, count, pointers, coords,
                    0, 0, 1f, 1f, 0, 0, android.view.InputDevice.SOURCE_TOUCHSCREEN, 0).also {
                    view.dispatchTouchEvent(it)
                    it.recycle()
                }
            }
        verify(controller).beginMiniPinch(org.mockito.kotlin.eq(task), org.mockito.kotlin.any(),
            org.mockito.kotlin.any(), org.mockito.kotlin.any())
        verify(controller, never()).restoreMini(task)
    }
    @Test fun inputHost_neverBecomesFocusableOnResize() {
        val view = view()
        org.junit.Assert.assertFalse(view.isFocusable)
        val host = mock<android.view.SurfaceControlViewHost>()
        input.relayoutInputHost(host, 360, 540)
        input.relayoutInputHost(host, 540, 360)
        val params = org.mockito.kotlin.argumentCaptor<android.view.WindowManager.LayoutParams>()
        verify(host, times(2)).relayout(params.capture())
        params.allValues.forEach {
            org.junit.Assert.assertTrue(it.flags and
                android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE != 0)
            org.junit.Assert.assertTrue(it.flags and
                android.view.WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED != 0)
        }
    }

    @Test fun closeDuringInput_releasesDragOnceAndIgnoresStaleRelease() {
        val view = view()
        val time = SystemClock.uptimeMillis()
        MotionEvent.obtain(time, time, MotionEvent.ACTION_DOWN, 20f, 20f, 0).also {
            view.dispatchTouchEvent(it)
            it.recycle()
        }
        input.close()
        input.close()
        MotionEvent.obtain(time, time + 20, MotionEvent.ACTION_UP, 20f, 20f, 0).also {
            view.dispatchTouchEvent(it)
            it.recycle()
        }
        verify(controller).endMiniTap(task)
        verify(controller, never()).restoreMini(task)
    }

    @Test fun miniTouch_pilfersBeforeMotionAndExcludesItsWholeInputArea() {
        var pilfered = 0
        val input = FloatingMiniInput({ mContext }, controller, { pilfered++ })
        val view = input.createInputView(mContext, task)
        view.layout(0, 0, 360, 540)
        org.junit.Assert.assertEquals(listOf(Rect(0, 0, 360, 540)), view.systemGestureExclusionRects)
        whenever(controller.beginMiniDrag(task)).thenReturn(Rect(0, 100, 360, 640))
        val time = SystemClock.uptimeMillis()
        MotionEvent.obtain(time, time, MotionEvent.ACTION_DOWN, 1f, 20f, 0).also {
            view.dispatchTouchEvent(it)
            it.recycle()
        }
        org.junit.Assert.assertEquals(1, pilfered)
        input.close()
    }

    @Test fun dragMovesMiniWithoutRestoring() {
        val view = view()
        val time = SystemClock.uptimeMillis()
        val end = 20f + ViewConfiguration.get(mContext).scaledTouchSlop + 30
        listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP)
            .forEachIndexed { index, action ->
                val x = if (index == 0) 20f else end
                MotionEvent.obtain(time, time + index * 20, action, x, 20f, 0).also {
                    view.dispatchTouchEvent(it)
                    it.recycle()
                }
            }
        verify(controller).moveMini(org.mockito.kotlin.eq(task), org.mockito.kotlin.any())
        verify(controller).endMiniDrag(org.mockito.kotlin.eq(task),
            org.mockito.kotlin.any(), org.mockito.kotlin.any(), org.mockito.kotlin.any(),
            org.mockito.kotlin.any())
        verify(controller, never()).restoreMini(task)
    }


    @Test fun dragRelease_endsOwnershipBeforeRelayout() {
        val view = view()
        val time = SystemClock.uptimeMillis()
        org.mockito.kotlin.doAnswer {
            input.close()
            null
        }.whenever(controller).endMiniDrag(org.mockito.kotlin.eq(task),
            org.mockito.kotlin.any(), org.mockito.kotlin.any(), org.mockito.kotlin.any(),
            org.mockito.kotlin.any())
        for (index in 0..4) {
            val action = when (index) {
                0 -> MotionEvent.ACTION_DOWN
                4 -> MotionEvent.ACTION_UP
                else -> MotionEvent.ACTION_MOVE
            }
            // The input surface follows the pointer: local coordinates stay fixed.
            MotionEvent.obtain(time, time + index * 10, action,
                500f - index * 50, 700f - index * 50, 0).also {
                it.setLocation(20f, 20f)
                view.dispatchTouchEvent(it)
                it.recycle()
            }
        }
        verify(controller, never()).endMiniTap(task)
        verify(controller).endMiniDrag(org.mockito.kotlin.eq(task),
            org.mockito.kotlin.any(), org.mockito.kotlin.any(), org.mockito.kotlin.any(),
            org.mockito.kotlin.any())
    }

    @Test fun dragRelease_passesScreenVelocityInPxPerSecond() {
        val view = view()
        val time = SystemClock.uptimeMillis()
        for (index in 0..4) {
            val action = when (index) {
                0 -> MotionEvent.ACTION_DOWN
                4 -> MotionEvent.ACTION_UP
                else -> MotionEvent.ACTION_MOVE
            }
            // 50 px every 10 ms to the upper left is 5000 px/s per axis before the fling cap.
            MotionEvent.obtain(time, time + index * 10, action,
                500f - index * 50, 700f - index * 50, 0).also {
                it.setLocation(20f, 20f)
                view.dispatchTouchEvent(it)
                it.recycle()
            }
        }
        verify(controller).endMiniDrag(org.mockito.kotlin.eq(task),
            org.mockito.kotlin.any(), org.mockito.kotlin.any(),
            org.mockito.ArgumentMatchers.floatThat { it < -1000f },
            org.mockito.ArgumentMatchers.floatThat { it < -1000f })
    }

    @Test fun mouseDragRelease_hasNoVelocity() {
        val view = view()
        val time = SystemClock.uptimeMillis()
        listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP)
            .forEachIndexed { index, action ->
                MotionEvent.obtain(time, time + index * 10, action,
                    500f - index * 100, 700f - index * 100, 0).also {
                    it.source = android.view.InputDevice.SOURCE_MOUSE
                    view.dispatchTouchEvent(it)
                    it.recycle()
                }
            }
        verify(controller).endMiniDrag(org.mockito.kotlin.eq(task),
            org.mockito.kotlin.any(), org.mockito.kotlin.any(), org.mockito.kotlin.eq(0f),
            org.mockito.kotlin.eq(0f))
    }

    @Test fun cancelledDrag_endsDragWithoutMoving() {
        val view = view()
        val time = SystemClock.uptimeMillis()
        listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_CANCEL)
            .forEachIndexed { index, action ->
                MotionEvent.obtain(time, time + index * 10, action,
                    500f - index * 100, 700f - index * 100, 0).also {
                    view.dispatchTouchEvent(it)
                    it.recycle()
                }
            }
        verify(controller).endMiniDrag(org.mockito.kotlin.eq(task),
            org.mockito.kotlin.any(), org.mockito.kotlin.any(), org.mockito.kotlin.eq(0f),
            org.mockito.kotlin.eq(0f))
    }

    @Test fun stashFeedback_rearmsAndResetsOnTransitionCancelAndClose() {
        val view = org.mockito.kotlin.spy(view())
        whenever(view.isAttachedToWindow).thenReturn(true)
        org.mockito.kotlin.doReturn(true).whenever(view).performHapticFeedback(
            android.view.HapticFeedbackConstants.SEGMENT_TICK)
        val edge = com.android.wm.shell.pinnedlayer.phone.FloatingMiniState.Edge.LEFT
        val none = com.android.wm.shell.pinnedlayer.phone.FloatingMiniState.Edge.NONE
        whenever(controller.getMiniStashTarget(org.mockito.kotlin.eq(task), org.mockito.kotlin.any()))
            .thenReturn(none, edge, edge, none, edge, edge, none, edge, none, edge)
        val time = SystemClock.uptimeMillis()
        var tick = 0L
        fun event(action: Int, x: Float, source: Int = android.view.InputDevice.SOURCE_TOUCHSCREEN) {
            val pointer = MotionEvent.PointerProperties().apply {
                id = 0
                toolType = MotionEvent.TOOL_TYPE_FINGER
            }
            val coords = MotionEvent.PointerCoords().apply { this.x = x; y = 20f }
            MotionEvent.obtain(time, time + tick++, action, 1, arrayOf(pointer), arrayOf(coords),
                0, 0, 1f, 1f, 0, 0, source, 0).also {
                view.dispatchTouchEvent(it)
                it.recycle()
            }
        }
        event(MotionEvent.ACTION_DOWN, 20f)
        repeat(4) { event(MotionEvent.ACTION_MOVE, -400f - it) }
        verify(view, times(2)).performHapticFeedback(android.view.HapticFeedbackConstants.SEGMENT_TICK)
        input.cancelTargetFeedback()
        event(MotionEvent.ACTION_MOVE, -410f)
        verify(view, times(2)).performHapticFeedback(android.view.HapticFeedbackConstants.SEGMENT_TICK)
        event(MotionEvent.ACTION_CANCEL, -410f)
        event(MotionEvent.ACTION_DOWN, 20f)
        event(MotionEvent.ACTION_MOVE, -420f)
        verify(view, times(3)).performHapticFeedback(android.view.HapticFeedbackConstants.SEGMENT_TICK)
        event(MotionEvent.ACTION_CANCEL, -420f)
        event(MotionEvent.ACTION_DOWN, 20f, android.view.InputDevice.SOURCE_MOUSE)
        event(MotionEvent.ACTION_MOVE, -420f, android.view.InputDevice.SOURCE_MOUSE)
        verify(view, times(3)).performHapticFeedback(android.view.HapticFeedbackConstants.SEGMENT_TICK)
        input.close()
        event(MotionEvent.ACTION_MOVE, -450f)
        verify(view, times(3)).performHapticFeedback(android.view.HapticFeedbackConstants.SEGMENT_TICK)
    }

    @Test fun alreadyStashedFeedback_isSilentUntilTheDragLeavesAndReenters() {
        val view = org.mockito.kotlin.spy(view())
        whenever(view.isAttachedToWindow).thenReturn(true)
        org.mockito.kotlin.doReturn(true).whenever(view).performHapticFeedback(
            android.view.HapticFeedbackConstants.SEGMENT_TICK)
        val edge = com.android.wm.shell.pinnedlayer.phone.FloatingMiniState.Edge.LEFT
        val none = com.android.wm.shell.pinnedlayer.phone.FloatingMiniState.Edge.NONE
        whenever(controller.getMiniStashTarget(org.mockito.kotlin.eq(task), org.mockito.kotlin.any()))
            .thenReturn(edge, edge, none, edge)
        val time = SystemClock.uptimeMillis()
        fun event(action: Int, x: Float) {
            val pointer = MotionEvent.PointerProperties().apply {
                id = 0
                toolType = MotionEvent.TOOL_TYPE_FINGER
            }
            val coords = MotionEvent.PointerCoords().apply { this.x = x; y = 20f }
            MotionEvent.obtain(time, time + 20, action, 1, arrayOf(pointer), arrayOf(coords),
                0, 0, 1f, 1f, 0, 0, android.view.InputDevice.SOURCE_TOUCHSCREEN, 0).also {
                view.dispatchTouchEvent(it)
                it.recycle()
            }
        }
        event(MotionEvent.ACTION_DOWN, 20f)
        event(MotionEvent.ACTION_MOVE, -400f)
        verify(view, never()).performHapticFeedback(android.view.HapticFeedbackConstants.SEGMENT_TICK)
        event(MotionEvent.ACTION_MOVE, -300f)
        event(MotionEvent.ACTION_MOVE, -400f)
        verify(view).performHapticFeedback(android.view.HapticFeedbackConstants.SEGMENT_TICK)
        input.close()
    }
}
