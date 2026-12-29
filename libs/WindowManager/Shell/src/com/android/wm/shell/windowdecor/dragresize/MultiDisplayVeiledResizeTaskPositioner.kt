/*
 * Copyright (C) 2026 The Android Open Source Project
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
package com.android.wm.shell.windowdecor.dragresize

import android.animation.ValueAnimator
import android.app.ActivityManager.RunningTaskInfo
import android.os.SystemClock
import android.view.MotionEvent
import android.graphics.PointF
import com.android.wm.shell.pinnedlayer.phone.FloatingReleaseInertia
import com.android.wm.shell.pinnedlayer.phone.FloatingWindowGeometry
import kotlin.math.max
import kotlin.math.roundToInt
import android.graphics.Rect
import android.hardware.display.DisplayTopology
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Choreographer
import android.view.DisplayInfo
import android.view.Surface
import android.view.SurfaceControl
import android.view.ViewConfiguration
import android.view.WindowManager
import android.window.TransitionInfo
import android.window.TransitionRequestInfo
import android.window.WindowContainerTransaction
import com.android.internal.annotations.VisibleForTesting
import com.android.internal.jank.Cuj
import com.android.internal.jank.InteractionJankMonitor
import com.android.internal.protolog.ProtoLog
import com.android.window.flags.Flags
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.common.SurfaceFrameRate
import com.android.wm.shell.common.MultiDisplayDragMoveBoundsCalculator
import com.android.wm.shell.common.MultiDisplayDragMoveIndicatorController
import com.android.wm.shell.desktopmode.DesktopModeEventLogger.Companion.InputMethod
import com.android.wm.shell.desktopmode.DesktopModeEventLogger.Companion.ResizeTrigger
import com.android.wm.shell.desktopmode.DesktopModeEventLogger.Companion.getInputMethodType
import com.android.wm.shell.desktopmode.DesktopTasksController
import com.android.wm.shell.desktopmode.DesktopUserRepositories
import com.android.wm.shell.desktopmode.calculateInitialBounds
import com.android.wm.shell.desktopmode.data.DesktopRepository
import com.android.wm.shell.desktopmode.isTaskMaximized
import com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_WINDOW_DECORATION
import com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_WINDOW_DECORATION_NOISY
import com.android.wm.shell.shared.annotations.ShellMainThread
import com.android.wm.shell.shared.desktopmode.DesktopState
import com.android.wm.shell.transition.Transitions
import com.android.wm.shell.windowdecor.FloatingDismissTarget
import com.android.wm.shell.windowdecor.FloatingMiniPreview
import com.android.wm.shell.windowdecor.FloatingPinchRotation
import com.android.wm.shell.windowdecor.FloatingTargetFeedback
import com.android.wm.shell.windowdecor.WindowDecorationWrapper
import com.android.wm.shell.windowdecor.dragresize.DragPositioningCallback.CTRL_TYPE_BOTTOM
import com.android.wm.shell.windowdecor.dragresize.DragPositioningCallback.CTRL_TYPE_LEFT
import com.android.wm.shell.windowdecor.dragresize.DragPositioningCallback.CTRL_TYPE_RIGHT
import com.android.wm.shell.windowdecor.dragresize.DragPositioningCallback.CTRL_TYPE_TOP
import java.util.concurrent.TimeUnit

/**
 * A task positioner that also takes into account resizing a
 * [com.android.wm.shell.windowdecor.ResizeVeil] and dragging move across multiple displays.
 * - If the drag is resizing the task, we resize the veil instead.
 * - If the drag is repositioning, we consider multi-display topology if needed, and update in the
 *   typical manner.
 */
