/*
 * Copyright (C) 2026 The PenguinOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.pipeline.shared.ui

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Resources
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.util.LayoutDirection
import android.util.TypedValue
import kotlin.math.ceil

/**
 * ColorOS 17 style mobile icons: a small bold network type label ("4G", "5G++") and stepped
 * signal bars, shared by the Compose icons and the view-based status bar icon.
 */

/**
 * The ColorOS label for a RAT drawable as (base, raised suffix), from its resource name so that
 * overlays and the _updated, _default and _6rx variants all map, or null when there is no text
 * form. The top 5G tier Qualcomm reports as UWB is "5G++", as ColorOS shows it.
 */
fun cosNetworkTypeParts(context: Context, resId: Int): Pair<String, String>? {
    val name =
        try {
            context.resources.getResourceEntryName(resId)
        } catch (e: Resources.NotFoundException) {
            return null
        }
    val key =
        name.removePrefix("ic_")
            .removeSuffix("_updated")
            .removeSuffix("_default")
            .removeSuffix("_mobiledata")
            .removeSuffix("_6rx")
    return when (key) {
        "5g_uwb", "5g_plus_plus" -> "5G" to "++"
        "5g_uc" -> "5G" to "UC"
        "5g_uw" -> "5G" to "UW"
        "5g_plus" -> "5G" to "+"
        "5g_a" -> "5G" to "A"
        "5g_e" -> "5G" to "E"
        "5g", "5g_sa" -> "5G" to ""
        "4g_lte_plus", "4g_plus" -> "4G" to "+"
        "4g_lte", "4g" -> "4G" to ""
        "lte_plus" -> "LTE" to "+"
        "lte" -> "LTE" to ""
        "3g" -> "3G" to ""
        "h_plus" -> "H" to "+"
        "h" -> "H" to ""
        "e" -> "E" to ""
        "g" -> "G" to ""
        "1x" -> "1X" to ""
        else -> null
    }
}

/** Height of the ColorOS icon band the label and bars share, centred in their views. */
const val COS_ICON_BAND_SP = 12f
const val COS_LABEL_FONT_SP = 6.5f
/** How far under the top of the icon band the label's line ends. */
const val COS_LABEL_BOTTOM_SP = 6.5f
const val COS_SUPERSCRIPT_SCALE = 0.8f
const val COS_SUPERSCRIPT_SHIFT = 0.06f
private const val COS_HD_LABEL = "HD"
/** Room after the HD line for the first signal bar, which the label ends over, and a gap. */
private const val COS_HD_BAR_CLEARANCE_SP = 3.5f

private fun Context.sp(value: Float): Float =
    TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, resources.displayMetrics)

/**
 * Network type label for the view-based status bar icon. As tall as the type view, with the
 * label at the top of the centred icon band, like ColorOS. As wide as its text, so that its end
 * can be laid out over the first bar.
 *
 * With [hd] the HD calling mark is a second line in the same type, down at the foot of the
 * band, and the drawable stays wide enough to keep that line clear of the first bar. Without a
 * network type the mark takes the label's place.
 */
