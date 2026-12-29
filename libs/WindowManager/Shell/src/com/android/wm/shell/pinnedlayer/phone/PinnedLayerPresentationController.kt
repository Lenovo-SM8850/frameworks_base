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

import android.app.TaskInfo
import android.app.WindowConfiguration
import android.content.Context
import android.content.res.Configuration
import android.graphics.Rect
import android.util.Slog
import android.util.SparseArray
import android.util.TypedValue
import android.view.Display.DEFAULT_DISPLAY
import android.view.WindowManager
import com.android.wm.shell.pinnedlayer.phone.FloatingWindowGeometry.displayAspect
import android.window.TransitionRequestInfo
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.common.DisplayLayout
import com.android.wm.shell.shared.desktopmode.DesktopState
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** A controller that tracks the available display area for the pinned layer. */
class PinnedLayerPresentationController(
    context: Context,
    private val displayController: DisplayController,
    private val desktopState: DesktopState,
    private val geometryStore: FloatingWindowGeometryStore =
        FloatingWindowGeometryStore({ null }, java.util.concurrent.Executor { it.run() }),
    private val runningTasks: (Int) -> List<TaskInfo> = { emptyList() },
) {

    val miniState = FloatingMiniState()

    private data class Choice(val manual: Boolean, val landscape: Boolean)
    private val originalAspects = mutableMapOf<Int, Float>()
    private val choices = mutableMapOf<Int, Choice>()
    private val rotationBounds = mutableMapOf<Int, Rect>()
    private val entryScales = mutableMapOf<Int, Float>()
    private val rotatedStableBounds = mutableMapOf<Int, Rect>()

    fun entryScale(task: TaskInfo): Float = entryScales[task.taskId]
        ?: if (task.isFloatingWindow) task.floatingWindowScale else FloatingWindowGeometry.DEFAULT_SCALE

    /** Logical bounds of [task] shown at [visible] with [scale], or null without display bounds. */
    fun logicalEntryBounds(task: TaskInfo, visible: Rect, scale: Float): Rect? {
        val stable = getDisplayDetails(task.displayId)?.stableBounds() ?: return null
        if (stable.isEmpty || visible.isEmpty || scale <= 0f) return null
        return FloatingWindowGeometry.logicalBounds(visible, stable, scale)
    }

    fun applyPresentation(task: TaskInfo, visible: Rect, wct: android.window.WindowContainerTransaction,
        scale: Float = entryScale(task)) {
        miniState.get(task.userId, task.taskId)?.takeIf { task.isFloatingWindow }?.let { mini ->
            wct.setFloatingWindowPresentation(task.token,
                android.graphics.Point(mini.bounds.left, mini.bounds.top), mini.scale)
            return
        }
        val stable = rotatedStableBounds.remove(task.taskId)
            ?: getDisplayDetails(task.displayId)?.stableBounds() ?: return
        entryScales.remove(task.taskId)
        val fit = FloatingWindowGeometry.presentation(visible, stable, scale)
        wct.setBounds(task.token, fit.logical).setFloatingWindowPresentation(task.token,
            android.graphics.Point(fit.visible.left, fit.visible.top), fit.scale)
    }

    private data class DisplayGeometry(val rotation: Int, val stable: Rect, val densityDpi: Int)
    private var displayGeometry: DisplayGeometry? = null

    /**
     * Records the default display's geometry. Returns the previous stable area when it or the
     * density changed without a rotation, which the display change transaction handles itself.
     */
    fun updateDisplayGeometry(): Rect? {
        val details = getDisplayDetails(DEFAULT_DISPLAY) ?: return null
        val next = DisplayGeometry(details.layout.rotation(), details.stableBounds(),
            details.layout.densityDpi())
        if (next.stable.isEmpty) return null
        val previous = displayGeometry
        displayGeometry = next
        return previous?.takeIf { it.rotation == next.rotation && it != next }?.stable
    }

    /**
     * Refits a normal floating window after the stable area moved from [oldStable], or only fits it
     * inside when [oldStable] is null. Adds nothing to [wct] when it can stay as it is.
     *
     * @return its visible bounds, or null for a mini window or without geometry to fit.
     */
    fun refit(task: TaskInfo, oldStable: Rect?,
        wct: android.window.WindowContainerTransaction): Rect? {
        if (!task.isFloatingWindow || miniState.get(task.userId, task.taskId) != null) return null
        val details = getDisplayDetails(task.displayId) ?: return null
        val stable = details.stableBounds()
        val current = task.floatingWindowRestoreBounds
        if (stable.isEmpty || current.isEmpty) return null
        val scale = task.floatingWindowScale
        val moved = if (oldStable == null) current
            else FloatingMiniState.refit(current, oldStable, stable)
        val grow = maxOf(1f, (minWidth(task, details) * scale).toInt().toFloat() / moved.width(),
            (minHeight(task, details) * scale).toInt().toFloat() / moved.height())
        val fit = FloatingWindowGeometry.presentation(Rect(moved.left, moved.top,
            moved.left + (moved.width() * grow).roundToInt(),
            moved.top + (moved.height() * grow).roundToInt()), stable, scale)
        val position = android.graphics.Point(fit.visible.left, fit.visible.top)
        if (fit.scale != scale || fit.visible.width() != current.width() ||
            fit.visible.height() != current.height()) {
            wct.setBounds(task.token, fit.logical)
                .setFloatingWindowPresentation(task.token, position, fit.scale)
        } else if (fit.visible != current) {
            wct.setFloatingWindowPresentation(task.token, position, scale)
        }
        return fit.visible
    }

    fun setManualOrientation(task: TaskInfo, landscape: Boolean, bounds: Rect) {
        choices[task.taskId] = Choice(true, landscape)
        rotationBounds[task.taskId] = Rect(bounds)
        rememberBounds(task, bounds)
    }

    fun rememberHandle(userId: Int, right: Boolean, fractionY: Float) {
        geometryStore.storeHandle(userId,
            FloatingWindowGeometryStore.HandlePosition(right, fractionY))
    }

    fun getRememberedHandle(userId: Int): FloatingWindowGeometryStore.HandlePosition? =
        geometryStore.restoreHandle(userId)

    fun removeUser(userId: Int) {
        miniState.removeUser(userId)
        geometryStore.removeUser(userId)
    }

    fun forgetTask(taskId: Int) {
        originalAspects.remove(taskId)
        entryScales.remove(taskId)
        rotatedStableBounds.remove(taskId)
        choices.remove(taskId)
        rotationBounds.remove(taskId)
        overriddenBounds.remove(taskId)
    }

    fun originalAspect(task: TaskInfo): Float {
        val bounds = task.configuration.windowConfiguration.bounds
        val aspect = bounds.width().toFloat() / bounds.height().coerceAtLeast(1)
        // Store long/short so an explicit orientation change uses the inverse snap point.
        val original = originalAspects.getOrPut(task.taskId) { max(aspect, 1f / aspect) }
        return if (bounds.width() > bounds.height()) original else 1f / original
    }

    fun getManualRotationBounds(task: TaskInfo): Rect? {
        val logical = task.configuration.windowConfiguration.bounds
        if (!task.isFloatingWindow) return null
        val details = getDisplayDetails(task.displayId) ?: return null
        val landscape = logical.width() <= logical.height()
        val start = task.presentationBounds
        // Null when minimum sizes leave no other shape: the window would only be set as it is.
        return FloatingWindowGeometry.scaledAspectBounds(start,
            logical, details.stableBounds(),
            displayAspect(details.layout.width(), details.layout.height(), landscape),
            task.floatingWindowScale, minWidth(task, details), minHeight(task, details))
            ?.takeUnless { boundsMatch(it, start) }
    }

    /** Rotates geometry in the display WCT without changing a manually selected orientation. */
    fun getRotationBounds(task: TaskInfo, fromRotation: Int, toRotation: Int): Rect? {
        if (!task.isFloatingWindow) return null
        val details = getDisplayDetails(task.displayId) ?: return null
        val oldLayout = DisplayLayout(details.layout).apply { rotateTo(details.context.resources, fromRotation) }
        val newLayout = DisplayLayout(details.layout).apply { rotateTo(details.context.resources, toRotation) }
        val oldStable = Rect().also { oldLayout.getStableBounds(it) }
        val stable = Rect().also { newLayout.getStableBounds(it) }
        if (oldStable.isEmpty || stable.isEmpty) return null
        val start = task.floatingWindowRestoreBounds
        if (start.isEmpty) return null
        val choice = choices[task.taskId]
        rememberBounds(task, start, DisplayDetails(oldLayout, details.context))
        val landscape = choice?.takeIf { it.manual }?.landscape
            ?: FloatingWindowGeometry.fixedLandscape(task.topActivityRequestedOrientation, start)
            ?: (newLayout.width() > newLayout.height())
        val x = stable.left + (start.exactCenterX() - oldStable.left) / oldStable.width() * stable.width()
        val y = stable.top + (start.exactCenterY() - oldStable.top) / oldStable.height() * stable.height()
        val logicalStart = task.configuration.windowConfiguration.bounds
        val result = FloatingWindowGeometry.scaledAspectBounds(start, logicalStart, stable,
            displayAspect(newLayout.width(), newLayout.height(), landscape), task.floatingWindowScale,
            minWidth(task, details), minHeight(task, details), x, y) ?: return null
        choices[task.taskId] = Choice(choice?.manual == true, landscape)
        rotationBounds[task.taskId] = Rect(result)
        rotatedStableBounds[task.taskId] = Rect(stable)
        rememberBounds(task, result, DisplayDetails(newLayout, details.context))
        return result
    }

    private fun restored(task: TaskInfo, details: DisplayDetails, invalidate: Boolean = true): FloatingWindowGeometryStore.Entry? {
        val key = boundsKey(task, details) ?: return null
        return geometryStore.restore(key.first, key.second, key.third, details.stableBounds(),
            details.layout.width(), details.layout.height(), details.context.resources.displayMetrics.densityDpi,
            invalidate)
    }

    private fun minWidth(task: TaskInfo, details: DisplayDetails): Int =
        if (task.minWidth > 0) task.minWidth else
            (max(task.defaultMinSize, 1) * details.context.resources.displayMetrics.density).toInt()

    private fun minHeight(task: TaskInfo, details: DisplayDetails): Int =
        if (task.minHeight > 0) task.minHeight else
            (max(task.defaultMinSize, 1) * details.context.resources.displayMetrics.density).toInt()

    // Stores the tasks' initial and overridden bounds, which are used as a reference for
    // subsequent resize operations to prevent implicit movement of the task by resizing it in
    // various ways (e.g., by expanding or contracting against display boundaries).
    private val overriddenBounds: SparseArray<OverridableBounds> = SparseArray()

    data class EntryDestination(val bounds: Rect, val scale: Float, val landscape: Boolean)

    /** Calculates entry geometry without changing task choices, scales, or saved geometry. */
    fun calculateEntryDestination(task: TaskInfo, displayId: Int = task.displayId): EntryDestination? {
        val details = getDisplayDetails(displayId) ?: return null
        val stable = details.stableBounds()
        if (stable.isEmpty) return null
        val fromSplit = !task.isFloatingWindow &&
            (task.windowingMode == WindowConfiguration.WINDOWING_MODE_MULTI_WINDOW ||
                task.windowingMode == WindowConfiguration.WINDOWING_MODE_FULLSCREEN && task.hasParentTask())
        val appFrame = if (fromSplit) null else {
            task.appCompatTaskInfo.topActivityLetterboxBounds?.takeUnless { it.isEmpty }
                ?: task.topActivityMainWindowFrame?.takeUnless { it.isEmpty }
        }
        val current = appFrame ?: task.configuration.windowConfiguration.bounds
        val orientation = task.configuration.orientation
        val requestedLandscape = FloatingWindowGeometry.fixedLandscape(
            task.topActivityRequestedOrientation, current)
        val landscape = when {
            fromSplit -> requestedLandscape ?: (details.layout.width() > details.layout.height())
            appFrame != null -> current.width() > current.height()
            orientation == Configuration.ORIENTATION_LANDSCAPE -> true
            orientation == Configuration.ORIENTATION_PORTRAIT -> false
            task.isFloatingWindow && choices[task.taskId]?.manual == true && !current.isEmpty ->
                current.width() > current.height()
            else -> FloatingWindowGeometry.fixedLandscape(task.topActivityRequestedOrientation, current)
                ?: if (!task.isFloatingWindow && !current.isEmpty) current.width() > current.height()
                else details.layout.width() > details.layout.height()
        }
        val hasCurrentAspect = fromSplit || (appFrame != null ||
            orientation != Configuration.ORIENTATION_UNDEFINED ||
            (!task.isFloatingWindow && task.windowingMode != WindowConfiguration.WINDOWING_MODE_UNDEFINED))
        val aspect = if (!fromSplit && hasCurrentAspect && !current.isEmpty &&
            (current.width() > current.height()) == landscape) {
            current.width().toFloat() / current.height()
        } else displayAspect(details.layout.width(), details.layout.height(), landscape)
        val remembered = restored(task, details, false)
        val scale = remembered?.scale
            ?: if (task.isFloatingWindow) task.floatingWindowScale else FloatingWindowGeometry.DEFAULT_SCALE
        val previous = remembered?.bounds
            ?: if (task.isFloatingWindow) task.floatingWindowRestoreBounds else null
        if (previous != null) {
            val bounds = if ((previous.width() > previous.height()) != landscape ||
                hasCurrentAspect) {
                FloatingWindowGeometry.aspectBounds(previous, stable, aspect,
                    (minWidth(task, details) * scale).toInt(),
                    (minHeight(task, details) * scale).toInt())
            } else Rect(previous)
            if (bounds != null) return entryDestination(task, bounds, details, scale, landscape)
        }
        val compact = min(details.layout.width(), details.layout.height()) <
            WindowManager.LARGE_SCREEN_SMALLEST_SCREEN_WIDTH_DP *
                details.context.resources.displayMetrics.density
        val bounds = if (compact) FloatingWindowGeometry.compactEntryBounds(stable) else {
            val shortEdge = (max(details.layout.width(), details.layout.height()) * .30f).toInt()
            val longEdge = max(shortEdge,
                (min(details.layout.width(), details.layout.height()) * .72f).toInt())
            val width = if (landscape) longEdge else shortEdge
            val height = if (landscape) shortEdge else longEdge
            Rect(0, 0, width, height).apply {
                offset(stable.centerX() - width / 2, stable.centerY() - height / 2)
            }
        }
        // A compact entry keeps its own shape unless the app has one: a frame that does not fill
        // the screen, or an orientation other than the display's.
        val reshape = if (!compact) hasCurrentAspect else
            landscape != (stable.width() > stable.height()) || hasCurrentAspect && !fromSplit &&
                !current.isEmpty &&
                (current.width() < stable.width() || current.height() < stable.height())
        val fitted = if (reshape) {
            FloatingWindowGeometry.aspectBounds(bounds, stable, aspect,
                (minWidth(task, details) * scale).toInt(),
                (minHeight(task, details) * scale).toInt()) ?: bounds
        } else bounds
        val entry = entryDestination(task, fitted, details, scale, landscape)
        if (previous != null) return entry
        return entry.copy(bounds = cascade(task, entry.bounds, displayId, details))
    }

    /** Steps a default entry diagonally off expanded floating windows it would all but cover. */
    private fun cascade(task: TaskInfo, bounds: Rect, displayId: Int,
        details: DisplayDetails): Rect {
        val occupied = runningTasks(displayId).filter {
            it.taskId != task.taskId && it.isFloatingWindow && it.isVisible &&
                miniState.get(it.userId, it.taskId) == null
        }.map { it.presentationBounds }
        val step = (CASCADE_STEP_DP * details.context.resources.displayMetrics.density).toInt()
        val stable = details.stableBounds()
        val result = Rect(bounds)
        // An off-grid window can block two neighbouring steps.
        repeat(occupied.size * 2 + 1) {
            if (occupied.none {
                    abs(it.left - result.left) < step && abs(it.top - result.top) < step &&
                        abs(it.right - result.right) < step &&
                        abs(it.bottom - result.bottom) < step
                }) return result
            var left = result.left + step
            var top = result.top + step
            if (left + result.width() > stable.right) left = stable.left
            if (top + result.height() > stable.bottom) top = stable.top
            result.offsetTo(left, top)
        }
        return bounds
    }

    /** Restores position and size using the app's current aspect, never a saved rotation. */
    fun getPinEntryDestinationBounds(task: TaskInfo, displayId: Int = task.displayId): Rect? {
        val details = getDisplayDetails(displayId) ?: return null
        restored(task, details)
        val entry = calculateEntryDestination(task, displayId) ?: return null
        choices[task.taskId] = Choice(false, entry.landscape)
        rotationBounds.remove(task.taskId)
        entryScales[task.taskId] = entry.scale
        return entry.bounds
    }

    private fun entryDestination(task: TaskInfo, bounds: Rect, details: DisplayDetails,
        scale: Float, landscape: Boolean): EntryDestination {
        val visible = clampFloatingBounds(task, bounds, details, scale = scale)
        val stable = details.stableBounds()
        val fittedScale = max(scale, max(visible.width().toFloat() / stable.width(),
            visible.height().toFloat() / stable.height())).coerceAtMost(1f)
        return EntryDestination(visible, fittedScale, landscape)
    }

    /** Cold and reused app geometry for a Shell-owned floating launch. */
    fun calculateAppEntry(component: android.content.ComponentName, userId: Int, displayId: Int,
        info: android.content.pm.ActivityInfo, existing: TaskInfo?, x: Int, y: Int): EntryDestination? {
        if (!desktopState.isFloatingWindowSupportedOnDisplay(displayId)) return null
        val details = getDisplayDetails(displayId) ?: return null
        val stable = details.stableBounds()
        if (stable.isEmpty) return null
        // Reused floating tasks keep the geometry the launch will actually retain.
        if (existing?.isFloatingWindow == true) {
            val bounds = Rect(existing.floatingWindowRestoreBounds)
            if (!bounds.isEmpty && bounds.width() <= stable.width() &&
                bounds.height() <= stable.height()) {
                bounds.offsetTo(bounds.left.coerceIn(stable.left, stable.right - bounds.width()),
                    bounds.top.coerceIn(stable.top, stable.bottom - bounds.height()))
                return EntryDestination(bounds, existing.floatingWindowScale,
                    bounds.width() > bounds.height())
            }
        }
        val task = existing ?: android.app.ActivityManager.RunningTaskInfo().apply {
            this.displayId = displayId
            this.userId = userId
            baseActivity = component
            realActivity = component
            baseIntent = android.content.Intent().setComponent(component)
            topActivityRequestedOrientation = info.screenOrientation
            minWidth = info.windowLayout?.minWidth ?: -1
            minHeight = info.windowLayout?.minHeight ?: -1
            defaultMinSize = (details.context.resources.getDimensionPixelSize(
                com.android.internal.R.dimen.default_minimal_size_resizable_task) /
                details.context.resources.displayMetrics.density).toInt()
        }
        val entry = calculateEntryDestination(task, displayId) ?: return null
        val bounds = Rect(entry.bounds)
        // Preview the same integer pixels that the scaled logical surface will present.
        val logical = FloatingWindowGeometry.logicalBounds(bounds, stable, entry.scale)
        bounds.right = bounds.left + (logical.width() * entry.scale).roundToInt()
        bounds.bottom = bounds.top + (logical.height() * entry.scale).roundToInt()
        bounds.offsetTo((x - bounds.width() / 2).coerceIn(stable.left, stable.right - bounds.width()),
            (y - bounds.height() / 2).coerceIn(stable.top, stable.bottom - bounds.height()))
        // Callers without a chosen position ask for the stable centre.
        val unplaced = existing?.isFloatingWindow != true &&
            x == stable.centerX() && y == stable.centerY()
        return entry.copy(bounds = if (unplaced) cascade(task, bounds, displayId, details)
            else bounds)
    }

    fun logicalEntryBounds(entry: EntryDestination, displayId: Int): Rect? {
        val stable = getDisplayDetails(displayId)?.stableBounds() ?: return null
        if (stable.isEmpty) return null
        return FloatingWindowGeometry.logicalBounds(entry.bounds, stable, entry.scale)
    }

    fun getPreservedEntryBounds(task: TaskInfo, bounds: Rect): Rect? {
        if (bounds.isEmpty) return null
        val details = getDisplayDetails(task.displayId) ?: return null
        val minimum = .3f * min(details.layout.width(), details.layout.height()) + 3
        val factor = max(1f, minimum / min(bounds.width(), bounds.height()).coerceAtLeast(1))
        val normal = Rect(bounds.left, bounds.top,
            bounds.left + (bounds.width() * factor).toInt(),
            bounds.top + (bounds.height() * factor).toInt())
        return entryBounds(task, normal, details)
    }

    private fun entryBounds(task: TaskInfo, bounds: Rect, details: DisplayDetails): Rect {
        val visible = clampFloatingBounds(task, bounds, details)
        val stable = details.stableBounds()
        entryScales[task.taskId] = max(entryScale(task), max(visible.width().toFloat() / stable.width(),
            visible.height().toFloat() / stable.height())).coerceAtMost(1f)
        return visible
    }

    /** Remembers user geometry independently for each package, user, and device orientation. */
    fun rememberBounds(task: TaskInfo) {
        if (!task.isFloatingWindow) return
        val bounds = task.floatingWindowRestoreBounds
        val pending = rotationBounds.remove(task.taskId)
        if (pending != null && !boundsMatch(pending, bounds)) return
        val details = getDisplayDetails(task.displayId) ?: return
        recoverMini(task)
        rememberBounds(task, bounds, details)
    }

    /** Rebuilds mini ownership before surviving presentation geometry can be remembered. */
    fun recoverMini(task: TaskInfo): FloatingMiniState.Entry? {
        if (!task.isFloatingWindow || task.displayId != DEFAULT_DISPLAY ||
            miniState.get(task.userId, task.taskId) != null) return null
        val details = getDisplayDetails(task.displayId) ?: return null
        val stable = details.stableBounds()
        val logical = task.configuration.windowConfiguration.bounds
        val visible = task.floatingWindowRestoreBounds
        if (stable.isEmpty || logical.isEmpty || visible.isEmpty) return null
        val margin = (8 * details.context.resources.displayMetrics.density).toInt()
        val scale = FloatingMiniState.scale(logical, stable,
            min(details.layout.width(), details.layout.height()), margin)
        val mini = FloatingMiniState.sized(logical, scale, visible.left, visible.top)
        val edge = FloatingMiniState.stashEdge(visible, stable)
        val inside = Rect(visible)
        val mostlyOutside = !inside.intersect(stable) ||
            inside.width().toLong() * inside.height() * 2 < visible.width().toLong() * visible.height()
        if (!mostlyOutside && min(visible.width(), visible.height()) >
            min(mini.width(), mini.height()) + 2) return null
        val normalTask = android.app.ActivityManager.RunningTaskInfo(
            task as android.app.ActivityManager.RunningTaskInfo).apply { isFloatingWindow = false }
        val normal = getPinEntryDestinationBounds(normalTask) ?: return null
        val normalScale = entryScale(normalTask)
        entryScales.remove(task.taskId)
        val bounds = if (edge != FloatingMiniState.Edge.NONE)
            FloatingMiniState.stash(mini, stable, edge,
                (28 * details.context.resources.displayMetrics.density).toInt())
            else FloatingMiniState.clamp(mini, stable, margin)
        return miniState.enter(task.userId, task.taskId,
            FloatingMiniState.Restore(normal,
                FloatingWindowGeometry.logicalBounds(normal, stable, normalScale), normalScale),
            bounds, scale).also { it.edge = edge }
    }

    private fun boundsMatch(expected: Rect, actual: Rect): Boolean =
        kotlin.math.abs(expected.left - actual.left) <= 2 &&
            kotlin.math.abs(expected.top - actual.top) <= 2 &&
            kotlin.math.abs(expected.right - actual.right) <= 2 &&
            kotlin.math.abs(expected.bottom - actual.bottom) <= 2

    private fun rememberBounds(task: TaskInfo, bounds: Rect,
        details: DisplayDetails? = getDisplayDetails(task.displayId)) {
        details ?: return
        val mini = miniState.get(task.userId, task.taskId)
        val state = when {
            mini == null -> FloatingWindowGeometryStore.PresentationState.NORMAL
            mini.edge == FloatingMiniState.Edge.NONE -> FloatingWindowGeometryStore.PresentationState.MINI
            else -> FloatingWindowGeometryStore.PresentationState.STASHED
        }
        val key = boundsKey(task, details) ?: return
        val previous = choices[task.taskId]
        val choice = Choice(previous?.manual == true, bounds.width() > bounds.height())
        if (mini == null) choices[task.taskId] = choice
        geometryStore.store(key.first, key.second, key.third, bounds, details.stableBounds(),
            details.layout.width(), details.layout.height(), details.context.resources.displayMetrics.densityDpi,
            choice.manual, choice.landscape,
            if (task.isFloatingWindow) task.floatingWindowScale else entryScale(task), state)
    }

    private fun boundsKey(task: TaskInfo, details: DisplayDetails): Triple<String, Int, Int>? {
        val packageName = task.baseActivity?.packageName ?: task.realActivity?.packageName
            ?: task.baseIntent?.component?.packageName ?: return null
        val orientation = if (details.layout.width() > details.layout.height()) {
            Configuration.ORIENTATION_LANDSCAPE
        } else {
            Configuration.ORIENTATION_PORTRAIT
        }
        return Triple(packageName, task.userId, orientation)
    }

    private fun clampFloatingBounds(task: TaskInfo, bounds: Rect, details: DisplayDetails,
        fitLogical: Boolean = false, scale: Float = entryScale(task)): Rect {
        val stable = details.stableBounds()
        val density = details.context.resources.displayMetrics.density
        val defaultMin = (max(task.defaultMinSize, 1) * density).toInt()
        val minWidth = ((if (task.minWidth > 0) task.minWidth else defaultMin) * scale).toInt()
        val minHeight = ((if (task.minHeight > 0) task.minHeight else defaultMin) * scale).toInt()
        val sizeScale = if (fitLogical) scale else 1f
        if (stable.isEmpty) return Rect(bounds)
        // A window that no longer fits shrinks at its own ratio; app requests clamp per axis.
        val source = if (fitLogical) bounds else FloatingWindowGeometry.inside(bounds, stable)
        val width = source.width().coerceAtLeast(minWidth)
            .coerceAtMost((stable.width() * sizeScale).toInt().coerceAtLeast(1))
        val height = source.height().coerceAtLeast(minHeight)
            .coerceAtMost((stable.height() * sizeScale).toInt().coerceAtLeast(1))
        val left = bounds.left.coerceIn(stable.left, stable.right - width)
        val top = bounds.top.coerceIn(stable.top, stable.bottom - height)
        return Rect(left, top, left + width, top + height)
    }

    /**
     * Checks if the task is in a state that is supported for pinning.
     *
     * @param task The task to check.
     * @return True if the task is supported, false otherwise.
     */
    fun isTaskSupportedForPinning(task: TaskInfo): Boolean {
        val mode = task.windowingMode
        return task.displayId == DEFAULT_DISPLAY && task.supportsMultiWindow &&
            task.activityType == WindowConfiguration.ACTIVITY_TYPE_STANDARD &&
            (mode == WindowConfiguration.WINDOWING_MODE_FREEFORM ||
                mode == WindowConfiguration.WINDOWING_MODE_FULLSCREEN ||
                mode == WindowConfiguration.WINDOWING_MODE_MULTI_WINDOW) &&
            desktopState.isFloatingWindowSupportedOnDisplay(task.displayId)
    }

    /**
     * Changes task's bounds to match constraints and ensures that it's positioned correctly on the
     * display.
     *
     * @param task a task that's being clamped.
     * @param bounds current task's bounds, either real task position or leash position.
     * @param displayId a source display id based on which to calculate bounds.
     * @return new bounds that match window constraints and that're placed inside visible display
     *   bounds.
     */
    fun clampToDisplay(task: TaskInfo, bounds: Rect, displayId: Int = task.displayId): Rect? {
        if (task.isFloatingWindow && displayId == task.displayId) {
            miniState.get(task.userId, task.taskId)?.let { return Rect(it.bounds) }
        }
        val displayDetails = getDisplayDetails(displayId) ?: return null

        if (task.isFloatingWindow) {
            return clampFloatingBounds(task, Rect(bounds), displayDetails)
        }
        return clampSizeToConstraints(bounds, displayDetails)?.also {
            ensureNotOffscreen(it, displayDetails)
        }
    }

    /**
     * Calculates the new bounds for a pinned task.
     *
     * For pinned tasks, only resizing is allowed; movement is not. The new bounds must adhere to
     * min/max size constraints and remain on-screen.
     *
     * To prevent users from implicitly moving the task by resizing it in various ways (e.g., by
     * expanding or contracting against display boundaries), the task's initial position is
     * preserved. Subsequent resize operations utilize this preserved position to determine the new
     * bounds. The task is expanded or contracted against the display's center, see
     * [resizeAndAdjustPosition] for more details.
     *
     * @param task The task for which to calculate the bounds.
     * @param requestedLocation The requested location of the task.
     * @return A [Rect] with the calculated bounds, or [null] if calculation is not possible.
     */
    fun calculateNewTaskBounds(
        task: TaskInfo,
        requestedLocation: TransitionRequestInfo.RequestedLocation,
    ): Rect? {
        val currentBounds = task.floatingWindowRestoreBounds
        if (requestedLocation.displayId != task.displayId) {
            Slog.d(TAG, "Requested location on different display, ignoring the requested bounds")
            return if (task.isFloatingWindow) null else currentBounds
        }
        val displayDetails = getDisplayDetails(task.displayId) ?: return null

        if (currentBounds != overriddenBounds.get(task.taskId)?.resolvedBounds()) {
            // Bounds have changed since the last positioning, e.g., due to user interaction.
            // Clear the overrides.
            overriddenBounds.remove(task.taskId)
        }
        val overridableBounds: OverridableBounds =
            overriddenBounds.getOrCompute(task.taskId) { OverridableBounds(currentBounds) }

        val clampedBounds =
            if (task.isFloatingWindow) {
                if (requestedLocation.bounds.isEmpty) return null
                clampFloatingBounds(task, Rect(requestedLocation.bounds), displayDetails, fitLogical = true)
            } else clampSizeToConstraints(requestedLocation.bounds, displayDetails) ?: return null
        // always compare against the initial bounds, to disallow moving the task by subsequent
        // resizes.
        overridableBounds.overriddenBounds =
            resizeAndAdjustPosition(displayDetails, overridableBounds.initBounds, clampedBounds)

        return overridableBounds.overriddenBounds
    }

    /**
     * Adjusts the task [bounds] to match the [targetSize] and adjusts the position to prevent task
     * movement by subsequent resizes.
     *
     * When resized, strives to move only one task's edge on each axis. If the task is expanding,
     * the edge that's farther away from the center is moved. If shrinking, the edge that's closer
     * to the center is moved. Final position could be adjusted to not end up offscreen.
     *
     * @param displayDetails The display details for the task.
     * @param bounds The initial bounds of the task.
     * @param targetSize The requested size of the task.
     */
    private fun resizeAndAdjustPosition(
        displayDetails: DisplayDetails,
        bounds: Rect,
        targetSize: Rect,
    ): Rect {
        val result = Rect(bounds)
        val displayCenter = displayDetails.getCenter()
        val widthExpands = targetSize.width() > bounds.width()
        val heightExpands = targetSize.height() > bounds.height()
        val leftIsCloser =
            displayCenter.xAxisDistanceTo(bounds.left) < displayCenter.xAxisDistanceTo(bounds.right)
        val topIsCloser =
            displayCenter.yAxisDistanceTo(bounds.top) < displayCenter.yAxisDistanceTo(bounds.bottom)

        // If expanding, take the edge father away from the center.
        // If shrinking, take the edge closer to the center.
        val moveFactor =
            Rect(
                // 1 - if edge should move, 0 - otherwise.
                /* left= */ if (widthExpands xor leftIsCloser) 1 else 0,
                /* top= */ if (heightExpands xor topIsCloser) 1 else 0,
                /* right= */ if (widthExpands xor leftIsCloser) 0 else 1,
                /* bottom= */ if (heightExpands xor topIsCloser) 0 else 1,
            )

        val widthDelta = targetSize.width() - bounds.width()
        val heightDelta = targetSize.height() - bounds.height()
        return result.apply {
            left -= widthDelta * moveFactor.left
            top -= heightDelta * moveFactor.top
            right += widthDelta * moveFactor.right
            bottom += heightDelta * moveFactor.bottom
            ensureNotOffscreen(this, displayDetails)
        }
    }

    private fun clampSizeToConstraints(bounds: Rect, displayDetails: DisplayDetails): Rect? {
        val displayLayout = displayDetails.layout
        val displayContext = displayDetails.context

        if (bounds.width() <= 0 || bounds.height() <= 0) {
            Slog.w(TAG, "Cannot get min/max bounds for task with empty or invalid bounds")
            return null
        }

        val w0 = bounds.width().toFloat()
        val h0 = bounds.height().toFloat()

        val minSizePx =
            TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP,
                MIN_SIZE_DP,
                displayContext.resources.displayMetrics,
            )
        val maxWidth = displayLayout.width() * MAX_SIZE_RATIO
        val maxHeight = displayLayout.height() * MAX_SIZE_RATIO

        // Adjust the task size to fit within the constraints.
        val minScale = max(minSizePx / w0, minSizePx / h0)
        val maxScale = minOf(maxWidth / w0, maxHeight / h0)
        val scale =
            if (minScale > maxScale) {
                // Constraints conflict, prioritize max size
                // Should not happen, CDD requires min 440dp display for freeform
                maxScale
            } else {
                1.0f.coerceIn(minScale, maxScale)
            }
        val finalWidth = w0 * scale
        val finalHeight = h0 * scale

        return Rect(
            bounds.left,
            bounds.top,
            bounds.left + finalWidth.toInt(),
            bounds.top + finalHeight.toInt(),
        )
    }

    /**
     * Ensures that the bounds are not offscreen, by adjusting its position or size if necessary.
     */
    private fun ensureNotOffscreen(bounds: Rect, displayDetails: DisplayDetails) {
        val stableBounds = displayDetails.stableBounds()
        bounds.apply {
            // 1. Try to fit |bounds| in |stableBounds| without changing size
            offset(max(stableBounds.left - left, 0), 0)
            offset(min(stableBounds.right - right, 0), 0)
            offset(0, max(stableBounds.top - top, 0))
            offset(0, min(stableBounds.bottom - bottom, 0))

            // 2. Ensure that |bounds| fit inside |stableBounds| even if that
            // requires size changes.
            intersect(stableBounds)
        }
    }

    private companion object {
        private const val TAG = "PinnedLayerDisplayAreaController"
        // min = 220dp, max = 70% of the display width and height
        private const val MIN_SIZE_DP = 220f
        private const val MAX_SIZE_RATIO = 0.7f
        // Leaves the covered window's top and side edge reachable.
        private const val CASCADE_STEP_DP = 48
    }

    /** Stores the initial bounds of a task, allowing overrides for subsequent resize operations. */
    private class OverridableBounds(val initBounds: Rect) {
        var overriddenBounds: Rect? = null

        fun resolvedBounds(): Rect {
            return overriddenBounds ?: initBounds
        }
    }

    private data class DisplayDetails(val layout: DisplayLayout, val context: Context) {
        fun stableBounds(): Rect = Rect().also { layout.getStableBounds(it) }

        fun getCenter(): DisplayCenter =
            stableBounds().let { DisplayCenter(it.exactCenterX(), it.exactCenterY()) }
    }

    private fun getDisplayDetails(displayId: Int): DisplayDetails? {
        val displayLayout = displayController.getDisplayLayout(displayId)
        val displayContext = displayController.getDisplayContext(displayId)
        if (displayLayout == null || displayContext == null) {
            Slog.w(TAG, "Cannot get bounds for display $displayId, layout or context not found")
            return null
        }
        return DisplayDetails(displayLayout, displayContext)
    }

    private data class DisplayCenter(val x: Float, val y: Float) {
        fun xAxisDistanceTo(x: Int) = abs(x - this.x)

        fun yAxisDistanceTo(y: Int) = abs(y - this.y)
    }

    private fun <T> SparseArray<T>.getOrCompute(key: Int, compute: () -> T): T {
        if (!contains(key)) {
            put(key, compute())
        }
        return get(key)
    }
}
