/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.notification.shelf

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.text.TextPaint
import android.text.TextUtils
import android.util.MathUtils
import com.android.internal.graphics.ColorUtils
import com.android.systemui.cos.CosFont
import com.android.systemui.qs.shared.style.NotificationGlass
import com.android.systemui.res.R

/**
 * Draws the notifications in the shelf as a pile, as ColorOS does: the edges of up to two cards
 * that lie under the last notification, each narrower than the one above it, with how many there
 * are on the first of them.
 *
 * The shelf itself stays what it is. It has the place, the fades and the click that opens the
 * shade, and the notifications in it stay hidden, so nothing of them can be seen or swiped here.
 */
class NotificationPile {
    /** Whether the shelf is a pile. It stays one line of icons where the window is low. */
    var isOn = false
        private set

    private var firstEdge = 0f
    private var secondEdge = 0f
    private var gapAbove = 0f
    private var radius = 0f
    private var cut = 0f

    private var inPile = 0f
    private var count = 0
    private var text = ""

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val card = Path()
    private val above = Path()
    private var builtWidth = 0
    private var textColor = Color.WHITE
    private val first = Path()
    private val second = Path()
    private var shownText = ""

    /**
     * Reads the sizes again.
     *
     * @param isEnabled whether the user wants the pile
     * @param gap the space between two notifications, which the shelf is away from the last one
     */
    fun update(context: Context, isEnabled: Boolean, gap: Int) {
        val resources = context.resources
        isOn = isEnabled && resources.configuration.screenHeightDp >= MIN_WINDOW_HEIGHT_DP
        firstEdge = resources.getDimension(R.dimen.notification_pile_first_edge)
        secondEdge = resources.getDimension(R.dimen.notification_pile_second_edge)
        radius = resources.getDimension(R.dimen.notification_corner_radius)
        cut = resources.displayMetrics.density * CUT_DP
        gapAbove = gap.toFloat()
        // Not larger than the edge has room for at a large font size.
        val size = resources.getDimension(R.dimen.notification_pile_text_size)
        textPaint.textSize = minOf(size, firstEdge * MAX_TEXT_HEIGHT)
        textPaint.typeface = CosFont.typeface(context, 500)
        text = describe(context, count)
        updateColors(context)
        builtWidth = 0
    }

    /** Reads the color of the text on a notification again. */
    fun updateColors(context: Context) {
        textColor =
            NotificationGlass.cardContext(context)
                .getColor(com.android.internal.R.color.materialColorOnSurface)
    }

    /** The height of the shelf as a pile. */
    fun height(): Int = (firstEdge + secondEdge - gapAbove).toInt()

    /**
     * Sets how many notifications are in the pile, with a part for one that is on its way.
     *
     * @return whether that changes what is drawn
     */
    fun setAmount(context: Context, amount: Float): Boolean {
        val whole = (amount + 0.001f).toInt()
        // More than two don't look different.
        val shown = minOf(amount, 2f)
        if (shown == inPile && whole == count) return false
        inPile = shown
        if (whole != count) {
            count = whole
            text = describe(context, whole)
        }
        builtWidth = 0
        return true
    }

    /** What the pile is for accessibility, null while there is nothing in it. */
    fun description(): CharSequence? = text.ifEmpty { null }

    private fun describe(context: Context, count: Int): String =
        if (count <= 0) ""
        else context.resources.getQuantityString(R.plurals.notification_pile_more, count, count)

    /**
     * @param background the color of a notification, which can be see-through
     * @param width the width of the notification above
     */
    fun draw(canvas: Canvas, background: Int, width: Int) {
        if (width <= 0 || inPile <= 0f) return
        if (width != builtWidth) {
            builtWidth = width
            build(width.toFloat())
            shownText =
                TextUtils.ellipsize(
                        text,
                        textPaint,
                        width * FIRST_SCALE - radius * 2,
                        TextUtils.TruncateAt.END,
                    )
                    .toString()
        }
        val secondAmount = MathUtils.constrain(inPile - 1f, 0f, 1f)
        if (secondAmount > 0f) {
            paint.color = masked(background, textColor, SECOND_MASK)
            paint.alpha = (Color.alpha(paint.color) * secondAmount).toInt()
            canvas.drawPath(second, paint)
        }
        paint.color = masked(background, textColor, FIRST_MASK)
        canvas.drawPath(first, paint)
        if (shownText.isNotEmpty()) {
            textPaint.color = ColorUtils.setAlphaComponent(textColor, TEXT_ALPHA)
            val middle = (firstEdge + cut) / 2f - gapAbove
            val baseline = middle - (textPaint.ascent() + textPaint.descent()) / 2f
            canvas.drawText(shownText, width / 2f, baseline, textPaint)
        }
    }

    /** What can be seen of the two cards, without what is behind the one above each. */
    private fun build(width: Float) {
        val top = -gapAbove
        val firstBottom = top + firstEdge * minOf(inPile, 1f)
        val secondBottom = firstBottom + secondEdge * MathUtils.constrain(inPile - 1f, 0f, 1f)
        edge(first, width, FIRST_SCALE, top, firstBottom, aboveScale = 1f)
        edge(second, width, SECOND_SCALE, firstBottom, secondBottom, aboveScale = FIRST_SCALE)
    }

    private fun edge(
        out: Path,
        width: Float,
        scale: Float,
        top: Float,
        bottom: Float,
        aboveScale: Float,
    ) {
        setCard(card, width, scale, bottom, 0f)
        // A bit larger than the card is, so that a line stays between the two.
        setCard(above, width, aboveScale, top, cut)
        out.reset()
        out.op(card, above, Path.Op.DIFFERENCE)
    }

    private fun setCard(path: Path, width: Float, scale: Float, bottom: Float, extra: Float) {
        val inset = width * (1f - scale) / 2f - extra
        val corner = radius * scale + extra
        path.reset()
        path.addRoundRect(
            inset,
            bottom - firstEdge - secondEdge - radius * 2f,
            width - inset,
            bottom + extra,
            corner,
            corner,
            Path.Direction.CW,
        )
    }

    /** Each card that is further down is a bit more like the text, so that the edges show. */
    private fun masked(background: Int, content: Int, amount: Float): Int {
        val alpha = Color.alpha(background)
        val mixed =
            ColorUtils.blendARGB(ColorUtils.setAlphaComponent(background, 255), content, amount)
        return ColorUtils.setAlphaComponent(mixed, alpha)
    }

    private companion object {
        const val FIRST_SCALE = 0.9f
        const val SECOND_SCALE = 0.8f
        const val FIRST_MASK = 0.04f
        const val SECOND_MASK = 0.08f
        const val TEXT_ALPHA = 0xB3
        const val MAX_TEXT_HEIGHT = 0.5f
        const val CUT_DP = 1f
        const val MIN_WINDOW_HEIGHT_DP = 480
    }
}
