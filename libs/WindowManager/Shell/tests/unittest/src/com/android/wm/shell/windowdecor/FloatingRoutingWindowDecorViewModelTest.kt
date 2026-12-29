// SPDX-License-Identifier: Apache-2.0

package com.android.wm.shell.windowdecor

import android.app.ActivityManager.RunningTaskInfo
import android.app.WindowConfiguration.WINDOWING_MODE_FREEFORM
import android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN
import android.platform.test.annotations.EnableFlags
import android.testing.AndroidTestingRunner
import android.util.Pair
import android.view.SurfaceControl
import androidx.test.filters.SmallTest
import com.android.window.flags.Flags
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.TestRunningTaskInfoBuilder
import com.android.wm.shell.TestShellExecutor
import com.android.wm.shell.desktopmode.DesktopTasksController
import com.android.wm.shell.freeform.FreeformTaskTransitionStarter
import com.android.wm.shell.splitscreen.SplitScreenController
import com.android.wm.shell.sysui.ShellInit
import com.android.wm.shell.transition.Transitions
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.argThat
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

/** Tests for [FloatingRoutingWindowDecorViewModel]. */
@SmallTest
@RunWith(AndroidTestingRunner::class)
class FloatingRoutingWindowDecorViewModelTest : ShellTestCase() {
    private val floatingViewModel = mock<DesktopModeWindowDecorViewModel>()
    private val captionViewModel = mock<WindowDecorViewModel>()
    private val desktopTasksController = mock<DesktopTasksController>()
    private val taskOrganizer = mock<ShellTaskOrganizer>()
    private val transitions = mock<Transitions>()
    private val mainExecutor = TestShellExecutor()
    private val shellInit = ShellInit(mainExecutor)
    private val surface = mock<SurfaceControl>()
    private val startT = mock<SurfaceControl.Transaction>()
    private val finishT = mock<SurfaceControl.Transaction>()
    private val idleT = mock<SurfaceControl.Transaction>()
    private val idleQueue = mutableListOf<Runnable>()
    private lateinit var router: FloatingRoutingWindowDecorViewModel

    @Before
    fun setUp() {
        doAnswer {
                idleQueue.add(it.getArgument(0))
                Unit
            }
            .whenever(transitions)
            .runOnIdle(any())
        router =
            FloatingRoutingWindowDecorViewModel(
                floatingViewModel,
                captionViewModel,
                desktopTasksController,
                taskOrganizer,
                transitions,
                mainExecutor,
                shellInit,
                { idleT },
            )
    }

    @Test
    fun setters_reachBothViewModelsAndController() {
        val starter = mock<FreeformTaskTransitionStarter>()
        val split = mock<SplitScreenController>()

        router.setFreeformTaskTransitionStarter(starter)
        router.setSplitScreenController(split)

        verify(floatingViewModel).setFreeformTaskTransitionStarter(starter)
        verify(captionViewModel).setFreeformTaskTransitionStarter(starter)
        verify(floatingViewModel).setSplitScreenController(split)
        verify(captionViewModel).setSplitScreenController(split)
        verify(desktopTasksController).setSplitScreenController(split)
    }

    @Test
    fun floatingTask_opensAndChangesInFloatingViewModelOnly() {
        val task = floatingTask()
        whenever(floatingViewModel.onTaskOpening(task, surface, startT, finishT)).thenReturn(true)

        val created = router.onTaskOpening(task, surface, startT, finishT)
        router.onTaskChanging(task, surface, startT, finishT)
        router.onTaskInfoChanged(task)

        assertThat(created).isTrue()
        verify(floatingViewModel).onTaskChanging(task, surface, startT, finishT)
        verify(floatingViewModel).onTaskInfoChanged(task)
        verify(captionViewModel, never()).onTaskOpening(any(), any(), any(), any())
        verify(captionViewModel, never()).onTaskChanging(any(), any(), any(), any())
        verify(captionViewModel, never()).onTaskInfoChanged(any())
    }

