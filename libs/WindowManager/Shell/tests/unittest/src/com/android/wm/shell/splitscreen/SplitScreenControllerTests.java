/*
 * Copyright (C) 2022 The Android Open Source Project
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

package com.android.wm.shell.splitscreen;

import static android.app.ActivityTaskManager.INVALID_TASK_ID;
import static android.app.PendingIntent.FLAG_IMMUTABLE;
import static android.app.WindowConfiguration.ACTIVITY_TYPE_STANDARD;
import static android.app.WindowConfiguration.WINDOWING_MODE_FREEFORM;
import static android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN;
import static android.app.WindowConfiguration.WINDOWING_MODE_MULTI_WINDOW;
import static android.content.Intent.FLAG_ACTIVITY_MULTIPLE_TASK;
import static android.content.Intent.FLAG_ACTIVITY_NO_USER_ACTION;
import static android.view.Display.DEFAULT_DISPLAY;

import static com.android.wm.shell.shared.split.SplitScreenConstants.SNAP_TO_2_50_50;
import static com.android.wm.shell.shared.split.SplitScreenConstants.SPLIT_POSITION_BOTTOM_OR_RIGHT;
import static com.android.wm.shell.shared.split.SplitScreenConstants.SPLIT_POSITION_TOP_OR_LEFT;
import static com.android.wm.shell.splitscreen.SplitScreen.STAGE_TYPE_UNDEFINED;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isA;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.ActivityManager;
import android.app.ActivityTaskManager;
import android.app.IActivityTaskManager;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.graphics.Rect;
import android.hardware.input.InputManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.UserManager;
import android.window.IWindowContainerToken;
import android.window.WindowContainerToken;

import androidx.test.annotation.UiThreadTest;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.launcher3.icons.IconProvider;
import com.android.wm.shell.RootDisplayAreaOrganizer;
import com.android.wm.shell.RootTaskDisplayAreaOrganizer;
import com.android.wm.shell.R;
import com.android.wm.shell.ShellTaskOrganizer;
import com.android.wm.shell.ShellTestCase;
import com.android.wm.shell.common.DisplayController;
import com.android.wm.shell.common.DisplayImeController;
import com.android.wm.shell.common.DisplayInsetsController;
import com.android.wm.shell.common.DisplayLayout;
import com.android.wm.shell.common.LaunchAdjacentController;
import com.android.wm.shell.common.MultiInstanceHelper;
import com.android.wm.shell.common.ShellExecutor;
import com.android.wm.shell.common.SyncTransactionQueue;
import com.android.wm.shell.common.split.SplitState;
import com.android.wm.shell.desktopmode.DesktopTasksController;
import com.android.wm.shell.desktopmode.multidesks.DesksController;
import com.android.wm.shell.draganddrop.DragAndDropController;
import com.android.wm.shell.hierarchy.modes.FormFactorCapabilities;
import com.android.wm.shell.recents.RecentTasksController;
import com.android.wm.shell.shared.TransactionPool;
import com.android.wm.shell.shared.desktopmode.FakeDesktopState;
import com.android.wm.shell.sysui.ShellCommandHandler;
import com.android.wm.shell.sysui.ShellController;
import com.android.wm.shell.sysui.ShellInit;
import com.android.wm.shell.transition.FocusTransitionObserver;
import com.android.wm.shell.transition.Transitions;
import com.android.wm.shell.windowdecor.WindowDecorViewModel;

import com.google.android.msdl.domain.MSDLPlayer;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.Optional;

/**
 * Tests for {@link SplitScreenController}
 */
@SmallTest
@RunWith(AndroidJUnit4.class)
public class SplitScreenControllerTests extends ShellTestCase {

    @Mock ShellInit mShellInit;
    @Mock ShellCommandHandler mShellCommandHandler;
    @Mock ShellTaskOrganizer mTaskOrganizer;
    @Mock SyncTransactionQueue mSyncQueue;
    @Mock RootTaskDisplayAreaOrganizer mRootTDAOrganizer;
    @Mock ShellExecutor mMainExecutor;
    @Mock Handler mMainHandler;
    @Mock DisplayController mDisplayController;
    @Mock DisplayImeController mDisplayImeController;
    @Mock DisplayInsetsController mDisplayInsetsController;
    @Mock DragAndDropController mDragAndDropController;
    @Mock Transitions mTransitions;
    @Mock TransactionPool mTransactionPool;
    @Mock IconProvider mIconProvider;
    @Mock StageCoordinator mStageCoordinator;
    @Mock RecentTasksController mRecentTasks;
    @Mock LaunchAdjacentController mLaunchAdjacentController;
    @Mock WindowDecorViewModel mWindowDecorViewModel;
    @Mock DesktopTasksController mDesktopTasksController;
    @Mock MultiInstanceHelper mMultiInstanceHelper;
    @Mock SplitState mSplitState;
    @Mock UserManager mUserManager;
    @Mock RootDisplayAreaOrganizer mRootDisplayAreaOrganizer;
    @Mock private IActivityTaskManager activityTaskManager;
    @Mock MSDLPlayer mMSDLPlayer;
    @Mock FocusTransitionObserver mFocusTransitionObserver;
    @Mock InputManager mInputManager;
    @Mock DesksController mDesksController;
    @Mock FormFactorCapabilities mFormFactorCapabilities;
    private dagger.Lazy<FormFactorCapabilities> mFormFactorCapabilitiesLazy;
    @Captor ArgumentCaptor<Intent> mIntentCaptor;
    @Captor ArgumentCaptor<Bundle> mLaunchOptionsCaptor;

    private ShellController mShellController;
    private SplitScreenController mSplitScreenController;
    private FakeDesktopState mDesktopState;
    private Context mSpiedContext;

    @Before
    public void setup() {
        assumeTrue(ActivityTaskManager.supportsSplitScreenMultiWindow(mContext));
        MockitoAnnotations.initMocks(this);
        mDesktopState = new FakeDesktopState();
        mFormFactorCapabilitiesLazy = () -> mFormFactorCapabilities;
        mSpiedContext = spy(mContext);
        mShellController = spy(new ShellController(mSpiedContext, mShellInit, mShellCommandHandler,
                mDisplayInsetsController, mUserManager, mMainExecutor));
        mSplitScreenController = spy(new SplitScreenController(mSpiedContext, mShellInit,
                mShellCommandHandler, mShellController, mTaskOrganizer, mSyncQueue,
                mRootTDAOrganizer, mDisplayController, mDisplayImeController,
                mDisplayInsetsController, mDragAndDropController, mTransitions, mTransactionPool,
                mIconProvider, Optional.of(mRecentTasks), mLaunchAdjacentController,
                Optional.of(mWindowDecorViewModel), Optional.of(mDesktopTasksController),
                Optional.empty(),
                mStageCoordinator, mMultiInstanceHelper, mSplitState, mMainExecutor, mMainHandler,
                mRootDisplayAreaOrganizer, mDesktopState, activityTaskManager, mMSDLPlayer,
                Optional.empty(), Optional.empty(), Optional.empty(),
                mFocusTransitionObserver, mInputManager, Optional.empty(),
                mFormFactorCapabilitiesLazy));
    }

