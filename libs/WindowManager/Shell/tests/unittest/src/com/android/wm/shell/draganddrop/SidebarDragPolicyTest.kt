// SPDX-License-Identifier: Apache-2.0

package com.android.wm.shell.draganddrop

import android.app.ActivityTaskManager
import android.app.ActivityManager.RunningTaskInfo
import android.app.PendingIntent
import android.app.WindowConfiguration.ACTIVITY_TYPE_HOME
import android.app.WindowConfiguration.ACTIVITY_TYPE_STANDARD
import android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN
import android.content.ComponentName
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.Context
import android.content.ClipData
import android.content.ClipDescription
import android.content.Intent
import android.graphics.Rect
import android.os.PersistableBundle
import android.os.UserHandle
import android.os.Process
import android.testing.AndroidTestingRunner
import androidx.test.filters.SmallTest
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.shared.draganddrop.DragAndDropConstants.EXTRA_SIDEBAR_APP_DRAG
import com.android.wm.shell.splitscreen.SplitScreenController
import com.android.wm.shell.splitscreen.SplitScreenController.AppDragSlot
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.spy
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.mockito.kotlin.mock

@SmallTest
@RunWith(AndroidTestingRunner::class)
class SidebarDragPolicyTest : ShellTestCase() {
    private val first = AppDragSlot(0, 0, Rect(0, 0, 495, 1000), Rect(0, 0, 500, 1000), true)
    private val second = AppDragSlot(1, 1, Rect(505, 0, 1000, 1000), Rect(500, 0, 1000, 1000), true)
    private val slots = listOf(first, second)
    private fun task(type: Int = ACTIVITY_TYPE_STANDARD) = RunningTaskInfo().apply {
        configuration.windowConfiguration.activityType = type
        configuration.windowConfiguration.windowingMode = WINDOWING_MODE_FULLSCREEN
        supportsMultiWindow = true
    }

    @Test fun partialGroupFloatsOverOccupiedLeafAndInsertsOnlyOverFreeCandidate() {
        val quarter = com.android.wm.shell.splitscreen.SplitScreenController.AppDragSlot(
            0, 2, android.graphics.Rect(0, 0, 490, 390),
            android.graphics.Rect(0, 0, 490, 390), true, 2, false, 7)
        val free = com.android.wm.shell.splitscreen.SplitScreenController.AppDragSlot(
            1, 3, android.graphics.Rect(510, 0, 1000, 390),
            android.graphics.Rect(510, 0, 1000, 390), false, 1, false, 7)
        org.junit.Assert.assertNull(SidebarDragPolicy.resolveSplitSlot(null,
            true, true, true, 3, 4, listOf(quarter, free), 100, 100))
        org.junit.Assert.assertSame(free, SidebarDragPolicy.resolveSplitSlot(null,
            true, true, true, 3, 4, listOf(quarter, free), 700, 100))
    }

    @Test fun homeWithoutSplitUsesFloatingFallback() {
        assertThat(SidebarDragPolicy.resolveSplitSlot(task(ACTIVITY_TYPE_HOME), true, true,
            false, 0, 2, slots, 100, 500)).isNull()
    }

    @Test fun fullscreenAppSelectsPointerSideWithExactBounds() {
        val target = SidebarDragPolicy.resolveSplitSlot(task(), true, true,
            false, 0, 2, slots, 800, 500)
        assertThat(target).isSameInstanceAs(second)
        assertThat(target!!.bounds).isEqualTo(Rect(505, 0, 1000, 1000))
    }

    @Test fun fullSplitFallsBackToFloatingOnBothSidesAndDivider() {
        assertThat(SidebarDragPolicy.resolveSplitSlot(task(), true, true,
            true, 2, 2, slots, 499, 500)).isNull()
        assertThat(SidebarDragPolicy.resolveSplitSlot(task(), true, true,
            true, 2, 2, slots, 500, 500)).isNull()
    }

    @Test fun belowCapacityDoesNotInsertIntoAnUnrelatedFreeSlot() {
        val free = AppDragSlot(1, 1, second.bounds, second.hitBounds, false)
        assertThat(SidebarDragPolicy.resolveSplitSlot(task(), true, true,
            true, 1, 2, listOf(first, free), 100, 500)).isNull()
    }

    @Test fun capacityAloneCannotMakeAnOccupiedDropLocationInsertable() {
        val free = AppDragSlot(2, 2, Rect(0, 500, 495, 1000), Rect(0, 500, 500, 1000), false)
        assertThat(SidebarDragPolicy.resolveSplitSlot(task(), true, true,
            true, 2, 4, slots + free, 800, 100)).isNull()
        assertThat(SidebarDragPolicy.resolveSplitSlot(task(), true, true,
            true, 4, 4, slots + free, 800, 100)).isNull()
    }

    @Test fun rotationOrKeyguardAndUnsupportedAppsHaveNoSplitTarget() {
        assertThat(SidebarDragPolicy.resolveSplitSlot(task(), true, false,
            true, 2, 2, slots, 100, 500)).isNull()
        assertThat(SidebarDragPolicy.resolveSplitSlot(task(), false, true,
            false, 0, 2, slots, 100, 500)).isNull()
        assertThat(SidebarDragPolicy.resolveSplitSlot(null, true, true,
            false, 0, 2, slots, 100, 500)).isNull()
    }