class MultiDisplayVeiledResizeTaskPositioner(
    private val taskOrganizer: ShellTaskOrganizer,
    private val windowDecoration: WindowDecorationWrapper,
    private val displayController: DisplayController,
    private val transactionSupplier: () -> SurfaceControl.Transaction,
    private val transitions: Transitions,
    private val interactionJankMonitor: InteractionJankMonitor,
    @ShellMainThread private val handler: Handler,
    private val multiDisplayDragMoveIndicatorController: MultiDisplayDragMoveIndicatorController,
    private val desktopState: DesktopState,
    private val desktopTasksController: DesktopTasksController,
    private val desktopUserRepositories: DesktopUserRepositories,
) :
    TaskPositioner,
    Transitions.TransitionHandler,
    Transitions.TransitionObserver,
    DisplayController.OnDisplaysChangedListener {

    private val dragEventListeners =
        mutableListOf<DragPositioningCallbackUtility.DragEventListener>()
    private val stableBounds = Rect()
    private val taskBoundsAtDragStart = Rect()
    private val repositionStartPoint = PointF()
    private val changeBoundsResult = DragPositioningCallbackUtility.ChangeBoundsResult()
    private val onDragPositioningResult = DragPositioningCallback.OnDragPositioningResult()
    private val isResizing: Boolean
        get() =
            (ctrlType and DragPositioningCallback.CTRL_TYPE_TOP) != 0 ||
                (ctrlType and DragPositioningCallback.CTRL_TYPE_BOTTOM) != 0 ||
                (ctrlType and DragPositioningCallback.CTRL_TYPE_LEFT) != 0 ||
                (ctrlType and DragPositioningCallback.CTRL_TYPE_RIGHT) != 0

    @DragPositioningCallback.CtrlType private var ctrlType = 0
    private var isResizingOrAnimatingResize = false
    @Surface.Rotation private var rotation = 0
    private var startDisplayId = 0
    private var hasMoved = false
    private val repositionTaskBounds get() = onDragPositioningResult.repositionTaskBounds
    private val floatingLogicalBounds = Rect()
    private var floatingAspectSnap = FloatingWindowGeometry.AspectSnapState(1f, 1f)
    private var floatingNaturalWidth = 1
    private var floatingNaturalHeight = 1
    private var floatingStartScale = 1f
    private var floatingDismissTarget: FloatingDismissTarget? = null
    private var floatingDismissDownTime = 0L
    private var floatingDismissPending = false
    private var floatingPinchSpan = 0f
    private var floatingPinchTilted = false
    private var floatingAppliedAngle = Float.NaN
    private val floatingPinchCenter = PointF()
    private var floatingMinimumScale = .5f
    private var floatingMinimumVisibleSize = 0
    private var floatingMinWidth = 1
    private var floatingMinHeight = 1
    private val floatingBaseBounds = Rect()
    private var floatingPreviewActive = false
    private var floatingDragActive = false
    private var floatingDragCancelled = false
    private var floatingObserverRegistered = false
    private var pendingFloatingTransition: IBinder? = null
    private var pendingFloatingChange: TransitionInfo.Change? = null
    private val floatingResizeScratch = FloatingWindowGeometry.ScaledResize(Rect(), Rect(), 1f, false)
    private val floatingPreviewBounds = Rect()
    private var floatingPreviewScale = 1f
    private var floatingPreviewVeiled = false
    private val floatingAppliedBounds = Rect()
    private var floatingAppliedScale = Float.NaN
    private var floatingAppliedVeiled = false
    private var floatingFramePending = false
    private var floatingPreviewTransaction: SurfaceControl.Transaction? = null
    private var lastFloatingX = Float.NaN
    private var lastFloatingY = Float.NaN
    private var floatingMovePending = false
    private var floatingEdgeMove = false
    private var floatingReleaseVelocity: PointF? = null
    private var floatingInertiaActive = false
    private var floatingInertia: FloatingReleaseInertia.Run? = null
    // Visual bounds a running glide back into the stable area will reach.
    private var floatingGlide: Rect? = null
    @VisibleForTesting
    var animatorsEnabled: () -> Boolean = ValueAnimator::areAnimatorsEnabled
    @VisibleForTesting
    var floatingInertiaStarter: (
        FloatingReleaseInertia.Position, Float, Float, Float, FloatingReleaseInertia.Limits,
        (FloatingReleaseInertia.Position) -> Unit, (FloatingReleaseInertia.Position) -> Unit,
    ) -> FloatingReleaseInertia.Run? = FloatingReleaseInertia::start
    private val miniPreview = FloatingMiniPreview(desktopTasksController::createFloatingMiniPreview)
    private var miniPreviewCancelled = false
    // Zone under the pointer of a caption drag without a mini target; drawn by miniPreview.
    private var floatingDropZone: DesktopTasksController.FloatingDropZone? = null
    private var floatingZoneDropped = false
    // Set once a caption move changes the bounds; a tap never picks a zone.
    private var floatingDragMoved = false
    private val resizeFeedback = FloatingTargetFeedback()
    private var allowFloatingFeedback = false
    private val floatingFrameCallback = Choreographer.FrameCallback {
        if (floatingMovePending) flushFloatingMove() else flushFloatingResizePreview()
    }
    private var closing = false
    private val floatingPinchRotation = FloatingPinchRotation {
        if (floatingDragActive && floatingPreviewActive && !floatingFramePending &&
            !floatingDragCancelled && !closing) {
            floatingFramePending = true
            Choreographer.getInstance().postFrameCallback(floatingFrameCallback)
        }
    }
    private var floatingResize: FloatingWindowGeometry.ScaledResize? = null
    private val displayIds = mutableSetOf<Int>()
    private var hasMovedTaskSurfaceOffScreen = false
    private var resizeTrigger = ResizeTrigger.UNKNOWN_RESIZE_TRIGGER
    private var inputMethod = InputMethod.UNKNOWN_INPUT_METHOD
    private var shouldRestoreBoundsOnMove: Boolean = false
    private var pendingResizeTransition: IBinder? = null
    private lateinit var desktopRepository: DesktopRepository

    constructor(
        taskOrganizer: ShellTaskOrganizer,
        windowDecoration: WindowDecorationWrapper,
        displayController: DisplayController,
        transitions: Transitions,
        interactionJankMonitor: InteractionJankMonitor,
        @ShellMainThread handler: Handler,
        multiDisplayDragMoveIndicatorController: MultiDisplayDragMoveIndicatorController,
        desktopState: DesktopState,
        desktopTasksController: DesktopTasksController,
        desktopUserRepositories: DesktopUserRepositories,
    ) : this(
        taskOrganizer,
        windowDecoration,
        displayController,
        { SurfaceControl.Transaction() },
        transitions,
        interactionJankMonitor,
        handler,
        multiDisplayDragMoveIndicatorController,
        desktopState,
        desktopTasksController,
        desktopUserRepositories,
    )

    init {
        displayController.addDisplayWindowListener(this)
    }

    override fun onDragPositioningStart(
        ctrlType: Int,
        displayId: Int,
        x: Float,
        y: Float,
        inputMethodType: Int,
    ): Rect {
        // A new touch ends the release inertia where the window is now, or a glide at its end; the
        // drag starts there.
        val inertiaBounds =
            if (floatingInertiaActive) Rect(floatingGlide ?: repositionTaskBounds) else null
        finishFloatingInertia()
        floatingReleaseVelocity = null
        if (floatingPinchTilted && floatingDragActive) cancelFloatingDragForTransition()
        floatingDismissTarget?.cancel()
        floatingPinchRotation.cancel()
        floatingPinchTilted = false
        cancelFloatingFrame()
        floatingPreviewTransaction?.close()
        floatingPreviewTransaction = null
        windowDecoration.finishFloatingWindowMovePreview()
        floatingDismissPending = false
        miniPreview.close()
        miniPreviewCancelled = false
        floatingDropZone = null
        floatingZoneDropped = false
        floatingDragMoved = false
        resizeFeedback.reset()
        allowFloatingFeedback = true
        windowDecoration.floatingMiniPreviewCancellation = ::onDragPositioningCancel
        floatingEdgeMove = windowDecoration.taskInfo.isFloatingWindow &&
            Integer.bitCount(ctrlType) == 1
        this.ctrlType = if (floatingEdgeMove) DragPositioningCallback.CTRL_TYPE_UNDEFINED else ctrlType
        startDisplayId = displayId
        hasMovedTaskSurfaceOffScreen = false
        val task = windowDecoration.taskInfo
        floatingDragActive = task.isFloatingWindow
        if (floatingDragActive) SurfaceFrameRate.setInteracting(this, true)
        floatingLogicalBounds.set(task.configuration.windowConfiguration.bounds)
        floatingStartScale = task.floatingWindowScale
        if (task.isFloatingWindow) {
            val current = floatingLogicalBounds.width().toFloat() /
                floatingLogicalBounds.height().coerceAtLeast(1)
            val original = desktopTasksController.originalFloatingAspect(task).takeIf { it > 0f }
                ?: current
            floatingAspectSnap = FloatingWindowGeometry.AspectSnapState(original, current)
            val info = DisplayInfo()
            val display = displayController.getDisplay(task.displayId)
            val layout = displayController.getDisplayLayout(task.displayId)
            if (display?.getDisplayInfo(info) == true) {
                floatingNaturalWidth = info.naturalWidth
                floatingNaturalHeight = info.naturalHeight
            } else {
                floatingNaturalWidth = layout?.width() ?: 1
                floatingNaturalHeight = layout?.height() ?: 1
            }
        }
        floatingBaseBounds.set(task.floatingWindowRestoreBounds)
        floatingResize = null
        pendingFloatingChange = null
        floatingDragCancelled = false
        lastFloatingX = Float.NaN
        lastFloatingY = Float.NaN
        floatingAppliedScale = Float.NaN
        floatingAppliedAngle = Float.NaN
        taskBoundsAtDragStart.set(task.presentationBounds)
        inertiaBounds?.let {
            floatingBaseBounds.offset(it.left - taskBoundsAtDragStart.left,
                it.top - taskBoundsAtDragStart.top)
            taskBoundsAtDragStart.set(it)
        }
        if (task.isFloatingWindow) {
            if (!floatingObserverRegistered) {
                transitions.registerObserver(this)
                floatingObserverRegistered = true
            }
            windowDecoration.floatingWindowTransitionListener = ::cancelFloatingDragForTransition
            if (task.displayId == android.view.Display.DEFAULT_DISPLAY) {
                windowDecoration.pinnedLayerController?.setFloatingMotionCanceller(task.taskId,
                    ::cancelFloatingMotionForRefit)
            }
            taskOrganizer.applyTransaction(WindowContainerTransaction().setDragResizing(task.token, true))
            if (isResizing) {
                val (minWidth, minHeight) = floatingMinimums()
                floatingMinWidth = minWidth
                floatingMinHeight = minHeight
            }
        }
        ProtoLog.d(
            WM_SHELL_WINDOW_DECORATION,
            "(taskId=%d) onDragPositioningStart: taskId=%d, ctrlType=%d, displayId=%d, " +
                "x=%f, y=%f, taskBounds=%s",
            windowDecoration.taskInfo.taskId,
            windowDecoration.taskInfo.taskId,
            ctrlType,
            displayId,
            x,
            y,
            taskBoundsAtDragStart,
        )

        desktopRepository = desktopUserRepositories.getProfile(windowDecoration.taskInfo.userId)
        val displayLayout = displayController.getDisplayLayout(windowDecoration.taskInfo.displayId)
        val isMaximized =
            displayLayout?.let { layout -> isTaskMaximized(windowDecoration.taskInfo, layout) }
                ?: false

        shouldRestoreBoundsOnMove =
            !task.isFloatingWindow && (desktopRepository.hasBoundsBeforeSnapOrMaximize(windowDecoration.taskInfo) ||
                isMaximized)
        if (shouldRestoreBoundsOnMove) {
            ProtoLog.d(
                WM_SHELL_WINDOW_DECORATION,
                "(taskId=%d) onDragPositioningStart: shouldRestoreBoundsOnMove",
                windowDecoration.taskInfo.taskId,
            )
        }

        repositionStartPoint[x] = y
        hasMoved = false
        inputMethod = getInputMethodType(inputMethodType)
        if (isResizing) {
            resizeTrigger =
                if (
                    ctrlType == CTRL_TYPE_BOTTOM ||
                        ctrlType == CTRL_TYPE_TOP ||
                        ctrlType == CTRL_TYPE_RIGHT ||
                        ctrlType == CTRL_TYPE_LEFT
                ) {
                    ResizeTrigger.EDGE
                } else {
                    ResizeTrigger.CORNER
                }
            for (dragEventListener in dragEventListeners) {
                dragEventListener.onDragResizeStarted(
                    windowDecoration.taskInfo.taskId,
                    resizeTrigger,
                    inputMethod,
                    taskBoundsAtDragStart,
                )
            }
            if (!windowDecoration.hasGlobalFocus) {
                desktopTasksController.moveTaskToFront(windowDecoration.taskInfo)
            }
            // Capture CUJ for re-sizing window in DW mode.
            createLongTimeoutJankConfigBuilder(Cuj.CUJ_DESKTOP_MODE_RESIZE_WINDOW)?.let {
                interactionJankMonitor.begin(it)
            }
        }
        val repositionTaskBounds = onDragPositioningResult.repositionTaskBounds
        repositionTaskBounds.set(taskBoundsAtDragStart)
        this.rotation = windowDecoration.taskInfo.configuration.windowConfiguration.displayRotation
        displayController
            .getDisplayLayout(windowDecoration.taskInfo.displayId)
            ?.getStableBounds(stableBounds)
        if (task.isFloatingWindow && !stableBounds.isEmpty) {
            val layout = displayController.getDisplayLayout(task.displayId)
            if (layout != null) {
                floatingMinimumScale = minOf(floatingStartScale,
                    com.android.wm.shell.pinnedlayer.phone.FloatingMiniState.scale(
                        floatingLogicalBounds, stableBounds, minOf(layout.width(), layout.height()),
                        (8 * windowDecoration.decorWindowContext.resources.displayMetrics.density).toInt()))
                floatingMinimumVisibleSize = (minOf(floatingLogicalBounds.width(),
                    floatingLogicalBounds.height()) * floatingMinimumScale).roundToInt()
            }
        }
        if (task.isFloatingWindow && !isResizing && windowDecoration.taskSurface.isValid &&
            task.displayId == android.view.Display.DEFAULT_DISPLAY) {
            val target = floatingDismissTarget ?: FloatingDismissTarget(
                windowDecoration.decorWindowContext).also { floatingDismissTarget = it }
            floatingDismissDownTime = SystemClock.uptimeMillis()
            val down = MotionEvent.obtain(floatingDismissDownTime, floatingDismissDownTime,
                MotionEvent.ACTION_DOWN, x, y, 0)
            try {
                target.begin(down, repositionTaskBounds, windowDecoration.taskSurface, { bounds ->
                    repositionTaskBounds.set(bounds)
                    scheduleFloatingMove()
                }, {
                    // Keep the task at the magnetic target while its ordinary close transition runs.
                    cancelFloatingFrame()
                    miniPreview.close()
                    stopFloatingObserver()
                    floatingDismissPending = false
                    floatingDragCancelled = true
                    interactionJankMonitor.end(Cuj.CUJ_DESKTOP_MODE_DRAG_WINDOW)
                    taskOrganizer.applyTransaction(WindowContainerTransaction()
                        .setDragResizing(task.token, false)
                        .setFloatingWindowPresentation(task.token,
                            android.graphics.Point(repositionTaskBounds.left, repositionTaskBounds.top),
                            floatingStartScale * repositionTaskBounds.width() /
                                taskBoundsAtDragStart.width().coerceAtLeast(1)))
                    windowDecoration.dismissFloatingTask()
                })
            } finally { down.recycle() }
        }
        return Rect(repositionTaskBounds)
    }

    private fun consumeFloatingDismiss(action: Int, x: Float, y: Float): Boolean {
        val target = floatingDismissTarget ?: return false
        val event = MotionEvent.obtain(floatingDismissDownTime, SystemClock.uptimeMillis(),
            action, x, y, 0)
        return try { target.onMotionEvent(event, repositionTaskBounds) }
        finally { event.recycle() }
    }

    private fun scheduleFloatingMove() {
        if (!floatingMovePending) {
            floatingMovePending = true
            Choreographer.getInstance().postFrameCallback(floatingFrameCallback)
        }
    }

    override fun onDragPositioningMove(
        displayId: Int,
        x: Float,
        y: Float,
    ): DragPositioningCallback.OnDragPositioningResult {
        check(Looper.myLooper() == handler.looper) {
            "This method must run on the shell main thread."
        }
        ProtoLog.d(
            WM_SHELL_WINDOW_DECORATION_NOISY,
            "(taskId=%d) onDragPositioningMove: displayId=%d, x=%f, y=%f",
            windowDecoration.taskInfo.taskId,
            displayId,
            x,
            y,
        )
        if (floatingDragCancelled) return onDragPositioningResult
        if (windowDecoration.taskInfo.isFloatingWindow) {
            if (isResizing) {
                moveFloatingResize(x, y)
                return onDragPositioningResult
            }
            if (consumeFloatingDismiss(MotionEvent.ACTION_MOVE, x, y)) {
                miniPreview.close()
                miniPreviewCancelled = true
                floatingDropZone = null
                return onDragPositioningResult
            }
            miniPreviewCancelled = false
            DragPositioningCallbackUtility.updateTaskBounds(repositionTaskBounds,
                taskBoundsAtDragStart, repositionStartPoint, x, y)
            if (repositionTaskBounds != taskBoundsAtDragStart) floatingDragMoved = true
            if (!miniPreviewCancelled) {
                val miniTarget = windowDecoration.pinnedLayerController?.getMiniDragTarget(
                    windowDecoration.taskInfo, taskBoundsAtDragStart, repositionTaskBounds)
                floatingDropZone = if (miniTarget == null && floatingDragMoved) {
                    getFloatingDropZone(displayId)
                } else null
                miniPreview.updateFeedback(windowDecoration.taskInfo, miniTarget,
                    floatingDropZone,
                    allowFloatingFeedback && inputMethod == InputMethod.TOUCH,
                    windowDecoration::performFloatingTargetHapticFeedback)
            }
            scheduleFloatingMove()
            return onDragPositioningResult
        }
        // If the window needs to be resized to its bounds before snap or maximize, then wait until
        // resizing is complete before moving it.
        if (pendingResizeTransition != null) {
            ProtoLog.d(
                WM_SHELL_WINDOW_DECORATION,
                "(taskId=%d) onDragPositioningMove: " +
                    "deferring move due to ongoing bounds restore transition",
                windowDecoration.taskInfo.taskId,
            )
            return DragPositioningCallback.OnDragPositioningResult(
                taskBoundsAtDragStart,
                /* violatingSizeConstraints= */ false,
            )
        }
        val repositionTaskBounds = onDragPositioningResult.repositionTaskBounds
        val delta = DragPositioningCallbackUtility.calculateDelta(x, y, repositionStartPoint)
        DragPositioningCallbackUtility.changeBounds(
            ctrlType,
            repositionTaskBounds,
            taskBoundsAtDragStart,
            stableBounds,
            delta,
            displayController,
            windowDecoration,
            desktopState.canEnterDesktopMode,
            changeBoundsResult,
        )
        val t = transactionSupplier()
        if (isResizing && changeBoundsResult.boundsChanged) {
            if (!isResizingOrAnimatingResize) {
                for (dragEventListener in dragEventListeners) {
                    dragEventListener.onDragMove(windowDecoration.taskInfo.taskId)
                }
                windowDecoration.showResizeVeil(repositionTaskBounds)
                isResizingOrAnimatingResize = true
            } else {
                windowDecoration.updateResizeVeil(repositionTaskBounds)
                // Remove the stored previous bounds if user manually resizes the window.
                if (!windowDecoration.taskInfo.isFloatingWindow) {
                    desktopRepository.removeBoundsBeforeSnapOrMaximize(windowDecoration.taskInfo.taskId)
                }
            }
        } else if (ctrlType == DragPositioningCallback.CTRL_TYPE_UNDEFINED) {
            // Begin window drag CUJ instrumentation only when drag position moves.
            if (!hasMoved) {
                createLongTimeoutJankConfigBuilder(Cuj.CUJ_DESKTOP_MODE_DRAG_WINDOW)?.let {
                    interactionJankMonitor.begin(it)
                }
                createLongTimeoutJankConfigBuilder(Cuj.CUJ_DESKTOP_MODE_CROSS_DISPLAY_DRAG_WINDOW)
                    ?.let { interactionJankMonitor.begin(it) }
            }

            val startDisplayLayout = displayController.getDisplayLayout(startDisplayId)
            val currentDisplayLayout = displayController.getDisplayLayout(displayId)

            if (startDisplayLayout == null || currentDisplayLayout == null) {
                ProtoLog.d(
                    WM_SHELL_WINDOW_DECORATION,
                    "(taskId=%d) onDragPositioningMove: falling back to single-display " +
                        "move (startLayout=%s, currentLayout=%s)",
                    windowDecoration.taskInfo.taskId,
                    startDisplayLayout,
                    currentDisplayLayout,
                )
                // Fall back to single-display drag behavior if any display layout is unavailable.
                DragPositioningCallbackUtility.setPositionOnDrag(
                    windowDecoration,
                    repositionTaskBounds,
                    taskBoundsAtDragStart,
                    repositionStartPoint,
                    t,
                    x,
                    y,
                )
            } else {
                val boundsDp =
                    MultiDisplayDragMoveBoundsCalculator.calculateGlobalDpBoundsForDrag(
                        startDisplayLayout,
                        repositionStartPoint,
                        taskBoundsAtDragStart,
                        currentDisplayLayout,
                        x,
                        y,
                    )
                repositionTaskBounds.set(
                    MultiDisplayDragMoveBoundsCalculator.convertGlobalDpToLocalPxForRect(
                        boundsDp,
                        startDisplayLayout,
                    )
                )

                // If window needs to be resized to its bounds before snap or maximize,
                // then fetch the previous bounds and calculate the restoredBounds bounds.
                if (shouldRestoreBoundsOnMove) {
                    val prevBounds =
                        desktopRepository.getBoundsBeforeSnapOrMaximize(
                            windowDecoration.taskInfo.taskId
                        )
                            ?: displayController
                                .getDisplayLayout(windowDecoration.taskInfo.displayId)
                                ?.let { dl ->
                                    calculateInitialBounds(dl, windowDecoration.taskInfo)
                                }

                    if (prevBounds != null) {
                        val currentBounds =
                            windowDecoration.taskInfo.configuration.windowConfiguration.bounds
                        val restoredBounds =
                            calculateOnMoveRestoredBounds(prevBounds, currentBounds, x)
                        ProtoLog.d(
                            WM_SHELL_WINDOW_DECORATION,
                            "(taskId=%d) onDragPositioningMove: restoredBounds=%s",
                            windowDecoration.taskInfo.taskId,
                            restoredBounds,
                        )
                        taskBoundsAtDragStart.set(restoredBounds)

                        transitions.registerObserver(this)

                        val wct = WindowContainerTransaction()
                        wct.setBounds(windowDecoration.taskInfo.token, taskBoundsAtDragStart)
                        pendingResizeTransition =
                            transitions.startTransition(WindowManager.TRANSIT_CHANGE, wct, this)
                    }
                    shouldRestoreBoundsOnMove = false
                    return DragPositioningCallback.OnDragPositioningResult(
                        taskBoundsAtDragStart,
                        changeBoundsResult.violatingSizeConstraints,
                    )
                }

                multiDisplayDragMoveIndicatorController.onDragMove(
                    boundsDp,
                    displayId,
                    startDisplayId,
                    windowDecoration.taskSurface,
                    windowDecoration.taskInfo,
                    displayIds,
                    t,
                )
                // Move the original task surface off-screen to hide it. A mirrored surface is
                // used for the drag indicator on all displays, including the start display.
                // This is necessary for independent opacity control, as a mirror's alpha is
                // capped by its source.
                if (!hasMovedTaskSurfaceOffScreen) {
                    hasMovedTaskSurfaceOffScreen = true
                    t.setPosition(
                        windowDecoration.taskSurface,
                        startDisplayLayout.width().toFloat(),
                        startDisplayLayout.height().toFloat(),
                    )
                }
            }
            t.setFrameTimeline(Choreographer.getInstance().vsyncId)
        }
        if (!hasMoved) {
            ProtoLog.d(
                WM_SHELL_WINDOW_DECORATION,
                "(taskId=%d) onDragPositioningMove: first move event, displayId=%d, " +
                    "repositionTaskBounds=%s",
                windowDecoration.taskInfo.taskId,
                displayId,
                repositionTaskBounds,
            )
            // Update taskbar rounding once the drag/resize has registered a move event - in case
            // the moved task is no longer maximized. Only call this once per resize/drag so we
            // don't call into Launcher with each drag/resize frame to try to update the taskbar.
            desktopTasksController
                .getDesktopScrimController()
                .updateDesktopScrimOnResize(
                    displayId,
                    windowDecoration.taskInfo.taskId,
                    Rect(repositionTaskBounds),
                )
            hasMoved = true
        }

        windowDecoration.commitTaskCornerRadius(
            t,
            onlyCommitWhenChanged = true,
            displayId = displayId,
            taskBounds = repositionTaskBounds,
        )
        t.apply()
        onDragPositioningResult.violatingSizeConstraints =
            changeBoundsResult.violatingSizeConstraints
        return onDragPositioningResult
    }

    override fun onDragPositioningEnd(displayId: Int, x: Float, y: Float): Rect {
        // Pilfering cancels an edge input receiver, which then calls End after Cancel.
        if (floatingPinchSpan > 0f) return Rect(repositionTaskBounds)
        allowFloatingFeedback = false
        resizeFeedback.reset()
        windowDecoration.floatingMiniPreviewCancellation = null
        miniPreviewCancelled = true
        miniPreview.close()
        ProtoLog.d(
            WM_SHELL_WINDOW_DECORATION,
            "(taskId=%d) onDragPositioningEnd: taskId=%d, displayId=%d, x=%f, y=%f",
            windowDecoration.taskInfo.taskId,
            windowDecoration.taskInfo.taskId,
            displayId,
            x,
            y,
        )

        // Reset violatingSizeConstraints at the end of the drag
        onDragPositioningResult.violatingSizeConstraints = false

        val repositionTaskBounds = onDragPositioningResult.repositionTaskBounds
        if (floatingDragCancelled) {
            ctrlType = DragPositioningCallback.CTRL_TYPE_UNDEFINED
            taskBoundsAtDragStart.setEmpty()
            return Rect(repositionTaskBounds)
        }
        if (windowDecoration.taskInfo.isFloatingWindow) {
            // Coordinates of another display cannot place a floating window.
            if (displayId != windowDecoration.taskInfo.displayId) {
                onDragPositioningCancel()
                return Rect(repositionTaskBounds)
            }
            if (isResizing) return endFloatingResize(x, y)
            if (consumeFloatingDismiss(MotionEvent.ACTION_UP, x, y)) {
                floatingDismissPending = true
                return Rect(repositionTaskBounds)
            }
            cancelFloatingFrame()
            DragPositioningCallbackUtility.updateTaskBounds(repositionTaskBounds,
                taskBoundsAtDragStart, repositionStartPoint, x, y)
            floatingDropZone = null
            val zone = if (floatingDragMoved &&
                windowDecoration.pinnedLayerController?.getMiniDragTarget(
                    windowDecoration.taskInfo, taskBoundsAtDragStart, repositionTaskBounds) == null)
                getFloatingDropZone(displayId) else null
            if (zone != null) {
                // Skip the release inertia and the caption mini drop; commit the clamped drop
                // position so the zone transition starts where the window is.
                floatingReleaseVelocity = null
                floatingZoneDropped = true
                commitFloatingMove(displayId, true)
                desktopTasksController.dropFloatingTaskInZone(windowDecoration.taskInfo)
                return Rect(repositionTaskBounds)
            }
            if (startFloatingInertia(x, y)) return Rect(repositionTaskBounds)
            commitFloatingMove(displayId, false)
            return Rect(repositionTaskBounds)
        }
        val delta = DragPositioningCallbackUtility.calculateDelta(x, y, repositionStartPoint)
        if (isResizing) {
            val boundsChanged = taskBoundsAtDragStart != repositionTaskBounds
            ProtoLog.d(
                WM_SHELL_WINDOW_DECORATION,
                "(taskId=%d) onDragPositioningEnd: boundsChanged=%b",
                windowDecoration.taskInfo.taskId,
                boundsChanged,
            )
            if (boundsChanged) {
                DragPositioningCallbackUtility.changeBounds(
                    ctrlType,
                    repositionTaskBounds,
                    taskBoundsAtDragStart,
                    stableBounds,
                    delta,
                    displayController,
                    windowDecoration,
                    desktopState.canEnterDesktopMode,
                    changeBoundsResult,
                )
                for (dragEventListener in dragEventListeners) {
                    dragEventListener.onDragResizeEnded(
                        windowDecoration.taskInfo.taskId,
                        resizeTrigger,
                        inputMethod,
                        repositionTaskBounds,
                    )
                }
                windowDecoration.updateResizeVeil(repositionTaskBounds)
                val wct = WindowContainerTransaction()
                wct.setBounds(windowDecoration.taskInfo.token, repositionTaskBounds)

                val t = transitions.startTransition(WindowManager.TRANSIT_CHANGE, wct, this)
                desktopTasksController.onDragResizeTransitionStarted(
                    t,
                    windowDecoration.taskInfo.taskId,
                )
            } else {
                // If bounds haven't changed, perform necessary veil reset here as startAnimation
                // won't be called.
                resetVeilIfVisible()
            }
            if (Flags.updateDesktopScrimOnDragResizeEnd()) {
                // Update desktop scrim for b/484100709. This covers drag-resize cases like
                // (maximized ->) unmaximized -> maximized.
                desktopTasksController
                    .getDesktopScrimController()
                    .updateDesktopScrimOnResize(
                        displayId,
                        windowDecoration.taskInfo.taskId,
                        repositionTaskBounds,
                    )
            }
        } else {
            val startDisplayLayout = displayController.getDisplayLayout(startDisplayId)
            val currentDisplayLayout = displayController.getDisplayLayout(displayId)

            if (
                startDisplayId == displayId ||
                    startDisplayLayout == null ||
                    currentDisplayLayout == null
            ) {
                ProtoLog.d(
                    WM_SHELL_WINDOW_DECORATION,
                    "(taskId=%d) onDragPositioningEnd: falling back to single-display " +
                        "move (sameDisplay=%b, startLayout=%s, currentLayout=%s)",
                    windowDecoration.taskInfo.taskId,
                    startDisplayId == displayId,
                    startDisplayLayout,
                    currentDisplayLayout,
                )
                // Fall back to single-display drag behavior if:
                // 1. The drag destination display is the same as the start display. This prevents
                // unnecessary animations caused by minor width/height changes due to DPI scaling.
                // 2. Either the starting or current display layout is unavailable.
                DragPositioningCallbackUtility.updateTaskBounds(
                    repositionTaskBounds,
                    taskBoundsAtDragStart,
                    repositionStartPoint,
                    x,
                    y,
                )
            } else {
                val boundsDp =
                    MultiDisplayDragMoveBoundsCalculator.calculateGlobalDpBoundsForDrag(
                        startDisplayLayout,
                        repositionStartPoint,
                        taskBoundsAtDragStart,
                        currentDisplayLayout,
                        x,
                        y,
                    )
                repositionTaskBounds.set(
                    MultiDisplayDragMoveBoundsCalculator.convertGlobalDpToLocalPxForRect(
                        boundsDp,
                        currentDisplayLayout,
                    )
                )
            }
            if (startDisplayId != displayId) {
                interactionJankMonitor.end(Cuj.CUJ_DESKTOP_MODE_CROSS_DISPLAY_DRAG_WINDOW)
                interactionJankMonitor.cancel(Cuj.CUJ_DESKTOP_MODE_DRAG_WINDOW)
            } else {
                interactionJankMonitor.end(Cuj.CUJ_DESKTOP_MODE_DRAG_WINDOW)
                interactionJankMonitor.cancel(Cuj.CUJ_DESKTOP_MODE_CROSS_DISPLAY_DRAG_WINDOW)
            }
        }

        ctrlType = DragPositioningCallback.CTRL_TYPE_UNDEFINED
        taskBoundsAtDragStart.setEmpty()
        repositionStartPoint[0f] = 0f
        hasMovedTaskSurfaceOffScreen = false
        ProtoLog.d(
            WM_SHELL_WINDOW_DECORATION,
            "(taskId=%d) onDragPositioningEnd: bounds=%s",
            windowDecoration.taskInfo.taskId,
            repositionTaskBounds,
        )
        return Rect(repositionTaskBounds)
    }

    override fun onDragCancelled() {
        if (floatingDragActive) {
            onDragPositioningCancel()
            return
        }
        ProtoLog.d(
            WM_SHELL_WINDOW_DECORATION,
            "(taskId=%d) onDragCancelled",
            windowDecoration.taskInfo.taskId,
        )
        if (isResizing) {
            for (dragEventListener in dragEventListeners) {
                dragEventListener.onDragResizeEnded(
                    windowDecoration.taskInfo.taskId,
                    resizeTrigger,
                    inputMethod,
                    taskBoundsAtDragStart,
                )
            }
            resetVeilIfVisible()
            interactionJankMonitor.cancel(Cuj.CUJ_DESKTOP_MODE_RESIZE_WINDOW)
        } else if (hasMovedTaskSurfaceOffScreen) {
            val t = transactionSupplier()
            t.setPosition(
                windowDecoration.taskSurface,
                taskBoundsAtDragStart.left.toFloat(),
                taskBoundsAtDragStart.top.toFloat(),
            )
            multiDisplayDragMoveIndicatorController.onDragEnd(windowDecoration.taskInfo.taskId, t)
            t.apply()
            interactionJankMonitor.cancel(Cuj.CUJ_DESKTOP_MODE_DRAG_WINDOW)
            interactionJankMonitor.cancel(Cuj.CUJ_DESKTOP_MODE_CROSS_DISPLAY_DRAG_WINDOW)
        }

        ctrlType = DragPositioningCallback.CTRL_TYPE_UNDEFINED
        taskBoundsAtDragStart.setEmpty()
        repositionStartPoint[0f] = 0f
        hasMovedTaskSurfaceOffScreen = false
    }

    override fun setReleaseVelocity(velocityX: Float, velocityY: Float) {
        floatingReleaseVelocity = PointF(velocityX, velocityY)
    }

    override fun isReleaseDeferred() = floatingInertiaActive

    /**
     * Zones apply to caption drags on the task's display; edge moves keep their own release. The
     * zone is judged by the held handle, the top centre of the dragged window bounds.
     */
    private fun getFloatingDropZone(displayId: Int): DesktopTasksController.FloatingDropZone? {
        val task = windowDecoration.taskInfo
        if (floatingEdgeMove || displayId != task.displayId) return null
        return desktopTasksController.getFloatingDropZone(task,
            repositionTaskBounds.centerX().toFloat(), repositionTaskBounds.top.toFloat())
    }

    /** Restores the surface scale, then commits the move once and ends the drag state. */
    private fun commitFloatingMove(displayId: Int, afterInertia: Boolean) {
        floatingMovePending = true
        flushFloatingMove()
        val task = windowDecoration.taskInfo
        taskOrganizer.applyTransaction(WindowContainerTransaction()
            .setFloatingWindowPresentation(task.token,
                android.graphics.Point(repositionTaskBounds.left, repositionTaskBounds.top),
                floatingStartScale)
            .setDragResizing(task.token, false))
        val edgeMove = floatingEdgeMove
        val startBounds = Rect(taskBoundsAtDragStart)
        floatingEdgeMove = false
        taskBoundsAtDragStart.setEmpty()
        ctrlType = DragPositioningCallback.CTRL_TYPE_UNDEFINED
        stopFloatingObserver()
        resetVeilIfVisible()
        interactionJankMonitor.end(Cuj.CUJ_DESKTOP_MODE_DRAG_WINDOW)
        if (edgeMove) {
            windowDecoration.pinnedLayerController?.onDragEnded(windowDecoration.taskSurface,
                windowDecoration.taskInfo, startBounds, repositionTaskBounds, displayId)
        } else if (afterInertia) {
            windowDecoration.pinnedLayerController?.onCaptionInertiaEnded(
                windowDecoration.taskSurface, windowDecoration.taskInfo, startBounds,
                Rect(repositionTaskBounds))
        }
    }

    /**
     * Keeps the released window moving with its release velocity inside the stable area, so the
     * visual rect stays where the final commit clamps it. The commit runs when it settles.
     */
    private fun startFloatingInertia(x: Float, y: Float): Boolean {
        val velocity = floatingReleaseVelocity
        floatingReleaseVelocity = null
        val task = windowDecoration.taskInfo
        if (velocity == null || floatingEdgeMove || !task.isFloatingWindow ||
            stableBounds.isEmpty || !windowDecoration.taskSurface.isValid) return false
        val controller = windowDecoration.pinnedLayerController
        if (controller?.isMini(task) == true) return false
        val travel = PointF(x - repositionStartPoint.x, y - repositionStartPoint.y)
        if (controller?.isCaptionDropToMini(task, taskBoundsAtDragStart, repositionTaskBounds,
                travel) == true) return false
        val density = windowDecoration.decorWindowContext.resources.displayMetrics.density
        // Visual and committed positions differ by the IME displacement, as in the final clamp.
        val offsetX = taskBoundsAtDragStart.left - floatingBaseBounds.left
        val offsetY = taskBoundsAtDragStart.top - floatingBaseBounds.top
        val minLeft = (stableBounds.left + offsetX).toFloat()
        val minTop = (stableBounds.top + offsetY).toFloat()
        val limits = FloatingReleaseInertia.Limits(minLeft, minTop,
            max(minLeft, (stableBounds.right - repositionTaskBounds.width() + offsetX).toFloat()),
            max(minTop, (stableBounds.bottom - repositionTaskBounds.height() + offsetY).toFloat()))
        val position = FloatingReleaseInertia.Position(repositionTaskBounds.left.toFloat(),
            repositionTaskBounds.top.toFloat())
        val minVelocity = FloatingReleaseInertia.minVelocityPx(density)
        val glide = if (FloatingReleaseInertia.isFast(velocity.x, velocity.y, minVelocity)) null
            else FloatingReleaseInertia.glideTarget(position, limits)
        // Without a move or animations, commit clamps at once.
        if (glide != null && (!floatingDragMoved || !animatorsEnabled())) return false
        floatingGlide = glide?.let {
            Rect(repositionTaskBounds).apply { offsetTo(it.left.roundToInt(), it.top.roundToInt()) }
        }
        floatingInertiaActive = true
        val run = floatingInertiaStarter(position, velocity.x, velocity.y, minVelocity, limits,
            ::onFloatingInertiaFrame, ::onFloatingInertiaEnd)
        if (run == null) {
            floatingInertiaActive = false
            floatingGlide = null
            return false
        }
        if (floatingInertiaActive) floatingInertia = run else run.cancel()
        return true
    }

    private fun onFloatingInertiaFrame(position: FloatingReleaseInertia.Position) {
        if (!floatingInertiaActive) return
        if (closing || !windowDecoration.taskSurface.isValid ||
            !windowDecoration.taskInfo.isFloatingWindow) {
            abortFloatingInertia()
            return
        }
        repositionTaskBounds.offsetTo(position.left.roundToInt(), position.top.roundToInt())
        floatingMovePending = true
        flushFloatingMove()
    }

    private fun onFloatingInertiaEnd(position: FloatingReleaseInertia.Position) {
        if (!floatingInertiaActive) return
        repositionTaskBounds.offsetTo(position.left.roundToInt(), position.top.roundToInt())
        finishFloatingInertia()
    }

    /** Stops the inertia and commits the window where it is, as if it was released there. */
    private fun finishFloatingInertia() {
        if (!floatingInertiaActive) return
        val task = windowDecoration.taskInfo
        if (closing || !task.isFloatingWindow || !windowDecoration.taskSurface.isValid) {
            abortFloatingInertia()
            return
        }
        floatingInertiaActive = false
        floatingInertia?.cancel()
        floatingInertia = null
        floatingGlide = null
        commitFloatingMove(startDisplayId, true)
    }

    /** Ends the inertia without a commit, for a task that vanished or is no longer floating. */
    private fun abortFloatingInertia() {
        floatingInertiaActive = false
        floatingInertia?.cancel()
        floatingInertia = null
        floatingGlide = null
        floatingEdgeMove = false
        taskBoundsAtDragStart.setEmpty()
        ctrlType = DragPositioningCallback.CTRL_TYPE_UNDEFINED
        stopFloatingObserver()
        resetVeilIfVisible()
        interactionJankMonitor.end(Cuj.CUJ_DESKTOP_MODE_DRAG_WINDOW)
    }

    override fun close() {
        finishFloatingInertia()
        floatingDismissTarget?.close()
        floatingDismissTarget = null
        allowFloatingFeedback = false
        resizeFeedback.reset()
        windowDecoration.floatingMiniPreviewCancellation = null
        miniPreview.close()
        closing = true
        pendingFloatingTransition = null
        pendingFloatingChange = null
        resetVeilIfVisible()
        restoreFloatingPresentation()
        stopFloatingObserver()
        floatingPreviewTransaction?.close()
        floatingPreviewTransaction = null
        displayController.removeDisplayWindowListener(this)
    }

    private fun floatingMinimums(): Pair<Int, Int> {
        val task = windowDecoration.taskInfo
        val density = windowDecoration.decorWindowContext.resources.displayMetrics.density
        val defaultMin = (max(1, task.defaultMinSize) * density).roundToInt()
        return Pair(if (task.minWidth > 0) task.minWidth else defaultMin,
            if (task.minHeight > 0) task.minHeight else defaultMin)
    }

    fun isFloatingPinchActive() = floatingPinchSpan > 0f

    fun isFloatingMoveActive() = floatingDragActive && !isResizing

    fun getFloatingHandlePinchBounds() = Rect(repositionTaskBounds)

    fun startFloatingHandlePinch(displayId: Int, span: Float, x: Float, y: Float,
        bounds: Rect = windowDecoration.taskInfo.presentationBounds) {
        onDragPositioningStart(CTRL_TYPE_RIGHT or CTRL_TYPE_BOTTOM, displayId, x, y,
            DragPositioningCallback.INPUT_METHOD_TYPE_TOUCH)
        floatingBaseBounds.offset(bounds.left - taskBoundsAtDragStart.left,
            bounds.top - taskBoundsAtDragStart.top)
        taskBoundsAtDragStart.set(bounds)
        repositionTaskBounds.set(bounds)
        floatingPinchSpan = span
        windowDecoration.floatingMiniPreviewCancellation = { endFloatingHandlePinch(true) }
        floatingPinchCenter.set(x, y)
        lastFloatingX = x
        lastFloatingY = y
    }

    @JvmOverloads
    fun moveFloatingHandlePinch(span: Float, x: Float, y: Float, angle: Float = 0f) {
        if (!floatingDragActive || floatingDragCancelled || floatingPinchSpan <= 0f) return
        floatingPinchTilted = floatingPinchTilted || angle != 0f
        floatingPinchRotation.update(angle)
        val result = FloatingWindowGeometry.pinch(taskBoundsAtDragStart, floatingLogicalBounds,
            stableBounds, span / floatingPinchSpan, floatingPinchCenter.x, floatingPinchCenter.y,
            x, y, floatingMinWidth, floatingMinHeight, floatingMinimumScale,
            floatingMinimumVisibleSize, floatingResizeScratch)
        updateFloatingResize(result)
    }

    fun endFloatingHandlePinch(cancelled: Boolean) {
        if (floatingPinchSpan <= 0f) return
        floatingPinchSpan = 0f
        floatingPinchRotation.reset {
            if (cancelled || floatingDragCancelled) onDragPositioningCancel()
            else endFloatingResize(lastFloatingX, lastFloatingY)
        }
    }

    private fun moveFloatingResize(x: Float, y: Float): Rect {
        if (x == lastFloatingX && y == lastFloatingY) return Rect(repositionTaskBounds)
        lastFloatingX = x
        lastFloatingY = y
        val dx = x - repositionStartPoint.x
        val dy = y - repositionStartPoint.y
        val result = FloatingWindowGeometry.presetCorner(taskBoundsAtDragStart,
            floatingLogicalBounds, stableBounds, ctrlType, dx, dy,
            floatingMinWidth, floatingMinHeight, floatingMinimumScale, floatingMinimumVisibleSize,
            windowDecoration.taskInfo.topActivityInfo?.minAspectRatio ?: 0f,
            windowDecoration.taskInfo.topActivityInfo?.maxAspectRatio ?: 0f,
            kotlin.math.ceil(windowDecoration.decorWindowContext.resources.displayMetrics.density)
                .toInt(), floatingResizeScratch, floatingNaturalWidth, floatingNaturalHeight,
            floatingAspectSnap,
            ViewConfiguration.get(windowDecoration.decorWindowContext).scaledTouchSlop.toFloat())
        updateFloatingResize(result)
        return Rect(repositionTaskBounds)
    }

    private fun updateFloatingResize(result: FloatingWindowGeometry.ScaledResize) {
        floatingResize = result
        val entersMini = result.atMinimum && (result.visible != taskBoundsAtDragStart ||
            result.scale < floatingStartScale - .001f || result.commitsBounds)
        resizeFeedback.update(if (entersMini) true else null,
            allowFloatingFeedback && inputMethod == InputMethod.TOUCH,
            windowDecoration::performFloatingTargetHapticFeedback)
        previewFloatingResize(result.visible, if (result.commitsBounds) 1f else result.scale,
            result.commitsBounds)
        repositionTaskBounds.set(result.visible)
    }

    private fun previewFloatingResize(bounds: Rect, scale: Float, veiled: Boolean = false) {
        if (floatingDragCancelled || closing) return
        if (floatingPreviewActive && floatingPreviewBounds == bounds &&
            floatingPreviewScale == scale && floatingPreviewVeiled == veiled) return
        floatingPreviewBounds.set(bounds)
        floatingPreviewScale = scale
        floatingPreviewVeiled = veiled
        floatingPreviewActive = true
        if (!floatingFramePending) {
            floatingFramePending = true
            Choreographer.getInstance().postFrameCallback(floatingFrameCallback)
        }
    }

    @VisibleForTesting
    fun flushFloatingResizePreview() {
        if (!floatingFramePending) return
        Choreographer.getInstance().removeFrameCallback(floatingFrameCallback)
        floatingFramePending = false
        if (floatingDragCancelled || closing || !windowDecoration.taskSurface.isValid) return
        if (floatingAppliedBounds == floatingPreviewBounds &&
            floatingAppliedScale == floatingPreviewScale &&
            floatingAppliedVeiled == floatingPreviewVeiled &&
            floatingAppliedAngle == floatingPinchRotation.angle) return
        floatingAppliedBounds.set(floatingPreviewBounds)
        floatingAppliedScale = floatingPreviewScale
        floatingAppliedVeiled = floatingPreviewVeiled
        floatingAppliedAngle = floatingPinchRotation.angle
        val t = floatingPreviewTransaction ?: transactionSupplier().also {
            floatingPreviewTransaction = it
        }
        windowDecoration.updateFloatingWindowPreview(floatingPreviewBounds, floatingPreviewScale, t)
        if (floatingPinchTilted) {
            windowDecoration.setFloatingWindowMovePreview(floatingPreviewBounds, floatingPreviewScale,
                floatingPinchRotation.angle)
            FloatingPinchRotation.apply(t, windowDecoration.taskSurface, floatingPreviewBounds,
                floatingPreviewScale, floatingPreviewScale, floatingPinchRotation.angle)
        }
        t.setFrameTimeline(Choreographer.getInstance().vsyncId).apply()
        if (floatingPreviewVeiled) {
            if (!isResizingOrAnimatingResize) {
                dragEventListeners.forEach { it.onDragMove(windowDecoration.taskInfo.taskId) }
                windowDecoration.showResizeVeil(floatingPreviewBounds)
                isResizingOrAnimatingResize = true
            } else windowDecoration.updateResizeVeil(floatingPreviewBounds)
        } else resetVeilIfVisible()
    }

    @VisibleForTesting
    fun flushFloatingMove() {
        if (!floatingMovePending) return
        floatingMovePending = false
        if (!floatingDragActive || floatingDragCancelled || closing ||
            !windowDecoration.taskSurface.isValid) return
        if (allowFloatingFeedback && !miniPreviewCancelled) {
            val target = windowDecoration.pinnedLayerController?.getMiniDragTarget(
                windowDecoration.taskInfo, taskBoundsAtDragStart, repositionTaskBounds)
            val zone = floatingDropZone
            if (target == null && zone != null) {
                miniPreview.updateZone(windowDecoration.taskInfo, windowDecoration.taskSurface,
                    zone.bounds, zone.radius)
            } else {
                miniPreview.update(windowDecoration.taskInfo, windowDecoration.taskSurface, target)
            }
        }
        val t = floatingPreviewTransaction ?: transactionSupplier().also { floatingPreviewTransaction = it }
        val scale = floatingStartScale * repositionTaskBounds.width() /
            taskBoundsAtDragStart.width().coerceAtLeast(1)
        windowDecoration.setFloatingWindowMovePreview(repositionTaskBounds, scale)
        setFloatingMoveCornerRadius(t, scale)
        t.setMatrix(windowDecoration.taskSurface, scale, 0f, 0f, scale)
            .setPosition(windowDecoration.taskSurface, repositionTaskBounds.left.toFloat(),
                repositionTaskBounds.top.toFloat())
            .setFrameTimeline(Choreographer.getInstance().vsyncId).apply()
    }

    private fun setFloatingMoveCornerRadius(t: SurfaceControl.Transaction, scale: Float) {
        if (!windowDecoration.taskSurface.isValid) return
        val radius = windowDecoration.decorWindowContext.resources.getDimension(
            com.android.wm.shell.shared.R.dimen.desktop_windowing_freeform_rounded_corner_radius)
        t.setWindowCrop(windowDecoration.taskSurface, floatingLogicalBounds.width(),
            floatingLogicalBounds.height())
            .setCornerRadius(windowDecoration.taskSurface, radius / scale)
    }

    private fun cancelFloatingFrame() {
        if (floatingFramePending || floatingMovePending) {
            floatingMovePending = false
            Choreographer.getInstance().removeFrameCallback(floatingFrameCallback)
            floatingFramePending = false
        }
    }

    // A zone drop has already handled the release.
    override fun isDragPositioningCancelled() =
        floatingDragCancelled || floatingDismissPending || floatingZoneDropped

    override fun onDragPositioningCancel() {
        // The pinch monitor owns cancellation now; the old edge receiver is only draining.
        if (floatingPinchSpan > 0f || !floatingDragActive) return
        cancelFloatingDragForTransition()
        floatingDragActive = false
        SurfaceFrameRate.setInteracting(this, false)
    }

    private fun stopFloatingObserver() {
        floatingPinchRotation.cancel()
        cancelFloatingFrame()
        floatingPreviewTransaction?.close()
        floatingPreviewTransaction = null
        allowFloatingFeedback = false
        miniPreviewCancelled = true
        miniPreview.close()
        windowDecoration.finishFloatingWindowMovePreview()
        resizeFeedback.reset()
        floatingDragActive = false
        SurfaceFrameRate.setInteracting(this, false)
        if (floatingObserverRegistered) {
            transitions.unregisterObserver(this)
            floatingObserverRegistered = false
        }
        windowDecoration.floatingWindowTransitionListener = null
        windowDecoration.pinnedLayerController?.setFloatingMotionCanceller(
            windowDecoration.taskInfo.taskId, null)
    }

    /** A committed resize keeps its transition; only a drag or inertia holds old stable bounds. */
    private fun cancelFloatingMotionForRefit() {
        if (floatingDragActive && pendingFloatingTransition == null) {
            cancelFloatingDragForTransition()
        }
    }

    private fun cancelFloatingDragForTransition() {
        if (floatingInertiaActive) {
            finishFloatingInertia()
            return
        }
        floatingPinchRotation.cancel()
        floatingDismissTarget?.cancel()
        floatingDismissPending = false
        floatingPinchSpan = 0f
        allowFloatingFeedback = false
        resizeFeedback.reset()
        miniPreview.close()
        miniPreviewCancelled = true
        cancelFloatingFrame()
        floatingPreviewActive = false
        windowDecoration.finishFloatingWindowPreview()
        resetVeilIfVisible()
        if (pendingFloatingTransition == null) {
            floatingDragCancelled = true
            repositionTaskBounds.set(windowDecoration.taskInfo.presentationBounds)
            if (windowDecoration.taskSurface.isValid) {
                transactionSupplier().use { t ->
                    if (isResizing) windowDecoration.cancelFloatingWindowPreview(t)
                    else {
                        setFloatingMoveCornerRadius(t, floatingStartScale)
                        t.setMatrix(windowDecoration.taskSurface, floatingStartScale, 0f, 0f,
                            floatingStartScale)
                            .setPosition(windowDecoration.taskSurface, repositionTaskBounds.left.toFloat(),
                                repositionTaskBounds.top.toFloat())
                    }
                    t.apply()
                }
            }
            floatingResize = null
            taskOrganizer.applyTransaction(WindowContainerTransaction()
                .setDragResizing(windowDecoration.taskInfo.token, false))
            stopFloatingObserver()
            interactionJankMonitor.end(Cuj.CUJ_DESKTOP_MODE_RESIZE_WINDOW)
            interactionJankMonitor.end(Cuj.CUJ_DESKTOP_MODE_DRAG_WINDOW)
        }
    }

    private fun restoreFloatingDecorations(task: RunningTaskInfo,
        startT: SurfaceControl.Transaction, finishT: SurfaceControl.Transaction) {
        cancelFloatingFrame()
        windowDecoration.finishFloatingWindowPreview()
        floatingPreviewActive = false
        windowDecoration.relayout(task, startT, finishT, false, false,
            windowDecoration.hasGlobalFocus, windowDecoration.exclusionRegion, true, null)
        windowDecoration.updateFloatingWindowChildScale(startT, task.floatingWindowScale)
        windowDecoration.updateFloatingWindowChildScale(finishT, task.floatingWindowScale)
    }

    private fun baseResizeBounds(visible: Rect): Rect = Rect(visible).apply {
        offset(floatingBaseBounds.left - taskBoundsAtDragStart.left,
            floatingBaseBounds.top - taskBoundsAtDragStart.top)
        offsetTo(left.coerceIn(stableBounds.left, stableBounds.right - width()),
            top.coerceIn(stableBounds.top, stableBounds.bottom - height()))
    }

    private fun endFloatingResize(x: Float, y: Float): Rect {
        if (x != lastFloatingX || y != lastFloatingY) moveFloatingResize(x, y)
        flushFloatingResizePreview()
        val task = windowDecoration.taskInfo
        floatingResize?.let { result ->
            val base = baseResizeBounds(result.visible)
            if (result.atMinimum && (result.visible != taskBoundsAtDragStart ||
                result.scale < floatingStartScale - .001f || result.commitsBounds)) {
                val ratioChanged = kotlin.math.abs(result.logical.width().toFloat() /
                    result.logical.height() - floatingLogicalBounds.width().toFloat() /
                    floatingLogicalBounds.height()) > .001f
                val restoreLogical = if (ratioChanged) result.logical else floatingLogicalBounds
                val restore = Rect(floatingBaseBounds.left, floatingBaseBounds.top,
                    floatingBaseBounds.left + (restoreLogical.width() * floatingStartScale).roundToInt(),
                    floatingBaseBounds.top + (restoreLogical.height() * floatingStartScale).roundToInt())
                restore.offsetTo(restore.left.coerceIn(stableBounds.left, stableBounds.right - restore.width()),
                    restore.top.coerceIn(stableBounds.top, stableBounds.bottom - restore.height()))
                windowDecoration.pinnedLayerController?.enterMiniAfterResize(task,
                    restore, Rect(restoreLogical), floatingStartScale, base, result.scale)
            }
            val wct = WindowContainerTransaction().setDragResizing(task.token, false)
                .setFloatingWindowPresentation(task.token,
                    android.graphics.Point(base.left, base.top), result.scale)
            if (result.commitsBounds) {
                val logical = Rect(result.logical).apply {
                    offsetTo(base.left.coerceIn(stableBounds.left, stableBounds.right - width()),
                        base.top.coerceIn(stableBounds.top, stableBounds.bottom - height()))
                }
                wct.setBounds(task.token, logical)
                pendingFloatingTransition =
                    transitions.startTransition(WindowManager.TRANSIT_CHANGE, wct, this)
            } else {
                windowDecoration.finishFloatingWindowPreview()
                floatingPreviewActive = false
                taskOrganizer.applyTransaction(wct)
                stopFloatingObserver()
                interactionJankMonitor.end(Cuj.CUJ_DESKTOP_MODE_RESIZE_WINDOW)
            }
            dragEventListeners.forEach { it.onDragResizeEnded(task.taskId, resizeTrigger, inputMethod, result.visible) }
            repositionTaskBounds.set(result.visible)
            ctrlType = DragPositioningCallback.CTRL_TYPE_UNDEFINED
            taskBoundsAtDragStart.setEmpty()
            floatingResize = null
            return Rect(repositionTaskBounds)
        }
        taskOrganizer.applyTransaction(WindowContainerTransaction().setDragResizing(task.token, false))
        stopFloatingObserver()
        taskBoundsAtDragStart.setEmpty()
        ctrlType = DragPositioningCallback.CTRL_TYPE_UNDEFINED
        return Rect(repositionTaskBounds)
    }

    private fun restoreFloatingPresentation() {
        val moving = floatingDragActive && !isResizing
        cancelFloatingFrame()
        stopFloatingObserver()
        val task = windowDecoration.taskInfo
        if (!task.isFloatingWindow) return
        if (floatingPreviewActive || moving) {
            transactionSupplier().use {
                if (closing) windowDecoration.cancelFloatingWindowPreview(it)
                else windowDecoration.updateFloatingWindowPreview(task.presentationBounds,
                    task.floatingWindowScale, it)
                it.apply()
            }
            windowDecoration.finishFloatingWindowPreview()
            floatingPreviewActive = false
        }
        taskOrganizer.applyTransaction(WindowContainerTransaction().setDragResizing(task.token, false))
    }

    private fun resetVeilIfVisible() {
        if (isResizingOrAnimatingResize) {
            windowDecoration.hideResizeVeil()
            isResizingOrAnimatingResize = false
        }
    }

    @VisibleForTesting
    fun calculateOnMoveRestoredBounds(
        prevBounds: Rect,
        currentBounds: Rect,
        dragStartX: Float,
    ): Rect {
        val prevWidth = prevBounds.width()
        val prevHeight = prevBounds.height()

        val touchPointHorizontalRatio = (dragStartX - currentBounds.left) / currentBounds.width()
        val positionOffset = (prevWidth * touchPointHorizontalRatio).toInt()

        val newLeft = dragStartX - positionOffset
        return Rect(
            newLeft.toInt(),
            currentBounds.top,
            (newLeft + prevWidth).toInt(),
            currentBounds.top + prevHeight,
        )
    }

    private fun createLongTimeoutJankConfigBuilder(@Cuj.CujType cujType: Int) =
        windowDecoration.createJankConfigBuilder(cujType, LONG_CUJ_TIMEOUT_MS, handler)

    override fun startAnimation(
        transition: IBinder,
        info: TransitionInfo,
        startTransaction: SurfaceControl.Transaction,
        finishTransaction: SurfaceControl.Transaction,
        finishCallback: Transitions.TransitionFinishCallback,
    ): Boolean {
        for (change in info.changes) {
            if (change.taskInfo == null) {
                // Ignore non-task (e.g., display, activity) changes.
                continue
            }
            if (change.taskInfo!!.isFloatingWindow) {
                if (change.taskInfo!!.taskId == windowDecoration.taskInfo.taskId) {
                    restoreFloatingDecorations(change.taskInfo!!, startTransaction, finishTransaction)
                }
                Transitions.applyFloatingWindowTransform(change, startTransaction)
                Transitions.applyFloatingWindowTransform(change, finishTransaction)
                continue
            }
            val sc = change.leash
            val endBounds = change.endAbsBounds
            val endPosition = change.endRelOffset
            startTransaction
                .setWindowCrop(sc, endBounds.width(), endBounds.height())
                .setPosition(sc, endPosition.x.toFloat(), endPosition.y.toFloat())
            finishTransaction
                .setWindowCrop(sc, endBounds.width(), endBounds.height())
                .setPosition(sc, endPosition.x.toFloat(), endPosition.y.toFloat())
        }

        pendingFloatingTransition = null
        pendingFloatingChange = null
        stopFloatingObserver()
        startTransaction.apply()
        resetVeilIfVisible()
        ctrlType = DragPositioningCallback.CTRL_TYPE_UNDEFINED
        finishCallback.onTransitionFinished(null /* wct */)
        isResizingOrAnimatingResize = false
        // This is only called when drag resize ends as the class is working as the transition
        // handler of the drag resize end event only.
        interactionJankMonitor.end(Cuj.CUJ_DESKTOP_MODE_RESIZE_WINDOW)
        return true
    }

    override fun onTransitionReady(
        transition: IBinder,
        info: TransitionInfo,
        startTransaction: SurfaceControl.Transaction,
        finishTransaction: SurfaceControl.Transaction,
    ) {
        if (floatingObserverRegistered) {
            val floatingChange = info.changes.firstOrNull {
                it.taskInfo?.taskId == windowDecoration.taskInfo.taskId
            }
            if (transition == pendingFloatingTransition) {
                pendingFloatingChange = floatingChange
                if (floatingChange?.taskInfo != null) {
                    restoreFloatingDecorations(floatingChange.taskInfo!!,
                        startTransaction, finishTransaction)
                }
            } else if (floatingChange != null &&
                (floatingDragActive || floatingPreviewActive || floatingFramePending)) {
                if (isFloatingFocusOnlyChange(info, floatingChange)) {
                    // Handle DOWN may focus the task after the drag has already started.
                    finishTransaction.addTransactionCommittedListener({ command ->
                        handler.post(command)
                    }) {
                        if (!closing && floatingDragActive && !floatingDragCancelled &&
                            !floatingMovePending) {
                            floatingMovePending = true
                            Choreographer.getInstance().postFrameCallback(floatingFrameCallback)
                        }
                    }
                    return
                }
                cancelFloatingDragForTransition()
                restoreFloatingDecorations(floatingChange.taskInfo!!,
                    startTransaction, finishTransaction)
            }
        }
        if (transition == pendingResizeTransition) {
            pendingResizeTransition = null
            transitions.unregisterObserver(this)
        }
    }

    private fun isFloatingFocusOnlyChange(info: TransitionInfo,
        change: TransitionInfo.Change): Boolean {
        val task = change.taskInfo ?: return false
        return !isResizing && info.type == WindowManager.TRANSIT_CHANGE &&
            (change.mode == WindowManager.TRANSIT_CHANGE ||
                change.mode == WindowManager.TRANSIT_TO_FRONT) &&
            task.isFloatingWindow && task.isVisible && task.isFocused &&
            task.displayId == startDisplayId &&
            change.startDisplayId == startDisplayId && change.endDisplayId == startDisplayId &&
            change.startAbsBounds == change.endAbsBounds &&
            task.configuration.windowConfiguration.bounds == floatingLogicalBounds &&
            task.configuration.windowConfiguration.displayRotation == rotation &&
            task.presentationBounds == taskBoundsAtDragStart &&
            task.floatingWindowScale == floatingStartScale &&
            info.changes.none { it.hasFlags(TransitionInfo.FLAG_IS_DISPLAY) }
    }

    override fun onTransitionConsumed(
        transition: IBinder,
        aborted: Boolean,
        finishTransaction: SurfaceControl.Transaction?,
    ) {
        if (transition == pendingResizeTransition) {
            pendingResizeTransition = null
            transitions.unregisterObserver(this)
        }
        if (transition != pendingFloatingTransition) return
        val change = pendingFloatingChange
        val task = change?.taskInfo ?: windowDecoration.taskInfo
        if (windowDecoration.taskSurface.isValid) {
            transactionSupplier().use { t ->
                restoreFloatingDecorations(task, t, finishTransaction ?: t)
                // Only restore task position in the finish transaction, after remote reparenting.
                if (finishTransaction != null) {
                    if (change != null) {
                        if (change.leash.isValid) {
                            Transitions.applyFloatingWindowTransform(change, finishTransaction)
                        }
                    } else {
                        val bounds = task.presentationBounds
                        val logical = task.configuration.windowConfiguration.bounds
                        finishTransaction.setMatrix(windowDecoration.taskSurface,
                            task.floatingWindowScale, 0f, 0f, task.floatingWindowScale)
                            .setPosition(windowDecoration.taskSurface,
                                bounds.left.toFloat(), bounds.top.toFloat())
                            .setWindowCrop(windowDecoration.taskSurface, logical.width(), logical.height())
                    }
                }
                if (task.isFloatingWindow) {
                    val logical = task.configuration.windowConfiguration.bounds
                    t.setMatrix(windowDecoration.taskSurface,
                        task.floatingWindowScale, 0f, 0f, task.floatingWindowScale)
                        .setWindowCrop(windowDecoration.taskSurface, logical.width(), logical.height())
                }
                t.apply()
            }
        } else {
            cancelFloatingFrame()
            windowDecoration.finishFloatingWindowPreview()
            floatingPreviewActive = false
        }
        pendingFloatingTransition = null
        pendingFloatingChange = null
        stopFloatingObserver()
        resetVeilIfVisible()
        ctrlType = DragPositioningCallback.CTRL_TYPE_UNDEFINED
        interactionJankMonitor.end(Cuj.CUJ_DESKTOP_MODE_RESIZE_WINDOW)
    }

    /**
     * We should never reach this as this handler's transitions are only started from shell
     * explicitly.
     */
    override fun handleRequest(
        transition: IBinder,
        request: TransitionRequestInfo,
    ): WindowContainerTransaction? {
        return null
    }

    override fun isResizingOrAnimating() = isResizingOrAnimatingResize || floatingPreviewActive ||
        floatingInertiaActive ||
        floatingFramePending || pendingFloatingTransition != null

    override fun addDragEventListener(
        dragEventListener: DragPositioningCallbackUtility.DragEventListener
    ) {
        dragEventListeners.add(dragEventListener)
    }

    override fun removeDragEventListener(
        dragEventListener: DragPositioningCallbackUtility.DragEventListener
    ) {
        dragEventListeners.remove(dragEventListener)
    }

    override fun onDisplayConfigurationChanged(displayId: Int,
        configuration: android.content.res.Configuration) {
        if (displayId != startDisplayId || !floatingDragActive) return
        cancelFloatingDragForTransition()
    }

    override fun onDisplayRemoved(displayId: Int) {
        if (displayId != startDisplayId || !floatingDragActive) return
        cancelFloatingDragForTransition()
    }

    override fun onTopologyChanged(topology: DisplayTopology?) {
        displayIds.clear()
        if (topology == null) return
        displayIds.addAll(topology.allNodesIdMap().keys)
        ProtoLog.d(
            WM_SHELL_WINDOW_DECORATION,
            "(taskId=%d) onTopologyChanged: displayIds=%s",
            windowDecoration.taskInfo.taskId,
            displayIds,
        )
    }

    companion object {
        private const val TAG = "MultiDisplayVeiledResizeTaskPositioner"

        // Timeout used for resize and drag CUJs, this is longer than the default timeout to avoid
        // timing out in the middle of a resize or drag action.
        private val LONG_CUJ_TIMEOUT_MS = TimeUnit.SECONDS.toMillis(/* duration= */ 10L)

        private val ALPHA_FOR_WINDOW_ON_DISPLAY_WITH_CURSOR = 1.0f
        private val ALPHA_FOR_WINDOW_ON_NON_CURSOR_DISPLAY = 0.7f
    }
}
