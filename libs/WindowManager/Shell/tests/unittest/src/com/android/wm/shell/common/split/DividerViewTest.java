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
package com.android.wm.shell.common.split;

import static android.content.res.Configuration.ORIENTATION_LANDSCAPE;

import static com.android.internal.config.sysui.SystemUiDeviceConfigFlags.CURSOR_HOVER_STATES_ENABLED;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyFloat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.res.Configuration;
import android.graphics.Rect;
import android.os.Handler;
import android.os.SystemClock;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.provider.DeviceConfig;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.InsetsState;
import android.view.MotionEvent;
import android.view.SurfaceControlViewHost;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;
import android.view.ViewGroup;
import android.widget.ImageButton;

import androidx.test.annotation.UiThreadTest;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.wm.shell.Flags;
import com.android.wm.shell.R;
import com.android.wm.shell.ShellTaskOrganizer;
import com.android.wm.shell.ShellTestCase;
import com.android.wm.shell.common.DisplayController;
import com.android.wm.shell.common.DisplayImeController;
import com.android.wm.shell.common.split.DividerSnapAlgorithm.SnapTarget;
import com.android.wm.shell.shared.desktopmode.FakeDesktopState;
import com.android.wm.shell.splitscreen.SplitStatusBarHider;

import com.google.android.msdl.domain.MSDLPlayer;

import org.junit.Before;
import org.junit.Ignore;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

/** Tests for {@link DividerView} */
@SmallTest
@RunWith(AndroidJUnit4.class)
public class DividerViewTest extends ShellTestCase {
    private @Mock SplitWindowManager.ParentContainerCallbacks mCallbacks;
    private @Mock SplitLayout.SplitLayoutHandler mSplitLayoutHandler;
    private @Mock DisplayController mDisplayController;
    private @Mock DisplayImeController mDisplayImeController;
    private @Mock ShellTaskOrganizer mTaskOrganizer;
    private @Mock SplitState mSplitState;
    private @Mock Handler mHandler;
    private @Mock SplitStatusBarHider mStatusBarHider;
    private @Mock MSDLPlayer mMSDLPlayer;
    private @Mock SnapTarget mSnapTarget;
    private FakeDesktopState mDesktopState;
    private SplitLayout mSplitLayout;
    private DividerView mRealDividerView;
    private DividerView mDividerView;

    @Before
    @UiThreadTest
    public void setup() {
        MockitoAnnotations.initMocks(this);
        mDesktopState = new FakeDesktopState();
        Configuration configuration = getConfiguration();
        mSplitLayout = spy(new SplitLayout("TestSplitLayout", mContext, configuration,
                mSplitLayoutHandler, mCallbacks, mDisplayController, mDisplayImeController,
                mTaskOrganizer, SplitLayout.PARALLAX_NONE, mSplitState, mHandler, mStatusBarHider,
                mDesktopState, mMSDLPlayer));
        SplitWindowManager splitWindowManager = new SplitWindowManager("TestSplitWindowManager",
                mContext, configuration, mCallbacks);
        splitWindowManager.init(mSplitLayout, new InsetsState(), false /* isRestoring */,
                mDesktopState);
        mRealDividerView = splitWindowManager.getDividerView();
        mDividerView = spy(mRealDividerView);
        doReturn(mSnapTarget).when(mSplitLayout).findSnapTarget(anyInt(), anyFloat(), anyBoolean());
    }

