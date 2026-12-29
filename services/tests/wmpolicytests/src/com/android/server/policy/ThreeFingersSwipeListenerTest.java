/*
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.server.policy;

import static androidx.test.platform.app.InstrumentationRegistry.getInstrumentation;

import static org.junit.Assert.assertEquals;

import android.content.Context;
import android.os.SystemClock;
import android.platform.test.annotations.Presubmit;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.ViewConfiguration;

import androidx.test.filters.SmallTest;

import org.junit.Before;
import org.junit.Test;

/**
 * Tests for {@link ThreeFingersSwipeListener}.
 *
 * <p>Build/Install/Run: atest WmPolicyTests:ThreeFingersSwipeListenerTest
 */
@Presubmit
@SmallTest
public class ThreeFingersSwipeListenerTest {

    private static final float[] START_X_DP = {50, 110, 170, 230};
    private static final float START_Y_DP = 100;

    private ThreeFingersSwipeListener mListener;
    private float mDensity;
    private float mSlop;
    private long mDownTime;
    private int mPilfers;
    private int mSwipes;

    @Before
    public void setUp() {
        final Context context = getInstrumentation().getTargetContext();
        mDensity = context.getResources().getDisplayMetrics().density;
        mSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        mListener = new ThreeFingersSwipeListener(context, () -> mSwipes++) {
            @Override
            void pilferPointers() {
                mPilfers++;
            }
        };
    }

    @Test
    public void stationaryFingers_doNotPilfer() {
        putDownFingers(3);
        move(0, 0, 0);
        move(mSlop / 2, mSlop / 2, mSlop / 2);

        assertEquals(0, mPilfers);
        assertEquals(0, mSwipes);
    }

    @Test
    public void allFingersPastSlop_pilfersOnceWithoutRunningAction() {
        putDownFingers(3);
        move(2 * mSlop, 2 * mSlop, 2 * mSlop);
        move(2 * mSlop + 1, 2 * mSlop + 1, 2 * mSlop + 1);

        assertEquals(1, mPilfers);
        assertEquals(0, mSwipes);
    }

    @Test
    public void swipePastThreshold_runsActionOnce() {
        putDownFingers(3);
        move(dp(60), dp(60), dp(60));
        move(dp(70), dp(70), dp(70));

        assertEquals(1, mPilfers);
        assertEquals(1, mSwipes);
    }

    @Test
    public void oneStationaryFinger_neitherPilfersNorRunsAction() {
        putDownFingers(3);
        move(dp(100), dp(100), 0);

        assertEquals(0, mPilfers);
        assertEquals(0, mSwipes);
    }

    @Test
    public void swipeUp_neverPilfers() {
        putDownFingers(3);
        move(-2 * mSlop, -2 * mSlop, -2 * mSlop);
        move(dp(60), dp(60), dp(60));

        assertEquals(0, mPilfers);
        assertEquals(0, mSwipes);
    }

    @Test
    public void sidewaysSwipe_neverPilfers() {
        putDownFingers(3);
        dispatch(MotionEvent.ACTION_MOVE, 3, 2 * mSlop, 0, 0, 0);
        move(dp(60), dp(60), dp(60));

        assertEquals(0, mPilfers);
        assertEquals(0, mSwipes);
    }

    @Test
    public void fourthFinger_neverPilfers() {
        putDownFingers(4);
        dispatch(MotionEvent.ACTION_MOVE, 4, 0, dp(60), dp(60), dp(60), dp(60));

        assertEquals(0, mPilfers);
        assertEquals(0, mSwipes);
    }

    @Test
    public void nextGesture_isDetectedAfterRejectedOne() {
        putDownFingers(3);
        move(-2 * mSlop, -2 * mSlop, -2 * mSlop);
        dispatch(MotionEvent.ACTION_CANCEL, 3, 0, 0, 0, 0);

        putDownFingers(3);
        move(dp(60), dp(60), dp(60));

        assertEquals(1, mPilfers);
        assertEquals(1, mSwipes);
    }

    private float dp(float value) {
        return value * mDensity;
    }

    private void putDownFingers(int count) {
        mDownTime = SystemClock.uptimeMillis();
        dispatch(MotionEvent.ACTION_DOWN, 1, 0, 0);
        for (int i = 1; i < count; i++) {
            dispatch(MotionEvent.ACTION_POINTER_DOWN
                    | (i << MotionEvent.ACTION_POINTER_INDEX_SHIFT), i + 1, 0, new float[i + 1]);
        }
    }

    /** Moves three fingers to the given vertical offsets from where they landed. */
    private void move(float dy0, float dy1, float dy2) {
        dispatch(MotionEvent.ACTION_MOVE, 3, 0, dy0, dy1, dy2);
    }

    /** Sends an event; {@code dx0} is the horizontal offset of the first finger. */
    private void dispatch(int action, int count, float dx0, float... dy) {
        final MotionEvent.PointerProperties[] properties =
                new MotionEvent.PointerProperties[count];
        final MotionEvent.PointerCoords[] coords = new MotionEvent.PointerCoords[count];
        for (int i = 0; i < count; i++) {
            properties[i] = new MotionEvent.PointerProperties();
            properties[i].id = i;
            properties[i].toolType = MotionEvent.TOOL_TYPE_FINGER;
            coords[i] = new MotionEvent.PointerCoords();
            coords[i].x = dp(START_X_DP[i]) + (i == 0 ? dx0 : 0);
            coords[i].y = dp(START_Y_DP) + dy[i];
        }
        final MotionEvent event = MotionEvent.obtain(mDownTime, mDownTime + 10, action, count,
                properties, coords, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0);
        mListener.onPointerEvent(event);
        event.recycle();
    }
}