    @Test
    public void getSplitCapacity_defaultCapabilityKeepsTwo() {
        when(mDisplayController.getDisplayContext(DEFAULT_DISPLAY)).thenReturn(mContext);
        assertEquals(2, mSplitScreenController.getSplitCapacity(DEFAULT_DISPLAY));
    }

    @Test
    public void getSplitCapacity_unregisteredDisplayKeepsTwo() {
        assertEquals(2, mSplitScreenController.getSplitCapacity(DEFAULT_DISPLAY));
    }

    @Test
    public void getSplitCapacity_otherDisplaysKeepExistingBackendLimit() {
        assertEquals(0, mSplitScreenController.getSplitCapacity(DEFAULT_DISPLAY + 1));
    }

    @Test
    public void swapSplitTask_checksMembershipWhenExecutorRuns() {
        final int taskId = 42;
        doReturn(true).when(mSplitScreenController).isTaskInSplitScreenForeground(taskId);
        when(mStageCoordinator.canMutateSplit()).thenReturn(true);

        mSplitScreenController.swapSplitTask(taskId);
        ArgumentCaptor<Runnable> action = ArgumentCaptor.forClass(Runnable.class);
        verify(mMainExecutor).execute(action.capture());
        verify(mStageCoordinator, never()).switchSplitPosition(anyString());

        doReturn(false).when(mSplitScreenController).isTaskInSplitScreenForeground(taskId);
        action.getValue().run();
        verify(mStageCoordinator, never()).switchSplitPosition(anyString());
    }

    @Test
    public void swapSplitTask_ignoresFurtherTapsDuringMutation() {
        final int taskId = 42;
        doReturn(true).when(mSplitScreenController).isTaskInSplitScreenForeground(taskId);
        when(mStageCoordinator.canMutateSplit()).thenReturn(true, false);
        when(mStageCoordinator.isSplitScreenVisible()).thenReturn(true);
        mSplitScreenController.swapSplitTask(taskId);
        mSplitScreenController.swapSplitTask(taskId);
        ArgumentCaptor<Runnable> actions = ArgumentCaptor.forClass(Runnable.class);
        verify(mMainExecutor, times(2)).execute(actions.capture());

        actions.getAllValues().forEach(Runnable::run);
        verify(mStageCoordinator, times(1)).switchSplitPosition("handle menu");
    }

    @Test
    public void floatingSplitEntry_withoutAFreeCompatibleSlotSaysSo() {
        ActivityManager.RunningTaskInfo task = new ActivityManager.RunningTaskInfo();
        task.displayId = DEFAULT_DISPLAY;
        task.isFloatingWindow = true;
        task.supportsMultiWindow = true;
        task.supportsMultiWindowWithoutConstraints = true;
        task.configuration.windowConfiguration.setActivityType(ACTIVITY_TYPE_STANDARD);
        task.configuration.windowConfiguration.setWindowingMode(WINDOWING_MODE_FREEFORM);
        task.configuration.windowConfiguration.setBounds(new Rect(100, 100, 500, 500));
        doReturn(true).when(mSplitScreenController).isSplitScreenVisible();
        doReturn(true).when(mStageCoordinator).canMutateSplit();
        doReturn(true).when(mStageCoordinator).isInsertionReady();
        doReturn(4).when(mSplitScreenController).getSplitCapacity(DEFAULT_DISPLAY);
        doReturn(3).when(mSplitScreenController).getOccupiedSplitSlots(DEFAULT_DISPLAY);
        doReturn(java.util.Collections.emptyList()).when(mSplitScreenController)
                .getAppDragSlots(eq(DEFAULT_DISPLAY), anyInt());
        doNothing().when(mSplitScreenController).showSplitToast(anyInt());
        when(mTaskOrganizer.getRunningTaskInfo(task.taskId)).thenReturn(task);
        org.mockito.Mockito.doAnswer(invocation -> {
            ((Runnable) invocation.getArgument(0)).run();
            return null;
        }).when(mMainExecutor).execute(any());
        assertTrue(mSplitScreenController.canEnterSplitScreen(task));
        mSplitScreenController.moveFloatingTaskToSplit(task.taskId);
        verify(mSplitScreenController).showSplitToast(R.string.split_no_room);
        final SplitScreenController.AppDragSlot slot = new SplitScreenController.AppDragSlot(
                1, 3, new Rect(510, 0, 1000, 800), new Rect(510, 0, 1000, 800), false);
        doReturn(java.util.List.of(slot)).when(mSplitScreenController)
                .getAppDragSlots(eq(DEFAULT_DISPLAY), anyInt());
        mSplitScreenController.moveFloatingTaskToSplit(task.taskId);
        verify(mStageCoordinator).startTaskInSplitSlot(task, slot);
        task.minWidth = 1000;
        mSplitScreenController.moveFloatingTaskToSplit(task.taskId);
        verify(mSplitScreenController, times(2)).showSplitToast(R.string.split_no_room);
    }

    @Test
    public void floatingSplitEntry_fillsThePendingPane() {
        ActivityManager.RunningTaskInfo task = new ActivityManager.RunningTaskInfo();
        task.taskId = 42;
        task.displayId = DEFAULT_DISPLAY;
        SplitScreenController.AppDragSlot pending = new SplitScreenController.AppDragSlot(
                1, -1, new Rect(1290, 0, 2560, 1600), new Rect(1280, 0, 2560, 1600), false);
        when(mTaskOrganizer.getRunningTaskInfo(42)).thenReturn(task);
        doReturn(pending).when(mSplitScreenController).getPendingSidebarSplitSlot(DEFAULT_DISPLAY);
        doReturn(true).when(mSplitScreenController).startTaskInPendingSplit(task, pending);
        mSplitScreenController.moveFloatingTaskToSplit(42);
        ArgumentCaptor<Runnable> action = ArgumentCaptor.forClass(Runnable.class);
        verify(mMainExecutor).execute(action.capture());
        action.getValue().run();
        verify(mSplitScreenController).startTaskInPendingSplit(task, pending);
        verify(mStageCoordinator, never()).startTaskInSplitSlot(any(), any());
    }

    @Test
    public void settingsLikeTask_fullscreenAndFloatingShareAppCapability() {
        ActivityManager.RunningTaskInfo task = new ActivityManager.RunningTaskInfo();
        task.displayId = DEFAULT_DISPLAY;
        task.supportsMultiWindow = true;
        task.supportsMultiWindowWithoutConstraints = true;
        task.configuration.windowConfiguration.setActivityType(ACTIVITY_TYPE_STANDARD);
        task.configuration.windowConfiguration.setWindowingMode(WINDOWING_MODE_FULLSCREEN);
        task.configuration.windowConfiguration.setBounds(new Rect(100, 100, 500, 500));
        task.minWidth = 100;
        task.minHeight = 100;
        assertTrue(mSplitScreenController.canEnterSplitScreen(task));

        task.isFloatingWindow = true;
        task.configuration.windowConfiguration.setWindowingMode(WINDOWING_MODE_FREEFORM);
        doReturn(false).when(mSplitScreenController).isSplitScreenVisible();
        when(mStageCoordinator.canStartSplitEntry()).thenReturn(true);
        doReturn(4).when(mSplitScreenController).getSplitCapacity(DEFAULT_DISPLAY);
        doReturn(0).when(mSplitScreenController).getOccupiedSplitSlots(DEFAULT_DISPLAY);
        doReturn(java.util.List.of(
                new SplitScreenController.AppDragSlot(SPLIT_POSITION_TOP_OR_LEFT, 0,
                        new Rect(0, 0, 800, 1200), new Rect(0, 0, 800, 1280), false),
                new SplitScreenController.AppDragSlot(SPLIT_POSITION_BOTTOM_OR_RIGHT, 1,
                        new Rect(0, 1280, 1600, 2560), new Rect(0, 1280, 1600, 2560), false)))
                .when(mSplitScreenController).getAppDragSlots(eq(DEFAULT_DISPLAY), anyInt());
        assertTrue(mSplitScreenController.canEnterSplitScreen(task));

        task.supportsMultiWindowWithoutConstraints = false;
        assertFalse(mSplitScreenController.canEnterSplitScreen(task));
        task.isFloatingWindow = false;
        assertFalse(mSplitScreenController.canEnterSplitScreen(task));
    }

