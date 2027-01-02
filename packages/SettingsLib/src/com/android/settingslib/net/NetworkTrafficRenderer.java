/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.settingslib.net;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.TextPaint;

import java.text.DecimalFormat;

/**
 * Measures and draws the network traffic indicator in each of its styles. The status bar and the
 * preview in Settings both use it, so the preview is what the status bar shows.
 *
 * All sizes are in dp and do not follow the font size, as the icons next to it do not either.
 */
public final class NetworkTrafficRenderer {

    /** The faster direction, with the unit below it and an arrow for each direction. */
    public static final int STYLE_DEFAULT = 0;
    /** Both directions together, number and unit in nearly the same size, as in HyperOS 4. */
    public static final int STYLE_HYPEROS = 1;
    /** Both directions together, large bold figures close to a small "KB/S", as in ColorOS 15. */
    public static final int STYLE_COLOROS = 2;
    /** Both directions together in light figures over an equally large "K/s", as in One UI 9. */
    public static final int STYLE_ONE_UI = 3;
    /** One row for each direction, with an arrow in front. */
    public static final int STYLE_DUAL_ROW = 4;
    /** The faster direction in one line. */
    public static final int STYLE_SINGLE_LINE = 5;
    /** The faster direction in one line, in a filled pill. */
    public static final int STYLE_PILL = 6;
    public static final int STYLE_COUNT = 7;

    public static final int MODE_BOTH = 0;
    public static final int MODE_UPSTREAM = 1;
    public static final int MODE_DOWNSTREAM = 2;

    /** Largest padding that can be added to each side, in dp. */
    public static final int MAX_PADDING_DP = 12;

    private static final long KILO = 1000L;
    private static final long MEGA = KILO * KILO;
    private static final long GIGA = MEGA * KILO;

    /** HyperOS counts a kilobyte as 1024 bytes and goes on to megabytes above 999 of them. */
    private static final long HYPEROS_KILO = 1024L;
    private static final long HYPEROS_LAST_KILO = 999L;
    private static final String HYPEROS_FONT = "google-sans-flex";
    private static final String HYPEROS_FONT_AXES = "'wght' 900, 'wdth' 105";
    private static final float HYPEROS_NUMBER_SIZE = 7.2f;
    private static final float HYPEROS_UNIT_SIZE = 6.6f;
    /** Where its two lines stand, from the middle of the status bar, in dp. */
    private static final float HYPEROS_NUMBER_BASELINE = -1.93f;
    private static final float HYPEROS_UNIT_BASELINE = 6.24f;

    private static final int INACTIVE_ALPHA = 0x4D;

    /** Looks up the units, so that they can be translated. */
    public interface Units {
        /**
         * @param bits true for bits, false for bytes
         * @param prefix 0 for kilo, 1 for mega, 2 for giga
         */
        String get(boolean bits, int prefix);
    }

    private static final class Speed {
        String mNumber = "";
        String mUnit = "";
        String mShortUnit = "";
    }

    private final TextPaint mPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path mArrow = new Path();
    private final RectF mRect = new RectF();
    private final Units mUnits;
    private final Speed mFirst = new Speed();
    private final Speed mSecond = new Speed();
    private DecimalFormat mFormat02;
    private DecimalFormat mFormat11;
    private DecimalFormat mFormat20;
    private DecimalFormat mFormat00;
    private DecimalFormat mFormat10;

    private Typeface mRegular = Typeface.DEFAULT;
    private Typeface mMedium = Typeface.DEFAULT;
    private Typeface mBold = Typeface.DEFAULT_BOLD;
    private Typeface mHyperOs = Typeface.DEFAULT_BOLD;
    private float mDensity;
    private int mStyle = STYLE_DEFAULT;
    private int mMode = MODE_BOTH;
    private boolean mBits;
    private boolean mHideArrows;
    private long mTx;
    private long mRx;

    public NetworkTrafficRenderer(float density, Units units) {
        mDensity = density;
        mUnits = units;
        onConfigurationChanged(density);
    }

    /** Call this when the density or the language changes. */
    public void onConfigurationChanged(float density) {
        mDensity = density;
        mFormat02 = new DecimalFormat("0.##");
        mFormat11 = new DecimalFormat("#0.#");
        mFormat20 = new DecimalFormat("##0");
        mFormat00 = new DecimalFormat("0.00");
        mFormat10 = new DecimalFormat("0.0");
        updateTexts();
    }

    /** Sets the font family. The weights are made from it. */
    public void setFontFamily(String family) {
        final Typeface base = Typeface.create(family, Typeface.NORMAL);
        mRegular = Typeface.create(base, 400, false);
        mMedium = Typeface.create(base, 600, false);
        mBold = Typeface.create(base, 700, false);
        setHyperOsFont();
    }