    @Test
    @UiThreadTest
    public void rotateButtonFollowsBranchEligibilityAndDispatchesWithoutSwap() {
        for (boolean leftRight : new boolean[]{false, true}) {
            doReturn(leftRight).when(mSplitLayout).isLeftRightSplit();
            for (boolean eligible : new boolean[]{false, true}) {
                org.mockito.Mockito.when(mSplitLayoutHandler.canRotateThreeAppShape())
                        .thenReturn(eligible);
                long time = SystemClock.uptimeMillis();
                mDividerView.onTouch(mDividerView,
                        getMotionEvent(time, MotionEvent.ACTION_DOWN, 5, 5));
                mDividerView.onTouch(mDividerView,
                        getMotionEvent(time + 10, MotionEvent.ACTION_UP, 5, 5));
                android.view.View rotate = mDividerView.findViewById(R.id.divider_handle_menu_rotate);
                assertTrue(rotate.getVisibility() == (eligible ? View.VISIBLE : View.GONE));
                if (eligible) {
                    org.mockito.Mockito.clearInvocations(mSplitLayoutHandler);
                    rotate.performClick();
                    verify(mSplitLayoutHandler).onRotateThreeAppShape();
                    verify(mSplitLayoutHandler, never()).onDoubleTappedDivider();
                }
                mDividerView.setInteractive(false, false,
                        DividerViewInteractivityHelper.REASON_SPLIT_LAYOUT_RESIZE, "test");
                mDividerView.setInteractive(true, false,
                        DividerViewInteractivityHelper.REASON_SPLIT_LAYOUT_RESIZE, "test");
            }
        }
    }

    @Test
    @UiThreadTest
    public void testHoverDividerView() {
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_SYSTEMUI, CURSOR_HOVER_STATES_ENABLED,
                "true", false);

        Rect dividerBounds = mSplitLayout.getDividerBounds();
        int x = dividerBounds.centerX();
        int y = dividerBounds.centerY();
        long downTime = SystemClock.uptimeMillis();
        mDividerView.onHoverEvent(getMotionEvent(downTime, MotionEvent.ACTION_HOVER_ENTER, x, y));

        verify(mDividerView, times(1)).setHovering();

        mDividerView.onHoverEvent(getMotionEvent(downTime, MotionEvent.ACTION_HOVER_EXIT, x, y));

