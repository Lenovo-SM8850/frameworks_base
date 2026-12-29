/*
 * Copyright (C) 2023 The Android Open Source Project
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

package com.android.wm.shell.desktopmode;

import static android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN;
import static android.app.WindowConfiguration.WINDOWING_MODE_MULTI_WINDOW;
import static android.view.Display.DEFAULT_DISPLAY;

import static com.android.internal.policy.SystemBarUtils.getDesktopViewAppHeaderHeightPx;
import static com.android.window.flags.Flags.initVisualIndicatorRegionsForLargeTablets;
import static com.android.wm.shell.desktopmode.DesktopModeVisualIndicator.IndicatorType.NO_INDICATOR;
import static com.android.wm.shell.desktopmode.DesktopModeVisualIndicator.IndicatorType.TO_BUBBLE_LEFT_INDICATOR;
import static com.android.wm.shell.desktopmode.DesktopModeVisualIndicator.IndicatorType.TO_BUBBLE_RIGHT_INDICATOR;
import static com.android.wm.shell.desktopmode.DesktopModeVisualIndicator.IndicatorType.TO_DESKTOP_INDICATOR;
import static com.android.wm.shell.desktopmode.DesktopModeVisualIndicator.IndicatorType.TO_FULLSCREEN_INDICATOR;
import static com.android.wm.shell.desktopmode.DesktopModeVisualIndicator.IndicatorType.TO_MINI_INDICATOR;
import static com.android.wm.shell.desktopmode.DesktopModeVisualIndicator.IndicatorType.TO_SPLIT_LEFT_INDICATOR;
import static com.android.wm.shell.desktopmode.DesktopModeVisualIndicator.IndicatorType.TO_SPLIT_RIGHT_INDICATOR;
import static com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_DESKTOP_MODE;
import static com.android.wm.shell.shared.ShellSharedConstants.SMALL_TABLET_MAX_EDGE_DP;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.ActivityManager;
import android.content.Context;
import android.graphics.PointF;
import android.graphics.Rect;
import android.graphics.Region;
import android.os.VibrationAttributes;
import android.os.Vibrator;
import android.util.Pair;
import android.view.Display;
import android.view.HapticFeedbackConstants;
import android.view.SurfaceControl;
import android.window.DesktopExperienceFlags;

import androidx.annotation.VisibleForTesting;

import com.android.internal.policy.SystemBarUtils;
import com.android.internal.protolog.ProtoLog;
import com.android.wm.shell.R;
import com.android.wm.shell.RootTaskDisplayAreaOrganizer;
import com.android.wm.shell.common.DisplayController;
import com.android.wm.shell.common.DisplayLayout;
import com.android.wm.shell.common.ShellExecutor;
import com.android.wm.shell.common.SyncTransactionQueue;
import com.android.wm.shell.common.split.SplitScreenUtils;
import com.android.wm.shell.pinnedlayer.phone.FloatingMiniController;
import com.android.wm.shell.pinnedlayer.phone.FloatingMiniState;
import com.android.wm.shell.shared.annotations.ShellDesktopThread;
import com.android.wm.shell.shared.annotations.ShellMainThread;
import com.android.wm.shell.shared.bubbles.BubbleDropTargetBoundsProvider;
import com.android.wm.shell.shared.bubbles.BubbleFeatureConfig;
import com.android.wm.shell.shared.bubbles.BubbleFlagHelper;
import com.android.wm.shell.shared.desktopmode.DesktopState;
import com.android.wm.shell.windowdecor.FloatingTargetFeedback;
import com.android.wm.shell.windowdecor.tiling.SnapEventHandler;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

import kotlin.Unit;

/**
 * Animated visual indicator for Desktop Mode windowing transitions.
 */
public class DesktopModeVisualIndicator {
    private static final String TAG = "DesktopModeVisualIndicator";
    public enum IndicatorType {
        /** To be used when we don't want to indicate any transition */
        NO_INDICATOR,
        /** Indicates impending transition into a floating window */
        TO_DESKTOP_INDICATOR,
        /** Indicates impending transition into fullscreen */
        TO_FULLSCREEN_INDICATOR,
        /** Indicates impending transition into split select on the left side */
        TO_SPLIT_LEFT_INDICATOR,
        /** Indicates impending transition into split select on the right side */
        TO_SPLIT_RIGHT_INDICATOR,
        /** Indicates impending transition into bubble on the left side */
        TO_BUBBLE_LEFT_INDICATOR,
        /** Indicates impending transition into bubble on the right side */
        TO_BUBBLE_RIGHT_INDICATOR,
        /** Indicates impending transition into a mini window at {@link #getMiniCorner()} */
        TO_MINI_INDICATOR
    }