    /**
     * The font of HyperOS is not there, so Google Sans Flex is made as wide and heavy as it. It
     * has lower figures, which the sizes make up for. A font that the user has picked comes first.
     */
    private void setHyperOsFont() {
        mHyperOs = mBold;
        final Typeface flex = Typeface.create(HYPEROS_FONT, Typeface.NORMAL);
        if (flex != Typeface.getSystemTypeface(HYPEROS_FONT)) return;
        final Paint paint = new Paint();
        paint.setTypeface(Typeface.create(flex, 900, false));
        paint.setFontVariationSettings(HYPEROS_FONT_AXES);
        mHyperOs = paint.getTypeface();
    }

    public void setStyle(int style) {
        mStyle = style >= 0 && style < STYLE_COUNT ? style : STYLE_DEFAULT;
        updateTexts();
    }

    public void setMode(int mode) {
        mMode = mode;
        updateTexts();
    }

    public void setBits(boolean bits) {
        mBits = bits;
        updateTexts();
    }

    public void setHideArrows(boolean hide) {
        mHideArrows = hide;
    }

    /** Sets the speeds in bytes per second. Returns whether the picture changes. */
    public boolean setSpeeds(long tx, long rx) {
        final String first = mFirst.mNumber + mFirst.mUnit;
        final String second = mSecond.mNumber + mSecond.mUnit;
        final int arrows = activeArrows();
        mTx = tx;
        mRx = rx;
        updateTexts();
        return !first.equals(mFirst.mNumber + mFirst.mUnit)
                || !second.equals(mSecond.mNumber + mSecond.mUnit) || arrows != activeArrows();
    }

    private boolean showsUp() {
        return mMode != MODE_DOWNSTREAM;
    }

    private boolean showsDown() {
        return mMode != MODE_UPSTREAM;
    }

    private boolean hasTwoRows() {
        return mMode == MODE_BOTH && mStyle == STYLE_DUAL_ROW;
    }

    /** The styles of other systems, which show one speed for both directions and no arrows. */
    private boolean isSum() {
        return mStyle == STYLE_HYPEROS || mStyle == STYLE_COLOROS || mStyle == STYLE_ONE_UI;
    }

    /** Bit 0 is set for upload, bit 1 for download. */
    private int activeArrows() {
        final long tx = showsUp() ? mTx : 0;
        final long rx = showsDown() ? mRx : 0;
        if (tx <= 0 && rx <= 0) return 0;
        if (tx == rx) return 3;
        return tx > rx ? 1 : 2;
    }

    private void updateTexts() {
        if (mFormat02 == null) return;
        if (hasTwoRows()) {
            format(mTx, mFirst);
            format(mRx, mSecond);
            return;
        }
        final long tx = showsUp() ? mTx : 0;
        final long rx = showsDown() ? mRx : 0;
        format(isSum() ? tx + rx : Math.max(tx, rx), mFirst);
        mSecond.mNumber = "";
        mSecond.mUnit = "";
    }

    private void format(long speed, Speed out) {
        if (mBits) speed *= 8;
        final int prefix;
        final double value;
        if (mStyle == STYLE_HYPEROS && !mBits) {
            // It has no gigabytes either
            final boolean isMega = speed > HYPEROS_LAST_KILO * HYPEROS_KILO;
            prefix = isMega ? 1 : 0;
            value = speed / (double) (isMega ? HYPEROS_KILO * HYPEROS_KILO : HYPEROS_KILO);
        } else if (speed >= GIGA) {
            prefix = 2;
            value = speed / (double) GIGA;
        } else if (speed >= MEGA) {
            prefix = 1;
            value = speed / (double) MEGA;
        } else {
            prefix = 0;
            value = speed / (double) KILO;
        }
        final DecimalFormat format;
        if (isSum()) {
            // Always three digits: 0.07, 49.0, 392
            format = value >= 99.95 ? mFormat20 : value >= 9.995 ? mFormat10 : mFormat00;
        } else if (value >= 100) {
            format = mFormat20;
        } else if (value >= 10 || mStyle == STYLE_DUAL_ROW) {
            // The rows are small, so they do with one digit less
            format = mFormat11;
        } else {
            format = mFormat02;
        }
        out.mNumber = format.format(value);
        out.mUnit = mUnits.get(mBits, prefix);
        if (mStyle == STYLE_COLOROS && !mBits) {
            out.mUnit = out.mUnit.toUpperCase();
        } else if (mStyle == STYLE_HYPEROS && !mBits) {
            out.mUnit = out.mUnit.substring(0, 1).toUpperCase() + out.mUnit.substring(1);
        }
        // "kB/s" to "K/s"
        final int slash = out.mUnit.indexOf('/');
        out.mShortUnit = slash > 0
                ? out.mUnit.substring(0, 1).toUpperCase() + out.mUnit.substring(slash) : out.mUnit;
    }