    @Test
    public void instantiateController_addInitCallback() {
        verify(mShellInit, times(1)).addInitCallback(any(), isA(SplitScreenController.class));
    }

    @Test
    @UiThreadTest
    public void instantiateController_registerDumpCallback() {
        doReturn(mMainExecutor).when(mTaskOrganizer).getExecutor();
        when(mDisplayController.getDisplayLayout(anyInt())).thenReturn(new DisplayLayout());
        mSplitScreenController.onInit();
        verify(mShellCommandHandler, times(1)).addDumpCallback(any(), any());
    }

    @Test
    @UiThreadTest
    public void instantiateController_registerCommandCallback() {
        doReturn(mMainExecutor).when(mTaskOrganizer).getExecutor();
        when(mDisplayController.getDisplayLayout(anyInt())).thenReturn(new DisplayLayout());
        mSplitScreenController.onInit();
        verify(mShellCommandHandler, times(1)).addCommandCallback(eq("splitscreen"), any(), any());
    }

    @Test
    @UiThreadTest
    public void testControllerRegistersKeyguardChangeListener() {
        doReturn(mMainExecutor).when(mTaskOrganizer).getExecutor();
        when(mDisplayController.getDisplayLayout(anyInt())).thenReturn(new DisplayLayout());
        mSplitScreenController.onInit();
        verify(mShellController, times(1)).addKeyguardChangeListener(any());
    }

    @Test
    @UiThreadTest
    public void instantiateController_addExternalInterface() {
        doReturn(mMainExecutor).when(mTaskOrganizer).getExecutor();
        when(mDisplayController.getDisplayLayout(anyInt())).thenReturn(new DisplayLayout());
        mSplitScreenController.onInit();
        verify(mShellController, times(1)).addExternalInterface(
                eq(ISplitScreen.DESCRIPTOR), any(), any());
    }

    @Test
    public void testInvalidateExternalInterface_unregistersListener() {
        mSplitScreenController.onInit();
        mSplitScreenController.registerSplitScreenListener(
                new SplitScreen.SplitScreenListener() {});
        verify(mStageCoordinator).registerSplitScreenListener(any());
        // Create initial interface
        mShellController.createExternalInterfaces(new Bundle());
        // Recreate the interface to trigger invalidation of the previous instance
        mShellController.createExternalInterfaces(new Bundle());
        verify(mStageCoordinator).unregisterSplitScreenListener(any());
    }

    @Test
    public void testStartIntent_immutableDisallowsPictureInPicture() {
        Intent startIntent = createStartIntent("startActivity");
        PendingIntent pendingIntent =
                PendingIntent.getActivity(mContext, 0, startIntent, FLAG_IMMUTABLE);

        mSplitScreenController.startIntent(pendingIntent, mContext.getUserId(), null,
                SPLIT_POSITION_TOP_OR_LEFT, null /* options */, null /* hideTaskToken */);

        verify(mStageCoordinator).startIntent(eq(pendingIntent), mIntentCaptor.capture(),
                eq(SPLIT_POSITION_TOP_OR_LEFT), mLaunchOptionsCaptor.capture(), isNull(), isNull(),
                eq(DEFAULT_DISPLAY));
        assertEquals(0, mIntentCaptor.getValue().getFlags() & FLAG_ACTIVITY_NO_USER_ACTION);
        assertTrue(pendingIntent.isImmutable());
        assertEquals(0, mLaunchOptionsCaptor.getValue()
                .getInt("android.activity.pendingIntentLaunchFlags") & FLAG_ACTIVITY_NO_USER_ACTION);
        assertTrue(android.app.ActivityOptions.fromBundle(mLaunchOptionsCaptor.getValue())
                .disallowEnterPictureInPictureWhileLaunching());
    }

    @Test
    public void testStartIntent_mutableRetainsNoUserActionFlag() {
        Intent startIntent = createStartIntent("mutableActivity");
        PendingIntent pendingIntent = PendingIntent.getActivity(mContext, 0, startIntent,
                PendingIntent.FLAG_MUTABLE);

        mSplitScreenController.startIntent(pendingIntent, mContext.getUserId(), null,
                SPLIT_POSITION_TOP_OR_LEFT, null /* options */, null /* hideTaskToken */);

        verify(mStageCoordinator).startIntent(eq(pendingIntent), mIntentCaptor.capture(),
                eq(SPLIT_POSITION_TOP_OR_LEFT), mLaunchOptionsCaptor.capture(), isNull(), isNull(),
                eq(DEFAULT_DISPLAY));
        assertEquals(FLAG_ACTIVITY_NO_USER_ACTION,
                mIntentCaptor.getValue().getFlags() & FLAG_ACTIVITY_NO_USER_ACTION);
        assertTrue(android.app.ActivityOptions.fromBundle(mLaunchOptionsCaptor.getValue())
                .disallowEnterPictureInPictureWhileLaunching());
    }

    @Test
    public void startIntent_multiInstancesSupported_appendsMultipleTaskFlag() {
        doReturn(true).when(mMultiInstanceHelper).supportsMultiInstanceSplit(any(), anyInt());
        Intent startIntent = createStartIntent("startActivity");
        PendingIntent pendingIntent =
                PendingIntent.getActivity(mContext, 0, startIntent, FLAG_IMMUTABLE);
        // Put the same component to the top running task
        ActivityManager.RunningTaskInfo topRunningTask =
                createTaskInfo(WINDOWING_MODE_FULLSCREEN, ACTIVITY_TYPE_STANDARD, startIntent);
        doReturn(topRunningTask).when(mRecentTasks).getTopRunningTask(any());

        mSplitScreenController.startIntent(pendingIntent, mContext.getUserId(), null,
                SPLIT_POSITION_TOP_OR_LEFT, null /* options */, null /* hideTaskToken */);

        verify(mStageCoordinator).startIntent(eq(pendingIntent), mIntentCaptor.capture(),
                eq(SPLIT_POSITION_TOP_OR_LEFT), mLaunchOptionsCaptor.capture(), isNull(), isNull(),
                eq(DEFAULT_DISPLAY));
        assertEquals(FLAG_ACTIVITY_MULTIPLE_TASK,
                mIntentCaptor.getValue().getFlags() & FLAG_ACTIVITY_MULTIPLE_TASK);
        final int required = FLAG_ACTIVITY_MULTIPLE_TASK | Intent.FLAG_ACTIVITY_NEW_TASK;
        assertTrue(pendingIntent.isImmutable());
        assertEquals(required, android.app.ActivityOptions.fromBundle(mLaunchOptionsCaptor.getValue())
                .getPendingIntentLaunchFlags() & required);
        assertEquals(0, mLaunchOptionsCaptor.getValue()
                .getInt("android.activity.pendingIntentLaunchFlags") & FLAG_ACTIVITY_NO_USER_ACTION);
        assertTrue(android.app.ActivityOptions.fromBundle(mLaunchOptionsCaptor.getValue())
                .disallowEnterPictureInPictureWhileLaunching());
    }