    /**
     * The conditions surrounding the drag event that led to the indicator's creation.
     */
    public enum DragStartState {
        /** The indicator is resulting from a freeform task drag. */
        FROM_FREEFORM,
        /** The indicator is resulting from a split screen task drag */
        FROM_SPLIT,
        /** The indicator is resulting from a fullscreen task drag */
        FROM_FULLSCREEN,
        /** The indicator is resulting from an Intent generated during a drag-and-drop event */
        DRAGGED_INTENT;

        /**
         * Get the {@link DragStartState} of a drag event based on the windowing mode of the task.
         * Note that DRAGGED_INTENT will be specified by the caller if needed and not returned
         * here.
         */
        public static DesktopModeVisualIndicator.DragStartState getDragStartState(
                ActivityManager.RunningTaskInfo taskInfo
        ) {
            if (taskInfo.getWindowingMode() == WINDOWING_MODE_FULLSCREEN) {
                return FROM_FULLSCREEN;
            } else if (taskInfo.getWindowingMode() == WINDOWING_MODE_MULTI_WINDOW) {
                return FROM_SPLIT;
            } else if (taskInfo.isFreeform()) {
                return FROM_FREEFORM;
            } else {
                return null;
            }
        }

        private static boolean isDragToDesktopStartState(DragStartState startState) {
            return startState == FROM_FULLSCREEN || startState == FROM_SPLIT;
        }
    }

    private final VisualIndicatorViewContainer mVisualIndicatorViewContainer;

    private final Context mContext;
    private final DisplayController mDisplayController;

    // Display of current indicator view.
    private final int mDisplayId;

    private final ActivityManager.RunningTaskInfo mTaskInfo;
    private IndicatorType mCurrentType;
    private final DragStartState mDragStartState;
    private final SnapEventHandler mSnapEventHandler;
    private final BubbleFeatureConfig mBubbleFeatureConfig;

    private final boolean mUseSmallTabletRegions;
    private boolean mIsReleased = false;
    /**
     * Ordered list of {@link Region} zones that we will match an input coordinate against.
     * List is traversed from first to last element. The first rect that contains the input event
     * will be used and the matching {@link IndicatorType} is returned.
     * Empty rect matches all.
     */
    private final List<Pair<Region, IndicatorType>> mSortedRegions;

    @Nullable
    private Function<FloatingMiniState.Corner, FloatingMiniController.DragTarget> mMiniTargets;
    // Mini destinations do not change during one drag; null values mark unavailable corners.
    private final EnumMap<FloatingMiniState.Corner, FloatingMiniController.DragTarget>
            mMiniTargetCache = new EnumMap<>(FloatingMiniState.Corner.class);
    @Nullable
    private FloatingMiniController.DragTarget mMiniCandidate;
    @Nullable
    private FloatingMiniState.Corner mMiniCorner;
    // Cues entering a zone or mini corner; the indicator has no window to give view haptics.
    private final FloatingTargetFeedback mZoneFeedback = new FloatingTargetFeedback(
            FloatingTargetFeedback.REENTRY_QUIET_MS);

    public DesktopModeVisualIndicator(@ShellDesktopThread ShellExecutor desktopExecutor,
            @ShellMainThread ShellExecutor mainExecutor,
            SyncTransactionQueue syncQueue,
            ActivityManager.RunningTaskInfo taskInfo, DisplayController displayController,
            Context context, SurfaceControl taskSurface,
            RootTaskDisplayAreaOrganizer taskDisplayAreaOrganizer,
            DragStartState dragStartState,
            @Nullable BubbleDropTargetBoundsProvider bubbleBoundsProvider,
            BubbleFeatureConfig bubbleFeatureConfig,
            SnapEventHandler snapEventHandler, int displayId) {
        this(desktopExecutor, mainExecutor, syncQueue, taskInfo, displayController, context,
                taskSurface, taskDisplayAreaOrganizer, dragStartState, bubbleBoundsProvider,
                bubbleFeatureConfig, snapEventHandler, useSmallTabletRegions(
                        DesktopState.fromContext(context), displayController, displayId),
                isLeftRightSplit(context, displayController, displayId), displayId);
    }

