/*
 * Copyright (C) 2014 The Android Open Source Project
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
 * limitations under the License
 */

package com.android.systemui.statusbar.notification.row;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Rect;
import android.util.AttributeSet;
import android.view.ViewGroup;

import com.android.app.animation.Interpolators;
import com.android.systemui.statusbar.AlphaOptimizedButton;
import com.android.systemui.statusbar.notification.stack.NotificationStackScrollLayout;

public class FooterViewButton extends AlphaOptimizedButton {
    private static final long PRESS_DURATION_MS = 200;
    private static final long RELEASE_DURATION_MS = 340;
    private static final long MIN_PRESS_MS = 80;
    private boolean mPressAnimationEnabled;
    private ValueAnimator mPressAnimator;

    public FooterViewButton(Context context) {
        this(context, null);
    }

    public FooterViewButton(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public FooterViewButton(Context context, AttributeSet attrs, int defStyleAttr) {
        this(context, attrs, defStyleAttr, 0);
    }

    public FooterViewButton(Context context, AttributeSet attrs, int defStyleAttr,
            int defStyleRes) {
        super(context, attrs, defStyleAttr, defStyleRes);
    }

    public void setPressAnimationEnabled(boolean enabled) {
        mPressAnimationEnabled = enabled;
        if (!enabled) resetPressAnimation();
    }

    @Override
    public void setPressed(boolean pressed) {
        boolean changed = pressed != isPressed();
        super.setPressed(pressed);
        if (!changed || !mPressAnimationEnabled || !isShown()) return;
        // Let a quick tap register visually without delaying the click.
        if (!pressed && mPressAnimator != null && mPressAnimator.isRunning()
                && mPressAnimator.getCurrentPlayTime() < MIN_PRESS_MS) {
            return;
        }
        animatePress(pressed);
    }

    private void animatePress(boolean pressed) {
        if (mPressAnimator != null) mPressAnimator.cancel();
        mPressAnimator = ValueAnimator.ofFloat(getScaleX(), pressed ? 0.92f : 1f);
        mPressAnimator.setDuration(pressed ? PRESS_DURATION_MS : RELEASE_DURATION_MS);
        mPressAnimator.setInterpolator(Interpolators.FAST_OUT_SLOW_IN);
        mPressAnimator.addUpdateListener(animation -> {
            float scale = (float) animation.getAnimatedValue();
            setScaleX(scale);
            setScaleY(scale);
            if (pressed && !isPressed() && animation.getCurrentPlayTime() >= MIN_PRESS_MS) {
                animatePress(false);
            }
        });
        mPressAnimator.start();
    }

    private void resetPressAnimation() {
        if (mPressAnimator == null) return;
        mPressAnimator.cancel();
        mPressAnimator = null;
        setScaleX(1f);
        setScaleY(1f);
    }

    @Override
    public void onVisibilityAggregated(boolean isVisible) {
        super.onVisibilityAggregated(isVisible);
        if (!isVisible) resetPressAnimation();
    }

    @Override
    protected void onDetachedFromWindow() {
        resetPressAnimation();
        super.onDetachedFromWindow();
    }

    /**
     * This method returns the drawing rect for the view which is different from the regular
     * drawing rect, since we layout all children in the {@link NotificationStackScrollLayout} at
     * position 0 and usually the translation is neglected. The standard implementation doesn't
     * account for translation.
     *
     * @param outRect The (scrolled) drawing bounds of the view.
     */
    @Override
    public void getDrawingRect(Rect outRect) {
        super.getDrawingRect(outRect);
        float translationX = ((ViewGroup) mParent).getTranslationX();
        float translationY = ((ViewGroup) mParent).getTranslationY();
        outRect.left += translationX;
        outRect.right += translationX;
        outRect.top += translationY;
        outRect.bottom += translationY;
    }
}