    @Test
    public void startIntent_multiInstancesSupported_appendsDisplayId() {
        doReturn(true).when(mMultiInstanceHelper).supportsMultiInstanceSplit(any(), anyInt());
        Intent startIntent = createStartIntent("startActivity");
        PendingIntent pendingIntent =
                PendingIntent.getActivity(mContext, 0, startIntent, FLAG_IMMUTABLE);
        // Put the same component to the top running task
        ActivityManager.RunningTaskInfo topRunningTask =
                createTaskInfo(WINDOWING_MODE_FULLSCREEN, ACTIVITY_TYPE_STANDARD, startIntent);
        doReturn(topRunningTask).when(mRecentTasks).getTopRunningTask(any());

        final int secondDisplay = DEFAULT_DISPLAY + 1;
        mSplitScreenController.startIntent(pendingIntent, mContext.getUserId(), null,
                SPLIT_POSITION_TOP_OR_LEFT, null /* options */, null /* hideTaskToken */,
                null /* wct */, false, secondDisplay);

        verify(mStageCoordinator).startIntent(eq(pendingIntent), mIntentCaptor.capture(),
                eq(SPLIT_POSITION_TOP_OR_LEFT), mLaunchOptionsCaptor.capture(), isNull(), isNull(),
                eq(secondDisplay));
    }

    @Test
    public void startIntent_multiInstancesNotSupported_startTaskInBackgroundBeforeSplitActivated() {
        doNothing().when(mSplitScreenController).startTask(anyInt(), anyInt(), any(), any());
        Intent startIntent = createStartIntent("startActivity");
        PendingIntent pendingIntent =
                PendingIntent.getActivity(mContext, 0, startIntent, FLAG_IMMUTABLE);
        // Put the same component to the top running task
        ActivityManager.RunningTaskInfo topRunningTask =
                createTaskInfo(WINDOWING_MODE_FULLSCREEN, ACTIVITY_TYPE_STANDARD, startIntent);
        doReturn(topRunningTask).when(mRecentTasks).getTopRunningTask(any());
        // Put the same component into a task in the background
        ActivityManager.RecentTaskInfo sameTaskInfo = new ActivityManager.RecentTaskInfo();
        doReturn(sameTaskInfo).when(mRecentTasks).findTaskInBackground(any(), anyInt(), any());

        mSplitScreenController.startIntent(pendingIntent, mContext.getUserId(), null,
                SPLIT_POSITION_TOP_OR_LEFT, null /* options */, null /* hideTaskToken */);

        verify(mStageCoordinator).startTask(anyInt(), eq(SPLIT_POSITION_TOP_OR_LEFT),
                isNull(), isNull());
        verify(mMultiInstanceHelper, never()).supportsMultiInstanceSplit(any(), anyInt());
        verify(mStageCoordinator, never()).switchSplitPosition(any());
    }

    @Test
    public void startIntent_multiInstancesSupported_startTaskInBackgroundAfterSplitActivated() {
        doReturn(true).when(mMultiInstanceHelper).supportsMultiInstanceSplit(any(), anyInt());
        doNothing().when(mSplitScreenController).startTask(anyInt(), anyInt(), any(), any());
        Intent startIntent = createStartIntent("startActivity");
        PendingIntent pendingIntent =
                PendingIntent.getActivity(mContext, 0, startIntent, FLAG_IMMUTABLE);
        // Put the same component into another side of the split
        doReturn(true).when(mSplitScreenController).isSplitScreenVisible();
        ActivityManager.RunningTaskInfo sameTaskInfo =
                createTaskInfo(WINDOWING_MODE_MULTI_WINDOW, ACTIVITY_TYPE_STANDARD, startIntent);
        doReturn(sameTaskInfo).when(mSplitScreenController).getTaskInfo(
                SPLIT_POSITION_BOTTOM_OR_RIGHT);
        // Put the same component into a task in the background
        doReturn(new ActivityManager.RecentTaskInfo()).when(mRecentTasks)
                .findTaskInBackground(any(), anyInt(), any());

        mSplitScreenController.startIntent(pendingIntent, mContext.getUserId(), null,
                SPLIT_POSITION_TOP_OR_LEFT, null /* options */, null /* hideTaskToken */);
        verify(mMultiInstanceHelper, never()).supportsMultiInstanceSplit(any(), anyInt());
        verify(mStageCoordinator).startTask(anyInt(), eq(SPLIT_POSITION_TOP_OR_LEFT),
                isNull(), isNull());
    }

    @Test
    public void startIntent_multiInstancesNotSupported_switchesPositionAfterSplitActivated() {
        doReturn(false).when(mMultiInstanceHelper).supportsMultiInstanceSplit(any(), anyInt());
        Intent startIntent = createStartIntent("startActivity");
        PendingIntent pendingIntent =
                PendingIntent.getActivity(mContext, 0, startIntent, FLAG_IMMUTABLE);
        // Put the same component into another side of the split
        doReturn(true).when(mSplitScreenController).isSplitScreenVisible();
        ActivityManager.RunningTaskInfo sameTaskInfo =
                createTaskInfo(WINDOWING_MODE_MULTI_WINDOW, ACTIVITY_TYPE_STANDARD, startIntent);
        doReturn(sameTaskInfo).when(mSplitScreenController).getTaskInfo(
                SPLIT_POSITION_BOTTOM_OR_RIGHT);

        mSplitScreenController.startIntent(pendingIntent, mContext.getUserId(), null,
                SPLIT_POSITION_TOP_OR_LEFT, null /* options */, null /* hideTaskToken */);

        verify(mStageCoordinator).switchSplitPosition(anyString());
    }

    @Test
    public void startTask_multiInstancesNotSupported_switchesPositionAfterSplitActivated() {
        doReturn(STAGE_TYPE_UNDEFINED).when(mStageCoordinator).getCurrentStageTypeOfTask(anyInt());
        doReturn(false).when(mMultiInstanceHelper).supportsMultiInstanceSplit(any(), anyInt());
        Intent startIntent = createStartIntent("startActivity");
        doReturn(true).when(mSplitScreenController).isSplitScreenVisible();
        ActivityManager.RunningTaskInfo sameTaskInfo =
                createTaskInfo(WINDOWING_MODE_MULTI_WINDOW, ACTIVITY_TYPE_STANDARD, startIntent);
        doReturn(sameTaskInfo).when(mSplitScreenController).getTaskInfo(
                SPLIT_POSITION_BOTTOM_OR_RIGHT);
        ActivityManager.RecentTaskInfo recentTaskInfo = createRecentTaskInfo(startIntent);
        doReturn(recentTaskInfo).when(mRecentTasks).findTaskInBackground(eq(1));

        mSplitScreenController.startTask(1, SPLIT_POSITION_TOP_OR_LEFT, null /* options */,
                null /* hideTaskToken */);

        verify(mStageCoordinator).switchSplitPosition(anyString());
        verify(mStageCoordinator, never()).startTask(anyInt(), anyInt(), any(), any());
    }