    @VisibleForTesting
    DesktopModeVisualIndicator(@ShellDesktopThread ShellExecutor desktopExecutor,
            @ShellMainThread ShellExecutor mainExecutor,
            SyncTransactionQueue syncQueue,
            ActivityManager.RunningTaskInfo taskInfo, DisplayController displayController,
            Context context, SurfaceControl taskSurface,
            RootTaskDisplayAreaOrganizer taskDisplayAreaOrganizer,
            DragStartState dragStartState,
            @Nullable BubbleDropTargetBoundsProvider bubbleBoundsProvider,
            BubbleFeatureConfig bubbleFeatureConfig,
            SnapEventHandler snapEventHandler,
            boolean useSmallTabletRegions,
            boolean isLeftRightSplit, int displayId) {
        SurfaceControl.Builder builder = new SurfaceControl.Builder();
        if (!DragStartState.isDragToDesktopStartState(dragStartState)) {
            // In the DragToDesktop transition we attach the indicator to the transition root once
            // that is available - for all other cases attach the indicator here.
            taskDisplayAreaOrganizer.attachToDisplayArea(displayId, builder);
        }
        mVisualIndicatorViewContainer = new VisualIndicatorViewContainer(
                desktopExecutor,
                mainExecutor, builder, syncQueue, bubbleBoundsProvider, snapEventHandler);
        mVisualIndicatorViewContainer.setTopBottomSplit(
                previewsTopBottomSplit(dragStartState, isLeftRightSplit));
        mDisplayId = displayId;
        mTaskInfo = taskInfo;
        mDisplayController = displayController;
        mContext = context;
        mCurrentType = NO_INDICATOR;
        mDragStartState = dragStartState;
        mSnapEventHandler = snapEventHandler;
        mBubbleFeatureConfig = bubbleFeatureConfig;
        Display display = mDisplayController.getDisplay(mDisplayId);
        DisplayLayout displayLayout = mDisplayController.getDisplayLayout(mDisplayId);
        mVisualIndicatorViewContainer.createView(
                mContext,
                display,
                displayLayout,
                taskInfo,
                taskSurface,
                !DragStartState
                        .isDragToDesktopStartState(dragStartState) /* shouldShowIndicatorAtStart= */
        );

        mUseSmallTabletRegions = useSmallTabletRegions;

        if (useSmallTabletRegions) {
            mSortedRegions = initSmallTabletRegions(Objects.requireNonNull(displayLayout),
                    isLeftRightSplit);
        } else {
            if (initVisualIndicatorRegionsForLargeTablets()) {
                mSortedRegions = initLargeTabletRegions(Objects.requireNonNull(displayLayout));
            } else {
                mSortedRegions = Collections.emptyList();
            }
        }
    }

    @VisibleForTesting
    static boolean useSmallTabletRegions(DesktopState desktopState,
            DisplayController displayController, int displayId) {
        if (!desktopState.overridesShowAppHandle()) {
            // Small tablet regions can only be enabled only when app handle is shown
            return false;
        }
        final boolean desktopSupported = desktopState.isDesktopModeSupportedOnDisplay(displayId);
        if (!desktopSupported) {
            return true;
        }
        Display display = displayController.getDisplay(displayId);
        DisplayLayout displayLayout = displayController.getDisplayLayout(displayId);
        if (displayLayout == null) return false;
        return displayLayout.pxToDp(display.getMaximumSizeDimension()) < SMALL_TABLET_MAX_EDGE_DP;
    }

    @VisibleForTesting
    static boolean isLeftRightSplit(Context context, DisplayController displayController,
            int displayId) {
        DisplayLayout layout = displayController.getDisplayLayout(displayId);
        // Same rule as SplitLayout: a square display counts as landscape.
        boolean landscape = layout != null && layout.width() >= layout.height();
        boolean leftRightSplitInPortrait = SplitScreenUtils.allowLeftRightSplitInPortrait(
                context.getResources());
        return SplitScreenUtils.isLeftRightSplit(leftRightSplitInPortrait,
                SplitScreenUtils.isLargeScreen(context.getResources().getConfiguration()),
                landscape, displayId);
    }

    /** Handle drags preview the halves splitting will use; desktop snap stays left and right. */
    @VisibleForTesting
    static boolean previewsTopBottomSplit(DragStartState startState, boolean isLeftRightSplit) {
        return DragStartState.isDragToDesktopStartState(startState) && !isLeftRightSplit;
    }

    /** Enables mini corner zones for app handle drags; the provider returns null to skip one. */
    void setMiniTargetProvider(@Nullable Function<FloatingMiniState.Corner,
            FloatingMiniController.DragTarget> provider) {
        mMiniTargets = provider;
        mMiniTargetCache.clear();
    }

    /** The corner of the shown {@link IndicatorType#TO_MINI_INDICATOR}, or null. */
    @Nullable
    FloatingMiniState.Corner getMiniCorner() {
        return mCurrentType == TO_MINI_INDICATOR ? mMiniCorner : null;
    }

