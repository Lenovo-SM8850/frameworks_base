// SPDX-License-Identifier: Apache-2.0
package com.android.wm.shell.windowdecor

import android.app.ActivityManager.RunningTaskInfo
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.PointF
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.hardware.input.InputManager
import android.view.InputDevice
import android.view.MotionEvent
import android.view.SurfaceControl
import android.view.SurfaceControlViewHost
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.WindowlessWindowManager
import com.android.internal.annotations.VisibleForTesting
import com.android.wm.shell.pinnedlayer.phone.FloatingReleaseInertia
import com.android.wm.shell.pinnedlayer.phone.PinnedLayerController
import kotlin.math.roundToInt

/** Transparent task child that keeps mini content live while owning tap and drag input. */
class FloatingMiniInput(private val contextProvider: () -> Context?,
    private val controller: PinnedLayerController,
    private val pilferPointers: (View) -> Unit = { view ->
        view.viewRootImpl?.inputToken?.let { token ->
            view.context.getSystemService(InputManager::class.java).pilferPointers(token)
        }
    }) : AutoCloseable {
    private var host: SurfaceControlViewHost? = null
    private var surface: SurfaceControl? = null
    private var parent: SurfaceControl? = null
    private var task: RunningTaskInfo? = null
    private var start = Rect()
    private var moved = Rect()
    private var downX = 0f
    private var downY = 0f
    private var velocityTracker: VelocityTracker? = null
    private var dragging = false
    private var blockedGesture = false
    private var secondFinger = false
    /** The gesture began while the mini slid out: it can tap, but not move the mini. */
    private var tapOnly = false
    /** Uptime until which a restored window stays covered against a second tap. */
    private var shieldUntil = 0L
    private val shieldExpiry = Runnable {
        val current = task
        if (current != null && !controller.isMini(current)) close()
    }
    private var touchGesture = false
    private val stashFeedback = FloatingTargetFeedback()
    private val pinch = FloatingHandlePinch(false)
    private var pinching = false
    private var dismissTarget: FloatingDismissTarget? = null

    fun cancelTargetFeedback() {
        dismissTarget?.cancel()
        stashFeedback.reset()
        touchGesture = false
    }
    private val handler = Handler(Looper.myLooper() ?: Looper.getMainLooper())
    private var inputDispatchDepth = 0
    private var gestureActive = false
    private var hostWidth = 0
    private var hostHeight = 0
    private var hostParams: WindowManager.LayoutParams? = null

    fun update(info: RunningTaskInfo, taskSurface: SurfaceControl,
        transaction: SurfaceControl.Transaction? = null) {
        if (!info.isFloatingWindow || !controller.isMini(info)) {
            // The surface already covers the whole task; keep it there while the shield lasts.
            if (!info.isFloatingWindow || parent != taskSurface ||
                SystemClock.uptimeMillis() >= shieldUntil) close()
            return
        }
        task = info
        val context = contextProvider() ?: return
        val display = context.display ?: return
        val bounds = info.presentationBounds
        if (bounds.isEmpty) return
        if (parent != taskSurface) close()
        task = info
        if (host == null) {
            val leash = SurfaceControl.Builder().setContainerLayer().setParent(taskSurface)
                .setName("Floating mini input ${info.taskId}")
                .setCallsite("FloatingMiniInput.update").build()
            surface = leash
            parent = taskSurface
            val manager = WindowlessWindowManager(info.configuration, leash, null)
            val root = createInputView(context, info)
            host = SurfaceControlViewHost(context, display, manager, "FloatingMiniInput").apply {
                setView(root, inputLayoutParams(bounds.width(), bounds.height()))
            }
        } else if (hostWidth != bounds.width() || hostHeight != bounds.height()) {
            host?.let { relayoutInputHost(it, bounds.width(), bounds.height()) }
        }
        hostWidth = bounds.width()
        hostHeight = bounds.height()
        val t = transaction ?: SurfaceControl.Transaction()
        try {
            val inverse = 1f / info.floatingWindowScale
            t.setMatrix(surface!!, inverse, 0f, 0f, inverse)
                .setPosition(surface!!, 0f, 0f).setLayer(surface!!, Int.MAX_VALUE).show(surface!!)
            if (transaction == null) t.apply()
        } finally {
            if (transaction == null) t.close()
        }
    }

    private fun inputLayoutParams(width: Int, height: Int): WindowManager.LayoutParams {
        val params = hostParams ?: WindowManager.LayoutParams(width, height,
            WindowManager.LayoutParams.TYPE_APPLICATION,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED, PixelFormat.TRANSLUCENT).apply {
                setTrustedOverlay()
                setFitInsetsTypes(0)
                setTitle("Floating mini input ${task?.taskId}")
                hostParams = this
            }
        params.width = width
        params.height = height
        return params
    }

    @VisibleForTesting
    fun relayoutInputHost(viewHost: SurfaceControlViewHost, width: Int, height: Int) {
        // The size-only overload creates focusable parameters.
        viewHost.relayout(inputLayoutParams(width, height))
    }

    @VisibleForTesting
    fun createInputView(context: Context, info: RunningTaskInfo): View {
        task = info
        return object : View(context) {
            override fun dispatchTouchEvent(event: MotionEvent): Boolean {
                inputDispatchDepth++
                return try { super.dispatchTouchEvent(event) }
                finally { inputDispatchDepth-- }
            }
        }.apply {
                setBackgroundColor(Color.TRANSPARENT)
                isClickable = true
                isFocusable = false
                addOnLayoutChangeListener { view, _, _, _, _, _, _, _, _ ->
                    view.systemGestureExclusionRects = listOf(Rect(0, 0, view.width, view.height))
                }
                contentDescription = context.getString(com.android.wm.shell.R.string.floating_window_restore,
                    info.taskDescription?.label ?: info.baseActivity?.packageName.orEmpty())
                setOnClickListener { task?.let(controller::restoreMini) }
                setOnTouchListener { v, event ->
                    val current = task ?: return@setOnTouchListener false
                    if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                        v.requestUnbufferedDispatch(event)
                        // Windowless hosts do not forward gesture exclusions to WM.
                        pilferPointers(v)
                        cancelTargetFeedback()
                        touchGesture = event.isFromSource(android.view.InputDevice.SOURCE_TOUCHSCREEN) &&
                            event.getToolType(0) == MotionEvent.TOOL_TYPE_FINGER
                        val unstashing = controller.isMiniUnstashing(current)
                        blockedGesture = event.eventTime < shieldUntil ||
                            !unstashing && controller.isMiniAnimating(current)
                        tapOnly = unstashing && !blockedGesture
                        secondFinger = false
                    }
                    if (blockedGesture) {
                        if (event.actionMasked == MotionEvent.ACTION_UP ||
                            event.actionMasked == MotionEvent.ACTION_CANCEL) blockedGesture = false
                        return@setOnTouchListener true
                    }
                    if (tapOnly) {
                        onUnstashingTouch(context, current, event)
                        return@setOnTouchListener true
                    }
                    val pointers = if (event.isFromSource(android.view.InputDevice.SOURCE_TOUCHSCREEN)) {
                        (0 until event.pointerCount).map { i ->
                            FloatingHandlePinch.Pointer(event.getPointerId(i), event.getRawX(i),
                                event.getRawY(i), if (event.getToolType(i) == MotionEvent.TOOL_TYPE_FINGER &&
                                    event.getX(i) >= 0 && event.getX(i) < v.width &&
                                    event.getY(i) >= 0 && event.getY(i) < v.height) 1 else 0)
                        }
                    } else emptyList()
                    val change = pinch.onEvent(event.actionMasked,
                        event.getPointerId(event.actionIndex), pointers)
                    if (change != null) {
                        when (change.kind) {
                            FloatingHandlePinch.Kind.START -> {
                                cancelTargetFeedback()
                                gestureActive = false
                                dragging = false
                                recycleVelocity()
                                controller.endMiniTap(current)
                                pinching = controller.beginMiniPinch(current, change.span, change.x, change.y)
                            }
                            FloatingHandlePinch.Kind.MOVE -> if (pinching) {
                                controller.moveMiniPinch(current, change.span, change.x, change.y, change.angle)
                            }
                            FloatingHandlePinch.Kind.FINISH -> if (pinching) {
                                pinching = false
                                controller.moveMiniPinch(current, change.span, change.x, change.y, change.angle)
                                controller.endMiniPinch(current, false)
                            }
                            FloatingHandlePinch.Kind.CANCEL -> if (pinching) {
                                pinching = false
                                controller.endMiniPinch(current, true)
                            }
                            FloatingHandlePinch.Kind.CONSUME -> Unit
                        }
                        return@setOnTouchListener true
                    }
                    when (event.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            velocityTracker?.recycle()
                            velocityTracker = VelocityTracker.obtain()
                            trackVelocity(event)
                            gestureActive = true
                            start = controller.beginMiniDrag(current)
                            stashFeedback.update(controller.getMiniStashTarget(current, start).takeUnless {
                                it == com.android.wm.shell.pinnedlayer.phone.FloatingMiniState.Edge.NONE
                            }, false) {}
                            moved.set(start)
                            downX = event.rawX
                            downY = event.rawY
                            dragging = false
                            this@FloatingMiniInput.parent?.let { leash ->
                                val target = dismissTarget ?: FloatingDismissTarget(context).also {
                                    dismissTarget = it
                                }
                                target.begin(event, start, leash, { bounds ->
                                    moved.set(bounds)
                                    controller.moveMini(current, moved)
                                }, {
                                    gestureActive = false
                                    dragging = false
                                    recycleVelocity()
                                    controller.dismissMini(current)
                                })
                            }
                        }
                        MotionEvent.ACTION_POINTER_DOWN -> secondFinger = true
                        MotionEvent.ACTION_MOVE -> {
                            if (!gestureActive) return@setOnTouchListener true
                            trackVelocity(event)
                            val dx = event.rawX - downX
                            val dy = event.rawY - downY
                            if (dragging || !isWithinSlop(context, event)) {
                                dragging = true
                                if (dismissTarget?.onMotionEvent(event, moved) == true) {
                                    stashFeedback.reset()
                                    return@setOnTouchListener true
                                }
                                moved.set(start)
                                moved.offset(dx.roundToInt(), dy.roundToInt())
                                val edge = controller.getMiniStashTarget(current, moved)
                                stashFeedback.update(edge.takeUnless {
                                    it == com.android.wm.shell.pinnedlayer.phone.FloatingMiniState.Edge.NONE
                                }, touchGesture) {
                                    if (v.isAttachedToWindow) v.performHapticFeedback(
                                        android.view.HapticFeedbackConstants.SEGMENT_TICK)
                                }
                                controller.moveMini(current, moved)
                            }
                        }
                        MotionEvent.ACTION_UP -> {
                            stashFeedback.reset()
                            touchGesture = false
                            if (!gestureActive) return@setOnTouchListener true
                            if (dragging && dismissTarget?.onMotionEvent(event, moved) == true) {
                                recycleVelocity()
                                dragging = false
                                return@setOnTouchListener true
                            }
                            dismissTarget?.cancel()
                            trackVelocity(event)
                            val velocity = releaseVelocity(context, event)
                            // Finish input ownership before docking can synchronously relayout.
                            gestureActive = false
                            val wasDragging = dragging
                            dragging = false
                            if (wasDragging) {
                                controller.endMiniDrag(current, start, moved, velocity.x, velocity.y)
                            } else {
                                controller.endMiniTap(current)
                                if (isTap(context, event)) restoreOnTap(current, event.eventTime)
                            }
                        }
                        MotionEvent.ACTION_CANCEL -> {
                            cancelTargetFeedback()
                            if (!gestureActive) return@setOnTouchListener true
                            gestureActive = false
                            dragging = false
                            recycleVelocity()
                            controller.endMiniDrag(current, start, start)
                        }
                    }
                    true
                }
            }
    }

    private fun isWithinSlop(context: Context, event: MotionEvent): Boolean {
        val dx = event.rawX - downX
        val dy = event.rawY - downY
        val slop = ViewConfiguration.get(context).scaledTouchSlop
        return dx * dx + dy * dy <= slop * slop
    }

    /** Whether an UP ends a tap. */
    private fun isTap(context: Context, event: MotionEvent): Boolean = !secondFinger &&
        event.eventTime - event.downTime < ViewConfiguration.getLongPressTimeout() &&
        isWithinSlop(context, event)

    private fun onUnstashingTouch(context: Context, current: RunningTaskInfo, event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.rawX
                downY = event.rawY
            }
            MotionEvent.ACTION_POINTER_DOWN -> secondFinger = true
            MotionEvent.ACTION_MOVE -> if (!isWithinSlop(context, event)) {
                tapOnly = false
                blockedGesture = true
            }
            MotionEvent.ACTION_UP -> {
                tapOnly = false
                if (!isTap(context, event)) return
                if (controller.isMiniUnstashing(current)) {
                    controller.restoreMiniAfterUnstash(current)
                } else if (!controller.isMiniAnimating(current)) {
                    restoreOnTap(current, event.eventTime)
                }
            }
            MotionEvent.ACTION_CANCEL -> tapOnly = false
        }
    }

    private fun restoreOnTap(current: RunningTaskInfo, time: Long) {
        // A stashed mini only slides out, so the next tap is meant for it.
        if (!controller.isMiniStashed(current)) {
            val timeout = ViewConfiguration.getDoubleTapTimeout()
            shieldUntil = time + timeout
            handler.removeCallbacks(shieldExpiry)
            handler.postDelayed(shieldExpiry, timeout.toLong())
        }
        // Set the shield first: the restore can relayout synchronously.
        controller.restoreMini(current)
    }

    private fun trackVelocity(event: MotionEvent) {
        val tracker = velocityTracker ?: return
        val raw = MotionEvent.obtain(event)
        raw.offsetLocation(event.rawX - event.x, event.rawY - event.y)
        tracker.addMovement(raw)
        raw.recycle()
    }

    private fun recycleVelocity() {
        velocityTracker?.recycle()
        velocityTracker = null
    }

    /** Release velocity in screen px/s; zero for a mouse or when nothing was tracked. */
    private fun releaseVelocity(context: Context, event: MotionEvent): PointF {
        val velocity = PointF()
        velocityTracker?.takeUnless { event.isFromSource(InputDevice.SOURCE_MOUSE) }?.let {
            val pointerId = event.getPointerId(0)
            FloatingReleaseInertia.velocityOf(it, pointerId,
                ViewConfiguration.get(context).scaledMaximumFlingVelocity.toFloat(), velocity)
        }
        recycleVelocity()
        return velocity
    }

    override fun close() {
        cancelTargetFeedback()
        pinch.cancel()
        if (pinching) {
            pinching = false
            task?.let { controller.endMiniPinch(it, true) }
        }
        dismissTarget?.close()
        dismissTarget = null
        recycleVelocity()
        dragging = false
        val oldHost = host
        val oldSurface = surface
        val oldTask = task
        host = null
        surface = null
        parent = null
        task = null
        hostWidth = 0
        hostHeight = 0
        hostParams = null
        blockedGesture = false
        tapOnly = false
        shieldUntil = 0L
        handler.removeCallbacks(shieldExpiry)
        if (gestureActive) {
            gestureActive = false
            oldTask?.let(controller::endMiniTap)
        }
        val release = Runnable {
            oldHost?.release()
            oldSurface?.let {
                if (it.isValid) SurfaceControl.Transaction().use { t -> t.remove(it).apply() }
                it.release()
            }
        }
        // Finish the input callback before disposing its receiver and rendering surface.
        if (inputDispatchDepth != 0) handler.post(release) else release.run()
    }
}