    @Test
    @EnableFlags(
        Flags.FLAG_ENABLE_WINDOW_DECORATION_REFACTOR,
        Flags.FLAG_ENABLE_ADD_WINDOW_DECORATION_TO_ALL_TASKS,
    )
    fun fullscreenTask_neverReachesFloatingViewModel() {
        val task = fullscreenTask()

        router.onTaskOpening(task, surface, startT, finishT)
        router.onTaskChanging(task, surface, startT, finishT)
        router.onTaskInfoChanged(task)
        router.onTaskClosing(task, startT, finishT)
        router.onTaskVanished(task)
        router.destroyWindowDecoration(task)

        verifyNoFullscreenTaskInFloatingViewModel()
        verify(captionViewModel).onTaskOpening(task, surface, startT, finishT)
        verify(captionViewModel).onTaskChanging(task, surface, startT, finishT)
        verify(captionViewModel).onTaskInfoChanged(task)
        verify(captionViewModel).onTaskClosing(task, startT, finishT)
        verify(captionViewModel).onTaskVanished(task)
        verify(captionViewModel).destroyWindowDecoration(task)
    }

    @Test
    fun floatingToFullscreenAndBack_handsOver() {
        whenever(surface.isValid).thenReturn(true)
        val floating = floatingTask()
        val fullscreen = fullscreenTask()
        router.onTaskOpening(floating, surface, startT, finishT)

        router.onTaskChanging(fullscreen, surface, startT, finishT)

        verify(floatingViewModel).destroyWindowDecoration(floating)
        verify(captionViewModel).onTaskChanging(fullscreen, surface, startT, finishT)
        verify(startT).setBoxShadowSettings(eq(surface), any())
        verify(finishT).setBoxShadowSettings(eq(surface), any())

        val floatingAgain = floatingTask()
        router.onTaskChanging(floatingAgain, surface, startT, finishT)

        verify(captionViewModel).destroyWindowDecoration(floatingAgain)
        verify(floatingViewModel).onTaskChanging(floatingAgain, surface, startT, finishT)
        verifyNoFullscreenTaskInFloatingViewModel()
    }

    @Test
    fun floatingTaskLeavesHidden_keepsDecorationUntilIdle() {
        val floating = floatingTask()
        val hidden = fullscreenTask().apply { isVisibleRequested = false }
        // The organizer has not heard of the new mode yet.
        setOrganizerTask(floating)
        router.onTaskOpening(floating, surface, startT, finishT)

        router.onTaskChanging(hidden, surface, startT, finishT)
        router.onTaskChanging(hidden, surface, startT, finishT)

        verify(floatingViewModel, never()).destroyWindowDecoration(any())

        runIdle()

        verify(floatingViewModel).destroyWindowDecoration(floating)
        verify(captionViewModel).onTaskChanging(hidden, surface, idleT, idleT)
        verify(floatingViewModel, never()).onTaskChanging(any(), any(), any(), any())
        verifyNoFullscreenTaskInFloatingViewModel()
    }

    @Test
    fun modeChangedWithoutTransition_handsOverOnIdle() {
        val floating = floatingTask()
        val fullscreen = fullscreenTask()
        router.onTaskOpening(floating, surface, startT, finishT)
        setOrganizerTask(fullscreen)

        router.onTaskInfoChanged(fullscreen)
        runIdle()

        verify(floatingViewModel).destroyWindowDecoration(floating)
        verify(captionViewModel).onTaskChanging(fullscreen, surface, idleT, idleT)

        setOrganizerTask(floating)
        router.onTaskInfoChanged(floating)
        runIdle()

        verify(floatingViewModel).onTaskChanging(floating, surface, idleT, idleT)
        verifyNoFullscreenTaskInFloatingViewModel()
    }

