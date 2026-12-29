// SPDX-License-Identifier: Apache-2.0

package com.android.wm.shell.desktopmode

import android.app.ActivityManager
import android.app.ActivityManager.RunningTaskInfo
import android.app.ActivityTaskManager
import android.app.KeyguardManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.IBinder
import android.os.UserHandle
import android.util.Log
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.MotionEvent
import android.view.SurfaceControl
import android.view.View
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import android.window.TransitionInfo
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.common.DisplayLayout
import com.android.wm.shell.common.LockTaskChangeListener
import com.android.wm.shell.common.ShellExecutor
import com.android.wm.shell.splitscreen.SplitAppPicker
import com.android.wm.shell.splitscreen.SplitPickerController.App
import com.android.wm.shell.splitscreen.SplitPickerPolicy.Availability
import com.android.wm.shell.sysui.KeyguardChangeListener
import com.android.wm.shell.sysui.ShellController
import com.android.wm.shell.transition.Transitions
import java.util.concurrent.Executor

/**
 * After a desk window is snapped to a half, offers the desk's other windows for the other half.
 * Holds no listener, icon or title unless the list is up. Runs on the Shell main thread.
 */
class DesktopSnapPicker @JvmOverloads constructor(
    private val context: Context,
    private val organizer: ShellTaskOrganizer,
    private val displays: DisplayController,
    private val repositories: DesktopUserRepositories,
    private val snapController: SnapController,
    private val transitions: Transitions,
    private val shellController: ShellController,
    private val keyguardManager: KeyguardManager,
    private val lockTaskChangeListener: LockTaskChangeListener,
    private val main: ShellExecutor,
    private val background: Executor,
    private val placer: Placer,
    private val panels: PanelFactory = PanelFactory { displayId, bounds, cancel, select, outside ->
        displays.getDisplayContext(displayId)
            ?.createWindowContext(LayoutParams.TYPE_APPLICATION_OVERLAY, null)
            ?.let {
                OverlayPanel(ContextThemeWrapper(it, android.R.style.Theme_DeviceDefault_DayNight),
                    bounds, cancel, select, outside)
            }
    },
    private val recentTaskIds: (userId: Int) -> List<Int> = { userId ->
        ActivityTaskManager.getInstance()
            .getRecentTasks(100, ActivityManager.RECENT_IGNORE_UNAVAILABLE, userId)
            .map { it.taskId }
    },
    private val loadApp: (task: RunningTaskInfo, order: Int) -> App? = { task, order ->
        loadTaskApp(context, task, order)
    },
) : Transitions.TransitionObserver, DisplayController.OnDisplaysChangedListener,
    KeyguardChangeListener {

    enum class Half {
        LEFT, RIGHT, TOP, BOTTOM;

        val opposite: Half
            get() = when (this) {
                LEFT -> RIGHT
                RIGHT -> LEFT
                TOP -> BOTTOM
                BOTTOM -> TOP
            }
    }

    fun interface Placer {
        /** [stillOffered] tells, when called, whether [half] can still take [task]. */
        fun place(task: RunningTaskInfo, half: Half, stillOffered: () -> Boolean)
    }

    interface Panel {
        fun show(apps: List<App>)
        fun contains(x: Int, y: Int): Boolean
        fun close()
    }

    fun interface PanelFactory {
        fun create(displayId: Int, bounds: Rect, cancel: () -> Unit, select: (App) -> Unit,
            outside: (Int, Int) -> Unit): Panel?
    }

    private data class Request(val taskId: Int, val userId: Int, val displayId: Int,
        val snapped: Half)

    private class Offer(val target: Rect, val tasks: List<RunningTaskInfo>) {
        val taskIds = tasks.map { it.taskId }.toSet()
    }

    private class Session(val request: Request, val offer: Offer) {
        var panel: Panel? = null
    }

    private var session: Session? = null
    private var generation = 0

    /** A snap of [taskId] to [snapped] has been requested. */
    fun onSnapped(taskId: Int, userId: Int, displayId: Int, snapped: Half) {
        dismiss()
        val request = Request(taskId, userId, displayId, snapped)
        val serial = generation
        // The window has not moved yet; its placement is read once the snap has finished.
        transitions.runOnIdle { if (serial == generation) open(request) }
    }

    fun dismiss() {
        generation++
        val current = session ?: return
        session = null
        transitions.unregisterObserver(this)
        displays.removeDisplayWindowListener(this)
        shellController.removeKeyguardChangeListener(this)
        current.panel?.close()
    }

    /** The events that dismiss arrive while their listener lists are being walked. */
    private fun dismissLater() {
        val current = session ?: return
        main.executeDelayed({ if (session === current) dismiss() }, 0)
    }

    private fun open(request: Request) {
        // Another window may have come to the front while the snap was running.
        if (!isTopWindow(request)) return
        val offer = offer(request) ?: return
        val current = Session(request, offer)
        session = current
        transitions.registerObserver(this)
        displays.addDisplayWindowListener(this)
        shellController.addKeyguardChangeListener(this)
        val userId = shellController.currentUserId
        background.execute {
            val apps = try {
                val recent = recentTaskIds(userId)
                offer.tasks
                    .sortedBy { task -> recent.indexOf(task.taskId).takeIf { it >= 0 } ?: recent.size }
                    .mapIndexedNotNull { order, task -> loadApp(task, order) }
            } catch (e: RuntimeException) {
                Log.w(TAG, "Unable to load desktop windows", e)
                emptyList()
            }
            main.execute { show(current, apps) }
        }
    }

    private fun show(current: Session, apps: List<App>) {
        if (session !== current) return
        val offer = offer(current.request)
        if (apps.isEmpty() || offer == null || offer.taskIds != current.offer.taskIds ||
            offer.target != current.offer.target) {
            dismiss()
            return
        }
        try {
            val panel = panels.create(current.request.displayId, offer.target,
                { if (session === current) dismiss() },
                { pick(current, it) },
                { x, y -> onOutsideTouch(current, x, y) })
            if (panel == null) {
                dismiss()
                return
            }
            current.panel = panel
            panel.show(apps)
        } catch (e: RuntimeException) {
            Log.w(TAG, "Unable to show desktop window picker", e)
            dismiss()
        }
    }

    private fun pick(current: Session, app: App) {
        if (session !== current) return
        val request = current.request
        val task = offer(request)?.tasks?.firstOrNull { it.taskId == app.recentTaskId }
        dismiss()
        if (task != null) {
            placer.place(task, request.snapped.opposite) {
                val now = offer(request, picked = task.taskId)
                now?.tasks?.any { it.taskId == task.taskId } == true
            }
        }
    }

    private fun onOutsideTouch(current: Session, x: Int, y: Int) {
        if (session === current && current.panel?.contains(x, y) == false) dismissLater()
    }

    private fun isTopWindow(request: Request): Boolean {
        val repository = repositories.getProfile(request.userId)
        val deskId = repository.getActiveDeskId(request.displayId) ?: return false
        return repository.getExpandedTasksIdsInDeskOrdered(deskId)
            .firstOrNull { !repository.isClosingTask(it) } == request.taskId
    }

    /**
     * What the other half can take right now, or null if there is nothing to offer. A [picked]
     * window on its way there does not count as occupying it.
     */
    private fun offer(request: Request, picked: Int? = null): Offer? {
        if (keyguardManager.isKeyguardLocked || lockTaskChangeListener.isTaskLocked ||
            !isCurrentUser(request.userId)) return null
        val repository = repositories.getProfile(request.userId)
        val deskId = repository.getActiveDeskId(request.displayId) ?: return null
        if (repository.getDeskIdForTask(request.taskId) != deskId) return null
        val layout = displays.getDisplayLayout(request.displayId) ?: return null
        val stable = Rect().also { layout.getStableBounds(it) }
        fun shown(id: Int) = !repository.isMinimizedTask(id) && !repository.isClosingTask(id)
        // Where the window really is: a snap can fail, and a new tile may not report success.
        val snapped = organizer.getRunningTaskInfo(request.taskId) ?: return null
        if (!shown(request.taskId) || !isInHalf(
                snapped.configuration.windowConfiguration.bounds, stable, request.snapped)) {
            return null
        }
        val target = otherHalf(request, stable)
        if (target.isEmpty) return null
        val tiled = when (request.snapped) {
            Half.LEFT -> repository.getRightTiledTask(deskId)
            Half.RIGHT -> repository.getLeftTiledTask(deskId)
            Half.TOP, Half.BOTTOM -> null
        }
        val others = repository.getActiveTaskIdsInDesk(deskId)
            .filter { it != request.taskId && !repository.isClosingTask(it) }
            .mapNotNull { organizer.getRunningTaskInfo(it) }
        if (others.any { it.taskId != picked && shown(it.taskId) && (it.taskId == tiled ||
                it.configuration.windowConfiguration.bounds == target) }) return null
        val resources = displays.getDisplayContext(request.displayId)?.resources ?: return null
        val tasks = others.filter {
            isCurrentUser(it.userId) && it.isResizeable &&
                fits(it, target, request.snapped, layout, resources)
        }
        return if (tasks.isEmpty()) null else Offer(target, tasks)
    }

    private fun isCurrentUser(userId: Int) =
        repositories.getUserIdForProfile(userId) == shellController.currentUserId

    private fun isInHalf(bounds: Rect, stable: Rect, half: Half): Boolean = when (half) {
        Half.LEFT -> bounds.left == stable.left && bounds.right < stable.right &&
            bounds.top == stable.top && bounds.bottom == stable.bottom
        Half.RIGHT -> bounds.right == stable.right && bounds.left > stable.left &&
            bounds.top == stable.top && bounds.bottom == stable.bottom
        Half.TOP -> bounds == calculateVerticalHalfBounds(stable, /* top= */ true)
        Half.BOTTOM -> bounds == calculateVerticalHalfBounds(stable, /* top= */ false)
    }

    private fun otherHalf(request: Request, stable: Rect): Rect = when (request.snapped) {
        Half.LEFT -> Rect(snapController.getRightSnapBoundsIfTiled(request.displayId))
        Half.RIGHT -> Rect(snapController.getLeftSnapBoundsIfTiled(request.displayId))
        Half.TOP -> calculateVerticalHalfBounds(stable, /* top= */ false)
        Half.BOTTOM -> calculateVerticalHalfBounds(stable, /* top= */ true)
    }

    private fun fits(task: RunningTaskInfo, target: Rect, snapped: Half, layout: DisplayLayout,
        resources: Resources): Boolean = when (snapped) {
        // Side by side, as for snapping itself, only the app's own minimum counts.
        Half.LEFT, Half.RIGHT ->
            task.minWidth <= target.width() && task.minHeight <= target.height()
        Half.TOP, Half.BOTTOM -> canSnapToVerticalHalf(layout, task, resources)
    }

    override fun onTransitionReady(transition: IBinder, info: TransitionInfo,
        startTransaction: SurfaceControl.Transaction,
        finishTransaction: SurfaceControl.Transaction) {
        // Any window opening, closing, moving or taking focus on the list's display; activity
        // changes inside a task stay.
        val displayId = session?.request?.displayId ?: return
        if (info.changes.any {
                val task = it.taskInfo
                task != null && (it.startDisplayId == displayId ||
                    it.endDisplayId == displayId || task.displayId == displayId)
            }
        ) {
            dismissLater()
        }
    }

    override fun onDisplayConfigurationChanged(displayId: Int, newConfig: Configuration) {
        dismissIfOn(displayId)
    }

    override fun onStableInsetsChanging(displayId: Int, oldLayout: DisplayLayout) {
        dismissIfOn(displayId)
    }

    override fun onDisplayRemoved(displayId: Int) {
        dismissIfOn(displayId)
    }

    override fun onFixedRotationStarted(displayId: Int, newRotation: Int) {
        dismissIfOn(displayId)
    }

    override fun onKeyguardVisibilityChanged(visible: Boolean, occluded: Boolean,
        animatingDismiss: Boolean) {
        if (visible) dismissLater()
    }

    private fun dismissIfOn(displayId: Int) {
        if (session?.request?.displayId == displayId) dismissLater()
    }

    /** The split picker's list in [bounds], plus a window that reports taps elsewhere. */
    private class OverlayPanel(
        context: Context,
        private val bounds: Rect,
        cancel: () -> Unit,
        select: (App) -> Unit,
        outside: (Int, Int) -> Unit,
    ) : Panel {
        private val windows = context.getSystemService(WindowManager::class.java)
        private val picker = SplitAppPicker(context, bounds, bounds, cancel, select,
            openWindows = true)
        private var watching = false
        private val watcher = object : View(context) {
            override fun onTouchEvent(event: MotionEvent): Boolean {
                if (event.actionMasked == MotionEvent.ACTION_OUTSIDE) {
                    outside(event.rawX.toInt(), event.rawY.toInt())
                }
                return false
            }
        }

        override fun show(apps: List<App>) {
            picker.show(bounds)
            picker.bind(apps)
            // Added last so it is above the list. Top left, where the zeroed coordinates of a
            // tap on another app's window cannot fall inside the list.
            val params = LayoutParams(1, 1, LayoutParams.TYPE_APPLICATION_OVERLAY,
                LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCHABLE or
                    LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT)
            params.gravity = Gravity.TOP or Gravity.LEFT
            params.privateFlags = params.privateFlags or LayoutParams.PRIVATE_FLAG_TRUSTED_OVERLAY
            params.setFitInsetsTypes(0)
            params.title = TAG
            windows.addView(watcher, params)
            watching = true
        }

        override fun contains(x: Int, y: Int) = picker.contains(x, y)

        override fun close() {
            picker.close()
            if (watching) windows.removeViewImmediate(watcher)
            watching = false
        }
    }

    private companion object {
        const val TAG = "DesktopSnapPicker"

        /** The split picker lists apps; here each entry stands for one task, by its task id. */
        fun loadTaskApp(context: Context, task: RunningTaskInfo, order: Int): App? {
            val component = task.baseIntent.component ?: task.baseActivity ?: return null
            val user = UserHandle.of(task.userId)
            val packages = context.createContextAsUser(user, 0).packageManager
            val info = try {
                packages.getActivityInfo(component, 0)
            } catch (e: PackageManager.NameNotFoundException) {
                Log.w(TAG, "No activity for task ${task.taskId}", e)
                return null
            }
            val label = task.taskDescription?.label?.takeIf { it.isNotBlank() }
                ?: info.loadLabel(packages).toString()
            return App(component, user, label,
                packages.getUserBadgedLabel(label, user).toString(),
                packages.getUserBadgedIcon(info.loadIcon(packages), user),
                Availability.AVAILABLE, task.taskId, order)
        }
    }
}
