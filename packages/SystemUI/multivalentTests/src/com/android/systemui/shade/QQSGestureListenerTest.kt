/*
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.shade

import android.os.Handler
import android.os.SystemClock
import android.provider.Settings
import android.testing.TestableLooper
import android.testing.TestableLooper.RunWithLooper
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ViewConfiguration
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.internal.statusbar.IStatusBarService
import com.android.systemui.SysuiTestCase
import com.android.systemui.plugins.FalsingManager
import com.android.systemui.plugins.statusbar.StatusBarStateController
import com.android.systemui.shade.domain.interactor.ShadeInteractor
import com.android.systemui.tuner.TunerService
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mockingDetails
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyNoInteractions
import org.mockito.kotlin.whenever

@RunWith(AndroidJUnit4::class)
@RunWithLooper(setAsMainLooper = true)
@SmallTest
class QQSGestureListenerTest : SysuiTestCase() {
    private val falsingManager = mock<FalsingManager>()
    private val statusBarStateController = mock<StatusBarStateController>()
    private val shadeInteractor = mock<ShadeInteractor>()
    private val statusBarService = mock<IStatusBarService>()
    private val tunerService = mock<TunerService>()

    private lateinit var looper: TestableLooper
    private lateinit var underTest: QQSGestureListener
    private lateinit var detector: GestureDetector
    private var time = 0L

    @Before
    fun setUp() {
        looper = TestableLooper.get(this)
        val handler = Handler(looper.looper)
        underTest =
            QQSGestureListener(
                mContext,
                falsingManager,
                statusBarStateController,
                { shadeInteractor },
                statusBarService,
                handler,
                tunerService,
            )
        detector = GestureDetector(mContext, underTest, handler)
        time = SystemClock.uptimeMillis()
        setTripleTapEnabled(true)
    }

    @Test
    fun tripleTap_runsOnThirdUp_insteadOfDoubleTap() {
        tap()
        tap()
        val down = send(MotionEvent.ACTION_DOWN)
        verifyNoInteractions(statusBarService)

        send(MotionEvent.ACTION_UP, down)
        runPending()

        verify(statusBarService).onStatusBarMultiTap(any(), eq(3))
        verify(statusBarService, never()).onStatusBarMultiTap(any(), eq(2))
    }

    @Test
    fun thirdTouchBecomingDrag_doesNothing() {
        tap()
        tap()
        val down = send(MotionEvent.ACTION_DOWN)
        val drag = 3f * ViewConfiguration.get(mContext).scaledTouchSlop
        send(MotionEvent.ACTION_MOVE, down, y = drag)
        send(MotionEvent.ACTION_UP, down, y = drag)
        runPending()

        verifyNoInteractions(statusBarService)
    }

    @Test
    fun thirdTouchCancelled_doesNothing() {
        tap()
        tap()
        val down = send(MotionEvent.ACTION_DOWN)
        send(MotionEvent.ACTION_CANCEL, down)
        runPending()

        verifyNoInteractions(statusBarService)
    }

    @Test
    fun thirdTouchLiftedBeyondSlopWithoutMove_doesNothing() {
        tap()
        tap()
        val down = send(MotionEvent.ACTION_DOWN)
        // Each axis is within the slop, the distance is not.
        val offset = 0.8f * ViewConfiguration.get(mContext).scaledTouchSlop
        send(MotionEvent.ACTION_UP, down, x = TAP_X + offset, y = 1f + offset)
        runPending()

        verifyNoInteractions(statusBarService)
    }

    @Test
    fun thirdTouchLiftedWithinSlop_runsTripleTap() {
        tap()
        tap()
        val down = send(MotionEvent.ACTION_DOWN)
        val offset = 0.5f * ViewConfiguration.get(mContext).scaledTouchSlop
        send(MotionEvent.ACTION_UP, down, x = TAP_X + offset)
        runPending()

        verify(statusBarService).onStatusBarMultiTap(any(), eq(3))
    }

    @Test
    fun shadeExpandedBeforeThirdUp_doesNothing() {
        tap()
        tap()
        val down = send(MotionEvent.ACTION_DOWN)
        whenever(shadeInteractor.shadeExpansion).thenReturn(0.5f)
        send(MotionEvent.ACTION_UP, down)
        runPending()

        verifyNoInteractions(statusBarService)
    }

    @Test
    fun doubleTap_runsAfterTripleTapTimeout() {
        tap()
        tap()
        verifyNoInteractions(statusBarService)

        runPending()

        verify(statusBarService).onStatusBarMultiTap(any(), eq(2))
    }

    @Test
    fun tripleTapDisabled_doubleTapRunsAtOnce() {
        setTripleTapEnabled(false)
        tap()
        tap()

        verify(statusBarService).onStatusBarMultiTap(any(), eq(2))
    }

    @Test
    fun sameTouchReportedByTwoDetectors_runsOnce() {
        val other = GestureDetector(mContext, underTest, Handler(looper.looper))
        repeat(3) {
            val down = event(MotionEvent.ACTION_DOWN, time, time, 1f)
            val up = event(MotionEvent.ACTION_UP, time, time + 10, 1f)
            detector.onTouchEvent(down)
            other.onTouchEvent(down)
            detector.onTouchEvent(up)
            other.onTouchEvent(up)
            time += TAP_INTERVAL_MS
        }
        runPending()

        verify(statusBarService, times(1)).onStatusBarMultiTap(any(), eq(3))
        verify(statusBarService, never()).onStatusBarMultiTap(any(), eq(2))
    }

    private fun setTripleTapEnabled(enabled: Boolean) {
        val tunable =
            mockingDetails(tunerService).invocations.first().arguments[0] as TunerService.Tunable
        tunable.onTuningChanged(
            "system:${Settings.System.STATUS_BAR_TRIPLE_TAP_ACTION}",
            if (enabled) "1" else "0",
        )
    }

    private fun tap() {
        val down = send(MotionEvent.ACTION_DOWN)
        send(MotionEvent.ACTION_UP, down)
    }

    /** Sends one event on the status bar and returns the down time of its touch. */
    private fun send(
        action: Int,
        downTime: Long? = null,
        y: Float = 1f,
        x: Float = TAP_X,
    ): Long {
        val down = downTime ?: time
        detector.onTouchEvent(event(action, down, time, y, x))
        // Far enough apart to count as separate taps, close enough to chain them.
        time += TAP_INTERVAL_MS / 2
        return down
    }

    private fun event(
        action: Int,
        downTime: Long,
        eventTime: Long,
        y: Float,
        x: Float = TAP_X,
    ): MotionEvent = MotionEvent.obtain(downTime, eventTime, action, x, y, 0)

    private fun runPending() {
        looper.moveTimeForward(1_000)
        looper.processAllMessages()
    }

    private companion object {
        const val TAP_INTERVAL_MS = 100L
        const val TAP_X = 100f
    }
}