    @Test
    public void startTask_multiInstancesSupported_startsTask() {
        doReturn(STAGE_TYPE_UNDEFINED).when(mStageCoordinator).getCurrentStageTypeOfTask(anyInt());
        doReturn(true).when(mMultiInstanceHelper).supportsMultiInstanceSplit(any(), anyInt());
        Intent startIntent = createStartIntent("startActivity");
        doReturn(true).when(mSplitScreenController).isSplitScreenVisible();
        ActivityManager.RunningTaskInfo sameTaskInfo =
                createTaskInfo(WINDOWING_MODE_MULTI_WINDOW, ACTIVITY_TYPE_STANDARD, startIntent);
        doReturn(sameTaskInfo).when(mSplitScreenController).getTaskInfo(
                SPLIT_POSITION_BOTTOM_OR_RIGHT);
        ActivityManager.RecentTaskInfo recentTaskInfo = createRecentTaskInfo(startIntent);
        doReturn(recentTaskInfo).when(mRecentTasks).findTaskInBackground(eq(1));

        mSplitScreenController.startTask(1, SPLIT_POSITION_TOP_OR_LEFT, null /* options */,
                null /* hideTaskToken */);

        verify(mStageCoordinator, never()).switchSplitPosition(anyString());
        verify(mStageCoordinator).startTask(eq(1), eq(SPLIT_POSITION_TOP_OR_LEFT),
                isNull(), isNull());
    }

    @Test
    @UiThreadTest
    public void startTasks_multiInstancesNotSupported_launchesSingleTask() {
        doReturn(STAGE_TYPE_UNDEFINED).when(mStageCoordinator).getCurrentStageTypeOfTask(anyInt());
        doReturn(false).when(mMultiInstanceHelper).supportsMultiInstanceSplit(any(), anyInt());
        Intent startIntent = createStartIntent("startActivity");
        ActivityManager.RecentTaskInfo recentTaskInfo1 = createRecentTaskInfo(startIntent);
        ActivityManager.RecentTaskInfo recentTaskInfo2 = createRecentTaskInfo(startIntent);
        doReturn(recentTaskInfo1).when(mRecentTasks).findTaskInBackground(eq(1));
        doReturn(recentTaskInfo2).when(mRecentTasks).findTaskInBackground(eq(2));

        mSplitScreenController.startTasks(1, null /* options1 */, 2, null /* options2 */,
                SPLIT_POSITION_TOP_OR_LEFT, SNAP_TO_2_50_50, null /* remoteTransition */,
                null /* instanceId */);

        verify(mRecentTasks).removeSplitPair(1);
        verify(mRecentTasks).removeSplitPair(2);
        verify(mStageCoordinator).startTasks(eq(1), isNull(), eq(INVALID_TASK_ID), isNull(),
                eq(SPLIT_POSITION_TOP_OR_LEFT), eq(SNAP_TO_2_50_50), isNull(), isNull());
    }

    @Test
    public void startTasks_multiInstancesSupported_startsBothTasks() {
        doReturn(STAGE_TYPE_UNDEFINED).when(mStageCoordinator).getCurrentStageTypeOfTask(anyInt());
        doReturn(true).when(mMultiInstanceHelper).supportsMultiInstanceSplit(any(), anyInt());
        Intent startIntent = createStartIntent("startActivity");
        ActivityManager.RecentTaskInfo recentTaskInfo1 = createRecentTaskInfo(startIntent);
        ActivityManager.RecentTaskInfo recentTaskInfo2 = createRecentTaskInfo(startIntent);
        doReturn(recentTaskInfo1).when(mRecentTasks).findTaskInBackground(eq(1));
        doReturn(recentTaskInfo2).when(mRecentTasks).findTaskInBackground(eq(2));

        mSplitScreenController.startTasks(1, null /* options1 */, 2, null /* options2 */,
                SPLIT_POSITION_TOP_OR_LEFT, SNAP_TO_2_50_50, null /* remoteTransition */,
                null /* instanceId */);

        verify(mRecentTasks, never()).removeSplitPair(anyInt());
        verify(mStageCoordinator).startTasks(eq(1), isNull(), eq(2), isNull(),
                eq(SPLIT_POSITION_TOP_OR_LEFT), eq(SNAP_TO_2_50_50), isNull(), isNull());
    }

    @Test
    public void startIntent_forceLaunchNewTaskTrue_skipsBackgroundTasks() {
        Intent startIntent = createStartIntent("startActivity");
        PendingIntent pendingIntent =
                PendingIntent.getActivity(mContext, 0, startIntent, FLAG_IMMUTABLE);
        mSplitScreenController.startIntent(pendingIntent, mContext.getUserId(), null,
                SPLIT_POSITION_TOP_OR_LEFT, null /* options */, null /* hideTaskToken */,
                null /* wct */, true /* forceLaunchNewTask */, DEFAULT_DISPLAY);
        verify(mRecentTasks, never()).findTaskInBackground(any(), anyInt(), any());
    }

    @Test
    public void startIntent_forceLaunchNewTaskFalse_checksBackgroundTasks() {
        Intent startIntent = createStartIntent("startActivity");
        PendingIntent pendingIntent =
                PendingIntent.getActivity(mContext, 0, startIntent, FLAG_IMMUTABLE);
        mSplitScreenController.startIntent(pendingIntent, mContext.getUserId(), null,
                SPLIT_POSITION_TOP_OR_LEFT, null /* options */, null /* hideTaskToken */,
                null /* wct */, false /* forceLaunchNewTask */, DEFAULT_DISPLAY);
        verify(mRecentTasks).findTaskInBackground(any(), anyInt(), any());
    }

    @Test
    public void testSwitchSplitPosition_checksIsSplitScreenVisible() {
        final String reason = "test";
        when(mSplitScreenController.isSplitScreenVisible()).thenReturn(true, false);
        mSplitScreenController.switchSplitPosition(reason);
        mSplitScreenController.switchSplitPosition(reason);
        verify(mStageCoordinator, times(1)).switchSplitPosition(reason);
    }

    @Test
    public void testIsTwaActivity_hasMetadata_returnsTrue() throws Exception {
        ComponentName componentName = new ComponentName("com.example.twa", "MainActivity");
        Context mockUserContext = mock(Context.class);
        PackageManager mockPm = mock(PackageManager.class);
        ActivityInfo activityInfo = new ActivityInfo();
        Bundle metaData = new Bundle();
        metaData.putString("android.support.customtabs.trusted.DEFAULT_URL", "https://twa.com");
        activityInfo.metaData = metaData;

        doReturn(mockPm).when(mSpiedContext).getPackageManager();
        doReturn(mockUserContext).when(mSpiedContext).createContextAsUser(any(), anyInt());
        doReturn(mockPm).when(mockUserContext).getPackageManager();
        doReturn(activityInfo).when(mockPm).getActivityInfo(eq(componentName), anyInt());

        boolean isTwa = mSplitScreenController.isTwaActivity(componentName, 0);
        assertEquals(true, isTwa);
    }

