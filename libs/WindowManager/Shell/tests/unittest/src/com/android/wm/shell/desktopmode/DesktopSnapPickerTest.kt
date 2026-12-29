// SPDX-License-Identifier: Apache-2.0

package com.android.wm.shell.desktopmode

import android.app.ActivityManager
import android.app.ActivityManager.RunningTaskInfo
import android.app.KeyguardManager
import android.content.ComponentName
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.os.IBinder
import android.os.UserHandle
import android.view.Display.DEFAULT_DISPLAY
import android.view.Display.INVALID_DISPLAY
import android.view.SurfaceControl
import android.view.WindowManager.TRANSIT_CHANGE
import android.window.TransitionInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.TestShellExecutor
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.common.DisplayLayout
import com.android.wm.shell.common.LockTaskChangeListener
import com.android.wm.shell.desktopmode.DesktopSnapPicker.Half
import com.android.wm.shell.desktopmode.DesktopTestHelpers.createFreeformTask
import com.android.wm.shell.desktopmode.data.DesktopRepository
import com.android.wm.shell.shared.desktopmode.FakeDesktopConfig
import com.android.wm.shell.shared.desktopmode.FakeDesktopState
import com.android.wm.shell.splitscreen.SplitPickerController.App
import com.android.wm.shell.splitscreen.SplitPickerPolicy.Availability
import com.android.wm.shell.sysui.ShellController
import com.android.wm.shell.transition.Transitions
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.TestScope
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

/** Tests for [DesktopSnapPicker]. */
@SmallTest
@RunWith(AndroidJUnit4::class)
class DesktopSnapPickerTest : ShellTestCase() {

    private val organizer = mock<ShellTaskOrganizer>()
    private val displays = mock<DisplayController>()
    private val displayLayout = mock<DisplayLayout>()
    private val displayContext = mock<Context>()
    private val resources = mock<Resources>()
    private val snapController = mock<SnapController>()
    private val transitions = mock<Transitions>()
    private val shellController = mock<ShellController>()
    private val keyguardManager = mock<KeyguardManager>()
    private val lockTaskChangeListener = mock<LockTaskChangeListener>()
    private val main = TestShellExecutor()
    private val background = TestShellExecutor()

    private val user = ActivityManager.getCurrentUser()
    private var stable = LANDSCAPE
    private var recents = emptyList<Int>()
    private val panels = mutableListOf<FakePanel>()
    private val placed = mutableListOf<Pair<Int, Half>>()
    private val placeChecks = mutableListOf<() -> Boolean>()

    private lateinit var repository: DesktopRepository
    private lateinit var picker: DesktopSnapPicker