    /** Start the fade out animation, running the callback on the main thread once it is done. */
    public void fadeOutIndicator(
            @NonNull Runnable callback) {
        mVisualIndicatorViewContainer.fadeOutIndicator(
                mDisplayController.getDisplayLayout(mDisplayId), mCurrentType, callback,
                mDisplayId, mSnapEventHandler
        );
    }

    /** Forget the zone entered by an earlier drag, so the next drag cues its first zone. */
    void resetZoneFeedback() {
        mZoneFeedback.reset();
    }

    /** Release the visual indicator view and its viewhost. */
    public void releaseVisualIndicator() {
        mIsReleased = true;
        mZoneFeedback.reset();
        mVisualIndicatorViewContainer.releaseVisualIndicator();
    }

    /** Shows and reparent the visual indicator to {@code newParent}. */
    public void reparentAndShowLeash(SurfaceControl.Transaction t, SurfaceControl newParent) {
        mVisualIndicatorViewContainer.reparentAndShowLeash(t, newParent);
    }

    /** Start the fade-in animation. */
    public void fadeInIndicator() {
        if (mCurrentType == NO_INDICATOR) return;
        mVisualIndicatorViewContainer.fadeInIndicator(
                mDisplayController.getDisplayLayout(mDisplayId), mCurrentType,
                mDisplayId);
    }

    /**
     * Based on the coordinates of the current drag event, determine which indicator type we should
     * display, including no visible indicator, and update the indicator.
     */
    @NonNull
    IndicatorType updateIndicatorType(PointF inputCoordinates) {
        return updateIndicatorType(inputCoordinates, true);
    }

    /**
     * Like {@link #updateIndicatorType(PointF)}; {@code feedback} false follows the zone
     * without a cue, for updates that do not come from a drag move.
     */
    @NonNull
    IndicatorType updateIndicatorType(PointF inputCoordinates, boolean feedback) {
        final IndicatorType result = calculateIndicatorType(inputCoordinates);
        updateIndicatorWithType(result, feedback);
        return result;
    }

    /**
     * Based on the coordinates of the current drag event, determine which indicator type we should
     * display, including no visible indicator.
     */
    @NonNull
    IndicatorType calculateIndicatorType(PointF inputCoordinates) {
        if (mTaskInfo.displayId != mDisplayId
                && !com.android.window.flags.Flags.enableCrossDisplaySnapSupport()) {
            return NO_INDICATOR;
        }
        final IndicatorType result;
        if (mUseSmallTabletRegions) {
            result = getIndicatorFromSortedRegions(inputCoordinates);
        } else {
            result = getIndicatorLargeTablet(inputCoordinates);
        }
        return result;
    }

    /**
     * Update the indicator based on IndicatorType.
     */
    @NonNull
    void updateIndicatorWithType(IndicatorType type) {
        updateIndicatorWithType(type, true);
    }

    private void updateIndicatorWithType(IndicatorType type, boolean feedback) {
        if (mTaskInfo.displayId != mDisplayId
                && !com.android.window.flags.Flags.enableCrossDisplaySnapSupport()) {
            type = NO_INDICATOR;
        }
        if (!mIsReleased && mDragStartState != DragStartState.DRAGGED_INTENT) {
            if (type == TO_MINI_INDICATOR) {
                final FloatingMiniController.DragTarget target = mMiniCandidate;
                mMiniCorner = target != null ? target.getCorner() : null;
                mVisualIndicatorViewContainer.setMiniTarget(
                        target != null ? target.getBounds() : null,
                        target != null ? target.getRadius() : 0f);
            }
            if (!mUseSmallTabletRegions && DragStartState.isDragToDesktopStartState(
                    mDragStartState)) {
                final Object zone = type == NO_INDICATOR ? null
                        : (type == TO_MINI_INDICATOR && mMiniCorner != null ? mMiniCorner : type);
                mZoneFeedback.update(zone, feedback, () -> {
                    final Vibrator vibrator = mContext.getSystemService(Vibrator.class);
                    if (vibrator != null) {
                        vibrator.performHapticFeedback(HapticFeedbackConstants.SEGMENT_TICK,
                                VibrationAttributes.USAGE_TOUCH, "handle drop zone", 0, 0);
                    }
                    return Unit.INSTANCE;
                });
            }
            mVisualIndicatorViewContainer.transitionIndicator(
                    mDisplayId, mDisplayController, mCurrentType, type
            );
            mCurrentType = type;
        }
    }

    @VisibleForTesting
    IndicatorType getCurrentType() {
        return mCurrentType;
    }

