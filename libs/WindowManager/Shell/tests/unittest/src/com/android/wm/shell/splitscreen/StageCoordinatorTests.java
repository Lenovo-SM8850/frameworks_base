/*
 * Copyright (C) 2020 The Android Open Source Project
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
import static android.app.WindowConfiguration.WINDOWING_MODE_FREEFORM;
import static android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN;
import static android.app.WindowConfiguration.WINDOWING_MODE_UNDEFINED;
import static android.view.Display.DEFAULT_DISPLAY;
import static android.view.WindowManager.TRANSIT_CLOSE;
import static android.window.WindowContainerTransaction.HierarchyOp.HIERARCHY_OP_TYPE_DISALLOW_OVERRIDE_BOUNDS_FOR_CHILDREN;
import static android.window.WindowContainerTransaction.HierarchyOp.HIERARCHY_OP_TYPE_LAUNCH_TASK;
import static android.window.WindowContainerTransaction.HierarchyOp.HIERARCHY_OP_TYPE_PENDING_INTENT;
import static android.window.WindowContainerTransaction.HierarchyOp.HIERARCHY_OP_TYPE_START_SHORTCUT;

import static com.android.wm.shell.Flags.FLAG_ENABLE_FLEXIBLE_TWO_APP_SPLIT;
import static com.android.wm.shell.shared.split.SplitScreenConstants.SNAP_TO_2_50_50;
import static com.android.wm.shell.shared.split.SplitScreenConstants.SPLIT_INDEX_UNDEFINED;
import static com.android.wm.shell.shared.split.SplitScreenConstants.SPLIT_POSITION_BOTTOM_OR_RIGHT;
import static com.android.wm.shell.shared.split.SplitScreenConstants.SPLIT_POSITION_TOP_OR_LEFT;
import static com.android.wm.shell.shared.split.SplitScreenConstants.SPLIT_POSITION_UNDEFINED;
import static com.android.wm.shell.splitscreen.SplitScreen.STAGE_TYPE_MAIN;
import static com.android.wm.shell.splitscreen.SplitScreen.STAGE_TYPE_SIDE;
import static com.android.wm.shell.splitscreen.SplitScreen.STAGE_TYPE_UNDEFINED;
import static com.android.wm.shell.splitscreen.SplitScreenController.EXIT_REASON_DESKTOP_MODE;
import static com.android.wm.shell.splitscreen.SplitScreenController.EXIT_REASON_DRAG_DIVIDER;
import static com.android.wm.shell.splitscreen.SplitScreenController.EXIT_REASON_UNKNOWN;
import static com.android.wm.shell.transition.Transitions.TRANSIT_SPLIT_DISMISS;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.ArgumentMatchers.notNull;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.ActivityManager;
import android.app.ActivityOptions;
import android.app.IActivityTaskManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.content.res.Configuration;
import android.graphics.Rect;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.view.SurfaceControl;
import android.window.DisplayAreaInfo;
import android.window.RemoteTransition;
import android.window.TransitionRequestInfo;
import android.window.WindowContainerToken;
import android.window.WindowContainerTransaction;
import android.window.WindowContainerTransaction.HierarchyOp;
import android.window.WindowContainerTransaction.HierarchyOp.HierarchyOpType;

import androidx.annotation.Nullable;
import androidx.test.annotation.UiThreadTest;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.internal.logging.InstanceId;
import com.android.testing.wm.util.MockToken;
import com.android.window.flags.Flags;
import com.android.wm.shell.RootDisplayAreaOrganizer;
import com.android.wm.shell.RootTaskDisplayAreaOrganizer;
import com.android.wm.shell.ShellTaskOrganizer;
import com.android.wm.shell.ShellTestCase;
import com.android.wm.shell.TestRunningTaskInfoBuilder;
import com.android.wm.shell.TestShellExecutor;
import com.android.wm.shell.bubbles.BubbleController;
import com.android.wm.shell.common.DisplayController;
import com.android.wm.shell.common.DisplayImeController;
import com.android.wm.shell.common.DisplayInsetsController;
import com.android.wm.shell.common.LaunchAdjacentController;
import com.android.wm.shell.common.ShellExecutor;
import com.android.wm.shell.common.SyncTransactionQueue;
import com.android.wm.shell.common.split.SplitDecorManager;
import com.android.wm.shell.common.split.SplitLayout;
import com.android.wm.shell.common.split.SplitState;
import com.android.wm.shell.desktopmode.DesktopUserRepositories;
import com.android.wm.shell.desktopmode.data.DesktopRepository;
import com.android.wm.shell.shared.TransactionPool;
import com.android.wm.shell.shared.desktopmode.FakeDesktopState;
import com.android.wm.shell.splitscreen.SplitScreen.SplitScreenListener;
import com.android.wm.shell.sysui.ShellController;
import com.android.wm.shell.sysui.ShellInit;
import com.android.wm.shell.transition.DefaultMixedHandler;
import com.android.wm.shell.transition.FocusTransitionObserver;
import com.android.wm.shell.transition.HomeTransitionObserver;
import com.android.wm.shell.transition.TransitionLeashManager;
import com.android.wm.shell.transition.Transitions;

import com.google.android.msdl.domain.MSDLPlayer;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Tests for {@link StageCoordinator}
 */
@SmallTest
@RunWith(AndroidJUnit4.class)
public class StageCoordinatorTests extends ShellTestCase {
    @Rule
    public final SetFlagsRule setFlagsRule = new SetFlagsRule();

    @Mock
    private ShellTaskOrganizer mTaskOrganizer;
    @Mock
    private SyncTransactionQueue mSyncQueue;
    @Mock
    private StageTaskListener mMainStage;
    @Mock
    private StageTaskListener mSideStage;
    @Mock
    private SplitLayout mSplitLayout;
    @Mock
    private DisplayController mDisplayController;
    @Mock
    private DisplayImeController mDisplayImeController;
    @Mock
    private DisplayInsetsController mDisplayInsetsController;
    @Mock
    private TransactionPool mTransactionPool;
    @Mock
    private LaunchAdjacentController mLaunchAdjacentController;
    @Mock
    private DefaultMixedHandler mDefaultMixedHandler;
    @Mock
    private SplitState mSplitState;
    @Mock
    private RootTaskDisplayAreaOrganizer mRootTDAOrganizer;
    @Mock
    private RootDisplayAreaOrganizer mRootDisplayAreaOrganizer;
    @Mock
    private MSDLPlayer mMSDLPlayer;
    @Mock
    private DesktopUserRepositories mDesktopUserRepositories;
    @Mock
    private DesktopRepository mDesktopRepository;
    @Mock
    private BubbleController mBubbleController;
    private FakeDesktopState mDesktopState;
    private IActivityTaskManager mIActivityTaskManager;

    @Mock
    private SurfaceControl.Transaction mTransaction;

    private final Rect mBounds1 = new Rect(10, 20, 30, 40);
    private final Rect mBounds2 = new Rect(5, 10, 15, 20);
    private final Rect mRootBounds = new Rect(0, 0, 45, 60);
    private final int mTaskId = 18;

    private SurfaceControl mRootLeash;
    private SurfaceControl mDividerLeash;
    private ActivityManager.RunningTaskInfo mSplitRootTaskInfo;
    private StageCoordinator mStageCoordinator;
    private SplitScreenTransitions mSplitScreenTransitions;
    private SplitScreenListener mSplitScreenListener;
    private IBinder mBinder;
    private ActivityManager.RunningTaskInfo mRunningTaskInfo;
    private RemoteTransition mRemoteTransition;
    private Transitions mTransitions;
    private final TestShellExecutor mMainExecutor = new TestShellExecutor();
    private final ShellExecutor mAnimExecutor = new TestShellExecutor();
    private final Handler mMainHandler = new Handler(Looper.getMainLooper());
    private final DisplayAreaInfo mDisplayAreaInfo = new DisplayAreaInfo(new MockToken().token(),
            DEFAULT_DISPLAY, 0);
    private final ActivityManager.RunningTaskInfo mMainChildTaskInfo =
            new TestRunningTaskInfoBuilder().setVisible(true).build();
    private final ArgumentCaptor<WindowContainerTransaction> mWctCaptor =
            ArgumentCaptor.forClass(WindowContainerTransaction.class);
    private final WindowContainerTransaction mWct = spy(new WindowContainerTransaction());

    @Before
    @UiThreadTest
    public void setup() {
        MockitoAnnotations.initMocks(this);
        mTransitions = spy(createTestTransitions());
        WindowContainerToken token = mock(WindowContainerToken.class);
        mDividerLeash = new SurfaceControl.Builder().setName("fakeDivider").build();
        when(mRootDisplayAreaOrganizer.getDisplayTokenForDisplay(anyInt()))
                .thenReturn(mock(WindowContainerToken.class));
        mDesktopState = new FakeDesktopState();

        mStageCoordinator = spy(new StageCoordinator(mContext, DEFAULT_DISPLAY, mSyncQueue,
                mTaskOrganizer, mMainStage, mSideStage, mDisplayController, mDisplayImeController,
                mDisplayInsetsController, mSplitLayout, mTransitions, mTransactionPool,
                mMainExecutor, mMainHandler, Optional.empty(), mLaunchAdjacentController,
                Optional.empty(), mSplitState, Optional.empty(),
                Optional.of(mDesktopUserRepositories),
                mRootTDAOrganizer,
                mRootDisplayAreaOrganizer, mDesktopState, mIActivityTaskManager, mMSDLPlayer,
                Optional.of(mBubbleController), Optional.empty()));
        mSplitScreenTransitions = spy(mStageCoordinator.getSplitTransitions());
        mSplitScreenListener = mock(SplitScreenListener.class);
        mStageCoordinator.setSplitTransitions(mSplitScreenTransitions);
        mBinder = mock(IBinder.class);
        mRunningTaskInfo = mock(ActivityManager.RunningTaskInfo.class);
        mRemoteTransition = mock(RemoteTransition.class);
        mRunningTaskInfo.token = token;

        when(mRemoteTransition.getDebugName()).thenReturn("");
        when(token.asBinder()).thenReturn(mBinder);
        when(mRunningTaskInfo.getToken()).thenReturn(token);
        when(mTaskOrganizer.getRunningTaskInfo(mTaskId)).thenReturn(mRunningTaskInfo);
        when(mTaskOrganizer.startNewTransition(anyInt(), any())).thenReturn(new Binder());
        when(mRootTDAOrganizer.getDisplayAreaInfo(DEFAULT_DISPLAY)).thenReturn(mDisplayAreaInfo);
        mDesktopState.setCanEnterDesktopMode(false);
        when(mDesktopUserRepositories.getCurrent()).thenReturn(mDesktopRepository);

        when(mSplitLayout.getTopLeftBounds()).thenReturn(mBounds1);
        when(mSplitLayout.getBottomRightBounds()).thenReturn(mBounds2);
        when(mSplitLayout.getRootBounds()).thenReturn(mRootBounds);
        when(mSplitLayout.isLeftRightSplit()).thenReturn(false);
        when(mSplitLayout.applyTaskChanges(any(), any(), any())).thenReturn(true);
        when(mSplitLayout.getDividerLeash()).thenReturn(mDividerLeash);

        when(mBubbleController.hasBubbles()).thenReturn(false);

        mSplitRootTaskInfo = new TestRunningTaskInfoBuilder().build();
        mRootLeash = new SurfaceControl.Builder().setName("splitRoot").build();
        mStageCoordinator.onTaskAppeared(mSplitRootTaskInfo, mRootLeash);

        mSideStage.mRootTaskInfo = new TestRunningTaskInfoBuilder().build();
        mMainStage.mRootTaskInfo = new TestRunningTaskInfoBuilder().build();
        SurfaceControl mainRootLeash = new SurfaceControl.Builder().setName("mainRoot").build();
        SurfaceControl sideRootLeash = new SurfaceControl.Builder().setName("sideRoot").build();
        mMainStage.mRootLeash = mainRootLeash;
        mSideStage.mRootLeash = sideRootLeash;
        SurfaceControl mainDimLayer = new SurfaceControl.Builder().setName("mainDim").build();
        SurfaceControl sideDimLayer = new SurfaceControl.Builder().setName("sideDim").build();
        mMainStage.mDimLayer = mainDimLayer;
        mSideStage.mDimLayer = sideDimLayer;
        doReturn(mock(SplitDecorManager.class)).when(mMainStage).getSplitDecorManager();
        doReturn(mock(SplitDecorManager.class)).when(mSideStage).getSplitDecorManager();

        doAnswer(invocation -> {
            Consumer<ActivityManager.RunningTaskInfo> consumer = invocation.getArgument(0);
            consumer.accept(mMainChildTaskInfo);
            return null;
        }).when(mMainStage).doForAllChildTaskInfos(any());
    }

