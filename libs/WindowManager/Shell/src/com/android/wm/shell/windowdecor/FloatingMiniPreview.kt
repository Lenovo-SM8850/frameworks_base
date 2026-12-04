// SPDX-License-Identifier: Apache-2.0
package com.android.wm.shell.windowdecor

import android.app.ActivityManager.RunningTaskInfo
import android.graphics.Rect
import android.os.SystemClock
import android.view.SurfaceControl
import com.android.wm.shell.desktopmode.DesktopTasksController
import com.android.wm.shell.desktopmode.VisualIndicatorViewContainer
import com.android.wm.shell.pinnedlayer.phone.FloatingMiniController.DragTarget

/** Retains one indicator during a drag and updates only when its destination changes. */
class FloatingMiniPreview @com.android.internal.annotations.VisibleForTesting constructor(
    private val create: (RunningTaskInfo, SurfaceControl) -> VisualIndicatorViewContainer?,
    private val feedback: FloatingTargetFeedback,
) : AutoCloseable {
    constructor(create: (RunningTaskInfo, SurfaceControl) -> VisualIndicatorViewContainer?) :
        this(create, FloatingTargetFeedback(FloatingTargetFeedback.REENTRY_QUIET_MS))

    private data class Target(val userId: Int, val taskId: Int, val displayId: Int,
        val corner: com.android.wm.shell.pinnedlayer.phone.FloatingMiniState.Corner)
    private data class ZoneTarget(val userId: Int, val taskId: Int, val displayId: Int)

    fun updateFeedback(task: RunningTaskInfo, target: DragTarget?, touch: Boolean,
        cue: () -> Unit) = updateFeedback(task, target, null, touch, cue)

    /** A mini corner wins over a drop zone; entering either, or changing between them, cues. */
    fun updateFeedback(task: RunningTaskInfo, target: DragTarget?,
        zone: DesktopTasksController.FloatingDropZone?, touch: Boolean, cue: () -> Unit) {
        val key: Any? = target?.corner?.let { Target(task.userId, task.taskId, task.displayId, it) }
            ?: zone?.let { ZoneTarget(task.userId, task.taskId, task.displayId) }
        feedback.update(key, touch, cue)
    }

    private var indicator: VisualIndicatorViewContainer? = null
    private var bounds: Rect? = null
    private var radius = 0f

    fun update(task: RunningTaskInfo, leash: SurfaceControl, target: DragTarget?) =
        show(task, leash, target?.bounds, target?.radius ?: 0f)

    /** Outlines a drop zone instead; the same outline moves between zones and minis. */
    fun updateZone(task: RunningTaskInfo, leash: SurfaceControl, zone: Rect, radius: Float) =
        show(task, leash, zone, radius)

    private fun show(task: RunningTaskInfo, leash: SurfaceControl, target: Rect?, targetRadius: Float) {
        if (bounds == target && (target == null || radius == targetRadius)) return
        if (target != null && indicator == null) indicator = create(task, leash)
        if (target != null && indicator == null) return
        bounds = target?.let(::Rect)
        radius = if (target != null) targetRadius else 0f
        indicator?.updateMiniPreview(bounds, radius)
    }

    override fun close() {
        feedback.reset()
        indicator?.releaseVisualIndicator()
        indicator = null
        bounds = null
    }
}

/**
 * Tracks semantic entry independently of changes to destination geometry. Leaving a target or
 * dropping is silent; a target left less than [reentryQuietMs] ago does not cue again. Drop zones
 * use [REENTRY_QUIET_MS]; other cues keep no quiet period.
 */
@com.android.internal.annotations.VisibleForTesting
class FloatingTargetFeedback @JvmOverloads constructor(
    private val reentryQuietMs: Long = 0L,
    private val clock: () -> Long = SystemClock::uptimeMillis,
) {
    private var target: Any? = null
    // Whether the current target was entered by touch, so leaving it starts the quiet period.
    private var touched = false
    private val leftAt = HashMap<Any, Long>()

    fun update(next: Any?, touch: Boolean, cue: () -> Unit) {
        if (target == next) return
        val now = clock()
        val previous = target
        if (previous != null && touched) {
            leftAt.values.removeAll { now - it >= reentryQuietMs }
            leftAt[previous] = now
        }
        target = next
        touched = touch && next != null
        if (!touched || next == null) return
        val left = leftAt[next]
        if (left != null && now - left < reentryQuietMs) return
        cue()
    }

    fun reset() {
        target = null
        touched = false
        leftAt.clear()
    }

    companion object {
        /** Quiet period of the drop-zone cues. */
        const val REENTRY_QUIET_MS = 250L
    }
}