        verify(mDividerView, times(1)).releaseHovering();

        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_SYSTEMUI, CURSOR_HOVER_STATES_ENABLED,
                "false", false);
    }

    @Test
    public void swapDividerActionForA11y() {
        mDividerView.setAccessibilityDelegate(mDividerView.mHandleDelegate);
        mDividerView.getAccessibilityDelegate().performAccessibilityAction(mDividerView,
                R.id.action_swap_apps, null);
        verify(mSplitLayout, times(1)).onDoubleTappedDivider();
    }

    @Test
    @UiThreadTest
    public void onTouch_moveWithoutDown_returnsFalse() {
        // Simulate a move event without a preceding down event.
        long eventTime = SystemClock.uptimeMillis();
        MotionEvent moveEvent = getMotionEvent(eventTime, MotionEvent.ACTION_MOVE, 100, 100);

        // The touch event should be ignored.
        assertFalse(mDividerView.onTouch(mDividerView, moveEvent));

        // Verify that no dragging operations were initiated.
        verify(mSplitLayout, never()).onStartDragging();
    }

    @Test
    @UiThreadTest
    @Ignore("b/482156644")
    public void onTouch_dragAndRelease_snapsToTarget() {
        // Define touch coordinates.
        final int startX = 100;
        final int startY = 100;
        final int touchSlop = ViewConfiguration.get(mContext).getScaledTouchSlop();
        final int endX = startX + touchSlop + 50;

        // Simulate a full drag gesture: DOWN -> MOVE -> UP.
        long downTime = SystemClock.uptimeMillis();
        MotionEvent downEvent = getMotionEvent(downTime, MotionEvent.ACTION_DOWN, startX, startY);
        mDividerView.onTouch(mDividerView, downEvent);

        // Verify dragging started, but the divider is not yet considered "moving".
        verify(mSplitLayout).onStartDragging();
        assertFalse(mDividerView.isMoving());

        long moveTime = downTime + 10;
        MotionEvent moveEvent = getMotionEvent(downTime, moveTime, MotionEvent.ACTION_MOVE, endX,
                startY);
        mDividerView.onTouch(mDividerView, moveEvent);

        // Verify that after moving beyond the touch slop, the divider is "moving".
        assertTrue(mDividerView.isMoving());

        long upTime = moveTime + 10;
        MotionEvent upEvent = getMotionEvent(downTime, upTime, MotionEvent.ACTION_UP, endX,
                startY);
        mDividerView.onTouch(mDividerView, upEvent);

        // Verify that on release, the layout snaps to the calculated target.
        verify(mSplitLayout).findSnapTarget(anyInt(), anyFloat(), anyBoolean());
        verify(mSplitLayout).snapToTarget(anyInt(), any(SnapTarget.class));
        // Verify dragging is finished.
        assertFalse(mDividerView.isMoving());
    }

    @Test
    @UiThreadTest
    public void onTouch_tapWithoutMove_cancelsDraggingAndShowsMenu() {
        // Define touch coordinates.
        final int startX = 100;
        final int startY = 100;

        // Simulate a tap gesture: DOWN -> UP, without a MOVE event.
        long downTime = SystemClock.uptimeMillis();
        MotionEvent downEvent = getMotionEvent(downTime, MotionEvent.ACTION_DOWN, startX, startY);
        mDividerView.onTouch(mDividerView, downEvent);

        long upTime = downTime + 10;
        MotionEvent upEvent = getMotionEvent(downTime, upTime, MotionEvent.ACTION_UP, startX,
                startY);
        mDividerView.onTouch(mDividerView, upEvent);

        // Verify that dragging was initiated but then cancelled because there was no move.
        verify(mSplitLayout).onStartDragging();
        verify(mSplitLayout).onDraggingCancelled();
        // Verify that no snapping or swap occurs for a simple tap.
        verify(mSplitLayout, never()).findSnapTarget(anyInt(), anyFloat(), anyBoolean());
        verify(mSplitLayout, never()).snapToTarget(anyInt(), any(SnapTarget.class));
        verify(mSplitLayout, never()).onDoubleTappedDivider();
        assertFalse(mDividerView.isMoving());
        assertTrue(mDividerView.isHandleMenuShowing());
        assertNoResizeMenu();
    }

    @Test
    @UiThreadTest
    public void onTouch_tapPair_showsHorizontalSwapForVerticalDivider() {
        doReturn(true).when(mSplitLayout).isLeftRightSplit();
        tapDivider();
        assertTrue(mDividerView.isHandleMenuShowing());
        verify(mSplitLayout, never()).onDoubleTappedDivider();
        assertEquals(View.VISIBLE,
                mDividerView.findViewById(R.id.divider_handle_menu).getVisibility());
        ImageButton swap = mDividerView.findViewById(R.id.divider_handle_menu_swap);
        assertEquals(mContext.getString(R.string.handle_menu_swap_horizontal),
                swap.getContentDescription());
    }

    @Test
    @UiThreadTest
    public void onTouch_tapPair_showsVerticalSwapForHorizontalDivider() {
        doReturn(false).when(mSplitLayout).isLeftRightSplit();
        tapDivider();
        assertTrue(mDividerView.isHandleMenuShowing());
        ImageButton swap = mDividerView.findViewById(R.id.divider_handle_menu_swap);
        assertEquals(mContext.getString(R.string.handle_menu_swap_vertical),
                swap.getContentDescription());
    }

    @Test
    @UiThreadTest
    public void onTouch_tapBranch_showsMenuWithoutSwapping() {
        mSplitLayout.setMultiSplitDivider(new Rect(0, 0, 1080, 1000), true, 0.5f);
        tapDivider();
        assertTrue(mDividerView.isHandleMenuShowing());
        verify(mSplitLayout, never()).onDoubleTappedDivider();
    }

    @Test
    @UiThreadTest
    public void handleMenuSwap_clickRunsExistingDividerSwap() {
        doReturn(true).when(mSplitLayout).isLeftRightSplit();
        org.mockito.Mockito.clearInvocations(mSplitLayout);
        long now = SystemClock.uptimeMillis();
        mRealDividerView.onTouch(mRealDividerView,
                getMotionEvent(now, MotionEvent.ACTION_DOWN, 100, 100));
        mRealDividerView.onTouch(mRealDividerView,
                getMotionEvent(now, now + 10, MotionEvent.ACTION_UP, 100, 100));
        assertTrue(mRealDividerView.isHandleMenuShowing());
        mRealDividerView.findViewById(R.id.divider_handle_menu_swap).performClick();
        verify(mSplitLayout).onDoubleTappedDivider();
        assertFalse(mRealDividerView.isHandleMenuShowing());
        assertEquals(View.GONE,
                mRealDividerView.findViewById(R.id.divider_handle_menu).getVisibility());
    }

    @Test
    @UiThreadTest
    public void dispatchTouchEvent_outsideTouchHidesHandleMenu() {
        tapDivider();
        assertTrue(mDividerView.isHandleMenuShowing());
        MotionEvent outside = getMotionEvent(SystemClock.uptimeMillis(),
                MotionEvent.ACTION_OUTSIDE, 100, 100);
        assertTrue(mDividerView.dispatchTouchEvent(outside));
        outside.recycle();
        assertFalse(mDividerView.isHandleMenuShowing());
    }

    @Test
    @UiThreadTest
    public void onTouch_dragHidesHandleMenuAndStillResizes() {
        org.mockito.Mockito.doNothing().when(mSplitLayout).snapToTarget(anyInt(),
                any(SnapTarget.class));
        tapDivider();
        assertTrue(mDividerView.isHandleMenuShowing());
        final int touchSlop = ViewConfiguration.get(mContext).getScaledTouchSlop();
        long downTime = SystemClock.uptimeMillis();
        mDividerView.onTouch(mDividerView, getMotionEvent(downTime, MotionEvent.ACTION_DOWN, 100,
                100));
        mDividerView.onTouch(mDividerView, getMotionEvent(downTime, downTime + 10,
                MotionEvent.ACTION_MOVE, 100 + touchSlop + 50, 100));
        assertTrue(mDividerView.isMoving());
        assertFalse(mDividerView.isHandleMenuShowing());
        mDividerView.onTouch(mDividerView, getMotionEvent(downTime, downTime + 20,
                MotionEvent.ACTION_UP, 100 + touchSlop + 50, 100));
        verify(mSplitLayout).snapToTarget(anyInt(), any(SnapTarget.class));
        verify(mSplitLayout, never()).onDoubleTappedDivider();
    }

    @Test
    @UiThreadTest
    public void onTouch_tapOutsideDismissesMenuWithoutReopening() {
        tapDivider();
        assertTrue(mDividerView.isHandleMenuShowing());
        long time = SystemClock.uptimeMillis();
        mDividerView.onTouch(mDividerView,
                getMotionEvent(time, MotionEvent.ACTION_DOWN, 10000, 10000));
        mDividerView.onTouch(mDividerView, getMotionEvent(time, time + 10, MotionEvent.ACTION_UP,
                10000, 10000));
        assertFalse(mDividerView.isHandleMenuShowing());
        verify(mSplitLayout, never()).onDoubleTappedDivider();
    }

    private void tapDivider() {
        org.mockito.Mockito.clearInvocations(mSplitLayout);
        final long now = SystemClock.uptimeMillis();
        MotionEvent down = getMotionEvent(now, MotionEvent.ACTION_DOWN, 100, 100);
        assertTrue(mDividerView.onTouch(mDividerView, down));
        down.recycle();
        MotionEvent up = getMotionEvent(now, now + 10, MotionEvent.ACTION_UP, 100, 100);
        assertTrue(mDividerView.onTouch(mDividerView, up));
        up.recycle();
        assertFalse(mDividerView.isMoving());
        verify(mSplitLayout, never()).snapToTarget(anyInt(), any(SnapTarget.class));
        assertNoResizeMenu();
    }

    @Test
    @UiThreadTest
    public void onTouch_crossAxisAndCancelNeverSwap() {
        long time = SystemClock.uptimeMillis();
        mDividerView.onTouch(mDividerView, getMotionEvent(time, MotionEvent.ACTION_DOWN, 100, 100));
        mDividerView.onTouch(mDividerView, getMotionEvent(time, time + 10,
                MotionEvent.ACTION_UP, 100, 1000));
        verify(mSplitLayout, never()).onDoubleTappedDivider();
        mDividerView.onTouch(mDividerView, getMotionEvent(time + 1000,
                MotionEvent.ACTION_DOWN, 100, 100));
        mDividerView.onTouch(mDividerView, getMotionEvent(time + 1000, time + 1010,
                MotionEvent.ACTION_CANCEL, 100, 100));
        verify(mSplitLayout, never()).onDoubleTappedDivider();
    }

    @Test
    @UiThreadTest
    public void dragTargetNeverDismissesPairsOrBranches() {
        org.mockito.Mockito.doCallRealMethod().when(mSplitLayout)
                .findSnapTarget(anyInt(), anyFloat(), anyBoolean());
        assertTrue(mSplitLayout.findSnapTarget(-100000, -100000f, false).snapPosition
                != com.android.wm.shell.shared.split.SplitScreenConstants.SNAP_TO_START_AND_DISMISS);
        assertTrue(mSplitLayout.findSnapTarget(100000, 100000f, false).snapPosition
                != com.android.wm.shell.shared.split.SplitScreenConstants.SNAP_TO_END_AND_DISMISS);
        for (boolean axis : new boolean[]{false, true}) {
            mSplitLayout.setMultiSplitDivider(new Rect(0, 0, 2400, 2400), axis, 0.5f);
            for (float velocity : new float[]{0f, -100000f, 100000f}) {
                assertTrue(mSplitLayout.findSnapTarget(-100000, velocity, false).snapPosition
                        != com.android.wm.shell.shared.split.SplitScreenConstants.SNAP_TO_START_AND_DISMISS);
                assertTrue(mSplitLayout.findSnapTarget(100000, velocity, false).snapPosition
                        != com.android.wm.shell.shared.split.SplitScreenConstants.SNAP_TO_END_AND_DISMISS);
            }
        }
    }

    @Test
    @UiThreadTest
    public void asymmetricRootOnlyAllowsTheSingleSideToPeek() {
        org.mockito.Mockito.doCallRealMethod().when(mSplitLayout)
                .findSnapTarget(anyInt(), anyFloat(), anyBoolean());
        for (boolean axis : new boolean[]{false, true}) {
            for (int single : new int[]{0, 1}) {
                mSplitLayout.setMultiSplitDivider(new Rect(0, 0, 2400, 2400), axis, 0.5f, single);
                SnapTarget first = mSplitLayout.findSnapTarget(-100000, -100000f, false);
                SnapTarget last = mSplitLayout.findSnapTarget(100000, 100000f, false);
                assertTrue(single == 0 ? first.position < 480 : first.position >= 480);
                assertTrue(single == 1 ? last.position > 1920 : last.position <= 1920);
            }
        }
    }

    @Test
    @UiThreadTest
    public void pairOffscreenSideTapFlipsRatioWithoutInvokingHandleSwap() throws Exception {
        org.mockito.Mockito.doNothing().when(mSplitLayout).flingDividerToOtherSide(anyInt());
        for (int snap : new int[]{
                com.android.wm.shell.shared.split.SplitScreenConstants.SNAP_TO_2_10_90,
                com.android.wm.shell.shared.split.SplitScreenConstants.SNAP_TO_2_90_10}) {
            mSplitLayout.setDivideRatio(snap);
            assertTrue(mSplitLayout.calculateCurrentSnapPosition() == snap);
            org.mockito.Mockito.when(mSplitState.get()).thenReturn(snap);
            org.mockito.Mockito.clearInvocations(mCallbacks, mSplitLayout);
            mSplitLayout.populateTouchZones();
            org.mockito.ArgumentCaptor<OffscreenTouchZone> zone =
                    org.mockito.ArgumentCaptor.forClass(OffscreenTouchZone.class);
            verify(mCallbacks).inflateOnStageRoot(zone.capture());
            assertTrue(zone.getValue().isTopLeft() == (snap
                    == com.android.wm.shell.shared.split.SplitScreenConstants.SNAP_TO_2_10_90));
            java.lang.reflect.Field detector = OffscreenTouchZone.class.getDeclaredField("mTapDetector");
            detector.setAccessible(true);
            ((android.view.GestureDetector.SimpleOnGestureListener) detector.get(zone.getValue()))
                    .onSingleTapUp(getMotionEvent(SystemClock.uptimeMillis(),
                            MotionEvent.ACTION_UP, 1, 1));
            verify(mSplitLayout).flingDividerToOtherSide(snap);
            verify(mSplitLayout, never()).onDoubleTappedDivider();
        }
    }

    @Test
    @UiThreadTest
    public void onTouch_motionAtSlopStillShowsMenuAndCrossAxisExcursionDoesNot() {
        doReturn(false).when(mSplitLayout).isLeftRightSplit();
        org.mockito.Mockito.doNothing().when(mSplitLayout).snapToTarget(anyInt(),
                any(SnapTarget.class));
        int slop = ViewConfiguration.get(mContext).getScaledTouchSlop();
        long time = SystemClock.uptimeMillis();
        mDividerView.onTouch(mDividerView, getMotionEvent(time, MotionEvent.ACTION_DOWN, 100, 100));
        mDividerView.onTouch(mDividerView, getMotionEvent(time, time + 5,
                MotionEvent.ACTION_MOVE, 100 + slop, 100));
        mDividerView.onTouch(mDividerView, getMotionEvent(time, time + 10,
                MotionEvent.ACTION_UP, 100 + slop, 100));
        assertTrue(mDividerView.isHandleMenuShowing());
        verify(mSplitLayout, never()).onDoubleTappedDivider();
        org.mockito.Mockito.clearInvocations(mSplitLayout);
        time += 1000;
        mDividerView.onTouch(mDividerView,
                getMotionEvent(time, MotionEvent.ACTION_DOWN, 10000, 10000));
        mDividerView.onTouch(mDividerView, getMotionEvent(time, time + 5,
                MotionEvent.ACTION_MOVE, 10000 + slop + 1, 10000));
        mDividerView.onTouch(mDividerView, getMotionEvent(time, time + 10,
                MotionEvent.ACTION_UP, 10000 + slop + 1, 10000));
        assertFalse(mDividerView.isHandleMenuShowing());
        verify(mSplitLayout, never()).onDoubleTappedDivider();
    }

    @Test
    @UiThreadTest
    public void onTouch_dragSnapsWithoutSwapping() {
        org.mockito.Mockito.doNothing().when(mSplitLayout).snapToTarget(anyInt(), any(SnapTarget.class));
        for (boolean branch : new boolean[]{false, true}) {
            if (branch) mSplitLayout.setMultiSplitDivider(new Rect(0, 0, 2400, 2400), true, 0.5f);
            org.mockito.Mockito.clearInvocations(mSplitLayout);
            doReturn(true).when(mSplitLayout).isLeftRightSplit();
            long time = SystemClock.uptimeMillis();
            mDividerView.onTouch(mDividerView, getMotionEvent(time, MotionEvent.ACTION_DOWN, 100, 100));
            mDividerView.onTouch(mDividerView, getMotionEvent(time, time + 10,
                    MotionEvent.ACTION_MOVE, 1000, 100));
            mDividerView.onTouch(mDividerView, getMotionEvent(time, time + 20,
                    MotionEvent.ACTION_UP, 1010, 100));
            verify(mSplitLayout).snapToTarget(anyInt(), any(SnapTarget.class));
            verify(mSplitLayout, never()).onDoubleTappedDivider();
            assertFalse(mDividerView.isMoving());
            assertNoResizeMenu();
        }
    }

    private void assertNoResizeMenu() {
        ViewGroup bar = mDividerView.findViewById(R.id.divider_bar);
        assertNotNull(bar);
        for (int i = 0; i < bar.getChildCount(); i++) {
            assertFalse(bar.getChildAt(i) instanceof DividerResizeMenu);
        }
    }

    @Test
    @UiThreadTest
    public void testDividerBarGravity() {
        View dividerBar = mDividerView.findViewById(R.id.divider_bar);
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) dividerBar.getLayoutParams();

        // Vertical split (left-right split)
        when(mSplitLayout.isLeftRightSplit()).thenReturn(true);
        mDividerView.setup(mSplitLayout, mock(SplitWindowManager.class),
                mock(SurfaceControlViewHost.class), new InsetsState(), mDesktopState);
        assertEquals(Gravity.TOP, lp.gravity);

        // Horizontal split (top-bottom split)
        when(mSplitLayout.isLeftRightSplit()).thenReturn(false);
        mDividerView.setup(mSplitLayout, mock(SplitWindowManager.class),
                mock(SurfaceControlViewHost.class), new InsetsState(), mDesktopState);
        assertEquals(Gravity.CENTER, lp.gravity);
    }

    /** Regression test for bug 544611320. */
    @Test
    @UiThreadTest
    @EnableFlags(Flags.FLAG_FIX_SPLIT_SCREEN_DIVIDER_VISIBILITY_STATE_COMPUTATION)
    public void testSetInteractive_multipleReasons_requiresAllToEnable() {
        mDividerView.setInteractive(
                false, false, DividerViewInteractivityHelper.REASON_IME_SHOWING, "test");
        mDividerView.setInteractive(
                false, false, DividerViewInteractivityHelper.REASON_SPLIT_LAYOUT_RESIZE, "test");
        assertFalse(mDividerView.isInteractive());

        mDividerView.setInteractive(
                true, false, DividerViewInteractivityHelper.REASON_IME_SHOWING, "test");
        assertFalse(
                "Divider should remain disabled due to SPLIT_LAYOUT_RESIZE",
                mDividerView.isInteractive());

        mDividerView.setInteractive(
                true, false, DividerViewInteractivityHelper.REASON_SPLIT_LAYOUT_RESIZE, "test");
        assertTrue(
                "Divider should become interactive after all reasons are cleared",
                mDividerView.isInteractive());
    }

    @Test
    @UiThreadTest
    @EnableFlags(Flags.FLAG_FIX_SPLIT_DIVIDER_TOUCH_TARGET_HEIGHT)
    public void testHandleRegionHeight_flagEnabled_usesDisplayDesktopSupport() {
        when(mSplitLayout.isLeftRightSplit()).thenReturn(false);
        mDesktopState.setCanEnterDesktopMode(true);

        final int defaultHeight = mContext.getResources().getDimensionPixelSize(
                R.dimen.split_divider_handle_region_height);
        final int desktopHeight = mContext.getResources().getDimensionPixelSize(
                R.dimen.desktop_mode_portrait_split_divider_handle_region_height);

        // When display does NOT support desktop mode (e.g. phone internal screen)
        mDesktopState.getOverrideDesktopModeSupportPerDisplay().put(
                mContext.getDisplayId(), false);
        mDividerView.setup(mSplitLayout, mock(SplitWindowManager.class),
                mock(SurfaceControlViewHost.class), new InsetsState(), mDesktopState);
        assertEquals(defaultHeight, mDividerView.getHandleRegionHeight());

        // When display DOES support desktop mode (e.g. external/projected display)
        mDesktopState.getOverrideDesktopModeSupportPerDisplay().put(
                mContext.getDisplayId(), true);
        mDividerView.setup(mSplitLayout, mock(SplitWindowManager.class),
                mock(SurfaceControlViewHost.class), new InsetsState(), mDesktopState);
        assertEquals(desktopHeight, mDividerView.getHandleRegionHeight());
    }

    @Test
    @UiThreadTest
    @DisableFlags(Flags.FLAG_FIX_SPLIT_DIVIDER_TOUCH_TARGET_HEIGHT)
    public void testHandleRegionHeight_flagDisabled_usesCanEnterDesktopMode() {
        when(mSplitLayout.isLeftRightSplit()).thenReturn(false);
        final int desktopHeight = mContext.getResources().getDimensionPixelSize(
                R.dimen.desktop_mode_portrait_split_divider_handle_region_height);

        mDesktopState.setCanEnterDesktopMode(true);
        mDesktopState.getOverrideDesktopModeSupportPerDisplay().put(
                mContext.getDisplayId(), false);
        mDividerView.setup(mSplitLayout, mock(SplitWindowManager.class),
                mock(SurfaceControlViewHost.class), new InsetsState(), mDesktopState);
        assertEquals(desktopHeight, mDividerView.getHandleRegionHeight());
    }

    private static MotionEvent getMotionEvent(long eventTime, int action, float x, float y) {
        return getMotionEvent(eventTime, eventTime, action, x, y);
    }

    private static MotionEvent getMotionEvent(long downTime, long eventTime, int action, float x,
            float y) {
        MotionEvent.PointerProperties properties = new MotionEvent.PointerProperties();
        properties.id = 0;
        properties.toolType = MotionEvent.TOOL_TYPE_UNKNOWN;

        MotionEvent.PointerCoords coords = new MotionEvent.PointerCoords();
        coords.pressure = 1;
        coords.size = 1;
        coords.x = x;
        coords.y = y;

        return MotionEvent.obtain(downTime, eventTime, action, 1,
                new MotionEvent.PointerProperties[]{properties},
                new MotionEvent.PointerCoords[]{coords}, 0, 0, 1.0f, 1.0f, 0, 0,
                InputDevice.SOURCE_TOUCHSCREEN, 0);
    }

    private static Configuration getConfiguration() {
        final Configuration configuration = new Configuration();
        configuration.unset();
        configuration.orientation = ORIENTATION_LANDSCAPE;
        configuration.windowConfiguration.setRotation(0);
        configuration.windowConfiguration.setBounds(new Rect(0, 0, 1080, 2160));
        return configuration;
    }
    @Test
    @UiThreadTest
    public void segmentHandles_renderAtConfiguredPositionsAndUseTheirOwnMenuAction() {
        for (boolean leftRight : new boolean[]{true, false}) {
            doReturn(leftRight).when(mSplitLayout).isLeftRightSplit();
            mSplitLayout.setDividerHandlePositions(new int[]{200, 600});
            mRealDividerView.updateHandlePositions();
            final int width = leftRight ? 100 : 800;
            final int height = leftRight ? 800 : 100;
            mRealDividerView.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
            mRealDividerView.layout(0, 0, width, height);
            final ViewGroup bar = mRealDividerView.findViewById(R.id.divider_bar);
            int count = 0;
            for (int i = 0; i < bar.getChildCount(); i++) {
                final View child = bar.getChildAt(i);
                if (!(child instanceof DividerHandleView)) continue;
                final Rect divider = mSplitLayout.getRefDividerBounds();
                final int position = leftRight ? (child.getTop() + child.getBottom()) / 2 + divider.top
                        : (child.getLeft() + child.getRight()) / 2 + divider.left;
                assertEquals(count++ == 0 ? 200 : 600, position);
            }
            assertEquals(2, count);
            final View second = bar.getChildAt(bar.getChildCount() - 1);
            final int x = (second.getLeft() + second.getRight()) / 2;
            final int y = (second.getTop() + second.getBottom()) / 2;
            final long now = SystemClock.uptimeMillis();
            final MotionEvent down = getMotionEvent(now, MotionEvent.ACTION_DOWN, x + 500, y + 700);
            final MotionEvent up = getMotionEvent(now, now + 10, MotionEvent.ACTION_UP, x + 500, y + 700);
            down.offsetLocation(-500, -700);
            up.offsetLocation(-500, -700);
            mRealDividerView.onTouch(mRealDividerView, down);
            mRealDividerView.onTouch(mRealDividerView, up);
            mRealDividerView.layout(0, 0, width, height);
            mRealDividerView.findViewById(R.id.divider_handle_menu_swap).performClick();
            verify(mSplitLayout, times(leftRight ? 1 : 2)).onDividerHandleTapped(1);
        }
    }

}