    @Test
    public void canMutateSplit_requiresVisibleActiveSplit() {
        assertFalse(mStageCoordinator.canMutateSplit());
        doReturn(true).when(mStageCoordinator).isSplitActive();
        assertFalse(mStageCoordinator.canMutateSplit());
        doReturn(true).when(mStageCoordinator).isSplitScreenVisible();
        assertTrue(mStageCoordinator.canMutateSplit());
    }

    @Test
    public void canMutateSplit_rejectsDividerDragFlingAndSwap() {
        doReturn(true).when(mStageCoordinator).isSplitActive();
        doReturn(true).when(mStageCoordinator).isSplitScreenVisible();
        mStageCoordinator.onDividerInteractionChanged(true);
        assertFalse(mStageCoordinator.canMutateSplit());
        mStageCoordinator.onDividerInteractionChanged(false);
        assertTrue(mStageCoordinator.canMutateSplit());
        when(mSplitLayout.isCurrentlyDividerFlinging()).thenReturn(true);
        assertFalse(mStageCoordinator.canMutateSplit());
        when(mSplitLayout.isCurrentlyDividerFlinging()).thenReturn(false);
        when(mSplitLayout.isCurrentlySwapping()).thenReturn(true);
        assertFalse(mStageCoordinator.canMutateSplit());
        when(mSplitLayout.isCurrentlySwapping()).thenReturn(false);
        assertTrue(mStageCoordinator.canMutateSplit());
    }

    @Test
    public void canMutateSplit_tracksAnimationWithoutReplacingListener() {
        doReturn(true).when(mStageCoordinator).isSplitActive();
        doReturn(true).when(mStageCoordinator).isSplitScreenVisible();
        SplitScreen.SplitInvocationListener listener = mock(SplitScreen.SplitInvocationListener.class);
        mStageCoordinator.registerSplitAnimationListener(listener, Runnable::run);
        mStageCoordinator.notifySplitAnimationStatus(true);
        assertFalse(mStageCoordinator.canMutateSplit());
        verify(listener).onSplitAnimationInvoked(true);
        mStageCoordinator.notifySplitAnimationStatus(false);
        assertTrue(mStageCoordinator.canMutateSplit());
        verify(listener).onSplitAnimationInvoked(false);
    }

    @Test
    public void canMutateSplit_rejectsPendingResizeAndDismiss() {
        doReturn(true).when(mStageCoordinator).isSplitActive();
        doReturn(true).when(mStageCoordinator).isSplitScreenVisible();
        mSplitScreenTransitions.mPendingResize = mock(SplitScreenTransitions.TransitSession.class);
        assertFalse(mStageCoordinator.canMutateSplit());
        mSplitScreenTransitions.mPendingResize = null;
        mSplitScreenTransitions.mPendingDismiss = mock(SplitScreenTransitions.DismissSession.class);
        assertFalse(mStageCoordinator.canMutateSplit());
        mSplitScreenTransitions.mPendingDismiss = null;
        assertTrue(mStageCoordinator.canMutateSplit());
    }

    @Test
    public void testMoveToStage_splitActiveBackground() {
        when(mStageCoordinator.isSplitActive()).thenReturn(true);

        mStageCoordinator.moveToStage(mSplitRootTaskInfo, SPLIT_POSITION_BOTTOM_OR_RIGHT, mWct);

        // TODO(b/349828130) Address this once we remove index_undefined called
        verify(mStageCoordinator).prepareEnterSplitScreen(eq(mWct), eq(mSplitRootTaskInfo),
                eq(SPLIT_POSITION_BOTTOM_OR_RIGHT), eq(false), eq(SPLIT_INDEX_UNDEFINED));
        verify(mMainStage).reparentTopTask(eq(mWct));
        assertEquals(SPLIT_POSITION_BOTTOM_OR_RIGHT, mStageCoordinator.getSideStagePosition());
        assertEquals(SPLIT_POSITION_TOP_OR_LEFT, mStageCoordinator.getMainStagePosition());
    }

    @Test
    public void testMoveToStage_splitActiveForeground() {
        when(mStageCoordinator.isSplitActive()).thenReturn(true);
        when(mStageCoordinator.isSplitScreenVisible()).thenReturn(true);
        // Assume current side stage is top or left.
        mStageCoordinator.setSideStagePosition(SPLIT_POSITION_TOP_OR_LEFT, null);

        mStageCoordinator.moveToStage(mSplitRootTaskInfo, SPLIT_POSITION_BOTTOM_OR_RIGHT, mWct);

        // TODO(b/349828130) Address this once we remove index_undefined called
        verify(mStageCoordinator).prepareEnterSplitScreen(eq(mWct), eq(mSplitRootTaskInfo),
                eq(SPLIT_POSITION_BOTTOM_OR_RIGHT), eq(false), eq(SPLIT_INDEX_UNDEFINED));
        assertEquals(SPLIT_POSITION_BOTTOM_OR_RIGHT, mStageCoordinator.getMainStagePosition());
        assertEquals(SPLIT_POSITION_TOP_OR_LEFT, mStageCoordinator.getSideStagePosition());
    }

    @Test
    public void testMoveToStage_splitInactive() {
        mStageCoordinator.moveToStage(mSplitRootTaskInfo, SPLIT_POSITION_BOTTOM_OR_RIGHT, mWct);

        // TODO(b/349828130) Address this once we remove index_undefined called
        verify(mStageCoordinator).prepareEnterSplitScreen(eq(mWct), eq(mSplitRootTaskInfo),
                eq(SPLIT_POSITION_BOTTOM_OR_RIGHT), eq(false), eq(SPLIT_INDEX_UNDEFINED));
        assertEquals(SPLIT_POSITION_BOTTOM_OR_RIGHT, mStageCoordinator.getSideStagePosition());
    }

    @Test
    public void testRootTaskInfoChanged_updatesSplitLayout() {
        mStageCoordinator.onTaskInfoChanged(mSplitRootTaskInfo);

        verify(mSplitLayout).updateConfiguration(any(Configuration.class), eq(DEFAULT_DISPLAY));
    }

    @Test
    public void testLayoutChanged_topLeftSplitPosition_updatesUnfoldStageBounds() {
        mStageCoordinator.setSideStagePosition(SPLIT_POSITION_TOP_OR_LEFT, null);
        mStageCoordinator.registerSplitScreenListener(mSplitScreenListener);
        clearInvocations(mSplitScreenListener);

        mStageCoordinator.onLayoutSizeChanged(mSplitLayout);

        verify(mSplitScreenListener).onSplitBoundsChanged(mRootBounds, mBounds2, mBounds1);
    }

    @Test
    public void testLayoutChanged_bottomRightSplitPosition_updatesUnfoldStageBounds() {
        mStageCoordinator.setSideStagePosition(SPLIT_POSITION_BOTTOM_OR_RIGHT, null);
        mStageCoordinator.registerSplitScreenListener(mSplitScreenListener);
        clearInvocations(mSplitScreenListener);

        mStageCoordinator.onLayoutSizeChanged(mSplitLayout);

        verify(mSplitScreenListener).onSplitBoundsChanged(mRootBounds, mBounds1, mBounds2);
    }

    @Test
    public void testResolveStartStage_beforeSplitActivated_setsStagePosition() {
        mStageCoordinator.setSideStagePosition(SPLIT_POSITION_TOP_OR_LEFT, null /* wct */);

        mStageCoordinator.resolveStartStage(STAGE_TYPE_UNDEFINED, SPLIT_POSITION_BOTTOM_OR_RIGHT,
                null /* options */, null /* wct */);
        assertEquals(mStageCoordinator.getSideStagePosition(), SPLIT_POSITION_BOTTOM_OR_RIGHT);
        verify(mStageCoordinator).updateActivityOptions(any(), eq(SPLIT_POSITION_BOTTOM_OR_RIGHT));

        mStageCoordinator.resolveStartStage(STAGE_TYPE_UNDEFINED, SPLIT_POSITION_TOP_OR_LEFT,
                null /* options */, null /* wct */);
        assertEquals(mStageCoordinator.getSideStagePosition(), SPLIT_POSITION_TOP_OR_LEFT);
        verify(mStageCoordinator).updateActivityOptions(any(), eq(SPLIT_POSITION_TOP_OR_LEFT));
    }

    @Test
    public void testResolveStartStage_afterSplitActivated_retrievesStagePosition() {
        when(mStageCoordinator.isSplitScreenVisible()).thenReturn(true);
        mStageCoordinator.setSideStagePosition(SPLIT_POSITION_TOP_OR_LEFT, null /* wct */);

        mStageCoordinator.resolveStartStage(STAGE_TYPE_UNDEFINED, SPLIT_POSITION_TOP_OR_LEFT,
                null /* options */, null /* wct */);
        assertEquals(mStageCoordinator.getSideStagePosition(), SPLIT_POSITION_TOP_OR_LEFT);
        verify(mStageCoordinator).updateActivityOptions(any(), eq(SPLIT_POSITION_TOP_OR_LEFT));

        mStageCoordinator.resolveStartStage(STAGE_TYPE_UNDEFINED, SPLIT_POSITION_BOTTOM_OR_RIGHT,
                null /* options */, null /* wct */);
        assertEquals(mStageCoordinator.getMainStagePosition(), SPLIT_POSITION_BOTTOM_OR_RIGHT);
        verify(mStageCoordinator).updateActivityOptions(any(), eq(SPLIT_POSITION_BOTTOM_OR_RIGHT));
    }

    @Test
    public void testResolveStartStage_setsSideStagePosition() {
        mStageCoordinator.setSideStagePosition(SPLIT_POSITION_TOP_OR_LEFT, null /* wct */);

        mStageCoordinator.resolveStartStage(STAGE_TYPE_SIDE, SPLIT_POSITION_BOTTOM_OR_RIGHT,
                null /* options */, null /* wct */);
        assertEquals(mStageCoordinator.getSideStagePosition(), SPLIT_POSITION_BOTTOM_OR_RIGHT);

        mStageCoordinator.resolveStartStage(STAGE_TYPE_MAIN, SPLIT_POSITION_BOTTOM_OR_RIGHT,
                null /* options */, null /* wct */);
        assertEquals(mStageCoordinator.getMainStagePosition(), SPLIT_POSITION_BOTTOM_OR_RIGHT);
    }

    @Test
    public void testResolveStartStage_retrievesStagePosition() {
        mStageCoordinator.setSideStagePosition(SPLIT_POSITION_TOP_OR_LEFT, null /* wct */);

        mStageCoordinator.resolveStartStage(STAGE_TYPE_SIDE, SPLIT_POSITION_UNDEFINED,
                null /* options */, null /* wct */);
        assertEquals(mStageCoordinator.getSideStagePosition(), SPLIT_POSITION_TOP_OR_LEFT);

        mStageCoordinator.resolveStartStage(STAGE_TYPE_MAIN, SPLIT_POSITION_UNDEFINED,
                null /* options */, null /* wct */);
        assertEquals(mStageCoordinator.getMainStagePosition(), SPLIT_POSITION_BOTTOM_OR_RIGHT);
    }

    @Test
    public void testFinishEnterSplitScreen_applySurfaceLayout() {
        mStageCoordinator.finishEnterSplitScreen(mTransaction);

        verify(mSplitLayout, atLeastOnce())
                .applySurfaceChanges(eq(mTransaction), any(), any(), any(), any(), eq(false));
    }

    @Test
    public void finishEnterSplitScreen_withValidDividerLeash_reparentsLeash() {
        // The default setup provides a valid divider leash.
        mStageCoordinator.finishEnterSplitScreen(mTransaction);

        // Verify that the divider leash is reparented to the root task leash.
        verify(mTransaction).reparent(eq(mDividerLeash), eq(mRootLeash));
    }

