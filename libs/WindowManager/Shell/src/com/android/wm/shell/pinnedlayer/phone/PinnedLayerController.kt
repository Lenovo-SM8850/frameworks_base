/*
 * Copyright (C) 2025 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.wm.shell.pinnedlayer.phone

import android.app.ActivityManager.AppTask.WINDOWING_LAYER_PINNED
import android.app.TaskInfo
import android.app.ActivityManager.RunningTaskInfo
import android.content.Context
import android.content.pm.UserInfo
import android.content.res.Configuration
import com.android.wm.shell.common.MultitaskingWindowLimit
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.common.DisplayLayout
import com.android.internal.annotations.VisibleForTesting
import com.android.wm.shell.common.TaskStackListenerCallback
import com.android.wm.shell.common.TaskStackListenerImpl
import com.android.wm.shell.sysui.UserChangeListener
import android.app.TaskWindowingLayerRequestHandler.REMOTE_CALLBACK_RESULT_KEY
import android.app.TaskWindowingLayerRequestHandler.RESULT_APPROVED
import android.app.WindowConfiguration.WINDOWING_MODE_FREEFORM
import android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN
import android.app.WindowConfiguration.WINDOWING_MODE_UNDEFINED
import android.app.WindowConfiguration.ACTIVITY_TYPE_HOME
import android.graphics.Rect
import android.os.Bundle
import android.os.IBinder
import android.os.IRemoteCallback
import android.os.RemoteException
import android.view.Display.DEFAULT_DISPLAY
import android.view.SurfaceControl
import android.view.WindowManager.TRANSIT_CHANGE
import android.view.WindowManager.TRANSIT_CLOSE
import android.view.WindowManager.TRANSIT_TO_BACK
import android.window.TransitionInfo
import android.window.TransitionRequestInfo
import android.window.WindowContainerTransaction
import com.android.internal.protolog.ProtoLog
import com.android.window.flags.Flags
import com.android.wm.shell.RootTaskDisplayAreaOrganizer
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.common.MultiDisplayDragMoveIndicatorController
import com.android.wm.shell.desktopmode.ShellDesktopState
import com.android.wm.shell.desktopmode.WindowDragTransitionHandler
import com.android.wm.shell.pinnedlayer.phone.PinnedLayerUtils.getLayerPinnedWct
import com.android.wm.shell.pinnedlayer.phone.PinnedLayerUtils.getLayerUnpinnedWct
import com.android.wm.shell.pinnedlayer.phone.PinnedLayerUtils.getRemovedFromLayerWct
import com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_WINDOWING_LAYER
import com.android.wm.shell.recents.RecentsTransitionHandler
import com.android.wm.shell.recents.TaskStackTransitionObserver
import com.android.wm.shell.recents.RecentsTransitionStateListener
import com.android.wm.shell.shared.TransactionPool
import com.android.wm.shell.shared.TransitionUtil
import com.android.wm.shell.sysui.KeyguardChangeListener
import com.android.wm.shell.sysui.OverviewVisibilityChangeListener
import com.android.wm.shell.sysui.ShellController
import com.android.wm.shell.sysui.ShellInit
import com.android.wm.shell.transition.Transitions
import com.android.wm.shell.windowdecor.OnTaskRepositionAnimationListener

/**
 * Manages visible freeform tasks within the shared multitasking budget in the always-on-top
 * [WINDOWING_LAYER_PINNED] layer.
 *
 * The controller is the main decider when the task is pinned and it's responsible for dispatching
 * callbacks.
 */