    @Before
    fun setUp() {
        whenever(shellController.currentUserId).thenReturn(user)
        doAnswer { (it.arguments[0] as Rect).set(stable) }
            .whenever(displayLayout).getStableBounds(any())
        whenever(displayLayout.isLandscape).thenAnswer { stable.width() > stable.height() }
        whenever(displays.getDisplayLayout(DEFAULT_DISPLAY)).thenReturn(displayLayout)
        whenever(displays.getDisplayContext(DEFAULT_DISPLAY)).thenReturn(displayContext)
        whenever(displayContext.resources).thenReturn(resources)
        whenever(resources.getDimensionPixelSize(any())).thenReturn(100)
        whenever(snapController.getLeftSnapBoundsIfTiled(DEFAULT_DISPLAY)).thenReturn(LEFT)
        whenever(snapController.getRightSnapBoundsIfTiled(DEFAULT_DISPLAY)).thenReturn(RIGHT)
        doAnswer { (it.arguments[0] as Runnable).run() }
            .whenever(transitions).runOnIdle(any())

        val testScope = TestScope()
        val repositories =
            DesktopUserRepositories(
                shellInit = mock(),
                shellController = shellController,
                persistentRepository = mock(),
                repositoryInitializer = mock(),
                mainCoroutineScope = testScope,
                bgCoroutineScope = testScope.backgroundScope,
                userManager = mock(),
                desktopState = FakeDesktopState(),
                desktopConfig = FakeDesktopConfig(),
            )
        repository = repositories.getProfile(user)
        repository.addDesk(DEFAULT_DISPLAY, DESK)
        repository.addDesk(DEFAULT_DISPLAY, OTHER_DESK)
        repository.setActiveDesk(DEFAULT_DISPLAY, DESK)

        picker =
            DesktopSnapPicker(
                context = mock(),
                organizer = organizer,
                displays = displays,
                repositories = repositories,
                snapController = snapController,
                transitions = transitions,
                shellController = shellController,
                keyguardManager = keyguardManager,
                lockTaskChangeListener = lockTaskChangeListener,
                main = main,
                background = background,
                placer = { task, half, stillOffered ->
                    placed += task.taskId to half
                    placeChecks += stillOffered
                },
                panels = { displayId, bounds, cancel, select, outside ->
                    FakePanel(displayId, Rect(bounds), cancel, select, outside)
                        .also { panels += it }
                },
                recentTaskIds = { recents },
                loadApp = { task, order ->
                    App(ComponentName("test", "Window${task.taskId}"), UserHandle.of(task.userId),
                        "Window", "Window", ColorDrawable(), Availability.AVAILABLE,
                        task.taskId, order)
                },
            )
    }

    @Test
    fun leftSnap_offersRightHalf() = assertOffered(Half.LEFT, LEFT, RIGHT)

    @Test
    fun rightSnap_offersLeftHalf() = assertOffered(Half.RIGHT, RIGHT, LEFT)

    @Test
    fun topSnap_offersBottomHalf() {
        stable = PORTRAIT
        assertOffered(Half.TOP, TOP, BOTTOM)
    }

    @Test
    fun bottomSnap_offersTopHalf() {
        stable = PORTRAIT
        assertOffered(Half.BOTTOM, BOTTOM, TOP)
    }

    @Test
    fun windows_areListedMostRecentFirst() {
        addTask(SNAPPED, LEFT)
        addTask(OTHER, FLOATING)
        addTask(THIRD, FLOATING)
        recents = listOf(SNAPPED, THIRD, OTHER)

        snap(Half.LEFT)

        val apps = panels.single().apps
        assertThat(apps.map { it.recentTaskId }).containsExactly(THIRD, OTHER).inOrder()
        assertThat(apps.map { it.recentOrder }).containsExactly(0, 1).inOrder()
    }

    @Test
    fun minimizedWindow_isOffered() {
        addTask(SNAPPED, LEFT)
        addTask(OTHER, FLOATING)
        repository.minimizeTaskInDesk(DEFAULT_DISPLAY, DESK, OTHER)

        snap(Half.LEFT)

        assertThat(panels.single().apps.map { it.recentTaskId }).containsExactly(OTHER)
    }

    @Test
    fun otherHalfTiled_notShown() {
        addTask(SNAPPED, LEFT)
        addTask(OTHER, FLOATING)
        addTask(THIRD, FLOATING)
        repository.addRightTiledTaskToDesk(DEFAULT_DISPLAY, THIRD, DESK)

        snap(Half.LEFT)

        assertNotShown()
    }

    @Test
    fun windowAlreadyInOtherHalf_notShown() {
        stable = PORTRAIT
        addTask(SNAPPED, TOP)
        addTask(OTHER, FLOATING)
        addTask(THIRD, BOTTOM)

        snap(Half.TOP)

        assertNotShown()
    }

    @Test
    fun noOtherWindow_notShown() {
        addTask(SNAPPED, LEFT)

        snap(Half.LEFT)

        assertNotShown()
    }

    @Test
    fun otherWindowTooWide_notShown() {
        addTask(SNAPPED, LEFT)
        addTask(OTHER, FLOATING).minWidth = RIGHT.width() + 1

        snap(Half.LEFT)

        assertNotShown()
    }

