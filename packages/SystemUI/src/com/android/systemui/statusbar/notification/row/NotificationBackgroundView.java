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

import static com.android.systemui.shared.system.BlurUtils.isLockscreenBlurForNotificationsEnabled;
import static com.android.systemui.util.ColorUtilKt.hexColorString;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PointF;
import android.graphics.PorterDuff;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.DrawableWrapper;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.util.AttributeSet;
import android.util.MathUtils;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.android.internal.graphics.ColorUtils;
import com.android.internal.graphics.drawable.BackgroundBlurDrawable;
import com.android.internal.util.ArrayUtils;
import com.android.internal.util.ContrastColorUtil;
import com.android.systemui.Dumpable;
import com.android.systemui.common.shared.colors.SurfaceEffectColors;
import com.android.systemui.cos.CosFeature;
import com.android.systemui.cos.CosFeatures;
import com.android.systemui.qs.shared.style.ColorOsPanelGlass;
import com.android.systemui.qs.shared.style.LiquidGlass;
import com.android.systemui.qs.shared.style.LiquidGlassShade;
import com.android.systemui.qs.shared.style.LockscreenGlass;
import com.android.systemui.qs.shared.style.NotificationGlass;
import com.android.systemui.res.R;
import com.android.systemui.shade.ui.ShadeColors;
import com.android.systemui.statusbar.notification.shared.AlphaPropagationHelper;
import com.android.systemui.statusbar.notification.shared.ParentAlphaListener;
import com.android.systemui.statusbar.notification.shared.NotificationAddXOnHoverToDismiss;
import com.android.systemui.style.NotificationCardStyle;
import com.android.systemui.style.SystemStyle;
import com.android.systemui.util.DrawableDumpKt;

import com.google.android.material.focus.FocusRingDrawable;

import java.io.PrintWriter;
import java.util.Arrays;

/**
 * A view that can be used for both the dimmed and normal background of an notification.
 */