class PinnedLayerController(
    shellInit: ShellInit,
    private val transitions: Transitions,
    private val shellDesktopState: ShellDesktopState,
    private val taskDisplayAreaOrganizer: RootTaskDisplayAreaOrganizer,
    private val shellTaskOrganizer: ShellTaskOrganizer,
    private val presentationController: PinnedLayerPresentationController,
    private val windowDragTransitionHandler: WindowDragTransitionHandler,
    private val windowRepositionAnimationHandler: PinnedWindowRepositionAnimationHandler,
    private val windowRepositionAnimator: PinnedWindowRepositionAnimator,
    private val transactionPool: TransactionPool,
    private val multiDisplayDragMoveIndicatorController: MultiDisplayDragMoveIndicatorController,
    private val visibilityFade: FloatingVisibilityFade = FloatingVisibilityFade(),
    private val surfaceTransactions: () -> SurfaceControl.Transaction = { SurfaceControl.Transaction() },
) : Transitions.TransitionObserver {

    // Stores ids of pinned TaskInfo.
    private val pinnedTasks = mutableSetOf<Int>()
    private var currentPinnedTaskId: Int? = null
    private val visiblePinnedTasks = linkedSetOf<Int>()
    private val minimizedTasks = mutableSetOf<Int>()
    private val minimizeState = FloatingMinimizeState()
    private var minimizeHandles: FloatingMinimizeHandles? = null
    // Transitions that hide a just minimized task; its handle appears when they finish.
    private val handleTransitions = mutableMapOf<Int, IBinder>()
    // Handles just removed, for the transition that brings their windows back.
    private val restoredHandleBounds = mutableMapOf<Int, Rect>()
    // Tasks the window limit minimized whose handles have not appeared yet.
    private val overflowTasks = mutableSetOf<Int>()
    private var showOverflowNotice: () -> Unit = {}
    private var hasPendingSplit: (Int) -> Boolean = { false }
    private var visibleTaskOrder = emptyList<Int>()

    @JvmOverloads
    fun canMinimizeTask(task: TaskInfo, isInSplitScreen: Boolean = false): Boolean =
        task.isFloatingWindow || presentationController.isTaskSupportedForPinning(task) &&
            (isInSplitScreen || task.windowingMode == WINDOWING_MODE_FULLSCREEN && !task.hasParentTask())

    fun setPendingSplitProvider(provider: (Int) -> Boolean) { hasPendingSplit = provider }

    fun getMinimizedTask(taskId: Int): RunningTaskInfo? =
        if (taskId in minimizeState.entries) shellTaskOrganizer.getRunningTaskInfo(taskId) else null

    fun canDragMinimizedTask(taskId: Int): Boolean {
        val task = getMinimizedTask(taskId) ?: return false
        return task.isFloatingWindow && task.displayId == DEFAULT_DISPLAY &&
            !keyguardShowing && !recentsRunning && !overviewShowing && hasPendingSplit(task.displayId)
    }

    private var miniInteractions: FloatingMiniController? = null
    private var frameRates: FloatingFrameRateController? = null
    private val miniListeners = mutableSetOf<(TaskInfo) -> Unit>()
    private val taskLeashes = mutableMapOf<Int, SurfaceControl>()
    private val hdrLeashes = mutableMapOf<Int, SurfaceControl>()
    private data class AppEntry(val component: android.content.ComponentName, val userId: Int,
        val displayId: Int, val destination: PinnedLayerPresentationController.EntryDestination)
    private val appEntries = mutableMapOf<IBinder, AppEntry>()
    private var sidebarExecutor: com.android.wm.shell.common.ShellExecutor? = null

    private val pendingRotations = mutableMapOf<IBinder, Pair<Int, Rect>>()
    // Expanded drags and inertia, which keep the stable area they started with.
    private val motionCancellers = mutableMapOf<Int, () -> Unit>()

    fun setFloatingMotionCanceller(taskId: Int, cancel: (() -> Unit)?) {
        if (cancel == null) motionCancellers -= taskId else motionCancellers[taskId] = cancel
    }

    fun isMini(task: TaskInfo): Boolean =
        presentationController.miniState.get(task.userId, task.taskId) != null

    fun addMiniListener(listener: (TaskInfo) -> Unit) { miniListeners += listener }
    fun removeMiniListener(listener: (TaskInfo) -> Unit) { miniListeners -= listener }
    fun isMiniAnimating(task: TaskInfo): Boolean = miniInteractions?.isAnimating(task) == true
    fun isMiniStashed(task: TaskInfo): Boolean = miniInteractions?.isStashed(task) == true
    fun isMiniUnstashing(task: TaskInfo): Boolean = miniInteractions?.isUnstashing(task) == true
    fun restoreMiniAfterUnstash(task: TaskInfo) { miniInteractions?.restoreAfterUnstash(task) }
    fun endMiniTap(task: TaskInfo) { miniInteractions?.endTap(task) }
    fun restoreMini(task: TaskInfo) {
        if (isMiniStashed(task)) miniInteractions?.unstash(task) else miniInteractions?.restore(task)
    }
    fun dismissMini(task: TaskInfo) {
        miniInteractions?.finishDismiss(task)
        sendTaskToBack(task)
    }
    fun beginMiniPinch(task: TaskInfo, span: Float, x: Float, y: Float): Boolean =
        !keyguardShowing && !recentsRunning && !overviewShowing &&
            miniInteractions?.beginPinch(task, span, x, y) == true
    @JvmOverloads
    fun moveMiniPinch(task: TaskInfo, span: Float, x: Float, y: Float, angle: Float = 0f) {
        miniInteractions?.movePinch(task, span, x, y, angle)
    }
    fun endMiniPinch(task: TaskInfo, cancelled: Boolean) {
        miniInteractions?.endPinch(task, cancelled)
    }
    fun beginMiniDrag(task: TaskInfo): Rect = miniInteractions?.beginDrag(task) ?: task.presentationBounds
    fun moveMini(task: TaskInfo, bounds: Rect) { miniInteractions?.move(task, bounds) }
    fun getMiniStashTarget(task: TaskInfo, bounds: Rect): FloatingMiniState.Edge =
        miniInteractions?.getStashTarget(task, bounds) ?: FloatingMiniState.Edge.NONE
    /** Ends a mini drag; the release velocity is in px/s. */
    @JvmOverloads
    fun endMiniDrag(task: TaskInfo, start: Rect, end: Rect, velocityX: Float = 0f,
        velocityY: Float = 0f) {
        miniInteractions?.onDragEnded(task, start, end, null, velocityX, velocityY)
    }
    fun enterMiniAfterResize(task: TaskInfo, restore: Rect, logical: Rect, restoreScale: Float,
        bounds: Rect, scale: Float) {
        miniInteractions?.enterAfterResize(task, restore, logical, restoreScale, bounds, scale)
    }


    fun hasExpandedFloatingWindows(): Boolean = getPinnedTasks().any {
        it.displayId == DEFAULT_DISPLAY && it.isFloatingWindow && it.isVisible &&
            it.taskId in visiblePinnedTasks && it.taskId !in minimizedTasks && !isMini(it)
    }

    fun tidyFloatingWindows(tasks: List<TaskInfo>) {
        if (keyguardShowing || recentsRunning || overviewShowing) return
        miniInteractions?.tidy(tasks.filter {
            it.displayId == DEFAULT_DISPLAY && it.isFloatingWindow && it.isVisible &&
                it.taskId in visiblePinnedTasks && it.taskId !in minimizedTasks
        })
    }

    fun getMiniDragTarget(task: TaskInfo, start: Rect, end: Rect) =
        miniInteractions?.getDragTarget(task, start, end)

    /** Mini destination at [corner] for [task] entering the floating layer, or null. */
    fun getMiniEntryTarget(task: TaskInfo, corner: FloatingMiniState.Corner):
        FloatingMiniController.DragTarget? {
        if (keyguardShowing || recentsRunning || overviewShowing ||
            task.displayId != DEFAULT_DISPLAY || isMini(task) ||
            !isPinningSupported(task)) return null
        val visible = presentationController.getPinEntryDestinationBounds(task) ?: return null
        return miniInteractions?.getEntryTarget(task, visible,
            presentationController.entryScale(task), corner)
    }

    /**
     * Adds a floating entry of [task] that lands as a mini window at [corner] in the same
     * transition, and records its mini state. Returns false, with nothing recorded, when it cannot.
     */
    fun prepareFloatingMiniTask(task: TaskInfo, wct: WindowContainerTransaction,
        corner: FloatingMiniState.Corner): Boolean {
        if (keyguardShowing || recentsRunning || overviewShowing ||
            task.displayId != DEFAULT_DISPLAY || isMini(task) ||
            !isPinningSupported(task)) return false
        val mini = miniInteractions ?: return false
        val visible = presentationController.getPinEntryDestinationBounds(task) ?: return false
        // Read before prepareFloatingTask, which clears the entry scale.
        val scale = presentationController.entryScale(task)
        val target = mini.getEntryTarget(task, visible, scale, corner) ?: return false
        val logical = presentationController.logicalEntryBounds(task, visible, scale)
            ?: return false
        if (!prepareFloatingTask(task, wct)) return false
        wct.setBounds(task.token, logical)
            .setFloatingWindowPresentation(task.token,
                android.graphics.Point(target.bounds.left, target.bounds.top), target.scale)
        enterMiniAfterResize(task, visible, logical, scale, target.bounds, target.scale)
        return true
    }

    /** Drops the mini state [prepareFloatingMiniTask] recorded when its transition did not land. */
    fun discardMiniEntry(task: TaskInfo) {
        miniInteractions?.remove(task)
    }

    /** Makes [taskId] a mini window at [corner] once the pending floating entry has finished. */
    fun enterMiniAtCorner(taskId: Int, corner: FloatingMiniState.Corner) {
        // The entry transition is already queued, so this runs after it finishes.
        transitions.runOnIdle {
            if (keyguardShowing || recentsRunning || overviewShowing) return@runOnIdle
            val task = shellTaskOrganizer.getRunningTaskInfo(taskId) ?: return@runOnIdle
            if (!task.isFloatingWindow || !task.isVisible || task.displayId != DEFAULT_DISPLAY ||
                taskId !in visiblePinnedTasks || taskId in minimizedTasks) return@runOnIdle
            miniInteractions?.enterAtCorner(task, corner)
        }
    }

    /** Returns expanded geometry without mini scale, stashing, or IME displacement. */
    fun getExpandedFloatingBounds(task: TaskInfo): Rect {
        val mini = presentationController.miniState.get(task.userId, task.taskId)
            ?: presentationController.recoverMini(task)
        return Rect(mini?.restore?.bounds ?: task.floatingWindowRestoreBounds)
    }

    fun originalFloatingAspect(task: TaskInfo): Float = presentationController.originalAspect(task)

    fun rememberManualOrientation(task: TaskInfo, landscape: Boolean, bounds: Rect) {
        if (task.isFloatingWindow) presentationController.setManualOrientation(task, landscape, bounds)
    }

    @JvmOverloads
    fun configureInteractions(context: Context, displayController: DisplayController,
        mainExecutor: com.android.wm.shell.common.ShellExecutor,
        backgroundExecutor: java.util.concurrent.Executor,
        taskStackObserver: TaskStackTransitionObserver? = null) {
        sidebarExecutor = mainExecutor
        taskStackObserver?.addTaskStackTransitionObserverListener(
            object : TaskStackTransitionObserver.TaskStackTransitionObserverListener {
                override fun onVisibleTasksChanged(visibleTasks: List<RunningTaskInfo>) {
                    visibleTaskOrder = visibleTasks.map { it.taskId }
                }

                override fun onTaskMovedToFrontThroughTransition(taskInfo: RunningTaskInfo) {
                    visibleTaskOrder = listOf(taskInfo.taskId) +
                        visibleTaskOrder.filter { it != taskInfo.taskId }
                }
            }, mainExecutor)
        frameRates = FloatingFrameRateController(context, shellTaskOrganizer, mainExecutor,
            presentationController.miniState, transitions = transitions)
        miniInteractions = FloatingMiniController(shellTaskOrganizer, displayController,
            presentationController.miniState) { task ->
            frameRates?.update()
            mainExecutor.execute { miniListeners.toList().forEach { it(task) } }
        }
        fun recover(task: RunningTaskInfo) {
            if (!task.isFloatingWindow || task.displayId != DEFAULT_DISPLAY) return
            if (task.taskId !in pinnedTasks) pin(task)
            val entry = presentationController.recoverMini(task)
                ?: presentationController.miniState.get(task.userId, task.taskId) ?: return
            miniInteractions?.recover(task, entry)
        }
        shellTaskOrganizer.addTaskAppearedListener(object : ShellTaskOrganizer.TaskAppearedListener {
            override fun onTaskAppeared(taskInfo: RunningTaskInfo, leash: SurfaceControl) {
                mainExecutor.execute {
                    shellTaskOrganizer.getRunningTaskInfo(taskInfo.taskId)?.let(::recover)
                }
            }
        })
        shellTaskOrganizer.initialTasks.forEach { recover(it.first) }
        context.registerReceiverForAllUsers(object : android.content.BroadcastReceiver() {
            override fun onReceive(context: Context, intent: android.content.Intent) {
                val userId = intent.getIntExtra(android.content.Intent.EXTRA_USER_HANDLE,
                    android.os.UserHandle.USER_NULL)
                if (intent.action == android.content.Intent.ACTION_USER_REMOVED &&
                    userId != android.os.UserHandle.USER_NULL) {
                    mainExecutor.execute { presentationController.removeUser(userId) }
                }
            }
        }, android.content.IntentFilter(android.content.Intent.ACTION_USER_REMOVED), null, null)
        showOverflowNotice = {
            android.widget.Toast.makeText(context,
                com.android.wm.shell.R.string.floating_window_limit_reached,
                android.widget.Toast.LENGTH_SHORT).show()
        }
        minimizeHandles = FloatingMinimizeHandles(context, displayController, minimizeState,
            mainExecutor, backgroundExecutor, { shellTaskOrganizer.getRunningTaskInfo(it) },
            ::restoreMinimizedTask, ::closeMinimizedTask,
            { presentationController.rememberHandle(it.userId, it.right, it.fractionY) },
            { canDragMinimizedTask(it.taskId) })
        transitions.setFloatingHandleBoundsProvider(::getTransitionHandleBounds)
        SidebarEdgeObserver(context, mainExecutor) { minimizeHandles?.setOccupied(it) }.start()
        displayController.addDisplayChangingController { displayId, from, to, _, wct ->
            if (displayId == DEFAULT_DISPLAY && from != to) {
                getPinnedTasks().forEach { task ->
                    if (miniInteractions?.rotate(task, from, to, wct) == true) return@forEach
                    val bounds = presentationController.getRotationBounds(task, from, to)
                    if (bounds != null) {
                        presentationController.applyPresentation(task, bounds, wct, task.floatingWindowScale)
                        minimizeState.entries[task.taskId]?.bounds?.set(bounds)
                    } else {
                        presentationController.refit(task, null, wct)?.let {
                            minimizeState.entries[task.taskId]?.bounds?.set(it)
                        }
                    }
                }
                presentationController.updateDisplayGeometry()
            }
        }
        displayController.addDisplayWindowListener(object : DisplayController.OnDisplaysChangedListener {
            override fun onDisplayAdded(displayId: Int) {
                if (displayId == DEFAULT_DISPLAY) onDisplayGeometryChanged()
            }
            override fun onStableInsetsChanging(displayId: Int, oldLayout: DisplayLayout) {
                if (displayId == DEFAULT_DISPLAY) onDisplayGeometryChanged()
            }
            override fun onDisplayConfigurationChanged(displayId: Int, configuration: Configuration) {
                frameRates?.clearDisplay(displayId)
                mainExecutor.execute { frameRates?.update() }
                if (displayId == DEFAULT_DISPLAY) {
                    onDisplayGeometryChanged()
                    minimizeHandles?.update()
                }
            }
            override fun onDisplayRemoved(displayId: Int) {
                frameRates?.removeDisplay(displayId)
            }
        })
    }

    /** Refits every floating window when the stable area or density changed without a rotation. */
    @VisibleForTesting
    fun onDisplayGeometryChanged() {
        val oldStable = presentationController.updateDisplayGeometry() ?: return
        motionCancellers.values.toList().forEach { it() }
        val wct = WindowContainerTransaction()
        getPinnedTasks().filter { it.displayId == DEFAULT_DISPLAY }.forEach { task ->
            val bounds = if (miniInteractions?.refit(task, oldStable, wct) == true) {
                presentationController.miniState.get(task.userId, task.taskId)?.bounds
            } else presentationController.refit(task, oldStable, wct)
            bounds?.let { minimizeState.entries[task.taskId]?.bounds?.set(it) }
        }
        if (!wct.isEmpty) shellTaskOrganizer.applyTransaction(wct)
    }

    /** Without a requested side the handle keeps its own, or takes the one the user last chose. */
    private fun addMinimizeHandle(task: TaskInfo, right: Boolean? = null,
        bounds: Rect = task.floatingWindowRestoreBounds) {
        val remembered = presentationController.getRememberedHandle(task.userId)
        minimizeState.minimize(task.taskId, task.userId, bounds,
            right ?: minimizeState.entries[task.taskId]?.right ?: remembered?.right ?: true,
            remembered?.fractionY ?: .5f)
        minimizeHandles?.update()
        if (minimizeState.entries[task.taskId]?.shown == true) return
        // The caller starts its transition right after this. Whatever becomes of that transition,
        // the handle must appear by the time Shell is idle.
        sidebarExecutor?.executeDelayed({
            transitions.runOnIdle { showMinimizeHandles(listOf(task.taskId)) }
        }, 0)
    }

    private fun showMinimizeHandles(taskIds: Collection<Int>) {
        // A restore or pin may have superseded a reservation before this callback ran.
        taskIds.filter { it !in minimizedTasks || it in visiblePinnedTasks }
            .forEach(::removeMinimizeHandle)
        taskIds.forEach { handleTransitions.remove(it) }
        if (minimizeState.show(taskIds)) minimizeHandles?.update()
        if (taskIds.any { it in overflowTasks }) {
            // One notice covers every window of the same overflow.
            overflowTasks.clear()
            if (!keyguardShowing && !recentsRunning && !overviewShowing) showOverflowNotice()
        }
    }

    private fun removeMinimizeHandle(taskId: Int) {
        handleTransitions.remove(taskId)
        overflowTasks -= taskId
        if (minimizeState.entries[taskId]?.shown == true) {
            minimizeHandles?.getBounds(taskId)?.let { bounds ->
                restoredHandleBounds[taskId] = bounds
                sidebarExecutor?.executeDelayed({
                    transitions.runOnIdle { restoredHandleBounds.remove(taskId) }
                }, 0)
            }
        }
        minimizeState.remove(taskId)
        minimizeHandles?.update()
    }

    private fun getTransitionHandleBounds(taskId: Int, minimizing: Boolean): Rect? = when {
        keyguardShowing || recentsRunning || overviewShowing -> null
        !minimizing -> restoredHandleBounds[taskId]
        minimizeState.entries[taskId]?.shown == false -> minimizeHandles?.getBounds(taskId)
        else -> null
    }

    /** Sends a minimized task to the back; its window is already hidden, so nothing animates. */
    private fun closeMinimizedTask(taskId: Int) {
        transitions.runOnIdle {
            val task = shellTaskOrganizer.getRunningTaskInfo(taskId) ?: run {
                removeMinimizeHandle(taskId)
                return@runOnIdle
            }
            if (keyguardShowing || recentsRunning || overviewShowing ||
                taskId !in minimizeState.entries) {
                minimizeHandles?.update()
                return@runOnIdle
            }
            unpin(task)
            shellTaskOrganizer.applyTransaction(getExitToBackWct(task))
        }
    }

    private fun restoreMinimizedTask(taskId: Int) {
        transitions.runOnIdle {
            if (keyguardShowing || recentsRunning || overviewShowing) return@runOnIdle
            val task = shellTaskOrganizer.getRunningTaskInfo(taskId) ?: run {
                removeMinimizeHandle(taskId)
                return@runOnIdle
            }
            if (taskId !in minimizeState.entries) return@runOnIdle
            val fullscreenTasks = shellTaskOrganizer.getRunningTasks(task.displayId).filter {
                it.taskId != taskId && it.isVisible && !it.isFloatingWindow &&
                    it.windowingMode == WINDOWING_MODE_FULLSCREEN
            }.associateBy { it.taskId }
            // Cached focus/activity time covers startup before the observer publishes an order.
            val topFullscreen = visibleTaskOrder.firstNotNullOfOrNull { fullscreenTasks[it] }
                ?: fullscreenTasks.values.firstOrNull { it.isFocused }
                ?: fullscreenTasks.values.maxByOrNull { it.lastActiveTime }
            if (topFullscreen?.activityType == ACTIVITY_TYPE_HOME) {
                maximizeTask(task)
                return@runOnIdle
            }
            val wct = WindowContainerTransaction()
            if (!prepareMinimizedTaskRestore(task, wct, expandMini = false)) return@runOnIdle
            transitions.startTransition(TRANSIT_CHANGE, wct, null)
        }
    }

    /** Shares floating restore state with callers that own the launch transition. */
    @JvmOverloads
    fun prepareMinimizedTaskRestore(task: TaskInfo, wct: WindowContainerTransaction,
        expandMini: Boolean = true): Boolean {
        if (keyguardShowing) return false
        val taskId = task.taskId
        val entry = minimizeState.entries[taskId]
        if (!task.isFloatingWindow) {
            if (entry != null) removeMinimizeHandle(taskId)
            return false
        }
        val mini = presentationController.miniState.get(task.userId, taskId)
            ?: presentationController.recoverMini(task)
        if (entry == null && (!expandMini || mini == null)) return false
        val restoreMini = expandMini && mini != null
        if (restoreMini && miniInteractions?.prepareRestore(task, wct) != true) return false
        val bounds = if (restoreMini) null else {
            mini?.let { Rect(it.bounds) }
                ?: presentationController.clampToDisplay(task, entry!!.bounds) ?: return false
        }
        minimizeOldestIfNeeded(task, wct)
        minimizedTasks -= taskId
        visiblePinnedTasks += taskId
        currentPinnedTaskId = taskId
        removeMinimizeHandle(taskId)
        wct.merge(getLayerPinnedWct(task.token), true)
        if (!restoreMini) {
            if (mini != null) {
                wct.setFloatingWindowPresentation(task.token,
                    android.graphics.Point(bounds!!.left, bounds.top), mini.scale)
            } else presentationController.applyPresentation(task, bounds!!, wct, task.floatingWindowScale)
        }
        wct.setHidden(task.token, false).reorder(task.token, true)
        return true
    }
    private var keyguardShowing = false
    private var recentsRunning = false
    private var overviewShowing = false
    private var floatingTasksHidden = false
    private var recentsVisibilityHandler: RecentsTransitionHandler? = null

    private val pinnedTasksListeners = mutableSetOf<PinnedTasksListener>()

    // Stores pin layer transitions that are in progress.
    private val activeTransitions = mutableMapOf<IBinder, MutableSet<ActiveTransition>>()

    init {
        shellInit.addInitCallback(this::onInit, this)
    }

    private fun onInit() {
        transitions.registerObserver(this)
        shellTaskOrganizer.addTaskAppearedListener(object : ShellTaskOrganizer.TaskAppearedListener {
            override fun onTaskAppeared(taskInfo: RunningTaskInfo, leash: SurfaceControl) {
                taskLeashes[taskInfo.taskId] = leash
                updateHdrHeadroom(taskInfo.taskId, taskInfo.isFloatingWindow)
            }
        })
        shellTaskOrganizer.initialTasks.forEach {
            taskLeashes[it.first.taskId] = it.second
            updateHdrHeadroom(it.first.taskId, it.first.isFloatingWindow)
            recoverMinimized(it.first)
        }
        shellTaskOrganizer.addTaskVanishedListener(object : ShellTaskOrganizer.TaskVanishedListener {
            override fun onTaskVanished(taskInfo: RunningTaskInfo) {
                visibleTaskOrder = visibleTaskOrder.filter { it != taskInfo.taskId }
                updateHdrHeadroom(taskInfo.taskId, false)
                taskLeashes.remove(taskInfo.taskId)
                if (taskInfo.isFloatingWindow || taskInfo.taskId in pinnedTasks) {
                    unpin(taskInfo)
                    presentationController.forgetTask(taskInfo.taskId)
                }
            }
        })
        shellTaskOrganizer.addTaskInfoChangedListener(object : ShellTaskOrganizer.TaskInfoChangedListener {
            override fun onTaskInfoChanged(taskInfo: RunningTaskInfo) {
                // Let the transition start transaction change HDR ownership atomically first.
                transitions.runOnIdle {
                    shellTaskOrganizer.getRunningTaskInfo(taskInfo.taskId)?.let {
                        updateHdrHeadroom(it.taskId, it.isFloatingWindow)
                    }
                }
                if (taskInfo.isFloatingWindow && taskInfo.taskId in pinnedTasks) {
                    consumeAppEntry(taskInfo, false)?.let { entry ->
                        // Keep the entry until the opening request consumes its task snapshot.
                        if (taskInfo.floatingWindowRestoreBounds != entry.bounds ||
                            taskInfo.floatingWindowScale != entry.scale) {
                            val wct = WindowContainerTransaction()
                            presentationController.applyPresentation(taskInfo, entry.bounds, wct, entry.scale)
                            shellTaskOrganizer.applyTransaction(wct)
                        }
                        return
                    }
                    presentationController.recoverMini(taskInfo)?.let {
                        miniInteractions?.recover(taskInfo, it)
                    }
                    miniInteractions?.onTaskInfoChanged(taskInfo)
                    presentationController.rememberBounds(taskInfo)
                } else if (!taskInfo.isFloatingWindow && taskInfo.taskId in pinnedTasks) {
                    unpin(taskInfo)
                }
            }
        })
    }

    /** At startup only a minimized window is floating, hidden and not always on top. */
    private fun recoverMinimized(task: RunningTaskInfo) {
        if (!task.isFloatingWindow || task.displayId != DEFAULT_DISPLAY || task.isVisible ||
            task.configuration.windowConfiguration.isAlwaysOnTop) return
        minimizedTasks += task.taskId
        visiblePinnedTasks -= task.taskId
        if (task.taskId !in pinnedTasks) pin(task)
        addMinimizeHandle(task)
    }

    /**
     * Provides transitions that are currently being processed by this controller.
     *
     * @param transition an [IBinder] token for the given transitions.
     * @return a [Set] of [ActiveTransition], never returns `null`.
     */
    fun getActiveTransitions(transition: IBinder): Set<ActiveTransition> =
        activeTransitions.getOrDefault(transition, emptySet())

    /**
     * Provides currently pinned task.
     *
     * @return a pinned [TaskInfo].
     */
    fun getCurrentPinnedTask(): TaskInfo? {
        return (currentPinnedTaskId?.takeIf { it in visiblePinnedTasks }
                ?: visiblePinnedTasks.lastOrNull())
            ?.let { shellTaskOrganizer.getRunningTaskInfo(it) }
    }

    /**
     * Checks whether a task with [taskId] is pinned.
     *
     * The task is considered to be pinned when the API call has triggered a transition and it
     * reported to be ready, marking that the Core has applied changes to the task.
     *
     * @param taskId an id of task to check for pinned state.
     * @return `true` when the task is pinned, `false` otherwise.
     * @see Transitions.TransitionObserver.onTransitionReady
     */
    fun isPinned(taskId: Int): Boolean =
        shellTaskOrganizer.getRunningTaskInfo(taskId)?.isFloatingWindow == true ||
            pinnedTasks.contains(taskId) ||
            activeTransitions.values.any { pending ->
                pending.any { it is ActiveTransition.Pin && it.taskInfo.taskId == taskId }
            }

    /** Returns all live floating tasks, including minimized tasks. */
    fun getPinnedTasks(): List<TaskInfo> =
        pinnedTasks.mapNotNull { shellTaskOrganizer.getRunningTaskInfo(it) }

    /** Registers visibility policy after Shell dependencies have been constructed. */
    @JvmOverloads
    fun configureVisibility(
        shellController: ShellController,
        recentsTransitionHandler: RecentsTransitionHandler,
        taskStackListener: TaskStackListenerImpl? = null,
    ) {
        recentsVisibilityHandler = recentsTransitionHandler
        taskStackListener?.addListener(object : TaskStackListenerCallback {
            override fun onTaskMovedToFront(taskInfo: RunningTaskInfo) {
                visibleTaskOrder = listOf(taskInfo.taskId) +
                    visibleTaskOrder.filter { it != taskInfo.taskId }
            }

            override fun onActivityRestartAttempt(task: RunningTaskInfo, homeTaskVisible: Boolean,
                clearedTask: Boolean, wasVisible: Boolean) {
                if (keyguardShowing || recentsRunning || overviewShowing ||
                    task.displayId != DEFAULT_DISPLAY) return
                // A split that takes a minimized window reports it here before the organizer does.
                if (!task.isFloatingWindow) return
                val current = shellTaskOrganizer.getRunningTaskInfo(task.taskId) ?: return
                if (isMini(current) && current.taskId !in minimizedTasks) {
                    miniInteractions?.restore(current)
                    return
                }
                val wct = WindowContainerTransaction()
                if (prepareMinimizedTaskRestore(current, wct)) {
                    transitions.startTransition(TRANSIT_CHANGE, wct, null)
                }
            }
        })
        shellController.addUserChangeListener(object : UserChangeListener {
            override fun onUserChanged(newUserId: Int, userContext: Context) {
                minimizeHandles?.setUsers(setOf(newUserId))
            }
            override fun onUserProfilesChanged(profiles: List<UserInfo>) {
                minimizeHandles?.setUsers(profiles.map { it.id }.toSet())
            }
        })
        shellController.addKeyguardChangeListener(object : KeyguardChangeListener {
            override fun onKeyguardVisibilityChanged(
                visible: Boolean, occluded: Boolean, animatingDismiss: Boolean,
            ) {
                keyguardShowing = visible
                updateVisibility()
            }
        })
        shellController.addOverviewVisibilityChangeListener(
            object : OverviewVisibilityChangeListener {
                override fun onOverviewShown(displayId: Int) {
                    if (displayId != DEFAULT_DISPLAY) return
                    overviewShowing = true
                    updateVisibility()
                }

                override fun onOverviewHidden(displayId: Int) {
                    if (displayId != DEFAULT_DISPLAY) return
                    overviewShowing = false
                    updateVisibility()
                }
            }
        )
        recentsTransitionHandler.addTransitionStateListener(
            object : RecentsTransitionStateListener {
                override fun onTransitionSurfacesCommitted(displayId: Int) {
                    if (displayId != DEFAULT_DISPLAY) return
                    overviewShowing = shellController.isOverviewVisible(displayId)
                    updateVisibility()
                    raiseAfterRecents()
                }

                override fun onTransitionFinishedToHome(displayId: Int) {
                    if (displayId != DEFAULT_DISPLAY) return
                    recentsRunning = false
                    overviewShowing = shellController.isOverviewVisible(displayId)
                    updateVisibility()
                }

                override fun onTransitionStateChanged(state: Int, displayId: Int) {
                    if (displayId != DEFAULT_DISPLAY) return
                    recentsRunning = RecentsTransitionStateListener.isRunning(state)
                    overviewShowing = shellController.isOverviewVisible(displayId)
                    if (recentsRunning) {
                        updateVisibility()
                    } else {
                        // Cleanup precedes the final transaction; reconcile again on commit.
                        updateVisibility()
                    }
                }
            }
        )
    }

    // Recents layers the task it opens itself. WM does not re-apply the unchanged layer of an
    // always-on-top floating task that took no part in that transition, so the opened task can
    // cover it until the next layout. Put visible floating tasks back on top, keeping their order.
    private fun raiseAfterRecents() {
        if (keyguardShowing || overviewShowing || recentsRunning) return
        val tasks = getPinnedTasks().filter { it.taskId !in minimizedTasks }
            .sortedByDescending { visibleTaskOrder.indexOf(it.taskId).let { i ->
                if (i < 0) Int.MAX_VALUE else i } }
        if (tasks.isEmpty()) return
        surfaceTransactions().use { t ->
            tasks.forEachIndexed { i, task ->
                taskLeashes[task.taskId]?.takeIf { it.isValid }?.let {
                    t.setLayer(it, RAISED_FLOATING_LAYER + i)
                }
            }
            t.apply()
        }
    }

    private fun fadeSurfaces(): List<SurfaceControl> =
        getPinnedTasks().filter { it.taskId !in minimizedTasks }
            .mapNotNull { taskLeashes[it.taskId]?.takeIf { leash -> leash.isValid } }

    // Hides at once. Alpha returns to 1 only after the hide, so no frame shows the surface opaque.
    private fun hideFloatingTasks() {
        recentsVisibilityHandler?.setFloatingTasksHidden(DEFAULT_DISPLAY, true)
        val wct = WindowContainerTransaction()
        getPinnedTasks().filter { it.taskId !in minimizedTasks }.forEach {
            wct.setHidden(it.token, true)
        }
        if (!wct.isEmpty) {
            shellTaskOrganizer.applyTransaction(wct)
        }
        visibilityFade.reset()
        floatingTasksHidden = true
    }

    private fun updateVisibility() {
        // A Home gesture runs Recents before Overview is actually shown.
        val hidden = keyguardShowing || overviewShowing
        minimizeHandles?.setVisible(!hidden)
        if (hidden) {
            // Keyguard never fades; Overview fades only windows that are currently visible.
            if (!keyguardShowing && !floatingTasksHidden) {
                if (visibilityFade.isRunning && visibilityFade.target == 0f) return
                val surfaces = fadeSurfaces()
                if (surfaces.isNotEmpty()) {
                    visibilityFade.fadeOut(surfaces) { hideFloatingTasks() }
                    return
                }
            }
            hideFloatingTasks()
            return
        }
        val wct = WindowContainerTransaction()
        if (visibilityFade.isRunning) {
            // Repeated calls keep a fade-in going; a fade-out that did not hide yet reverses.
            if (!recentsRunning) minimizeOverflow(MultitaskingWindowLimit.splitLeaves(
                shellTaskOrganizer.getRunningTasks(DEFAULT_DISPLAY)), wct)
            if (!wct.isEmpty) shellTaskOrganizer.applyTransaction(wct)
            if (visibilityFade.target == 0f) visibilityFade.fadeIn(fadeSurfaces())
            return
        }
        val wasHidden = floatingTasksHidden
        // Show the surfaces at alpha 0 so the reveal does not flash them opaque.
        val faded = if (wasHidden) fadeSurfaces() else emptyList()
        if (faded.isNotEmpty()) visibilityFade.snap(faded, 0f)
        if (!recentsRunning) minimizeOverflow(MultitaskingWindowLimit.splitLeaves(
            shellTaskOrganizer.getRunningTasks(DEFAULT_DISPLAY)), wct)
        getPinnedTasks().filter { it.taskId !in minimizedTasks }.forEach {
            wct.setHidden(it.token, false)
        }
        if (!wct.isEmpty) {
            shellTaskOrganizer.applyTransaction(wct)
        }
        var shown = faded
        if (faded.isEmpty()) {
            recentsVisibilityHandler?.setFloatingTasksHidden(DEFAULT_DISPLAY, false)
        } else {
            val extra = recentsVisibilityHandler
                ?.setFloatingTasksHidden(DEFAULT_DISPLAY, false, 0f).orEmpty()
            shown = faded + extra.filter { s -> faded.none { it === s } }
        }
        // Overview can close after Recents committed its final layers, for example when Back
        // resumes the previous app. Raise the revealed floating tasks above that app again.
        if (wasHidden) raiseAfterRecents()
        floatingTasksHidden = false
        if (shown.isNotEmpty()) visibilityFade.fadeIn(shown)
    }

    fun canResolveSidebarSplit(): Boolean = !keyguardShowing && !recentsRunning && !overviewShowing

    fun canLaunchNewWindow(task: TaskInfo): Boolean =
        canResolveSidebarSplit() && isPinningSupported(task)

    /** Read-only geometry query; no pinning or remembered-entry state changes during hover. */
    fun calculateSidebarEntry(component: android.content.ComponentName, userId: Int, displayId: Int,
        info: android.content.pm.ActivityInfo, existing: TaskInfo?, x: Int, y: Int):
        PinnedLayerPresentationController.EntryDestination? =
        presentationController.calculateAppEntry(component, userId, displayId, info, existing, x, y)

    /** Carries the previewed presentation through the existing launch-cookie handoff. */
    fun setSidebarLaunchOptions(options: android.app.ActivityOptions,
        component: android.content.ComponentName, userId: Int, displayId: Int,
        destination: PinnedLayerPresentationController.EntryDestination): IBinder? {
        // Refuse destinations the presentation cannot represent
        presentationController.logicalEntryBounds(destination, displayId) ?: return null
        val cookie = android.os.Binder()
        appEntries[cookie] = AppEntry(component, userId, displayId, destination)
        // Expire refused launches on the same Shell executor that owns the presentation map.
        sidebarExecutor?.executeDelayed({ appEntries.remove(cookie) }, 10_000)
        options.setLaunchCookie(cookie)
        // WM treats launch bounds as visible floating bounds; logical (unscaled) bounds open the window
        // larger than the preview until the cookie's presentation shrinks it
        options.setLaunchBounds(android.graphics.Rect(destination.bounds))
        return cookie
    }

    fun clearSidebarLaunch(cookie: IBinder) { appEntries.remove(cookie) }

    private fun consumeAppEntry(task: TaskInfo, consume: Boolean = true):
        PinnedLayerPresentationController.EntryDestination? {
        val cookie = task.launchCookies.firstOrNull { appEntries.containsKey(it) } ?: return null
        val entry = appEntries[cookie] ?: return null
        if (entry.userId != task.userId || entry.displayId != task.displayId ||
            (entry.component != task.baseActivity && entry.component != task.realActivity &&
                entry.component != task.baseIntent?.component)) {
            appEntries.remove(cookie)
            return null
        }
        if (presentationController.miniState.get(task.userId, task.taskId) != null ||
            presentationController.recoverMini(task) != null) {
            appEntries.remove(cookie)
            return null
        }
        if (consume) appEntries.remove(cookie)
        return entry.destination
    }

    fun getFloatingLaunchBounds(task: TaskInfo): Rect? =
        presentationController.getPinEntryDestinationBounds(task)

    /** Adds entry properties before starting a Shell-owned transition. */
    fun prepareFloatingTask(task: TaskInfo, wct: WindowContainerTransaction): Boolean =
        prepareFloatingTask(task, wct, null, false)

    @JvmOverloads
    fun prepareFloatingTask(task: TaskInfo, wct: WindowContainerTransaction,
        visibleBounds: Rect?, minimized: Boolean, right: Boolean? = null,
        manualOrientation: Boolean = true): Boolean {
        if (!isPinningSupported(task)) return false
        val mini = presentationController.miniState.get(task.userId, task.taskId)
            ?: presentationController.recoverMini(task)
        val initial = mini?.bounds ?: presentationController.getPinEntryDestinationBounds(task)
            ?: return false
        val bounds = if (mini != null) Rect(mini.bounds) else
            visibleBounds?.let { presentationController.getPreservedEntryBounds(task, it) } ?: initial
        if (!minimized) minimizeOldestIfNeeded(task, wct)
        pinnedTasks += task.taskId
        visiblePinnedTasks += task.taskId
        minimizedTasks -= task.taskId
        removeMinimizeHandle(task.taskId)
        wct.merge(getLayerPinnedWct(task.token), true)
        val scale = presentationController.entryScale(task)
        if (visibleBounds != null && manualOrientation) {
            presentationController.setManualOrientation(task, bounds.width() > bounds.height(), bounds)
        }
        presentationController.applyPresentation(task, bounds, wct, scale)
        wct.setHidden(task.token, keyguardShowing || overviewShowing)
        if (minimized) {
            visiblePinnedTasks -= task.taskId
            minimizedTasks += task.taskId
            addMinimizeHandle(task, right, bounds)
            wct.merge(getLayerUnpinnedWct(task.token, isMinimizing = true), true)
        }
        return true
    }

    companion object {
        private const val RAISED_FLOATING_LAYER = 1_000_000

        const val MAX_VISIBLE_FLOATING_TASKS = MultitaskingWindowLimit.MAX_WINDOWS
    }

    private fun minimizeOldestIfNeeded(task: TaskInfo, wct: WindowContainerTransaction) {
        val split = MultitaskingWindowLimit.splitLeaves(
            shellTaskOrganizer.getRunningTasks(task.displayId)) - task.taskId
        overflowTasks += minimizeOverflow(split, wct, task.taskId)
    }

    private fun minimizeOverflow(split: Set<Int>, wct: WindowContainerTransaction,
        incoming: Int? = null): List<Int> {
        val floating = visiblePinnedTasks.filter { id ->
            shellTaskOrganizer.getRunningTaskInfo(id)?.displayId == DEFAULT_DISPLAY
        }
        return MultitaskingWindowLimit.overflow(split, floating, incoming).onEach { oldestId ->
            visiblePinnedTasks -= oldestId
            minimizedTasks += oldestId
            shellTaskOrganizer.getRunningTaskInfo(oldestId)?.let { oldest ->
                presentationController.rememberBounds(oldest)
                addMinimizeHandle(oldest)
                wct.merge(getLayerUnpinnedWct(oldest.token, isMinimizing = true), true)
                wct.setHidden(oldest.token, true)
            }
        }
    }

    /** Every split/float entry, including launches joining an existing transition, arrives here. */
    private fun enforceMultitaskingLimit(info: TransitionInfo) {
        if (keyguardShowing || recentsRunning || overviewShowing) return
        val tasks = shellTaskOrganizer.getRunningTasks(DEFAULT_DISPLAY).associateBy { it.taskId }
            .toMutableMap()
        val closing = mutableSetOf<Int>()
        info.changes.forEach { change ->
            val task = change.taskInfo ?: return@forEach
            if (task.displayId != DEFAULT_DISPLAY) return@forEach
            if (TransitionUtil.isClosingType(change.mode)) closing += task.taskId
            else tasks[task.taskId] = task
        }
        do {
            val removed = tasks.values.filter {
                it.taskId in closing || it.parentTaskId in closing
            }.map { it.taskId }
            closing.addAll(removed)
            removed.forEach { tasks.remove(it) }
        } while (removed.isNotEmpty())
        val split = MultitaskingWindowLimit.splitLeaves(tasks.values)
        val wct = WindowContainerTransaction()
        overflowTasks += minimizeOverflow(split, wct)
        if (!wct.isEmpty) shellTaskOrganizer.applyTransaction(wct)
    }

    fun canRotateTask(task: TaskInfo): Boolean =
        presentationController.getManualRotationBounds(task) != null

    fun rotateTask(task: TaskInfo): Boolean {
        val bounds = presentationController.getManualRotationBounds(task) ?: return false
        val landscape = bounds.width() > bounds.height()
        presentationController.setManualOrientation(task, landscape, bounds)
        val wct = WindowContainerTransaction()
        presentationController.applyPresentation(task, bounds, wct, task.floatingWindowScale)
        val startBounds = Rect(task.presentationBounds)
        val transition = transitions.startTransition(TRANSIT_CHANGE, wct, null)
        pendingRotations[transition] = task.taskId to startBounds
        return true
    }

    /** Minimizes a task into the floating edge handles while retaining its Recents identity. */
    @JvmOverloads
    fun minimizeTask(task: TaskInfo, right: Boolean? = null): Boolean {
        val wct = if (isPinned(task.taskId)) {
            presentationController.rememberBounds(task)
            unpin(task, rememberAsPinned = true, right = right)
            getLayerUnpinnedWct(task.token, isMinimizing = true).setHidden(task.token, true)
        } else {
            if (task.windowingMode != WINDOWING_MODE_FULLSCREEN || task.hasParentTask()) return false
            WindowContainerTransaction().also {
                if (!prepareFloatingTask(task, it, null, minimized = true, right = right)) return false
            }
        }
        transitions.startTransition(TRANSIT_TO_BACK, wct, null)
        return true
    }

    /** Leaves the floating layer when maximizing, without replacing the task. */
    fun maximizeTask(task: TaskInfo): Boolean {
        if (!isPinned(task.taskId)) return false
        presentationController.rememberBounds(task)
        unpin(task)
        val wct = getRemovedFromLayerWct(task.token)
            .setHidden(task.token, false)
            .setWindowingMode(task.token, WINDOWING_MODE_FULLSCREEN)
            .setBounds(task.token, Rect())
            .reorder(task.token, true)
        transitions.startTransition(TRANSIT_CHANGE, wct, null)
        return true
    }

    /** Clears floating ownership without bringing a departing task back to the foreground. */
    private fun getExitToBackWct(task: TaskInfo): WindowContainerTransaction =
        getRemovedFromLayerWct(task.token)
            .setWindowingMode(task.token, WINDOWING_MODE_UNDEFINED)
            .setBounds(task.token, Rect())
            .setHidden(task.token, false)
            .reorder(task.token, false)

    /** Completes a root Back after the app has exhausted its own navigation. */
    fun onFloatingTaskRootBack(task: RunningTaskInfo) {
        if (!task.isFloatingWindow || keyguardShowing || recentsRunning || overviewShowing) return
        if (isMini(task) || presentationController.recoverMini(task) != null ||
            task.taskId in minimizedTasks) {
            minimizeTask(task)
            return
        }
        ProtoLog.v(WM_SHELL_WINDOWING_LAYER, "Leaving floating mode after root Back taskId=%d", task.taskId)
        val transition = transitions.startTransition(TRANSIT_TO_BACK, getExitToBackWct(task), null)
        activeTransitions[transition] = mutableSetOf(
            ActiveTransition.Unpin(task, exitFloating = true))
    }

    /** Handles an app departure while retaining actual minis and Shell visibility policy. */
    fun shouldLeaveFloatingOnBack(task: TaskInfo): Boolean =
        task.isFloatingWindow && !isMini(task) && presentationController.recoverMini(task) == null &&
            task.taskId !in minimizedTasks &&
            !keyguardShowing && !recentsRunning && !overviewShowing

    /**
     * Pins a task and adds it to the active transitions for the given transition token.
     *
     * @param transition a transition token.
     * @param task a task to pin.
     * @param remoteCallback a callback to notify about the result of the operation.
     * @return a [WindowContainerTransaction] that contains pinned properties or `null` if the
     *   pinning is not supported for given task.
     */
    fun pinTask(
        transition: IBinder,
        task: TaskInfo,
        remoteCallback: IRemoteCallback?,
    ): WindowContainerTransaction? {
        if (!isPinningSupported(task)) {
            return null
        }
        // Only requests by apps have a callback. They are granted where desktop mode is supported;
        // users can float windows without it.
        if (
            remoteCallback != null &&
                !isPinned(task.taskId) &&
                !shellDesktopState.isDesktopModeSupportedOnDisplay(task.displayId)
        ) {
            return null
        }
        ProtoLog.v(
            WM_SHELL_WINDOWING_LAYER,
            "pinTask: Added pending pin transition=%s taskId=%d, callback=%s",
            transition,
            task.taskId,
            remoteCallback,
        )
        return WindowContainerTransaction().apply {
            val transitions = activeTransitions.getOrPut(transition) { mutableSetOf() }
            val appEntry = consumeAppEntry(task)
            val mini = presentationController.miniState.get(task.userId, task.taskId)
                ?: presentationController.recoverMini(task)
            val bounds = mini?.bounds ?: appEntry?.bounds ?:
                if (task.taskId !in pinnedTasks) {
                    presentationController.getPinEntryDestinationBounds(task)
                } else {
                    presentationController.clampToDisplay(
                        task,
                        task.floatingWindowRestoreBounds,
                    )
                }
            transitions += ActiveTransition.Pin(task, remoteCallback)
            minimizeOldestIfNeeded(task, this)
            visiblePinnedTasks += task.taskId
            minimizedTasks -= task.taskId
            removeMinimizeHandle(task.taskId)
            merge(getLayerPinnedWct(task.token), /* transfer= */ true)
            bounds?.let { presentationController.applyPresentation(task, it, this,
                appEntry?.scale ?: presentationController.entryScale(task)) }
            setHidden(task.token, keyguardShowing || overviewShowing)

        }
    }

    /**
     * Unpins a specific task and adds it to the active transitions for the given transition token.
     *
     * @param transition a transition token.
     * @param task a task to unpin.
     * @param unpinStrategy a strategy for unpinning.
     * @return a [WindowContainerTransaction] that performs unpinning.
     */
    fun unpinTask(
        transition: IBinder,
        task: TaskInfo,
        unpinStrategy: UnpinStrategy,
    ): WindowContainerTransaction {
        ProtoLog.v(
            WM_SHELL_WINDOWING_LAYER,
            "unpinTask: Added pending unpin transition=%s taskId=%d, unpinStrategy=%s",
            transition,
            task.taskId,
            unpinStrategy,
        )
        val transitions = activeTransitions.getOrPut(transition) { mutableSetOf() }
        transitions += ActiveTransition.Unpin(task, unpinStrategy == UnpinStrategy.HIDE,
            exitFloating = unpinStrategy == UnpinStrategy.BACK)

        return when (unpinStrategy) {
            UnpinStrategy.HIDE,
            UnpinStrategy.CLOSE ->
                getLayerUnpinnedWct(task.token, isMinimizing = unpinStrategy == UnpinStrategy.HIDE)
            UnpinStrategy.BACK -> getExitToBackWct(task)
            UnpinStrategy.CLEAN -> getRemovedFromLayerWct(task.token)
                .setBounds(task.token, task.presentationBounds)
        }
    }

    /**
     * Starts a transition to close a pinned task.
     *
     * @param task a [TaskInfo] of the task to close.
     * @return `true` if the task closing transition has been started, `false` otherwise.
     */
    fun closeTask(task: TaskInfo): Boolean {
        if (isNotPinned(task.taskId)) {
            ProtoLog.v(
                WM_SHELL_WINDOWING_LAYER,
                "closeTask: the task=%s is not pinned. Skipping.",
                task,
            )
            return false
        }

        ProtoLog.v(WM_SHELL_WINDOWING_LAYER, "closeTask: starting unpin transition task=%s", task)
        val wct = WindowContainerTransaction()
        wct.removeTask(task.token)
        val transition = transitions.startTransition(TRANSIT_CLOSE, wct, /* handler= */ null)
        activeTransitions[transition] = mutableSetOf(ActiveTransition.Unpin(task))
        return true
    }

    /**
     * Starts a transition that moves a pinned task to the back after the user closed its window.
     *
     * Unlike [closeTask] the task is not removed: it stays in Recents with its process alive.
     *
     * @param task a [TaskInfo] of the task to send to the back.
     * @return `true` if the transition has been started, `false` otherwise.
     */
    fun sendTaskToBack(task: TaskInfo): Boolean {
        if (isNotPinned(task.taskId)) {
            ProtoLog.v(WM_SHELL_WINDOWING_LAYER, "sendTaskToBack: the task=%s is not pinned. Skipping.", task)
            return false
        }

        ProtoLog.v(WM_SHELL_WINDOWING_LAYER, "sendTaskToBack: starting exit transition task=%s", task)
        val transition = transitions.startTransition(TRANSIT_TO_BACK, getExitToBackWct(task), null)
        activeTransitions[transition] = mutableSetOf(
            ActiveTransition.Unpin(task, exitFloating = true))
        return true
    }

    /**
     * Starts a transition to move a task to a display with a given display id.
     *
     * Current method will set bounds considering constraints and valid drag area on display.
     *
     * @param task a [TaskInfo] that should be moved to another display.
     * @param displayId a new display id to move task to.
     * @param bounds a [Rect] representing new bounds the task wants to be placed at relative to the
     *   [displayId] coordinate system.
     * @return `true` when started a transition to move task to a new display, `false` otherwise.
     */
    fun moveToDisplay(
        task: TaskInfo,
        displayId: Int,
        bounds: Rect? = null,
        handler: Transitions.TransitionHandler? = null,
    ): Boolean {
        val wct = getMoveToDisplayChanges(task, displayId, bounds) ?: return false
        transitions.startTransition(TRANSIT_CHANGE, wct, handler)
        return true
    }

    /**
     * Provides [WindowContainerTransaction] changes to be added on display disconnection.
     *
     * If a destination display is not eligible to host pinned tasks the task will be closed by
     * default.
     *
     * @param transition a running display disconnect transition.
     * @param disconnectedDisplayId a display id that was disconnected.
     * @param destinationDisplayId a display id that should host a pinned task.
     * @return a [WindowContainerTransaction] that stores operations to move a task to a display or
     *   close it.
     */
    fun getDisplayDisconnectChanges(
        transition: IBinder,
        disconnectedDisplayId: Int,
        destinationDisplayId: Int,
    ): WindowContainerTransaction? {
        val task = getCurrentPinnedTask() ?: return null

        // This method can be called for any disconnected display and pinned task may not be on it,
        // so we filter such displays out.
        if (task.displayId != disconnectedDisplayId) {
            return null
        }

        ProtoLog.d(
            WM_SHELL_WINDOWING_LAYER,
            "onDisplayDisconnect: disconnectedDisplayId=%d, destinationDisplayId=%d, task=%d",
            disconnectedDisplayId,
            destinationDisplayId,
            task.taskId,
        )

        val finalBounds =
            presentationController.getPinEntryDestinationBounds(task, destinationDisplayId)
        val moveWct = getMoveToDisplayChanges(task, destinationDisplayId, finalBounds)
        if (moveWct != null && !moveWct.isEmpty) {
            return moveWct
        }

        return unpinTask(transition, task, UnpinStrategy.CLOSE)
    }

    private fun getMoveToDisplayChanges(
        task: TaskInfo,
        displayId: Int,
        bounds: Rect? = null,
    ): WindowContainerTransaction? {
        val displayAreaInfo = taskDisplayAreaOrganizer.getDisplayAreaInfo(displayId)
        val isPinned = isPinned(task.taskId)
        val isSameDisplay = task.displayId == displayId
        val isDisplayUnavailable = displayAreaInfo == null
        val isDisplayEligibleTarget =
            displayId == DEFAULT_DISPLAY &&
                (shellDesktopState.isEligibleWindowDropTarget(displayId, task.taskId) ||
                    // A display without desktop mode never becomes a desktop drop target.
                    !shellDesktopState.isDesktopModeSupportedOnDisplay(displayId) &&
                    shellDesktopState.isFloatingWindowSupportedOnDisplay(displayId))
        ProtoLog.d(
            WM_SHELL_WINDOWING_LAYER,
            "moveToDisplay: task=%d, displayId=%d, isPinned=%b, isSameDisplayRequest=%b, " +
                "isDisplayUnavailable=%b, isDisplayEligibleDropTarget=%b",
            task.taskId,
            displayId,
            isPinned,
            isSameDisplay,
            isDisplayUnavailable,
            isDisplayEligibleTarget,
        )

        if (!isPinned || isSameDisplay || isDisplayUnavailable || !isDisplayEligibleTarget) {
            ProtoLog.v(
                WM_SHELL_WINDOWING_LAYER,
                "moveToDisplay: skipping for the task=%s and display=%s.",
                task,
                displayAreaInfo,
            )
            return null
        }

        val finalBounds =
            bounds?.let { newBounds ->
                presentationController.clampToDisplay(task, newBounds, displayId)
            }
        ProtoLog.v(
            WM_SHELL_WINDOWING_LAYER,
            "moveToDisplay: moving a task=%s to display=%s.\n " +
                "Original bounds=%s, clamped bounds=%s",
            task,
            displayAreaInfo,
            bounds,
            finalBounds,
        )
        val wct = WindowContainerTransaction()
        if (finalBounds != null) {
            wct.setBounds(task.token, finalBounds)
        }

        wct.reparent(task.token, displayAreaInfo.token, /* onTop= */ true)
        return wct
    }

    /**
     * Starts a focus change transitions.
     *
     * This function will also move the task to front, but since always-on-top task are effectively
     * in front, that should only cause a focus change.
     *
     * @param task a [TaskInfo] that should be focused.
     */
    fun requestFocus(task: TaskInfo) {
        if (isNotPinned(task.taskId)) {
            ProtoLog.v(
                WM_SHELL_WINDOWING_LAYER,
                "requestFocus: the task=%s is not pinned. Skipping.",
                task,
            )
            return
        }

        ProtoLog.v(
            WM_SHELL_WINDOWING_LAYER,
            "requestFocus: starting focus transition task=%s",
            task,
        )
        val wct = WindowContainerTransaction()
        wct.reorder(task.token, /* onTop= */ true, /* includingParents= */ true)
        transitions.startTransition(TRANSIT_CHANGE, wct, null)
    }

    private fun finishFloatingMove(leash: SurfaceControl, taskInfo: TaskInfo,
        dragStartBounds: Rect, dragEndBounds: Rect): Boolean {
        val base = taskInfo.floatingWindowRestoreBounds
        val moved = FloatingWindowGeometry.movedBaseBounds(base, dragStartBounds, dragEndBounds)
            ?: return true
        val destination = presentationController.clampToDisplay(taskInfo, moved) ?: base
        // Clamp the visible leash immediately, as well as its committed presentation.
        val visibleTop = destination.top + taskInfo.presentationBounds.top - base.top
        if (leash.isValid) {
            val t = transactionPool.acquire()
            t.setPosition(leash, destination.left.toFloat(), visibleTop.toFloat()).apply()
            transactionPool.release(t)
        }
        dragEndBounds.offsetTo(destination.left, visibleTop)
        shellTaskOrganizer.applyTransaction(WindowContainerTransaction()
            .setFloatingWindowPresentation(taskInfo.token,
                android.graphics.Point(destination.left, destination.top), taskInfo.floatingWindowScale))
        return true
    }

    /** Whether a caption release here would make the expanded floating window a mini window. */
    fun isCaptionDropToMini(task: TaskInfo, dragStartBounds: Rect, dragEndBounds: Rect,
        pointerTravel: android.graphics.PointF?): Boolean =
        miniInteractions?.acceptsCaptionDrop(task, dragStartBounds, dragEndBounds, pointerTravel) == true

    /** Commits an expanded floating move after its release inertia settled; never enters mini. */
    fun onCaptionInertiaEnded(leash: SurfaceControl, taskInfo: TaskInfo,
        dragStartBounds: Rect, dragEndBounds: Rect): Boolean {
        if (!taskInfo.isFloatingWindow || isMini(taskInfo)) return false
        return finishFloatingMove(leash, taskInfo, dragStartBounds, dragEndBounds)
    }

    /** Handles expanded floating captions; other releases use the ordinary drag handler. */
    @JvmOverloads
    fun onCaptionDragEnded(leash: SurfaceControl, taskInfo: TaskInfo,
        dragStartBounds: Rect, dragEndBounds: Rect,
        pointerTravel: android.graphics.PointF? = null): Boolean {
        if (!taskInfo.isFloatingWindow || isMini(taskInfo)) return false
        val travel = pointerTravel ?: android.graphics.PointF(
            (dragEndBounds.left - dragStartBounds.left).toFloat(),
            (dragEndBounds.top - dragStartBounds.top).toFloat())
        if (miniInteractions?.onDragEnded(taskInfo, dragStartBounds, dragEndBounds, travel) == true) {
            return true
        }
        return finishFloatingMove(leash, taskInfo, dragStartBounds, dragEndBounds)
    }

    /**
     * Handles drag end event for the given [TaskInfo].
     *
     * Visual indicators and mirroring surfaces sometimes should be disposed by the API consumer,
     * for example, when a [SurfaceControl] is snapped back to original position without any
     * following bounds changes, therefore, a caller should rely on the returned value that
     * indicates whether the controller committed state changes or not.
     *
     * @param leash a [SurfaceControl] of the given task.
     * @param taskInfo the task to update.
     * @param dragStartBounds the bounds of the task when the drag was started.
     * @param dragEndBounds the bounds of the task relative to the display on which drag has
     *   stopped.
     * @return `true` when the API caller should clear visual indicators itself, `false` otherwise.
     */
    fun onDragEnded(
        leash: SurfaceControl,
        taskInfo: TaskInfo,
        dragStartBounds: Rect,
        dragEndBounds: Rect,
        displayId: Int = taskInfo.displayId,
    ): Boolean {
        if (!taskInfo.isFloatingWindow && isNotPinned(taskInfo.taskId)) return false

        if (taskInfo.isFloatingWindow) {
            if (miniInteractions?.onDragEnded(taskInfo, dragStartBounds, dragEndBounds) == true) {
                return true
            }
            return finishFloatingMove(leash, taskInfo, dragStartBounds, dragEndBounds)
        }
        val isCrossDisplayDrag = taskInfo.displayId != displayId
        if (
            isCrossDisplayDrag &&
                moveToDisplay(taskInfo, displayId, dragEndBounds, windowDragTransitionHandler)
        ) {
            // Mirroring surfaces will be cleared by the window drag handler, until then we keep
            // them to prevent flickering.
            return false
        }

        // Post-process final drag bounds to keep them inside the valid drag area.
        val destinationBounds =
            presentationController.clampToDisplay(taskInfo, dragEndBounds) ?: dragStartBounds
        val isTargetDisplayAvailable =
            taskDisplayAreaOrganizer.getDisplayAreaInfo(displayId) != null
        if (!isTargetDisplayAvailable || destinationBounds == dragStartBounds) {
            // The task was dragged back to original position or there's no longer a valid display
            // to drag to, so calculating final bounds in case display is not available.
            if (destinationBounds != dragEndBounds) {
                // No transition needed because the task is moved back to the start position, but
                // the user moved the surface, and we should animate it.
                windowRepositionAnimator.start(leash, dragEndBounds, destinationBounds)
            } else {
                // Make the surface visible just in case it was moved off-screen.
                val t = transactionPool.acquire()
                t.setPosition(leash, dragStartBounds.left.toFloat(), dragStartBounds.top.toFloat())
                t.apply()
                transactionPool.release(t)
            }
            return true
        }

        if (destinationBounds != dragEndBounds) {
            // Drag bounds were snapped and we want to animate that.
            val onTransitionStateChange: (SurfaceControl.Transaction) -> Unit = { transition ->
                multiDisplayDragMoveIndicatorController.onDragEnd(taskInfo.taskId, transition)
            }
            windowRepositionAnimationHandler.startTransition(
                taskInfo,
                dragEndBounds,
                destinationBounds,
                onAnimationStart = onTransitionStateChange,
                onAnimationCanceled = onTransitionStateChange,
            )
            return false
        }

        // That's a simple user drag, just match task bounds to leash bounds.
        startBoundsChangeTransition(taskInfo, destinationBounds, windowDragTransitionHandler)
        return false
    }

    /** @see PinnedWindowRepositionAnimationHandler.setOnTaskRepositionAnimationListener */
    fun setOnTaskRepositionAnimationListener(listener: OnTaskRepositionAnimationListener?) {
        windowRepositionAnimationHandler.setOnTaskRepositionAnimationListener(listener)
    }

    private fun startBoundsChangeTransition(
        taskInfo: TaskInfo,
        bounds: Rect,
        handler: Transitions.TransitionHandler? = null,
    ) {
        val wct = WindowContainerTransaction()
        wct.setBounds(taskInfo.token, bounds)
        transitions.startTransition(TRANSIT_CHANGE, wct, handler)
    }

    fun requestTaskLocationChange(
        triggerTask: TaskInfo,
        requestedLocation: TransitionRequestInfo.RequestedLocation,
        outWct: WindowContainerTransaction,
    ) {
        val newBounds =
            presentationController.calculateNewTaskBounds(triggerTask, requestedLocation) ?: return
        if (triggerTask.isFloatingWindow) {
            presentationController.applyPresentation(triggerTask, newBounds, outWct,
                triggerTask.floatingWindowScale)
        } else outWct.setBounds(triggerTask.token, newBounds)
    }

    // TODO(b/449681882): Remove when Handler introduces its own state management for animations.
    // Use PinnedLayerUiState instead.
    fun cleanup(transition: IBinder) {
        activeTransitions.remove(transition)
    }

    fun addPinnedTasksListener(listener: PinnedTasksListener) {
        pinnedTasksListeners += listener
    }

    fun removePinnedTasksListener(listener: PinnedTasksListener) {
        pinnedTasksListeners -= listener
    }

    override fun onTransitionReady(
        transition: IBinder,
        info: TransitionInfo,
        startTransaction: SurfaceControl.Transaction,
        finishTransaction: SurfaceControl.Transaction,
    ) {
        pendingRotations.remove(transition)?.let { (taskId, startBounds) ->
            info.changes.firstOrNull {
                it.taskInfo?.taskId == taskId && it.mode == TRANSIT_CHANGE
            }?.let { change ->
                ProtoLog.v(WM_SHELL_WINDOWING_LAYER, "Floating rotate ready taskId=%d floating=%b start=%s captured=%s " +
                    "rotation=%d->%d independent=%b", taskId,
                    change.taskInfo!!.isFloatingWindow, change.startFloatingWindowBounds,
                    startBounds, change.startRotation, change.endRotation,
                    TransitionInfo.isIndependent(change, info))
                if (change.taskInfo!!.isFloatingWindow && change.startFloatingWindowBounds.isEmpty &&
                    !keyguardShowing && !overviewShowing) {
                    // A bounds-only rotate can lack Core's visible-task presentation snapshot.
                    change.setStartFloatingWindowBounds(startBounds)
                }
            }
        }
        val pending = activeTransitions[transition].orEmpty()
        val releasing = pending.filterIsInstance<ActiveTransition.Unpin>().filter {
            !it.minimized && (it.exitFloating || info.changes.none { change ->
                change.taskInfo?.taskId == it.taskInfo.taskId && change.mode == TRANSIT_TO_BACK
            })
        }.map { it.taskInfo.taskId }.toSet()
        info.changes.forEach { change ->
            val task = change.taskInfo ?: return@forEach
            // Prefer the organizer's task surface over a transition's temporary animation leash.
            val leash = taskLeashes.getOrPut(task.taskId) { change.leash }
            updateHdrHeadroom(task.taskId,
                task.isFloatingWindow && change.mode != TRANSIT_CLOSE && task.taskId !in releasing,
                leash, startTransaction)
        }
        pending.filter { entry -> info.changes.none {
            it.taskInfo?.taskId == entry.taskInfo.taskId
        } }.forEach { entry ->
            updateHdrHeadroom(entry.taskInfo.taskId, entry.taskInfo.taskId !in releasing,
                transaction = startTransaction)
        }
        miniInteractions?.onTransitionReady(info, startTransaction, finishTransaction)
        // TODO(b/449681882): Clean transitions here. Handler should track animation data
        // separately. Use PinnedLayerUiState instead.
        val transitions = activeTransitions.getOrDefault(transition, emptySet())
        transitions.forEach { transition ->
            ProtoLog.v(
                WM_SHELL_WINDOWING_LAYER,
                "onTransitionReady: Pin layer transition ready: %s",
                transition,
            )
            when (transition) {
                is ActiveTransition.Pin -> {
                    val updatedTask = info.changes
                        .firstOrNull { it.taskInfo?.taskId == transition.taskInfo.taskId }?.taskInfo
                        ?: transition.taskInfo
                    pin(updatedTask)

                    // Only send result if the transition caused by an API request.
                    if (transition.resultCallback != null) {
                        sendWindowingLayerResult(RESULT_APPROVED, transition.resultCallback)
                    }
                }
                is ActiveTransition.Unpin -> {
                    val isMovingToBack =
                        info.changes.any {
                            it.taskInfo?.token == transition.taskInfo.token &&
                                it.mode == TRANSIT_TO_BACK
                        }
                    unpin(
                        transition.taskInfo,
                        rememberAsPinned = transition.minimized ||
                            (isMovingToBack && !transition.exitFloating),
                    )
                }
            }
        }
        info.changes.forEach { change ->
            val task = change.taskInfo ?: return@forEach
            val owned = activeTransitions.values.any { entries ->
                entries.any { it.taskInfo.taskId == task.taskId }
            }
            val policyTransition = info.type == android.view.WindowManager.TRANSIT_SLEEP ||
                info.type == android.view.WindowManager.TRANSIT_WAKE ||
                info.type != TRANSIT_TO_BACK && info.type != TRANSIT_CLOSE &&
                info.changes.any {
                    it.taskInfo?.activityType == ACTIVITY_TYPE_HOME &&
                        TransitionUtil.isOpeningType(it.mode)
                }
            val keyguardTransition = info.isKeyguardGoingAway ||
                info.flags and (android.view.WindowManager.KEYGUARD_VISIBILITY_TRANSIT_FLAGS or
                    android.view.WindowManager.TRANSIT_FLAG_KEYGUARD_LOCKED) != 0
            if (!owned && !policyTransition && !keyguardTransition &&
                task.taskId in visiblePinnedTasks && shouldLeaveFloatingOnBack(task) &&
                (change.mode == TRANSIT_TO_BACK || change.mode == TRANSIT_CLOSE)) {
                ProtoLog.v(WM_SHELL_WINDOWING_LAYER, "Leaving floating mode after app departure taskId=%d type=%d mode=%d",
                    task.taskId, info.type, change.mode)
                updateHdrHeadroom(task.taskId, false, transaction = startTransaction)
                unpin(task)
                if (change.mode == TRANSIT_TO_BACK) {
                    shellTaskOrganizer.applyTransaction(getExitToBackWct(task))
                    // Later observers and handlers must not restore the discarded transform.
                    task.isFloatingWindow = false
                } else {
                    // A finished activity may leave an empty recent task, or remove it entirely.
                    this.transitions.runOnIdle {
                        shellTaskOrganizer.getRunningTaskInfo(task.taskId)?.takeIf {
                            it.isFloatingWindow && !it.isVisible
                        }?.let { shellTaskOrganizer.applyTransaction(getExitToBackWct(it)) }
                    }
                }
                return@forEach
            }
            if (task.isFloatingWindow && change.mode != TRANSIT_CLOSE) {
                consumeAppEntry(task)?.let { entry ->
                    val wct = WindowContainerTransaction()
                    presentationController.applyPresentation(task, entry.bounds, wct, entry.scale)
                    shellTaskOrganizer.applyTransaction(wct)
                }
                val restoring = task.taskId in minimizedTasks &&
                    (TransitionUtil.isOpeningType(change.mode) ||
                        (change.mode == TRANSIT_CHANGE &&
                            task.configuration.windowConfiguration.isAlwaysOnTop))
                if (task.taskId !in pinnedTasks || restoring) {
                    val wct = WindowContainerTransaction()
                    minimizeOldestIfNeeded(task, wct)
                    minimizedTasks -= task.taskId
                    removeMinimizeHandle(task.taskId)
                    pin(task)
                    if (restoring) {
                        wct.merge(getLayerPinnedWct(task.token), true)
                        wct.setHidden(task.token, keyguardShowing || overviewShowing)
                        wct.reorder(task.token, true)
                    }
                    if (!wct.isEmpty) shellTaskOrganizer.applyTransaction(wct)
                }
                if (!restoring && !task.configuration.windowConfiguration.isAlwaysOnTop &&
                    task.taskId in visiblePinnedTasks && !policyTransition && !keyguardTransition &&
                    !keyguardShowing && !recentsRunning && !overviewShowing) {
                    visiblePinnedTasks -= task.taskId
                    minimizedTasks += task.taskId
                    addMinimizeHandle(task)
                }
                presentationController.rememberBounds(task)
            } else if (task.taskId in pinnedTasks &&
                (change.mode == TRANSIT_CLOSE || task.windowingMode != WINDOWING_MODE_FREEFORM ||
                    task.hasParentTask())) {
                unpin(task)
            }
        }
        if (keyguardShowing || recentsRunning || overviewShowing) updateVisibility()
        enforceMultitaskingLimit(info)
        info.changes.forEach { change ->
            val taskId = change.taskInfo?.taskId ?: return@forEach
            if (minimizeState.entries[taskId]?.shown == false) handleTransitions[taskId] = transition
        }
    }

    override fun onTransitionMerged(merged: IBinder, playing: IBinder) {
        handleTransitions.replaceAll { _, transition ->
            if (transition == merged) playing else transition
        }
    }

    override fun onTransitionFinished(transition: IBinder, aborted: Boolean) {
        pendingRotations.remove(transition)
        miniInteractions?.onTransitionFinished(aborted)
        val pending = activeTransitions.remove(transition).orEmpty()
        if (aborted) {
            taskLeashes.keys.toList().forEach { id ->
                updateHdrHeadroom(id, shellTaskOrganizer.getRunningTaskInfo(id)?.isFloatingWindow == true)
            }
            val liveFloatingIds = shellTaskOrganizer.getRunningTasks(DEFAULT_DISPLAY)
                .filter { it.isFloatingWindow }.map { it.taskId }
            (pinnedTasks + visiblePinnedTasks + liveFloatingIds).toList().forEach { id ->
                val task = shellTaskOrganizer.getRunningTaskInfo(id)
                if (task == null || !task.isFloatingWindow) {
                    task?.let { unpin(it) }
                    pinnedTasks -= id
                    visiblePinnedTasks -= id
                    minimizedTasks -= id
                    removeMinimizeHandle(id)
                } else if (task.configuration.windowConfiguration.isAlwaysOnTop) {
                    pinnedTasks += id
                    minimizedTasks -= id
                    removeMinimizeHandle(id)
                    visiblePinnedTasks += id
                } else {
                    pinnedTasks += id
                    visiblePinnedTasks -= id
                    minimizedTasks += id
                    if (id !in minimizeState.entries) addMinimizeHandle(task)
                }
            }

            pending.filterIsInstance<ActiveTransition.Pin>().forEach {
                val task = shellTaskOrganizer.getRunningTaskInfo(it.taskInfo.taskId)
                if (task?.isFloatingWindow != true) unpin(it.taskInfo)
            }
        }
        showMinimizeHandles(handleTransitions.filterValues { it == transition }.keys)
    }

    /** Owns the HDR cap for the lifetime of a floating task, including minis and hidden tasks. */
    private fun updateHdrHeadroom(taskId: Int, floating: Boolean,
        leash: SurfaceControl? = taskLeashes[taskId],
        transaction: SurfaceControl.Transaction? = null) {
        val previous = hdrLeashes[taskId]
        val next = leash?.takeIf { floating && it.isValid }
        if (previous == null && next == null) return
        val t = transaction ?: transactionPool.acquire()
        if (previous != null && previous != next) {
            if (previous.isValid) {
                t.setDesiredMaxHdrHeadroom(previous, 0f)
            }
            hdrLeashes.remove(taskId)
        }
        if (next != null) {
            // A floating window is secondary content; cap its entire subtree at SDR headroom.
            t.setDesiredMaxHdrHeadroom(next, 1.0f)
            hdrLeashes[taskId] = next
        }
        if (transaction == null) {
            t.apply()
            transactionPool.release(t)
        }
    }

    private fun pin(taskInfo: TaskInfo) {
        pinnedTasks += taskInfo.taskId
        if (taskInfo.taskId !in minimizedTasks) visiblePinnedTasks += taskInfo.taskId
        currentPinnedTaskId = taskInfo.taskId
        pinnedTasksListeners.forEach { it.onPinnedTasksAdded(taskInfo) }
    }

    private fun unpin(taskInfo: TaskInfo, rememberAsPinned: Boolean = false,
        right: Boolean? = null) {
        if (!rememberAsPinned) miniInteractions?.remove(taskInfo)
        frameRates?.update()
        visiblePinnedTasks -= taskInfo.taskId
        if (rememberAsPinned) {
            minimizedTasks += taskInfo.taskId
            addMinimizeHandle(taskInfo, right)
        }
        if (!rememberAsPinned) {
            minimizedTasks -= taskInfo.taskId
            removeMinimizeHandle(taskInfo.taskId)
            presentationController.forgetTask(taskInfo.taskId)
            pinnedTasks -= taskInfo.taskId
            pinnedTasksListeners.forEach { it.onPinnedTasksRemoved(taskInfo) }
        }

        if (currentPinnedTaskId == taskInfo.taskId) {
            currentPinnedTaskId = null
        }
    }

    private fun isPinningSupported(task: TaskInfo): Boolean =
        // check support only for tasks that are not pinned yet.
        isPinned(task.taskId) || presentationController.isTaskSupportedForPinning(task)

    fun sendWindowingLayerResult(result: Int, callback: IRemoteCallback) {
        val bundle = Bundle()
        bundle.putInt(REMOTE_CALLBACK_RESULT_KEY, result)
        try {
            callback.sendResult(bundle)
        } catch (e: RemoteException) {
            ProtoLog.w(WM_SHELL_WINDOWING_LAYER, "Failed to invoke callback, error=%s", e)
        }
    }

    /** A set of strategies that changes how the task is unpinned. */
    enum class UnpinStrategy {
        /**
         * The task should be unpinned visually and hidden from the display. The controller keeps
         * the task as pinned.
         */
        HIDE,

        /** The task should be unpinned and closed. The task is not kept as pinned. */
        CLOSE,

        /**
         * The task should be unpinned and kept visible on the display. This is useful when another
         * handler wants to decide where to put the task.
         */
        CLEAN,

        /** Leaves floating mode for an app-initiated move to the background. */
        BACK,
    }

    interface PinnedTasksListener {
        fun onPinnedTasksAdded(taskInfo: TaskInfo)

        fun onPinnedTasksRemoved(taskInfo: TaskInfo)
    }
}
