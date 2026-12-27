/*
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.media.controls.shared

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.drawable.Animatable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.DrawableWrapper
import kotlin.math.hypot

private const val PROBE_SIZE = 48
/** The share of its box that a glyph fills in an icon without extra padding. */
private const val GLYPH_FILL = .75f
private const val MAX_SCALE = 2f

/**
 * Returns the icon of an app's own media action without wide transparent padding, so that its glyph
 * comes out as large as those of the other buttons, and never beyond a round button.
 */
fun Drawable.withoutWidePadding(): Drawable {
    if (this is Animatable || intrinsicWidth <= 0 || intrinsicHeight <= 0) return this
    val source = (this as? BitmapDrawable)?.bitmap
    val scale =
        if (source?.config == Bitmap.Config.HARDWARE) {
            // A software canvas cannot draw these.
            val copy = source.copy(Bitmap.Config.ARGB_8888, false) ?: return this
            ScaledIcon(BitmapDrawable(null, copy)).glyphScale().also { copy.recycle() }
        } else {
            ScaledIcon(this).glyphScale()
        }
    return ScaledIcon(this, scale)
}

/**
 * Draws [icon] at its own size and scales the result to the bounds. Drawn into other bounds, an
 * icon with padding in dp would change the share that its glyph takes.
 */
private class ScaledIcon(private val icon: Drawable, private val scale: Float = 1f) :
    DrawableWrapper(icon) {

    private val state =
        icon.constantState?.let { source ->
            object : ConstantState() {
                override fun newDrawable(): Drawable = ScaledIcon(source.newDrawable(), scale)

                override fun newDrawable(res: Resources?): Drawable =
                    ScaledIcon(source.newDrawable(res), scale)

                override fun getChangingConfigurations(): Int = source.changingConfigurations
            }
        }

    /** Lets each place that shows the icon have a copy of its own. */
    override fun getConstantState(): ConstantState? = state

    override fun onBoundsChange(bounds: Rect) {
        icon.setBounds(0, 0, icon.intrinsicWidth, icon.intrinsicHeight)
    }

    override fun draw(canvas: Canvas) {
        val bounds = bounds
        if (bounds.isEmpty) return
        val count = canvas.save()
        canvas.translate(bounds.exactCenterX(), bounds.exactCenterY())
        canvas.scale(
            scale * bounds.width() / icon.intrinsicWidth,
            scale * bounds.height() / icon.intrinsicHeight,
        )
        canvas.translate(-icon.intrinsicWidth / 2f, -icon.intrinsicHeight / 2f)
        icon.draw(canvas)
        canvas.restoreToCount(count)
    }
}

/** How much to enlarge the icon until the visible part fills its box like others. */
private fun Drawable.glyphScale(): Float {
    val w = intrinsicWidth
    val h = intrinsicHeight
    val probeW = if (w < h) (PROBE_SIZE * w / h).coerceAtLeast(1) else PROBE_SIZE
    val probeH = if (h < w) (PROBE_SIZE * h / w).coerceAtLeast(1) else PROBE_SIZE
    val bitmap = Bitmap.createBitmap(probeW, probeH, Bitmap.Config.ARGB_8888)
    setBounds(0, 0, probeW, probeH)
    draw(Canvas(bitmap))
    val pixels = IntArray(probeW * probeH)
    bitmap.getPixels(pixels, 0, probeW, 0, 0, probeW, probeH)
    bitmap.recycle()
    // The farthest visible pixel from the center decides, so that no part leaves the box or the
    // circle in it.
    var reach = 0f
    var radius = 0f
    for (y in 0 until probeH) {
        for (x in 0 until probeW) {
            if (pixels[y * probeW + x] ushr 24 >= 0x20) {
                val dx = maxOf(x + 1, probeW - x) - probeW / 2f
                val dy = maxOf(y + 1, probeH - y) - probeH / 2f
                reach = maxOf(reach, dx, dy)
                radius = maxOf(radius, hypot(dx, dy))
            }
        }
    }
    if (reach <= 0f) return 1f
    val fill = (GLYPH_FILL * PROBE_SIZE / (2 * reach)).coerceIn(1f, MAX_SCALE)
    return minOf(fill, PROBE_SIZE / (2 * radius))
}