    @Test
    fun transitionHandedOver_idleDoesNothing() {
        val floating = floatingTask()
        val fullscreen = fullscreenTask()
        router.onTaskOpening(floating, surface, startT, finishT)
        setOrganizerTask(fullscreen)
        router.onTaskInfoChanged(fullscreen)

        router.onTaskChanging(fullscreen, surface, startT, finishT)
        runIdle()

        verify(captionViewModel, never()).onTaskChanging(any(), any(), eq(idleT), any())
    }

    @Test
    fun floatingTaskVanished_closed_leavesFloatingViewModel() {
        val task = floatingTask()
        router.onTaskOpening(task, surface, startT, finishT)

        router.onTaskVanished(task)

        verify(floatingViewModel).onTaskVanished(task)
        val fullscreen = fullscreenTask()
        router.onTaskInfoChanged(fullscreen)
        verify(captionViewModel).onTaskInfoChanged(fullscreen)
    }

    @Test
    fun floatingTaskVanished_modeChanged_waitsForIdle() {
        val floating = floatingTask()
        val fullscreen = fullscreenTask()
        router.onTaskOpening(floating, surface, startT, finishT)
        setOrganizerTask(fullscreen)

        router.onTaskVanished(fullscreen)

        verify(floatingViewModel, never()).onTaskVanished(any())
        verify(floatingViewModel, never()).destroyWindowDecoration(any())
        runIdle()
        verify(floatingViewModel).destroyWindowDecoration(floating)
    }

    @Test
    fun fullscreenTaskVanished_becameFloatingWithoutTransition_handsOverOnIdle() {
        val floating = floatingTask()
        router.onTaskOpening(fullscreenTask(), surface, startT, finishT)
        setOrganizerTask(floating)

        router.onTaskVanished(floating)
        verify(floatingViewModel, never()).onTaskChanging(any(), any(), any(), any())
        runIdle()

        verify(captionViewModel).destroyWindowDecoration(floating)
        verify(floatingViewModel).onTaskChanging(floating, surface, idleT, idleT)
    }

    @Test
    fun shellRestart_decoratesExistingFloatingTaskAfterInit() {
        val task = floatingTask()
        setOrganizerTask(task)

        shellInit.init()
        assertThat(idleQueue).isEmpty()
        mainExecutor.flushAll()
        runIdle()

        verify(floatingViewModel).onTaskChanging(task, surface, idleT, idleT)
        verify(idleT).apply()
    }

    private fun verifyNoFullscreenTaskInFloatingViewModel() {
        fun notFloating() = argThat<RunningTaskInfo> { !isFloatingWindow }
        verify(floatingViewModel, never()).onTaskOpening(notFloating(), any(), any(), any())
        verify(floatingViewModel, never()).onTaskChanging(notFloating(), any(), any(), any())
        verify(floatingViewModel, never()).onTaskInfoChanged(notFloating())
        verify(floatingViewModel, never()).onTaskClosing(notFloating(), any(), any())
        verify(floatingViewModel, never()).onTaskVanished(notFloating())
        verify(floatingViewModel, never()).destroyWindowDecoration(notFloating())
    }

    private fun setOrganizerTask(task: RunningTaskInfo) {
        whenever(taskOrganizer.getRunningTaskInfo(TASK_ID)).thenReturn(task)
        whenever(taskOrganizer.initialTasks).thenReturn(listOf(Pair(task, surface)))
    }

    private fun runIdle() {
        while (idleQueue.isNotEmpty()) idleQueue.removeAt(0).run()
    }

    private fun floatingTask() =
        createTask(WINDOWING_MODE_FREEFORM).apply { isFloatingWindow = true }

    private fun fullscreenTask() = createTask(WINDOWING_MODE_FULLSCREEN)

    private fun createTask(windowingMode: Int): RunningTaskInfo =
        TestRunningTaskInfoBuilder()
            .setTaskId(TASK_ID)
            .setWindowingMode(windowingMode)
            .setVisible(true)
            .setVisibleRequested(true)
            .build()

    private companion object {
        const val TASK_ID = 7
    }
}