    private float dp(float value) {
        return value * mDensity;
    }

    private float textWidth(String text, float size, Typeface face) {
        mPaint.setTypeface(face);
        mPaint.setTextSize(dp(size));
        return mPaint.measureText(text);
    }

    private float rowWidth(Speed speed) {
        return arrowColumn(5f) + textWidth(speed.mNumber + " " + speed.mUnit, 7f, mBold);
    }

    private float arrowColumn(float width) {
        return mHideArrows ? 0 : dp(width + 2);
    }

    /** The width of the content, with nothing around it. */
    public float measureWidth() {
        switch (mStyle) {
            case STYLE_HYPEROS:
                return Math.max(textWidth(mFirst.mNumber, HYPEROS_NUMBER_SIZE, mHyperOs),
                        textWidth(mFirst.mUnit, HYPEROS_UNIT_SIZE, mHyperOs));
            case STYLE_COLOROS:
                return Math.max(textWidth(mFirst.mNumber, 9.3f, mBold),
                        textWidth(mFirst.mUnit, 6.3f, mBold));
            case STYLE_ONE_UI:
                return Math.max(textWidth(mFirst.mNumber, 9.2f, mRegular),
                        textWidth(mFirst.mShortUnit, 9f, mRegular));
            case STYLE_DUAL_ROW:
                return hasTwoRows() ? Math.max(rowWidth(mFirst), rowWidth(mSecond))
                        : rowWidth(mFirst);
            case STYLE_SINGLE_LINE:
                return arrowColumn(6f)
                        + textWidth(mFirst.mNumber + mFirst.mShortUnit, 11f, mMedium);
            case STYLE_PILL:
                return dp(14) + arrowColumn(5f)
                        + textWidth(mFirst.mNumber + " " + mFirst.mUnit, 8.5f, mBold);
            default:
                return Math.max(textWidth(mFirst.mNumber, 7.5f, mBold),
                        textWidth(mFirst.mUnit, 6.5f, mBold)) + (mHideArrows ? 0 : dp(12));
        }
    }

    /** Draws into the box from (left, 0) to (left + width, height). */
    public void draw(Canvas canvas, float left, float width, float height, int color) {
        final float middle = height / 2f;
        final float center = left + width / 2f;
        final float start = left + (width - measureWidth()) / 2f;
        switch (mStyle) {
            case STYLE_HYPEROS:
                drawBaseline(canvas, mFirst.mNumber, center,
                        middle + dp(HYPEROS_NUMBER_BASELINE), HYPEROS_NUMBER_SIZE, mHyperOs,
                        Paint.Align.CENTER, color);
                drawBaseline(canvas, mFirst.mUnit, center, middle + dp(HYPEROS_UNIT_BASELINE),
                        HYPEROS_UNIT_SIZE, mHyperOs, Paint.Align.CENTER, color);
                break;
            // Sizes and gaps are measured from screenshots of these systems
            case STYLE_COLOROS:
                drawStack(canvas, mFirst.mUnit, center, middle, 9.3f, 6.3f, 0.8f, mBold, color);
                break;
            case STYLE_ONE_UI:
                drawStack(canvas, mFirst.mShortUnit, center, middle, 9.2f, 9f, 1.1f, mRegular,
                        color);
                break;
            case STYLE_DUAL_ROW:
                final float end = left + (width + measureWidth()) / 2f;
                if (hasTwoRows()) {
                    drawRow(canvas, mFirst, true, start, end, middle - dp(4.5f), color);
                    drawRow(canvas, mSecond, false, start, end, middle + dp(4.5f), color);
                } else {
                    drawRow(canvas, mFirst, mMode == MODE_UPSTREAM, start, end, middle, color);
                }
                break;
            case STYLE_SINGLE_LINE:
                drawDirection(canvas, start, middle, 6f, color);
                drawText(canvas, mFirst.mNumber + mFirst.mShortUnit, start + arrowColumn(6f),
                        middle, 11f, mMedium, Paint.Align.LEFT, color);
                break;
            case STYLE_PILL:
                mFill.setColor(color);
                mRect.set(start, middle - dp(8), start + measureWidth(), middle + dp(8));
                canvas.drawRoundRect(mRect, dp(8), dp(8), mFill);
                // Text in the color that stands out from the pill
                final int inner = luminance(color) > 0.5f ? Color.BLACK : Color.WHITE;
                drawDirection(canvas, start + dp(7), middle, 5f, inner);
                drawText(canvas, mFirst.mNumber + " " + mFirst.mUnit,
                        start + dp(7) + arrowColumn(5f), middle, 8.5f, mBold, Paint.Align.LEFT,
                        inner);
                break;
            default:
                final float text = measureWidth() - (mHideArrows ? 0 : dp(12));
                drawStack(canvas, mFirst.mUnit, start + text / 2f, middle, 7.5f, 6.5f, 2.5f, mBold,
                        color);
                if (!mHideArrows) {
                    final int active = activeArrows();
                    final float x = start + text + dp(2);
                    drawArrow(canvas, x + dp(2.5f), middle - dp(2.5f), 5f, 8f, true,
                            (active & 1) != 0 ? color : fade(color));
                    drawArrow(canvas, x + dp(7.5f), middle + dp(2.5f), 5f, 8f, false,
                            (active & 2) != 0 ? color : fade(color));
                }
                break;
        }
    }

