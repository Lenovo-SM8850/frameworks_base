// SPDX-License-Identifier: Apache-2.0

package com.android.wm.shell.windowdecor

import android.app.ActivityManager.RunningTaskInfo
import android.gui.BorderSettings
import android.gui.BoxShadowSettings
import android.view.SurfaceControl
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.common.ShellExecutor
import com.android.wm.shell.desktopmode.DesktopTasksController
import com.android.wm.shell.freeform.FreeformTaskTransitionStarter
import com.android.wm.shell.splitscreen.SplitScreenController
import com.android.wm.shell.sysui.ShellInit
import com.android.wm.shell.transition.Transitions
import java.util.function.Supplier

/**
 * Decorates floating windows on a device without desktop mode and app handle. Only they reach
 * [floatingViewModel]; every other task stays with [captionViewModel].
 */
class FloatingRoutingWindowDecorViewModel(
    private val floatingViewModel: DesktopModeWindowDecorViewModel,
    private val captionViewModel: WindowDecorViewModel,
    private val desktopTasksController: DesktopTasksController,
    private val taskOrganizer: ShellTaskOrganizer,
    private val transitions: Transitions,
    private val mainExecutor: ShellExecutor,
    shellInit: ShellInit,
    private val transactionSupplier: Supplier<SurfaceControl.Transaction>,
) : WindowDecorViewModel {

    /** The last floating state of each task that [floatingViewModel] owns. */
    private val floatingTasks = mutableMapOf<Int, RunningTaskInfo>()

    /** New state of tasks that stopped floating while hidden, until the organizer reports it. */
    private val leavingTasks = mutableMapOf<Int, RunningTaskInfo>()

    init {
        shellInit.addInitCallback(::onInit, this)
    }

    private fun onInit() {
        // No transition reports the windows that outlived the last Shell process. Decorations need
        // the setters below, which are called later during init, so this has to be posted.
        mainExecutor.executeDelayed(
            {
                taskOrganizer.initialTasks
                    .filter { it.first.isFloatingWindow }
                    .forEach { handOverOnIdle(it.first.taskId) }
            },
            /* delayMillis= */ 0,
        )
    }

    override fun setFreeformTaskTransitionStarter(
        transitionStarter: FreeformTaskTransitionStarter
    ) {
        floatingViewModel.setFreeformTaskTransitionStarter(transitionStarter)
        captionViewModel.setFreeformTaskTransitionStarter(transitionStarter)
    }

    override fun setSplitScreenController(splitScreenController: SplitScreenController) {
        floatingViewModel.setSplitScreenController(splitScreenController)
        captionViewModel.setSplitScreenController(splitScreenController)
        // SplitScreenController only knows the controller of desktop mode, which is absent here.
        desktopTasksController.setSplitScreenController(splitScreenController)
    }

    override fun onTaskOpening(
        taskInfo: RunningTaskInfo,
        taskSurface: SurfaceControl,
        startT: SurfaceControl.Transaction,
        finishT: SurfaceControl.Transaction,
    ): Boolean {
        if (taskInfo.isFloatingWindow) {
            takeFloating(taskInfo)
            return floatingViewModel.onTaskOpening(taskInfo, taskSurface, startT, finishT)
        }
        leavingTasks.remove(taskInfo.taskId)
        releaseFloating(taskInfo.taskId, taskSurface, startT, finishT)
        return captionViewModel.onTaskOpening(taskInfo, taskSurface, startT, finishT)
    }

    override fun onTaskChanging(
        taskInfo: RunningTaskInfo,
        taskSurface: SurfaceControl,
        startT: SurfaceControl.Transaction,
        finishT: SurfaceControl.Transaction,
    ) {
        if (taskInfo.isFloatingWindow) {
            takeFloating(taskInfo)
            floatingViewModel.onTaskChanging(taskInfo, taskSurface, startT, finishT)
            return
        }
        if (taskInfo.taskId in floatingTasks && !taskInfo.isVisibleRequested) {
            // The window leaves as it looks, so keep its decoration until the animation is over.
            leavingTasks[taskInfo.taskId] = taskInfo
            handOverOnIdle(taskInfo.taskId)
            return
        }
        leavingTasks.remove(taskInfo.taskId)
        releaseFloating(taskInfo.taskId, taskSurface, startT, finishT)
        captionViewModel.onTaskChanging(taskInfo, taskSurface, startT, finishT)
    }

    override fun onTaskInfoChanged(taskInfo: RunningTaskInfo) {
        val taskId = taskInfo.taskId
        if (taskInfo.isVisibleRequested || !taskInfo.isFloatingWindow) leavingTasks.remove(taskId)
        if (taskInfo.isFloatingWindow != (taskId in floatingTasks)) {
            // The transition of the mode change usually hands the task over before this runs.
            handOverOnIdle(taskId)
        } else if (taskInfo.isFloatingWindow) {
            floatingTasks[taskId] = taskInfo
            floatingViewModel.onTaskInfoChanged(taskInfo)
        } else {
            captionViewModel.onTaskInfoChanged(taskInfo)
        }
    }

    override fun onBackOnTaskRoot(taskInfo: RunningTaskInfo) {
        if (taskInfo.isFloatingWindow) {
            floatingViewModel.onBackOnTaskRoot(taskInfo)
        } else {
            captionViewModel.onBackOnTaskRoot(taskInfo)
        }
    }

    override fun onTaskVanished(taskInfo: RunningTaskInfo) {
        val taskId = taskInfo.taskId
        val closed = taskOrganizer.getRunningTaskInfo(taskId) == null
        if (closed) leavingTasks.remove(taskId)
        val floatingTask = floatingTasks[taskId]
        if (floatingTask == null) {
            captionViewModel.onTaskVanished(taskInfo)
            // The freeform listener reports no new task here, so do not wait for its next change.
            if (!closed && taskInfo.isFloatingWindow) handOverOnIdle(taskId)
        } else if (closed) {
            floatingTasks.remove(taskId)
            floatingViewModel.onTaskVanished(floatingTask)
        } else {
            // Only the windowing mode changed.
            handOverOnIdle(taskId)
        }
    }

    override fun onTaskClosing(
        taskInfo: RunningTaskInfo,
        startT: SurfaceControl.Transaction,
        finishT: SurfaceControl.Transaction,
    ) {
        if (taskInfo.taskId !in floatingTasks) {
            captionViewModel.onTaskClosing(taskInfo, startT, finishT)
        } else if (taskInfo.isFloatingWindow) {
            floatingViewModel.onTaskClosing(taskInfo, startT, finishT)
        }
    }

    override fun destroyWindowDecoration(taskInfo: RunningTaskInfo) {
        leavingTasks.remove(taskInfo.taskId)
        val floatingTask = floatingTasks.remove(taskInfo.taskId)
        if (floatingTask != null) {
            floatingViewModel.destroyWindowDecoration(floatingTask)
        } else {
            captionViewModel.destroyWindowDecoration(taskInfo)
        }
    }

    override fun destroy() {
        floatingViewModel.destroy()
        captionViewModel.destroy()
    }

    override fun asWindowDecorations(): WindowDecorations? = captionViewModel.asWindowDecorations()

    private fun takeFloating(taskInfo: RunningTaskInfo) {
        leavingTasks.remove(taskInfo.taskId)
        if (floatingTasks.put(taskInfo.taskId, taskInfo) == null) {
            captionViewModel.destroyWindowDecoration(taskInfo)
        }
    }

    /** Destroying the decoration also drops a recreation that its view model has queued. */
    private fun releaseFloating(
        taskId: Int,
        taskSurface: SurfaceControl,
        startT: SurfaceControl.Transaction,
        finishT: SurfaceControl.Transaction,
    ) {
        val floatingTask = floatingTasks.remove(taskId) ?: return
        floatingViewModel.destroyWindowDecoration(floatingTask)
        if (!taskSurface.isValid) return
        // The transition resets the rest of what the decoration has set on the task surface.
        startT.unsetColor(taskSurface)
        for (t in listOf(startT, finishT)) {
            t.setBorderSettings(taskSurface, BorderSettings())
            t.setBoxShadowSettings(taskSurface, BoxShadowSettings())
        }
    }

    /** Hands a task over to the view model of its current mode, unless a transition did it. */
    private fun handOverOnIdle(taskId: Int) {
        transitions.runOnIdle {
            val leaving = leavingTasks[taskId]
            val current = taskOrganizer.initialTasks.firstOrNull { it.first.taskId == taskId }
            if (current != null) {
                // The organizer may hear of the new mode only after the transition.
                val taskInfo =
                    if (current.first.isFloatingWindow && leaving != null) leaving
                    else current.first
                if (taskInfo.isFloatingWindow != (taskId in floatingTasks)) {
                    handOver(taskInfo, current.second)
                }
            }
        }
    }

    private fun handOver(taskInfo: RunningTaskInfo, taskSurface: SurfaceControl) {
        transactionSupplier.get().use { t ->
            if (taskInfo.isFloatingWindow) {
                takeFloating(taskInfo)
                floatingViewModel.onTaskChanging(taskInfo, taskSurface, t, t)
            } else {
                releaseFloating(taskInfo.taskId, taskSurface, t, t)
                if (taskSurface.isValid) {
                    t.setShadowRadius(taskSurface, 0f)
                    t.setCornerRadius(taskSurface, 0f)
                }
                captionViewModel.onTaskChanging(taskInfo, taskSurface, t, t)
            }
            t.apply()
        }
    }
}