    @Test
    fun otherWindowTooTallForVerticalHalf_notShown() {
        stable = PORTRAIT
        addTask(SNAPPED, TOP)
        addTask(OTHER, FLOATING).minHeight = BOTTOM.height() + 1

        snap(Half.TOP)

        assertNotShown()
    }

    @Test
    fun otherWindowOnAnotherDesk_notShown() {
        addTask(SNAPPED, LEFT)
        addTask(OTHER, FLOATING, deskId = OTHER_DESK)

        snap(Half.LEFT)

        assertNotShown()
    }

    @Test
    fun otherWindowOfAnotherUser_notShown() {
        addTask(SNAPPED, LEFT)
        addTask(OTHER, FLOATING, userId = user + 10)

        snap(Half.LEFT)

        assertNotShown()
    }

    @Test
    fun otherWindowClosing_notShown() {
        addTask(SNAPPED, LEFT)
        addTask(OTHER, FLOATING)
        repository.addClosingTask(DEFAULT_DISPLAY, DESK, OTHER)

        snap(Half.LEFT)

        assertNotShown()
    }

    @Test
    fun snapWithoutEffect_notShown() {
        addTask(SNAPPED, FLOATING)
        addTask(OTHER, FLOATING)

        snap(Half.LEFT)

        assertNotShown()
    }

    @Test
    fun keyguardLocked_notShown() {
        addPair()
        whenever(keyguardManager.isKeyguardLocked).thenReturn(true)

        snap(Half.LEFT)

        assertNotShown()
    }

    @Test
    fun lockTask_notShown() {
        addPair()
        whenever(lockTaskChangeListener.isTaskLocked).thenReturn(true)

        snap(Half.LEFT)

        assertNotShown()
    }

    @Test
    fun pick_placesOnceInOppositeHalfAndCloses() {
        val panel = showList()
        val app = panel.apps.single()

        panel.select(app)
        panel.select(app)

        assertThat(placed).containsExactly(OTHER to Half.RIGHT)
        assertClosed(panel)
    }

    @Test
    fun pickedWindow_staysPlaceableWhileNothingElseChanges() {
        pick()
        // Restoring the window may put it right where it is going.
        addTask(OTHER, RIGHT)

        assertThat(placeChecks.single()()).isTrue()
    }

    @Test
    fun snappedWindowMovedBeforePlacing_notPlaceable() {
        pick()
        addTask(SNAPPED, FLOATING)

        assertThat(placeChecks.single()()).isFalse()
    }

    @Test
    fun otherHalfTakenBeforePlacing_notPlaceable() {
        pick()
        addTask(THIRD, RIGHT)

        assertThat(placeChecks.single()()).isFalse()
    }

    @Test
    fun deskLeftBeforePlacing_notPlaceable() {
        pick()
        repository.setActiveDesk(DEFAULT_DISPLAY, OTHER_DESK)

        assertThat(placeChecks.single()()).isFalse()
    }

    @Test
    fun anotherWindowBroughtToFrontBeforeIdle_notShown() {
        var idle: Runnable? = null
        doAnswer { idle = it.arguments[0] as Runnable }.whenever(transitions).runOnIdle(any())
        addPair()
        bringToFront(SNAPPED)
        picker.onSnapped(SNAPPED, user, DEFAULT_DISPLAY, Half.LEFT)
        bringToFront(OTHER)

        idle!!.run()
        background.flushAll()
        main.flushAll()

        assertNotShown()
    }

    @Test
    fun transitionOnAnotherDisplay_keepsList() {
        val panel = showList()

        transition(createFreeformTask(displayId = SECOND_DISPLAY, taskId = THIRD))

        assertThat(panel.closed).isFalse()
    }

    @Test
    fun windowLeavingForAnotherDisplay_closes() {
        val panel = showList()

        transition(createFreeformTask(displayId = SECOND_DISPLAY, taskId = THIRD),
            startDisplayId = DEFAULT_DISPLAY, endDisplayId = SECOND_DISPLAY)

        assertClosed(panel)
    }