class CosNetworkTypeDrawable(
    private val context: Context,
    private val base: String,
    private val sup: String,
    private val heightSp: Float,
    private val hd: Boolean = false,
) : Drawable() {
    private var tint: ColorStateList? = null
    private val paint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            letterSpacing = -0.02f
        }
    private val supPaint = Paint(paint)
    private val ink = Rect()

    init {
        scaleText()
    }

    /** Follows the font scale, as the band and the height do. */
    private fun scaleText() {
        paint.textSize = context.sp(COS_LABEL_FONT_SP)
        supPaint.textSize = context.sp(COS_LABEL_FONT_SP * COS_SUPERSCRIPT_SCALE)
    }

    // The line at the top of the band, and the one at its foot when there are two.
    private val top = if (base.isEmpty() && hd) COS_HD_LABEL else base
    private val foot = if (base.isNotEmpty() && hd) COS_HD_LABEL else ""

    /** Where the ink of [text] starts and ends after its first glyph is moved to the edge. */
    private fun inkOf(text: String): Rect {
        paint.getTextBounds(text, 0, text.length, ink)
        return ink
    }

    private fun widthOf(text: String): Float =
        if (text.isEmpty()) 0f else paint.measureText(text) - inkOf(text).left

    override fun getIntrinsicHeight(): Int = Math.round(context.sp(heightSp))

    private fun topWidth(): Float =
        widthOf(top) + (if (sup.isEmpty()) 0f else supPaint.measureText(sup))

    override fun getIntrinsicWidth(): Int {
        scaleText()
        val footWidth =
            if (foot.isEmpty()) 0f else widthOf(foot) + context.sp(COS_HD_BAR_CLEARANCE_SP)
        return ceil(maxOf(topWidth(), footWidth)).toInt()
    }

    override fun onLayoutDirectionChanged(layoutDirection: Int): Boolean {
        invalidateSelf()
        return true
    }

    override fun draw(canvas: Canvas) {
        val color = tint?.getColorForState(state, tint!!.defaultColor) ?: 0xFFFFFFFF.toInt()
        paint.color = color
        supPaint.color = color
        val box = getBounds()
        val width = intrinsicWidth.toFloat()
        val scale = box.height() / intrinsicHeight.toFloat()
        canvas.save()
        canvas.translate(box.left.toFloat(), box.top.toFloat())
        canvas.scale(scale, scale)
        val height = intrinsicHeight.toFloat()
        val band = context.sp(COS_ICON_BAND_SP)
        val bandTop = (height - band) / 2f
        // The bars are at the other end in a right-to-left status bar.
        val rtl = layoutDirection == LayoutDirection.RTL
        // Both lines start at their ink, and neither leaves the drawable where the band is
        // as tall as the view.
        val topEdge = if (rtl) width - topWidth() else 0f
        val topInk = inkOf(top)
        val topStart = topEdge - topInk.left
        val baseline =
            maxOf(
                bandTop + context.sp(COS_LABEL_BOTTOM_SP) - paint.fontMetrics.descent,
                1f - topInk.top,
            )
        canvas.drawText(top, topStart, baseline, paint)
        if (sup.isNotEmpty()) {
            canvas.drawText(
                sup,
                topStart + paint.measureText(top),
                baseline - paint.textSize * COS_SUPERSCRIPT_SHIFT,
                supPaint,
            )
        }
        if (foot.isNotEmpty()) {
            val footEdge = if (rtl) width - widthOf(foot) else 0f
            val footInk = inkOf(foot)
            canvas.drawText(
                foot,
                footEdge - footInk.left,
                minOf(bandTop + band, height - 1f - footInk.bottom),
                paint,
            )
        }
        canvas.restore()
    }

    override fun setTintList(tint: ColorStateList?) {
        this.tint = tint
        invalidateSelf()
    }

    override fun isStateful(): Boolean = tint?.isStateful == true

    override fun onStateChange(state: IntArray): Boolean {
        invalidateSelf()
        return tint?.isStateful == true
    }

    override fun setAlpha(alpha: Int) {}

    override fun setColorFilter(colorFilter: ColorFilter?) {}

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/** Keep the fan and its traffic marks in the same slot as activity changes. */
internal class CosWifiDrawable(private val strength: Int) : Drawable() {
    private val paint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeCap = Paint.Cap.ROUND
            color = android.graphics.Color.WHITE
        }
    private var tint: ColorStateList? = null
    private var opacity = 255
    private var incoming = false
    private var outgoing = false

    fun setActivity(receiving: Boolean, sending: Boolean) {
        if (incoming == receiving && outgoing == sending) return
        incoming = receiving
        outgoing = sending
        invalidateSelf()
    }

    override fun getIntrinsicWidth() = 24

    // The status bar fixes the height and derives the width from this aspect ratio.
    override fun getIntrinsicHeight() = 16

    override fun draw(canvas: Canvas) {
        val count = canvas.save()
        canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
        canvas.scale(bounds.width() / 24f, bounds.height() / 16f)
        val color = tint?.let { it.getColorForState(state, it.defaultColor) } ?: android.graphics.Color.WHITE
        val full = android.graphics.Color.alpha(color) * opacity / 255
        paint.color = color
        paint.alpha = if (strength > 0) full else full / 3
        paint.style = Paint.Style.FILL
        canvas.drawCircle(12f, 14.25f, 1.7f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2.6f
        for (ring in 1..3) {
            val radius = 1.25f + 4.3f * ring
            paint.alpha = if (strength > ring) full else full / 3
            canvas.drawArc(
                12f - radius,
                15.5f - radius,
                12f + radius,
                15.5f + radius,
                222f,
                96f,
                false,
                paint,
            )
        }
        paint.strokeWidth = 1.45f
        paint.alpha = full
        if (layoutDirection == android.util.LayoutDirection.RTL) canvas.scale(-1f, 1f, 12f, 8f)
        if (incoming) {
            canvas.drawLine(16.5f, 13f, 18.6f, 15.2f, paint)
            canvas.drawLine(18.6f, 15.2f, 20.7f, 13f, paint)
        }
        if (outgoing) {
            canvas.drawLine(18.6f, 11.5f, 20.7f, 9.3f, paint)
            canvas.drawLine(20.7f, 9.3f, 22.8f, 11.5f, paint)
        }
        canvas.restoreToCount(count)
    }

    override fun setTintList(tint: ColorStateList?) {
        this.tint = tint
        invalidateSelf()
    }

    override fun isStateful() = tint?.isStateful == true

    override fun onStateChange(state: IntArray): Boolean {
        if (!isStateful) return false
        invalidateSelf()
        return true
    }

    override fun setAlpha(alpha: Int) {
        opacity = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/**
 * ColorOS stepped signal bars for the view-based status bar icon, driven by SignalDrawable's
 * packed level (level, number of levels, cut/carrier-change state).
 */
class CosSignalDrawable(private val context: Context, private val heightSp: Float) : Drawable() {
    private var tint: ColorStateList? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val clear =
        Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) }
    private val rect = RectF()

    private val numLevels: Int
        get() = ((level shr 8) and 0xff).coerceAtLeast(2)

    private val bars: Int
        get() = numLevels - 1

    private val barGapPx: Float
        get() = context.sp(if (bars >= 5) COS_GAP_FIVE_SP else COS_GAP_FOUR_SP)

    /** Width of one bar. The network type label ends over the first. */
    val barWidthPx: Float
        get() = (intrinsicWidth - barGapPx * (bars - 1)) / bars

    /** The signal level the bars show, for the binder's verbose log. */
    fun unpackLevel(): Int = level and 0xff

    override fun getIntrinsicHeight(): Int = Math.round(context.sp(heightSp))

    override fun getIntrinsicWidth(): Int =
        Math.round(context.sp(if (bars >= 5) COS_WIDTH_FIVE_SP else COS_WIDTH_FOUR_SP))

    override fun onLevelChange(level: Int): Boolean {
        invalidateSelf()
        return true
    }

    override fun draw(canvas: Canvas) {
        val color = tint?.getColorForState(state, tint!!.defaultColor) ?: 0xFFFFFFFF.toInt()
        val box = getBounds()
        val sx = box.width() / intrinsicWidth.toFloat()
        val sy = box.height() / intrinsicHeight.toFloat()
        val count = canvas.saveLayer(box.left.toFloat(), box.top.toFloat(),
            box.right.toFloat(), box.bottom.toFloat(), null)
        canvas.translate(box.left.toFloat(), box.top.toFloat())
        canvas.scale(sx, sy)
        val rtl = layoutDirection == android.util.LayoutDirection.RTL
        if (rtl) {
            canvas.scale(-1f, 1f, intrinsicWidth / 2f, 0f)
        }
        val n = bars
        val gap = barGapPx
        val width = intrinsicWidth.toFloat()
        val barWidth = barWidthPx
        val band = context.sp(COS_ICON_BAND_SP)
        val bottom = (intrinsicHeight + band) / 2f
        val step = if (n > 1) (band - barWidth) / (n - 1) else 0f
        val level = level and 0xff
        val radius = barWidth * 0.42f
        var x = 0f
        for (bar in 1..n) {
            val h = barWidth + step * (bar - 1)
            paint.color = color
            paint.alpha = if (level >= bar) Color.alpha(color) else (Color.alpha(color) * 0.3f).toInt()
            rect.set(x, bottom - h, x + barWidth, bottom)
            canvas.drawRoundRect(rect, radius, radius, paint)
            x += barWidth + gap
        }
        val stateBits = (this.level shr 16) and 0xff
        if (stateBits == STATE_CUT) {
            // No data: punch a hole at the bottom end and draw a small exclamation mark in it.
            val dot = context.sp(1.5f)
            val markHeight = context.sp(4.5f)
            val cx = width - context.sp(1f)
            val total = markHeight + context.sp(1f) + dot
            canvas.drawCircle(cx, bottom - total / 2, context.sp(5f), clear)
            paint.color = color
            rect.set(cx - dot / 2, bottom - total, cx + dot / 2, bottom - total + markHeight)
            canvas.drawRoundRect(rect, dot / 2, dot / 2, paint)
            canvas.drawCircle(cx, bottom - dot / 2, dot / 2, paint)
        }
        canvas.restoreToCount(count)
    }

    override fun setTintList(tint: ColorStateList?) {
        this.tint = tint
        invalidateSelf()
    }

    override fun isStateful(): Boolean = tint?.isStateful == true

    override fun onStateChange(state: IntArray): Boolean {
        invalidateSelf()
        return tint?.isStateful == true
    }

    override fun setAlpha(alpha: Int) {}

    override fun setColorFilter(colorFilter: ColorFilter?) {}

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    private object Color {
        fun alpha(color: Int): Int = (color ushr 24) and 0xff
    }

    companion object {
        private const val STATE_CUT = 2
        // The widths of the stock four and five bar icons. The gaps fill what the bars
        // (about 2.3sp and 2.1sp wide) leave.
        const val COS_WIDTH_FOUR_SP = 17f
        const val COS_WIDTH_FIVE_SP = 21f
        const val COS_GAP_FOUR_SP = 2.55f
        const val COS_GAP_FIVE_SP = 2.6f
    }
}
