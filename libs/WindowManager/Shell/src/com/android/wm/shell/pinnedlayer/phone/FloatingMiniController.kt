// SPDX-License-Identifier: Apache-2.0
package com.android.wm.shell.pinnedlayer.phone

import android.animation.AnimationHandler
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.TimeInterpolator
import android.animation.ValueAnimator
import android.app.TaskInfo
import android.graphics.Point
import android.graphics.Rect
import android.view.Choreographer
import android.view.SurfaceControl
import android.window.TransitionInfo
import android.window.WindowContainerTransaction
import com.android.internal.graphics.SfVsyncFrameCallbackProvider
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.common.DisplayLayout
import com.android.wm.shell.common.SurfaceFrameRate
import com.android.wm.shell.shared.animation.Interpolators
import com.android.wm.shell.windowdecor.FloatingPinchRotation
import kotlin.math.min
import kotlin.math.roundToInt

/** Live mini presentation and stash interaction without hiding or relaunching the task. */
class FloatingMiniController(
    private val organizer: ShellTaskOrganizer,
    private val displays: DisplayController,
    private val state: FloatingMiniState,
    private val choreographerProvider: () -> Choreographer = { Choreographer.getSfInstance() },
    private val transactions: () -> SurfaceControl.Transaction = { SurfaceControl.Transaction() },
    private val animators: () -> ValueAnimator = {
        ValueAnimator.ofFloat(0f, 1f).apply {
            setAnimationHandler(AnimationHandler().apply { setProvider(SfVsyncFrameCallbackProvider()) })
        }
    },
    private val changed: (TaskInfo) -> Unit,
) {
    private inner class Pinch(val task: TaskInfo, val span: Float, val x: Float, val y: Float,
        val stable: Rect, val reference: Rect, val logical: Rect, val minimumScale: Float,
        val minimumVisibleSize: Int, val minWidth: Int, val minHeight: Int, val touchSlop: Int) {
        val origin = Rect(state.get(task.userId, task.taskId)!!.bounds)
        val originScale = state.get(task.userId, task.taskId)!!.scale
        val frame = Frame(task).apply { bounds.set(origin) }
        val result = FloatingWindowGeometry.ScaledResize(Rect(reference), Rect(logical), 1f, false)
        val animator = animators()
        var expanded = false
        var progress = 0f
        var ending = false
    }
    private val pinches = mutableMapOf<FloatingMiniState.Key, Pinch>()
    private val pendingResize = mutableMapOf<FloatingMiniState.Key, Pair<Int, Int>>()
    private class Operation(val animator: ValueAnimator, val task: TaskInfo,
        val target: Rect, val scale: Float, val logical: Rect?, val radius: Float,
        val finish: () -> Unit) {
        var unstash = false
        var restoreQueued = false
    }
    private val animations = mutableMapOf<FloatingMiniState.Key, Operation>()
    private val leashes = mutableMapOf<Int, SurfaceControl>()
    private val dragFrames = mutableMapOf<FloatingMiniState.Key, Frame>()
    private val frames = mutableMapOf<FloatingMiniState.Key, Frame>()
    // Drags a display change ended; their release still carries the old geometry.
    private val interrupted = mutableSetOf<FloatingMiniState.Key>()
    private var frameScheduled = false
    // Looked up per use: this is created on another thread than the one that draws.
    private val choreographer: Choreographer get() = choreographerProvider()
    private val dragCallback = Choreographer.FrameCallback {
        frameScheduled = false
        dragFrames.values.forEach { frame ->
            if (frame.pending) { frame.pending = false; frame.draw() }
        }
    }

    init {
        organizer.initialTasks.forEach { leashes[it.first.taskId] = it.second }
        organizer.addTaskAppearedListener(object : ShellTaskOrganizer.TaskAppearedListener {
            override fun onTaskAppeared(taskInfo: android.app.ActivityManager.RunningTaskInfo,
                leash: SurfaceControl) {
                if (leashes[taskInfo.taskId] !== leash) {
                    cancel(taskInfo, false)
                    clearDrag(taskInfo)
                }
                leashes[taskInfo.taskId] = leash
            }
        })
        organizer.addTaskVanishedListener(object : ShellTaskOrganizer.TaskVanishedListener {
            override fun onTaskVanished(taskInfo: android.app.ActivityManager.RunningTaskInfo) {
                leashes.remove(taskInfo.taskId)
                cancel(taskInfo, false)
                clearDrag(taskInfo)
            }
        })
    }

    private fun key(task: TaskInfo) = FloatingMiniState.Key(task.userId, task.taskId)

    private inner class Frame(task: TaskInfo) : AutoCloseable {
        val bounds = Rect()
        var pending = false
        private val taskId = task.taskId
        private val owner = key(task)
        private val leash = leashes[taskId]
        private val width = task.configuration.windowConfiguration.bounds.width()
        private val height = task.configuration.windowConfiguration.bounds.height()
        val radius = displays.getDisplayContext(task.displayId)?.resources?.getDimension(
            com.android.wm.shell.shared.R.dimen.desktop_windowing_freeform_rounded_corner_radius) ?: 0f
        private val transaction = run {
            frames[owner]?.close()
            transactions()
        }
        private var closed = false
        val active: Boolean get() = !closed && frames[owner] === this &&
            leashes[taskId] === leash && leash?.isValid == true
        val rotation = FloatingPinchRotation {
            if (active) {
                pending = true
                if (!frameScheduled) {
                    frameScheduled = true
                    choreographer.postFrameCallback(dragCallback)
                }
            } else close()
        }

        init { frames[owner] = this }

        fun draw() {
            if (closed) return
            if (!active) {
                close()
                return
            }
            val surface = leash ?: return
            if (width <= 0 || height <= 0 || bounds.isEmpty) return
            val sx = bounds.width().toFloat() / width
            val sy = bounds.height().toFloat() / height
            FloatingPinchRotation.apply(transaction, surface, bounds, sx, sy, rotation.angle)
            transaction.setWindowCrop(surface, width, height)
                .setCornerRadius(surface, radius / min(sx, sy))
                .setFrameTimeline(choreographer.vsyncId).apply()
        }

        override fun close() {
            if (closed) return
            closed = true
            pending = false
            rotation.cancel()
            if (frames[owner] === this) frames.remove(owner)
            transaction.close()
        }
    }

    private fun clearDrag(task: TaskInfo) {
        dragFrames.remove(key(task))?.let {
            it.close()
            SurfaceFrameRate.setInteracting(it, false)
        }
        if (frameScheduled && dragFrames.values.none { it.pending }) {
            choreographer.removeFrameCallback(dragCallback)
            frameScheduled = false
        }
    }

    fun recover(task: TaskInfo, entry: FloatingMiniState.Entry) {
        organizer.applyTransaction(WindowContainerTransaction().setDragResizing(task.token, false)
            .setFloatingWindowPresentation(task.token, Point(entry.bounds.left, entry.bounds.top), entry.scale))
        changed(updatedTask(task, entry.bounds, entry.scale, null))
    }

    private companion object {
        const val INERTIA_MIN_MS = 200L
        const val INERTIA_MAX_MS = 400L
    }

    private fun density(task: TaskInfo) = displays.getDisplayContext(task.displayId)
        ?.resources?.displayMetrics?.density ?: 1f

    /** Distance from a stable corner within which a dragged window or mini takes that corner. */
    private fun cornerThreshold(task: TaskInfo) = displays.getDisplayContext(task.displayId)
        ?.resources?.getDimensionPixelSize(com.android.wm.shell.R.dimen.handle_zone_mini_edge)
        ?: (28 * density(task)).toInt()
    private fun stable(task: TaskInfo) = Rect().also {
        displays.getDisplayLayout(task.displayId)?.getStableBounds(it)
    }
    private fun minimum(task: TaskInfo, stable: Rect): Float {
        val layout = displays.getDisplayLayout(task.displayId) ?: return task.floatingWindowScale
        return min(task.floatingWindowScale, FloatingMiniState.scale(
            task.configuration.windowConfiguration.bounds, stable,
            min(layout.width(), layout.height()), (8 * density(task)).toInt()))
    }

    data class DragTarget(val bounds: Rect, val scale: Float, val radius: Float,
        val corner: FloatingMiniState.Corner? = null)

    fun getStashTarget(task: TaskInfo, bounds: Rect): FloatingMiniState.Edge {
        if (state.get(task.userId, task.taskId) == null) return FloatingMiniState.Edge.NONE
        val stable = stable(task)
        return if (stable.isEmpty) FloatingMiniState.Edge.NONE else
            FloatingMiniState.stashEdge(bounds, stable)
    }

    private fun occupiedMiniBounds(task: TaskInfo): List<Rect> =
        organizer.getRunningTasks(task.displayId).mapNotNull { other ->
            if ((other.taskId == task.taskId && other.userId == task.userId) ||
                other.displayId != task.displayId || !other.isFloatingWindow || !other.isVisible) null
            else state.get(other.userId, other.taskId)?.takeIf {
                it.edge == FloatingMiniState.Edge.NONE
            }?.bounds?.let(::Rect)
        }

    private fun avoidMiniOverlap(task: TaskInfo, bounds: Rect, stable: Rect, margin: Int): Rect {
        val occupied = occupiedMiniBounds(task)
        val spaced = Rect(bounds).apply { inset(-margin, -margin) }
        if (occupied.none { Rect.intersects(spaced, it) }) return bounds
        return FloatingMiniState.tidyBounds(bounds, bounds, stable, margin, occupied,
            nearest = true) ?: bounds
    }

    fun getDragTarget(task: TaskInfo, start: Rect, end: Rect): DragTarget? =
        getDragTarget(task, start, end, false)

    /** One decision for preview and release: an expanded window follows its held handle. */
    private fun getDragTarget(task: TaskInfo, start: Rect, end: Rect,
        allowUnmoved: Boolean): DragTarget? {
        if (!task.isFloatingWindow || (!allowUnmoved && start == end) ||
            task.taskId !in leashes) return null
        val entry = state.get(task.userId, task.taskId)
        if (entry != null && (entry.edge != FloatingMiniState.Edge.NONE ||
            getStashTarget(task, end) != FloatingMiniState.Edge.NONE)) return null
        val stable = stable(task)
        if (stable.isEmpty) return null
        val margin = (8 * density(task)).toInt()
        val threshold = cornerThreshold(task)
        val scale = entry?.scale ?: minimum(task, stable)
        val sized = if (entry == null) FloatingMiniState.sized(
            task.configuration.windowConfiguration.bounds, scale, end.left, end.top) else Rect(end)
        val corner = (if (entry == null) FloatingMiniState.handleCorner(start, end, sized, stable,
            margin, threshold) else FloatingMiniState.corner(end, stable, threshold)) ?: return null
        val fallback = FloatingMiniState.snap(sized, stable, corner, margin)
        val occupied = occupiedMiniBounds(task)
        val bounds = FloatingMiniState.tidyBounds(fallback, sized, stable, margin, occupied,
            nearest = true) ?: fallback
        val radius = displays.getDisplayContext(task.displayId)?.resources?.getDimension(
            com.android.wm.shell.shared.R.dimen.desktop_windowing_freeform_rounded_corner_radius) ?: 0f
        return DragTarget(bounds, scale, radius, corner)
    }

    /** Mini destination at [corner] for a window shown at [visible] with [scale]. */
    fun getEntryTarget(task: TaskInfo, visible: Rect, scale: Float,
        corner: FloatingMiniState.Corner): DragTarget? {
        val stable = stable(task)
        if (stable.isEmpty || visible.isEmpty || scale <= 0f) return null
        return entryTarget(task, FloatingWindowGeometry.logicalBounds(visible, stable, scale),
            scale, corner, stable)
    }

    private fun entryTarget(task: TaskInfo, logical: Rect, scale: Float,
        corner: FloatingMiniState.Corner, stable: Rect): DragTarget? {
        val layout = displays.getDisplayLayout(task.displayId) ?: return null
        if (logical.isEmpty) return null
        val margin = (8 * density(task)).toInt()
        val miniScale = min(scale, FloatingMiniState.scale(logical, stable,
            min(layout.width(), layout.height()), margin))
        val sized = FloatingMiniState.sized(logical, miniScale, 0, 0)
        val fallback = FloatingMiniState.snap(sized, stable, corner, margin)
        val bounds = FloatingMiniState.tidyBounds(fallback, sized, stable, margin,
            occupiedMiniBounds(task), nearest = true) ?: fallback
        val radius = displays.getDisplayContext(task.displayId)?.resources?.getDimension(
            com.android.wm.shell.shared.R.dimen.desktop_windowing_freeform_rounded_corner_radius) ?: 0f
        return DragTarget(bounds, miniScale, radius, corner)
    }

    /** The target a caption release at [end] takes; it is the same decision the preview shows. */
    private fun captionDropTarget(task: TaskInfo, start: Rect, end: Rect,
        captionTravel: android.graphics.PointF?): DragTarget? =
        getDragTarget(task, start, end, captionTravel != null)

    /** Whether releasing an expanded window's caption here would turn it into a mini window. */
    fun acceptsCaptionDrop(task: TaskInfo, start: Rect, end: Rect,
        captionTravel: android.graphics.PointF?): Boolean {
        if (task.taskId !in leashes || state.get(task.userId, task.taskId) != null) return false
        return !stable(task).isEmpty && captionDropTarget(task, start, end, captionTravel) != null
    }

    @JvmOverloads
    fun onDragEnded(task: TaskInfo, start: Rect, end: Rect,
        captionTravel: android.graphics.PointF? = null, velocityX: Float = 0f,
        velocityY: Float = 0f): Boolean {
        clearDrag(task)
        if (interrupted.remove(key(task))) return true
        if (task.taskId !in leashes) return false
        val stable = stable(task)
        if (stable.isEmpty) return false
        val entry = state.get(task.userId, task.taskId)
        val margin = (8 * density(task)).toInt()
        val corner = FloatingMiniState.corner(end, stable, cornerThreshold(task))
        if (entry == null) {
            val target = captionDropTarget(task, start, end, captionTravel) ?: return false
            val restore = FloatingWindowGeometry.movedBaseBounds(
                task.floatingWindowRestoreBounds, start, end) ?: task.floatingWindowRestoreBounds
            enter(task, FloatingMiniState.clamp(restore, stable),
                task.configuration.windowConfiguration.bounds, task.floatingWindowScale,
                end, task.floatingWindowScale, target.bounds, target.scale)
        } else {
            // A fast release that is neither an edge stash nor a corner drop keeps drifting inside
            // the area the release clamp uses; stash, overlap and clamp then run on that position.
            val projected = projectRelease(task, entry.edge, end, stable, margin, corner,
                velocityX, velocityY)
            val landed = projected ?: end
            val landedCorner = if (projected == null) corner else FloatingMiniState.corner(
                landed, stable, cornerThreshold(task))
            val crossed = FloatingMiniState.stashEdge(landed, stable)
            val edge = if (crossed != FloatingMiniState.Edge.NONE) crossed else
                if (FloatingMiniState.canUnstash(landed, stable, entry.edge))
                    FloatingMiniState.Edge.NONE else entry.edge
            val target = if (edge == FloatingMiniState.Edge.NONE)
                getDragTarget(task, start, landed) else null
            entry.edge = edge
            val desired = if (edge != FloatingMiniState.Edge.NONE)
                FloatingMiniState.stash(landed, stable, edge, (28 * density(task)).toInt()) else
                target?.bounds ?: landedCorner?.let { FloatingMiniState.snap(landed, stable, it, margin) }
                    ?: FloatingMiniState.clamp(landed, stable, margin)
            val destination = if (edge == FloatingMiniState.Edge.NONE)
                avoidMiniOverlap(task, desired, stable, margin) else desired
            if (target != null) entry.bounds.set(destination)
            if (projected != null && edge == FloatingMiniState.Edge.NONE && target == null) {
                val travel = Math.hypot((destination.left - end.left).toDouble(),
                    (destination.top - end.top).toDouble()) / density(task)
                animate(task, end, entry.scale, destination, entry.scale,
                    duration = (INERTIA_MIN_MS + travel).toLong().coerceIn(INERTIA_MIN_MS, INERTIA_MAX_MS),
                    interpolator = Interpolators.LINEAR_OUT_SLOW_IN)
            } else {
                animate(task, end, entry.scale, destination, entry.scale)
            }
            changed(task)
        }
        return true
    }

    /**
     * Where a fast release of an unstashed mini window drifts to, or null when the release is slow,
     * already an edge stash or corner drop, or the window is stashed. The top-left moves within the
     * clamp area of the release; the window never leaves the margin inside the stable area.
     */
    private fun projectRelease(task: TaskInfo, edge: FloatingMiniState.Edge, end: Rect,
        stable: Rect, margin: Int, corner: FloatingMiniState.Corner?, velocityX: Float,
        velocityY: Float): Rect? {
        if (!FloatingReleaseInertia.isFast(velocityX, velocityY,
                FloatingReleaseInertia.minVelocityPx(density(task)))) return null
        if (corner != null || FloatingMiniState.stashEdge(end, stable) != FloatingMiniState.Edge.NONE ||
            !FloatingMiniState.canUnstash(end, stable, edge)) return null
        val minLeft = stable.left + margin
        val minTop = stable.top + margin
        val maxLeft = maxOf(minLeft, stable.right - margin - end.width())
        val maxTop = maxOf(minTop, stable.bottom - margin - end.height())
        return Rect(end).apply {
            offsetTo(FloatingReleaseInertia.estimateEnd(end.left.toFloat(), velocityX,
                minLeft.toFloat(), maxLeft.toFloat()).roundToInt(),
                FloatingReleaseInertia.estimateEnd(end.top.toFloat(), velocityY,
                    minTop.toFloat(), maxTop.toFloat()).roundToInt())
        }
    }

    fun tidy(tasks: List<TaskInfo>) {
        val visible = tasks.filter { it.isFloatingWindow && it.isVisible }
        val occupied = visible.mapNotNull { state.get(it.userId, it.taskId)?.bounds?.let(::Rect) }
            .toMutableList()
        visible.filter { state.get(it.userId, it.taskId) == null }.forEach { task ->
            val stable = stable(task)
            if (stable.isEmpty) return@forEach
            val logical = task.configuration.windowConfiguration.bounds
            val from = task.presentationBounds
            val margin = (8 * density(task)).toInt()
            var scale = minimum(task, stable)
            var target: Rect? = null
            // Fit crowded edges without moving minis that are already placed.
            while (target == null && scale >= .001f) {
                target = FloatingMiniState.tidyBounds(from,
                    FloatingMiniState.sized(logical, scale, 0, 0), stable, margin, occupied)
                if (target == null) scale *= .9f
            }
            val destination = target ?: return@forEach
            occupied += destination
            enter(task, task.floatingWindowRestoreBounds, logical, task.floatingWindowScale,
                from, task.floatingWindowScale, destination, scale)
        }
    }

    /** Turns an expanded floating window into a mini window at [corner]. */
    fun enterAtCorner(task: TaskInfo, corner: FloatingMiniState.Corner): Boolean {
        if (!task.isFloatingWindow || task.taskId !in leashes ||
            state.get(task.userId, task.taskId) != null) return false
        val stable = stable(task)
        if (stable.isEmpty) return false
        val logical = task.configuration.windowConfiguration.bounds
        val target = entryTarget(task, logical, minimum(task, stable), corner, stable) ?: return false
        enter(task, task.floatingWindowRestoreBounds, logical, task.floatingWindowScale,
            task.presentationBounds, task.floatingWindowScale, target.bounds, target.scale)
        return true
    }

    private fun enter(task: TaskInfo, restore: Rect, logical: Rect, restoreScale: Float,
        from: Rect, fromScale: Float, to: Rect, scale: Float) {
        state.enter(task.userId, task.taskId,
            FloatingMiniState.Restore(restore, logical, restoreScale), to, scale)
        animate(task, from, fromScale, to, scale)
        changed(task)
    }

    fun enterAfterResize(task: TaskInfo, restore: Rect, logical: Rect, restoreScale: Float,
        bounds: Rect, scale: Float) {
        state.enter(task.userId, task.taskId,
            FloatingMiniState.Restore(restore, logical, restoreScale), bounds, scale)
        val expected = Pair((bounds.width() / scale).roundToInt(),
            (bounds.height() / scale).roundToInt())
        val current = task.configuration.windowConfiguration.bounds
        if (expected != Pair(current.width(), current.height())) pendingResize[key(task)] = expected
        changed(task)
    }

    fun isStashed(task: TaskInfo): Boolean = state.get(task.userId, task.taskId)?.edge
        ?.let { it != FloatingMiniState.Edge.NONE } == true

    fun unstash(task: TaskInfo) {
        val entry = state.get(task.userId, task.taskId) ?: return
        if (!isStashed(task)) return
        val stable = stable(task)
        if (stable.isEmpty) return
        val margin = (8 * density(task)).toInt()
        val destination = avoidMiniOverlap(task,
            FloatingMiniState.clamp(entry.bounds, stable, margin), stable, margin)
        entry.edge = FloatingMiniState.Edge.NONE
        animate(task, Rect(entry.bounds), entry.scale, destination, entry.scale)
        animations[key(task)]?.unstash = true
        changed(task)
    }

    fun isUnstashing(task: TaskInfo) = animations[key(task)]?.unstash == true

    /** Restores once the running unstash ends; anything that cancels the unstash drops it. */
    fun restoreAfterUnstash(task: TaskInfo) {
        animations[key(task)]?.takeIf { it.unstash }?.restoreQueued = true
    }

    fun endTap(task: TaskInfo) {
        clearDrag(task)
        interrupted.remove(key(task))
        if (organizer.getRunningTaskInfo(task.taskId)?.isFloatingWindow == true) {
            organizer.applyTransaction(WindowContainerTransaction().setDragResizing(task.token, false))
        }
    }

    fun finishDismiss(task: TaskInfo) {
        dragFrames[key(task)]?.let { if (it.pending) { it.pending = false; it.draw() } }
        clearDrag(task)
        val entry = state.get(task.userId, task.taskId) ?: return
        val scale = min(1f, entry.bounds.width().toFloat() /
            task.configuration.windowConfiguration.bounds.width().coerceAtLeast(1))
        organizer.applyTransaction(WindowContainerTransaction().setDragResizing(task.token, false)
            .setFloatingWindowPresentation(task.token,
                Point(entry.bounds.left, entry.bounds.top), scale))
    }

    fun restore(task: TaskInfo) { restore(task, null) }

    /** Prepares an expanded restore in the caller's launch transaction. */
    fun prepareRestore(task: TaskInfo, wct: WindowContainerTransaction): Boolean = restore(task, wct)

    private fun restore(task: TaskInfo, wct: WindowContainerTransaction?): Boolean {
        if (pinches.containsKey(key(task))) cancel(task)
        val entry = state.get(task.userId, task.taskId) ?: return false
        val stable = stable(task)
        if (stable.isEmpty) return false
        val current = task.configuration.windowConfiguration.bounds
        if (current.isEmpty) return false
        val saved = entry.restore
        val shaped = if (current.width().toLong() * saved.logical.height() !=
            saved.logical.width().toLong() * current.height()) {
            FloatingWindowGeometry.aspectBounds(saved.logical, stable,
                current.width().toFloat() / current.height(), 1, 1) ?: return false
        } else saved.logical
        val logical = fitLogical(shaped, stable)
        val restore = FloatingMiniState.Restore(saved.bounds, logical, saved.scale)
        val scale = minOf(1f, restore.scale, stable.width().toFloat() / restore.logical.width(),
            stable.height().toFloat() / restore.logical.height())
        val destination = FloatingMiniState.sized(restore.logical, scale, 0, 0).apply {
            offsetTo((entry.bounds.exactCenterX() - width() / 2f).roundToInt(),
                (entry.bounds.exactCenterY() - height() / 2f).roundToInt())
        }.let { FloatingMiniState.clamp(it, stable) }
        if (wct != null) {
            cancel(task)
            clearDrag(task)
            pendingResize.remove(key(task))
            state.remove(task.userId, task.taskId)
            wct.setDragResizing(task.token, false).setBounds(task.token, restore.logical)
                .setFloatingWindowPresentation(task.token, Point(destination.left, destination.top), scale)
                .setHidden(task.token, false).reorder(task.token, true)
            changed(updatedTask(task, destination, scale, restore.logical))
            return true
        }
        val drawingTask = if (current.width() != restore.logical.width() ||
            current.height() != restore.logical.height()) {
            val initialScale = min(1f, entry.bounds.width().toFloat() / restore.logical.width())
            entry.scale = initialScale
            organizer.applyTransaction(WindowContainerTransaction().setDragResizing(task.token, true)
                .setBounds(task.token, restore.logical)
                .setFloatingWindowPresentation(task.token,
                    Point(entry.bounds.left, entry.bounds.top), initialScale))
            android.app.ActivityManager.RunningTaskInfo(
                task as android.app.ActivityManager.RunningTaskInfo).apply {
                configuration.windowConfiguration.setBounds(restore.logical)
                floatingWindowScale = initialScale
            }
        } else task
        animate(drawingTask, Rect(entry.bounds), entry.scale, destination, scale, restore.logical) {
            state.remove(task.userId, task.taskId)
        }
        return true
    }

    fun beginDrag(task: TaskInfo): Rect {
        cancel(task)
        clearDrag(task)
        interrupted.remove(key(task))
        dragFrames[key(task)] = Frame(task).also { SurfaceFrameRate.setInteracting(it, true) }
        val entry = state.get(task.userId, task.taskId)
        val bounds = Rect(task.presentationBounds)
        entry?.bounds?.set(bounds)
        organizer.applyTransaction(WindowContainerTransaction().setDragResizing(task.token, true))
        return bounds
    }

    fun move(task: TaskInfo, bounds: Rect) {
        if (key(task) in interrupted) return
        val entry = state.get(task.userId, task.taskId) ?: return
        entry.bounds.set(bounds)
        val frame = dragFrames[key(task)] ?: return
        frame.bounds.set(bounds)
        frame.pending = true
        if (!frameScheduled) {
            frameScheduled = true
            choreographer.postFrameCallback(dragCallback)
        }
    }

    fun beginPinch(task: TaskInfo, span: Float, x: Float, y: Float): Boolean {
        val entry = state.get(task.userId, task.taskId) ?: return false
        val context = displays.getDisplayContext(task.displayId) ?: return false
        val area = stable(task)
        val layout = displays.getDisplayLayout(task.displayId) ?: return false
        val logical = Rect(task.configuration.windowConfiguration.bounds)
        if (span <= 0f || entry.bounds.isEmpty || logical.isEmpty || area.isEmpty ||
            isAnimating(task) || leashes[task.taskId]?.isValid != true) return false
        clearDrag(task)
        val scale = minOf(entry.restore.scale, area.width().toFloat() / logical.width(),
            area.height().toFloat() / logical.height())
        val reference = FloatingMiniState.sized(logical, scale, 0, 0).apply {
            val factor = width().toFloat() / entry.bounds.width()
            offsetTo((x + (entry.bounds.left - x) * factor).roundToInt(),
                (y + (entry.bounds.top - y) * factor).roundToInt())
        }
        val minimumScale = min(scale, FloatingMiniState.scale(logical, area,
            min(layout.width(), layout.height()), (8 * density(task)).toInt()))
        val defaultMin = (task.defaultMinSize.coerceAtLeast(1) * density(task)).roundToInt()
        val pinch = Pinch(task, span, x, y, area, reference, logical, minimumScale,
            (min(logical.width(), logical.height()) * minimumScale).roundToInt(),
            task.minWidth.takeIf { it > 0 } ?: defaultMin,
            task.minHeight.takeIf { it > 0 } ?: defaultMin,
            android.view.ViewConfiguration.get(context).scaledTouchSlop)
        pinches[key(task)] = pinch
        dragFrames[key(task)] = pinch.frame
        SurfaceFrameRate.setInteracting(pinch.frame, true)
        organizer.applyTransaction(WindowContainerTransaction().setDragResizing(task.token, true))
        pinch.animator.duration = 300
        pinch.animator.interpolator = Interpolators.FAST_OUT_SLOW_IN
        pinch.animator.addUpdateListener {
            pinch.progress = it.animatedValue as Float
            drawPinch(pinch)
        }
        return true
    }

    @JvmOverloads
    fun movePinch(task: TaskInfo, span: Float, x: Float, y: Float, angle: Float = 0f) {
        val pinch = pinches[key(task)] ?: return
        if (!pinch.frame.active) { cancel(task, false); return }
        if (pinch.ending) return
        pinch.frame.rotation.update(angle)
        if (!pinch.expanded && span <= pinch.span + pinch.touchSlop) return
        FloatingWindowGeometry.pinch(pinch.reference, pinch.logical, pinch.stable,
            span / pinch.span, pinch.x, pinch.y, x, y, pinch.minWidth, pinch.minHeight,
            pinch.minimumScale, pinch.minimumVisibleSize, pinch.result)
        if (!pinch.expanded) {
            pinch.expanded = true
            pinch.animator.start()
        }
        drawPinch(pinch)
    }

    private fun drawPinch(pinch: Pinch) {
        if (pinches[key(pinch.task)] !== pinch || dragFrames[key(pinch.task)] !== pinch.frame ||
            !pinch.frame.active) return
        val p = pinch.progress
        val from = pinch.origin
        val to = pinch.result.visible
        val left = (from.left + (to.left - from.left) * p).roundToInt()
        val top = (from.top + (to.top - from.top) * p).roundToInt()
        pinch.frame.bounds.set(left, top,
            left + (from.width() + (to.width() - from.width()) * p).roundToInt(),
            top + (from.height() + (to.height() - from.height()) * p).roundToInt())
        state.get(pinch.task.userId, pinch.task.taskId)?.let {
            it.bounds.set(pinch.frame.bounds)
            it.scale = pinch.frame.bounds.width().toFloat() / pinch.logical.width()
        }
        pinch.frame.pending = true
        if (!frameScheduled) {
            frameScheduled = true
            choreographer.postFrameCallback(dragCallback)
        }
    }

    fun endPinch(task: TaskInfo, cancelled: Boolean) {
        val pinch = pinches[key(task)] ?: return
        if (!pinch.frame.active) { cancel(task, false); return }
        if (pinch.ending) return
        pinch.ending = true
        pinch.animator.cancel()
        pinch.frame.rotation.reset { finishPinch(pinch, cancelled) }
    }

    private fun finishPinch(pinch: Pinch, cancelled: Boolean) {
        val task = pinch.task
        if (pinches[key(task)] !== pinch) return
        if (cancelled || !pinch.expanded) {
            cancel(task)
            return
        }
        pinches.remove(key(task))
        pinch.animator.cancel()
        val expand = !pinch.result.atMinimum
        val target = if (expand) pinch.result.visible else pinch.origin
        val scale = if (expand) pinch.result.scale else pinch.originScale
        val logical = if (expand) pinch.result.logical else null
        val from = Rect(pinch.frame.bounds)
        val fromScale = from.width().toFloat() / pinch.logical.width()
        pinch.frame.draw()
        animate(task, from, fromScale, target, scale, logical) {
            if (expand) state.remove(task.userId, task.taskId)
        }
    }

    fun isAnimating(task: TaskInfo) = animations.containsKey(key(task)) || pinches.containsKey(key(task))

    fun cancel(task: TaskInfo) { cancel(task, true) }

    private fun cancel(task: TaskInfo, restoreSurface: Boolean,
        into: WindowContainerTransaction? = null) {
        pinches.remove(key(task))?.let { pinch ->
            pinch.animator.cancel()
            pinch.frame.rotation.cancel()
            pinch.frame.bounds.set(pinch.origin)
            if (restoreSurface) pinch.frame.draw()
            state.get(task.userId, task.taskId)?.let {
                it.bounds.set(pinch.origin)
                it.scale = pinch.originScale
            }
            clearDrag(task)
            if (organizer.getRunningTaskInfo(task.taskId)?.isFloatingWindow == true) {
                val wct = into ?: WindowContainerTransaction()
                wct.setDragResizing(task.token, false)
                if (restoreSurface) wct.setFloatingWindowPresentation(task.token,
                    Point(pinch.origin.left, pinch.origin.top), pinch.originScale)
                if (into == null) organizer.applyTransaction(wct)
            }
        }
        animations.remove(key(task))?.animator?.cancel()
    }

    fun remove(task: TaskInfo) {
        val entry = state.get(task.userId, task.taskId)
        val animating = isAnimating(task)
        cancel(task)
        clearDrag(task)
        state.remove(task.userId, task.taskId)
        pendingResize.remove(key(task))
        interrupted.remove(key(task))
        if (entry != null && organizer.getRunningTaskInfo(task.taskId)?.isFloatingWindow == true) {
            val wct = WindowContainerTransaction().setDragResizing(task.token, false)
            if (animating) wct.setFloatingWindowPresentation(task.token,
                Point(entry.bounds.left, entry.bounds.top), entry.scale)
            organizer.applyTransaction(wct)
        }
    }

    fun onTransitionReady(info: TransitionInfo, startT: SurfaceControl.Transaction,
        finishT: SurfaceControl.Transaction) {
        info.changes.forEach { change ->
            change.taskInfo?.let { task ->
                if (pinches.containsKey(key(task))) cancel(task, false)
                clearDrag(task)
            }
        }
        info.changes.forEach { change ->
            val task = change.taskInfo ?: return@forEach
            val entry = state.get(task.userId, task.taskId) ?: return@forEach
            val operation = animations[key(task)]
            if (operation == null) {
                if (task.isFloatingWindow && change.mode != android.view.WindowManager.TRANSIT_CLOSE) {
                    onTaskInfoChanged(task)
                    // Handlers consume this snapshot after observers; do not let a launcher
                    // transition reinstall a stale position or scale on either transaction.
                    task.floatingWindowPosition.set(entry.bounds.left, entry.bounds.top)
                    task.positionInParent = Point(entry.bounds.left, entry.bounds.top)
                    task.floatingWindowScale = entry.scale
                    if (!change.startFloatingWindowBounds.isEmpty) {
                        change.setStartFloatingWindowBounds(entry.bounds)
                    }
                    com.android.wm.shell.transition.Transitions.applyFloatingWindowTransform(change, startT)
                    com.android.wm.shell.transition.Transitions.applyFloatingWindowTransform(change, finishT)
                }
                return@forEach
            }
            val current = Rect(entry.bounds)
            cancel(task)
            if (task.isFloatingWindow && change.mode != android.view.WindowManager.TRANSIT_CLOSE) {
                complete(operation)
                setPresentation(task, operation.target, operation.scale, operation.logical)
                if (!change.startFloatingWindowBounds.isEmpty) {
                    change.setStartFloatingWindowBounds(operation.target)
                }
                com.android.wm.shell.transition.Transitions.applyFloatingWindowTransform(change, startT)
                com.android.wm.shell.transition.Transitions.applyFloatingWindowTransform(change, finishT)
                startT.setCornerRadius(change.leash, operation.radius / operation.scale)
                finishT.setCornerRadius(change.leash, operation.radius / operation.scale)
            } else {
                operation.finish()
                pendingResize.remove(key(task))
                // Exiting tasks keep their current visual start; unpin removes mini ownership.
                if (!change.startFloatingWindowBounds.isEmpty) {
                    change.setStartFloatingWindowBounds(current)
                }
            }
        }
    }

    fun onTaskInfoChanged(task: TaskInfo) {
        if (!task.isFloatingWindow) {
            cancel(task, false)
            clearDrag(task)
            return
        }
        val entry = state.get(task.userId, task.taskId) ?: return
        if (isAnimating(task) || dragFrames.containsKey(key(task))) return
        val logical = task.configuration.windowConfiguration.bounds
        pendingResize[key(task)]?.let { expected ->
            if (!matchesResize(expected, logical, task.floatingWindowScale)) return
            pendingResize.remove(key(task))
        }
        val sameSize = kotlin.math.abs(logical.width() * entry.scale - entry.bounds.width()) <= 2 &&
            kotlin.math.abs(logical.height() * entry.scale - entry.bounds.height()) <= 2
        if (sameSize) {
            if (task.floatingWindowPosition.x != entry.bounds.left ||
                task.floatingWindowPosition.y != entry.bounds.top ||
                task.floatingWindowScale != entry.scale) {
                organizer.applyTransaction(WindowContainerTransaction()
                    .setFloatingWindowPresentation(task.token,
                        Point(entry.bounds.left, entry.bounds.top), entry.scale))
            }
            return
        }
        val stable = stable(task)
        val layout = displays.getDisplayLayout(task.displayId) ?: return
        if (stable.isEmpty) return
        val margin = (8 * density(task)).toInt()
        val corner = FloatingMiniState.corner(entry.bounds, stable, cornerThreshold(task))
        val scale = min(entry.restore.scale, FloatingMiniState.scale(logical, stable,
            min(layout.width(), layout.height()), margin))
        val sized = FloatingMiniState.sized(logical, scale, entry.bounds.left, entry.bounds.top)
        val bounds = if (entry.edge != FloatingMiniState.Edge.NONE)
            FloatingMiniState.stash(sized, stable, entry.edge, (28 * density(task)).toInt()) else
            corner?.let { FloatingMiniState.snap(sized, stable, it, margin) }
                ?: FloatingMiniState.clamp(sized, stable, margin)
        entry.bounds.set(bounds)
        entry.scale = scale
        organizer.applyTransaction(WindowContainerTransaction()
            .setFloatingWindowPresentation(task.token, Point(bounds.left, bounds.top), scale))
    }

    /** Visible pixel rounding can map to adjacent logical pixels at mini scale. */
    private fun matchesResize(expected: Pair<Int, Int>, logical: Rect, scale: Float): Boolean =
        kotlin.math.abs(expected.first - logical.width()) * scale <= 1f &&
            kotlin.math.abs(expected.second - logical.height()) * scale <= 1f

    fun onTransitionFinished(aborted: Boolean) {
        pendingResize.toMap().forEach { (key, expected) ->
            val task = organizer.getRunningTaskInfo(key.taskId) ?: return@forEach
            val logical = task.configuration.windowConfiguration.bounds
            if (aborted || matchesResize(expected, logical, task.floatingWindowScale)) {
                pendingResize.remove(key)
                onTaskInfoChanged(task)
            }
        }
    }

    /** Ends whatever still moves [task] before the display geometry under it changes. */
    private fun settle(task: TaskInfo, wct: WindowContainerTransaction) {
        val dragging = !pinches.containsKey(key(task)) && dragFrames.containsKey(key(task))
        if (pinches.containsKey(key(task))) cancel(task, true, wct)
        animations[key(task)]?.let { operation ->
            cancel(task, true, wct)
            complete(operation, wct)
            setPresentation(task, operation.target, operation.scale, operation.logical)
        }
        if (dragging) {
            clearDrag(task)
            interrupted += key(task)
            wct.setDragResizing(task.token, false)
        }
    }

    private fun fitLogical(logical: Rect, stable: Rect): Rect =
        if (logical.width() <= stable.width() && logical.height() <= stable.height()) logical
        else FloatingWindowGeometry.inside(logical, stable)

    /**
     * Moves [entry] and its restore geometry from [oldStable] to [stable], keeping the corner or
     * stash edge. Returns the task's new logical bounds, or null when they still fit.
     */
    private fun place(task: TaskInfo, entry: FloatingMiniState.Entry, oldStable: Rect,
        stable: Rect, displayShortSide: Int): Rect? {
        val current = task.configuration.windowConfiguration.bounds
        val logical = fitLogical(current, stable)
        val margin = (8 * density(task)).toInt()
        val scale = FloatingMiniState.scale(logical, stable, displayShortSide, margin)
        val corner = FloatingMiniState.corner(entry.bounds, oldStable, cornerThreshold(task))
        val refitted = FloatingMiniState.refit(entry.bounds, oldStable, stable)
        val sized = FloatingMiniState.sized(logical, scale, refitted.left, refitted.top)
        val bounds = if (entry.edge != FloatingMiniState.Edge.NONE)
            FloatingMiniState.stash(sized, stable, entry.edge, (28 * density(task)).toInt()) else
            corner?.let { FloatingMiniState.snap(sized, stable, it, margin) }
                ?: FloatingMiniState.clamp(sized, stable, margin)
        val restore = entry.restore
        val normal = FloatingWindowGeometry.presentation(
            FloatingMiniState.refit(restore.bounds, oldStable, stable), stable, restore.scale)
        entry.restore = FloatingMiniState.Restore(normal.visible,
            fitLogical(restore.logical, stable), normal.scale)
        entry.bounds.set(bounds)
        entry.scale = scale
        return logical.takeIf { it != current }
    }

    fun rotate(task: TaskInfo, from: Int, to: Int, wct: WindowContainerTransaction): Boolean {
        settle(task, wct)
        val entry = state.get(task.userId, task.taskId) ?: return false
        val context = displays.getDisplayContext(task.displayId) ?: return true
        val layout = displays.getDisplayLayout(task.displayId) ?: return true
        val old = DisplayLayout(layout).apply { rotateTo(context.resources, from) }
        val next = DisplayLayout(layout).apply { rotateTo(context.resources, to) }
        val oldStable = Rect().also(old::getStableBounds)
        val stable = Rect().also(next::getStableBounds)
        if (stable.isEmpty) return true
        val logical = place(task, entry, oldStable, stable, min(next.width(), next.height()))
        wct.setDragResizing(task.token, false).setFloatingWindowPresentation(task.token,
            Point(entry.bounds.left, entry.bounds.top), entry.scale)
        logical?.let { wct.setBounds(task.token, it) }
        return true
    }

    /**
     * Refits a mini window after the stable area moved from [oldStable] or the density changed,
     * adding only what changes to [wct]. False leaves [task] to the normal window refit.
     */
    fun refit(task: TaskInfo, oldStable: Rect, wct: WindowContainerTransaction): Boolean {
        settle(task, wct)
        val entry = state.get(task.userId, task.taskId) ?: return false
        val layout = displays.getDisplayLayout(task.displayId) ?: return true
        val stable = stable(task)
        if (stable.isEmpty) return true
        val before = Rect(entry.bounds)
        val beforeScale = entry.scale
        val logical = place(task, entry, oldStable, stable, min(layout.width(), layout.height()))
        if (logical != null || before != entry.bounds || beforeScale != entry.scale) {
            wct.setFloatingWindowPresentation(task.token,
                Point(entry.bounds.left, entry.bounds.top), entry.scale)
            logical?.let { wct.setBounds(task.token, it) }
        }
        return true
    }

    private fun setPresentation(task: TaskInfo, bounds: Rect, scale: Float, logical: Rect?) {
        task.floatingWindowScale = scale
        task.positionInParent = Point(bounds.left, bounds.top)
        task.floatingWindowPosition.set(bounds.left, bounds.top)
        logical?.let { task.configuration.windowConfiguration.setBounds(it) }
    }

    private fun updatedTask(task: TaskInfo, bounds: Rect, scale: Float, logical: Rect?) =
        android.app.ActivityManager.RunningTaskInfo(
            task as android.app.ActivityManager.RunningTaskInfo).apply {
            setPresentation(this, bounds, scale, logical)
        }

    /** Commits [operation], in [into] when given and in its own transaction otherwise. */
    private fun complete(operation: Operation, into: WindowContainerTransaction? = null) {
        val task = operation.task
        pendingResize.remove(key(task))
        state.get(task.userId, task.taskId)?.let {
            it.bounds.set(operation.target)
            it.scale = operation.scale
        }
        operation.finish()
        val wct = into ?: WindowContainerTransaction()
        wct.setDragResizing(task.token, false)
            .setFloatingWindowPresentation(task.token,
                Point(operation.target.left, operation.target.top), operation.scale)
        operation.logical?.let { wct.setBounds(task.token, it).reorder(task.token, true) }
        if (into == null) organizer.applyTransaction(wct)
        changed(updatedTask(task, operation.target, operation.scale, operation.logical))
    }

    private fun animate(task: TaskInfo, from: Rect, fromScale: Float, to: Rect, toScale: Float,
        logical: Rect? = null, duration: Long = 300,
        interpolator: TimeInterpolator = Interpolators.FAST_OUT_SLOW_IN, finish: () -> Unit = {}) {
        cancel(task)
        clearDrag(task)
        val animation = animators()
        val frame = Frame(task)
        val operation = Operation(animation, task, Rect(to), toScale, logical?.let(::Rect), frame.radius, finish)
        animations[key(task)] = operation
        SurfaceFrameRate.setInteracting(operation, true)
        organizer.applyTransaction(WindowContainerTransaction().setDragResizing(task.token, true))
        var cancelled = false
        animation.duration = duration
        animation.interpolator = interpolator
        animation.addUpdateListener {
            if (animations[key(task)] !== operation) return@addUpdateListener
            val p = it.animatedValue as Float
            val scale = fromScale + (toScale - fromScale) * p
            val left = (from.left + (to.left - from.left) * p).toInt()
            val top = (from.top + (to.top - from.top) * p).toInt()
            frame.bounds.set(left, top,
                left + (from.width() + (to.width() - from.width()) * p).toInt(),
                top + (from.height() + (to.height() - from.height()) * p).toInt())
            state.get(task.userId, task.taskId)?.let { entry ->
                entry.bounds.set(frame.bounds)
                entry.scale = scale
            }
            frame.draw()
        }
        animation.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationCancel(animation: Animator) { cancelled = true }
            override fun onAnimationEnd(animation: Animator) {
                val owned = animations[key(task)] === operation
                if (owned) animations.remove(key(task))
                frame.close()
                if (!cancelled && owned) complete(operation)
                SurfaceFrameRate.setInteracting(operation, false)
                if (!cancelled && owned && operation.restoreQueued) {
                    organizer.getRunningTaskInfo(task.taskId)?.takeIf { it.isFloatingWindow }
                        ?.let { restore(it) }
                }
            }
        })
        animation.start()
    }
}