    @NonNull
    private IndicatorType getIndicatorLargeTablet(PointF inputCoordinates) {
        final DisplayLayout layout =
                Objects.requireNonNull(mDisplayController.getDisplayLayout(mDisplayId));
        if (DragStartState.isDragToDesktopStartState(mDragStartState)) {
            return getHandleDropIndicator(mDisplayId, layout, inputCoordinates);
        }
        // Because drags in freeform use task position for indicator calculation, we need to
        // account for the possibility of the task going off the top of the screen by captionHeight
        final int captionHeight = getDesktopViewAppHeaderHeightPx(mContext);
        final int transitionAreaTop = getTransitionAreaTop(captionHeight);
        if (initVisualIndicatorRegionsForLargeTablets()) {
            if (isSplitAllowedOnDisplay(mDisplayId)) {
                // For task in DEFAULT_DISPLAY, or when NON_DEFAULT_DISPLAY_SPLIT_BUGFIX is enabled,
                // Perform a quick check first: any input off the left edge of the display should be
                // split left, and split right for the right edge. This is universal across all drag
                // event types.
                if (inputCoordinates.x < 0 && inputCoordinates.y >= transitionAreaTop) {
                    ProtoLog.d(WM_SHELL_DESKTOP_MODE,
                            "%s: %s input coords: %s transitionAreaTop %d",
                            TAG,
                            TO_SPLIT_LEFT_INDICATOR,
                            inputCoordinates,
                            transitionAreaTop);
                    return TO_SPLIT_LEFT_INDICATOR;
                }
                if (inputCoordinates.x > layout.width()
                        && inputCoordinates.y >= transitionAreaTop) {
                    ProtoLog.d(WM_SHELL_DESKTOP_MODE,
                            "%s: %s input coords: %s layout width: %d transitionAreaTop %d",
                            TAG,
                            TO_SPLIT_RIGHT_INDICATOR,
                            inputCoordinates,
                            layout.width(),
                            transitionAreaTop);
                    return TO_SPLIT_RIGHT_INDICATOR;
                }
            }
            return getIndicatorFromSortedRegions(inputCoordinates);
        }

        // If we are in freeform, we don't want a visible indicator in the "freeform" drag zone.
        // In drags not originating on a freeform caption, we should default to a TO_DESKTOP
        // indicator.
        IndicatorType result = mDragStartState == DragStartState.FROM_FREEFORM
                    ? NO_INDICATOR
                    : TO_DESKTOP_INDICATOR;
        final int transitionAreaWidth = mContext.getResources().getDimensionPixelSize(
                com.android.wm.shell.R.dimen.desktop_mode_transition_region_thickness);
        if (isSplitAllowedOnDisplay(mDisplayId)) {
            // For task in DEFAULT_DISPLAY, or when NON_DEFAULT_DISPLAY_SPLIT_BUGFIX is enabled,
            // Perform a quick check first: any input off the left edge of the display should be
            // split left, and split right for the right edge. This is universal across all drag
            // event types.
            if (inputCoordinates.x < 0 && inputCoordinates.y >= transitionAreaTop) {
                return TO_SPLIT_LEFT_INDICATOR;
            }
            if (inputCoordinates.x > layout.width() && inputCoordinates.y >= transitionAreaTop) {
                return TO_SPLIT_RIGHT_INDICATOR;
            }
        }
        final Region fullscreenRegion = calculateFullscreenRegion(layout);
        final Region splitLeftRegion =
                calculateSplitLeftRegion(layout, transitionAreaWidth, captionHeight);
        final Region splitRightRegion =
                calculateSplitRightRegion(layout, transitionAreaWidth, captionHeight);

        final int x = (int) inputCoordinates.x;
        final int y = (int) inputCoordinates.y;
        if (fullscreenRegion.contains(x, y)) {
            result = TO_FULLSCREEN_INDICATOR;
        }
        if (isSplitAllowedOnDisplay(mDisplayId)) {
            if (splitLeftRegion.contains(x, y)) {
                result = TO_SPLIT_LEFT_INDICATOR;
            }
            if (splitRightRegion.contains(x, y)) {
                result = TO_SPLIT_RIGHT_INDICATOR;
            }
        }

        if (BubbleFlagHelper.enableBubbleToFullscreen()
                && mBubbleFeatureConfig.areAppBubblesSupported()
                && mDragStartState == DragStartState.FROM_FULLSCREEN) {
            if (calculateBubbleLeftRegion(layout).contains(x, y)) {
                result = TO_BUBBLE_LEFT_INDICATOR;
            } else if (calculateBubbleRightRegion(layout).contains(x, y)) {
                result = TO_BUBBLE_RIGHT_INDICATOR;
            }
        }
        return result;
    }