    @Test
    fun replacedPanelCallbacks_keepNewList() {
        val first = showList()
        snap(Half.LEFT)

        first.cancel()
        first.outside(LEFT.centerX(), LEFT.centerY())
        main.flushAll()

        assertThat(panels.last().closed).isFalse()
    }

    @Test
    fun cancel_closes() {
        val panel = showList()

        panel.cancel()

        assertClosed(panel)
        assertThat(placed).isEmpty()
    }

    @Test
    fun dismiss_closes() {
        val panel = showList()

        picker.dismiss()

        assertClosed(panel)
    }

    @Test
    fun transitionWithTaskChange_closes() {
        val panel = showList()

        transition(createFreeformTask(taskId = THIRD))

        assertClosed(panel)
    }

    @Test
    fun transitionWithoutTaskChange_keepsList() {
        val panel = showList()

        transition(task = null)

        assertThat(panel.closed).isFalse()
    }

    @Test
    fun displayConfigurationChange_closes() {
        val panel = showList()

        picker.onDisplayConfigurationChanged(DEFAULT_DISPLAY, Configuration())
        main.flushAll()

        assertClosed(panel)
    }

    @Test
    fun stableInsetsChange_closes() {
        val panel = showList()

        picker.onStableInsetsChanging(DEFAULT_DISPLAY, displayLayout)
        main.flushAll()

        assertClosed(panel)
    }

    @Test
    fun fixedRotation_closes() {
        val panel = showList()

        picker.onFixedRotationStarted(DEFAULT_DISPLAY, /* newRotation= */ 1)
        main.flushAll()

        assertClosed(panel)
    }

    @Test
    fun displayRemoved_closes() {
        val panel = showList()

        picker.onDisplayRemoved(DEFAULT_DISPLAY)
        main.flushAll()

        assertClosed(panel)
    }

    @Test
    fun eventsOfAnotherDisplay_keepList() {
        val panel = showList()

        picker.onDisplayConfigurationChanged(SECOND_DISPLAY, Configuration())
        picker.onStableInsetsChanging(SECOND_DISPLAY, displayLayout)
        picker.onFixedRotationStarted(SECOND_DISPLAY, /* newRotation= */ 1)
        picker.onDisplayRemoved(SECOND_DISPLAY)
        main.flushAll()

        assertThat(panel.closed).isFalse()
    }

    @Test
    fun keyguardShowing_closes() {
        val panel = showList()

        picker.onKeyguardVisibilityChanged(/* visible= */ false, false, false)
        main.flushAll()
        assertThat(panel.closed).isFalse()
        picker.onKeyguardVisibilityChanged(/* visible= */ true, false, false)
        main.flushAll()

        assertClosed(panel)
    }

    @Test
    fun outsideTouch_closesOnlyOutsideList() {
        val panel = showList()

        panel.outside(RIGHT.centerX(), RIGHT.centerY())
        main.flushAll()
        assertThat(panel.closed).isFalse()
        panel.outside(LEFT.centerX(), LEFT.centerY())
        main.flushAll()

        assertClosed(panel)
    }

    @Test
    fun newSnap_replacesList() {
        val first = showList()

        snap(Half.LEFT)

        assertThat(first.closed).isTrue()
        assertThat(panels).hasSize(2)
        assertThat(panels.last().closed).isFalse()
    }

    @Test
    fun dismissedWhileLoading_showsNothing() {
        addPair()
        bringToFront(SNAPPED)
        picker.onSnapped(SNAPPED, user, DEFAULT_DISPLAY, Half.LEFT)

        picker.dismiss()
        background.flushAll()
        main.flushAll()

        assertThat(panels).isEmpty()
        assertUnregistered()
    }

