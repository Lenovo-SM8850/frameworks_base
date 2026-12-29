// SPDX-License-Identifier: Apache-2.0
package com.android.wm.shell.windowdecor

import android.app.ActivityManager.RunningTaskInfo
import android.app.ActivityTaskManager
import android.app.ActivityTaskManager.INVALID_TASK_ID
import android.app.KeyguardManager
import android.content.Context
import android.hardware.input.InputManager
import android.os.Handler
import android.util.SparseArray
import android.view.BatchedInputEventReceiver
import android.view.Choreographer
import android.view.Display.DEFAULT_DISPLAY
import android.view.InputDevice
import android.view.InputEvent
import android.view.MotionEvent
import android.view.SurfaceControl
import com.android.wm.shell.R
import com.android.wm.shell.pinnedlayer.phone.FloatingTidyGestureMonitor

/** PiP-style gesture monitor: content input stays with the app unless a pinch starts on a handle. */
class FloatingWindowPinchInput(private val context: Context, handler: Handler,
    private val decorations: SparseArray<WindowDecorationWrapper>) : AutoCloseable {
    private val inputManager = context.getSystemService(InputManager::class.java)
    private val keyguard = context.getSystemService(KeyguardManager::class.java)
    private val monitor = inputManager.monitorGestureInput("floating-pinch", DEFAULT_DISPLAY)
    private val pinch = FloatingHandlePinch(false)
    private var decoration: WindowDecorationWrapper? = null
    /** The window whose handle the first finger went down on. */
    private var handleTaskId = INVALID_TASK_ID

    init {
        // A caption may already have pilfered the first finger. Keep observing its stream.
        val handle = FloatingTidyGestureMonitor.spyHandle(monitor.inputChannel.token).apply {
            name = "floating-pinch"
        }
        SurfaceControl.Transaction().use {
            it.setTrustedOverlay(monitor.surface, true)
                .setInputWindowInfo(monitor.surface, handle).apply()
        }
    }

    // Like PipResizeGestureHandler, both receiving and resizing run on the Shell main looper.
    private val receiver = object : BatchedInputEventReceiver(monitor.inputChannel,
        handler.looper, Choreographer.getInstance()) {
        override fun onInputEvent(event: InputEvent) {
            try {
                if (event is MotionEvent) onMotionEvent(event)
            } finally {
                finishInputEvent(event, decoration != null)
            }
        }
    }

    override fun close() {
        decoration?.endFloatingPinch(true)
        decoration = null
        receiver.dispose()
        monitor.dispose()
    }

    private fun onMotionEvent(event: MotionEvent) {
        if (!event.isFromSource(InputDevice.SOURCE_TOUCHSCREEN) ||
            event.displayId != DEFAULT_DISPLAY) return
        decoration?.takeUnless { it.canPinchFloatingWindow() && !keyguard.isKeyguardLocked }?.let {
            it.endFloatingPinch(true)
            decoration = null
        }
        if (event.actionMasked == MotionEvent.ACTION_MOVE && decoration == null) return
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            decoration?.endFloatingPinch(true)
            decoration = null
            handleTaskId = handleStripTask(event.getRawX(0), event.getRawY(0))
        }
        if (event.actionMasked == MotionEvent.ACTION_POINTER_DOWN && event.pointerCount == 2 &&
            decoration == null && handleTaskId != INVALID_TASK_ID && !keyguard.isKeyguardLocked) {
            val tasks = runningTasks()
            val task = hitTask(tasks, event.getRawX(0), event.getRawY(0))
            val candidate = task?.takeIf { it.taskId == handleTaskId }
                ?.let { decorations[it.taskId] }
            if (candidate?.canPinchFloatingWindow() == true &&
                (0 until event.pointerCount).all {
                    event.getToolType(it) == MotionEvent.TOOL_TYPE_FINGER &&
                        hitTask(tasks, event.getRawX(it), event.getRawY(it))?.taskId == task?.taskId
                }) {
                decoration = candidate
            }
        }
        // Off the handle, the first finger is not tracked, so both stay with the app.
        val untracked = event.actionMasked == MotionEvent.ACTION_DOWN &&
            handleTaskId == INVALID_TASK_ID
        val pointers = (0 until event.pointerCount).map { i ->
            FloatingHandlePinch.Pointer(event.getPointerId(i), event.getRawX(i), event.getRawY(i),
                if (!untracked && event.getToolType(i) == MotionEvent.TOOL_TYPE_FINGER) 1 else 0)
        }
        val change = pinch.onEvent(event.actionMasked, event.getPointerId(event.actionIndex), pointers)
            ?: return
        val target = decoration ?: return
        when (change.kind) {
            FloatingHandlePinch.Kind.START -> {
                if (target.startFloatingPinch(event, change.span, change.x, change.y)) {
                    // Cancel app and caption input as soon as the second finger lands inside.
                    inputManager.pilferPointers(receiver.token)
                } else {
                    decoration = null
                    pinch.cancel()
                }
            }
            FloatingHandlePinch.Kind.MOVE -> target.moveFloatingPinch(change.span, change.x, change.y, change.angle)
            FloatingHandlePinch.Kind.FINISH -> {
                target.moveFloatingPinch(change.span, change.x, change.y, change.angle)
                target.endFloatingPinch(false)
            }
            FloatingHandlePinch.Kind.CANCEL -> target.endFloatingPinch(true)
            FloatingHandlePinch.Kind.CONSUME -> Unit
        }
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
            decoration = null
        }
    }

    private fun handleStripTask(x: Float, y: Float): Int {
        val width = context.resources.getDimensionPixelSize(R.dimen.floating_handle_touch_width)
        val height = context.resources.getDimensionPixelSize(R.dimen.floating_handle_touch_height)
        fun onStrip(window: WindowDecorationWrapper) = window.canPinchFloatingWindow() &&
            FloatingHandlePinch.onHandleStrip(window.floatingInteractionBounds, width, height, x, y)
        // Only a touch on some handle pays for the task query.
        if ((0 until decorations.size()).none { onStrip(decorations.valueAt(it)) }) {
            return INVALID_TASK_ID
        }
        val task = hitTask(runningTasks(), x, y) ?: return INVALID_TASK_ID
        val onTopHandle = decorations[task.taskId]?.let(::onStrip) == true
        return if (onTopHandle) task.taskId else INVALID_TASK_ID
    }

    // TaskOrganizer's sparse array is not in stacking order. Hit-test the real top task,
    // including fullscreen and PiP tasks that can cover a floating window.
    private fun runningTasks(): List<RunningTaskInfo> =
        ActivityTaskManager.getInstance().getTasks(100, false, false, DEFAULT_DISPLAY)

    private fun hitTask(tasks: List<RunningTaskInfo>, x: Float, y: Float) = tasks.firstOrNull {
        val bounds = decorations[it.taskId]?.floatingInteractionBounds ?: it.presentationBounds
        it.isVisible && bounds.contains(x.toInt(), y.toInt())
    }
}