    /** Zones of an app handle dragged out of a fullscreen or split task, by pointer position. */
    @NonNull
    private IndicatorType getHandleDropIndicator(int displayId, DisplayLayout layout,
            PointF inputCoordinates) {
        final HandleDropZones.Sizes sizes = HandleDropZones.sizes(layout.width(), layout.height(),
                mContext.getResources().getDimensionPixelSize(R.dimen.handle_zone_corner),
                mContext.getResources().getDimensionPixelSize(R.dimen.handle_zone_split_edge));
        final boolean split = isSplitAllowedOnDisplay(displayId);
        final int top = 2 * layout.stableInsets().top;
        HandleDropZones.Target target = HandleDropZones.pick(inputCoordinates.x,
                inputCoordinates.y, layout.width(), layout.height(), top, sizes, split,
                mMiniTargets != null);
        mMiniCandidate = null;
        if (target.getZone() == HandleDropZones.Zone.MINI) {
            mMiniCandidate = getMiniTarget(target.getCorner());
            if (mMiniCandidate == null) {
                target = HandleDropZones.pick(inputCoordinates.x, inputCoordinates.y,
                        layout.width(), layout.height(), top, sizes, split, false);
            }
        }
        // MINI here always has a mini destination; it wins over the bubble regions.
        if (target.getZone() == HandleDropZones.Zone.MINI) return TO_MINI_INDICATOR;
        if (BubbleFlagHelper.enableBubbleToFullscreen()
                && mBubbleFeatureConfig.areAppBubblesSupported()
                && mDragStartState == DragStartState.FROM_FULLSCREEN) {
            final int x = (int) inputCoordinates.x;
            final int y = (int) inputCoordinates.y;
            if (calculateBubbleLeftRegion(layout).contains(x, y)) {
                return TO_BUBBLE_LEFT_INDICATOR;
            } else if (calculateBubbleRightRegion(layout).contains(x, y)) {
                return TO_BUBBLE_RIGHT_INDICATOR;
            }
        }
        return switch (target.getZone()) {
            case MINI -> TO_MINI_INDICATOR;
            case FULLSCREEN -> TO_FULLSCREEN_INDICATOR;
            case SPLIT_LEFT -> TO_SPLIT_LEFT_INDICATOR;
            case SPLIT_RIGHT -> TO_SPLIT_RIGHT_INDICATOR;
            case FLOATING -> TO_DESKTOP_INDICATOR;
        };
    }

    @Nullable
    private FloatingMiniController.DragTarget getMiniTarget(FloatingMiniState.Corner corner) {
        if (mMiniTargets == null || corner == null) return null;
        if (!mMiniTargetCache.containsKey(corner)) {
            mMiniTargetCache.put(corner, mMiniTargets.apply(corner));
        }
        return mMiniTargetCache.get(corner);
    }

    @NonNull
    private IndicatorType getIndicatorFromSortedRegions(PointF inputCoordinates) {
        for (Pair<Region, IndicatorType> region : mSortedRegions) {
            if (region.first.isEmpty()) {
                // empty rect matches all
                ProtoLog.d(WM_SHELL_DESKTOP_MODE,
                        "%s %s: empty region input coords: %s",
                        TAG,
                        region.second,
                        inputCoordinates);
                return region.second;
            }
            if (region.first.contains((int) inputCoordinates.x, (int) inputCoordinates.y)) {
                ProtoLog.d(WM_SHELL_DESKTOP_MODE,
                        "%s %s: region %s input coords: %s",
                        TAG,
                        region.second,
                        region.first,
                        inputCoordinates);
                return region.second;
            }
        }
        return NO_INDICATOR;
    }

    /**
     * Returns the [DragStartState] of the visual indicator.
     */
    DragStartState getDragStartState() {
        return mDragStartState;
    }

    /**
     * Returns the target display ID of the visual indicator.
     */
    int getDisplayId() {
        return mDisplayId;
    }