    @Test fun missingSplitSupportIsReportedOnlyWhenItIsTheSoleObstacle() {
        val locked = task().apply { supportsMultiWindow = false }
        // The app in front, then the dragged app.
        assertThat(SidebarDragPolicy.resolveUnsupportedSlot(locked, true, true,
            false, 0, 2, slots, 800, 500)).isSameInstanceAs(second)
        assertThat(SidebarDragPolicy.resolveUnsupportedSlot(task(), false, true,
            false, 0, 2, slots, 800, 500)).isSameInstanceAs(second)
        assertThat(SidebarDragPolicy.resolveUnsupportedSlot(task(), true, true,
            false, 0, 2, slots, 800, 500)).isNull()
        // Keyguard, capacity and a home screen in front are other reasons.
        assertThat(SidebarDragPolicy.resolveUnsupportedSlot(locked, true, false,
            false, 0, 2, slots, 800, 500)).isNull()
        assertThat(SidebarDragPolicy.resolveUnsupportedSlot(task(), false, true,
            true, 2, 2, slots, 800, 500)).isNull()
        assertThat(SidebarDragPolicy.resolveUnsupportedSlot(task(ACTIVITY_TYPE_HOME), false, true,
            false, 0, 2, slots, 800, 500)).isNull()
    }

    @Test fun noLegalGeometryHasNoSplitTarget() {
        assertThat(SidebarDragPolicy.resolveSplitSlot(task(), true, true,
            true, 2, 2, emptyList(), 100, 500)).isNull()
    }

    @Test fun untrustedMarkerUsesOrdinaryDragPolicy() {
        val pending = mock<PendingIntent> { on { creatorUid } doReturn 10123 }
        val data = clip(pending, true)
        assertThat(SidebarDragPolicy.isSidebarDrag(data)).isFalse()
        val system = mock<PendingIntent> { on { creatorUid } doReturn Process.SYSTEM_UID }
        assertThat(SidebarDragPolicy.isSidebarDrag(clip(system, false))).isFalse()
        assertThat(SidebarDragPolicy.isSidebarDrag(clip(system, true))).isTrue()
    }

    @Test fun hoverUsesCachedAppAndTaskStateUntilExplicitRefresh() {
        mContext.getOrCreateTestableResources().addOverride(
            com.android.internal.R.bool.config_supportsRoundedCornersOnWindows, false)
        val component = ComponentName("test.sidebar", "Main")
        val user = UserHandle.SYSTEM
        val host = spy(context)
        val userContext = mock<Context>()
        val pm = mock<PackageManager>()
        doReturn(userContext).whenever(host).createContextAsUser(user, 0)
        whenever(userContext.packageManager).thenReturn(pm)
        val info = ActivityInfo().apply {
            packageName = component.packageName
            name = component.className
            resizeMode = ActivityInfo.RESIZE_MODE_RESIZEABLE
            applicationInfo = ApplicationInfo()
        }
        whenever(pm.getActivityInfo(component, 0)).thenReturn(info)
        val pending = mock<PendingIntent> {
            on { creatorUid } doReturn Process.SYSTEM_UID
            on { intent } doReturn Intent().setComponent(component)
        }
        val data = clip(pending, true)
        val tasks = mock<ActivityTaskManager>()
        whenever(tasks.getTasks(100, false)).thenReturn(emptyList())
        val split = mock<SplitScreenController>()
        whenever(split.isSplitScreenVisible).thenReturn(true)
        whenever(split.getSplitCapacity(0)).thenReturn(3)
        whenever(split.getOccupiedSplitSlots(0)).thenReturn(2)
        whenever(split.getAppDragSlots(0)).thenReturn(listOf(
            AppDragSlot(0, 0, first.bounds, first.hitBounds, false),
            AppDragSlot(1, 1, second.bounds, second.hitBounds, false)))
        whenever(split.canStartSidebarSplit(component, 0, null)).thenReturn(true)
        val floating = mock<com.android.wm.shell.pinnedlayer.phone.PinnedLayerController>()
        whenever(floating.canResolveSidebarSplit()).thenReturn(true)
        val policy = SidebarDragPolicy(host, split, floating, tasks)
        val session = DragSession(tasks, mock(), data, 0).apply {
            appData = data.getItemAt(0).intent
        }
        policy.start(session, 0)
        repeat(20) {
            assertThat(policy.resolve(100, 500)?.bounds).isEqualTo(first.bounds)
            assertThat(policy.resolve(800, 500)?.bounds).isEqualTo(second.bounds)
        }
        verify(tasks, times(1)).getTasks(100, false)
        verify(host, times(1)).createContextAsUser(user, 0)
        verify(pm, times(1)).getActivityInfo(component, 0)
        verify(pm, times(1)).getResourcesForApplication(info.applicationInfo)
        verify(split, times(1)).getAppDragSlots(0)
        val free = AppDragSlot(1, 1, second.bounds, second.hitBounds, false)
        whenever(split.getOccupiedSplitSlots(0)).thenReturn(1)
        whenever(split.getAppDragSlots(0)).thenReturn(listOf(first, free))
        assertThat(policy.resolve(100, 500)?.bounds).isEqualTo(first.bounds)
        policy.refreshSnapshot()
        assertThat(policy.resolve(100, 500)).isNull()
        assertThat(policy.resolve(800, 500)?.bounds).isEqualTo(second.bounds)
        verify(tasks, times(2)).getTasks(100, false)
        verify(pm, times(1)).getActivityInfo(component, 0)
        verify(pm, times(1)).getResourcesForApplication(info.applicationInfo)
    }

