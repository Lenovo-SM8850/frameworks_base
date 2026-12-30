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

import static android.app.ActivityManager.START_SUCCESS;
import static android.app.ActivityManager.START_TASK_TO_FRONT;
import static android.app.ActivityTaskManager.INVALID_TASK_ID;
import static android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN;
import static android.content.Intent.FLAG_ACTIVITY_MULTIPLE_TASK;
import static android.content.Intent.FLAG_ACTIVITY_NO_USER_ACTION;
import static android.view.Display.DEFAULT_DISPLAY;

import static com.android.window.flags.Flags.transitMixpatcherBase;
import static com.android.wm.shell.Flags.enable2x1Split;
import static com.android.wm.shell.Flags.enableShellModes;
import static com.android.wm.shell.Flags.resolveTrampolineDestinationPackages;
import static com.android.wm.shell.common.MultiInstanceHelper.getComponent;
import static com.android.wm.shell.common.MultiInstanceHelper.getShortcutComponent;
import static com.android.wm.shell.common.split.SplitScreenUtils.isValidToSplit;
import static com.android.wm.shell.common.split.SplitScreenUtils.reverseSplitPosition;
import static com.android.wm.shell.common.split.SplitScreenUtils.splitFailureMessage;
import static com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_SPLIT_SCREEN;
import static com.android.wm.shell.shared.split.SplitScreenConstants.CONTROLLED_ACTIVITY_TYPES;
import static com.android.wm.shell.shared.split.SplitScreenConstants.CONTROLLED_WINDOWING_MODES_WHEN_ACTIVE;
import static com.android.wm.shell.shared.split.SplitScreenConstants.KEY_EXTRA_WIDGET_INTENT;
import static com.android.wm.shell.shared.split.SplitScreenConstants.SPLIT_POSITION_BOTTOM_OR_RIGHT;
import static com.android.wm.shell.shared.split.SplitScreenConstants.SPLIT_POSITION_TOP_OR_LEFT;
import static com.android.wm.shell.shared.split.SplitScreenConstants.SPLIT_POSITION_UNDEFINED;
import static com.android.wm.shell.splitscreen.SplitScreen.STAGE_TYPE_UNDEFINED;

import android.app.ActivityManager;
import android.app.ActivityOptions;
import android.app.ActivityTaskManager;
import android.app.IActivityTaskManager;
import android.app.PendingIntent;
import android.app.TaskInfo;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.LauncherApps;
import android.content.pm.PackageManager;
import android.content.pm.ShortcutInfo;
import android.graphics.Rect;
import android.hardware.input.InputManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.RemoteException;
import android.os.UserHandle;
import android.util.ArrayMap;
import android.util.Log;
import android.util.Slog;
import android.view.IRemoteAnimationFinishedCallback;
import android.view.IRemoteAnimationRunner;
import android.view.RemoteAnimationAdapter;
import android.view.RemoteAnimationTarget;
import android.view.SurfaceControl;
import android.view.WindowManager;
import android.widget.Toast;
import android.window.RemoteTransition;
import android.window.WindowContainerToken;
import android.window.WindowContainerTransaction;

import androidx.annotation.BinderThread;
import androidx.annotation.IntDef;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.logging.InstanceId;
import com.android.internal.protolog.ProtoLog;
import com.android.internal.util.ArrayUtils;
import com.android.launcher3.icons.IconProvider;
import com.android.wm.shell.R;
import com.android.wm.shell.RootDisplayAreaOrganizer;
import com.android.wm.shell.RootTaskDisplayAreaOrganizer;
import com.android.wm.shell.ShellTaskOrganizer;
import com.android.wm.shell.bubbles.BubbleHelper;
import com.android.wm.shell.common.ClientFullscreenRequestController;
import com.android.wm.shell.common.ComponentUtils;
import com.android.wm.shell.common.DisplayController;
import com.android.wm.shell.common.DisplayImeController;
import com.android.wm.shell.common.DisplayInsetsController;
import com.android.wm.shell.common.ExternalInterfaceBinder;
import com.android.wm.shell.common.LaunchAdjacentController;
import com.android.wm.shell.common.MultiInstanceHelper;
import com.android.wm.shell.common.RemoteCallable;
import com.android.wm.shell.common.ShellExecutor;
import com.android.wm.shell.common.SingleInstanceRemoteListener;
import com.android.wm.shell.common.SyncTransactionQueue;
import com.android.wm.shell.common.pip.PipUtils;
import com.android.wm.shell.common.split.SplitScreenUtils;
import com.android.wm.shell.common.split.SplitState;
import com.android.wm.shell.desktopmode.DesktopTasksController;
import com.android.wm.shell.desktopmode.DesktopUserRepositories;
import com.android.wm.shell.desktopmode.multidesks.DesksController;
import com.android.wm.shell.draganddrop.DragAndDropController;
import com.android.wm.shell.draganddrop.SplitDragPolicy;
import com.android.wm.shell.hierarchy.modes.FormFactorCapabilities;
import com.android.wm.shell.packageupdate.PackageUpdateController;
import com.android.wm.shell.protolog.ShellProtoLogGroup;
import com.android.wm.shell.recents.RecentTasksController;
import com.android.wm.shell.shared.TransactionPool;
import com.android.wm.shell.shared.annotations.ExternalThread;
import com.android.wm.shell.shared.desktopmode.DesktopState;
import com.android.wm.shell.shared.split.SplitLaunchRequest;
import com.android.wm.shell.shared.split.SplitGroupLaunch;
import com.android.wm.shell.shared.split.SplitScreenConstants.PersistentSnapPosition;
import com.android.wm.shell.shared.split.SplitScreenConstants.SplitPosition;
import com.android.wm.shell.splitscreen.SplitScreen.StageType;
import com.android.wm.shell.sysui.KeyguardChangeListener;
import com.android.wm.shell.sysui.ShellCommandHandler;
import com.android.wm.shell.sysui.ShellController;
import com.android.wm.shell.sysui.ShellInit;
import com.android.wm.shell.transition.FocusTransitionObserver;
import com.android.wm.shell.transition.Transitions;
import com.android.wm.shell.windowdecor.WindowDecorViewModel;

import com.google.android.msdl.domain.MSDLPlayer;

import dagger.Lazy;

import java.io.PrintWriter;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;

/**
 * Class manages split-screen multitasking mode and implements the main interface
 * {@link SplitScreen}.
 *
 * @see StageCoordinator
 */