    @VisibleForTesting
    Region calculateFullscreenRegion(DisplayLayout layout) {
        final Region region = new Region();
        int transitionHeight = mDragStartState == DragStartState.FROM_FREEFORM
                || mDragStartState == DragStartState.DRAGGED_INTENT
                ? SystemBarUtils.getStatusBarHeight(mContext)
                : 2 * layout.stableInsets().top;
        // A Rect at the top of the screen that takes up the center 40%.
        if (mDragStartState == DragStartState.FROM_FREEFORM) {
            final float toFullscreenScale = mContext.getResources().getFloat(
                    R.dimen.desktop_mode_fullscreen_region_scale);
            final float toFullscreenWidth = (layout.width() * toFullscreenScale);
            region.union(new Rect((int) ((layout.width() / 2f) - (toFullscreenWidth / 2f)),
                    Short.MIN_VALUE,
                    (int) ((layout.width() / 2f) + (toFullscreenWidth / 2f)),
                    transitionHeight));
        }
        // A screen-wide Rect if the task is in fullscreen, split, or a dragged intent.
        if (mDragStartState == DragStartState.FROM_FULLSCREEN
                || mDragStartState == DragStartState.FROM_SPLIT
                || mDragStartState == DragStartState.DRAGGED_INTENT
        ) {
            region.union(new Rect(0,
                    Short.MIN_VALUE,
                    layout.width(),
                    transitionHeight));
        }
        return region;
    }

    @VisibleForTesting
    Region calculateSplitLeftRegion(
            DisplayLayout layout, int transitionEdgeWidth, int captionHeight) {
        return new Region(
                0, getTransitionAreaTop(captionHeight), transitionEdgeWidth, layout.height());
    }

    @VisibleForTesting
    Region calculateSplitRightRegion(
            DisplayLayout layout, int transitionEdgeWidth, int captionHeight) {
        return new Region(
                layout.width() - transitionEdgeWidth,
                getTransitionAreaTop(captionHeight),
                layout.width(),
                layout.height());
    }

    @VisibleForTesting
    Region calculateBubbleLeftRegion(DisplayLayout layout) {
        int regionSize = getBubbleRegionSize();
        return new Region(0, layout.height() - regionSize, regionSize, layout.height());
    }

    @VisibleForTesting
    Region calculateBubbleRightRegion(DisplayLayout layout) {
        int regionSize = getBubbleRegionSize();
        return new Region(layout.width() - regionSize, layout.height() - regionSize,
                layout.width(), layout.height());
    }

    private int getBubbleRegionSize() {
        int resId = mUseSmallTabletRegions
                ? com.android.wm.shell.shared.R.dimen.drag_zone_bubble_fold
                : com.android.wm.shell.shared.R.dimen.drag_zone_bubble_tablet;
        return mContext.getResources().getDimensionPixelSize(resId);
    }

    @VisibleForTesting
    Rect getIndicatorBounds() {
        return mVisualIndicatorViewContainer.getIndicatorBounds();
    }

    private List<Pair<Region, IndicatorType>> initSmallTabletRegions(DisplayLayout layout,
            boolean isLeftRightSplit) {
        return switch (mDragStartState) {
            case FROM_FULLSCREEN -> initSmallTabletRegionsFromFullscreen(layout, isLeftRightSplit);
            case FROM_SPLIT -> initSmallTabletRegionsFromSplit(layout, isLeftRightSplit);
            default -> Collections.emptyList();
        };
    }

    private List<Pair<Region, IndicatorType>> initSmallTabletRegionsFromFullscreen(
            DisplayLayout layout, boolean isLeftRightSplit) {

        List<Pair<Region, IndicatorType>> result = new ArrayList<>();
        if (BubbleFlagHelper.enableBubbleToFullscreen()
                && mBubbleFeatureConfig.areAppBubblesSupported()) {
            result.add(new Pair<>(calculateBubbleLeftRegion(layout),
                    TO_BUBBLE_LEFT_INDICATOR));
            result.add(new Pair<>(calculateBubbleRightRegion(layout),
                    TO_BUBBLE_RIGHT_INDICATOR));
        }

        if (isSplitAllowedOnDisplay(mDisplayId) && isLeftRightSplit) {
            int splitRegionWidth = mContext.getResources().getDimensionPixelSize(
                    com.android.wm.shell.shared.R.dimen.drag_zone_h_split_from_app_width_fold);
            result.add(new Pair<>(calculateSplitLeftRegion(layout, splitRegionWidth,
                    /* captionHeight= */ 0), TO_SPLIT_LEFT_INDICATOR));
            result.add(new Pair<>(calculateSplitRightRegion(layout, splitRegionWidth,
                    /* captionHeight= */ 0), TO_SPLIT_RIGHT_INDICATOR));
        }

        // TODO(b/401352409): add support for top/bottom split zones
        // default to fullscreen
        result.add(new Pair<>(new Region(), TO_FULLSCREEN_INDICATOR));
        return result;
    }