    @Test
    public void testIsTwaActivity_noMetadata_returnsFalse() throws Exception {
        ComponentName componentName = new ComponentName("com.example.non_twa", "MainActivity");
        Context mockUserContext = mock(Context.class);
        PackageManager mockPm = mock(PackageManager.class);
        ActivityInfo activityInfo = new ActivityInfo();

        doReturn(mockPm).when(mSpiedContext).getPackageManager();
        doReturn(mockUserContext).when(mSpiedContext).createContextAsUser(any(), anyInt());
        doReturn(mockPm).when(mockUserContext).getPackageManager();
        doReturn(activityInfo).when(mockPm).getActivityInfo(eq(componentName), anyInt());

        boolean isTwa = mSplitScreenController.isTwaActivity(componentName, 0);
        assertEquals(false, isTwa);
    }

    @Test
    public void testIsTwaActivity_throwsException_returnsFalse() throws Exception {
        ComponentName componentName = new ComponentName("com.example.error", "MainActivity");
        Context mockUserContext = mock(Context.class);
        PackageManager mockPm = mock(PackageManager.class);

        doReturn(mockPm).when(mSpiedContext).getPackageManager();
        doReturn(mockUserContext).when(mSpiedContext).createContextAsUser(any(), anyInt());
        doReturn(mockPm).when(mockUserContext).getPackageManager();
        doThrow(new PackageManager.NameNotFoundException()).when(mockPm).getActivityInfo(
                eq(componentName), anyInt());

        boolean isTwa = mSplitScreenController.isTwaActivity(componentName, 0);
        assertEquals(false, isTwa);
    }

    @Test
    public void testMatchPackageAndUser_twaActivity_blocksSplit() {
        doReturn(true).when(mSplitScreenController).isTwaActivity(any(), anyInt());

        boolean matched = mSplitScreenController.matchPackageAndUser("com.example.app1", 0,
                "com.example.app2", 0, true /* isTwaActivity */);

        assertEquals(false, matched);
    }

    @Test
    public void testCloseTask_delegatesToStageCoordinator() {
        final int taskId = 123;
        mSplitScreenController.closeTask(taskId, true /* hideAndRemove */);
        verify(mStageCoordinator).closeTask(eq(taskId), eq(true));

        mSplitScreenController.closeTask(taskId, false /* hideAndRemove */);
        verify(mStageCoordinator).closeTask(eq(taskId), eq(false));
    }

    private Intent createStartIntent(String activityName) {
        Intent intent = new Intent();
        intent.setComponent(new ComponentName(mContext, activityName));
        return intent;
    }

    private ActivityManager.RunningTaskInfo createTaskInfo(int winMode, int actType,
            Intent strIntent) {
        ActivityManager.RunningTaskInfo info = new ActivityManager.RunningTaskInfo();
        info.configuration.windowConfiguration.setActivityType(actType);
        info.configuration.windowConfiguration.setWindowingMode(winMode);
        info.supportsMultiWindow = true;
        info.supportsMultiWindowWithoutConstraints = true;
        info.baseIntent = strIntent;
        info.baseActivity = strIntent.getComponent();
        info.token = new WindowContainerToken(mock(IWindowContainerToken.class));
        info.userId = mContext.getUserId();
        ActivityInfo activityInfo = new ActivityInfo();
        activityInfo.packageName = info.baseActivity.getPackageName();
        activityInfo.name = info.baseActivity.getClassName();
        info.topActivityInfo = activityInfo;
        return info;
    }

    private ActivityManager.RecentTaskInfo createRecentTaskInfo(Intent intent) {
        ActivityManager.RecentTaskInfo info = new ActivityManager.RecentTaskInfo();
        info.baseIntent = intent;
        info.baseActivity = intent.getComponent();
        info.userId = mContext.getUserId();
        return info;
    }

    @Test
    public void notificationIntent_fullscreenAppOpensOnRight() {
        ActivityManager.RunningTaskInfo other = createTaskInfo(WINDOWING_MODE_FULLSCREEN,
                ACTIVITY_TYPE_STANDARD, new Intent().setComponent(
                        new ComponentName("other.app", "OtherActivity")));
        when(mRecentTasks.getTopRunningTask(any())).thenReturn(other);
        PendingIntent intent = PendingIntent.getActivity(mContext, 0,
                createStartIntent("notificationActivity"), FLAG_IMMUTABLE);
        mSplitScreenController.startPendingIntent(intent, mContext.getUserId(), null, null);
        verify(mStageCoordinator).startIntent(eq(intent), any(),
                eq(SPLIT_POSITION_BOTTOM_OR_RIGHT), any(), any(), any(),
                eq(DEFAULT_DISPLAY));
    }

    @Test
    public void notificationIntent_splitReplacesUnfocusedSide() {
        for (boolean rightFocused : new boolean[]{false, true}) {
            org.mockito.Mockito.clearInvocations(mStageCoordinator);
            doReturn(true).when(mSplitScreenController).isSplitScreenVisible();
            ActivityManager.RunningTaskInfo left = createTaskInfo(WINDOWING_MODE_MULTI_WINDOW,
                    ACTIVITY_TYPE_STANDARD, new Intent().setComponent(
                            new ComponentName("left.app", "LeftActivity")));
            ActivityManager.RunningTaskInfo right = createTaskInfo(WINDOWING_MODE_MULTI_WINDOW,
                    ACTIVITY_TYPE_STANDARD, new Intent().setComponent(
                            new ComponentName("right.app", "RightActivity")));
            right.isFocused = rightFocused;
            left.isFocused = !rightFocused;
            doReturn(left).when(mSplitScreenController).getTaskInfo(SPLIT_POSITION_TOP_OR_LEFT);
            doReturn(right).when(mSplitScreenController).getTaskInfo(SPLIT_POSITION_BOTTOM_OR_RIGHT);
            PendingIntent intent = PendingIntent.getActivity(mContext, 0,
                    createStartIntent("notificationActivity"), FLAG_IMMUTABLE);
            mSplitScreenController.startPendingIntent(intent, mContext.getUserId(), null, null);
            verify(mStageCoordinator).startIntent(eq(intent), any(),
                    eq(rightFocused ? SPLIT_POSITION_TOP_OR_LEFT : SPLIT_POSITION_BOTTOM_OR_RIGHT),
                    any(), any(), any(), eq(DEFAULT_DISPLAY));
        }
    }

    @Test
    public void notificationIntent_homeFallsBackToFullscreenSend() throws Exception {
        ActivityManager.RunningTaskInfo home = createTaskInfo(WINDOWING_MODE_FULLSCREEN,
                android.app.WindowConfiguration.ACTIVITY_TYPE_HOME, createStartIntent("home"));
        when(mRecentTasks.getTopRunningTask(any())).thenReturn(home);
        PendingIntent intent = mock(PendingIntent.class);
        when(intent.getIntent()).thenReturn(createStartIntent("notificationActivity"));
        Bundle options = new Bundle();
        mSplitScreenController.startPendingIntent(intent, mContext.getUserId(), null, options);
        verify(intent).send(eq(mSpiedContext), eq(0), isNull(), isNull(), isNull(), isNull(),
                eq(options));
        verify(mStageCoordinator, never()).startIntent(any(), any(), anyInt(), any(), any(), any(),
                anyInt());
    }