    @Test
    public void finishEnterSplitScreen_withNullDividerLeash_doesNotReparent() {
        // Setup: Divider leash is null.
        when(mSplitLayout.getDividerLeash()).thenReturn(null);

        mStageCoordinator.finishEnterSplitScreen(mTransaction);

        // Verify that reparent is not called for the divider leash, as it's null.
        // The root leash is the parent for the divider, so this check is specific enough.
        verify(mTransaction, never()).reparent(any(SurfaceControl.class), eq(mRootLeash));
    }

    @Test
    public void finishEnterSplitScreen_withInvalidDividerLeash_doesNotReparent() {
        // Setup: Divider leash is invalid.
        SurfaceControl invalidLeash = mock(SurfaceControl.class);
        when(invalidLeash.isValid()).thenReturn(false);
        when(mSplitLayout.getDividerLeash()).thenReturn(invalidLeash);

        mStageCoordinator.finishEnterSplitScreen(mTransaction);

        // Verify that reparent is not called for the invalid leash.
        verify(mTransaction, never()).reparent(eq(invalidLeash), any());
    }

    @Test
    public void testAddActivityOptions_addsBackgroundActivitiesFlags() {
        Bundle bundle = mStageCoordinator.resolveStartStage(STAGE_TYPE_MAIN,
                SPLIT_POSITION_UNDEFINED, null /* options */, null /* wct */);
        ActivityOptions options = ActivityOptions.fromBundle(bundle);

        assertThat(options.getLaunchRootTask()).isEqualTo(mMainStage.mRootTaskInfo.token);
        assertThat(options.getPendingIntentBackgroundActivityStartMode())
                .isEqualTo(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS);
    }

    @Test
    public void testExitSplitScreenAfterFoldedAndWakeUp() {
        when(mMainStage.isFocused()).thenReturn(true);
        when(mMainStage.getTopVisibleChildTaskId()).thenReturn(INVALID_TASK_ID);
        mSideStage.mRootTaskInfo = new TestRunningTaskInfoBuilder().setVisible(true).build();
        mMainStage.mRootTaskInfo = new TestRunningTaskInfoBuilder().setVisible(true).build();
        when(mStageCoordinator.isSplitActive()).thenReturn(true);
        when(mStageCoordinator.isSplitScreenVisible()).thenReturn(true);
        when(mStageCoordinator.willSleepOnFold()).thenReturn(true);

        mStageCoordinator.onFoldedStateChanged(true);

        assertEquals(mStageCoordinator.getLastActiveStage(), STAGE_TYPE_MAIN);

        mStageCoordinator.onStartedWakingUp();

        verify(mTaskOrganizer).startNewTransition(eq(TRANSIT_SPLIT_DISMISS), notNull());
    }

    @Test
    public void testSplitIntentAndTaskWithPippedApp_launchFullscreen() {
        int taskId = 9;
        mStageCoordinator.setMixedHandler(mDefaultMixedHandler);
        PendingIntent pendingIntent = mock(PendingIntent.class);
        // Test launching second task full screen
        when(mDefaultMixedHandler.isIntentInPip(pendingIntent)).thenReturn(true);
        mStageCoordinator.startIntentAndTask(
                pendingIntent,
                null /*fillInIntent*/,
                null /*option1*/,
                taskId,
                null /*option2*/,
                0 /*splitPosition*/,
                1 /*snapPosition*/,
                mRemoteTransition /*remoteTransition*/,
                null /*instanceId*/);
        verify(mSplitScreenTransitions, times(1)).startFullscreenTransition(mWctCaptor.capture(),
                any());
        WindowContainerTransaction wct1 = mWctCaptor.getValue();
        HierarchyOp op1 = getHierarchyOpForType(wct1, HIERARCHY_OP_TYPE_LAUNCH_TASK);
        assertThat(op1).isNotNull();
        Bundle options1 = op1.getLaunchOptions();
        assertThat(options1).isNotNull();
        assertThat(getLaunchWindowingMode(options1)).isEqualTo(WINDOWING_MODE_FULLSCREEN);

        // Test launching first intent fullscreen
        when(mDefaultMixedHandler.isIntentInPip(pendingIntent)).thenReturn(false);
        when(mDefaultMixedHandler.isTaskInPip(taskId, mTaskOrganizer)).thenReturn(true);
        mStageCoordinator.startIntentAndTask(
                pendingIntent,
                null /*fillInIntent*/,
                null /*option1*/,
                taskId,
                null /*option2*/,
                0 /*splitPosition*/,
                1 /*snapPosition*/,
                mRemoteTransition /*remoteTransition*/,
                null /*instanceId*/);
        verify(mSplitScreenTransitions, times(2)).startFullscreenTransition(mWctCaptor.capture(),
                any());
        WindowContainerTransaction wct2 = mWctCaptor.getValue();
        HierarchyOp op2 = getHierarchyOpForType(wct2, HIERARCHY_OP_TYPE_PENDING_INTENT);
        assertThat(op2).isNotNull();
        Bundle options2 = op2.getLaunchOptions();
        assertThat(options2).isNotNull();
        assertThat(getLaunchWindowingMode(options2)).isEqualTo(WINDOWING_MODE_FULLSCREEN);
    }

    @Test
    public void testSplitIntentsWithPippedApp_launchFullscreen() {
        mStageCoordinator.setMixedHandler(mDefaultMixedHandler);
        PendingIntent pendingIntent = mock(PendingIntent.class);
        PendingIntent pendingIntent2 = mock(PendingIntent.class);
        // Test launching second task full screen
        when(mDefaultMixedHandler.isIntentInPip(pendingIntent)).thenReturn(true);
        mStageCoordinator.startIntents(
                pendingIntent,
                null /*fillInIntent*/,
                null /*shortcutInfo1*/,
                new Bundle(),
                pendingIntent2,
                null /*fillInIntent2*/,
                null /*shortcutInfo1*/,
                new Bundle(),
                0 /*splitPosition*/,
                1 /*snapPosition*/,
                mRemoteTransition /*remoteTransition*/,
                null /*instanceId*/);
        verify(mSplitScreenTransitions, times(1)).startFullscreenTransition(mWctCaptor.capture(),
                any());
        WindowContainerTransaction wct1 = mWctCaptor.getValue();
        HierarchyOp op1 = getHierarchyOpForType(wct1, HIERARCHY_OP_TYPE_PENDING_INTENT);
        assertThat(op1).isNotNull();
        Bundle options1 = op1.getLaunchOptions();
        assertThat(options1).isNotNull();
        assertThat(getLaunchWindowingMode(options1)).isEqualTo(WINDOWING_MODE_FULLSCREEN);

        // Test launching first intent fullscreen
        when(mDefaultMixedHandler.isIntentInPip(pendingIntent)).thenReturn(false);
        when(mDefaultMixedHandler.isIntentInPip(pendingIntent2)).thenReturn(true);
        mStageCoordinator.startIntents(
                pendingIntent,
                null /*fillInIntent*/,
                null /*shortcutInfo1*/,
                new Bundle(),
                pendingIntent2,
                null /*fillInIntent2*/,
                null /*shortcutInfo1*/,
                new Bundle(),
                0 /*splitPosition*/,
                1 /*snapPosition*/,
                mRemoteTransition /*remoteTransition*/,
                null /*instanceId*/);
        verify(mSplitScreenTransitions, times(2)).startFullscreenTransition(mWctCaptor.capture(),
                any());
        WindowContainerTransaction wct2 = mWctCaptor.getValue();
        HierarchyOp op2 = getHierarchyOpForType(wct2, HIERARCHY_OP_TYPE_PENDING_INTENT);
        assertThat(op2).isNotNull();
        Bundle options2 = op2.getLaunchOptions();
        assertThat(options2).isNotNull();
        assertThat(getLaunchWindowingMode(options2)).isEqualTo(WINDOWING_MODE_FULLSCREEN);
    }

    @Test
    public void startTask_ensureWindowingModeCleared() {
        mStageCoordinator.startTask(mTaskId, SPLIT_POSITION_TOP_OR_LEFT, null /*options*/,
                null, SPLIT_INDEX_UNDEFINED);
        verify(mSplitScreenTransitions).startEnterTransition(anyInt(),
                mWctCaptor.capture(), any(), any(), anyInt(), anyBoolean(), anyInt());

        int windowingMode = mWctCaptor.getValue().getChanges().get(mBinder).getWindowingMode();
        assertEquals(windowingMode, WINDOWING_MODE_UNDEFINED);
    }

    @Test
    public void startTasksOnSingleFreeformWindow_ensureWindowingModeClearedAndLaunchFullScreen() {
        mDisplayAreaInfo.configuration.windowConfiguration.setWindowingMode(
                WINDOWING_MODE_FREEFORM);
        when(mRunningTaskInfo.getWindowingMode()).thenReturn(WINDOWING_MODE_FREEFORM);
        mDesktopRepository.addTask(DEFAULT_DISPLAY, mTaskId, false, mBounds1);
        when(mDesktopRepository.isActiveTask(mTaskId)).thenReturn(true);

        mStageCoordinator.startTasks(mTaskId, null, INVALID_TASK_ID, null,
                SPLIT_POSITION_TOP_OR_LEFT, SNAP_TO_2_50_50, mRemoteTransition,
                InstanceId.fakeInstanceId(0));

        verify(mSplitScreenTransitions).startFullscreenTransition(mWctCaptor.capture(), any());
        int windowingMode = mWctCaptor.getValue().getChanges().get(mBinder).getWindowingMode();
        assertEquals(windowingMode, WINDOWING_MODE_UNDEFINED);
        assertThat(mWctCaptor.getValue().getHierarchyOps().stream().filter(
                        HierarchyOp::isReparent).findFirst().get()
                .getNewParent()).isNull();
    }

    @Test
    public void testDismiss_freeformDisplay() {
        mDisplayAreaInfo.configuration.windowConfiguration.setWindowingMode(
                WINDOWING_MODE_FREEFORM);
        when(mStageCoordinator.isSplitActive()).thenReturn(true);

        WindowContainerTransaction wct = new WindowContainerTransaction();
        mStageCoordinator.prepareExitSplitScreen(STAGE_TYPE_MAIN, wct, EXIT_REASON_DRAG_DIVIDER);

        assertEquals(wct.getChanges().get(mMainChildTaskInfo.token.asBinder()).getWindowingMode(),
                WINDOWING_MODE_FULLSCREEN);
    }

    @Test
    public void testDismiss_freeformDisplayToDesktop() {
        mDisplayAreaInfo.configuration.windowConfiguration.setWindowingMode(
                WINDOWING_MODE_FREEFORM);
        when(mStageCoordinator.isSplitActive()).thenReturn(true);

        WindowContainerTransaction wct = new WindowContainerTransaction();
        mStageCoordinator.prepareExitSplitScreen(STAGE_TYPE_MAIN, wct, EXIT_REASON_DESKTOP_MODE);

        WindowContainerTransaction.Change c =
                wct.getChanges().get(mMainChildTaskInfo.token.asBinder());
        assertFalse(c != null && c.getWindowingMode() == WINDOWING_MODE_FULLSCREEN);
    }

    @Test
    public void testDismiss_fullscreenDisplay() {
        when(mStageCoordinator.isSplitActive()).thenReturn(true);

        WindowContainerTransaction wct = new WindowContainerTransaction();
        mStageCoordinator.prepareExitSplitScreen(STAGE_TYPE_MAIN, wct, EXIT_REASON_DRAG_DIVIDER);

        assertEquals(wct.getChanges().get(mMainChildTaskInfo.token.asBinder()).getWindowingMode(),
                WINDOWING_MODE_UNDEFINED);
    }

    @Test
    public void testDismiss_fullscreenDisplayToDesktop() {
        when(mStageCoordinator.isSplitActive()).thenReturn(true);

        WindowContainerTransaction wct = new WindowContainerTransaction();
        mStageCoordinator.prepareExitSplitScreen(STAGE_TYPE_MAIN, wct, EXIT_REASON_DESKTOP_MODE);

        WindowContainerTransaction.Change c =
                wct.getChanges().get(mMainChildTaskInfo.token.asBinder());
        assertFalse(c != null && c.getWindowingMode() == WINDOWING_MODE_FULLSCREEN);
    }

    @Test
    public void prepareExitSplitScreen_doesNotUpdateSplitLayout() {
        // Setup: Stage coordinator is in an active split state.
        when(mStageCoordinator.isSplitActive()).thenReturn(true);
        WindowContainerTransaction wct = new WindowContainerTransaction();

        // Action: Prepare to exit split screen.
        mStageCoordinator.prepareExitSplitScreen(STAGE_TYPE_MAIN, wct, EXIT_REASON_UNKNOWN);

        // Verification: The split layout configuration should not be updated upon exiting.
        verify(mSplitLayout, never()).updateConfiguration(any(), anyInt());
    }