    private List<Pair<Region, IndicatorType>> initSmallTabletRegionsFromSplit(DisplayLayout layout,
            boolean isLeftRightSplit) {
        if (!isLeftRightSplit) {
            // Dragging a top/bottom split is not supported on small tablets
            return Collections.emptyList();
        }

        List<Pair<Region, IndicatorType>> result = new ArrayList<>();
        if (BubbleFlagHelper.enableBubbleAnything()
                && mBubbleFeatureConfig.areAppBubblesSupported()) {
            result.add(new Pair<>(calculateBubbleLeftRegion(layout),
                    TO_BUBBLE_LEFT_INDICATOR));
            result.add(new Pair<>(calculateBubbleRightRegion(layout),
                    TO_BUBBLE_RIGHT_INDICATOR));
        }

        int splitRegionWidth = mContext.getResources().getDimensionPixelSize(
                com.android.wm.shell.shared.R.dimen.drag_zone_h_split_from_app_width_fold);
        result.add(new Pair<>(calculateSplitLeftRegion(layout, splitRegionWidth,
                /* captionHeight= */ 0), TO_SPLIT_LEFT_INDICATOR));
        result.add(new Pair<>(calculateSplitRightRegion(layout, splitRegionWidth,
                /* captionHeight= */ 0), TO_SPLIT_RIGHT_INDICATOR));
        // default to fullscreen
        result.add(new Pair<>(new Region(), TO_FULLSCREEN_INDICATOR));
        return result;
    }

    // Calculates the top y coordinate of snap to side drag zone.
    private int getTransitionAreaTop(int captionHeight) {
        return mDragStartState == DragStartState.FROM_FREEFORM
                ? mContext.getResources()
                        .getDimensionPixelSize(
                                com.android.wm.shell.R.dimen.desktop_mode_split_from_desktop_height)
                : -captionHeight;
    }

    private List<Pair<Region, IndicatorType>> initLargeTabletRegions(DisplayLayout layout) {
        // Because drags in freeform use task position for indicator calculation, we need to
        // account for the possibility of the task going off the top of the screen by captionHeight
        final int captionHeight = getDesktopViewAppHeaderHeightPx(mContext);

        final List<Pair<Region, IndicatorType>> regions = new ArrayList<>();

        if (BubbleFlagHelper.enableBubbleToFullscreen()
                && mDragStartState == DragStartState.FROM_FULLSCREEN
                && mBubbleFeatureConfig.areAppBubblesSupported()) {
            regions.add(new Pair<>(calculateBubbleLeftRegion(layout), TO_BUBBLE_LEFT_INDICATOR));
            regions.add(new Pair<>(calculateBubbleRightRegion(layout), TO_BUBBLE_RIGHT_INDICATOR));
        }

        final int transitionAreaWidth = mContext.getResources().getDimensionPixelSize(
                com.android.wm.shell.R.dimen.desktop_mode_transition_region_thickness);
        if (isSplitAllowedOnDisplay(mDisplayId)) {
            regions.add(new Pair<>(
                    calculateSplitLeftRegion(layout, transitionAreaWidth, captionHeight),
                    TO_SPLIT_LEFT_INDICATOR));
            regions.add(new Pair<>(
                    calculateSplitRightRegion(layout, transitionAreaWidth, captionHeight),
                    TO_SPLIT_RIGHT_INDICATOR));
        }

        regions.add(new Pair<>(calculateFullscreenRegion(layout), TO_FULLSCREEN_INDICATOR));

        // If we are in freeform, we don't want a visible indicator in the "freeform" drag zone.
        // In drags not originating on a freeform caption, we should default to a TO_DESKTOP
        // indicator.
        final boolean isFromFreeform =
                mDragStartState == DragStartState.FROM_FREEFORM;
        regions.add(new Pair<>(new Region(), isFromFreeform ? NO_INDICATOR : TO_DESKTOP_INDICATOR));
        return regions;
    }

    /**
     * Determines whether split-screen is allowed on the display where the task is located.
     *
     * <p>Split-screen is always allowed on the default display. For non-default (external)
     * displays, it is only allowed if the
     * {@link DesktopExperienceFlags#ENABLE_NON_DEFAULT_DISPLAY_SPLIT_BUGFIX} flag is enabled.
     *
     * @return {@code true} if split-screen is allowed on the task's current display,
     *         {@code false} otherwise.
     */
    private boolean isSplitAllowedOnDisplay(int displayId) {
        if (mDragStartState == DragStartState.FROM_FULLSCREEN) {
            return displayId == DEFAULT_DISPLAY
                    || DesktopExperienceFlags.ENABLE_NON_DEFAULT_DISPLAY_SPLIT_BUGFIX.isTrue();
        }
        return true;
    }
}