// TODO(b/198577848): Implement split screen flicker test to consolidate CUJ of split screen.
public class SplitScreenController implements SplitDragPolicy.Starter,
        RemoteCallable<SplitScreenController>, KeyguardChangeListener {
    public static final boolean FLAG_ENABLE_3_APP_SPLIT = enable2x1Split() && enableShellModes() &&
            transitMixpatcherBase();

    private static final String TAG = SplitScreenController.class.getSimpleName();
    private static final int MOVE_TO_SPLIT_RETRIES = 5;
    private static final long MOVE_TO_SPLIT_RETRY_MS = 200;
    private int mMoveToSplitRequest;

    public static final int EXIT_REASON_UNKNOWN = 0;
    public static final int EXIT_REASON_APP_DOES_NOT_SUPPORT_MULTIWINDOW = 1;
    public static final int EXIT_REASON_APP_FINISHED = 2;
    public static final int EXIT_REASON_DEVICE_FOLDED = 3;
    public static final int EXIT_REASON_DRAG_DIVIDER = 4;
    public static final int EXIT_REASON_RETURN_HOME = 5;
    public static final int EXIT_REASON_ROOT_TASK_VANISHED = 6;
    public static final int EXIT_REASON_SCREEN_LOCKED = 7;
    public static final int EXIT_REASON_SCREEN_LOCKED_SHOW_ON_TOP = 8;
    public static final int EXIT_REASON_CHILD_TASK_ENTER_PIP = 9;
    public static final int EXIT_REASON_RECREATE_SPLIT = 10;
    public static final int EXIT_REASON_FULLSCREEN_SHORTCUT = 11;
    public static final int EXIT_REASON_DESKTOP_MODE = 12;
    public static final int EXIT_REASON_FULLSCREEN_REQUEST = 13;
    public static final int EXIT_REASON_CHILD_TASK_ENTER_BUBBLE = 14;
    public static final int EXIT_REASON_DRAG_TO_FULLSCREEN = 15;
    public static final int EXIT_REASON_SHELL_COMMAND = 16;
    public static final int EXIT_REASON_APP_LAUNCH_ABORTED_BY_SYSTEM = 18;
    public static final int EXIT_REASON_TRANSITION_CANCELLED = 19;

    @IntDef(value = {
            EXIT_REASON_UNKNOWN,
            EXIT_REASON_APP_DOES_NOT_SUPPORT_MULTIWINDOW,
            EXIT_REASON_APP_FINISHED,
            EXIT_REASON_DEVICE_FOLDED,
            EXIT_REASON_DRAG_DIVIDER,
            EXIT_REASON_RETURN_HOME,
            EXIT_REASON_ROOT_TASK_VANISHED,
            EXIT_REASON_SCREEN_LOCKED,
            EXIT_REASON_SCREEN_LOCKED_SHOW_ON_TOP,
            EXIT_REASON_CHILD_TASK_ENTER_PIP,
            EXIT_REASON_RECREATE_SPLIT,
            EXIT_REASON_FULLSCREEN_SHORTCUT,
            EXIT_REASON_DESKTOP_MODE,
            EXIT_REASON_FULLSCREEN_REQUEST,
            EXIT_REASON_CHILD_TASK_ENTER_BUBBLE,
            EXIT_REASON_DRAG_TO_FULLSCREEN,
            EXIT_REASON_SHELL_COMMAND,
            EXIT_REASON_APP_LAUNCH_ABORTED_BY_SYSTEM,
            EXIT_REASON_TRANSITION_CANCELLED
    })
    @Retention(RetentionPolicy.SOURCE)
    @interface ExitReason{}

    public static final int ENTER_REASON_UNKNOWN = 0;
    public static final int ENTER_REASON_MULTI_INSTANCE = 1;
    public static final int ENTER_REASON_DRAG = 2;
    public static final int ENTER_REASON_LAUNCHER = 3;
    public static final int ENTER_REASON_NOTIFICATIONS = 4;
    /** Acts as a mapping to the actual EnterReasons as defined in the logging proto */
    @IntDef(value = {
            ENTER_REASON_MULTI_INSTANCE,
            ENTER_REASON_DRAG,
            ENTER_REASON_LAUNCHER,
            ENTER_REASON_NOTIFICATIONS,
            ENTER_REASON_UNKNOWN
    })
    public @interface SplitEnterReason {
    }

    private static final String METADATA_TWA = "android.support.customtabs.trusted.DEFAULT_URL";
    private final ShellCommandHandler mShellCommandHandler;
    private final ShellController mShellController;
    private final ShellTaskOrganizer mTaskOrganizer;
    private final SyncTransactionQueue mSyncQueue;
    private final Context mContext;
    private final LauncherApps mLauncherApps;
    private final RootTaskDisplayAreaOrganizer mRootTDAOrganizer;
    private final ShellExecutor mMainExecutor;
    private final Handler mMainHandler;
    private final SplitScreenImpl mImpl = new SplitScreenImpl();
    private final DisplayController mDisplayController;
    private final DisplayImeController mDisplayImeController;
    private final DisplayInsetsController mDisplayInsetsController;
    private final DragAndDropController mDragAndDropController;
    private final Transitions mTransitions;
    private final TransactionPool mTransactionPool;
    private final IconProvider mIconProvider;
    private final Optional<RecentTasksController> mRecentTasksOptional;
    private final LaunchAdjacentController mLaunchAdjacentController;
    private final Optional<WindowDecorViewModel> mWindowDecorViewModel;
    private final Optional<DesktopTasksController> mDesktopTasksController;
    private final Optional<DesktopUserRepositories> mDesktopUserRepositories;
    private final MultiInstanceHelper mMultiInstanceHelpher;
    private final SplitState mSplitState;
    private final RootDisplayAreaOrganizer mRootDisplayAreaOrganizer;
    private final IActivityTaskManager mActivityTaskManager;
    private final FocusTransitionObserver mFocusTransitionObserver;
    private final Optional<DesksController> mDesksController;
    private final SplitScreenShellCommandHandler mSplitScreenShellCommandHandler;
    private final DesktopState mDesktopState;
    private final MSDLPlayer mMSDLPlayer;
    private final Optional<BubbleHelper> mBubbleHelper;
    private final Optional<ClientFullscreenRequestController> mClientFullscreenRequestController;
    private final Optional<PackageUpdateController> mPackageUpdateController;
    private final InputManager mInputManager;

    private final Lazy<FormFactorCapabilities> mFormFactorCapabilitiesLazy;

    @VisibleForTesting
    StageCoordinator mStageCoordinator;

    private record PackageAndUser(@Nullable String packageName, int userId) {
    }

    /**
     * @param stageCoordinator if null, a stage coordinator will be created when this controller is
     *                         initialized. Can be non-null for testing purposes.
     */
    public SplitScreenController(Context context,
            ShellInit shellInit,
            ShellCommandHandler shellCommandHandler,
            ShellController shellController,
            ShellTaskOrganizer shellTaskOrganizer,
            SyncTransactionQueue syncQueue,
            RootTaskDisplayAreaOrganizer rootTDAOrganizer,
            DisplayController displayController,
            DisplayImeController displayImeController,
            DisplayInsetsController displayInsetsController,
            DragAndDropController dragAndDropController,
            Transitions transitions,
            TransactionPool transactionPool,
            IconProvider iconProvider,
            Optional<RecentTasksController> recentTasks,
            LaunchAdjacentController launchAdjacentController,
            Optional<WindowDecorViewModel> windowDecorViewModel,
            Optional<DesktopTasksController> desktopTasksController,
            Optional<DesktopUserRepositories> desktopUserRepositories,
            @Nullable StageCoordinator stageCoordinator,
            MultiInstanceHelper multiInstanceHelper,
            SplitState splitState,
            ShellExecutor mainExecutor,
            Handler mainHandler,
            RootDisplayAreaOrganizer rootDisplayAreaOrganizer,
            DesktopState desktopState,
            IActivityTaskManager activityTaskManager,
            MSDLPlayer msdlPlayer,
            Optional<BubbleHelper> bubbleHelper,
            Optional<ClientFullscreenRequestController> clientFullscreenRequestController,
            Optional<PackageUpdateController> packageUpdateController,
            FocusTransitionObserver focusTransitionObserver,
            InputManager inputManager,
            Optional<DesksController> desksController,
            Lazy<FormFactorCapabilities> formFactorCapabilitiesLazy) {
        mShellCommandHandler = shellCommandHandler;
        mShellController = shellController;
        mTaskOrganizer = shellTaskOrganizer;
        mSyncQueue = syncQueue;
        mContext = context;
        mLauncherApps = context.getSystemService(LauncherApps.class);
        mRootTDAOrganizer = rootTDAOrganizer;
        mMainExecutor = mainExecutor;
        mMainHandler = mainHandler;
        mDisplayController = displayController;
        mDisplayImeController = displayImeController;
        mDisplayInsetsController = displayInsetsController;
        mDragAndDropController = dragAndDropController;
        mTransitions = transitions;
        mTransactionPool = transactionPool;
        mIconProvider = iconProvider;
        mRecentTasksOptional = recentTasks;
        mLaunchAdjacentController = launchAdjacentController;
        mWindowDecorViewModel = windowDecorViewModel;
        mDesktopTasksController = desktopTasksController;
        mDesktopUserRepositories = desktopUserRepositories;
        mStageCoordinator = stageCoordinator;
        mMultiInstanceHelpher = multiInstanceHelper;
        mSplitState = splitState;
        mRootDisplayAreaOrganizer = rootDisplayAreaOrganizer;
        mActivityTaskManager = activityTaskManager;
        mFocusTransitionObserver = focusTransitionObserver;
        mDesksController = desksController;
        mFormFactorCapabilitiesLazy = formFactorCapabilitiesLazy;
        mSplitScreenShellCommandHandler = new SplitScreenShellCommandHandler(this);
        mDesktopState = desktopState;
        mMSDLPlayer = msdlPlayer;
        mBubbleHelper = bubbleHelper;
        mClientFullscreenRequestController = clientFullscreenRequestController;
        mPackageUpdateController = packageUpdateController;
        mInputManager = inputManager;
        // TODO(b/238217847): Temporarily add this check here until we can remove the dynamic
        //                    override for this controller from the base module
        if (ActivityTaskManager.supportsSplitScreenMultiWindow(context)) {
            shellInit.addInitCallback(this::onInit, this);
        }
    }

    public SplitScreen asSplitScreen() {
        return mImpl;
    }

    public boolean isSplitScreenReady() {
        return mStageCoordinator != null;
    }

    private ExternalInterfaceBinder createExternalInterface() {
        return new ISplitScreenImpl(this);
    }

    /**
     * This will be called after ShellTaskOrganizer has initialized/registered because of the
     * dependency order.
     */
    @VisibleForTesting
    void onInit() {
        mShellCommandHandler.addDumpCallback(this::dump, this);
        mShellCommandHandler.addCommandCallback("splitscreen", mSplitScreenShellCommandHandler,
                this);
        mShellController.addKeyguardChangeListener(this);
        mShellController.addExternalInterface(ISplitScreen.DESCRIPTOR,
                this::createExternalInterface, this);
        if (mStageCoordinator == null) {
            // TODO: Multi-display
            mStageCoordinator = createStageCoordinator();
        }
        if (mDragAndDropController != null) {
            mDragAndDropController.setSplitScreenController(this);
        }
        mShellController.setSidebarPendingSplitLauncher((intent, display) -> {
            final Intent launch = intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent.class);
            final UserHandle user = intent.getParcelableExtra(Intent.EXTRA_USER, UserHandle.class);
            return launch != null && launch.getComponent() != null && user != null
                    && launchSidebarIntoPendingSplit(launch.getComponent(), user, display);
        });
        mShellController.addOverviewVisibilityChangeListener(
                new com.android.wm.shell.sysui.OverviewVisibilityChangeListener() {
                    @Override
                    public void onOverviewHidden(int displayId) {
                        mStageCoordinator.clearPendingSidebarSplitSelect();
                    }
                });
        mWindowDecorViewModel.ifPresent(viewModel -> viewModel.setSplitScreenController(this));
        mDesktopTasksController.ifPresent(controller -> controller.setSplitScreenController(this));
        mClientFullscreenRequestController.ifPresent(c -> {
            new SplitScreenFullscreenRequestHandler(mTaskOrganizer, mStageCoordinator, c);
        });

        // We don't do anything w/ this var, but we want to instantiate for the init to run
        SplitKeyGestureHandler splitKeyGestureHandler = new SplitKeyGestureHandler(
                mStageCoordinator,
                mDesktopTasksController,
                mDesksController,
                mInputManager,
                mFocusTransitionObserver,
                mTaskOrganizer
        );
    }

    protected StageCoordinator createStageCoordinator() {
        return StageCoordinatorAbstract.createStageCoordinator(mContext, DEFAULT_DISPLAY,
                mSyncQueue, mTaskOrganizer, mDisplayController, mDisplayImeController,
                mDisplayInsetsController, mTransitions, mTransactionPool, mIconProvider,
                mMainExecutor, mMainHandler, mRecentTasksOptional, mLaunchAdjacentController,
                mWindowDecorViewModel, mSplitState, mDesktopTasksController,
                mDesktopUserRepositories, mRootTDAOrganizer, mRootDisplayAreaOrganizer,
                mDesktopState, mActivityTaskManager, mMSDLPlayer, mBubbleHelper,
                mPackageUpdateController);
    }

    @Override
    public Context getContext() {
        return mContext;
    }

    protected DesktopState getDesktopState() {
        return mDesktopState;
    }

    @Override
    public ShellExecutor getRemoteCallExecutor() {
        return mMainExecutor;
    }

    public boolean isSplitScreenVisible() {
        return mStageCoordinator.isSplitScreenVisible();
    }

    /** Maximum visible split apps implemented by the current layout backend. */
    public int getSplitCapacity(int displayId) {
        return displayId == DEFAULT_DISPLAY
                ? SplitCapacityPolicy.getSplitCapacity(mDisplayController, displayId) : 0;
    }

    /** Visible leaf-app occupancy, excluding stage history and non-standard/floating tasks. */
    public int getOccupiedSplitSlots(int displayId) {
        return mStageCoordinator.getOccupiedSplitSlots(displayId);
    }

    /** A coordinator-owned insertion/replacement slot with exact final task bounds. */
    public static final class AppDragSlot {
        public final int position;
        public final int index;
        public final Rect bounds;
        public final Rect hitBounds;
        public final boolean occupied;
        public final int leafId;
        public final boolean newTaskFirst;
        public final int layoutVersion;
        public final boolean splitBelow;
        public final boolean threeColumns;

        public AppDragSlot(int position, int index, Rect bounds, Rect hitBounds, boolean occupied) {
            this(position, index, bounds, hitBounds, occupied, -1, false, -1);
        }

        public AppDragSlot(int position, int index, Rect bounds, Rect hitBounds, boolean occupied,
                int leafId, boolean newTaskFirst, int layoutVersion) {
            this(position, index, bounds, hitBounds, occupied, leafId, newTaskFirst,
                    layoutVersion, false);
        }

        public AppDragSlot(int position, int index, Rect bounds, Rect hitBounds, boolean occupied,
                int leafId, boolean newTaskFirst, int layoutVersion, boolean splitBelow) {
            this(position, index, bounds, hitBounds, occupied, leafId, newTaskFirst,
                    layoutVersion, splitBelow, false);
        }

        public AppDragSlot(int position, int index, Rect bounds, Rect hitBounds, boolean occupied,
                int leafId, boolean newTaskFirst, int layoutVersion, boolean splitBelow,
                boolean threeColumns) {
            this.threeColumns = threeColumns;
            this.splitBelow = splitBelow;
            this.leafId = leafId;
            this.newTaskFirst = newTaskFirst;
            this.layoutVersion = layoutVersion;
            this.position = position;
            this.index = index;
            this.bounds = new Rect(bounds);
            this.hitBounds = new Rect(hitBounds);
            this.occupied = occupied;
        }
    }

    public java.util.List<AppDragSlot> getAppDragSlots(int displayId) {
        return mStageCoordinator.getAppDragSlots(displayId);
    }

    /** Slots for a task that may already hold a floating window, which then does not count. */
    public java.util.List<AppDragSlot> getAppDragSlots(int displayId, int incomingTaskId) {
        return mStageCoordinator.getAppDragSlots(displayId, incomingTaskId);
    }

    @Nullable
    public AppDragSlot getAddBelowSlot(int taskId) {
        return mStageCoordinator.getAddBelowSlot(taskId);
    }

    @Nullable
    public AppDragSlot getNewWindowSlot(int taskId) {
        return mStageCoordinator.getNewWindowSlot(taskId);
    }

    public AppDragSlot getAddBelowSlotForValidation(int taskId) {
        return mStageCoordinator.getAddBelowSlotForValidation(taskId);
    }

    /** Shares the leaf insertion transaction with sidebar launches. */
    public boolean startTaskInSplitSlot(TaskInfo task, AppDragSlot slot) {
        return mStageCoordinator.startTaskInSplitSlot(task, slot);
    }

    /** Starts a recent task that no longer runs in the slot. */
    public boolean startTaskInSplitSlot(int taskId, AppDragSlot slot) {
        return mStageCoordinator.startTaskInSplitSlot(taskId, slot);
    }

    @Nullable
    public AppDragSlot getReplaceSplitSlot(int taskId) {
        return canMutateSplitTask(taskId) ? mStageCoordinator.getReplaceSplitSlot(taskId) : null;
    }

    /** Revalidates the exact occupied destination before reusing a recent or floating task. */
    public boolean replaceSplitTask(TaskInfo task, AppDragSlot slot, int sourceTaskId) {
        final AppDragSlot fresh = getReplaceSplitSlot(sourceTaskId);
        if (fresh == null || !fresh.occupied || !slot.occupied || fresh.leafId != slot.leafId
                || fresh.layoutVersion != slot.layoutVersion || !fresh.bounds.equals(slot.bounds)
                || !task.supportsMultiWindow || task.displayId != android.view.Display.DEFAULT_DISPLAY
                || task.minWidth > slot.bounds.width() || task.minHeight > slot.bounds.height()) {
            return false;
        }
        if (slot.leafId >= 0) return startTaskInSplitSlot(task, slot);
        if (getSplitLeafTaskIds().contains(task.taskId)) {
            if (task.taskId == sourceTaskId) return false;
            final AppDragSlot other = getReplaceSplitSlot(task.taskId);
            final TaskInfo source = mTaskOrganizer.getRunningTaskInfo(sourceTaskId);
            if (other == null || source == null || source.minWidth > other.bounds.width()
                    || source.minHeight > other.bounds.height()) return false;
            mStageCoordinator.swapSplitTask(sourceTaskId);
            return true;
        }
        mStageCoordinator.replacePairTask(task, slot);
        return true;
    }

    /** Launches a managed instance by id, including tasks no longer tracked by the organizer. */
    public boolean replaceSplitTaskInstance(int taskId, int sourceTaskId) {
        final AppDragSlot slot = getReplaceSplitSlot(sourceTaskId);
        if (slot == null || getSplitLeafTaskIds().contains(taskId)) return false;
        final ActivityManager.RunningTaskInfo task = mTaskOrganizer.getRunningTaskInfo(taskId);
        if (task != null && task.displayId != DEFAULT_DISPLAY) return false;
        return mStageCoordinator.replaceSplitTaskInstance(taskId, slot);
    }

    public java.util.List<Integer> getSplitLeafTaskIds() {
        return mStageCoordinator.getSplitLeafTaskIds();
    }

    /** Avoids promising a new instance when a visible package cannot support it. */
    public boolean canLaunchPickerApp(ComponentName component, int userId) {
        for (int taskId : getSplitLeafTaskIds()) {
            final ActivityManager.RunningTaskInfo task = mTaskOrganizer.getRunningTaskInfo(taskId);
            if (task != null && task.userId == userId
                    && task.baseActivity != null
                    && component.getPackageName().equals(task.baseActivity.getPackageName())
                    && !mMultiInstanceHelpher.supportsMultiInstanceSplit(component, userId)) {
                return false;
            }
        }
        return true;
    }

    private SplitPickerController mSplitPicker;

    public void showReplaceSplitPicker(int taskId, Executor backgroundExecutor) {
        showSplitPicker(taskId, backgroundExecutor, true);
    }

    public void showAddBelowPicker(int taskId, Executor backgroundExecutor) {
        showSplitPicker(taskId, backgroundExecutor, false);
    }

    private void showSplitPicker(int taskId, Executor backgroundExecutor, boolean replace) {
        mMainExecutor.execute(() -> {
            if (mSplitPicker == null) {
                mSplitPicker = new SplitPickerController(mContext, this, mTaskOrganizer,
                        mDisplayController, mTransitions, mMainExecutor, mMainHandler,
                        backgroundExecutor);
            }
            mSplitPicker.show(taskId, replace);
        });
    }

    /** The live picker or launcher split-select owns the pending destination, never the sidebar. */
    public AppDragSlot getPendingSidebarSplitSlot(int displayId) {
        final AppDragSlot picker = mSplitPicker == null ? null : mSplitPicker.pendingSidebarSlot(displayId);
        if (picker != null) return picker;
        return mStageCoordinator.getPendingSidebarSplitSlot(displayId);
    }

    public boolean isPendingSplitDropTarget(int displayId, int x, int y) {
        if (mSplitPicker != null && mSplitPicker.pendingSidebarSlot(displayId) != null) {
            return mSplitPicker.isPendingDropTarget(displayId, x, y);
        }
        final AppDragSlot slot = mStageCoordinator.getPendingSidebarSplitSlot(displayId);
        return slot != null && slot.hitBounds.contains(x, y);
    }

    /** Fills only the current pending selection with this exact live task. */
    public boolean startTaskInPendingSplit(TaskInfo task, AppDragSlot expected) {
        final ActivityManager.RunningTaskInfo live = mTaskOrganizer.getRunningTaskInfo(task.taskId);
        if (live == null || live.userId != task.userId || live.displayId != task.displayId
                || !live.token.equals(task.token)
                || !live.isFloatingWindow || !live.supportsMultiWindow
                || live.minWidth > expected.bounds.width()
                || live.minHeight > expected.bounds.height()) return false;
        if (mSplitPicker != null && mSplitPicker.pendingSidebarSlot(live.displayId) != null) {
            return mSplitPicker.startTask(live, expected);
        }
        final AppDragSlot slot = mStageCoordinator.getPendingSidebarSplitSlot(live.displayId);
        final ActivityManager.RunningTaskInfo selected = mStageCoordinator.getPendingSidebarSplitSelect();
        final ComponentName component = live.baseIntent.getComponent();
        if (slot == null || selected == null || component == null
                || live.taskId == selected.taskId || !mStageCoordinator.canStartSplitEntry()
                || slot.position != expected.position || slot.index != expected.index
                || slot.leafId != expected.leafId || slot.occupied != expected.occupied
                || slot.newTaskFirst != expected.newTaskFirst || slot.splitBelow != expected.splitBelow
                || slot.threeColumns != expected.threeColumns
                || slot.layoutVersion != expected.layoutVersion || !slot.bounds.equals(expected.bounds)
                || !canStartSidebarSplit(component, live.userId, selected)) return false;
        mStageCoordinator.clearPendingSidebarSplitSelect();
        try {
            startTasks(live.taskId, null, selected.taskId, null, slot.position,
                    com.android.wm.shell.shared.split.SplitScreenConstants.SNAP_TO_2_50_50, null, null);
            return true;
        } catch (RuntimeException e) {
            Slog.w(TAG, "Unable to fill pending split with task", e);
            return false;
        }
    }

    public boolean launchSidebarIntoPendingSplit(ComponentName component, UserHandle user, int displayId) {
        if (mSplitPicker != null && mSplitPicker.launchSidebarApp(component, user, displayId)) return true;
        final AppDragSlot slot = getPendingSidebarSplitSlot(displayId);
        final ActivityManager.RunningTaskInfo selected = mStageCoordinator.getPendingSidebarSplitSelect();
        if (slot == null || selected == null || !canStartSidebarSplit(component, user.getIdentifier(), selected)) {
            return false;
        }
        final PendingIntent pending = PendingIntent.getActivityAsUser(mContext, 0,
                Intent.makeMainActivity(component).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT, null, user);
        mStageCoordinator.clearPendingSidebarSplitSelect();
        startIntentAndTask(pending, user.getIdentifier(), ActivityOptions.makeBasic().toBundle(),
                selected.taskId, null, slot.position, com.android.wm.shell.shared.split.SplitScreenConstants.SNAP_TO_2_50_50, null, null);
        return true;
    }

    /** Starts a sidebar drop against its coordinator-owned preview, revalidating on Shell main. */
    public boolean startSidebarIntent(PendingIntent intent, int userId, @Nullable Intent fillIn,
            Bundle options, AppDragSlot slot) {
        if (slot.leafId < 0) {
            startIntent(intent, userId, fillIn, slot.position, options, null);
            return true;
        }
        final ComponentName component = intent.getIntent().getComponent();
        final Intent launch = fillIn == null ? new Intent() : new Intent(fillIn);
        if (intent.isImmutable()) {
            launch.removeFlags(FLAG_ACTIVITY_NO_USER_ACTION);
        } else {
            launch.addFlags(FLAG_ACTIVITY_NO_USER_ACTION);
        }
        for (ActivityManager.RunningTaskInfo task : mTaskOrganizer.getRunningTasks()) {
            if (task.userId == userId && isTaskInSplitScreen(task.taskId)
                    && task.baseActivity != null && component != null
                    && task.baseActivity.getPackageName().equals(component.getPackageName())) {
                if (!mMultiInstanceHelpher.supportsMultiInstanceSplit(component, userId)) return false;
                launch.addFlags(FLAG_ACTIVITY_MULTIPLE_TASK | Intent.FLAG_ACTIVITY_NEW_TASK);
            }
        }
        return mStageCoordinator.startSidebarIntent(intent, launch,
                pendingIntentLaunchOptions(options, launch.getFlags()), slot);
    }

    /** Checks same-app multi-instance support before promising a split destination. */
    public boolean canStartSidebarSplit(ComponentName component, int userId,
            @Nullable ActivityManager.RunningTaskInfo companion) {
        // An existing split can switch positions through the normal intent starter.
        return isSplitScreenVisible() || companion == null || companion.userId != userId
                || companion.baseActivity == null
                || !component.getPackageName().equals(companion.baseActivity.getPackageName())
                || mMultiInstanceHelpher.supportsMultiInstanceSplit(component, userId);
    }

    public boolean isSplitScreenFocused() {
        return mStageCoordinator.isSplitScreenFocused();
    }


    public StageCoordinator getTransitionHandler() {
        return mStageCoordinator;
    }

    public SplitMultiDisplayProvider getMultiDisplayProvider() {
        return mStageCoordinator;
    }

    @Nullable
    public ActivityManager.RunningTaskInfo getTaskInfo(@SplitPosition int splitPosition) {
        if (!isSplitScreenVisible() || splitPosition == SPLIT_POSITION_UNDEFINED) {
            return null;
        }

        final int taskId = mStageCoordinator.getTaskId(splitPosition);
        return mTaskOrganizer.getRunningTaskInfo(taskId);
    }

    /**
     * @return an Array of RunningTaskInfo's ordered by leftToRight or topTopBottom
     */
    public ActivityManager.RunningTaskInfo[] getAllTaskInfos() {
        // TODO(b/349828130) Add the third stage task info and not rely on positions
        ActivityManager.RunningTaskInfo topLeftTask = getTaskInfo(SPLIT_POSITION_TOP_OR_LEFT);
        ActivityManager.RunningTaskInfo bottomRightTask =
                getTaskInfo(SPLIT_POSITION_BOTTOM_OR_RIGHT);
        if (topLeftTask != null && bottomRightTask != null) {
            return new ActivityManager.RunningTaskInfo[]{topLeftTask, bottomRightTask};
        }

        return new ActivityManager.RunningTaskInfo[0];
    }

    /** Check task is under split or not by taskId. */
    public boolean isTaskInSplitScreen(int taskId) {
        return mStageCoordinator.getCurrentStageTypeOfTask(taskId) != STAGE_TYPE_UNDEFINED;
    }

    /** Check task is under App Handle immersive split or not by taskId. */
    public boolean isTaskInAppHandleImmersiveSplitScreen(int taskId) {
        return mStageCoordinator.isAppHandleImmersive() && isTaskInSplitScreen(taskId);
    }

    /** Get the split stage of task is under it. */
    public @StageType int getStageOfTask(int taskId) {
        return mStageCoordinator.getCurrentStageTypeOfTask(taskId);
    }

    /**
     * @return {@code true} if we should create a left-right split, {@code false} if we should
     * create a top-bottom split.
     */
    public boolean isLeftRightSplit() {
        return mStageCoordinator.isLeftRightSplit();
    }

    /** Check split is foreground and task is under split or not by taskId. */
    public boolean isTaskInSplitScreenForeground(int taskId) {
        return isTaskInSplitScreen(taskId) && isSplitScreenVisible();
    }

    /** Check whether the task is the single-top root or the root of one of the stages. */
    public boolean isTaskRootOrStageRoot(int taskId) {
        return mStageCoordinator.isRootOrStageRoot(taskId);
    }

    /** Returns true if a divider fling animation is currently playing. */
    public boolean isDividerFlinging() {
        return mStageCoordinator.isDividerFlinging();
    }

    /** Returns true if a divider bar in split screen is currently moving or flinging. */
    public boolean isDividerMoving() {
        return mStageCoordinator.isDividerMoving();
    }

    public @SplitPosition int getSplitPosition(int taskId) {
        return mStageCoordinator.getSplitPosition(taskId);
    }

    public boolean moveToSideStage(int taskId, @SplitPosition int sideStagePosition) {
        return moveToStage(taskId, sideStagePosition, new WindowContainerTransaction());
    }

    /**
     * Update surfaces of the split screen layout based on the current state
     * @param transaction to write the updates to
     */
    public void updateSplitScreenSurfaces(SurfaceControl.Transaction transaction) {
        mStageCoordinator.updateSurfaces(transaction);
    }

    private boolean moveToStage(int taskId, @SplitPosition int stagePosition,
            WindowContainerTransaction wct) {
        final ActivityManager.RunningTaskInfo task = mTaskOrganizer.getRunningTaskInfo(taskId);
        if (task == null) {
            throw new IllegalArgumentException("Unknown taskId" + taskId);
        }
        if (isTaskInSplitScreen(taskId)) {
            throw new IllegalArgumentException("taskId is in split" + taskId);
        }
        return mStageCoordinator.moveToStage(task, stagePosition, wct);
    }

    public void setSideStagePosition(@SplitPosition int sideStagePosition) {
        mStageCoordinator.setSideStagePosition(sideStagePosition, null /* wct */);
    }

    /**
     * Doing necessary window transaction for other transition handler need to enter split in
     * transition.
     */
    public void prepareEnterSplitScreen(WindowContainerTransaction wct,
            ActivityManager.RunningTaskInfo taskInfo, int startPosition) {
        mStageCoordinator.prepareEnterSplitScreen(wct, taskInfo, startPosition,
                false /* resizeAnim */);
    }

    /**
     * Doing necessary surface transaction for other transition handler need to enter split in
     * transition when finished.
     */
    public void finishEnterSplitScreen(SurfaceControl.Transaction finishT) {
        mStageCoordinator.finishEnterSplitScreen(finishT);
    }

    /**
     * Performs previous child eviction and such to prepare for the pip task expending into one of
     * the split stages
     *
     * @param taskInfo TaskInfo of the pip task
     */
    public void onPipExpandToSplit(WindowContainerTransaction wct,
            ActivityManager.RunningTaskInfo taskInfo) {
        mStageCoordinator.onPipExpandToSplit(wct, taskInfo);
    }

    /** Whether the PiP task can expand beside the one fullscreen app behind it. */
    public boolean canExpandPipToSplit(int pipTaskId) {
        return getPipSplitCompanion(mTaskOrganizer.getRunningTaskInfo(pipTaskId)) != null;
    }

    /**
     * Adds a new split of the expanding PiP task and the app behind it to {@code wct}.
     *
     * @return {@code false}, leaving {@code wct} untouched, if that is not possible.
     */
    public boolean preparePipExpandToSplit(WindowContainerTransaction wct, int pipTaskId,
            @SplitPosition int position) {
        final ActivityManager.RunningTaskInfo pip = mTaskOrganizer.getRunningTaskInfo(pipTaskId);
        final ActivityManager.RunningTaskInfo companion = getPipSplitCompanion(pip);
        if (companion == null) return false;
        mStageCoordinator.preparePipSplit(wct, pip, companion, position);
        return true;
    }

    /** The transition carrying the split added by {@link #preparePipExpandToSplit}. */
    public void setPipExpandToSplitTransition(IBinder transition) {
        mStageCoordinator.setPipSplitTransition(transition);
    }

    /** To be called for every merged transition. */
    public void onPipExpandToSplitTransitionMerged(IBinder merged, IBinder playing) {
        mStageCoordinator.onPipSplitTransitionMerged(merged, playing);
    }

    /** To be called for every finished or aborted transition. */
    public void onPipExpandToSplitTransitionFinished(IBinder transition) {
        mStageCoordinator.onPipSplitTransitionFinished(transition);
    }

    @Nullable
    private ActivityManager.RunningTaskInfo getPipSplitCompanion(
            @Nullable ActivityManager.RunningTaskInfo pip) {
        // A PiP holding only one activity of a task returns to that task instead.
        if (pip == null || pip.displayId != DEFAULT_DISPLAY || !pip.supportsMultiWindow
                || PipUtils.isContentPip(pip)
                || pip.lastParentTaskIdBeforePip != INVALID_TASK_ID
                || !mStageCoordinator.canStartPipSplit()) {
            return null;
        }
        try {
            final java.util.List<ActivityManager.RunningTaskInfo> tasks =
                    mActivityTaskManager.getTasks(100, false, false, pip.displayId);
            if (tasks == null) return null;
            final java.util.List<ActivityManager.RunningTaskInfo> behind = tasks.stream()
                    .filter(task -> task.taskId != pip.taskId && task.displayId == pip.displayId
                            && task.isVisible && !task.isFloatingWindow
                            && task.getWindowingMode() == WINDOWING_MODE_FULLSCREEN)
                    .toList();
            if (behind.size() != 1) return null;
            final ActivityManager.RunningTaskInfo companion = behind.get(0);
            return companion.getActivityType()
                    == android.app.WindowConfiguration.ACTIVITY_TYPE_STANDARD
                    && companion.supportsMultiWindow
                    && mStageCoordinator.canFitPipSplit(pip)
                    && mStageCoordinator.canFitPipSplit(companion) ? companion : null;
        } catch (RemoteException e) {
            Log.w(TAG, "Unable to find fullscreen split companion", e);
            return null;
        }
    }

    /** Keeps surviving multi-app leaves in split when one task moves to floating. */
    public boolean prepareSplitLeafToFloating(int taskId, WindowContainerTransaction wct) {
        return mStageCoordinator.prepareSplitLeafToFloating(taskId, wct);
    }

    /**
     * Doing necessary window transaction for other transition handler need to exit split in
     * transition.
     */
    public void prepareExitSplitScreen(WindowContainerTransaction wct,
            @StageType int stageToTop, @ExitReason int reason) {
        mStageCoordinator.prepareExitSplitScreen(stageToTop, wct, reason);
        mStageCoordinator.setDividerVisibility(false, null);
        mStageCoordinator.clearSplitPairedInRecents(reason);
        mStageCoordinator.onExitingSplit();
    }

    /**
     * Determines which split position a new instance of a task should take.
     * @param callingTask The task requesting a new instance.
     * @return the split position of the new instance
     */
    public int determineNewInstancePosition(@NonNull ActivityManager.RunningTaskInfo callingTask) {
        if (callingTask.getWindowingMode() == WINDOWING_MODE_FULLSCREEN
                || getSplitPosition(callingTask.taskId) == SPLIT_POSITION_TOP_OR_LEFT) {
            return SPLIT_POSITION_BOTTOM_OR_RIGHT;
        } else {
            return SPLIT_POSITION_TOP_OR_LEFT;
        }
    }

    public void enterSplitScreen(int taskId, boolean leftOrTop) {
        enterSplitScreen(taskId, leftOrTop, new WindowContainerTransaction());
    }

    public void enterSplitScreen(int taskId, boolean leftOrTop, WindowContainerTransaction wct) {
        final int stagePosition =
                leftOrTop ? SPLIT_POSITION_TOP_OR_LEFT : SPLIT_POSITION_BOTTOM_OR_RIGHT;
        moveToStage(taskId, stagePosition, wct);
    }

    public void exitSplitScreen(int toTopTaskId, @ExitReason int exitReason) {
        mStageCoordinator.dismissSplitScreen(toTopTaskId, exitReason);
    }

    /**
     * Closes a task in split screen. This does not necessarily dismiss split if other tasks exist
     * in the same stage where the task is being closed.
     */
    public void closeTask(int taskId, boolean hideAndRemove) {
        mStageCoordinator.closeTask(taskId, hideAndRemove);
    }

    /** Removes a pane through the close path while retaining its task in the floating layer. */
    public void minimizeTask(int taskId,
            Function<ActivityManager.RunningTaskInfo, WindowContainerTransaction> prepareMinimize) {
        if (!canMutateSplitTask(taskId)) return;
        mStageCoordinator.minimizeTask(taskId, prepareMinimize);
    }

    @Override
    public void onKeyguardVisibilityChanged(boolean visible, boolean occluded,
            boolean animatingDismiss) {
        if (visible && mSplitPicker != null) mSplitPicker.dismiss();
        mStageCoordinator.onKeyguardStateChanged(visible, occluded);
    }

    public void onStartedGoingToSleep() {
        mStageCoordinator.onStartedGoingToSleep();
    }

    public void onStartedWakingUp() {
        mStageCoordinator.onStartedWakingUp();
    }

    public void exitSplitScreenOnHide(boolean exitSplitScreenOnHide) {
        mStageCoordinator.exitSplitScreenOnHide(exitSplitScreenOnHide);
    }

    public void getStageBounds(Rect outTopOrLeftBounds, Rect outBottomOrRightBounds) {
        mStageCoordinator.getStageBounds(outTopOrLeftBounds, outBottomOrRightBounds);
    }

    /** Get the parent-based coordinates for split stages. */
    public void getRefStageBounds(Rect outTopOrLeftBounds, Rect outBottomOrRightBounds) {
        mStageCoordinator.getRefStageBounds(outTopOrLeftBounds, outBottomOrRightBounds);
    }

    public void registerSplitScreenListener(SplitScreen.SplitScreenListener listener) {
        mStageCoordinator.registerSplitScreenListener(listener);
    }

    public void unregisterSplitScreenListener(SplitScreen.SplitScreenListener listener) {
        mStageCoordinator.unregisterSplitScreenListener(listener);
    }

    /** Register a split select listener */
    public void registerSplitSelectListener(SplitScreen.SplitSelectListener listener) {
        mStageCoordinator.registerSplitSelectListener(listener);
    }

    /** Unregister a split select listener */
    public void unregisterSplitSelectListener(SplitScreen.SplitSelectListener listener) {
        mStageCoordinator.unregisterSplitSelectListener(listener);
    }

    public void goToFullscreenFromSplit() {
        if (mStageCoordinator.isSplitActive()) {
            mStageCoordinator.goToFullscreenFromSplit();
        }
    }

    public void setSplitscreenFocus(boolean leftOrTop) {
        if (mStageCoordinator.isSplitActive()) {
            mStageCoordinator.grantFocusToPosition(leftOrTop);
        }
    }

    /** Returns the taskId of the task at the specified x position, or -1 if none. */
    public int getTaskInSplitAt(int x, int displayId) {
        return mStageCoordinator.getTaskIdAt(x, displayId);
    }

    /** Move the specified task to fullscreen, regardless of focus state. */
    public void moveTaskToFullscreen(int taskId, int exitReason) {
        mStageCoordinator.moveTaskToFullscreen(taskId, exitReason);
    }

    public boolean isLaunchToSplit(TaskInfo taskInfo) {
        return mStageCoordinator.isLaunchToSplit(taskInfo);
    }

    public int getActivateSplitPosition(TaskInfo taskInfo) {
        return mStageCoordinator.getActivateSplitPosition(taskInfo);
    }

    /** Start two tasks in parallel as a splitscreen pair. */
    public void startTasks(int taskId1, @Nullable Bundle options1, int taskId2,
            @Nullable Bundle options2, @SplitPosition int splitPosition,
            @PersistentSnapPosition int snapPosition,
            @Nullable RemoteTransition remoteTransition, InstanceId instanceId) {
        if (FLAG_ENABLE_3_APP_SPLIT) {
            SplitLaunchRequest request = new SplitLaunchRequest.Builder(0)
                    .addLeafByTaskId(0.5f, taskId1)
                    .addLeafByTaskId(0.5f, taskId2)
                    .build();
            startSplitGroup(request, instanceId, remoteTransition);
            return;
        }

        final String packageName1 = ComponentUtils.getPackageName(taskId1,
                mRecentTasksOptional.orElse(null));
        final int userId1 = SplitScreenUtils.getUserId(taskId1,
                mRecentTasksOptional.orElse(null));
        final String packageName2 = ComponentUtils.getPackageName(taskId2,
                mRecentTasksOptional.orElse(null));
        final int userId2 = SplitScreenUtils.getUserId(taskId2,
                mRecentTasksOptional.orElse(null));
        if (matchPackageAndUser(packageName1, userId1, packageName2, userId2,
                false /*isTwaActivity*/)) {
            final ActivityManager.RecentTaskInfo taskInfo1 = mRecentTasksOptional
                    .map(recentTasks -> recentTasks.findTaskInBackground(taskId1))
                    .orElse(null);
            final ComponentName componentName1 = taskInfo1 != null
                    ? taskInfo1.baseIntent.getComponent() : null;
            if (mMultiInstanceHelpher.supportsMultiInstanceSplit(componentName1, userId1)) {
                ProtoLog.v(ShellProtoLogGroup.WM_SHELL_SPLIT_SCREEN,
                        "Task %d supports multi-instance", taskId1);
            } else {
                int finalTaskId = taskId2;
                mRecentTasksOptional.ifPresent(recentTasks -> {
                    recentTasks.removeSplitPair(taskId1);
                    recentTasks.removeSplitPair(finalTaskId);
                });
                taskId2 = INVALID_TASK_ID;
                ProtoLog.v(ShellProtoLogGroup.WM_SHELL_SPLIT_SCREEN,
                        "Cancel entering split as not supporting multi-instances");
                Log.w(TAG, splitFailureMessage("startTasks",
                        "app package " + packageName1 + " does not support multi-instance"));
                Toast.makeText(mContext, R.string.dock_multi_instances_not_supported_text,
                        Toast.LENGTH_SHORT).show();
            }
        }
        mStageCoordinator.startTasks(taskId1, options1, taskId2, options2, splitPosition,
                snapPosition, remoteTransition, instanceId);
    }

    /**
     * Move a task to split select
     * @param taskInfo the task being moved to split select
     * @param splitPosition the split position this task should move to
     * @param taskBounds current freeform bounds of the task entering split
     * @param startRecents whether this request should start a recents transition
     * @param withRecentsWct a wct so include in the recents transition
     * @param skipHomeRevealAnimation whether Launcher should skip running home reveal animation
     * @return true if request was handled
     */
    public boolean requestEnterSplitSelect(ActivityManager.RunningTaskInfo taskInfo,
            int splitPosition, Rect taskBounds, boolean startRecents,
            @Nullable WindowContainerTransaction withRecentsWct,
            boolean skipHomeRevealAnimation) {
        if (!startRecents && withRecentsWct != null) {
            throw new IllegalArgumentException("Must be starting recents to include a wct");
        }
        return mStageCoordinator.requestEnterSplitSelect(taskInfo, splitPosition, taskBounds,
                startRecents, withRecentsWct, skipHomeRevealAnimation);
    }

    /**
     * See {@link #requestEnterSplitSelect(ActivityManager.RunningTaskInfo, int, Rect, boolean,
     * WindowContainerTransaction, boolean)}
     */
    public boolean requestEnterSplitSelect(ActivityManager.RunningTaskInfo taskInfo,
            int splitPosition, Rect taskBounds, boolean startRecents,
            @Nullable WindowContainerTransaction withRecentsWct) {
        return requestEnterSplitSelect(taskInfo, splitPosition, taskBounds, startRecents,
                withRecentsWct, false /* skipHomeRevealAnimation */);
    }

    /**
     * Starts an existing task into split.
     * @param hideTaskToken is not supported.
     */
    public void startTask(int taskId, @SplitPosition int position, @Nullable Bundle options,
            @Nullable WindowContainerToken hideTaskToken) {
        ProtoLog.v(ShellProtoLogGroup.WM_SHELL_DRAG_AND_DROP,
                "Legacy startTask does not support hide task token");
        if (isTaskInSplitScreenForeground(taskId)) return;
        final String packageName = ComponentUtils.getPackageName(taskId,
                mRecentTasksOptional.orElse(null));
        final int userId = SplitScreenUtils.getUserId(taskId,
                mRecentTasksOptional.orElse(null));
        if (matchPackageAndUser(packageName, userId,
                getPackageName(reverseSplitPosition(position), hideTaskToken),
                getUserId(reverseSplitPosition(position), hideTaskToken),
                false /*isTwaActivity*/)) {
            final ActivityManager.RecentTaskInfo taskInfo = mRecentTasksOptional
                    .map(recentTasks -> recentTasks.findTaskInBackground(taskId))
                    .orElse(null);
            final ComponentName componentName = taskInfo != null
                    ? taskInfo.baseIntent.getComponent() : null;
            if (mMultiInstanceHelpher.supportsMultiInstanceSplit(componentName, userId)) {
                ProtoLog.v(ShellProtoLogGroup.WM_SHELL_SPLIT_SCREEN,
                        "Task %d supports multi-instance", taskId);
            } else if (isSplitScreenVisible()) {
                mStageCoordinator.switchSplitPosition("startTask");
                return;
            } else {
                ProtoLog.v(ShellProtoLogGroup.WM_SHELL_SPLIT_SCREEN,
                        "Cancel entering split as not supporting multi-instances");
                Log.w(TAG, splitFailureMessage("startTask",
                        "app package " + packageName + " does not support multi-instance"));
                Toast.makeText(mContext, R.string.dock_multi_instances_not_supported_text,
                        Toast.LENGTH_SHORT).show();
                return;
            }
        }
        if (com.android.systemui.shared.Flags.enableRecentsInTaskbar()) {
            mStageCoordinator.startTask(taskId, position, options, hideTaskToken);
            return;
        }
        final int[] result = new int[1];
        IRemoteAnimationRunner wrapper = new IRemoteAnimationRunner.Stub() {
            @Override
            public void onAnimationStart(@WindowManager.TransitionOldType int transit,
                    RemoteAnimationTarget[] apps,
                    RemoteAnimationTarget[] wallpapers,
                    RemoteAnimationTarget[] nonApps,
                    final IRemoteAnimationFinishedCallback finishedCallback) {
                try {
                    finishedCallback.onAnimationFinished();
                } catch (RemoteException e) {
                    Slog.e(TAG, "Failed to invoke onAnimationFinished", e);
                }
                if (result[0] == START_SUCCESS || result[0] == START_TASK_TO_FRONT) {
                    final WindowContainerTransaction evictWct = new WindowContainerTransaction();
                    mStageCoordinator.prepareEvictNonOpeningChildTasks(position, apps, evictWct);
                    mSyncQueue.queue(evictWct);
                }
            }
            @Override
            public void onAnimationCancelled() {
                final WindowContainerTransaction evictWct = new WindowContainerTransaction();
                mStageCoordinator.prepareEvictInvisibleChildTasks(evictWct);
                mSyncQueue.queue(evictWct);
            }
        };
        options = mStageCoordinator.resolveStartStage(STAGE_TYPE_UNDEFINED, position, options,
                null /* wct */);
        RemoteAnimationAdapter wrappedAdapter = new RemoteAnimationAdapter(wrapper,
                0 /* duration */, 0 /* statusBarTransitionDelay */);
        ActivityOptions activityOptions = ActivityOptions.fromBundle(options);
        activityOptions.update(ActivityOptions.makeRemoteAnimation(wrappedAdapter));

        try {
            result[0] = ActivityTaskManager.getService().startActivityFromRecents(taskId,
                    activityOptions.toBundle());
        } catch (RemoteException e) {
            Slog.e(TAG, "Failed to launch task", e);
        }
    }

    /**
     * See {@link #startShortcut(String, String, int, Bundle, UserHandle)}
     * @param instanceId to be used by {@link SplitscreenEventLogger}
     */
    public void startShortcut(String packageName, String shortcutId, @SplitPosition int position,
            @Nullable Bundle options, UserHandle user, @NonNull InstanceId instanceId) {
        ProtoLog.d(WM_SHELL_SPLIT_SCREEN, "startShortcut: reason=%d", ENTER_REASON_LAUNCHER);
        mStageCoordinator.getLogger().enterRequested(instanceId, ENTER_REASON_LAUNCHER);
        startShortcut(packageName, shortcutId, position, options, user);
    }

    @Override
    public void startShortcut(String packageName, String shortcutId, @SplitPosition int position,
            @Nullable Bundle options, UserHandle user) {
        if (options == null) options = new Bundle();
        final ActivityOptions activityOptions = ActivityOptions.fromBundle(options);
        final int userId = user.getIdentifier();
        final ComponentName shortcutComponent =
                getShortcutComponent(packageName, shortcutId, user, mLauncherApps);
        if (matchPackageAndUser(packageName, userId,
                getPackageName(reverseSplitPosition(position), null),
                getUserId(reverseSplitPosition(position), null),
                isTwaActivity(shortcutComponent, userId))) {
            if (mMultiInstanceHelpher.supportsMultiInstanceSplit(shortcutComponent, userId)) {
                activityOptions.setApplyMultipleTaskFlagForShortcut(true);
                ProtoLog.v(ShellProtoLogGroup.WM_SHELL_SPLIT_SCREEN, "Adding MULTIPLE_TASK");
            } else if (isSplitScreenVisible()) {
                mStageCoordinator.switchSplitPosition("startShortcut");
                return;
            } else {
                ProtoLog.v(ShellProtoLogGroup.WM_SHELL_SPLIT_SCREEN,
                        "Cancel entering split as not supporting multi-instances");
                Log.w(TAG, splitFailureMessage("startShortcut",
                        "app package " + packageName + " does not support multi-instance"));
                Toast.makeText(mContext, R.string.dock_multi_instances_not_supported_text,
                        Toast.LENGTH_SHORT).show();
                return;
            }
        }

        mStageCoordinator.startShortcut(packageName, shortcutId, position,
                activityOptions.toBundle(), user);
    }

    void startShortcutAndTask(@NonNull ShortcutInfo shortcutInfo, @Nullable Bundle options1,
            int taskId, @Nullable Bundle options2, @SplitPosition int splitPosition,
            @PersistentSnapPosition int snapPosition, @Nullable RemoteTransition remoteTransition,
            InstanceId instanceId) {
        if (FLAG_ENABLE_3_APP_SPLIT) {
            SplitLaunchRequest request = new SplitLaunchRequest.Builder(0)
                    .addLeafByShortcut(0.5f, shortcutInfo)
                    .addLeafByTaskId(0.5f, taskId)
                    .build();
            startSplitGroup(request, instanceId, remoteTransition);
            return;
        }
        if (options1 == null) options1 = new Bundle();
        final ActivityOptions activityOptions = ActivityOptions.fromBundle(options1);
        final String shortcutPackageName = shortcutInfo.getPackage();
        final int userId1 = shortcutInfo.getUserId();
        if (mRecentTasksOptional.isEmpty()) {
            Log.w(TAG, splitFailureMessage("startShortcutAndTask",
                    "Recent tasks controller not initialized"));
            return;
        }
        RecentTasksController recentTasksController = mRecentTasksOptional.get();
        final int userId2 = SplitScreenUtils.getUserId(taskId, recentTasksController);
        if (matchPackageAndUser(shortcutPackageName, userId1,
                ComponentUtils.getPackageName(taskId, recentTasksController), userId2,
                isTwaActivity(shortcutInfo.getActivity(), userId1))) {
            if (mMultiInstanceHelpher.supportsMultiInstanceSplit(shortcutInfo.getActivity(),
                    userId1)) {
                activityOptions.setApplyMultipleTaskFlagForShortcut(true);
                ProtoLog.v(ShellProtoLogGroup.WM_SHELL_SPLIT_SCREEN, "Adding MULTIPLE_TASK");
            } else {
                mRecentTasksOptional.get().removeSplitPair(taskId);
                taskId = INVALID_TASK_ID;
                ProtoLog.v(ShellProtoLogGroup.WM_SHELL_SPLIT_SCREEN,
                        "Cancel entering split as not supporting multi-instances");
                Log.w(TAG,
                        splitFailureMessage("startShortcutAndTask",
                                "app package " + shortcutPackageName
                                        + " does not support multi-instance"));
                Toast.makeText(mContext, R.string.dock_multi_instances_not_supported_text,
                        Toast.LENGTH_SHORT).show();
            }
        }
        mStageCoordinator.startShortcutAndTask(shortcutInfo, activityOptions.toBundle(), taskId,
                options2, splitPosition, snapPosition, remoteTransition, instanceId);
    }

    /**
     * See {@link #startIntent(PendingIntent, int, Intent, int, Bundle)}
     * @param instanceId to be used by {@link SplitscreenEventLogger}
     */
    public void startIntentWithInstanceId(PendingIntent intent, int userId,
            @Nullable Intent fillInIntent, @SplitPosition int position, @Nullable Bundle options,
            @NonNull InstanceId instanceId) {
        ProtoLog.d(WM_SHELL_SPLIT_SCREEN, "startIntentWithInstanceId: reason=%d",
                ENTER_REASON_LAUNCHER);
        mStageCoordinator.getLogger().enterRequested(instanceId, ENTER_REASON_LAUNCHER);
        // TODO(b/349828130) currently pass in index_undefined until we can revisit these
        //  specific cases in the future. Only focusing on parity with starting intent/task
        startIntent(intent, userId, fillInIntent, position, options, null /* hideTaskToken */);
    }

    private void startIntentAndTask(PendingIntent pendingIntent, int userId1,
            @Nullable Bundle options1, int taskId, @Nullable Bundle options2,
            @SplitPosition int splitPosition, @PersistentSnapPosition int snapPosition,
            @Nullable RemoteTransition remoteTransition, InstanceId instanceId) {
        if (FLAG_ENABLE_3_APP_SPLIT) {
            SplitLaunchRequest request = new SplitLaunchRequest.Builder(0)
                    .addLeafByPendingIntent(0.5f, pendingIntent)
                    .addLeafByTaskId(0.5f, taskId)
                    .build();
            startSplitGroup(request, instanceId, remoteTransition);
            return;
        }
        Intent fillInIntent = null;
        if (mRecentTasksOptional.isEmpty()) {
            Log.w(TAG, splitFailureMessage("startIntentAndTask",
                    "Recent tasks controller not initialized"));
            return;
        }
        RecentTasksController recentTasksController = mRecentTasksOptional.get();
        final String packageName = ComponentUtils.getPackageName(pendingIntent);
        final ActivityManager.RecentTaskInfo taskInfo =
                recentTasksController.findTask(taskId);
        final String packageName2 =
                taskInfo != null ? ComponentUtils.getPackageName(taskInfo) : null;
        final int userId2 = taskInfo != null ? taskInfo.userId : -1;
        boolean setSecondIntentMultipleTask = false;
        if (matchPackageAndUser(packageName, userId1, packageName2, userId2,
                isTwaActivity(getComponent(pendingIntent), userId1))) {
            if (mMultiInstanceHelpher.supportsMultiInstanceSplit(getComponent(pendingIntent),
                    userId1)) {
                setSecondIntentMultipleTask = true;
                ProtoLog.v(ShellProtoLogGroup.WM_SHELL_SPLIT_SCREEN, "Adding MULTIPLE_TASK");
            } else {
                mRecentTasksOptional.get().removeSplitPair(taskId);
                taskId = INVALID_TASK_ID;
                ProtoLog.v(ShellProtoLogGroup.WM_SHELL_SPLIT_SCREEN,
                        "Cancel entering split as not supporting multi-instances");
                Log.w(TAG,
                        splitFailureMessage("startIntentAndTask",
                                "app package " + packageName + " does not support multi-instance"));
                Toast.makeText(mContext, R.string.dock_multi_instances_not_supported_text,
                        Toast.LENGTH_SHORT).show();
            }
        }
        if (options2 != null) {
            Intent widgetIntent = options2.getParcelable(KEY_EXTRA_WIDGET_INTENT, Intent.class);
            fillInIntent = resolveWidgetFillinIntent(widgetIntent, setSecondIntentMultipleTask);
        }
        mStageCoordinator.startIntentAndTask(pendingIntent, fillInIntent, options1, taskId,
                options2, splitPosition, snapPosition, remoteTransition, instanceId);
    }

    private void startIntents(PendingIntent pendingIntent1, int userId1,
            @Nullable ShortcutInfo shortcutInfo1, @Nullable Bundle options1,
            PendingIntent pendingIntent2, int userId2, @Nullable ShortcutInfo shortcutInfo2,
            @Nullable Bundle options2, @SplitPosition int splitPosition,
            @PersistentSnapPosition int snapPosition, @Nullable RemoteTransition remoteTransition,
            InstanceId instanceId) {
        if (FLAG_ENABLE_3_APP_SPLIT) {
            SplitLaunchRequest.Builder builder = new SplitLaunchRequest.Builder(0);
            if (shortcutInfo1 != null) {
                builder.addLeafByShortcut(0.5f, shortcutInfo1);
            } else {
                builder.addLeafByPendingIntent(0.5f, pendingIntent1);
            }
            if (shortcutInfo2 != null) {
                builder.addLeafByShortcut(0.5f, shortcutInfo2);
            } else if (pendingIntent2 != null) {
                builder.addLeafByPendingIntent(0.5f, pendingIntent2);
            }
            startSplitGroup(builder.build(), instanceId, remoteTransition);
            return;
        }
        Intent fillInIntent1 = null;
        Intent fillInIntent2 = null;
        final String packageName1 = ComponentUtils.getPackageName(pendingIntent1);
        final String packageName2 =
                getDestinationPackageName(ComponentUtils.getPackageName(pendingIntent2));
        final ActivityOptions activityOptions1 = options1 != null
                ? ActivityOptions.fromBundle(options1) : ActivityOptions.makeBasic();
        final ActivityOptions activityOptions2 = options2 != null
                ? ActivityOptions.fromBundle(options2) : ActivityOptions.makeBasic();
        boolean setSecondIntentMultipleTask = false;
        if (matchPackageAndUser(packageName1, userId1, packageName2, userId2,
                isTwaActivity(getComponent(pendingIntent1), userId1))) {
            if (mMultiInstanceHelpher.supportsMultiInstanceSplit(getComponent(pendingIntent1),
                    userId1)) {
                fillInIntent1 = new Intent();
                fillInIntent1.addFlags(FLAG_ACTIVITY_MULTIPLE_TASK);
                setSecondIntentMultipleTask = true;

                if (shortcutInfo1 != null) {
                    activityOptions1.setApplyMultipleTaskFlagForShortcut(true);
                }
                if (shortcutInfo2 != null) {
                    activityOptions2.setApplyMultipleTaskFlagForShortcut(true);
                }
                ProtoLog.v(ShellProtoLogGroup.WM_SHELL_SPLIT_SCREEN, "Adding MULTIPLE_TASK");
            } else {
                pendingIntent2 = null;
                ProtoLog.v(ShellProtoLogGroup.WM_SHELL_SPLIT_SCREEN,
                        "Cancel entering split as not supporting multi-instances");
                Log.w(TAG,
                        splitFailureMessage("startIntents",
                                "app package " + packageName1
                                        + " does not support multi-instance"));
                Toast.makeText(mContext, R.string.dock_multi_instances_not_supported_text,
                        Toast.LENGTH_SHORT).show();
            }
        }
        if (options2 != null) {
            Intent widgetIntent = options2.getParcelable(KEY_EXTRA_WIDGET_INTENT, Intent.class);
            fillInIntent2 = resolveWidgetFillinIntent(widgetIntent, setSecondIntentMultipleTask);
        }
        mStageCoordinator.startIntents(pendingIntent1, fillInIntent1, shortcutInfo1,
                activityOptions1.toBundle(), pendingIntent2, fillInIntent2, shortcutInfo2,
                activityOptions2.toBundle(), splitPosition, snapPosition, remoteTransition,
                instanceId);
    }

    @Override
    public void startIntent(PendingIntent intent, int userId1, @Nullable Intent fillInIntent,
            @SplitPosition int position, @Nullable Bundle options,
            @Nullable WindowContainerToken hideTaskToken) {
        startIntent(intent, userId1, fillInIntent, position, options, hideTaskToken, null /* wct */,
                false /* forceLaunchNewTask */, DEFAULT_DISPLAY);
    }

    public void startSplitGroup(SplitLaunchRequest splitLaunchRequest, InstanceId instanceId,
            @Nullable RemoteTransition remoteTransition) {
        if (!FLAG_ENABLE_3_APP_SPLIT) {
            return;
        }
        SplitMode sm = mFormFactorCapabilitiesLazy.get().getMode(SplitMode.class);
        WindowContainerTransaction wct = new WindowContainerTransaction();
        // Populate the WCT with the split hierarchy setup AND the actual app launches
        // (via SplitLaunchRequestExecutor) defined in the splitLaunchRequest.
        sm.populateEnterModeTransaction(DEFAULT_DISPLAY, splitLaunchRequest, wct);
        mTransitions.startTransition(WindowManager.TRANSIT_TO_FRONT, wct, null);
    }

    /**
     * Starts the given intent into split.
     *
     * @param hideTaskToken If non-null, a task matching this token will be moved to back in the
     *                      same window container transaction as the starting of the intent.
     * @param forceLaunchNewTask If true, this method will skip the check for a background task
     *                           matching the intent and launch a new task.
     */
    public void startIntent(PendingIntent intent, int userId1, @Nullable Intent fillInIntent,
            @SplitPosition int position, @Nullable Bundle options,
            @Nullable WindowContainerToken hideTaskToken, @Nullable WindowContainerTransaction wct,
            boolean forceLaunchNewTask, int displayId) {
        ProtoLog.v(ShellProtoLogGroup.WM_SHELL_SPLIT_SCREEN,
                "startIntent(): intent=%s user=%d fillInIntent=%s position=%d", intent, userId1,
                fillInIntent, position);
        // Mutable tokens retain their fill-in hint; immutable tokens use the PiP launch option.
        if (fillInIntent == null) fillInIntent = new Intent();
        if (intent.isImmutable()) {
            fillInIntent.removeFlags(FLAG_ACTIVITY_NO_USER_ACTION);
        } else {
            fillInIntent.addFlags(FLAG_ACTIVITY_NO_USER_ACTION);
        }

        final String packageName2 = getPackageName(reverseSplitPosition(position), hideTaskToken);
        final int userId2 = getUserId(reverseSplitPosition(position), hideTaskToken);
        final ComponentName component = intent.getIntent().getComponent();

        // To prevent accumulating large number of instances in the background, reuse task
        // in the background. If we don't explicitly reuse, new may be created even if the app
        // isn't multi-instance because WM won't automatically remove/reuse the previous instance
        final ActivityManager.RecentTaskInfo taskInfo = forceLaunchNewTask ? null :
                mRecentTasksOptional
                        .map(recentTasks -> recentTasks.findTaskInBackground(component, userId1,
                        hideTaskToken))
                .orElse(null);
        if (taskInfo != null) {
            ProtoLog.v(ShellProtoLogGroup.WM_SHELL_SPLIT_SCREEN,
                    "Found suitable background task=%s", taskInfo);
            mStageCoordinator.startTask(taskInfo.taskId, position, options, hideTaskToken);

            ProtoLog.v(ShellProtoLogGroup.WM_SHELL_SPLIT_SCREEN, "Start task in background");
            return;
        }
        final String packageName = ComponentUtils.getPackageName(intent);
        if (matchPackageAndUser(packageName, userId1, packageName2, userId2,
                isTwaActivity(getComponent(intent), userId1))) {
            if (mMultiInstanceHelpher.supportsMultiInstanceSplit(getComponent(intent), userId1)) {
                // Flag with MULTIPLE_TASK if this is launching the same activity into both sides of
                // the split and there is no reusable background task.
                fillInIntent.addFlags(FLAG_ACTIVITY_MULTIPLE_TASK | Intent.FLAG_ACTIVITY_NEW_TASK);
                ProtoLog.v(ShellProtoLogGroup.WM_SHELL_SPLIT_SCREEN, "Adding MULTIPLE_TASK");
            } else if (isSplitScreenVisible()) {
                mStageCoordinator.switchSplitPosition("startIntent");
                return;
            } else {
                ProtoLog.v(ShellProtoLogGroup.WM_SHELL_SPLIT_SCREEN,
                        "Cancel entering split as not supporting multi-instances");
                Log.w(TAG,
                        splitFailureMessage("startIntent",
                                "app package " + packageName + " does not support multi-instance"));
                Toast.makeText(mContext, R.string.dock_multi_instances_not_supported_text,
                        Toast.LENGTH_SHORT).show();
                return;
            }
        }

        options = pendingIntentLaunchOptions(options, fillInIntent.getFlags());
        mStageCoordinator.startIntent(intent, fillInIntent, position, options, hideTaskToken,
                wct, displayId);
    }

    /** Immutable tokens receive launch flags through options, independently of their fill-in. */
    static Bundle pendingIntentLaunchOptions(@Nullable Bundle options, int flags) {
        ActivityOptions launch = ActivityOptions.fromBundle(options);
        if (launch == null) launch = ActivityOptions.makeBasic();
        final int launchFlags = flags & (FLAG_ACTIVITY_MULTIPLE_TASK | Intent.FLAG_ACTIVITY_NEW_TASK);
        launch.setPendingIntentLaunchFlags(launch.getPendingIntentLaunchFlags() | launchFlags);
        launch.setDisallowEnterPictureInPictureWhileLaunching(true);
        return launch.toBundle();
    }

    /**
     * Retrieve package name of a specific split position if split screen is activated, otherwise
     * returns the package name of the top running task.
     * TODO(b/351900580): Merge this with getUserId() so we don't make multiple binder calls
     */
    @Nullable
    private String getPackageName(@SplitPosition int position,
            @Nullable WindowContainerToken ignoreTaskToken) {
        final TaskInfo taskInfo = getTaskInfo(position, ignoreTaskToken);
        return taskInfo != null ? ComponentUtils.getPackageName(taskInfo.baseIntent) : null;
    }

    boolean matchPackageAndUser(@Nullable String originalPackageName, int originalUserId,
            @Nullable String targetPackageName, int targetUserId, boolean isTwaActivity) {
        if (originalPackageName == null || targetPackageName == null) {
            return false;
        }

        final PackageAndUser target = new PackageAndUser(targetPackageName, targetUserId);
        final PackageAndUser original = new PackageAndUser(originalPackageName, originalUserId);
        if (original.equals(target)) {
            return true;
        }

        if (isTwaActivity) {
            return false;
        }

        if (!resolveTrampolineDestinationPackages()) {
            return false;
        }

        final String resolvedDestinationPackageName =
                getDestinationPackageName(originalPackageName);
        final PackageAndUser destination =
                new PackageAndUser(resolvedDestinationPackageName, originalUserId);
        return destination.equals(target);
    }

    boolean isTwaActivity(@Nullable ComponentName componentName, int userId) {
        if (componentName == null) {
            return false;
        }

        try {
            final Context userContext = (userId == mContext.getUserId()) ? mContext
                    : mContext.createContextAsUser(UserHandle.of(userId), 0);
            final ActivityInfo ai = userContext.getPackageManager().getActivityInfo(componentName,
                    PackageManager.GET_META_DATA);
            final Bundle metaData = ai.metaData;
            return metaData != null && metaData.containsKey(METADATA_TWA);
        } catch (PackageManager.NameNotFoundException e) {
            Log.e(TAG, "isTwaActivity check failed for user " + userId + " , component="
                    + componentName);
        }
        return false;
    }

    @NonNull
    private String getDestinationPackageName(@NonNull String originalPackageName) {
        if (!resolveTrampolineDestinationPackages()) {
            return originalPackageName;
        }
        try {
            final String destinationPackageName =
                    mActivityTaskManager.getDestinationPackage(originalPackageName);
            if (destinationPackageName != null
                    && !destinationPackageName.equals(originalPackageName)) {
                ProtoLog.d(WM_SHELL_SPLIT_SCREEN,
                        "Resolved destination package name from %s to %s", originalPackageName,
                        destinationPackageName);
            }
            return (destinationPackageName != null) ? destinationPackageName : originalPackageName;
        } catch (RemoteException | NullPointerException e) {
            ProtoLog.e(WM_SHELL_SPLIT_SCREEN, "Unable to getDestinationPackageName - %s: %s",
                    originalPackageName, e.getMessage());
            return originalPackageName;
        }
    }

    private TaskInfo getTaskInfo(
            @SplitPosition int position, @Nullable WindowContainerToken ignoreTaskToken) {
        ActivityManager.RunningTaskInfo taskInfo;
        if (isSplitScreenVisible()) {
            taskInfo = getTaskInfo(position);
        } else {
            taskInfo = mRecentTasksOptional
                    .map(recentTasks -> recentTasks.getTopRunningTask(ignoreTaskToken))
                    .orElse(null);
            if (!isValidToSplit(taskInfo)) {
                return null;
            }
        }
        return taskInfo;
    }

    private int getTaskId(@Nullable TaskInfo taskInfo) {
        return taskInfo != null ? taskInfo.taskId : INVALID_TASK_ID;
    }

    /**
     * Retrieve user id of a specific split position if split screen is activated, otherwise
     * returns the user id of the top running task.
     * TODO: Merge this with getPackageName() so we don't make multiple binder calls
     */
    private int getUserId(@SplitPosition int position,
            @Nullable WindowContainerToken ignoreTaskToken) {
        final TaskInfo taskInfo = getTaskInfo(position, ignoreTaskToken);
        return taskInfo != null ? taskInfo.userId : -1;
    }

    /**
     * Determines whether the widgetIntent needs to be modified if multiple tasks of its
     * corresponding package/app are supported. There are 4 possible paths:
     *  <li> We select a widget for second app which is the same as the first app </li>
     *  <li> We select a widget for second app which is different from the first app </li>
     *  <li> No widgets involved, we select a second app that is the same as first app </li>
     *  <li> No widgets involved, we select a second app that is different from the first app
     *       (returns null) </li>
     *
     * @return an {@link Intent} with the appropriate {@link Intent#FLAG_ACTIVITY_MULTIPLE_TASK}
     *         added on or not depending on {@code launchMultipleTasks}.
     */
    @Nullable
    private Intent resolveWidgetFillinIntent(@Nullable Intent widgetIntent,
            boolean launchMultipleTasks) {
        Intent fillInIntent2 = null;
        if (launchMultipleTasks && widgetIntent != null) {
            fillInIntent2 = widgetIntent;
            fillInIntent2.addFlags(FLAG_ACTIVITY_MULTIPLE_TASK);
        } else if (widgetIntent != null) {
            fillInIntent2 = widgetIntent;
        } else if (launchMultipleTasks) {
            fillInIntent2 = new Intent();
            fillInIntent2.addFlags(FLAG_ACTIVITY_MULTIPLE_TASK);
        }
        return fillInIntent2;
    }

    /**
     * Drop callback when splitscreen is entered.
     */
    public void onDroppedToSplit(@SplitPosition int position, InstanceId dragSessionId,
            boolean isFromNotification) {
        mStageCoordinator.onDroppedToSplit(position, dragSessionId, isFromNotification);
    }

    /**
     * Whether the platform allows this task in split, regardless of its current windowing mode.
     * Both the fullscreen and floating caption handle menus share this app-capability check.
     */
    public static boolean supportsSplitScreen(@NonNull ActivityManager.RunningTaskInfo taskInfo) {
        return taskInfo.supportsMultiWindowWithoutConstraints
                && ArrayUtils.contains(CONTROLLED_ACTIVITY_TYPES, taskInfo.getActivityType())
                && ArrayUtils.contains(CONTROLLED_WINDOWING_MODES_WHEN_ACTIVE,
                        taskInfo.getWindowingMode());
    }

    /** Whether the task can enter split. A floating task that finds no room is told so instead. */
    public boolean canEnterSplitScreen(@NonNull ActivityManager.RunningTaskInfo taskInfo) {
        return supportsSplitScreen(taskInfo)
                && (!taskInfo.isFloatingWindow || taskInfo.displayId == DEFAULT_DISPLAY);
    }

    /** Whether a floating task can be placed directly beside a visible fullscreen task. */
    public boolean hasFloatingSplitCompanion(@NonNull ActivityManager.RunningTaskInfo taskInfo) {
        return getFloatingSplitCompanion(taskInfo) != null;
    }

    @Nullable
    private AppDragSlot getFloatingSplitSlot(ActivityManager.RunningTaskInfo task,
            @Nullable ActivityManager.RunningTaskInfo companion) {
        if (!task.isFloatingWindow || !supportsSplitScreen(task)
                || task.displayId != DEFAULT_DISPLAY
                || getOccupiedSplitSlots(task.displayId) >= getSplitCapacity(task.displayId)) {
            return null;
        }
        if (isSplitScreenVisible() && getSplitCapacity(task.displayId) <= 2) return null;
        if (!isSplitScreenVisible() && !mStageCoordinator.canStartSplitEntry()) return null;
        if (isSplitScreenVisible() && !mStageCoordinator.canMutateSplit()) return null;
        java.util.List<AppDragSlot> slots = getAppDragSlots(task.displayId, task.taskId);
        if (!isSplitScreenVisible() && companion != null) {
            final java.util.List<AppDragSlot> all = slots;
            slots = slots.stream().filter(slot -> all.stream().anyMatch(other ->
                    other.position != slot.position && other.bounds.width() >= companion.minWidth
                            && other.bounds.height() >= companion.minHeight)).toList();
        }
        return SplitPickerPolicy.chooseFloatingSlot(slots,
                task.getPresentationBounds(), task.minWidth, task.minHeight);
    }

    @Nullable
    private ActivityManager.RunningTaskInfo getFloatingSplitCompanion(
            ActivityManager.RunningTaskInfo task) {
        try {
            final java.util.List<ActivityManager.RunningTaskInfo> tasks =
                    mActivityTaskManager.getTasks(100, false, false, task.displayId);
            if (tasks == null) return null;
            return tasks.stream().filter(other -> other.taskId != task.taskId
                    && other.displayId == task.displayId && other.isVisible
                    && !other.isFloatingWindow && other.getWindowingMode() == WINDOWING_MODE_FULLSCREEN
                    && other.getActivityType()
                            == android.app.WindowConfiguration.ACTIVITY_TYPE_STANDARD
                    && other.supportsMultiWindow).findFirst().orElse(null);
        } catch (RemoteException e) {
            Log.w(TAG, "Unable to find fullscreen split companion", e);
            return null;
        }
    }

    public void moveFloatingTaskToSplit(int taskId) {
        mMainExecutor.execute(() -> moveFloatingTaskToSplit(taskId, ++mMoveToSplitRequest,
                MOVE_TO_SPLIT_RETRIES));
    }

    private void moveFloatingTaskToSplit(int taskId, int request, int retries) {
        final ActivityManager.RunningTaskInfo task = mTaskOrganizer.getRunningTaskInfo(taskId);
        if (task == null || request != mMoveToSplitRequest) return;
        final AppDragSlot pending = getPendingSidebarSplitSlot(task.displayId);
        // The user went on to something else while the split was not ready.
        if (retries < MOVE_TO_SPLIT_RETRIES && (pending != null || !task.isFloatingWindow)) return;
        if (pending != null) {
            final ActivityManager.RunningTaskInfo selected =
                    mStageCoordinator.getPendingSidebarSplitSelect();
            if (selected != null && selected.taskId == taskId) return;
            if (mSplitPicker != null && mSplitPicker.isCommitting()) return;
            if (!startTaskInPendingSplit(task, pending)) {
                showSplitToast(R.string.split_picker_unavailable);
            }
            return;
        }
        final ActivityManager.RunningTaskInfo companion = isSplitScreenVisible()
                ? null : getFloatingSplitCompanion(task);
        final AppDragSlot slot = getFloatingSplitSlot(task, companion);
        if (slot == null) {
            if (mStageCoordinator.isInsertionReady()) {
                showSplitToast(R.string.split_no_room);
            } else if (retries > 0) {
                // A moving split or a hiding keyboard leaves room in a moment.
                mMainExecutor.executeDelayed(
                        () -> moveFloatingTaskToSplit(taskId, request, retries - 1),
                        MOVE_TO_SPLIT_RETRY_MS);
            }
            return;
        }
        if (isSplitScreenVisible()) {
            startTaskInSplitSlot(task, slot);
        } else {
            if (companion == null || !mStageCoordinator.canStartSplitEntry()) return;
            mStageCoordinator.startFloatingPair(taskId, companion.taskId, slot.position);
        }
    }

    @VisibleForTesting
    void showSplitToast(int message) {
        Toast.makeText(mContext, message, Toast.LENGTH_SHORT).show();
    }

    /** Whether this task still belongs to a visible split that can accept a menu action. */
    public boolean canMutateSplitTask(int taskId) {
        return isTaskInSplitScreenForeground(taskId) && mStageCoordinator.canMutateSplit();
    }

    /** Swaps a task with its split companion, rechecking eligibility on the Shell main thread. */
    public void swapSplitTask(int taskId) {
        mMainExecutor.execute(() -> {
            if (!canMutateSplitTask(taskId)) return;
            if (mStageCoordinator.isMultiSplitActive()) mStageCoordinator.swapSplitTask(taskId);
            else mStageCoordinator.switchSplitPosition("handle menu");
        });
    }

    /** Copies the owning multi-app leaf's screen bounds; returns false for a legacy pair. */
    public boolean getMultiSplitTaskBounds(int taskId, @NonNull Rect outBounds) {
        return mStageCoordinator.getMultiSplitTaskBounds(taskId, outBounds);
    }

    /** Stable leaf IDs for the menu's directional swaps; a missing neighbour is -1. */
    public static final class SplitSwapTargets {
        public final int source;
        public final int horizontal;
        public final int vertical;

        public SplitSwapTargets(int source, int horizontal, int vertical) {
            this.source = source;
            this.horizontal = horizontal;
            this.vertical = vertical;
        }
    }

    /** Returns directional neighbours for a task in a three- or four-app split. */
    @Nullable
    public SplitSwapTargets getMultiSplitSwapTargets(int taskId) {
        return mStageCoordinator.getMultiSplitSwapTargets(taskId);
    }

    /** Exchanges task assignments between stable leaf IDs without changing the geometry tree. */
    public void swapLeaves(int firstLeafId, int secondLeafId) {
        mMainExecutor.execute(() -> mStageCoordinator.swapLeaves(firstLeafId, secondLeafId));
    }

    void switchSplitPosition(String reason) {
        if (isSplitScreenVisible()) {
            mStageCoordinator.switchSplitPosition(reason);
        }
    }

    /**
     * Returns whether the status bar is in immersive mode.
     * @return true if the status bar is in immersive mode.
     */
    public boolean isStatusBarImmersive() {
        return mStageCoordinator.isStatusBarImmersive();
    }

    /**
     * Return the {@code exitReason} as a string.
     */
    public static String exitReasonToString(int exitReason) {
        switch (exitReason) {
            case EXIT_REASON_UNKNOWN:
                return "UNKNOWN_EXIT";
            case EXIT_REASON_DRAG_DIVIDER:
                return "DRAG_DIVIDER";
            case EXIT_REASON_RETURN_HOME:
                return "RETURN_HOME";
            case EXIT_REASON_SCREEN_LOCKED:
                return "SCREEN_LOCKED";
            case EXIT_REASON_SCREEN_LOCKED_SHOW_ON_TOP:
                return "SCREEN_LOCKED_SHOW_ON_TOP";
            case EXIT_REASON_DEVICE_FOLDED:
                return "DEVICE_FOLDED";
            case EXIT_REASON_ROOT_TASK_VANISHED:
                return "ROOT_TASK_VANISHED";
            case EXIT_REASON_APP_FINISHED:
                return "APP_FINISHED";
            case EXIT_REASON_APP_DOES_NOT_SUPPORT_MULTIWINDOW:
                return "APP_DOES_NOT_SUPPORT_MULTIWINDOW";
            case EXIT_REASON_CHILD_TASK_ENTER_PIP:
                return "CHILD_TASK_ENTER_PIP";
            case EXIT_REASON_RECREATE_SPLIT:
                return "RECREATE_SPLIT";
            case EXIT_REASON_DESKTOP_MODE:
                return "DESKTOP_MODE";
            case EXIT_REASON_FULLSCREEN_REQUEST:
                return "FULLSCREEN_REQUEST";
            case EXIT_REASON_DRAG_TO_FULLSCREEN:
                return "EXIT_REASON_DRAG_TO_FULLSCREEN";
            case EXIT_REASON_CHILD_TASK_ENTER_BUBBLE:
                return "CHILD_TASK_ENTER_BUBBLE";
            case EXIT_REASON_SHELL_COMMAND:
                return "SHELL_COMMAND";
            case EXIT_REASON_APP_LAUNCH_ABORTED_BY_SYSTEM:
                return "APP_LAUNCH_ABORTED_BY_SYSTEM";
            case EXIT_REASON_TRANSITION_CANCELLED:
                return "TRANSITION_CANCELLED";
            default:
                return "unknown reason, reason int = " + exitReason;
        }
    }

    public void dump(@NonNull PrintWriter pw, String prefix) {
        pw.println(prefix + TAG);
        if (mStageCoordinator != null) {
            mStageCoordinator.dump(pw, prefix);
        }
    }

    @VisibleForTesting
    void startPendingIntent(PendingIntent intent, int userId, @Nullable Intent fillInIntent,
            @Nullable Bundle options) {
        final java.util.List<Integer> leaves = getSplitLeafTaskIds();
        if (leaves.size() > 2) {
            final int focused = leaves.stream().filter(id -> {
                final ActivityManager.RunningTaskInfo task = mTaskOrganizer.getRunningTaskInfo(id);
                return task != null && task.isFocused;
            }).findFirst().orElse(leaves.get(0));
            AppDragSlot slot = getAddBelowSlot(focused);
            if (slot == null) {
                final int companion = leaves.stream().filter(id -> id != focused)
                        .findFirst().orElse(focused);
                slot = getReplaceSplitSlot(companion);
            }
            if (slot != null
                    && startSidebarIntent(intent, userId, fillInIntent, options, slot)) return;
            try {
                intent.send(mContext, 0, fillInIntent, null, null, null, options);
            } catch (PendingIntent.CanceledException e) {
                Slog.w(TAG, "Could not launch notification", e);
            }
            return;
        }
        int position = SPLIT_POSITION_BOTTOM_OR_RIGHT;
        if (isSplitScreenVisible()) {
            ActivityManager.RunningTaskInfo right = getTaskInfo(SPLIT_POSITION_BOTTOM_OR_RIGHT);
            if (right != null && right.isFocused) position = SPLIT_POSITION_TOP_OR_LEFT;
        }
        TaskInfo other = getTaskInfo(reverseSplitPosition(position), null /* ignoreTaskToken */);
        String packageName = ComponentUtils.getPackageName(intent);
        if (other == null || other.displayId != DEFAULT_DISPLAY
                || (other.userId == userId && other.baseActivity != null
                        && other.baseActivity.getPackageName().equals(packageName)
                        && !mMultiInstanceHelpher.supportsMultiInstanceSplit(getComponent(intent),
                                userId))) {
            // Home has no companion task for this single-intent entry path.
            try {
                intent.send(mContext, 0, fillInIntent, null, null, null, options);
            } catch (PendingIntent.CanceledException e) {
                Slog.w(TAG, "Could not launch notification", e);
            }
            return;
        }
        startIntent(intent, userId, fillInIntent, position, options, null /* hideTaskToken */,
                null /* wct */, true /* forceLaunchNewTask */, DEFAULT_DISPLAY);
    }

    /**
     * The interface for calls from outside the Shell, within the host process.
     */
    @ExternalThread
    private class SplitScreenImpl implements SplitScreen {
        @Override
        public void startPendingIntent(PendingIntent intent, int userId, Intent fillInIntent,
                Bundle options) {
            mMainExecutor.execute(() -> SplitScreenController.this.startPendingIntent(
                    intent, userId, fillInIntent, options));
        }

        private final ArrayMap<SplitScreenListener, Executor> mExecutors = new ArrayMap<>();
        private final SplitScreen.SplitScreenListener mListener = new SplitScreenListener() {
            @Override
            public void onStagePositionChanged(int stage, int position) {
                for (int i = 0; i < mExecutors.size(); i++) {
                    final int index = i;
                    mExecutors.valueAt(index).execute(() -> {
                        mExecutors.keyAt(index).onStagePositionChanged(stage, position);
                    });
                }
            }

            @Override
            public void onTaskStageChanged(int taskId, int stage, boolean visible) {
                for (int i = 0; i < mExecutors.size(); i++) {
                    final int index = i;
                    mExecutors.valueAt(index).execute(() -> {
                        mExecutors.keyAt(index).onTaskStageChanged(taskId, stage, visible);
                    });
                }
            }

            @Override
            public void onSplitBoundsChangeFinished(Rect rootBounds, Rect mainBounds,
                    Rect sideBounds, boolean changed) {
                for (int i = 0; i < mExecutors.size(); i++) {
                    final int index = i;
                    mExecutors.valueAt(index).execute(() -> {
                        mExecutors.keyAt(index).onSplitBoundsChangeFinished(rootBounds, mainBounds,
                                sideBounds, changed);
                    });
                }
            }

            @Override
            public void onSplitVisibilityChanged(boolean visible) {
                for (int i = 0; i < mExecutors.size(); i++) {
                    final int index = i;
                    mExecutors.valueAt(index).execute(() -> {
                        mExecutors.keyAt(index).onSplitVisibilityChanged(visible);
                    });
                }
            }
        };

        @Override
        public void startTasks(int taskId1, @Nullable Bundle options1, int taskId2,
                @Nullable Bundle options2, int splitPosition, int snapPosition,
                @Nullable RemoteTransition remoteTransition, InstanceId instanceId) {
            mMainExecutor.execute(() -> SplitScreenController.this.startTasks(
                    taskId1, options1, taskId2, options2, splitPosition, snapPosition,
                    remoteTransition, instanceId));
        }

        @Override
        public void startSplitGroup(@NonNull SplitLaunchRequest request,
                @Nullable RemoteTransition remoteTransition, InstanceId instanceId) {
            mMainExecutor.execute(() -> SplitScreenController.this.startSplitGroup(
                    request, instanceId, remoteTransition));
        }

        @Override
        public void registerSplitScreenListener(SplitScreenListener listener, Executor executor) {
            if (mExecutors.containsKey(listener)) return;

            mMainExecutor.execute(() -> {
                if (mExecutors.size() == 0) {
                    SplitScreenController.this.registerSplitScreenListener(mListener);
                }

                mExecutors.put(listener, executor);
            });

            executor.execute(() -> {
                mStageCoordinator.sendStatusToListener(listener);
            });
        }

        @Override
        public void unregisterSplitScreenListener(SplitScreenListener listener) {
            mMainExecutor.execute(() -> {
                mExecutors.remove(listener);

                if (mExecutors.size() == 0) {
                    SplitScreenController.this.unregisterSplitScreenListener(mListener);
                }
            });
        }

        @Override
        public void registerSplitAnimationListener(@NonNull SplitInvocationListener listener,
                @NonNull Executor executor) {
            mMainExecutor.execute(() -> {
                mStageCoordinator.registerSplitAnimationListener(listener, executor);
            });
        }

        @Override
        public void onStartedGoingToSleep() {
            mMainExecutor.execute(SplitScreenController.this::onStartedGoingToSleep);
        }

        @Override
        public void onStartedWakingUp() {
            mMainExecutor.execute(SplitScreenController.this::onStartedWakingUp);
        }

        @Override
        public void goToFullscreenFromSplit() {
            mMainExecutor.execute(SplitScreenController.this::goToFullscreenFromSplit);
        }

        @Override
        public void setSplitscreenFocus(boolean leftOrTop) {
            mMainExecutor.execute(
                    () -> SplitScreenController.this.setSplitscreenFocus(leftOrTop));
        }
    }

    /**
     * The interface for calls from outside the host process.
     */
    @BinderThread
    private static class ISplitScreenImpl extends ISplitScreen.Stub
            implements ExternalInterfaceBinder {
        private SplitScreenController mController;
        private final SingleInstanceRemoteListener<SplitScreenController,
                ISplitScreenListener> mListener;
        private final SingleInstanceRemoteListener<SplitScreenController,
                ISplitSelectListener> mSelectListener;
        private final SplitScreen.SplitScreenListener mSplitScreenListener =
                new SplitScreen.SplitScreenListener() {
                    @Override
                    public void onStagePositionChanged(int stage, int position) {
                        mListener.call(l -> l.onStagePositionChanged(stage, position));
                    }

                    @Override
                    public void onTaskStageChanged(int taskId, int stage, boolean visible) {
                        mListener.call(l -> l.onTaskStageChanged(taskId, stage, visible));
                    }
                };

        private final SplitScreen.SplitSelectListener mSplitSelectListener =
                new SplitScreen.SplitSelectListener() {
                    @Override
                    public boolean onRequestEnterSplitSelect(
                            ActivityManager.RunningTaskInfo taskInfo, int splitPosition,
                            Rect taskBounds, boolean startRecents,
                            @Nullable WindowContainerTransaction withRecentsWct,
                            boolean skipHomeRevealAnimation) {
                        AtomicBoolean result = new AtomicBoolean(false);
                        mSelectListener.call(l -> {
                            l.onRequestSplitSelect(taskInfo, splitPosition, taskBounds,
                                    startRecents, withRecentsWct, skipHomeRevealAnimation);
                            // Set to true only if the request got executed
                            result.set(true);
                        });
                        return result.get();
                    }
                };

        public ISplitScreenImpl(SplitScreenController controller) {
            mController = controller;
            mListener = new SingleInstanceRemoteListener<>(controller,
                    c -> c.registerSplitScreenListener(mSplitScreenListener),
                    c -> c.unregisterSplitScreenListener(mSplitScreenListener));
            mSelectListener = new SingleInstanceRemoteListener<>(controller,
                    c -> c.registerSplitSelectListener(mSplitSelectListener),
                    c -> c.unregisterSplitSelectListener(mSplitSelectListener));
        }

        /**
         * Invalidates this instance, preventing future calls from updating the controller.
         */
        @Override
        public void invalidate() {
            mController = null;
            // Unregister the listeners to ensure any binder death recipients are unlinked
            mListener.unregister();
            mSelectListener.unregister();
        }

        @Override
        public void registerSplitScreenListener(ISplitScreenListener listener) {
            executeRemoteCallWithTaskPermission(mController, "registerSplitScreenListener",
                    (controller) -> mListener.register(listener));
        }

        @Override
        public void unregisterSplitScreenListener(ISplitScreenListener listener) {
            executeRemoteCallWithTaskPermission(mController, "unregisterSplitScreenListener",
                    (controller) -> mListener.unregister());
        }

        @Override
        public void registerSplitSelectListener(ISplitSelectListener listener) {
            executeRemoteCallWithTaskPermission(mController, "registerSplitSelectListener",
                    (controller) -> mSelectListener.register(listener));
        }

        @Override
        public void unregisterSplitSelectListener(ISplitSelectListener listener) {
            executeRemoteCallWithTaskPermission(mController, "unregisterSplitSelectListener",
                    (controller) -> mSelectListener.unregister());
        }

        @Override
        public void exitSplitScreen(int toTopTaskId) {
            executeRemoteCallWithTaskPermission(mController, "exitSplitScreen",
                    (controller) -> controller.exitSplitScreen(toTopTaskId, EXIT_REASON_UNKNOWN));
        }

        @Override
        public void exitSplitScreenOnHide(boolean exitSplitScreenOnHide) {
            executeRemoteCallWithTaskPermission(mController, "exitSplitScreenOnHide",
                    (controller) -> controller.exitSplitScreenOnHide(exitSplitScreenOnHide));
        }

        @Override
        public void startTask(int taskId, int position, @Nullable Bundle options) {
            executeRemoteCallWithTaskPermission(mController, "startTask",
                    (controller) -> controller.startTask(taskId, position, options,
                            null /* hideTaskToken */));
        }

        @Override
        public void startMultiSplitGroup(SplitGroupLaunch launch, @Nullable RemoteTransition remoteTransition,
                InstanceId instanceId) {
            executeRemoteCallWithTaskPermission(mController, "startMultiSplitGroup",
                    controller -> controller.mStageCoordinator.startMultiSplitGroup(launch,
                            remoteTransition, instanceId, controller.mMultiInstanceHelpher));
        }

        @Override
        public void startTasks(int taskId1, @Nullable Bundle options1, int taskId2,
                @Nullable Bundle options2, @SplitPosition int splitPosition,
                @PersistentSnapPosition int snapPosition,
                @Nullable RemoteTransition remoteTransition, InstanceId instanceId) {
            executeRemoteCallWithTaskPermission(mController, "startTasks",
                    (controller) -> controller.startTasks(taskId1, options1,
                            taskId2, options2, splitPosition, snapPosition, remoteTransition,
                            instanceId));
        }

        @Override
        public void startIntentAndTask(PendingIntent pendingIntent, int userId1,
                @Nullable Bundle options1, int taskId, @Nullable Bundle options2,
                @SplitPosition int splitPosition, @PersistentSnapPosition int snapPosition,
                @Nullable RemoteTransition remoteTransition, InstanceId instanceId) {
            executeRemoteCallWithTaskPermission(mController, "startIntentAndTask",
                    (controller) -> controller.startIntentAndTask(pendingIntent, userId1, options1,
                            taskId, options2, splitPosition, snapPosition, remoteTransition,
                            instanceId));
        }

        @Override
        public void startShortcutAndTask(ShortcutInfo shortcutInfo, @Nullable Bundle options1,
                int taskId, @Nullable Bundle options2, @SplitPosition int splitPosition,
                @PersistentSnapPosition int snapPosition,
                @Nullable RemoteTransition remoteTransition, InstanceId instanceId) {
            executeRemoteCallWithTaskPermission(mController, "startShortcutAndTask",
                    (controller) -> controller.startShortcutAndTask(shortcutInfo, options1, taskId,
                            options2, splitPosition, snapPosition, remoteTransition, instanceId));
        }

        @Override
        public void startIntents(PendingIntent pendingIntent1, int userId1,
                @Nullable ShortcutInfo shortcutInfo1, @Nullable Bundle options1,
                PendingIntent pendingIntent2, int userId2, @Nullable ShortcutInfo shortcutInfo2,
                @Nullable Bundle options2, @SplitPosition int splitPosition,
                @PersistentSnapPosition int snapPosition,
                @Nullable RemoteTransition remoteTransition, InstanceId instanceId) {
            executeRemoteCallWithTaskPermission(mController, "startIntents",
                    (controller) ->
                            controller.startIntents(pendingIntent1, userId1, shortcutInfo1,
                                    options1, pendingIntent2, userId2, shortcutInfo2, options2,
                                    splitPosition, snapPosition, remoteTransition, instanceId)
            );
        }

        @Override
        public void startShortcut(String packageName, String shortcutId, int position,
                @Nullable Bundle options, UserHandle user, InstanceId instanceId) {
            executeRemoteCallWithTaskPermission(mController, "startShortcut",
                    (controller) -> controller.startShortcut(packageName, shortcutId, position,
                            options, user, instanceId));
        }

        @Override
        public void startIntent(PendingIntent intent, int userId, Intent fillInIntent, int position,
                @Nullable Bundle options, InstanceId instanceId) {
            executeRemoteCallWithTaskPermission(mController, "startIntent",
                    (controller) -> controller.startIntentWithInstanceId(intent, userId,
                            fillInIntent, position, options, instanceId));
        }

        @Override
        public void switchSplitPosition() {
            executeRemoteCallWithTaskPermission(mController, "switchSplitPosition",
                    (controller) -> controller.switchSplitPosition("remoteCall"));
        }

        @Override
        public void startSplitGroup(SplitLaunchRequest request,
                @Nullable RemoteTransition remoteTransition, InstanceId instanceId) {
            executeRemoteCallWithTaskPermission(mController, "startSplitGroup",
                    (controller) -> controller.startSplitGroup(request, instanceId,
                            remoteTransition));
        }
    }
}