    @Test
    public void updateActivityOptions_withBubbles_setsLaunchBounds() {
        when(mBubbleController.hasBubbles()).thenReturn(true);
        Bundle bundle = new Bundle();

        mStageCoordinator.updateActivityOptions(bundle, SPLIT_POSITION_TOP_OR_LEFT);
        ActivityOptions options = ActivityOptions.fromBundle(bundle);

        assertThat(options.getLaunchBounds()).isEqualTo(new Rect());
    }

    @Test
    public void updateActivityOptions_noBubbles_doesNotSetLaunchBounds() {
        when(mBubbleController.hasBubbles()).thenReturn(false);
        Bundle bundle = new Bundle();

        mStageCoordinator.updateActivityOptions(bundle, SPLIT_POSITION_TOP_OR_LEFT);
        ActivityOptions options = ActivityOptions.fromBundle(bundle);

        assertThat(options.getLaunchBounds()).isNull();
    }

    @Test
    public void onRootTaskAppeared_disableChildTaskBounds() {
        // root tasks for stages are created in setUp, mark them set
        mMainStage.mHasRootTask = true;
        mSideStage.mHasRootTask = true;

        mStageCoordinator.onRootTaskAppeared();

        ArgumentCaptor<WindowContainerTransaction> wctCaptor =
                ArgumentCaptor.forClass(WindowContainerTransaction.class);
        verify(mSyncQueue).queue(wctCaptor.capture());

        WindowContainerTransaction capturedWct = wctCaptor.getValue();
        if (Flags.idempotentWctResolution()) {
            assertThat(capturedWct.getChanges()).containsKey(mMainStage.mRootTaskInfo.token
                    .asBinder());
            assertThat(capturedWct.getChanges().get(mMainStage.mRootTaskInfo.token.asBinder())
                    .getDisallowOverrideBoundsForChildren()).isTrue();
            assertThat(capturedWct.getChanges()).containsKey(mSideStage.mRootTaskInfo.token
                    .asBinder());
            assertThat(capturedWct.getChanges().get(mSideStage.mRootTaskInfo.token.asBinder())
                    .getDisallowOverrideBoundsForChildren()).isTrue();
        } else {
            List<HierarchyOp> disableChildBoundsOps = capturedWct.getHierarchyOps().stream()
                    .filter(op -> op.getType()
                            == HIERARCHY_OP_TYPE_DISALLOW_OVERRIDE_BOUNDS_FOR_CHILDREN)
                    .toList();
            assertThat(disableChildBoundsOps).hasSize(2);
            HierarchyOp op = disableChildBoundsOps.getFirst();
            assertThat(op.getContainer()).isEqualTo(mMainStage.mRootTaskInfo.token.asBinder());
            assertThat(op.getDisallowOverrideBoundsForChildren()).isTrue();
            op = disableChildBoundsOps.get(1);
            assertThat(op.getContainer()).isEqualTo(mSideStage.mRootTaskInfo.token.asBinder());
            assertThat(op.getDisallowOverrideBoundsForChildren()).isTrue();
        }
    }

    @Test(expected = IllegalStateException.class)
    public void moveSplitScreenRoot_whenRootNotFound_throwsException() {
        mStageCoordinator.mSplitRootTaskInfo = null;
        mStageCoordinator.prepareMovingSplitScreenRoot(mWct, DEFAULT_DISPLAY + 1,
                true /* OnTop */);
    }

    @Test
    public void moveSplitScreenRoot_whenTargetIsSameDisplay_doesNothing() {
        final int targetDisplayId = mSplitRootTaskInfo.displayId;
        mStageCoordinator.prepareMovingSplitScreenRoot(mWct, targetDisplayId, true /* OnTop */);

        verify(mWct, never()).reparent(any(), any(), anyBoolean());
    }

    @Test
    public void moveSplitScreenRoot_whenTargetIsDifferentDisplay_reparentsRoot() {
        final int currentDisplayId = mSplitRootTaskInfo.displayId;
        final int targetDisplayId = currentDisplayId + 1;

        WindowContainerToken splitRootTaskInfoToken = mSplitRootTaskInfo.getToken();
        WindowContainerToken targetDisplayAreaToken = new MockToken().token();
        DisplayAreaInfo targetDisplayAreaInfo = new DisplayAreaInfo(targetDisplayAreaToken,
                targetDisplayId, 0);
        when(mRootTDAOrganizer.getDisplayAreaInfo(targetDisplayId))
                .thenReturn(targetDisplayAreaInfo);
        mStageCoordinator.prepareMovingSplitScreenRoot(mWct, targetDisplayId, true /* OnTop */);

        verify(mWct).reparent(eq(splitRootTaskInfoToken), eq(targetDisplayAreaToken), eq(true));
    }

    @Test
    public void moveSplitScreenRoot_whenTargetDisplayAreaNotFound_doesNothing() {
        final int currentDisplayId = mSplitRootTaskInfo.displayId;
        final int targetDisplayId = currentDisplayId + 1;

        // Setup current root, but no target display area
        WindowContainerToken splitRootTaskInfoToken = mSplitRootTaskInfo.getToken();
        when(mRootTDAOrganizer.getDisplayAreaInfo(targetDisplayId)).thenReturn(null);
        mStageCoordinator.prepareMovingSplitScreenRoot(mWct, targetDisplayId, true /* OnTop */);

        verify(mWct, never()).reparent(any(), any(), anyBoolean());
    }

    @Test(expected = IllegalStateException.class)
    public void moveSplitScreenRoot_notOnTop_whenRootNotFound_throwsException() {
        mStageCoordinator.mSplitRootTaskInfo = null;
        mStageCoordinator.prepareMovingSplitScreenRoot(mWct, DEFAULT_DISPLAY + 1,
                false /* onTop */);
    }

    @Test
    public void moveSplitScreenRoot_notOnTop_whenTargetIsSameDisplay_doesNothing() {
        final int targetDisplayId = mSplitRootTaskInfo.displayId;
        mStageCoordinator.prepareMovingSplitScreenRoot(mWct, targetDisplayId, false /* onTop */);

        verify(mWct, never()).reparent(any(), any(), anyBoolean());
    }

    @Test
    public void moveSplitScreenRoot_notOnTop_whenTargetIsDifferentDisplay_reparentsRoot() {
        final int currentDisplayId = mSplitRootTaskInfo.displayId;
        final int targetDisplayId = currentDisplayId + 1;

        WindowContainerToken splitRootTaskInfoToken = mSplitRootTaskInfo.getToken();
        WindowContainerToken targetDisplayAreaToken = new MockToken().token();
        DisplayAreaInfo targetDisplayAreaInfo = new DisplayAreaInfo(targetDisplayAreaToken,
                targetDisplayId, 0);
        when(mRootTDAOrganizer.getDisplayAreaInfo(targetDisplayId))
                .thenReturn(targetDisplayAreaInfo);
        mStageCoordinator.prepareMovingSplitScreenRoot(mWct, targetDisplayId, false /* onTop */);

        verify(mWct).reparent(eq(splitRootTaskInfoToken), eq(targetDisplayAreaToken), eq(false));
    }

    @Test
    public void moveSplitScreenRoot_notOnTop_whenTargetDisplayAreaNotFound_doesNothing() {
        final int currentDisplayId = mSplitRootTaskInfo.displayId;
        final int targetDisplayId = currentDisplayId + 1;

        // Setup current root, but no target display area
        when(mRootTDAOrganizer.getDisplayAreaInfo(targetDisplayId)).thenReturn(null);
        mStageCoordinator.prepareMovingSplitScreenRoot(mWct, targetDisplayId, false /* onTop */);

        verify(mWct, never()).reparent(any(), any(), anyBoolean());
    }

    @Test
    public void testOnChildTaskMovedToBubble_mainStageHasTask_dismissesSplitWithMainOnTop() {
        when(mMainStage.isActive()).thenReturn(true);
        when(mMainStage.getChildCount()).thenReturn(1);
        when(mSideStage.getChildCount()).thenReturn(0);
        when(mStageCoordinator.isSplitScreenVisible()).thenReturn(true);
        mStageCoordinator.onChildTaskMovedToBubble(mSideStage, /* taskId= */ 8);
        verify(mSplitScreenTransitions).startDismissTransition(any(), any(), eq(STAGE_TYPE_MAIN),
                eq(SplitScreenController.EXIT_REASON_CHILD_TASK_ENTER_BUBBLE));
    }

    @Test
    public void testOnChildTaskMovedToBubble_noTasksInSplit_dismissesSplit() {
        when(mMainStage.isActive()).thenReturn(true);
        when(mMainStage.getChildCount()).thenReturn(0);
        when(mSideStage.getChildCount()).thenReturn(0);
        when(mStageCoordinator.isSplitScreenVisible()).thenReturn(true);
        mStageCoordinator.onChildTaskMovedToBubble(mSideStage, /* taskId= */ 8);
        verify(mSplitScreenTransitions).startDismissTransition(any(), any(),
                eq(STAGE_TYPE_UNDEFINED),
                eq(SplitScreenController.EXIT_REASON_CHILD_TASK_ENTER_BUBBLE));
    }

    @Test
    public void testOnChildTaskMovedToBubble_stageHasMoreTasks_doesNothing() {
        when(mMainStage.isActive()).thenReturn(true);
        when(mSideStage.getChildCount()).thenReturn(1);
        mStageCoordinator.onChildTaskMovedToBubble(mSideStage, /* taskId= */ 8);
        verify(mSplitScreenTransitions, never()).startDismissTransition(any(), any(), anyInt(),
                anyInt());
    }

    @Test
    public void testOnChildTaskMovedToBubble_splitNotVisible_dismissesSplitWithUndefinedTopStage() {
        when(mMainStage.isActive()).thenReturn(true);
        when(mMainStage.getChildCount()).thenReturn(1);
        when(mSideStage.getChildCount()).thenReturn(0);
        when(mStageCoordinator.isSplitScreenVisible()).thenReturn(false);

        mStageCoordinator.onChildTaskMovedToBubble(mSideStage, /* taskId= */ 8);

        verify(mSplitScreenTransitions).startDismissTransition(any(), any(),
                eq(STAGE_TYPE_UNDEFINED),
                eq(SplitScreenController.EXIT_REASON_CHILD_TASK_ENTER_BUBBLE));
    }

    private MultiSplitCoordinator installMultiSplitForRestoreTest() throws Exception {
        MultiSplitCoordinator multi = mock(MultiSplitCoordinator.class);
        java.lang.reflect.Field field = StageCoordinator.class.getDeclaredField("mMultiSplit");
        field.setAccessible(true);
        field.set(mStageCoordinator, multi);
        when(multi.isActive()).thenReturn(true);
        return multi;
    }

    @Test
    public void multiSplit_pairRestorePrecedesActiveSessionGuard() throws Exception {
        MultiSplitCoordinator multi = installMultiSplitForRestoreTest();
        when(multi.restorePair(1, 2, null, null, null)).thenReturn(true);
        mStageCoordinator.startTasks(1, null, 2, null, SPLIT_POSITION_TOP_OR_LEFT,
                SNAP_TO_2_50_50, null, null);
        verify(multi).restorePair(1, 2, null, null, null);
        verify(multi, never()).rejectRemote(any());
    }