    private static float luminance(int color) {
        return Color.luminance(color | 0xFF000000);
    }

    private static int fade(int color) {
        return (color & 0x00FFFFFF) | ((Color.alpha(color) * INACTIVE_ALPHA / 255) << 24);
    }

    /** Number above unit. The heights are those of the figures, so that the gap is what is seen. */
    private void drawStack(Canvas canvas, String unit, float center, float middle,
            float numberSize, float unitSize, float gap, Typeface face, int color) {
        final float numberHeight = capHeight(numberSize);
        final float unitHeight = capHeight(unitSize);
        final float space = dp(gap);
        final float top = middle - (numberHeight + space + unitHeight) / 2f;
        drawText(canvas, mFirst.mNumber, center, top + numberHeight / 2f, numberSize, face,
                Paint.Align.CENTER, color);
        drawText(canvas, unit, center, top + numberHeight + space + unitHeight / 2f,
                unitSize, face, Paint.Align.CENTER, color);
    }

    private void drawRow(Canvas canvas, Speed speed, boolean up, float start, float end,
            float middle, int color) {
        if (!mHideArrows) {
            final long value = up ? mTx : mRx;
            drawArrow(canvas, start + dp(2.5f), middle, 5f, 6f, up,
                    value > 0 ? color : fade(color));
        }
        drawText(canvas, speed.mNumber + " " + speed.mUnit, end, middle, 7f, mBold,
                Paint.Align.RIGHT, color);
    }

    /** One arrow for the direction that is shown. Without traffic it is faded. */
    private void drawDirection(Canvas canvas, float left, float middle, float width, int color) {
        if (mHideArrows) return;
        final int active = activeArrows();
        final boolean up = mMode == MODE_UPSTREAM || (mMode == MODE_BOTH && active == 1);
        drawArrow(canvas, left + dp(width / 2f), middle, width, width * 1.5f, up,
                active != 0 ? color : fade(color));
    }

    private void drawArrow(Canvas canvas, float center, float middle, float width, float height,
            boolean up, int color) {
        final float w = dp(width) / 2f;
        final float h = dp(height) / 2f;
        final float stem = w * 0.36f;
        final float dir = up ? 1 : -1;
        final float neck = middle - dir * (h - w * 1.05f);
        mArrow.rewind();
        mArrow.moveTo(center, middle - dir * h);
        mArrow.lineTo(center + w, neck);
        mArrow.lineTo(center + stem, neck);
        mArrow.lineTo(center + stem, middle + dir * h);
        mArrow.lineTo(center - stem, middle + dir * h);
        mArrow.lineTo(center - stem, neck);
        mArrow.lineTo(center - w, neck);
        mArrow.close();
        mFill.setColor(color);
        canvas.drawPath(mArrow, mFill);
    }

    private float capHeight(float size) {
        return dp(size) * 0.71f;
    }

    private void drawText(Canvas canvas, String text, float x, float middle, float size,
            Typeface face, Paint.Align align, int color) {
        drawBaseline(canvas, text, x, middle + capHeight(size) / 2f, size, face, align, color);
    }

    private void drawBaseline(Canvas canvas, String text, float x, float baseline, float size,
            Typeface face, Paint.Align align, int color) {
        mPaint.setTypeface(face);
        mPaint.setTextSize(dp(size));
        mPaint.setTextAlign(align);
        mPaint.setColor(color);
        canvas.drawText(text, x, baseline, mPaint);
        mPaint.setTextAlign(Paint.Align.LEFT);
    }

    /** What a screen reader says. */
    public String describe() {
        final String first = mFirst.mNumber + " " + mFirst.mUnit;
        return hasTwoRows() ? first + ", " + mSecond.mNumber + " " + mSecond.mUnit : first;
    }
}