    private fun assertOffered(half: Half, snappedBounds: Rect, target: Rect) {
        addTask(SNAPPED, snappedBounds)
        addTask(OTHER, FLOATING)

        snap(half)

        val panel = panels.single()
        assertThat(panel.displayId).isEqualTo(DEFAULT_DISPLAY)
        assertThat(panel.bounds).isEqualTo(target)
        assertThat(panel.apps.map { it.recentTaskId }).containsExactly(OTHER)
    }

    private fun assertNotShown() {
        assertThat(panels).isEmpty()
        verify(transitions, never()).registerObserver(picker)
    }

    private fun assertClosed(panel: FakePanel) {
        assertThat(panel.closed).isTrue()
        assertUnregistered()
    }

    private fun assertUnregistered() {
        verify(transitions).unregisterObserver(picker)
        verify(displays).removeDisplayWindowListener(picker)
        verify(shellController).removeKeyguardChangeListener(picker)
    }

    private fun addPair() {
        addTask(SNAPPED, LEFT)
        addTask(OTHER, FLOATING)
    }

    private fun pick() {
        val panel = showList()
        panel.select(panel.apps.single())
    }

    private fun bringToFront(taskId: Int) {
        repository.addTaskToDesk(DEFAULT_DISPLAY, DESK, taskId, isVisible = true,
            taskBounds = null)
    }

    private fun showList(): FakePanel {
        addPair()
        snap(Half.LEFT)
        return panels.single()
    }

    private fun addTask(
        taskId: Int,
        bounds: Rect,
        deskId: Int = DESK,
        userId: Int = user,
    ): RunningTaskInfo {
        val task = createFreeformTask(bounds = Rect(bounds), userId = userId, taskId = taskId)
        task.isResizeable = true
        repository.addTaskToDesk(DEFAULT_DISPLAY, deskId, taskId, isVisible = true,
            taskBounds = Rect(bounds))
        whenever(organizer.getRunningTaskInfo(taskId)).thenReturn(task)
        return task
    }

    private fun snap(half: Half) {
        // The window being snapped has focus.
        bringToFront(SNAPPED)
        picker.onSnapped(SNAPPED, user, DEFAULT_DISPLAY, half)
        background.flushAll()
        main.flushAll()
    }

    private fun transition(
        task: RunningTaskInfo?,
        startDisplayId: Int = INVALID_DISPLAY,
        endDisplayId: Int = INVALID_DISPLAY,
    ) {
        val info = TransitionInfo(TRANSIT_CHANGE, 0)
        info.addChange(TransitionInfo.Change(mock(), mock()).apply {
            taskInfo = task
            setDisplayId(startDisplayId, endDisplayId)
        })
        picker.onTransitionReady(mock<IBinder>(), info, mock<SurfaceControl.Transaction>(),
            mock<SurfaceControl.Transaction>())
        main.flushAll()
    }

    private class FakePanel(
        val displayId: Int,
        val bounds: Rect,
        val cancel: () -> Unit,
        val select: (App) -> Unit,
        val outside: (Int, Int) -> Unit,
    ) : DesktopSnapPicker.Panel {
        var apps = emptyList<App>()
        var closed = false

        override fun show(apps: List<App>) {
            this.apps = apps
        }

        override fun contains(x: Int, y: Int) = bounds.contains(x, y)

        override fun close() {
            closed = true
        }
    }

    private companion object {
        const val DESK = 100
        const val OTHER_DESK = 101
        const val SECOND_DISPLAY = DEFAULT_DISPLAY + 1
        const val SNAPPED = 1
        const val OTHER = 2
        const val THIRD = 3
        val LANDSCAPE = Rect(0, 80, 1600, 1000)
        val PORTRAIT = Rect(0, 80, 1000, 1680)
        val LEFT = Rect(0, 80, 795, 1000)
        val RIGHT = Rect(805, 80, 1600, 1000)
        val TOP = Rect(0, 80, 1000, 880)
        val BOTTOM = Rect(0, 880, 1000, 1680)
        val FLOATING = Rect(100, 200, 700, 700)
    }
}