    @Test
    public void multiSplit_invalidatedPairLaunchFallsBackInsteadOfBeingIgnored() throws Exception {
        MultiSplitCoordinator multi = installMultiSplitForRestoreTest();
        doAnswer(invocation -> {
            when(multi.isActive()).thenReturn(false);
            return true;
        }).when(multi).preparePairLaunch(any(), eq(mRemoteTransition));
        mStageCoordinator.startTasks(1, null, 2, null, SPLIT_POSITION_BOTTOM_OR_RIGHT,
                SNAP_TO_2_50_50, mRemoteTransition, null);
        verify(multi).restorePair(1, 2, null, null, mRemoteTransition);
        verify(multi).preparePairLaunch(any(), eq(mRemoteTransition));
        verify(multi).forgetGroup(1);
        verify(multi).forgetGroup(2);
        verify(mSplitScreenTransitions).startEnterTransition(anyInt(), mWctCaptor.capture(),
                eq(mRemoteTransition), eq(mStageCoordinator), anyInt(), eq(false),
                eq(SNAP_TO_2_50_50));
        assertEquals(SPLIT_POSITION_BOTTOM_OR_RIGHT, mStageCoordinator.getSideStagePosition());
        assertEquals(2, mWctCaptor.getValue().getHierarchyOps().stream().filter(op ->
                op.getType() == HIERARCHY_OP_TYPE_LAUNCH_TASK).count());
        assertThat(mWctCaptor.getValue().getHierarchyOps().stream().filter(op ->
                op.getType() == HIERARCHY_OP_TYPE_LAUNCH_TASK).map(op ->
                ActivityOptions.fromBundle(op.getLaunchOptions()).getLaunchRootTask()).toList())
                .containsExactly(mSideStage.mRootTaskInfo.token, mMainStage.mRootTaskInfo.token);
    }

    @Test
    public void multiSplit_singleRestorePrecedesActiveRequestDelegation() throws Exception {
        MultiSplitCoordinator multi = installMultiSplitForRestoreTest();
        IBinder transition = new Binder();
        TransitionRequestInfo request = mock(TransitionRequestInfo.class);
        WindowContainerTransaction restored = new WindowContainerTransaction();
        when(multi.restoreRequest(transition, request)).thenReturn(restored);
        assertThat(mStageCoordinator.handleRequest(transition, request)).isSameInstanceAs(restored);
        verify(multi, never()).handleRequest(any(), any());
    }

    @Test
    @EnableFlags(FLAG_ENABLE_FLEXIBLE_TWO_APP_SPLIT)
    public void startTasks_withFlexibleTwoAppSplit_hidesDividerWhenStagesInactive() {
        // Setup: Main stage is inactive, which should trigger the condition.
        when(mMainStage.isActive()).thenReturn(false);
        when(mSideStage.isActive()).thenReturn(true);
        doReturn(true).when(mStageCoordinator).isSplitScreenVisible();

        // Action: Start two tasks.
        mStageCoordinator.startTasks(1 /* taskId1 */, null /* options1 */, 2 /* taskId2 */,
                null /* options2 */, SPLIT_POSITION_TOP_OR_LEFT, SNAP_TO_2_50_50,
                null /* remoteTransition */, null /* instanceId */);

        // Verification: The divider should be hidden because a stage is inactive.
        verify(mStageCoordinator).setDividerVisibility(eq(false), eq(null));
    }

    @Test
    @EnableFlags(FLAG_ENABLE_FLEXIBLE_TWO_APP_SPLIT)
    public void startTasks_withFlexibleTwoAppSplit_hidesDividerWhenNotVisible() {
        // Setup: Both stages are active, but split screen is not visible.
        when(mMainStage.isActive()).thenReturn(true);
        when(mSideStage.isActive()).thenReturn(true);
        doReturn(false).when(mStageCoordinator).isSplitScreenVisible();

        // Action: Start two tasks.
        mStageCoordinator.startTasks(1 /* taskId1 */, null /* options1 */, 2 /* taskId2 */,
                null /* options2 */, SPLIT_POSITION_TOP_OR_LEFT, SNAP_TO_2_50_50,
                null /* remoteTransition */, null /* instanceId */);

        // Verification: The divider should be hidden because split screen is not visible.
        verify(mStageCoordinator).setDividerVisibility(eq(false), eq(null));
    }

    @Test
    @EnableFlags(FLAG_ENABLE_FLEXIBLE_TWO_APP_SPLIT)
    public void startTasks_withFlexibleTwoAppSplit_doesNotHideDividerWhenActiveAndVisible() {
        // Setup: Both stages are active and split screen is visible.
        when(mMainStage.isActive()).thenReturn(true);
        when(mSideStage.isActive()).thenReturn(true);
        doReturn(true).when(mStageCoordinator).isSplitScreenVisible();

        // Action: Start two tasks.
        mStageCoordinator.startTasks(1 /* taskId1 */, null /* options1 */, 2 /* taskId2 */,
                null /* options2 */, SPLIT_POSITION_TOP_OR_LEFT, SNAP_TO_2_50_50,
                null /* remoteTransition */, null /* instanceId */);

        // Verification: The divider should not be hidden.
        verify(mStageCoordinator, never()).setDividerVisibility(eq(false), any());
    }

    @Test
    @DisableFlags(FLAG_ENABLE_FLEXIBLE_TWO_APP_SPLIT)
    public void startTasks_withoutFlexibleTwoAppSplit_doesNotHideDivider() {
        // Setup: Flag is disabled, and conditions for hiding are met.
        when(mMainStage.isActive()).thenReturn(false);
        doReturn(false).when(mStageCoordinator).isSplitScreenVisible();

        // Action: Start two tasks.
        mStageCoordinator.startTasks(1 /* taskId1 */, null /* options1 */, 2 /* taskId2 */,
                null /* options2 */, SPLIT_POSITION_TOP_OR_LEFT, SNAP_TO_2_50_50,
                null /* remoteTransition */, null /* instanceId */);

        // Verification: The divider should not be hidden because the flag is disabled.
        verify(mStageCoordinator, never()).setDividerVisibility(eq(false), any());
    }

    @Test
    public void testAddExitForBubblesIfNeeded_splitVisible_hasStageToTop() {
        when(mStageCoordinator.isSplitActive()).thenReturn(true);
        when(mStageCoordinator.isSplitScreenVisible()).thenReturn(true);
        doReturn(STAGE_TYPE_MAIN).when(mStageCoordinator).getCurrentStageTypeOfTask(anyInt());

        android.window.TransitionRequestInfo request =
                mock(android.window.TransitionRequestInfo.class);
        ActivityManager.RunningTaskInfo taskInfo = new TestRunningTaskInfoBuilder().build();
        when(request.getTriggerTask()).thenReturn(taskInfo);

        WindowContainerTransaction wct = new WindowContainerTransaction();
        mStageCoordinator.addExitForBubblesIfNeeded(request, wct);

        verify(mStageCoordinator).prepareExitSplitScreen(eq(STAGE_TYPE_SIDE),
                eq(wct), anyInt());
    }

    @Test
    public void testAddExitForBubblesIfNeeded_splitNotVisible_noStageToTop() {
        when(mStageCoordinator.isSplitActive()).thenReturn(true);
        when(mStageCoordinator.isSplitScreenVisible()).thenReturn(false);
        doReturn(STAGE_TYPE_MAIN).when(mStageCoordinator).getCurrentStageTypeOfTask(anyInt());

        android.window.TransitionRequestInfo request =
                mock(android.window.TransitionRequestInfo.class);
        ActivityManager.RunningTaskInfo taskInfo = new TestRunningTaskInfoBuilder().build();
        when(request.getTriggerTask()).thenReturn(taskInfo);

        WindowContainerTransaction wct = new WindowContainerTransaction();
        mStageCoordinator.addExitForBubblesIfNeeded(request, wct);

        verify(mStageCoordinator).prepareExitSplitScreen(eq(STAGE_TYPE_UNDEFINED),
                eq(wct), anyInt());
    }

    @Test
    public void startTasks_withOneTask_setsFullscreenWindowingMode() {
        mStageCoordinator.startTasks(mTaskId, null /* options1 */, INVALID_TASK_ID,
                null /* options2 */, SPLIT_POSITION_TOP_OR_LEFT, SNAP_TO_2_50_50,
                mRemoteTransition, null /* instanceId */);

        verify(mSplitScreenTransitions).startFullscreenTransition(mWctCaptor.capture(), any());
        WindowContainerTransaction wct = mWctCaptor.getValue();
        HierarchyOp op = getHierarchyOpForType(wct, HIERARCHY_OP_TYPE_LAUNCH_TASK);
        assertThat(op).isNotNull();
        Bundle options = op.getLaunchOptions();
        assertThat(options).isNotNull();
        assertThat(getLaunchWindowingMode(options)).isEqualTo(WINDOWING_MODE_FULLSCREEN);
    }

    @Test
    public void startShortcutAndTask_withOnlyShortcut_setsFullscreenWindowingMode() {
        ShortcutInfo shortcutInfo = new ShortcutInfo.Builder(mContext, "test").build();
        mStageCoordinator.startShortcutAndTask(shortcutInfo, null /* options1 */, INVALID_TASK_ID,
                null /* options2 */, SPLIT_POSITION_TOP_OR_LEFT, SNAP_TO_2_50_50, mRemoteTransition,
                null /* instanceId */);

        verify(mSplitScreenTransitions).startFullscreenTransition(mWctCaptor.capture(), any());
        WindowContainerTransaction wct = mWctCaptor.getValue();
        HierarchyOp op = getHierarchyOpForType(wct, HIERARCHY_OP_TYPE_START_SHORTCUT);
        assertThat(op).isNotNull();
        Bundle options = op.getLaunchOptions();
        assertThat(options).isNotNull();
        assertThat(getLaunchWindowingMode(options)).isEqualTo(WINDOWING_MODE_FULLSCREEN);

    }

    @Test
    public void startIntents_withOneIntent_setsFullscreenWindowingMode() {
        PendingIntent pendingIntent = mock(PendingIntent.class);
        mStageCoordinator.startIntents(pendingIntent, new Intent(), null /* shortcutInfo1 */,
                null /* options1 */, null /* pendingIntent2 */, null /* fillInIntent2 */,
                null /* shortcutInfo2 */, null /* options2 */, SPLIT_POSITION_TOP_OR_LEFT,
                SNAP_TO_2_50_50, mRemoteTransition, null /* instanceId */);

        verify(mSplitScreenTransitions).startFullscreenTransition(mWctCaptor.capture(), any());
        WindowContainerTransaction wct = mWctCaptor.getValue();
        HierarchyOp op = getHierarchyOpForType(wct, HIERARCHY_OP_TYPE_PENDING_INTENT);
        assertThat(op).isNotNull();
        Bundle options = op.getLaunchOptions();
        assertThat(options).isNotNull();
        assertThat(getLaunchWindowingMode(options)).isEqualTo(WINDOWING_MODE_FULLSCREEN);
    }

    @Test
    @EnableFlags(com.android.window.flags.Flags.FLAG_ENABLE_NON_DEFAULT_DISPLAY_SPLIT_BUGFIX)
    public void startTask_onNonDefaultDisplay_updatesSplitLayoutConfiguration() {
        // Set up non-default display.
        final int nonDefaultDisplayId = DEFAULT_DISPLAY + 1;
        final WindowContainerToken displayAreaToken = new MockToken().token();
        final DisplayAreaInfo displayAreaInfo = new DisplayAreaInfo(displayAreaToken,
                nonDefaultDisplayId, 0);
        displayAreaInfo.configuration.setTo(mContext.getResources().getConfiguration());
        displayAreaInfo.configuration.densityDpi = 480;
        when(mRootTDAOrganizer.getDisplayAreaInfo(nonDefaultDisplayId)).thenReturn(displayAreaInfo);
        // Activity options specifying non-default display.
        ActivityOptions options = ActivityOptions.makeBasic();
        options.setLaunchDisplayId(nonDefaultDisplayId);
        Bundle optionsBundle = options.toBundle();

        mStageCoordinator.startTask(
                mTaskId,
                SPLIT_POSITION_TOP_OR_LEFT,
                optionsBundle,
                /* hideTaskToken= */ null,
                SPLIT_INDEX_UNDEFINED
        );

        verify(mSplitLayout).updateConfiguration(eq(displayAreaInfo.configuration),
                eq(nonDefaultDisplayId));
    }

    private Transitions createTestTransitions() {
        ShellInit shellInit = new ShellInit(mMainExecutor);
        final Transitions t = new Transitions(mContext, shellInit, mock(ShellController.class),
                mTaskOrganizer, mTransactionPool, mock(DisplayController.class),
                mDisplayInsetsController, mMainExecutor, mMainHandler, mAnimExecutor,
                mock(TransitionLeashManager.class), mock(HomeTransitionObserver.class),
                mock(FocusTransitionObserver.class));
        shellInit.init();
        return t;
    }

    @Nullable
    private static HierarchyOp getHierarchyOpForType(WindowContainerTransaction wct,
            @HierarchyOpType int type) {
        return wct.getHierarchyOps().stream()
                .filter(o -> o.getType() == type)
                .findFirst().orElse(null);
    }

