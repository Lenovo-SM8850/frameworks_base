// SPDX-License-Identifier: Apache-2.0
package com.android.wm.shell.pinnedlayer.phone

import android.app.TaskInfo
import android.content.ComponentCallbacks
import android.content.Context
import android.content.ClipData
import android.content.ClipDescription
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.Rect
import android.icu.text.ListFormatter
import android.os.Binder
import android.os.Bundle
import android.os.UserHandle
import android.view.Display.DEFAULT_DISPLAY
import android.view.Gravity
import android.view.DragEvent
import android.view.View
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.WindowManagerPolicyConstants.NAV_BAR_MODE_GESTURAL
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import android.widget.FrameLayout
import android.widget.ImageView
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import com.android.wm.shell.R
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.common.DisplayLayout
import com.android.wm.shell.draganddrop.SidebarDragPolicy
import com.android.wm.shell.windowdecor.FloatingDismissTarget
import java.util.concurrent.Executor
import kotlin.math.abs
import kotlin.math.roundToInt

/** Small trusted Shell windows whose touch regions are limited to their visible handles. */
class FloatingMinimizeHandles(
    private val context: Context,
    private val displayController: DisplayController,
    private val state: FloatingMinimizeState,
    private val mainExecutor: Executor,
    private val backgroundExecutor: Executor,
    private val taskForId: (Int) -> TaskInfo?,
    private val onRestore: (Int) -> Unit,
    private val onClose: (Int) -> Unit,
    private val onEdgeDrop: (FloatingMinimizeState.Entry) -> Unit,
    private val canDragToSplit: (TaskInfo) -> Boolean = { false },
) {
    /** [view] is the touch area; it can reach further inward than the [icon] it contains. */
    private data class Handle(val view: FrameLayout, val icon: View,
        val params: WindowManager.LayoutParams) {
        // A view only reports attachment after its next traversal, so track it ourselves.
        var added = false
        var dragBounds: Rect? = null
        /** Overrides [dragBounds] while the dismiss target holds the handle. */
        var magnetBounds: Rect? = null
        var dragFramePending = false
        var docked = false
        var label: CharSequence = ""
        var reachLeft = 0
        var reachRight = 0
        /** How far [icon] extends left of the handle's own bounds. */
        var iconInset = 0
        var touched = false
        var fade: Runnable? = null
        /** The current touch no longer drives anything; reset by the next one. */
        var ignoreGesture = false
        var splitDragging = false
    }
    private val windowContext = context.createWindowContext(
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
    private val wm = windowContext.getSystemService(WindowManager::class.java)
    private val handles = mutableMapOf<Int, Handle>()
    /** Handles standing in for all windows of an edge, by whether that is the right one. */
    private val groups = mutableMapOf<Boolean, Handle>()
    private var opened: FloatingMinimizeState.OpenGroup? = null
    private var users = setOf(UserHandle.myUserId())
    private var visible = true
    private val stableBounds = Rect()
    private var displayWidth = 0
    private var layoutGeneration = 0
    private var dismissTarget: FloatingDismissTarget? = null
    private var draggedHandle: Handle? = null
    private val configuration = Configuration(windowContext.resources.configuration)

    init {
        windowContext.registerComponentCallbacks(object : ComponentCallbacks {
            override fun onConfigurationChanged(newConfig: Configuration) {
                val changed = Configuration(newConfig)
                mainExecutor.execute { refreshAppearance(changed) }
            }

            @Deprecated("Deprecated in ComponentCallbacks")
            override fun onLowMemory() {}
        })
        displayController.addDisplayWindowListener(
            object : DisplayController.OnDisplaysChangedListener {
                override fun onStableInsetsChanging(displayId: Int, oldLayout: DisplayLayout) {
                    if (displayId == DEFAULT_DISPLAY) update()
                }
            })
    }

    private fun refreshAppearance(newConfig: Configuration) {
        if (configuration.updateFrom(newConfig) and APPEARANCE_CHANGES == 0) return
        handles.forEach { (id, handle) -> taskForId(id)?.let { bind(it, handle) } }
        update()
    }

    private val handleSize: Int
        get() = windowContext.resources.getDimensionPixelSize(R.dimen.floating_minimize_handle_size)

    private fun wanted() = state.entries.values.filter {
        visible && it.userId in users && taskForId(it.taskId) != null
    }

    fun setUsers(userIds: Set<Int>) { users = userIds; update() }
    fun setVisible(value: Boolean) { visible = value; update() }
    fun setOccupied(bounds: Rect?) {
        if (state.occupied == bounds) return
        state.occupied = bounds
        update()
    }

    fun update() {
        val layout = displayController.getDisplayLayout(DEFAULT_DISPLAY) ?: return
        val stable = Rect().also { layout.getStableBounds(it) }
        if (stable.isEmpty) return
        if (stable != stableBounds || displayWidth != layout.width()) {
            stableBounds.set(stable)
            displayWidth = layout.width()
            layoutGeneration++
            draggedHandle?.let(::endDrag)
            handles.values.forEach { it.dragBounds = null }
        }
        val wanted = wanted()
        val shown = wanted.filter { it.shown }
        handles.keys.toList().filter { id -> shown.none { it.taskId == id } }.forEach { id ->
            handles.remove(id)?.let(::hide)
        }
        var arrangement = arrange(wanted)
        if (opened?.let(arrangement::keeps) == false && handles.values.none(::isBusy)) {
            clearOpened()
            arrangement = arrange(wanted)
        }
        shown.forEach { entry ->
            val task = taskForId(entry.taskId) ?: return@forEach
            val handle = handles.getOrPut(entry.taskId) { create(task) }
            if (!isBusy(handle)) {
                val group = opened?.takeIf {
                    it.right == entry.right && arrangement.isGrouped(entry)
                }
                if (group == null && arrangement.isGrouped(entry)) {
                    hide(handle)
                    return@forEach
                }
                setFront(handle, group?.taskIds?.first() == entry.taskId)
            }
            val resting = arrangement.bounds.getValue(entry.taskId)
            if (handle.dragBounds == null) {
                setReach(handle, resting, arrangement.touch.getValue(entry.taskId))
            }
            show(handle, handle.magnetBounds
                ?: handle.dragBounds?.let { state.visibleDragBounds(it, handle.docked, stable) }
                ?: resting)
        }
        for (right in listOf(false, true)) {
            val members = arrangement.shown(right)
            if (members.isEmpty() || opened?.right == right) {
                groups.remove(right)?.let(::hide)
                continue
            }
            val handle = groups.getOrPut(right) { createGroup(right) }
            bindGroup(handle, right, members)
            val id = FloatingMinimizeState.groupId(right)
            val resting = arrangement.bounds.getValue(id)
            setReach(handle, resting, arrangement.touch.getValue(id))
            show(handle, resting)
        }
    }

    private fun setReach(handle: Handle, resting: Rect, touch: Rect) {
        handle.reachLeft = resting.left - touch.left
        handle.reachRight = touch.right - resting.right
    }

    private fun show(handle: Handle, bounds: Rect) {
        if (handle.added) {
            place(handle, bounds)
        } else {
            setBounds(handle, bounds)
            wm.addView(handle.view, handle.params)
            handle.added = true
            wake(handle)
        }
    }

    private fun hide(handle: Handle) {
        if (!handle.added) return
        handle.added = false
        handle.touched = false
        if (draggedHandle === handle) endDrag(handle)
        handle.view.removeCallbacks(handle.fade)
        wm.removeViewImmediate(handle.view)
    }

    /** Whether a touch or a system drag still needs the window of [handle]. */
    private fun isBusy(handle: Handle) = handle.splitDragging || draggedHandle === handle ||
        handle.dragBounds != null

    /** The first window of an opened group also receives Back and touches outside the group. */
    private fun setFront(handle: Handle, front: Boolean) {
        val flags = if (front) FRONT_FLAGS else FLAGS
        if (handle.params.flags == flags) return
        // Back is registered while attaching, so the window has to be added again.
        hide(handle)
        handle.params.flags = flags
    }

    private fun openGroup(right: Boolean) {
        val taskIds = arrange(wanted()).shown(right).map { it.taskId }
        if (taskIds.isEmpty()) return
        opened = FloatingMinimizeState.OpenGroup(right, taskIds)
        update()
        handles[taskIds.first()]?.view?.let { it.post { it.requestAccessibilityFocus() } }
    }

    private fun closeGroup() {
        if (opened == null || handles.values.any(::isBusy)) return
        clearOpened()
        update()
    }

    private fun clearOpened() {
        if (opened == null) return
        opened = null
        // Handles that stay on the edge start fading again.
        handles.values.filter { it.added }.forEach(::wake)
    }

    private fun isOpen(taskId: Int) = opened?.taskIds?.contains(taskId) == true

    private fun area(): FloatingMinimizeState.Area {
        val resources = windowContext.resources
        return FloatingMinimizeState.Area(stableBounds, displayWidth, handleSize,
            resources.getDimensionPixelSize(R.dimen.floating_minimize_handle_peek),
            resources.getDimensionPixelSize(R.dimen.floating_minimize_handle_gap),
            resources.getInteger(com.android.internal.R.integer.config_navBarInteractionMode) ==
                NAV_BAR_MODE_GESTURAL)
    }

    private fun arrange(entries: List<FloatingMinimizeState.Entry>) = state.arrange(entries, area(),
        windowContext.resources.getDimensionPixelSize(R.dimen.floating_minimize_handle_touch_reach),
        opened)

    /** Where the handle of [taskId] rests, or will rest once shown; null while handles are hidden. */
    fun getBounds(taskId: Int): Rect? {
        val wanted = wanted()
        if (stableBounds.isEmpty || wanted.none { it.taskId == taskId }) return null
        return arrange(wanted).bounds[taskId]
    }

    /** Puts the icon at [bounds]; returns whether the window around it changed. */
    private fun setBounds(handle: Handle, bounds: Rect): Boolean {
        val params = handle.params
        val left = bounds.left - handle.reachLeft
        val width = handle.reachLeft + bounds.width() + handle.reachRight
        handle.icon.translationX = (handle.reachLeft - handle.iconInset).toFloat()
        if (params.x == left && params.y == bounds.top &&
            params.width == width && params.height == bounds.height()) return false
        params.x = left
        params.y = bounds.top
        params.width = width
        params.height = bounds.height()
        return true
    }

    private fun place(handle: Handle, bounds: Rect) {
        if (handle.added && setBounds(handle, bounds)) {
            wm.updateViewLayout(handle.view, handle.params)
        }
    }

    /** Shows the handle fully; an edge handle fades again once it was left alone for a while. */
    private fun wake(handle: Handle) {
        handle.view.removeCallbacks(handle.fade)
        handle.icon.animate().cancel()
        handle.icon.alpha = 1f
        handle.view.postDelayed(handle.fade, FADE_DELAY_MS)
    }

    /** Moves only the dragged handle, at most once per frame; the others repack on release. */
    private fun scheduleDragFrame(handle: Handle) {
        if (handle.dragFramePending) return
        handle.dragFramePending = true
        handle.view.postOnAnimation {
            handle.dragFramePending = false
            val bounds = handle.magnetBounds ?: handle.dragBounds?.let {
                state.visibleDragBounds(it, handle.docked, stableBounds)
            }
            bounds?.let { place(handle, it) }
        }
    }

    /** Offers the dismiss target for a drag that starts at [bounds] under the pointer of [event]. */
    private fun beginDismissDrag(taskId: Int, handle: Handle, event: MotionEvent, bounds: Rect) {
        val target = dismissTarget
            ?: FloatingDismissTarget(windowContext).also { dismissTarget = it }
        // Another touch may have started dragging since this one went down.
        supersedeDrag()
        draggedHandle = handle
        val down = MotionEvent.obtain(event).apply { action = MotionEvent.ACTION_DOWN }
        target.begin(down, bounds, handle.view.viewRootImpl?.surfaceControl, { moved ->
            handle.magnetBounds = moved
            scheduleDragFrame(handle)
        }) {
            endDrag(handle)
            onClose(taskId)
        }
        down.recycle()
    }

    /** Whether the dismiss target took [event]; otherwise the handle follows the pointer. */
    private fun offerToDismissTarget(handle: Handle, event: MotionEvent): Boolean {
        val current = handle.dragBounds ?: return false
        val taken = dismissTarget?.onMotionEvent(event,
            state.visibleDragBounds(current, handle.docked, stableBounds)) == true
        if (!taken) handle.magnetBounds = null
        return taken
    }

    /** Sends the handle that owns the dismiss target home and ignores the rest of its touch. */
    private fun supersedeDrag() {
        draggedHandle?.let {
            it.ignoreGesture = true
            endDrag(it)
            update()
        }
    }

    private fun endDrag(handle: Handle) {
        // The dismiss target may already belong to another handle's drag.
        if (draggedHandle === handle) {
            draggedHandle = null
            dismissTarget?.cancel()
        }
        handle.dragBounds = null
        handle.magnetBounds = null
    }

    /** A window for [icon]; [expand] makes it a collapsed group for accessibility services. */
    private fun createWindow(icon: View, title: String, canFade: () -> Boolean,
        expand: (() -> Unit)? = null): Handle {
        val params = WindowManager.LayoutParams(handleSize, handleSize,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, FLAGS,
            PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            token = Binder()
            setTitle(title)
            packageName = context.packageName
            setTrustedOverlay()
            // Handles must not use up the Back exclusion that apps and the edge bar share.
            privateFlags = privateFlags or
                WindowManager.LayoutParams.SYSTEM_FLAG_SHOW_FOR_ALL_USERS or
                WindowManager.LayoutParams.PRIVATE_FLAG_UNRESTRICTED_GESTURE_EXCLUSION
            setFitInsetsTypes(0)
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
        val view = object : FrameLayout(windowContext) {
            private val back = OnBackInvokedCallback { closeGroup() }

            override fun onAttachedToWindow() {
                super.onAttachedToWindow()
                if (params.flags != FRONT_FLAGS) return
                findOnBackInvokedDispatcher()?.registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT, back)
            }

            override fun onDetachedFromWindow() {
                findOnBackInvokedDispatcher()?.unregisterOnBackInvokedCallback(back)
                super.onDetachedFromWindow()
            }

            override fun onCloseSystemDialogs(reason: String?) {
                closeGroup()
            }
        }
        icon.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        view.addView(icon, FrameLayout.LayoutParams(handleSize, handleSize,
            Gravity.TOP or Gravity.LEFT))
        view.isClickable = true
        val handle = Handle(view, icon, params)
        handle.fade = Runnable {
            if (!handle.touched && !view.isHovered && !view.isAccessibilityFocused && canFade()) {
                icon.animate().alpha(RESTING_ALPHA).setDuration(FADE_DURATION_MS)
            }
        }
        view.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            v.systemGestureExclusionRects = listOf(Rect(0, 0, v.width, v.height))
        }
        view.setOnHoverListener { _, event ->
            if (event.actionMasked != MotionEvent.ACTION_HOVER_MOVE) wake(handle)
            false
        }
        view.accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun sendAccessibilityEvent(host: View, eventType: Int) {
                super.sendAccessibilityEvent(host, eventType)
                if (eventType == AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED ||
                    eventType == AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUS_CLEARED) {
                    wake(handle)
                }
            }

            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                if (expand != null) info.addAction(AccessibilityAction.ACTION_EXPAND)
            }

            override fun performAccessibilityAction(host: View, action: Int, args: Bundle?): Boolean {
                if (expand == null || action != AccessibilityNodeInfo.ACTION_EXPAND) {
                    return super.performAccessibilityAction(host, action, args)
                }
                expand()
                return true
            }
        }
        return handle
    }

    private fun createGroup(right: Boolean): Handle {
        val handle = createWindow(FrameLayout(windowContext),
            "Floating window handles ${if (right) "right" else "left"}", canFade = { true },
            expand = { openGroup(right) })
        handle.view.setOnClickListener { openGroup(right) }
        handle.view.setOnTouchListener { _, event ->
            trackTouch(handle, event)
            false
        }
        return handle
    }

    /** Stacks the latest handles of [members], the newest one in front at the handle's bounds. */
    private fun bindGroup(handle: Handle, right: Boolean,
        members: List<FloatingMinimizeState.Entry>) {
        val size = handleSize
        val step = windowContext.resources.getDimensionPixelSize(R.dimen.floating_minimize_handle_gap)
        val taskIds = members.map { it.taskId }
        val stack = state.entries.keys.filter { it in taskIds }.takeLast(MAX_STACKED_ICONS)
        val span = step * stack.lastIndex
        val container = handle.icon as FrameLayout
        container.layoutParams = container.layoutParams.also {
            it.width = size + span
            it.height = size
        }
        handle.iconInset = if (right) span else 0
        container.removeAllViews()
        stack.forEachIndexed { index, taskId ->
            val behind = step * (stack.lastIndex - index)
            val icon = ImageView(windowContext)
            container.addView(icon, FrameLayout.LayoutParams(size, size,
                Gravity.TOP or Gravity.LEFT))
            style(icon)
            // The handle of the window itself keeps its own drawable instance.
            (handles[taskId]?.icon as? ImageView)?.drawable?.let {
                icon.setImageDrawable(
                    it.constantState?.newDrawable(windowContext.resources) ?: it)
            }
            icon.translationX = (if (right) span - behind else behind).toFloat()
        }
        val names = ListFormatter.getInstance(windowContext.resources.configuration.locales[0])
            .format(taskIds.mapNotNull { handles[it]?.label })
        handle.view.contentDescription =
            "${windowContext.getString(R.string.floating_window_handle)}, $names"
    }

    private fun trackTouch(handle: Handle, event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                handle.touched = true
                wake(handle)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                handle.touched = false
                wake(handle)
            }
        }
    }

    /** Whether [event], which may have landed in another window, hit a handle of the open group. */
    private fun hitsOpenGroup(event: MotionEvent): Boolean =
        opened?.taskIds.orEmpty().mapNotNull { handles[it]?.params }.any {
            Rect(it.x, it.y, it.x + it.width, it.y + it.height)
                .contains(event.rawX.toInt(), event.rawY.toInt())
        }

    private fun create(task: TaskInfo): Handle {
        val icon = ImageView(windowContext)
        val handle = createWindow(icon, "Floating window handle ${task.taskId}", canFade = {
            state.entries[task.taskId]?.fractionX == null && !isOpen(task.taskId)
        })
        val view = handle.view
        val params = handle.params
        view.setOnClickListener { onRestore(task.taskId) }
        var startX = 0f
        var startY = 0f
        icon.setImageDrawable(windowContext.getDrawable(android.R.drawable.sym_def_app_icon))
        setLabel(handle, task.baseActivity?.packageName.orEmpty())
        bind(task, handle)
        var startLeft = 0
        var startTop = 0
        var startGeneration = 0
        var dragging = false
        view.setOnDragListener { _, event ->
            when (event.action) {
                DragEvent.ACTION_DRAG_STARTED -> handle.splitDragging
                DragEvent.ACTION_DRAG_ENDED -> {
                    if (handle.splitDragging) {
                        handle.splitDragging = false
                        view.alpha = 1f
                        wake(handle)
                        handle.dragBounds = null
                        clearOpened()
                        update()
                    }
                    true
                }
                else -> false
            }
        }
        val slop = ViewConfiguration.get(windowContext).scaledTouchSlop
        fun requestedBounds(event: MotionEvent): Rect {
            val dx = (event.rawX - startX).roundToInt()
            val entry = state.entries[task.taskId]
            val escapeDistance = windowContext.resources.getDimensionPixelSize(
                R.dimen.floating_minimize_handle_escape_distance)
            if (handle.docked && entry != null && state.leavesEdge(entry, dx, escapeDistance)) {
                handle.docked = false
            }
            val size = handleSize
            return state.dragBounds(Rect(startLeft, startTop, startLeft + size, startTop + size),
                dx, (event.rawY - startY).roundToInt(), handle.docked)
        }
        view.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_OUTSIDE) {
                if (!hitsOpenGroup(event)) closeGroup()
                return@setOnTouchListener true
            }
            trackTouch(handle, event)
            if (task.taskId !in state.entries) return@setOnTouchListener false
            if (event.actionMasked != MotionEvent.ACTION_DOWN && handle.ignoreGesture) {
                return@setOnTouchListener true
            }
            if (event.actionMasked != MotionEvent.ACTION_DOWN && startGeneration != layoutGeneration) {
                handle.dragBounds = null
                return@setOnTouchListener true
            }
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    // A new touch wins over a handle still flying into the dismiss target.
                    supersedeDrag()
                    handle.ignoreGesture = false
                    startX = event.rawX; startY = event.rawY
                    startLeft = params.x + handle.reachLeft; startTop = params.y
                    startGeneration = layoutGeneration; dragging = false
                    handle.docked = state.entries.getValue(task.taskId).fractionX == null &&
                        !isOpen(task.taskId)
                }
                MotionEvent.ACTION_MOVE -> {
                    val wasDragging = dragging
                    dragging = dragging || abs(event.rawX - startX) > slop || abs(event.rawY - startY) > slop
                    if (dragging && !wasDragging && canDragToSplit(task)) {
                        val intent = Intent().putExtra(Intent.EXTRA_TASK_ID, task.taskId)
                            .putExtra(Intent.EXTRA_USER, UserHandle.of(task.userId))
                            .putExtra(SidebarDragPolicy.EXTRA_MINIMIZED_TASK_DRAG, true)
                        val data = ClipData(handle.label, arrayOf(ClipDescription.MIMETYPE_APPLICATION_TASK),
                            ClipData.Item(intent))
                        handle.splitDragging = true
                        val started = try {
                            view.startDragAndDrop(data, View.DragShadowBuilder(icon), null,
                                View.DRAG_FLAG_GLOBAL or View.DRAG_FLAG_OPAQUE)
                        } catch (e: RuntimeException) { false }
                        if (started) {
                            view.alpha = 0f
                        } else {
                            handle.splitDragging = false
                            // A failed split drag must not turn into a move or a dismissal.
                            handle.ignoreGesture = true
                        }
                    }
                    if (dragging && !handle.splitDragging && !handle.ignoreGesture) {
                        handle.dragBounds = requestedBounds(event)
                        if (!wasDragging) {
                            beginDismissDrag(task.taskId, handle, event,
                                Rect(startLeft, startTop, startLeft + handleSize,
                                    startTop + handleSize).apply {
                                    offset((event.rawX - startX).roundToInt(),
                                        (event.rawY - startY).roundToInt())
                                })
                        }
                        offerToDismissTarget(handle, event)
                        scheduleDragFrame(handle)
                    }
                }
                MotionEvent.ACTION_UP -> if (!handle.splitDragging) {
                    if (dragging) {
                        val requested = requestedBounds(event)
                        handle.dragBounds = requested
                        if (offerToDismissTarget(handle, event)) return@setOnTouchListener true
                        endDrag(handle)
                        val resources = windowContext.resources
                        val area = area()
                        val others = state.placed(wanted().filter { it.taskId != task.taskId }, area)
                        val onEdge = state.drop(task.taskId, requested, others, area.stable,
                            area.displayWidth, area.size, area.peek, area.gap,
                            resources.getDimensionPixelSize(R.dimen.floating_minimize_handle_snap_distance))
                        if (onEdge) onEdgeDrop(state.entries.getValue(task.taskId))
                        clearOpened()
                        update()
                    } else view.performClick()
                }
                MotionEvent.ACTION_CANCEL -> if (!handle.splitDragging) {
                    endDrag(handle)
                    update()
                }
            }
            true
        }
        return handle
    }

    /** Applies themed resources now and replaces the icon and label once they are loaded. */
    private fun bind(task: TaskInfo, handle: Handle) {
        val image = handle.icon as ImageView
        style(image)
        setLabel(handle, handle.label)
        val taskId = task.taskId
        val user = UserHandle.of(task.userId)
        val info = task.topActivityInfo?.applicationInfo
        val title = task.taskDescription?.label?.takeIf { it.isNotBlank() }
        backgroundExecutor.execute {
            val packageManager = try {
                context.createContextAsUser(user, 0).packageManager
            } catch (e: IllegalStateException) {
                // The user is gone, and its handles go with it.
                return@execute
            }
            val icon = try { info?.loadIcon(packageManager) } catch (e: Exception) { null }
            val label = title ?: info?.loadLabel(packageManager)
            mainExecutor.execute {
                if (handles[taskId] !== handle) return@execute
                icon?.let(image::setImageDrawable)
                label?.let { setLabel(handle, it) }
                // The handle of a closed group shows the icons and names of its windows.
                if (!handle.added) update()
            }
        }
    }

    private fun style(icon: ImageView) {
        val resources = windowContext.resources
        val size = handleSize
        val padding = resources.getDimensionPixelSize(R.dimen.floating_minimize_handle_padding)
        icon.apply {
            layoutParams = layoutParams.also {
                it.width = size
                it.height = size
            }
            background = windowContext.getDrawable(R.drawable.floating_minimize_handle_background)
            elevation = resources.getDimension(R.dimen.floating_minimize_handle_elevation)
            setPadding(padding, padding, padding, padding)
        }
    }

    private fun setLabel(handle: Handle, label: CharSequence) {
        handle.label = label
        handle.view.contentDescription =
            windowContext.getString(R.string.floating_window_restore, label)
    }

    private companion object {
        const val FADE_DELAY_MS = 3000L
        const val FADE_DURATION_MS = 300L
        const val RESTING_ALPHA = .6f
        const val MAX_STACKED_ICONS = 3

        const val FLAGS = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
        /** Keeps the keyboard of the window behind, which loses focus while a group is open. */
        const val FRONT_FLAGS = FLAGS and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv() or
            WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM or
            WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH

        const val APPEARANCE_CHANGES = ActivityInfo.CONFIG_LOCALE or
            ActivityInfo.CONFIG_LAYOUT_DIRECTION or ActivityInfo.CONFIG_UI_MODE or
            ActivityInfo.CONFIG_DENSITY or ActivityInfo.CONFIG_ASSETS_PATHS
    }
}