    @Test
    public void replaceVisiblePairMemberSwapsInsteadOfLaunchingOrEvicting() {
        ActivityManager.RunningTaskInfo source = new ActivityManager.RunningTaskInfo();
        source.taskId = 10;
        ActivityManager.RunningTaskInfo other = new ActivityManager.RunningTaskInfo();
        other.taskId = 20;
        other.displayId = DEFAULT_DISPLAY;
        other.supportsMultiWindow = true;
        SplitScreenController.AppDragSlot slot = new SplitScreenController.AppDragSlot(
                0, -1, new Rect(0, 0, 1000, 800), new Rect(0, 0, 1000, 800), true);
        doReturn(slot).when(mSplitScreenController).getReplaceSplitSlot(10);
        doReturn(slot).when(mSplitScreenController).getReplaceSplitSlot(20);
        doReturn(java.util.Arrays.asList(10, 20)).when(mSplitScreenController).getSplitLeafTaskIds();
        when(mTaskOrganizer.getRunningTaskInfo(10)).thenReturn(source);
        assertTrue(mSplitScreenController.replaceSplitTask(other, slot, 10));
        verify(mStageCoordinator).swapSplitTask(10);
        verify(mStageCoordinator, never()).replacePairTask(any(), any());
        verify(mStageCoordinator, never()).startTaskInSplitSlot(any(), any());
    }

    @Test
    public void replaceSplitTaskRoutesPairAndQuarterToExistingReplacementPaths() {
        ActivityManager.RunningTaskInfo task = new ActivityManager.RunningTaskInfo();
        task.taskId = 42;
        task.displayId = DEFAULT_DISPLAY;
        task.supportsMultiWindow = true;
        for (int leaf : new int[]{-1, 4}) {
            org.mockito.Mockito.clearInvocations(mStageCoordinator);
            SplitScreenController.AppDragSlot slot = new SplitScreenController.AppDragSlot(
                    0, -1, new Rect(0, 0, 1000, 800), new Rect(0, 0, 1000, 800),
                    true, leaf, false, 9);
            doReturn(slot).when(mSplitScreenController).getReplaceSplitSlot(10);
            when(mStageCoordinator.startTaskInSplitSlot(task, slot)).thenReturn(true);
            assertTrue(mSplitScreenController.replaceSplitTask(task, slot, 10));
            if (leaf < 0) {
                verify(mStageCoordinator).replacePairTask(task, slot);
                verify(mStageCoordinator, never()).startTaskInSplitSlot(any(), any());
            } else {
                verify(mStageCoordinator).startTaskInSplitSlot(task, slot);
                verify(mStageCoordinator, never()).replacePairTask(any(), any());
            }
        }
    }

    @Test
    public void replaceSplitTaskRejectsStaleFreeAndIncompatibleDestinations() {
        ActivityManager.RunningTaskInfo task = new ActivityManager.RunningTaskInfo();
        task.displayId = DEFAULT_DISPLAY;
        task.supportsMultiWindow = true;
        Rect bounds = new Rect(0, 0, 1000, 800);
        SplitScreenController.AppDragSlot fresh = new SplitScreenController.AppDragSlot(
                0, -1, bounds, bounds, true, 4, false, 9);
        doReturn(fresh).when(mSplitScreenController).getReplaceSplitSlot(10);
        assertFalse(mSplitScreenController.replaceSplitTask(task,
                new SplitScreenController.AppDragSlot(0, -1, bounds, bounds, true, 4, false, 8), 10));
        assertFalse(mSplitScreenController.replaceSplitTask(task,
                new SplitScreenController.AppDragSlot(0, -1, bounds, bounds, false, 4, false, 9), 10));
        task.minWidth = 1001;
        assertFalse(mSplitScreenController.replaceSplitTask(task, fresh, 10));
        verify(mStageCoordinator, never()).startTaskInSplitSlot(any(), any());
        verify(mStageCoordinator, never()).replacePairTask(any(), any());
    }

    @Test
    public void recentAndInstanceReplacementLaunchNothingWithoutAnOfferedSlot() {
        ActivityManager.RunningTaskInfo task = new ActivityManager.RunningTaskInfo();
        task.taskId = 42;
        task.displayId = DEFAULT_DISPLAY;
        task.supportsMultiWindow = true;
        SplitScreenController.AppDragSlot slot = new SplitScreenController.AppDragSlot(
                0, -1, new Rect(0, 0, 1000, 800), new Rect(0, 0, 1000, 800), true);
        // The coordinator offers no slot for an external split.
        doReturn(true).when(mSplitScreenController).canMutateSplitTask(10);
        assertFalse(mSplitScreenController.replaceSplitTask(task, slot, 10));
        assertFalse(mSplitScreenController.replaceSplitTaskInstance(42, 10));
        verify(mStageCoordinator, never()).replacePairTask(any(), any());
        verify(mStageCoordinator, never()).startTaskInSplitSlot(any(), any());
        verify(mStageCoordinator, never()).replaceSplitTaskInstance(anyInt(), any());
    }

    @Test
    public void instanceReplacementLeavesATaskOnAnotherDisplayAlone() {
        SplitScreenController.AppDragSlot slot = new SplitScreenController.AppDragSlot(
                0, -1, new Rect(0, 0, 1000, 800), new Rect(0, 0, 1000, 800), true);
        doReturn(slot).when(mSplitScreenController).getReplaceSplitSlot(10);
        ActivityManager.RunningTaskInfo task = new ActivityManager.RunningTaskInfo();
        task.taskId = 42;
        task.displayId = DEFAULT_DISPLAY + 1;
        when(mTaskOrganizer.getRunningTaskInfo(42)).thenReturn(task);

        assertFalse(mSplitScreenController.replaceSplitTaskInstance(42, 10));
        verify(mStageCoordinator, never()).replaceSplitTaskInstance(anyInt(), any());

        task.displayId = DEFAULT_DISPLAY;
        mSplitScreenController.replaceSplitTaskInstance(42, 10);
        verify(mStageCoordinator).replaceSplitTaskInstance(42, slot);
    }