    @Test
    public void closeTask_splitNotActive_returnsNotActive() {
        when(mStageCoordinator.isSplitActive()).thenReturn(false);
        assertThat(mStageCoordinator.closeTask(mTaskId)).isEqualTo(
                CloseTaskResult.NOT_ACTIVE);
    }

    @Test
    public void closeTask_dividerFlinging_returnsDividerFlinging() {
        when(mStageCoordinator.isSplitActive()).thenReturn(true);
        when(mSplitLayout.isCurrentlyDividerFlinging()).thenReturn(true);
        assertThat(mStageCoordinator.closeTask(mTaskId)).isEqualTo(
                CloseTaskResult.DIVIDER_FLINGING);
    }

    @Test
    public void closeTask_pendingDismiss_returnsPendingDismiss() {
        when(mStageCoordinator.isSplitActive()).thenReturn(true);
        mStageCoordinator.getSplitTransitions().mPendingDismiss = mock(
                SplitScreenTransitions.DismissSession.class);
        assertThat(mStageCoordinator.closeTask(mTaskId)).isEqualTo(
                CloseTaskResult.PENDING_DISMISS);
    }

    @Test
    public void closeTask_noTaskInfo_returnsNoTaskInfo() {
        when(mStageCoordinator.isSplitActive()).thenReturn(true);
        when(mTaskOrganizer.getRunningTaskInfo(mTaskId)).thenReturn(null);
        assertThat(mStageCoordinator.closeTask(mTaskId)).isEqualTo(
                CloseTaskResult.NO_TASK_INFO);
    }

    @Test
    public void closeTask_noStage_returnsNoStage() {
        final int unknownTaskId = 128;
        when(mStageCoordinator.isSplitActive()).thenReturn(true);
        mRunningTaskInfo.parentTaskId = unknownTaskId;
        assertThat(mStageCoordinator.closeTask(mTaskId)).isEqualTo(
                CloseTaskResult.NO_STAGE);
    }

    @Test
    public void closeTask_notAllTasksToBeVanished_returnsClosedTaskSplitRemained() {
        when(mStageCoordinator.isSplitActive()).thenReturn(true);
        mRunningTaskInfo.parentTaskId = mMainStage.mRootTaskInfo.taskId;
        when(mMainStage.containsTask(mTaskId)).thenReturn(true);
        when(mMainStage.areAllTasksToBeVanished()).thenReturn(false);

        assertThat(mStageCoordinator.closeTask(mTaskId)).isEqualTo(
                CloseTaskResult.CLOSED_TASK_SPLIT_REMAINED);

        final ArgumentCaptor<WindowContainerTransaction> wctCaptor =
                ArgumentCaptor.forClass(WindowContainerTransaction.class);
        verify(mTransitions).startTransition(eq(TRANSIT_CLOSE), wctCaptor.capture(), isNull());

        final WindowContainerTransaction wct = wctCaptor.getValue();
        assertThat(wct.getHierarchyOps().size()).isEqualTo(1);
        assertThat(wct.getHierarchyOps().getFirst().getType()).isEqualTo(
                HierarchyOp.HIERARCHY_OP_TYPE_REMOVE_TASK);
        assertThat(wct.getHierarchyOps().getFirst().getContainer()).isEqualTo(
                mRunningTaskInfo.token.asBinder());
    }

    @Test
    public void closeTask_unknownStagePosition_returnsStagePositionUnknown() {
        when(mStageCoordinator.isSplitActive()).thenReturn(true);
        mRunningTaskInfo.parentTaskId = mMainStage.mRootTaskInfo.taskId;
        when(mMainStage.getChildCount()).thenReturn(1);
        when(mMainStage.containsTask(mTaskId)).thenReturn(false);
        when(mSideStage.containsTask(mTaskId)).thenReturn(false);

        assertThat(mStageCoordinator.closeTask(mTaskId)).isEqualTo(
                CloseTaskResult.STAGE_POSITION_UNKNOWN);
    }

    @Test
    public void closeTask_markClosingTaskToBeVanished() {
        when(mStageCoordinator.isSplitActive()).thenReturn(true);
        mRunningTaskInfo.parentTaskId = mMainStage.mRootTaskInfo.taskId;
        when(mMainStage.containsTask(mTaskId)).thenReturn(true);

        mStageCoordinator.closeTask(mTaskId);

        verify(mMainStage).markToBeVanished(mTaskId);
    }

    @Test
    public void closeTask_allTasksToBeVanished_dismissesSplit() {
        when(mStageCoordinator.isSplitActive()).thenReturn(true);
        mRunningTaskInfo.parentTaskId = mMainStage.mRootTaskInfo.taskId;
        when(mMainStage.containsTask(mTaskId)).thenReturn(true);
        when(mMainStage.areAllTasksToBeVanished()).thenReturn(true);
        mStageCoordinator.setSideStagePosition(SPLIT_POSITION_BOTTOM_OR_RIGHT, null);

        assertThat(mStageCoordinator.closeTask(mTaskId)).isEqualTo(
                CloseTaskResult.CLOSED_TASK_SPLIT_DISMISSED);
        final ArgumentCaptor<WindowContainerTransaction> wctCaptor =
                ArgumentCaptor.forClass(WindowContainerTransaction.class);
        verify(mSplitLayout).flingDividerToDismiss(eq(false), anyInt(), wctCaptor.capture());
        final WindowContainerTransaction wct = wctCaptor.getValue();
        assertThat(wct.getHierarchyOps().size()).isEqualTo(1);
        assertThat(wct.getHierarchyOps().getFirst().getType()).isEqualTo(
                HierarchyOp.HIERARCHY_OP_TYPE_REMOVE_TASK);
        assertThat(wct.getHierarchyOps().getFirst().getContainer()).isEqualTo(
                mRunningTaskInfo.token.asBinder());
    }

    @Test
    @EnableFlags(com.android.window.flags.Flags.FLAG_ENABLE_NON_DEFAULT_DISPLAY_SPLIT_BUGFIX)
    public void startTasks_onDifferentDisplay_reparentsSplitRoot() {
        // Setup: Define task IDs and a non-default display.
        final int taskId1 = 1;
        final int taskId2 = 2;
        final int nonDefaultDisplayId = DEFAULT_DISPLAY + 1;

        // The split root is on the default display.
        mSplitRootTaskInfo.displayId = DEFAULT_DISPLAY;

        // Task 1 is on the non-default display.
        final ActivityManager.RunningTaskInfo taskInfo1 = new TestRunningTaskInfoBuilder()
                .setTaskId(taskId1)
                .setDisplayId(nonDefaultDisplayId)
                .build();
        when(mTaskOrganizer.getRunningTaskInfo(taskId1)).thenReturn(taskInfo1);

        // Mock the display area info for the non-default display.
        final WindowContainerToken displayAreaToken = new MockToken().token();
        final DisplayAreaInfo displayAreaInfo = new DisplayAreaInfo(displayAreaToken,
                nonDefaultDisplayId, 0);
        when(mRootTDAOrganizer.getDisplayAreaInfo(nonDefaultDisplayId)).thenReturn(displayAreaInfo);

        // Action: Call startTasks.
        mStageCoordinator.startTasks(taskId1, null /* options1 */, taskId2,
                null /* options2 */, SPLIT_POSITION_TOP_OR_LEFT, SNAP_TO_2_50_50,
                null /* remoteTransition */, null /* instanceId */);

        // Verification: Check that the split root is reparented to the non-default display.
        verify(mSplitScreenTransitions).startEnterTransition(anyInt(), mWctCaptor.capture(),
                isNull(), any(), anyInt(), anyBoolean(), anyInt());
        WindowContainerTransaction wct = mWctCaptor.getValue();
        HierarchyOp op = wct.getHierarchyOps().stream()
                .filter(HierarchyOp::isReparent)
                .findFirst()
                .orElse(null);

        assertThat(op).isNotNull();
        assertThat(op.getContainer()).isEqualTo(mSplitRootTaskInfo.token.asBinder());
        assertThat(op.getNewParent()).isEqualTo(displayAreaToken.asBinder());
        assertThat(op.getToTop()).isTrue();
    }

    @Test
    @EnableFlags(com.android.window.flags.Flags.FLAG_ENABLE_NON_DEFAULT_DISPLAY_SPLIT_BUGFIX)
    public void startTasks_onSameDisplay_doesNotReparentSplitRoot() {
        // Setup: Define task IDs.
        final int taskId1 = 1;
        final int taskId2 = 2;

        // The split root is on the default display.
        mSplitRootTaskInfo.displayId = DEFAULT_DISPLAY;

        // Task 1 is also on the default display.
        final ActivityManager.RunningTaskInfo taskInfo1 = new TestRunningTaskInfoBuilder()
                .setTaskId(taskId1)
                .setDisplayId(DEFAULT_DISPLAY)
                .build();
        when(mTaskOrganizer.getRunningTaskInfo(taskId1)).thenReturn(taskInfo1);

        // Action: Call startTasks.
        mStageCoordinator.startTasks(taskId1, null /* options1 */, taskId2,
                null /* options2 */, SPLIT_POSITION_TOP_OR_LEFT, SNAP_TO_2_50_50,
                null /* remoteTransition */, null /* instanceId */);

        // Verification: Check that the split root is not reparented.
        verify(mSplitScreenTransitions).startEnterTransition(anyInt(), mWctCaptor.capture(),
                isNull(), any(), anyInt(), anyBoolean(), anyInt());
        WindowContainerTransaction wct = mWctCaptor.getValue();
        boolean hasReparentOp = wct.getHierarchyOps().stream().anyMatch(HierarchyOp::isReparent);

        assertThat(hasReparentOp).isFalse();
    }

    @Test
    @EnableFlags(com.android.window.flags.Flags.FLAG_ENABLE_NON_DEFAULT_DISPLAY_SPLIT_BUGFIX)
    public void startTasks_taskInfoNotFound_doesNotReparentSplitRoot() {
        // Setup: Define task IDs.
        final int taskId1 = 1;
        final int taskId2 = 2;

        // The split root is on the default display.
        mSplitRootTaskInfo.displayId = DEFAULT_DISPLAY;

        // Task 1 info is not found.
        when(mTaskOrganizer.getRunningTaskInfo(taskId1)).thenReturn(null);

        // Action: Call startTasks.
        mStageCoordinator.startTasks(taskId1, null /* options1 */, taskId2,
                null /* options2 */, SPLIT_POSITION_TOP_OR_LEFT, SNAP_TO_2_50_50,
                null /* remoteTransition */, null /* instanceId */);

        // Verification: Check that the split root is not reparented.
        verify(mSplitScreenTransitions).startEnterTransition(anyInt(), mWctCaptor.capture(),
                isNull(), any(), anyInt(), anyBoolean(), anyInt());
        WindowContainerTransaction wct = mWctCaptor.getValue();
        boolean hasReparentOp = wct.getHierarchyOps().stream().anyMatch(HierarchyOp::isReparent);

        assertThat(hasReparentOp).isFalse();
    }

    @Test
    @DisableFlags(com.android.window.flags.Flags.FLAG_ENABLE_NON_DEFAULT_DISPLAY_SPLIT_BUGFIX)
    public void startTasks_onDifferentDisplay_flagDisabled_doesNotReparentSplitRoot() {
        // Setup: Define task IDs and a non-default display.
        final int taskId1 = 1;
        final int taskId2 = 2;
        final int nonDefaultDisplayId = DEFAULT_DISPLAY + 1;

        // The split root is on the default display.
        mSplitRootTaskInfo.displayId = DEFAULT_DISPLAY;

        // Task 1 is on the non-default display.
        final ActivityManager.RunningTaskInfo taskInfo1 = new TestRunningTaskInfoBuilder()
                .setTaskId(taskId1)
                .setDisplayId(nonDefaultDisplayId)
                .build();
        when(mTaskOrganizer.getRunningTaskInfo(taskId1)).thenReturn(taskInfo1);

        // Mock the display area info for the non-default display.
        final WindowContainerToken displayAreaToken = new MockToken().token();
        final DisplayAreaInfo displayAreaInfo = new DisplayAreaInfo(displayAreaToken,
                nonDefaultDisplayId, 0);
        when(mRootTDAOrganizer.getDisplayAreaInfo(nonDefaultDisplayId)).thenReturn(displayAreaInfo);

        // Action: Call startTasks.
        mStageCoordinator.startTasks(taskId1, null /* options1 */, taskId2,
                null /* options2 */, SPLIT_POSITION_TOP_OR_LEFT, SNAP_TO_2_50_50,
                null /* remoteTransition */, null /* instanceId */);

        // Verification: Check that the split root is NOT reparented because the flag is disabled.
        verify(mSplitScreenTransitions).startEnterTransition(anyInt(), mWctCaptor.capture(),
                isNull(), any(), anyInt(), anyBoolean(), anyInt());
        WindowContainerTransaction wct = mWctCaptor.getValue();
        boolean hasReparentOp = wct.getHierarchyOps().stream().anyMatch(HierarchyOp::isReparent);

        assertThat(hasReparentOp).isFalse();
    }