    @Test fun minimizedTaskDropOnPickerUsesTheExactPendingTask() {
        val component = ComponentName("test.minimized", "Main")
        val user = UserHandle.SYSTEM
        val host = spy(context)
        val userContext = mock<Context>()
        val pm = mock<PackageManager>()
        doReturn(userContext).whenever(host).createContextAsUser(user, 0)
        whenever(userContext.packageManager).thenReturn(pm)
        val info = ActivityInfo().apply {
            packageName = component.packageName
            name = component.className
            resizeMode = ActivityInfo.RESIZE_MODE_RESIZEABLE
            applicationInfo = ApplicationInfo()
        }
        whenever(pm.getActivityInfo(component, 0)).thenReturn(info)
        val minimized = task().apply {
            taskId = 42
            userId = 0
            isFloatingWindow = true
            isVisible = false
            baseActivity = component
            baseIntent = Intent().setComponent(component)
        }
        val data = ClipData("task", arrayOf(ClipDescription.MIMETYPE_APPLICATION_TASK),
            ClipData.Item(Intent().putExtra(Intent.EXTRA_TASK_ID, minimized.taskId)
                .putExtra(Intent.EXTRA_USER, user)
                .putExtra(SidebarDragPolicy.EXTRA_MINIMIZED_TASK_DRAG, true)))
        val tasks = mock<ActivityTaskManager>()
        whenever(tasks.getTasks(100, false)).thenReturn(emptyList())
        val split = mock<SplitScreenController>()
        val slot = AppDragSlot(0, 0, Rect(0, 0, 495, 500), Rect(0, 0, 495, 500), false)
        whenever(split.getPendingSidebarSplitSlot(0)).thenReturn(slot)
        // The picker panel can extend beyond the empty slot.
        whenever(split.isPendingSplitDropTarget(0, 800, 800)).thenReturn(true)
        whenever(split.startTaskInPendingSplit(minimized, slot)).thenReturn(true)
        val floating = mock<com.android.wm.shell.pinnedlayer.phone.PinnedLayerController>()
        whenever(floating.getMinimizedTask(42)).thenReturn(minimized)
        whenever(floating.canDragMinimizedTask(42)).thenReturn(true)
        val session = DragSession(tasks, mock(), data, 0).apply {
            appData = data.getItemAt(0).intent
            activityInfo = info
        }
        val policy = SidebarDragPolicy(host, split, floating, tasks)
        policy.start(session, 0)
        val destination = requireNotNull(policy.resolve(800, 800))
        assertThat(destination.pendingSplit).isTrue()
        assertThat(destination.bounds).isEqualTo(slot.bounds)
        assertThat(policy.launch(destination)).isTrue()
        verify(split).startTaskInPendingSplit(minimized, slot)
        whenever(floating.canDragMinimizedTask(42)).thenReturn(false)
        policy.refreshSnapshot()
        assertThat(policy.resolve(800, 800)).isNull()
    }

    private fun clip(pending: PendingIntent, marked: Boolean): ClipData = ClipData(
        ClipDescription("app", arrayOf(ClipDescription.MIMETYPE_APPLICATION_ACTIVITY)).apply {
            extras = PersistableBundle().apply { putBoolean(EXTRA_SIDEBAR_APP_DRAG, marked) }
        }, ClipData.Item(Intent().putExtra(ClipDescription.EXTRA_PENDING_INTENT, pending)
            .putExtra(Intent.EXTRA_USER, UserHandle.SYSTEM)))
    @Test fun multiAppInsertionUsesHoveredHalfAndNeverAnUnrelatedLeaf() {
        val upper = AppDragSlot(0, 2, Rect(0, 0, 495, 495), Rect(0, 0, 495, 500),
            false, 0, true, 1)
        val lower = AppDragSlot(0, 2, Rect(0, 505, 495, 1000), Rect(0, 500, 495, 1000),
            false, 0, false, 1)
        assertThat(SidebarDragPolicy.resolveSplitSlot(task(), true, true,
            true, 2, 4, listOf(upper, lower), 100, 100)).isSameInstanceAs(upper)
        assertThat(SidebarDragPolicy.resolveSplitSlot(task(), true, true,
            true, 2, 4, listOf(upper, lower), 100, 900)).isSameInstanceAs(lower)
        assertThat(SidebarDragPolicy.resolveSplitSlot(task(), true, true,
            true, 3, 4, listOf(upper, lower), 900, 100)).isNull()
    }

}
