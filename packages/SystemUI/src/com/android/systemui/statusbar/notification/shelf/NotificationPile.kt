/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.notification.shelf

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.text.TextPaint
import android.text.TextUtils
import com.android.internal.graphics.ColorUtils
import com.android.systemui.cos.CosFont
import com.android.systemui.qs.shared.style.NotificationGlass
import com.android.systemui.res.R
import com.android.systemui.statusbar.notification.stack.ColorOsPileMath

/**
 * The shelf of the lock screen while the notifications lie in a pile, as in ColorOS: how many there
 * are, on the edge of the first card under the last notification.
 *
 * The edges are the cards themselves, which the stack puts there. The shelf lies over them without a
 * background. It has the number, the room of the edges in the height of the stack, and the tap that
 * opens the shade.
 */
class NotificationPile {
    private var firstEdge = 0f
    private var secondEdge = 0f
    private var gapAbove = 0f
    private var sides = 0f

    private var count = 0
    private var text = ""
    private var shownText = ""
    private var shownWidth = 0

    private val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }

    /**
     * Reads the sizes again.
     *
     * @param gap the space between two notifications, which the shelf is away from the last one
     */
    fun update(context: Context, gap: Int) {
        val resources = context.resources
        firstEdge = resources.getDimension(R.dimen.notification_pile_first_edge)
        secondEdge = resources.getDimension(R.dimen.notification_pile_second_edge)
        sides = resources.getDimension(R.dimen.notification_pile_corner_radius) * 2f
        gapAbove = gap.toFloat()
        // Not larger than the edge has room for at a large font size.
        val size = resources.getDimension(R.dimen.notification_pile_text_size)
        paint.textSize = minOf(size, firstEdge * MAX_TEXT_HEIGHT)
        paint.typeface = CosFont.typeface(context, 500)
        text = describe(context, count)
        shownWidth = 0
        updateColors(context)
    }

    /** Reads the color of the text on a notification again. */
    fun updateColors(context: Context) {
        val color =
            NotificationGlass.cardContext(context)
                .getColor(com.android.internal.R.color.materialColorOnSurface)
        paint.color = ColorUtils.setAlphaComponent(color, TEXT_ALPHA)
    }

    /** The height of the shelf with the edges. */
    fun height(): Int = (firstEdge + secondEdge - gapAbove).toInt()

    /**
     * Sets how many notifications are in the pile.
     *
     * @return whether that changes what is drawn
     */
    fun setCount(context: Context, count: Int): Boolean {
        if (this.count == count) return false
        this.count = count
        text = describe(context, count)
        shownWidth = 0
        return true
    }

    /** What the pile is for accessibility, null while there is nothing in it. */
    fun description(): CharSequence? = text.ifEmpty { null }

    private fun describe(context: Context, count: Int): String =
        if (count <= 0) ""
        else context.resources.getQuantityString(R.plurals.notification_pile_more, count, count)

    /** @param width the width of the notification above */
    fun draw(canvas: Canvas, width: Int) {
        if (width <= 0 || text.isEmpty()) return
        if (width != shownWidth) {
            shownWidth = width
            val room = width * ColorOsPileMath.FIRST_SCALE - sides
            shownText = TextUtils.ellipsize(text, paint, room, TextUtils.TruncateAt.END).toString()
        }
        val middle = firstEdge / 2f - gapAbove
        val baseline = middle - (paint.ascent() + paint.descent()) / 2f
        canvas.drawText(shownText, width / 2f, baseline, paint)
    }

    private companion object {
        const val TEXT_ALPHA = 0xB3
        const val MAX_TEXT_HEIGHT = 0.5f
    }
}