    @Test
    public void setDividerVisibility_hideWithInvalidLeash_doesNotHide() {
        when(mTransactionPool.acquire()).thenReturn(mTransaction);

        // Make divider visible first to ensure the subsequent hide call is not a no-op.
        mStageCoordinator.setDividerVisibility(true, new SurfaceControl.Transaction());
        clearInvocations(mTransactionPool);

        // Prepare for hiding with an invalid leash.
        SurfaceControl invalidLeash = mock(SurfaceControl.class);
        when(invalidLeash.isValid()).thenReturn(false);
        when(mSplitLayout.getDividerLeash()).thenReturn(invalidLeash);

        // Action: hide the divider.
        mStageCoordinator.setDividerVisibility(false, null);

        // Verification: A transaction should not be acquired because the leash is invalid.
        // This confirms the new check is working.
        verify(mTransactionPool, never()).acquire();
    }

    @Test
    public void testOnExitingSplit_setsSplitsNotVisible() {
        // Set stages to visible initially.
        mMainStage.mVisible = true;
        mSideStage.mVisible = true;
        mMainStage.mHasChildren = true;
        mSideStage.mHasChildren = true;

        // Register a listener to verify callbacks.
        mStageCoordinator.registerSplitScreenListener(mSplitScreenListener);
        clearInvocations(mSplitScreenListener);

        // Call the method under test.
        mStageCoordinator.onExitingSplit();

        // Verify that the stages are marked as not visible and without children.
        assertFalse(mMainStage.mVisible);
        assertFalse(mSideStage.mVisible);
        assertFalse(mMainStage.mHasChildren);
        assertFalse(mSideStage.mHasChildren);

        // Verify that the visibility change is dispatched to listeners.
        verify(mSplitScreenListener).onSplitVisibilityChanged(eq(false));
    }

    @Test
    public void testGetTaskIdAt_horizontalSplit() {
        when(mStageCoordinator.isSplitScreenVisible()).thenReturn(true);
        // Horizontal split (Top/Bottom)
        Rect topBounds = new Rect(0, 0, 1000, 500);
        Rect bottomBounds = new Rect(0, 500, 1000, 1000);

        doAnswer(invocation -> {
            Rect topLeft = invocation.getArgument(0);
            Rect bottomRight = invocation.getArgument(1);
            topLeft.set(topBounds);
            bottomRight.set(bottomBounds);
            return null;
        }).when(mSplitLayout).getStageBounds(any(), any());

        // Side stage is Top/Left (so Top here)
        mStageCoordinator.setSideStagePosition(SPLIT_POSITION_TOP_OR_LEFT, null);
        when(mSideStage.getTopVisibleChildTaskId()).thenReturn(100); // Top task
        when(mMainStage.getTopVisibleChildTaskId()).thenReturn(200); // Bottom task

        // Tap at x=500. Matches topBounds X-range [0, 1000).
        // Since getTaskIdAt only checks X, it matches Top first.
        assertEquals(100, mStageCoordinator.getTaskIdAt(500, DEFAULT_DISPLAY));
    }

    @Test
    public void testGetTaskIdAt_verticalSplit() {
        when(mStageCoordinator.isSplitScreenVisible()).thenReturn(true);
        // Vertical split (Left/Right)
        Rect leftBounds = new Rect(0, 0, 500, 1000);
        Rect rightBounds = new Rect(500, 0, 1000, 1000);

        doAnswer(invocation -> {
            Rect topLeft = invocation.getArgument(0);
            Rect bottomRight = invocation.getArgument(1);
            topLeft.set(leftBounds);
            bottomRight.set(rightBounds);
            return null;
        }).when(mSplitLayout).getStageBounds(any(), any());

        // Side stage is Top/Left (so Left here)
        mStageCoordinator.setSideStagePosition(SPLIT_POSITION_TOP_OR_LEFT, null);
        when(mSideStage.getTopVisibleChildTaskId()).thenReturn(100); // Left task
        when(mMainStage.getTopVisibleChildTaskId()).thenReturn(200); // Right task

        // Tap at x=250. Matches Left [0, 500).
        assertEquals(100, mStageCoordinator.getTaskIdAt(250, DEFAULT_DISPLAY));

        // Tap at x=750. Matches Right [500, 1000).
        assertEquals(200, mStageCoordinator.getTaskIdAt(750, DEFAULT_DISPLAY));
    }

    private static int getLaunchWindowingMode(Bundle options) {
        return options.getInt("android.activity.windowingMode", 0);
    }

    private static class TestSplitSelectListener implements SplitScreen.SplitSelectListener {
        private final boolean mAlwaysEnter;

        TestSplitSelectListener(boolean alwaysEnter) {
            mAlwaysEnter = alwaysEnter;
        }

        @Override
        public boolean onRequestEnterSplitSelect(ActivityManager.RunningTaskInfo taskInfo,
                int splitPosition, Rect taskBounds, boolean startRecents,
                @Nullable WindowContainerTransaction withRecentsWct) {
            return mAlwaysEnter;
        }
    }
    @Test
    public void floatingPair_bypassesRecentsRestoreAndExitsBackgroundGroupInSameWct() throws Exception {
        MultiSplitCoordinator multi = installMultiSplitForRestoreTest();
        doReturn(true).when(mStageCoordinator).canStartSplitEntry();
        doReturn(false).when(mStageCoordinator).isSplitScreenVisible();
        doAnswer(invocation -> {
            when(multi.isActive()).thenReturn(false);
            return null;
        }).when(multi).exit(eq(-1), any());
        assertTrue(mStageCoordinator.startFloatingPair(1, 2, SPLIT_POSITION_TOP_OR_LEFT));
        ArgumentCaptor<WindowContainerTransaction> exiting =
                ArgumentCaptor.forClass(WindowContainerTransaction.class);
        verify(multi).exit(eq(-1), exiting.capture());
        verify(multi).forgetGroup(1);
        verify(multi).forgetGroup(2);
        verify(multi, never()).restorePair(anyInt(), anyInt(), any(), any(), any());
        assertEquals(2, exiting.getValue().getHierarchyOps().stream().filter(op ->
                op.getType() == WindowContainerTransaction.HierarchyOp.HIERARCHY_OP_TYPE_LAUNCH_TASK)
                .count());
    }

    private MultiSplitCoordinator installMultiForLaunchTest() throws Exception {
        MultiSplitCoordinator multi = mock(MultiSplitCoordinator.class);
        java.lang.reflect.Field field = StageCoordinator.class.getDeclaredField("mMultiSplit");
        field.setAccessible(true);
        field.set(mStageCoordinator, multi);
        when(multi.isActive()).thenReturn(true);
        when(multi.taskAtPosition(anyInt())).thenReturn(41);
        doAnswer(invocation -> {
            when(multi.isActive()).thenReturn(false);
            WindowContainerTransaction wct = invocation.getArgument(1);
            wct.reorder(mRunningTaskInfo.token, false);
            return null;
        }).when(multi).exit(anyInt(), any());
        return multi;
    }

    @Test
    public void multiLaunch_taskExitsAndStartsOrdinarySplitInSameWct() throws Exception {
        MultiSplitCoordinator multi = installMultiForLaunchTest();
        mStageCoordinator.startTask(mTaskId, SPLIT_POSITION_TOP_OR_LEFT, null, null,
                SPLIT_INDEX_UNDEFINED);
        verify(multi).exit(eq(41), mWctCaptor.capture());
        WindowContainerTransaction wct = mWctCaptor.getValue();
        verify(mSplitScreenTransitions).startEnterTransition(anyInt(), eq(wct), any(),
                any(), anyInt(), anyBoolean(), anyInt());
        assertThat(getHierarchyOpForType(wct, HIERARCHY_OP_TYPE_LAUNCH_TASK)).isNotNull();
    }

    @Test
    public void multiLaunch_intentExitsAndPreservesTransactionAndTarget() throws Exception {
        MultiSplitCoordinator multi = installMultiForLaunchTest();
        PendingIntent intent = mock(PendingIntent.class);
        when(intent.getIntent()).thenReturn(new Intent());
        WindowContainerTransaction supplied = new WindowContainerTransaction();
        supplied.setBounds(mRunningTaskInfo.token, new Rect(1, 2, 300, 400));
        mStageCoordinator.startIntent(intent, null, SPLIT_POSITION_BOTTOM_OR_RIGHT, null, null,
                supplied, SPLIT_INDEX_UNDEFINED, DEFAULT_DISPLAY);
        verify(multi).exit(eq(41), mWctCaptor.capture());
        WindowContainerTransaction wct = mWctCaptor.getValue();
        verify(mSplitScreenTransitions).startEnterTransition(anyInt(), eq(wct), any(),
                any(), anyInt(), anyBoolean(), anyInt());
        assertThat(getHierarchyOpForType(wct, HIERARCHY_OP_TYPE_PENDING_INTENT)).isNotNull();
        assertThat(wct.getChanges()).containsKey(mRunningTaskInfo.token.asBinder());
    }

    @Test
    public void multiLaunch_shortcutExitsBeforeLegacyLauncherCall() throws Exception {
        MultiSplitCoordinator multi = installMultiForLaunchTest();
        android.content.pm.LauncherApps launcher = mock(android.content.pm.LauncherApps.class);
        mContext.addMockSystemService(android.content.Context.LAUNCHER_APPS_SERVICE, launcher);
        mStageCoordinator.startShortcut("test.pkg", "shortcut", SPLIT_POSITION_TOP_OR_LEFT,
                null, android.os.UserHandle.of(0));
        verify(multi).exit(eq(41), mWctCaptor.capture());
        verify(mTaskOrganizer).applyTransaction(mWctCaptor.getValue());
        verify(launcher).startShortcut(eq("test.pkg"), eq("shortcut"), isNull(), any(),
                eq(android.os.UserHandle.of(0)));
    }

    @Test
    public void multiLaunch_combinedIntentTaskPassesRemoteToOrdinarySplit() throws Exception {
        MultiSplitCoordinator multi = installMultiForLaunchTest();
        mStageCoordinator.setMixedHandler(mDefaultMixedHandler);
        PendingIntent intent = mock(PendingIntent.class);
        when(intent.getIntent()).thenReturn(new Intent());
        mStageCoordinator.startIntentAndTask(intent, null, null, mTaskId, null,
                SPLIT_POSITION_BOTTOM_OR_RIGHT, SNAP_TO_2_50_50, mRemoteTransition, null);
        verify(multi).exit(eq(INVALID_TASK_ID), mWctCaptor.capture());
        verify(mSplitScreenTransitions).startEnterTransition(anyInt(), eq(mWctCaptor.getValue()),
                eq(mRemoteTransition), any(), anyInt(), anyBoolean(), eq(SNAP_TO_2_50_50));
    }

    @Test
    public void multiLaunch_combinedShortcutTaskPassesRemoteToOrdinarySplit() throws Exception {
        MultiSplitCoordinator multi = installMultiForLaunchTest();
        ShortcutInfo shortcut = new ShortcutInfo.Builder(mContext, "test").build();
        mStageCoordinator.startShortcutAndTask(shortcut, null, mTaskId, null,
                SPLIT_POSITION_TOP_OR_LEFT, SNAP_TO_2_50_50, mRemoteTransition, null);
        verify(multi).exit(eq(INVALID_TASK_ID), mWctCaptor.capture());
        verify(mSplitScreenTransitions).startEnterTransition(anyInt(), eq(mWctCaptor.getValue()),
                eq(mRemoteTransition), any(), anyInt(), anyBoolean(), eq(SNAP_TO_2_50_50));
    }