    @Test
    public void floatingSplit_usesVisualCentreAndExistingInsertionApi() {
        ActivityManager.RunningTaskInfo task = new ActivityManager.RunningTaskInfo();
        task.taskId = 42;
        task.displayId = DEFAULT_DISPLAY;
        task.isFloatingWindow = true;
        task.supportsMultiWindow = true;
        task.supportsMultiWindowWithoutConstraints = true;
        task.configuration.windowConfiguration.setActivityType(ACTIVITY_TYPE_STANDARD);
        task.configuration.windowConfiguration.setWindowingMode(WINDOWING_MODE_FREEFORM);
        task.configuration.windowConfiguration.setBounds(new Rect(0, 0, 1000, 800));
        task.positionInParent = new android.graphics.Point(1500, 900);
        task.floatingWindowScale = 0.5f;
        when(mTaskOrganizer.getRunningTaskInfo(42)).thenReturn(task);
        when(mStageCoordinator.isSplitScreenVisible()).thenReturn(true);
        when(mStageCoordinator.canMutateSplit()).thenReturn(true);
        doReturn(4).when(mSplitScreenController).getSplitCapacity(DEFAULT_DISPLAY);
        doReturn(2).when(mSplitScreenController).getOccupiedSplitSlots(DEFAULT_DISPLAY);
        SplitScreenController.AppDragSlot upper = new SplitScreenController.AppDragSlot(
                1, 2, new Rect(1280, 0, 2560, 790), new Rect(1280, 0, 2560, 800),
                false, 1, true, 4);
        SplitScreenController.AppDragSlot lower = new SplitScreenController.AppDragSlot(
                1, 2, new Rect(1280, 810, 2560, 1600), new Rect(1280, 800, 2560, 1600),
                false, 1, false, 4);
        doReturn(java.util.List.of(upper, lower)).when(mSplitScreenController)
                .getAppDragSlots(eq(DEFAULT_DISPLAY), anyInt());
        mSplitScreenController.moveFloatingTaskToSplit(42);
        ArgumentCaptor<Runnable> action = ArgumentCaptor.forClass(Runnable.class);
        verify(mMainExecutor).execute(action.capture());
        action.getValue().run();
        verify(mStageCoordinator).startTaskInSplitSlot(task, lower);
    }

    @Test
    public void floatingSplit_withoutGroupLaunchesPairNearestWindow() throws Exception {
        ActivityManager.RunningTaskInfo task = new ActivityManager.RunningTaskInfo();
        task.taskId = 42;
        task.displayId = DEFAULT_DISPLAY;
        task.isFloatingWindow = true;
        task.supportsMultiWindow = true;
        task.supportsMultiWindowWithoutConstraints = true;
        task.configuration.windowConfiguration.setActivityType(ACTIVITY_TYPE_STANDARD);
        task.configuration.windowConfiguration.setWindowingMode(WINDOWING_MODE_FREEFORM);
        task.configuration.windowConfiguration.setBounds(new Rect(1500, 400, 2000, 900));
        ActivityManager.RunningTaskInfo behind = new ActivityManager.RunningTaskInfo();
        behind.taskId = 43;
        behind.displayId = DEFAULT_DISPLAY;
        behind.isVisible = true;
        behind.supportsMultiWindow = true;
        behind.supportsMultiWindowWithoutConstraints = true;
        behind.configuration.windowConfiguration.setWindowingMode(WINDOWING_MODE_FULLSCREEN);
        behind.configuration.windowConfiguration.setActivityType(
                android.app.WindowConfiguration.ACTIVITY_TYPE_STANDARD);
        when(mTaskOrganizer.getRunningTaskInfo(42)).thenReturn(task);
        when(activityTaskManager.getTasks(100, false, false, DEFAULT_DISPLAY))
                .thenReturn(java.util.List.of(task, behind));
        when(mStageCoordinator.canStartSplitEntry()).thenReturn(true);
        doReturn(2).when(mSplitScreenController).getSplitCapacity(DEFAULT_DISPLAY);
        SplitScreenController.AppDragSlot left = new SplitScreenController.AppDragSlot(
                0, -1, new Rect(0, 0, 1270, 1600), new Rect(0, 0, 1280, 1600), false);
        SplitScreenController.AppDragSlot right = new SplitScreenController.AppDragSlot(
                1, -1, new Rect(1290, 0, 2560, 1600), new Rect(1280, 0, 2560, 1600), false);
        doReturn(java.util.List.of(left, right)).when(mSplitScreenController)
                .getAppDragSlots(eq(DEFAULT_DISPLAY), anyInt());
        mSplitScreenController.moveFloatingTaskToSplit(42);
        ArgumentCaptor<Runnable> action = ArgumentCaptor.forClass(Runnable.class);
        verify(mMainExecutor).execute(action.capture());
        action.getValue().run();
        verify(mStageCoordinator).startFloatingPair(42, 43, 1);
        verify(activityTaskManager).getTasks(100, false, false, DEFAULT_DISPLAY);
    }

    @Test
    public void floatingSplit_rechecksTaskDeathAtExecution() {
        mSplitScreenController.moveFloatingTaskToSplit(42);
        ArgumentCaptor<Runnable> action = ArgumentCaptor.forClass(Runnable.class);
        verify(mMainExecutor).execute(action.capture());
        action.getValue().run();
        verify(mStageCoordinator, never()).startTaskInSplitSlot(any(), any());
    }


    @Test
    public void sidebarImmutableIntentCarriesInstanceFlagsAndDisallowsPictureInPicture() {
        Intent activity = createStartIntent("multiActivity");
        PendingIntent pending = PendingIntent.getActivity(mContext, 0, activity, FLAG_IMMUTABLE);
        ActivityManager.RunningTaskInfo visible = createTaskInfo(WINDOWING_MODE_MULTI_WINDOW,
                ACTIVITY_TYPE_STANDARD, activity);
        visible.taskId = 91;
        visible.userId = mContext.getUserId();
        when(mTaskOrganizer.getRunningTasks()).thenReturn(new java.util.ArrayList<>(java.util.List.of(visible)));
        when(mStageCoordinator.getCurrentStageTypeOfTask(91)).thenReturn(SplitScreen.STAGE_TYPE_MAIN);
        when(mMultiInstanceHelper.supportsMultiInstanceSplit(activity.getComponent(), visible.userId))
                .thenReturn(true);
        when(mStageCoordinator.startSidebarIntent(any(), any(), any(), any())).thenReturn(true);
        SplitScreenController.AppDragSlot slot = new SplitScreenController.AppDragSlot(
                SPLIT_POSITION_TOP_OR_LEFT, 2, new Rect(0, 0, 800, 600),
                new Rect(0, 0, 800, 600), false, 0, false, 1);
        android.app.ActivityOptions supplied = android.app.ActivityOptions.makeBasic();
        supplied.setLaunchDisplayId(7);
        assertTrue(mSplitScreenController.startSidebarIntent(pending, visible.userId, null,
                supplied.toBundle(), slot));
        verify(mStageCoordinator).startSidebarIntent(eq(pending), mIntentCaptor.capture(),
                mLaunchOptionsCaptor.capture(), eq(slot));
        int required = FLAG_ACTIVITY_MULTIPLE_TASK | Intent.FLAG_ACTIVITY_NEW_TASK;
        assertTrue(pending.isImmutable());
        assertEquals(7, android.app.ActivityOptions.fromBundle(mLaunchOptionsCaptor.getValue())
                .getLaunchDisplayId());
        assertEquals(required, android.app.ActivityOptions.fromBundle(mLaunchOptionsCaptor.getValue())
                .getPendingIntentLaunchFlags() & required);
        assertEquals(0, mIntentCaptor.getValue().getFlags() & FLAG_ACTIVITY_NO_USER_ACTION);
        assertEquals(0, mLaunchOptionsCaptor.getValue()
                .getInt("android.activity.pendingIntentLaunchFlags") & FLAG_ACTIVITY_NO_USER_ACTION);
        assertTrue(android.app.ActivityOptions.fromBundle(mLaunchOptionsCaptor.getValue())
                .disallowEnterPictureInPictureWhileLaunching());
    }
}