public class NotificationBackgroundView extends View implements Dumpable,
        ExpandableNotificationRow.DismissButtonTargetVisibilityListener, ParentAlphaListener,
        ColorOsPanelGlass.Card {

    private final boolean mDontModifyCorners;
    private Drawable mBackground;
    private int mClipTopAmount;
    private int mTopOverlap;
    private int mBottomOverlap;
    private int mClipBottomAmount;
    private int mTintColor;
    @Nullable private Integer mRippleColor;
    private final float[] mCornerRadii = new float[8];
    private final float[] mFocusOverlayCornerRadii = new float[8];
    private boolean mBottomIsRounded;
    private boolean mBottomAmountClips = true;
    private int mActualHeight = -1;
    private int mActualWidth = -1;
    private boolean mExpandAnimationRunning;
    private int mExpandAnimationWidth = -1;
    private int mExpandAnimationHeight = -1;
    private int mDrawableAlpha = 255;
    private final ColorStateList mLightColoredStatefulColors;
    private final ColorStateList mDarkColoredStatefulColors;
    private int mNormalColor;
    private final int convexR = 9;
    private final int concaveR = 22;

    // True only if the dismiss button is visible.
    private boolean mDrawDismissButtonCutout = false;

    // For rendering lockscreen notification blur
    private final int mBlurRadius;
    private BackgroundBlurDrawable mBlurDrawable;
    private boolean mShouldBlurBehind;
    private boolean mFocused;
    private int mBlurDrawableAlpha = 255;
    private float mSwipeAlpha = 1f;
    private final Rect mBlurBounds = new Rect();
    private boolean mBlurHiddenInShelf;
    private final AlphaPropagationHelper mAlphaPropagationHelper = new AlphaPropagationHelper(
            combinedAlpha -> {
                mBlurDrawableAlpha = (int) (255 * combinedAlpha);

                if (mBlurDrawable != null) {
                    final int blurAlpha = blurRegionAlpha();
                    boolean needsToRefresh = blurAlpha > 0
                            && mBlurDrawable.getAlpha() == 0;

                    mBlurDrawable.setAlpha(blurAlpha);

                    // Force invalidate so that BackgroundBlurDrawable can get its dummy
                    // RenderNode to redraw and then trigger its internal position update
                    // listener to get the render node bounds to send to SF. Without this,
                    // the position update listener stops listening when alpha is set to 0.
                    // Without any redraw that involves a position update, the internal bounds
                    // don't get updated.
                    if (needsToRefresh) {
                        invalidate();
                    }
                }
            });

    private boolean mIsBlurSupported = false;

    // Liquid Glass
    private boolean mHeadsUpGlass;
    private boolean mGlassCard;
    /** Whether that is the glass of ColorOS, without a dark line on its edge. */
    private boolean mCosGlass;
    // The context that the colors of the card come from.
    private Context mCardContext;
    // Whether the tint is the plain see-through color of a card.
    private boolean mSeeThroughTint;
    private boolean mGlassBlurAvailable = true;
    private int mHeadsUpMaterial = BackgroundBlurDrawable.MATERIAL_NONE;
    private final RectF mGlassBounds = new RectF();
    private int mMaskAlpha;
    @Nullable private Paint mMaskPaint;
    @Nullable private Path mMaskPath;
    /** The fill of the card where there is no glass behind it. */
    private int mFill;
    /** Whether the card has the style of a heads-up over an app. */
    private boolean mHeadsUpCard;
    /** The line around the card, clear for none. */
    private int mEdgeColor = Color.TRANSPARENT;

    // Glass on the panel of the ColorOS shade
    private boolean mPanelGlass;
    /** How much of the panel is there. The card has the glass to that part, the fill to the rest. */
    private float mPanelShown;
    private int mPanelRadius;
    /** The height under which a card that is cut off fades out. */
    private static final float PANEL_GLASS_FADE_DP = 8f;
    private float mPanelCutAlpha = 1f;
    private int mPanelTint;
    // How far the corners of the stack reach into the card where it is cut off.
    private final PointF mClipTopCorner = new PointF();
    private final PointF mClipBottomCorner = new PointF();
    /** The part of this view that the stack shows. */
    private final Rect mPanelClip = new Rect();
    private final Rect mTempClip = new Rect();
    private final int[] mTempLocation = new int[2];
    private boolean mAppearing;

    // Press light
    private Paint mPressLight;
    private Path mLightPath;
    private ValueAnimator mLightFade;
    private float mLightX;
    private float mLightY;
    private boolean mHasHotspot;
    private boolean mLightPressed;

    public NotificationBackgroundView(Context context, AttributeSet attrs) {
        super(context, attrs);
        mDontModifyCorners = getResources().getBoolean(R.bool.config_clipNotificationsToOutline);
        mLightColoredStatefulColors = getResources().getColorStateList(
                R.color.notification_state_color_light);
        mDarkColoredStatefulColors = getResources().getColorStateList(
                R.color.notification_state_color_dark);
        if (mIsBlurSupported) {
            mNormalColor = SurfaceEffectColors.surfaceEffect1(getContext());
        } else {
            mNormalColor = mContext.getColor(
                    com.android.internal.R.color.materialColorSurfaceContainerHigh);
        }
        mBlurRadius = getResources().getDimensionPixelSize(
                R.dimen.notification_background_blur_radius);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();

        if (mBackground != null) setTint(mTintColor);
        createBlurDrawableIfNull();
        updateBlurDrawableVisibility();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (mBlurDrawable != null) {
            // Setting the blur drawable to invisible so that BackgroundBlurDrawable.Aggregator
            // stops holding a reference to this drawable in order to be garbage collected.
            mBlurDrawable.setVisible(false /* visible */, false /* restart */);
        }
        mBlurDrawable = null;
        if (mPanelGlass) {
            mPanelGlass = false;
            ColorOsPanelGlass.removeCard(this);
        }
        clearPressLight();

        super.onDetachedFromWindow();
    }

    /** Sets whether blur/translucency is supported for notification rows. */
    public void setIsBlurSupported(boolean isBlurSupported) {
        if (mIsBlurSupported != isBlurSupported) {
            mIsBlurSupported = isBlurSupported;
            setStatefulColors();
            invalidate();
        }
    }

    @Override
    public void onTargetVisibilityChanged(boolean targetVisible) {
        if (NotificationAddXOnHoverToDismiss.isUnexpectedlyInLegacyMode()) {
            return;
        }

        if (mDrawDismissButtonCutout != targetVisible) {
            mDrawDismissButtonCutout = targetVisible;
            if (mBackground != null) setTint(mTintColor);
            invalidate();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float clipTop = Math.max(mClipTopAmount, mTopOverlap);
        int clipBottomAmount = Math.max(mClipBottomAmount, mBottomOverlap);
        if (clipTop + clipBottomAmount < getActualHeight() || mExpandAnimationRunning) {
            canvas.save();
            if (!mExpandAnimationRunning) {
                canvas.clipRect(0, clipTop, getWidth(),
                        getActualHeight() - clipBottomAmount);
            }

            if (!NotificationAddXOnHoverToDismiss.isEnabled()) {
                if (mBackground != null) {
                    Rect bounds = calculateBackgroundBoundsInLegacyMode();
                    if (hasBlurRegion()) {
                        drawBlurRegion(canvas, bounds);
                    }

                    mBackground.setBounds(bounds);
                    mBackground.draw(canvas);
                    drawMask(canvas, bounds);
                    drawGlassRim(canvas, bounds);
                    drawPressLight(canvas, bounds);
                }
                canvas.restore();
                return;
            }

            Rect backgroundBounds = null;
            if (mBackground != null || mDrawDismissButtonCutout) {
                backgroundBounds = calculateBackgroundBounds();
            }

            if (mDrawDismissButtonCutout) {
                canvas.clipPath(calculateDismissButtonCutoutPath(backgroundBounds));
            }
            if (hasBlurRegion()) {
                drawBlurRegion(canvas, backgroundBounds);
            }
            if (mBackground != null) {
                mBackground.setBounds(backgroundBounds);
                mBackground.draw(canvas);
                drawMask(canvas, backgroundBounds);
                drawGlassRim(canvas, backgroundBounds);
                drawPressLight(canvas, backgroundBounds);
            }

            canvas.restore();
        }
    }

    /** Whether the row may blur what is behind the window: on the lock screen, or a heads-up. */
    private boolean isBlurBehindEnabled() {
        return mHeadsUpGlass || isLockscreenBlurForNotificationsEnabled();
    }

    private boolean hasBlurRegion() {
        return mBlurDrawable != null
                && (mPanelGlass || (mShouldBlurBehind && isBlurBehindEnabled()));
    }

    /**
     * Whether the card shows the plain see-through color, which turns into glass. A card with a
     * color of its own keeps that.
     */
    private boolean isGlassCard() {
        return mIsBlurSupported
                && mGlassBlurAvailable
                && mSeeThroughTint
                // Without Liquid Glass a heads-up has the blur of its style, and the fill on it.
                && ((mHeadsUpGlass && (LiquidGlass.isEnabled(getContext())
                                || mHeadsUpMaterial != BackgroundBlurDrawable.MATERIAL_NONE))
                        // The flat Nothing panel is opaque, so only the lock screen has glass then.
                        || (LiquidGlassShade.ownsShade(getContext())
                                && (mShouldBlurBehind
                                        || !ShadeColors.isNothingFlatPanel(getContext())))
                        // On the lock screen the ColorOS shade leaves the card as it is.
                        || (!mShouldBlurBehind
                                && LiquidGlassShade.isColorOsShade(getContext())));
    }

    /** Whether the card is drawn as glass now. */
    boolean isGlass() {
        return mGlassCard;
    }

    /** Whether the card is a plain see-through card resting in the shade, over its blur. */
    boolean hasShadeGlass() {
        return mIsBlurSupported && mGlassBlurAvailable && !mHeadsUpGlass && !mBlurHiddenInShelf
                && !mExpandAnimationRunning && mSeeThroughTint;
    }

    /** Without window blur the card keeps its own color, as there is nothing to frost. */
    public void setGlassBlurAvailable(boolean available) {
        if (mGlassBlurAvailable == available) return;
        mGlassBlurAvailable = available;
        if (mBackground != null) setTint(mTintColor);
    }

    /** Sets how strong the mask over the card is, which one has that is partly under another. */
    void setMask(float amount) {
        final int alpha = Math.round(255 * amount);
        if (mMaskAlpha == alpha) return;
        mMaskAlpha = alpha;
        if (mMaskPaint == null) {
            mMaskPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            mMaskPath = new Path();
        }
        final Context card = mCardContext != null ? mCardContext : getContext();
        mMaskPaint.setColor(card.getResources().getConfiguration().isNightModeActive()
                ? Color.BLACK : Color.WHITE);
        mMaskPaint.setAlpha(alpha);
        invalidate();
    }

    private void drawMask(Canvas canvas, Rect bounds) {
        if (mMaskAlpha == 0 || mExpandAnimationRunning) return;
        mGlassBounds.set(bounds);
        mMaskPath.rewind();
        mMaskPath.addRoundRect(mGlassBounds, mCornerRadii, Path.Direction.CW);
        canvas.drawPath(mMaskPath, mMaskPaint);
    }

    private void drawGlassRim(Canvas canvas, Rect bounds) {
        // The material of the heads-up draws its own edge.
        if (bounds.isEmpty() || !mGlassCard || (mPanelGlass && mPanelShown > 0f)
                || mHeadsUpMaterial != BackgroundBlurDrawable.MATERIAL_NONE) {
            return;
        }
        mGlassBounds.set(bounds);
        LiquidGlass.drawRim(canvas, mGlassBounds, mCornerRadii,
                getResources().getDisplayMetrics().density, /* darkEdge= */ !mCosGlass);
    }

    /** Sets whether the card is a heads-up that blurs the app behind it. */
    public void setHeadsUpGlass(boolean headsUpGlass) {
        if (mHeadsUpGlass == headsUpGlass) return;
        mHeadsUpGlass = headsUpGlass;
        updateGlass();
    }

    /** Draws the card anew after the look of the glass has changed. */
    public void updateGlass() {
        clearPressLight();
        updateBlurDrawableLook();
        if (mBackground != null) setTint(mTintColor);
    }

    /** Gives the blur the face that goes with the fill of a glass card over an app or wallpaper. */
    private void updateBlurMaterial() {
        if (mBlurDrawable == null) return;
        if (mPanelGlass) {
            mBlurDrawable.setMaterial(ColorOsPanelGlass.getCardMaterial());
            return;
        }
        final boolean hasFace = mGlassCard && mCardContext != null
                && mHeadsUpMaterial == BackgroundBlurDrawable.MATERIAL_NONE
                && (mHeadsUpGlass || mShouldBlurBehind);
        mBlurDrawable.setMaterial(
                hasFace ? LockscreenGlass.faceMaterial(mCardContext) : mHeadsUpMaterial);
    }

    private void updateBlurDrawableLook() {
        // The ColorOS shade has a material without Liquid Glass. The other styles do not take it.
        final boolean canHaveMaterial = mHeadsUpGlass && (LiquidGlass.isEnabled(getContext())
                || NotificationCardStyle.getHeadsUp() == SystemStyle.COLOR_OS);
        mHeadsUpMaterial = canHaveMaterial
                ? NotificationGlass.headsUpMaterial(getContext(),
                        BackgroundBlurDrawable.MATERIAL_HEADS_UP_DARK,
                        BackgroundBlurDrawable.MATERIAL_HEADS_UP_LIGHT)
                : BackgroundBlurDrawable.MATERIAL_NONE;
        if (mBlurDrawable == null) return;
        updateBlurMaterial();
        mBlurDrawable.setAlpha(blurRegionAlpha());
        final int radius;
        if (mPanelGlass) {
            radius = ColorOsPanelGlass.blurRadius(mPanelShown);
        } else if (mHeadsUpGlass) {
            radius = NotificationGlass.headsUpBlurRadius(getContext(), mBlurRadius);
        } else if (LiquidGlassShade.ownsShade(getContext())) {
            radius = LockscreenGlass.blurRadius(mBlurRadius);
        } else {
            radius = mBlurRadius;
        }
        mBlurDrawable.setBlurRadius(radius);
    }

    /**
     * Puts the card on the glass of the ColorOS shade, or takes it off. While it is drawn into a
     * layer, grows into an app, moves into the shelf or is cut out around its dismiss button it
     * only has its fill, as a blur region follows none of that.
     */
    private void updatePanelGlass() {
        final boolean panelGlass = mGlassCard && !mHeadsUpGlass && !mShouldBlurBehind
                && !mAppearing && !mExpandAnimationRunning && !mDrawDismissButtonCutout
                && !mBlurHiddenInShelf
                && isAttachedToWindow()
                && LiquidGlassShade.isColorOsShade(getContext());
        if (mPanelGlass == panelGlass) return;
        mPanelGlass = panelGlass;
        if (panelGlass) {
            mPanelShown = ColorOsPanelGlass.shown();
            mPanelClip.set(0, 0, getWidth(), Math.max(getHeight(), getActualHeight()));
            ColorOsPanelGlass.addCard(this);
            createBlurDrawableIfNull();
        } else {
            ColorOsPanelGlass.removeCard(this);
        }
        updateBlurDrawableLook();
        updateBlurDrawableVisibility();
    }

    @Override
    public void onPanelGlassChanged(float shown, @Nullable Rect clip, float clipTopRadius,
            float clipBottomRadius) {
        updateBlurMaterial();
        final int radius = ColorOsPanelGlass.blurRadius(shown);
        if (mPanelShown != shown || mPanelRadius != radius) {
            mPanelShown = shown;
            mPanelRadius = radius;
            updateBlurDrawableLook();
            updateFill();
            invalidate();
        }
        if (shown == 0f) return;
        final int width = getWidth();
        final int height = Math.max(getHeight(), getActualHeight());
        mTempClip.set(0, 0, width, height);
        final ExpandableNotificationRow row =
                getParent() instanceof ExpandableNotificationRow r ? r : null;
        // The clip has the size of the window, a card in the pile of ColorOS has its own.
        final float scale = row != null && row.getViewState().isPileScaled && row.getScaleY() > 0f
                ? row.getScaleY() : 1f;
        if (clip != null) {
            getLocationInWindow(mTempLocation);
            mTempClip.top = MathUtils.constrain(
                    Math.round((clip.top - mTempLocation[1]) / scale), 0, height);
            mTempClip.bottom = MathUtils.constrain(
                    Math.round((clip.bottom - mTempLocation[1]) / scale), 0, height);
            if (row == null || !row.shouldSkipHorizontalStackClip()) {
                mTempClip.left = MathUtils.constrain(
                        Math.round((clip.left - mTempLocation[0]) / scale), 0, width);
                mTempClip.right = MathUtils.constrain(
                        Math.round((clip.right - mTempLocation[0]) / scale), 0, width);
            }
        }
        final float inset = clip == null ? 0f : Math.max(0f, Math.min(
                mTempLocation[0] - clip.left,
                clip.right - mTempLocation[0] - width * scale));
        final boolean atTop = clip != null && mTempLocation[1] <= clip.top;
        final boolean atBottom = clip != null && mTempLocation[1] + height * scale >= clip.bottom;
        final boolean cornersChanged =
                setClipCorner(mClipTopCorner, atTop ? clipTopRadius : 0f, inset)
                | setClipCorner(mClipBottomCorner, atBottom ? clipBottomRadius : 0f, inset);
        if (cornersChanged || !mPanelClip.equals(mTempClip)) {
            mPanelClip.set(mTempClip);
            invalidate();
        }
    }

    /** Sets the part of a round corner that is left at an inset from the side of the stack. */
    private static boolean setClipCorner(PointF corner, float radius, float inset) {
        final float x = Math.max(0f, radius - inset);
        final float y = radius - (float) Math.sqrt(radius * radius - x * x);
        if (corner.equals(x, y)) return false;
        corner.set(x, y);
        return true;
    }

    /** Sets whether the row is drawn into a layer that appears or disappears. */
    void setAppearing(boolean appearing) {
        if (mAppearing == appearing) return;
        mAppearing = appearing;
        if (mBackground != null) setTint(mTintColor);
    }

    @Override
    public void onParentAlphaChanged(float alpha) {
        mAlphaPropagationHelper.setParentAlpha(alpha);
    }

    private Path calculateDismissButtonCutoutPath(Rect backgroundBounds) {
        // TODO(b/365585705): Adapt to RTL after the UX design is finalized.

        NotificationAddXOnHoverToDismiss.isUnexpectedlyInLegacyMode();

        Path path = new Path();

        final int left = backgroundBounds.left;
        final int right = backgroundBounds.right;
        final int top = backgroundBounds.top;
        final int bottom = backgroundBounds.bottom;

        // Generate the path clockwise from the left-top corner.
        path.moveTo(left, top);
        path.lineTo(right - 2 * convexR - concaveR, top);
        path.quadTo(right - convexR - concaveR, top, right - convexR - concaveR,
                top + convexR);
        path.quadTo(right - convexR - concaveR, top + convexR + concaveR, right - convexR,
                top + convexR + concaveR);
        path.quadTo(right, top + convexR + concaveR, right, top + 2 * convexR + concaveR);
        path.lineTo(right, bottom);
        path.lineTo(left, bottom);
        path.lineTo(left, top);

        return path;
    }

    private Rect calculateBackgroundBounds() {
        NotificationAddXOnHoverToDismiss.isUnexpectedlyInLegacyMode();

        int top = 0;
        int bottom = getActualHeight();
        if (mBottomIsRounded
                && mBottomAmountClips
                && !mExpandAnimationRunning) {
            bottom -= Math.max(mClipBottomAmount, mBottomOverlap);
        }
        final boolean alignedToRight = isAlignedToRight();
        final int width = getWidth();
        final int actualWidth = getActualWidth();

        int left = alignedToRight ? width - actualWidth : 0;
        int right = alignedToRight ? width : actualWidth;

        if (mExpandAnimationRunning) {
            // Horizontally center this background view inside of the container
            left = (int) ((width - actualWidth) / 2.0f);
            right = (int) (left + actualWidth);
        }

        return new Rect(left, top, right, bottom);
    }

    /**
     * @return Whether the background view should be right-aligned. This only matters if the
     * actualWidth is different than the full (measured) width. In other words, this is used to
     * define the short-shelf alignment.
     */
    protected boolean isAlignedToRight() {
        return isLayoutRtl();
    }

    private Rect calculateBackgroundBoundsInLegacyMode() {
        NotificationAddXOnHoverToDismiss.assertInLegacyMode();

        int top = 0;
        int bottom = getActualHeight();
        if (mBottomIsRounded
                && mBottomAmountClips
                && !mExpandAnimationRunning) {
            bottom -= Math.max(mClipBottomAmount, mBottomOverlap);
        }

        final boolean alignedToRight = isAlignedToRight();
        final int width = getWidth();
        final int actualWidth = getActualWidth();

        int left = alignedToRight ? width - actualWidth : 0;
        int right = alignedToRight ? width : actualWidth;

        if (mExpandAnimationRunning) {
            // Horizontally center this background view inside of the container
            left = (int) ((width - actualWidth) / 2.0f);
            right = (int) (left + actualWidth);
        }

        return new Rect(left, top, right, bottom);
    }

    @Override
    protected boolean verifyDrawable(Drawable who) {
        return super.verifyDrawable(who) || who == mBackground;
    }

    @Override
    protected void drawableStateChanged() {
        setState(getDrawableState());
        // Force a redraw to clear the focus ring when focus is lost.
        invalidate();
    }

    @Override
    public void drawableHotspotChanged(float x, float y) {
        super.drawableHotspotChanged(x, y);
        if (mBackground != null) {
            mBackground.setHotspot(x, y);
        }
        mLightX = x;
        mLightY = y;
        mHasHotspot = true;
        if (mLightPressed) invalidate();
    }

    @Override
    public void onVisibilityAggregated(boolean isVisible) {
        super.onVisibilityAggregated(isVisible);
        if (!isVisible) clearPressLight();
    }

    /** Whether the row is a plain glass card of the unlocked shade, which lights up on press. */
    private boolean canShowPressLight() {
        return mGlassCard && !mHeadsUpGlass && LiquidGlassShade.ownsShade(getContext())
                && getParent() instanceof ExpandableNotificationRow row
                && !row.isOnKeyguard() && !row.mDozing;
    }

    // Use the row's existing press state and local ripple coordinates. Neither the shade
    // nor its children need to give up a gesture to the light.
    private void updatePressLight(boolean pressed) {
        if (!pressed) mHasHotspot = false;
        if (pressed == mLightPressed) return;
        if (pressed) {
            if (!mHasHotspot || !canShowPressLight() || getId() != R.id.backgroundNormal
                    || !LiquidGlassShade.isCosStyle(getContext())) {
                return;
            }
            if (mPressLight == null) {
                mLightPath = new Path();
                mPressLight = new Paint(Paint.ANTI_ALIAS_FLAG);
                float radius = 88f * getResources().getDisplayMetrics().density;
                mPressLight.setShader(new RadialGradient(0, 0, radius,
                        0x38FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
            }
            if (mLightFade != null) mLightFade.cancel();
            mPressLight.setAlpha(255);
            invalidate();
        } else {
            if (mLightFade == null) {
                mLightFade = ValueAnimator.ofInt(255, 0);
                mLightFade.setDuration(240);
                mLightFade.addUpdateListener(animation -> {
                    mPressLight.setAlpha((int) animation.getAnimatedValue());
                    invalidate();
                });
            }
            mLightFade.start();
        }
        mLightPressed = pressed;
    }

    private void drawPressLight(Canvas canvas, Rect bounds) {
        if (mPressLight == null || mPressLight.getAlpha() == 0 || bounds.isEmpty()
                || !canShowPressLight() || mExpandAnimationRunning || mBlurHiddenInShelf) {
            return;
        }
        // Move the canvas, keeping the same gradient as the finger travels across the card.
        mGlassBounds.set(bounds);
        mGlassBounds.offset(-mLightX, -mLightY);
        mLightPath.rewind();
        mLightPath.addRoundRect(mGlassBounds, mCornerRadii, Path.Direction.CW);
        canvas.save();
        canvas.translate(mLightX, mLightY);
        canvas.drawPath(mLightPath, mPressLight);
        canvas.restore();
    }

    private void clearPressLight() {
        mHasHotspot = false;
        mLightPressed = false;
        if (mLightFade != null) mLightFade.cancel();
        if (mPressLight != null) mPressLight.setAlpha(0);
    }

    public void setShouldBlurBehind(boolean shouldBlurBehind) {
        if (mShouldBlurBehind == shouldBlurBehind
                || (shouldBlurBehind && !isBlurBehindEnabled())) {
            return;
        }

        mShouldBlurBehind = shouldBlurBehind;
        // The fill of the glass depends on what is behind it.
        if (mBackground != null) setTint(mTintColor);

        if (isAttachedToWindow()) {
            createBlurDrawableIfNull();
            updateBlurDrawableVisibility();
        }
    }

    /**
     * Blur regions are composited by SurfaceFlinger and ignore canvas clipping, so clip the
     * region bounds to the visible part of the row.
     */
    private void drawBlurRegion(Canvas canvas, Rect backgroundBounds) {
        final Rect bounds = mBlurBounds;
        bounds.set(backgroundBounds);
        if (!mExpandAnimationRunning) {
            bounds.top = Math.max(bounds.top, Math.max(mClipTopAmount, mTopOverlap));
            bounds.bottom = Math.min(bounds.bottom,
                    getActualHeight() - Math.max(mClipBottomAmount, mBottomOverlap));
        }
        // A heads-up unfolds within its clip bounds.
        final Rect clip = mHeadsUpGlass ? getClipBounds() : null;
        if (bounds.isEmpty() || (clip != null && !bounds.intersect(clip))
                || (mPanelGlass && !bounds.intersect(mPanelClip))) {
            return;
        }
        mBlurDrawable.setBounds(bounds);
        if (mPanelGlass) {
            // A corner that is cut off keeps its width and gets shorter.
            float top = Math.max(0f, mCornerRadii[1] - (bounds.top - backgroundBounds.top));
            float bottom = Math.max(0f,
                    mCornerRadii[5] - (backgroundBounds.bottom - bounds.bottom));
            float topX = top > 0f ? mCornerRadii[0] : 0f;
            float bottomX = bottom > 0f ? mCornerRadii[4] : 0f;
            if (bounds.top == mPanelClip.top) {
                top = Math.max(top, mClipTopCorner.y);
                topX = Math.max(topX, mClipTopCorner.x);
            }
            if (bounds.bottom == mPanelClip.bottom) {
                bottom = Math.max(bottom, mClipBottomCorner.y);
                bottomX = Math.max(bottomX, mClipBottomCorner.x);
            }
            mBlurDrawable.setCornerRadius(topX, top, topX, top, bottomX, bottom, bottomX, bottom);
            // The last bit of a card that slides under another would only be a bright line.
            mPanelCutAlpha = Math.min(1f, bounds.height()
                    / (PANEL_GLASS_FADE_DP * getResources().getDisplayMetrics().density));
            mBlurDrawable.setAlpha(blurRegionAlpha());
        } else {
            updateBlurDrawableCornerRadii();
        }
        mBlurDrawable.draw(canvas);
    }

    /** New clip bounds do not draw the view again, but the region of a heads-up depends on them. */
    @Override
    public void setClipBounds(Rect clipBounds) {
        super.setClipBounds(clipBounds);
        if (mHeadsUpGlass) {
            invalidate();
        }
    }

    /**
     * The blur region is not drawn with the view, so it takes the swipe alpha here. A heads-up is
     * not in the shelf, even while its row still has that state from the shade.
     */
    private int blurRegionAlpha() {
        return mBlurHiddenInShelf && !mHeadsUpGlass
                ? 0 : Math.round(mBlurDrawableAlpha * mSwipeAlpha
                        * (mPanelGlass ? mPanelShown * mPanelCutAlpha : 1f));
    }

    /** Fades the background fill, glass rim and blur region together during a swipe. */
    public void setSwipeAlpha(float alpha) {
        final float clamped = Math.max(0f, Math.min(1f, alpha));
        if (mSwipeAlpha == clamped) {
            return;
        }
        mSwipeAlpha = clamped;
        setAlpha(clamped);
        if (mBlurDrawable != null) {
            mBlurDrawable.setAlpha(blurRegionAlpha());
            invalidate();
        }
    }

    /** Drops the blur region while the row is fully in the shelf. */
    public void setBlurHiddenInShelf(boolean hidden) {
        if (mBlurHiddenInShelf == hidden) {
            return;
        }
        mBlurHiddenInShelf = hidden;
        if (mBackground != null) setTint(mTintColor);
        if (mBlurDrawable != null) {
            mBlurDrawable.setAlpha(blurRegionAlpha());
            invalidate();
        }
    }

    private void createBlurDrawableIfNull() {
        if ((mShouldBlurBehind || mPanelGlass) && mBlurDrawable == null) {
            mBlurDrawable = getViewRootImpl().createBackgroundBlurDrawable();
            updateBlurDrawableLook();
            mBlurDrawable.setXfermode(null);
            updateBackgroundRadii();
            mBlurDrawable.setVisible(false, false);
            mBlurDrawable.setAlpha(blurRegionAlpha());
        }
    }

    private void updateBlurDrawableVisibility() {
        if (mBlurDrawable != null) {
            // If we don't need to render blur, making the drawable invisible will stop ViewRootImpl
            // from dispatching its bounds to SF.
            final boolean visible = mShouldBlurBehind || mPanelGlass;
            mBlurDrawable.setVisible(visible, false);
            if (!visible) {
                mBlurDrawable.setBounds(0, 0, 0, 0);
            } else {
                // TODO(b/549753760): Best thing we can do right now to fetch the blur drawable
                // bounds to send to SF when it becomes visible. BackgroundBlurDrawble stops
                // tracking its position when it's made invisible. We should change that logic in
                // the future to continue tracking, while only dispatching when it's visible, but
                // for now this is the best we can do.
                invalidate();
            }
        }
    }

    private void updateFocusRingAppearanceIfFocused(@Nullable FocusRingDrawable focusRingDrawable) {
        if (focusRingDrawable != null && mFocused) {
            focusRingDrawable.updateFocusRingShapeAppearanceFromWrappedDrawable();
        }
    }

    /**
     * Stateful colors are colors that will overlay on the notification original color when one of
     * hover states, pressed states or other similar states is activated.
     */
    private void setStatefulColors() {
        Drawable statefulLayer = getStatefulBackgroundLayer();
        if (statefulLayer == null) {
            return;
        }
        if (mTintColor != mNormalColor) {
            ColorStateList newColor = ContrastColorUtil.isColorDark(mTintColor)
                    ? mDarkColoredStatefulColors : mLightColoredStatefulColors;
            ((GradientDrawable) statefulLayer.mutate()).setColor(newColor);
        }
    }

    /**
     * Sets a background drawable. As we need to change our bounds independently of layout, we need
     * the notion of a background independently of the regular View background..
     */
    public void setCustomBackground(Drawable background) {
        if (mBackground != null) {
            mBackground.setCallback(null);
            unscheduleDrawable(mBackground);
        }
        mBackground = background;
        mRippleColor = null;
        mEdgeColor = Color.TRANSPARENT;
        mBackground.mutate();
        if (mBackground != null) {
            mBackground.setCallback(this);
            setTint(mTintColor);
        }
        if (mBackground instanceof RippleDrawable) {
            ((RippleDrawable) mBackground).setForceSoftware(true);
        }
        updateBackgroundRadii();
        invalidate();
    }

    public void setCustomBackground(int drawableResId) {
        final Drawable d = mContext.getDrawable(drawableResId);
        setCustomBackground(d);
    }

    public Drawable getBaseBackgroundLayer() {
        return ((LayerDrawable) mBackground).getDrawable(0);
    }

    private Drawable getStatefulBackgroundLayer() {
        Drawable layer = ((LayerDrawable) mBackground).getDrawable(1);
        if (layer instanceof DrawableWrapper wrapper) {
            return wrapper.getDrawable();
        }
        return layer;
    }

    /** Sets the context that the colors of the card come from. */
    void setCardContext(Context cardContext) {
        mCardContext = cardContext;
    }

    public void setTint(int tintColor) {
        if (mCardContext == null) mCardContext = NotificationGlass.cardContext(getContext());
        Drawable baseLayer = getBaseBackgroundLayer();
        mTintColor = tintColor;
        mSeeThroughTint = tintColor == SurfaceEffectColors.surfaceEffect1(mCardContext);
        mGlassCard = isGlassCard();
        mCosGlass = mGlassCard && !mShouldBlurBehind
                && LiquidGlassShade.isCosStyle(getContext());
        updatePanelGlass();
        if (mIsBlurSupported) {
            final int color;
            if (!mGlassCard) {
                color = toFill(tintColor);
            } else if (mHeadsUpMaterial != BackgroundBlurDrawable.MATERIAL_NONE) {
                color = NotificationGlass.headsUpFill(getContext());
            } else {
                color = NotificationGlass.surface(getContext(), mCardContext,
                        mHeadsUpGlass || mShouldBlurBehind);
            }
            mFill = color;
            if (mPanelGlass) mPanelTint = NotificationGlass.materialTint(getContext(), color);
            updateFill();
            updateBlurMaterial();
        } else {
            baseLayer.mutate().setTintMode(PorterDuff.Mode.SRC_ATOP);
            baseLayer.setTint(tintColor);
        }
        updateEdge();
        setStatefulColors();
        invalidate();
    }

    /**
     * The fill of the card style in place of the plain see-through color. Any other color is the
     * one of the notification, or covers what is behind the card.
     */
    int toFill(int color) {
        if (!mIsBlurSupported || mGlassCard
                || (mHeadsUpCard ? !NotificationCardStyle.hasHeadsUp()
                        : !NotificationCardStyle.hasCards())) {
            return color;
        }
        if (mCardContext == null) mCardContext = NotificationGlass.cardContext(getContext());
        if (color != SurfaceEffectColors.surfaceEffect1(mCardContext)) return color;
        final NotificationCardStyle.Place place = mHeadsUpGlass
                ? NotificationCardStyle.Place.HEADS_UP
                : mShouldBlurBehind ? NotificationCardStyle.Place.LOCK_SCREEN
                : NotificationCardStyle.Place.SHADE;
        // The clear shortcuts and the clear cards of the lock screen belong together.
        if (place == NotificationCardStyle.Place.LOCK_SCREEN
                && CosFeatures.isOn(getContext(), CosFeature.LockscreenGlass)) {
            return color;
        }
        return NotificationCardStyle.fill(mHeadsUpCard, place, isCardNight(), color);
    }

    private boolean isCardNight() {
        return mCardContext.getResources().getConfiguration().isNightModeActive();
    }

    /** Sets whether the card has the style of a heads-up over an app. */
    void setHeadsUpCard(boolean headsUpCard) {
        if (mHeadsUpCard == headsUpCard) return;
        mHeadsUpCard = headsUpCard;
        if (mBackground != null) setTint(mTintColor);
    }

    /** Draws the line around a heads-up, which a light one needs on a light app. */
    private void updateEdge() {
        final int color = mHeadsUpCard && !mGlassCard
                ? NotificationCardStyle.headsUpEdge(isCardNight()) : Color.TRANSPARENT;
        if (mEdgeColor == color) return;
        mEdgeColor = color;
        ((GradientDrawable) getBaseBackgroundLayer().mutate())
                .setStroke(color == Color.TRANSPARENT ? 0 : 1, color);
    }

    /** The glass takes the place of the fill as the panel comes in, but for the tint set. */
    private void updateFill() {
        final int color = mPanelGlass
                ? ColorUtils.blendARGB(mFill, mPanelTint, mPanelShown)
                : mFill;
        ((GradientDrawable) getBaseBackgroundLayer().mutate()).setColor(color);
    }

    public void setActualHeight(int actualHeight) {
        if (mExpandAnimationRunning) {
            return;
        }
        mActualHeight = actualHeight;
        invalidate();
    }

    private int getActualHeight() {
        if (mExpandAnimationRunning && mExpandAnimationHeight > -1) {
            return mExpandAnimationHeight;
        } else if (mActualHeight > -1) {
            return mActualHeight;
        }
        return getHeight();
    }

    public void setActualWidth(int actualWidth) {
        mActualWidth = actualWidth;
    }

    private int getActualWidth() {
        if (mExpandAnimationRunning && mExpandAnimationWidth > -1) {
            return mExpandAnimationWidth;
        } else if (mActualWidth > -1) {
            return mActualWidth;
        }
        return getWidth();
    }

    public void setClipTopAmount(int clipTopAmount) {
        mClipTopAmount = clipTopAmount;
        invalidate();
    }

    /**
     * Sets the overlap on the top of the view with other views. As a result we should clip the
     * background and content such that no overlap is visible anymore.
     * This is related to setClipTopAmount, however it is a separate way to clip which is usually
     * then combined with the clipTopAmount to take the maximum.
     */
    public void setTopOverlap(int topOverlap) {
        mTopOverlap = topOverlap;
        invalidate();
    }

    /**
     * Sets the overlap on the bottom of the view with other views. As a result we should clip the
     * background and content such that no overlap is visible anymore.
     * This is related to setClipBottomAmount, however it is a separate way to clip which is usually
     * then combined with the clipBottomAmount to take the maximum.
     */
    public void setBottomOverlap(int bottomOverlap) {
        mBottomOverlap = bottomOverlap;
        invalidate();
    }

    public void setClipBottomAmount(int clipBottomAmount) {
        mClipBottomAmount = clipBottomAmount;
        invalidate();
    }

    @Override
    public boolean hasOverlappingRendering() {

        // Prevents this view from creating a layer when alpha is animating.
        return false;
    }

    private boolean isFocused(int[] drawableState) {
        if (drawableState != null) {
            for (int state : drawableState) {
                if (state == android.R.attr.state_focused) {
                    return true;
                }
            }
        }
        return false;
    }

    public void setState(int[] drawableState) {
        if (mHasHotspot || mLightPressed) {
            updatePressLight(ArrayUtils.contains(drawableState, android.R.attr.state_pressed));
        }
        if (mBackground != null && mBackground.isStateful()) {
            mBackground.setState(drawableState);
        }
        boolean focused = isFocused(drawableState);
        if (mFocused != focused) {
            mFocused = focused;
            updateFocusRingAppearanceIfFocused(FocusRingDrawable.find(mBackground));
        }
    }

    public void setRippleColor(int color) {
        if (mBackground instanceof RippleDrawable) {
            RippleDrawable ripple = (RippleDrawable) mBackground;
            ripple.setColor(ColorStateList.valueOf(color));
            mRippleColor = color;
        } else {
            mRippleColor = null;
        }
    }

    public void setDrawableAlpha(int drawableAlpha) {
        mDrawableAlpha = drawableAlpha;
        if (mExpandAnimationRunning) {
            return;
        }
        mBackground.setAlpha(drawableAlpha);
        mAlphaPropagationHelper.setSelfAlpha(drawableAlpha / 255.0f);
    }

    /**
     * Sets the current top and bottom radius for this background.
     */
    public void setRadius(float topRoundness, float bottomRoundness) {
        if (topRoundness == mCornerRadii[0] && bottomRoundness == mCornerRadii[4]) {
            return;
        }
        mBottomIsRounded = bottomRoundness != 0.0f;
        mCornerRadii[0] = topRoundness;
        mCornerRadii[1] = topRoundness;
        mCornerRadii[2] = topRoundness;
        mCornerRadii[3] = topRoundness;
        mCornerRadii[4] = bottomRoundness;
        mCornerRadii[5] = bottomRoundness;
        mCornerRadii[6] = bottomRoundness;
        mCornerRadii[7] = bottomRoundness;
        updateBackgroundRadii();
    }

    public void setBottomAmountClips(boolean clips) {
        if (clips != mBottomAmountClips) {
            mBottomAmountClips = clips;
            invalidate();
        }
    }

    @VisibleForTesting
    protected boolean isBlurEnabled() {
        return mBlurDrawable != null;
    }

    private void updateBackgroundRadii() {
        if (mDontModifyCorners) {
            return;
        }
        if (mBackground instanceof LayerDrawable layerDrawable) {
            int numberOfLayers = layerDrawable.getNumberOfLayers();
            for (int i = 0; i < numberOfLayers; i++) {
                Drawable layer = layerDrawable.getDrawable(i);
                Drawable drawable =
                        layer instanceof DrawableWrapper
                                ? ((DrawableWrapper) layer).getDrawable()
                                : layer;
                if (drawable instanceof GradientDrawable gradient) {
                    gradient.setCornerRadii(mCornerRadii);
                    if (layer instanceof FocusRingDrawable focusRingDrawable) {
                        updateFocusRingAppearanceIfFocused(focusRingDrawable);
                    }
                }
            }
        }
        updateBlurDrawableCornerRadii();
    }

    private void updateBlurDrawableCornerRadii() {
        if (mBlurDrawable != null && mShouldBlurBehind) {
            mBlurDrawable.setCornerRadius(mCornerRadii[0], mCornerRadii[1],
                    mCornerRadii[2], mCornerRadii[3], mCornerRadii[4], mCornerRadii[5],
                    mCornerRadii[6], mCornerRadii[7]);
        }
    }

    /** Set the current expand animation size. */
    public void setExpandAnimationSize(int width, int height) {
        mExpandAnimationHeight = height;
        mExpandAnimationWidth = width;
        invalidate();
    }

    public void setExpandAnimationRunning(boolean running) {
        mExpandAnimationRunning = running;
        if (mBackground instanceof LayerDrawable) {
            GradientDrawable gradientDrawable =
                    (GradientDrawable) ((LayerDrawable) mBackground).getDrawable(0);
            // Speed optimization: disable AA if transfer mode is not SRC_OVER. AA is not easy to
            // spot during animation anyways.
            gradientDrawable.setAntiAlias(!running);
        }
        if (!mExpandAnimationRunning) {
            setDrawableAlpha(mDrawableAlpha);
        }
        if (mBackground != null) setTint(mTintColor);
        invalidate();
    }

    @Override
    public void dump(PrintWriter pw, @NonNull String[] args) {
        pw.println("mDontModifyCorners: " + mDontModifyCorners);
        pw.println("mClipTopAmount: " + mClipTopAmount);
        pw.println("mClipBottomAmount: " + mClipBottomAmount);
        pw.println("mTopOverlap: " + mTopOverlap);
        pw.println("mBottomOverlap: " + mBottomOverlap);
        pw.println("mCornerRadii: " + Arrays.toString(mCornerRadii));
        pw.println("mBottomIsRounded: " + mBottomIsRounded);
        pw.println("mBottomAmountClips: " + mBottomAmountClips);
        pw.println("mActualWidth: " + mActualWidth);
        pw.println("mActualHeight: " + mActualHeight);
        pw.println("mTintColor: " + hexColorString(mTintColor));
        pw.println("mRippleColor: " + hexColorString(mRippleColor));
        pw.println("mBackground: " + DrawableDumpKt.dumpToString(mBackground));
        pw.println("mBlurDrawable: " + DrawableDumpKt.dumpToString(mBlurDrawable));
    }

    /** create a concise dump of this view's colors */
    public String toDumpString() {
        return "<NotificationBackgroundView"
                + " tintColor=" + hexColorString(mTintColor)
                + " rippleColor=" + hexColorString(mRippleColor)
                + " bgColor=" + DrawableDumpKt.getSolidColor(mBackground)
                + " blurEnabled=" + (mBlurDrawable != null)
                + ">";

    }
}
