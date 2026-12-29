// SPDX-License-Identifier: Apache-2.0
package com.android.wm.shell.windowdecor

import android.app.ActivityManager.RunningTaskInfo
import android.app.TaskInfo
import android.app.WindowConfiguration.WINDOWING_MODE_FREEFORM
import android.graphics.Region
import android.platform.test.annotations.EnableFlags
import android.testing.AndroidTestingRunner
import android.testing.TestableLooper.RunWithLooper
import androidx.test.filters.SmallTest
import com.android.dx.mockito.inline.extended.ExtendedMockito.mockitoSession
import com.android.window.flags.Flags
import com.android.wm.shell.windowdecor.dragresize.DragPositioningCallbackUtility
import java.util.function.Supplier
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.atLeastOnce
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.mockito.quality.Strictness

/**
 * Tests of [DesktopModeWindowDecorViewModel] on a device with floating windows only.
 *
 * Usage: atest WMShellUnitTests:DesktopModeWindowDecorViewModelFloatingOnlyTest
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@SmallTest
@RunWith(AndroidTestingRunner::class)
@RunWithLooper
class DesktopModeWindowDecorViewModelFloatingOnlyTest : DesktopModeWindowDecorViewModelTestsBase() {
    private val pinchInput = mock<FloatingWindowPinchInput>()
    private var pinchInputCount = 0

    @Before
    fun setUp() {
        mockitoSession =
            mockitoSession()
                .strictness(Strictness.LENIENT)
                .spyStatic(DragPositioningCallbackUtility::class.java)
                .startMocking()
        desktopState.canEnterDesktopMode = false
        desktopState.floatingWindowSupported = true
        setUpCommon()
        desktopModeWindowDecorViewModel.mFloatingPinchInputFactory =
            Supplier<FloatingWindowPinchInput> {
                pinchInputCount++
                pinchInput
            }
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DESKTOP_WINDOWING_APP_HANDLE_EDUCATION)
    fun init_registersNothingForTheAppHandle() {
        verify(mockAppHandleEducationController, never())
            .setAppHandleEducationTooltipCallbacks(any(), any())
        // Only the app handle mode observer follows the user.
        verify(mockShellController, never()).addUserChangeListener(any())
    }

    @Test
    fun pinchInput_closedWithLastVisibleWindowAndRecreated() {
        val first = addHiddenFloatingWindow()
        val second = addHiddenFloatingWindow()
        assertEquals(0, pinchInputCount)

        setVisible(first, true)
        setVisible(second, true)
        assertEquals(1, pinchInputCount)

        setVisible(first, false)
        verify(mockMainHandler, never()).post(any())

        setVisible(second, false)
        verify(pinchInput, never()).close()
        runLastPost()
        verify(pinchInput).close()

        setVisible(first, true)
        assertEquals(2, pinchInputCount)
    }

    @Test
    fun pinchInput_keptWhenAWindowReturnsBeforeItCloses() {
        val task = addHiddenFloatingWindow()
        setVisible(task, true)
        setVisible(task, false)
        setVisible(task, true)

        runLastPost()

        verify(pinchInput, never()).close()
        assertEquals(1, pinchInputCount)
    }

    @Test
    fun pinchInput_closedWhenTheLastWindowBecomesMini() {
        val task = addHiddenFloatingWindow()
        setVisible(task, true)
        val listener = argumentCaptor<(TaskInfo) -> Unit>()
        verify(mockPinnedLayerController).addMiniListener(listener.capture())

        whenever(mockPinnedLayerController.isMini(any())).thenReturn(true)
        listener.firstValue(task)
        runLastPost()
        verify(pinchInput).close()

        whenever(mockPinnedLayerController.isMini(any())).thenReturn(false)
        listener.firstValue(task)
        assertEquals(2, pinchInputCount)
    }

    @Test
    fun pinchInput_closedWhenTheLastWindowIsDestroyed() {
        val task = addHiddenFloatingWindow()
        setVisible(task, true)

        desktopModeWindowDecorViewModel.destroyWindowDecoration(task)
        runLastPost()

        verify(pinchInput).close()
    }

    private fun addHiddenFloatingWindow(): RunningTaskInfo {
        val task =
            createTask(windowingMode = WINDOWING_MODE_FREEFORM).apply {
                isFloatingWindow = true
                isVisible = false
                isVisibleRequested = false
            }
        var current = task
        val decoration = mock<WindowDecorationWrapper>()
        whenever(decoration.exclusionRegion).thenReturn(Region())
        whenever(decoration.taskInfo).thenAnswer { current }
        doAnswer {
                current = it.getArgument<RunningTaskInfo>(0)
                null
            }
            .whenever(decoration)
            .relayout(any(), any(), any())
        windowDecorByTaskIdSpy.put(task.taskId, decoration)
        return task
    }

    private fun setVisible(task: RunningTaskInfo, visible: Boolean) {
        desktopModeWindowDecorViewModel.onTaskInfoChanged(
            RunningTaskInfo(task).apply {
                isVisible = visible
                isVisibleRequested = visible
            }
        )
    }

    private fun runLastPost() {
        val posted = argumentCaptor<Runnable>()
        verify(mockMainHandler, atLeastOnce()).post(posted.capture())
        posted.lastValue.run()
    }
}