    @Test
    public void multiLaunch_combinedIntentsPassRemoteToOrdinarySplit() throws Exception {
        MultiSplitCoordinator multi = installMultiForLaunchTest();
        mStageCoordinator.setMixedHandler(mDefaultMixedHandler);
        PendingIntent first = mock(PendingIntent.class);
        PendingIntent second = mock(PendingIntent.class);
        when(first.getIntent()).thenReturn(new Intent());
        when(second.getIntent()).thenReturn(new Intent());
        mStageCoordinator.startIntents(first, null, null, null, second, null, null, null,
                SPLIT_POSITION_BOTTOM_OR_RIGHT, SNAP_TO_2_50_50, mRemoteTransition, null);
        verify(multi).exit(eq(INVALID_TASK_ID), mWctCaptor.capture());
        verify(mSplitScreenTransitions).startEnterTransition(anyInt(), eq(mWctCaptor.getValue()),
                eq(mRemoteTransition), any(), anyInt(), anyBoolean(), eq(SNAP_TO_2_50_50));
    }

    @Test
    public void multiLaunch_existingTransitionExitsIntoOrdinaryPair() throws Exception {
        MultiSplitCoordinator multi = installMultiForLaunchTest();
        IBinder transition = new Binder();
        WindowContainerTransaction wct = new WindowContainerTransaction();
        mStageCoordinator.startTasksWithExistingTransition(transition, wct, 1, null, 2, null,
                SPLIT_POSITION_BOTTOM_OR_RIGHT, SNAP_TO_2_50_50);
        verify(multi).exit(INVALID_TASK_ID, wct);
        verify(mSplitScreenTransitions).setEnterTransition(eq(transition), isNull(), anyInt(),
                eq(false), eq(SNAP_TO_2_50_50));
        assertEquals(2, wct.getHierarchyOps().stream().filter(op ->
                op.getType() == HIERARCHY_OP_TYPE_LAUNCH_TASK).count());
    }

    @Test
    public void multiLaunch_busyCombinedRequestConsumesRemote() throws Exception {
        MultiSplitCoordinator multi = installMultiForLaunchTest();
        when(multi.isBusy()).thenReturn(true);
        android.window.IRemoteTransition client = mock(android.window.IRemoteTransition.class);
        RemoteTransition remote = new RemoteTransition(client);
        PendingIntent intent = mock(PendingIntent.class);
        when(intent.getIntent()).thenReturn(new Intent());
        mStageCoordinator.startIntentAndTask(intent, null, null, 1, null,
                SPLIT_POSITION_TOP_OR_LEFT, SNAP_TO_2_50_50, remote, null);
        verify(client).onTransitionConsumed(any(), eq(true));
        verify(multi, never()).exit(anyInt(), any());
        verify(mSplitScreenTransitions, never()).startEnterTransition(anyInt(), any(), any(),
                any(), anyInt(), anyBoolean(), anyInt());
    }

    @Test
    @DisableFlags({com.android.wm.shell.Flags.FLAG_ENABLE_FLEXIBLE_SPLIT,
            com.android.wm.shell.Flags.FLAG_ENABLE_SHELL_MODES})
    public void multiExit_restoresLaunchAdjacentOnlyAfterTheExitWctApplies() throws Exception {
        final MultiSplitCoordinator multi = installMultiForLaunchTest();
        doAnswer(invocation -> {
            mStageCoordinator.onMultiSplitEnded(invocation.getArgument(1));
            when(multi.isActive()).thenReturn(false);
            return null;
        }).when(multi).exit(anyInt(), any());
        final ArgumentCaptor<Runnable> idle = ArgumentCaptor.forClass(Runnable.class);
        doAnswer(invocation -> null).when(mTransitions).runOnIdle(idle.capture());
        clearInvocations(mLaunchAdjacentController, mSyncQueue);
        // A background sidebar/startIntent drop reuses a recent task through startTask.
        mStageCoordinator.startTask(mTaskId, SPLIT_POSITION_BOTTOM_OR_RIGHT, null, null,
                SPLIT_INDEX_UNDEFINED);
        verify(multi).exit(eq(41), mWctCaptor.capture());
        final WindowContainerTransaction wct = mWctCaptor.getValue();
        verify(mSplitScreenTransitions).startEnterTransition(anyInt(), eq(wct), any(), any(),
                anyInt(), anyBoolean(), anyInt());
        assertThat(getHierarchyOpForType(wct, HIERARCHY_OP_TYPE_LAUNCH_TASK)).isNotNull();
        assertThat(wct.getHierarchyOps().stream().anyMatch(op -> op.getType()
                == HierarchyOp.HIERARCHY_OP_TYPE_SET_ADJACENT_ROOTS)).isTrue();
        verify(mLaunchAdjacentController, never()).setLaunchAdjacentRoot(any());
        verify(mSyncQueue, never()).queue(any(WindowContainerTransaction.class));
        // Posting alone must not send the legacy sync while the exit is still collecting.
        mMainExecutor.flushAll();
        verify(mLaunchAdjacentController, never()).setLaunchAdjacentRoot(any());
        idle.getValue().run();
        verify(mLaunchAdjacentController).setLaunchAdjacentRoot(mSideStage.mRootTaskInfo.token);
    }

    @Test
    @DisableFlags({com.android.wm.shell.Flags.FLAG_ENABLE_FLEXIBLE_SPLIT,
            com.android.wm.shell.Flags.FLAG_ENABLE_SHELL_MODES})
    public void multiExit_newSessionCancelsDeferredLaunchAdjacentRestoration() throws Exception {
        final ArgumentCaptor<Runnable> idle = ArgumentCaptor.forClass(Runnable.class);
        doAnswer(invocation -> null).when(mTransitions).runOnIdle(idle.capture());
        mStageCoordinator.onMultiSplitEnded(new WindowContainerTransaction());
        mMainExecutor.flushAll();
        installMultiSplitForRestoreTest();
        clearInvocations(mLaunchAdjacentController);
        idle.getValue().run();
        verify(mLaunchAdjacentController, never()).setLaunchAdjacentRoot(any());
    }

    @Test
    @DisableFlags({com.android.wm.shell.Flags.FLAG_ENABLE_FLEXIBLE_SPLIT,
            com.android.wm.shell.Flags.FLAG_ENABLE_SHELL_MODES})
    public void multiExit_vanishedSideRootCancelsDeferredLaunchAdjacentRestoration() {
        final ArgumentCaptor<Runnable> idle = ArgumentCaptor.forClass(Runnable.class);
        doAnswer(invocation -> null).when(mTransitions).runOnIdle(idle.capture());
        mStageCoordinator.onMultiSplitEnded(new WindowContainerTransaction());
        mMainExecutor.flushAll();
        mSideStage.mRootTaskInfo = null;
        clearInvocations(mLaunchAdjacentController);
        idle.getValue().run();
        verify(mLaunchAdjacentController, never()).setLaunchAdjacentRoot(any());
    }

    @Test
    @DisableFlags({com.android.wm.shell.Flags.FLAG_ENABLE_FLEXIBLE_SPLIT,
            com.android.wm.shell.Flags.FLAG_ENABLE_SHELL_MODES})
    @UiThreadTest
    public void captionCollapse_defersPairInputAndLaunchAdjacencyUntilCallerWctSettles() {
        doReturn(true).when(mStageCoordinator).isSplitActive();
        mStageCoordinator.mSplitRootTaskInfo.isVisible = true;
        // This test checks handoff ordering before the divider surface becomes ready.
        doReturn(null).when(mSplitLayout).getDividerLeash();
        final ArgumentCaptor<Runnable> idle = ArgumentCaptor.forClass(Runnable.class);
        doAnswer(invocation -> null).when(mTransitions).runOnIdle(idle.capture());
        final WindowContainerTransaction wct = new WindowContainerTransaction();
        clearInvocations(mLaunchAdjacentController, mSyncQueue, mSplitLayout);
        assertTrue(mStageCoordinator.returnMultiSplitToPair(
                java.util.Arrays.asList(mMainStage, mSideStage), 0.5f, wct));
        assertThat(wct.getHierarchyOps().stream().anyMatch(op -> op.getType()
                == HierarchyOp.HIERARCHY_OP_TYPE_SET_ADJACENT_ROOTS)).isTrue();
        verify(mSplitLayout).setDivideRatio(SNAP_TO_2_50_50);
        verify(mSplitLayout, never()).init();
        verify(mLaunchAdjacentController, never()).setLaunchAdjacentRoot(any());
        verify(mSyncQueue, never()).queue(any(WindowContainerTransaction.class));
        mMainExecutor.flushAll();
        verify(mSplitLayout, never()).init();
        verify(mLaunchAdjacentController, never()).setLaunchAdjacentRoot(any());
        idle.getValue().run();
        verify(mSplitLayout).init();
        verify(mSplitLayout).populateTouchZones();
        verify(mLaunchAdjacentController).setLaunchAdjacentRoot(mSideStage.mRootTaskInfo.token);
        verify(mSyncQueue, never()).queue(any(WindowContainerTransaction.class));
    }

    @Test
    @DisableFlags({com.android.wm.shell.Flags.FLAG_ENABLE_FLEXIBLE_SPLIT,
            com.android.wm.shell.Flags.FLAG_ENABLE_SHELL_MODES})
    public void captionCollapse_newSessionCancelsDeferredPairRestoration() throws Exception {
        doReturn(true).when(mStageCoordinator).isSplitActive();
        final ArgumentCaptor<Runnable> idle = ArgumentCaptor.forClass(Runnable.class);
        doAnswer(invocation -> null).when(mTransitions).runOnIdle(idle.capture());
        assertTrue(mStageCoordinator.returnMultiSplitToPair(
                java.util.Arrays.asList(mMainStage, mSideStage), 0.5f,
                new WindowContainerTransaction()));
        mMainExecutor.flushAll();
        installMultiSplitForRestoreTest();
        clearInvocations(mLaunchAdjacentController, mSplitLayout);
        idle.getValue().run();
        verify(mSplitLayout, never()).init();
        verify(mLaunchAdjacentController, never()).setLaunchAdjacentRoot(any());
    }

    @Test
    public void replacePairSlotTargetsWholeHalfInsteadOfFreeInsertionPreviews() {
        doReturn(true).when(mStageCoordinator).isSplitScreenVisible();
        doReturn(SPLIT_POSITION_TOP_OR_LEFT).when(mStageCoordinator).getSplitPosition(mTaskId);
        final SplitScreenController.AppDragSlot slot =
                mStageCoordinator.getReplaceSplitSlot(mTaskId);
        assertThat(slot).isNotNull();
        assertThat(slot.bounds).isEqualTo(mBounds1);
        assertThat(slot.occupied).isTrue();
        assertThat(slot.leafId).isEqualTo(-1);
        verify(mStageCoordinator, never()).getAppDragSlots(anyInt());
    }

    @Test
    public void sidebarRepeatTaskDropDuringPendingEnterDoesNotMutatePairLayout() {
        mSplitScreenTransitions.mPendingEnter = mock(SplitScreenTransitions.EnterSession.class);
        mStageCoordinator.startTask(mTaskId, SPLIT_POSITION_BOTTOM_OR_RIGHT, null, null,
                SPLIT_INDEX_UNDEFINED);
        verify(mStageCoordinator, never()).prepareEnterSplitScreen(any(), any(), anyInt(),
                anyBoolean(), anyInt());
        verify(mSplitLayout, never()).setDividerAtBorder(anyBoolean());
        verify(mSplitScreenTransitions, never()).startEnterTransition(anyInt(), any(), any(),
                any(), anyInt(), anyBoolean(), anyInt());
    }

    @Test
    public void sidebarRepeatIntentDropDuringPendingEnterDoesNotMutatePairLayout() {
        mSplitScreenTransitions.mPendingEnter = mock(SplitScreenTransitions.EnterSession.class);
        mStageCoordinator.startIntent(mock(PendingIntent.class), null,
                SPLIT_POSITION_BOTTOM_OR_RIGHT, null, null, null,
                SPLIT_INDEX_UNDEFINED, DEFAULT_DISPLAY);
        verify(mStageCoordinator, never()).prepareEnterSplitScreen(any(), any(), anyInt(),
                anyBoolean(), anyInt());
        verify(mSplitLayout, never()).setDividerAtBorder(anyBoolean());
        verify(mSplitScreenTransitions, never()).startEnterTransition(anyInt(), any(), any(),
                any(), anyInt(), anyBoolean(), anyInt());
    }

}
