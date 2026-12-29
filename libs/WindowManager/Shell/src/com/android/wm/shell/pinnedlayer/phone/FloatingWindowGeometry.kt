// SPDX-License-Identifier: Apache-2.0
package com.android.wm.shell.pinnedlayer.phone

import android.content.pm.ActivityInfo
import android.graphics.Rect
import com.android.wm.shell.windowdecor.dragresize.DragPositioningCallback.*
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Geometry shared by floating resize, rotation and persistence. */
object FloatingWindowGeometry {
    const val DEFAULT_SCALE = 1f / 1.3f
    const val MIN_SCALE = .5f
    // tan(22.5°): drags closer to an axis than to a diagonal change the ratio
    private const val AXIS_DRAG_TANGENT = .4142f

    fun movedBaseBounds(base: Rect, start: Rect, end: Rect): Rect? {
        val dx = end.left - start.left
        val dy = end.top - start.top
        if (dx == 0 && dy == 0) return null
        return Rect(base).apply { offset(dx, dy) }
    }

    fun entryScale(visible: Rect, stable: Rect): Float {
        if (visible.isEmpty || stable.isEmpty) return 1f
        return max(DEFAULT_SCALE, max(visible.width().toFloat() / stable.width(),
            visible.height().toFloat() / stable.height())).coerceAtMost(1f)
    }

    /** [bounds] shrunk at its own ratio if larger than [stable], then moved inside it. */
    fun inside(bounds: Rect, stable: Rect): Rect {
        if (stable.isEmpty) return Rect(bounds)
        val factor = minOf(1f, stable.width().toFloat() / bounds.width(),
            stable.height().toFloat() / bounds.height())
        val width = if (factor < 1f) (bounds.width() * factor).roundToInt()
            .coerceIn(1, stable.width()) else bounds.width()
        val height = if (factor < 1f) (bounds.height() * factor).roundToInt()
            .coerceIn(1, stable.height()) else bounds.height()
        val left = bounds.left.coerceIn(stable.left, stable.right - width)
        val top = bounds.top.coerceIn(stable.top, stable.bottom - height)
        return Rect(left, top, left + width, top + height)
    }

    /** Fits logical geometry into [stable] while preserving its aspect. */
    fun logicalBounds(visible: Rect, stable: Rect, scale: Float, out: Rect = Rect()): Rect {
        if (stable.isEmpty) return out.apply { set(visible) }
        val fullWidth = visible.width() / scale
        val fullHeight = visible.height() / scale
        val factor = minOf(1f, stable.width() / fullWidth, stable.height() / fullHeight)
        val width = (fullWidth * factor).roundToInt().coerceIn(1, stable.width())
        val height = (fullHeight * factor).roundToInt().coerceIn(1, stable.height())
        val left = visible.left.coerceIn(stable.left, stable.right - width)
        val top = visible.top.coerceIn(stable.top, stable.bottom - height)
        return out.apply { set(left, top, left + width, top + height) }
    }

    data class Presentation(val visible: Rect, val logical: Rect, val scale: Float)

    /** Fits [visible] into [stable], raising [scale] as far as the logical size needs to fit too. */
    fun presentation(visible: Rect, stable: Rect, scale: Float): Presentation {
        if (stable.isEmpty) return Presentation(Rect(visible), Rect(visible), scale)
        val shown = inside(visible, stable)
        val fitted = max(scale, max(shown.width().toFloat() / stable.width(),
            shown.height().toFloat() / stable.height())).coerceAtMost(1f)
        return Presentation(shown, logicalBounds(shown, stable, fitted), fitted)
    }

    /** First floating size on a display narrower than 600 dp, centered in [stable]. */
    fun compactEntryBounds(stable: Rect): Rect {
        val landscape = stable.width() > stable.height()
        val width = (stable.width() * if (landscape) .5f else .85f).roundToInt()
        val height = (stable.height() * if (landscape) .85f else .5f).roundToInt()
        val left = stable.centerX() - width / 2
        val top = stable.centerY() - height / 2
        return Rect(left, top, left + width, top + height)
    }

    private fun unchanged(start: Rect, logical: Rect, out: ScaledResize): ScaledResize {
        out.visible.set(start)
        out.logical.set(logical)
        out.scale = 1f
        out.commitsBounds = false
        out.atMinimum = false
        return out
    }

    data class ScaledResize(val visible: Rect, val logical: Rect, var scale: Float,
        var commitsBounds: Boolean, var atMinimum: Boolean = false)

    fun scaledCorner(start: Rect, logical: Rect, stable: Rect, ctrl: Int,
        dx: Float, dy: Float, minWidth: Int, minHeight: Int,
        out: ScaledResize = ScaledResize(Rect(), Rect(), 1f, false),
        minimumScale: Float = MIN_SCALE, minimumVisibleShortSide: Int = 0): ScaledResize {
        if (stable.isEmpty) return unchanged(start, logical, out)
        val from = inside(start, stable)
        val base = inside(logical, stable)
        // A logical size that no longer fits has to be committed, whatever the drag asks for.
        val oversized = base.width() != logical.width() || base.height() != logical.height()
        val visible = corner(from, stable, ctrl, dx, dy,
            (minWidth * minimumScale).roundToInt(), (minHeight * minimumScale).roundToInt(), out.visible)
        val requested = visible.width().toFloat() / base.width()
        val scale = requested.coerceIn(minimumScale, 1f)
        val commit = requested < minimumScale - .001f || requested > 1.001f
        val bounds = if (commit) logicalBounds(visible, stable, scale, out.logical)
            else out.logical.apply { set(base) }
        if (commit && requested < minimumScale && minimumVisibleShortSide > 0) {
            val shortest = min(bounds.width(), bounds.height())
            if (shortest < minimumVisibleShortSide) {
                val factor = minimumVisibleShortSide.toFloat() / shortest.coerceAtLeast(1)
                val grown = Rect(bounds.left, bounds.top,
                    bounds.left + (bounds.width() * factor).roundToInt(),
                    bounds.top + (bounds.height() * factor).roundToInt())
                logicalBounds(grown, stable, 1f, bounds)
            }
        }
        var actualScale = if (commit) max(visible.width().toFloat() / bounds.width(),
            visible.height().toFloat() / bounds.height()).coerceIn(minimumScale, 1f) else scale
        if (commit && requested < minimumScale && minimumVisibleShortSide > 0) {
            actualScale = max(actualScale, minimumVisibleShortSide.toFloat() /
                min(bounds.width(), bounds.height())).coerceAtMost(1f)
        }
        out.atMinimum = requested <= minimumScale + .001f
        // Integer visible widths can otherwise round the other axis past a stable edge.
        val availableWidth = if (ctrl and CTRL_TYPE_LEFT != 0) from.right - stable.left
            else stable.right - from.left
        val availableHeight = if (ctrl and CTRL_TYPE_TOP != 0) from.bottom - stable.top
            else stable.bottom - from.top
        actualScale = minOf(actualScale, availableWidth.toFloat() / bounds.width(),
            availableHeight.toFloat() / bounds.height())
        // Keep the opposite corner fixed when display or app constraints clamp the result.
        val width = (bounds.width() * actualScale).roundToInt()
        val height = (bounds.height() * actualScale).roundToInt()
        val left = if (ctrl and CTRL_TYPE_LEFT != 0) from.right - width else from.left
        val top = if (ctrl and CTRL_TYPE_TOP != 0) from.bottom - height else from.top
        out.visible.set(left, top, left + width, top + height)
        out.scale = actualScale
        out.commitsBounds = commit || oversized
        return out
    }

    /** Reuses corner size constraints, then anchors the result to the fingers' midpoint. */
    fun pinch(start: Rect, logical: Rect, stable: Rect, factor: Float,
        startX: Float, startY: Float, centerX: Float, centerY: Float,
        minWidth: Int, minHeight: Int, minimumScale: Float = MIN_SCALE,
        minimumVisibleShortSide: Int = 0,
        out: ScaledResize = ScaledResize(Rect(), Rect(), 1f, false)): ScaledResize {
        if (start.isEmpty || stable.isEmpty) return unchanged(start, logical, out)
        val from = inside(start, stable)
        val origin = Rect(from).apply { offsetTo(stable.left, stable.top) }
        val result = scaledCorner(origin, logical, stable, CTRL_TYPE_RIGHT or CTRL_TYPE_BOTTOM,
            from.width() * (factor - 1f), from.height() * (factor - 1f),
            minWidth, minHeight, out, minimumScale, minimumVisibleShortSide)
        val applied = result.visible.width().toFloat() / start.width()
        val left = (centerX + (start.left - startX) * applied).roundToInt()
            .coerceIn(stable.left, stable.right - result.visible.width())
        val top = (centerY + (start.top - startY) * applied).roundToInt()
            .coerceIn(stable.top, stable.bottom - result.visible.height())
        result.visible.offsetTo(left, top)
        result.logical.offsetTo(left.coerceIn(stable.left, stable.right - result.logical.width()),
            top.coerceIn(stable.top, stable.bottom - result.logical.height()))
        return result
    }

    /**
     * Selection belongs to one gesture; the original ratio belongs to the floating session.
     * [reshaping] is decided by the gesture's first movement: along one axis it changes the
     * ratio, diagonally it only resizes.
     */
    data class AspectSnapState(val originalAspect: Float, var selectedAspect: Float,
        var reshaping: Boolean? = null)

    /**
     * Prefer the natural display ratio, then 4:3 and 1:1, without offering near duplicates.
     * A square keeps the window's orientation by the orientation margin of [presetCorner].
     */
    fun aspectPresets(displayWidth: Int, displayHeight: Int, originalAspect: Float,
        landscape: Boolean, minAspect: Float = 0f, maxAspect: Float = 0f): List<Float> {
        val minimum = max(1f, minAspect.takeIf { it.isFinite() } ?: 0f)
        val maximum = maxAspect.takeIf { it.isFinite() && it > 1f }
            ?: Float.POSITIVE_INFINITY
        val original = if (landscape) originalAspect else 1f / originalAspect
        val ratios = mutableListOf<Float>()
        for (ratio in listOf(displayAspect(displayWidth, displayHeight, true), 4f / 3f, 1f,
            original)) {
            if (!ratio.isFinite() || ratio !in minimum..maximum ||
                ratios.any { abs(ln(ratio / it)) < .02f }) continue
            ratios.add(ratio)
        }
        return ratios.map { if (landscape) it else 1f / it }.sorted()
    }

    /** Require an advantage to switch, capped for distinct but closely spaced presets. */
    fun snapAspect(requested: Float, presets: List<Float>, state: AspectSnapState): Float? {
        if (presets.isEmpty()) return null
        val nearest = presets.minBy { abs(ln(requested / it)) }
        val current = presets.minBy { abs(ln(state.selectedAspect / it)) }
        val hysteresis = min(.03f, abs(ln(nearest / current)) * .25f)
        val target = if (abs(ln(requested / nearest)) + hysteresis < abs(ln(requested / current)))
            nearest else current
        state.selectedAspect = target
        return target
    }

    /**
     * A corner dragged along one axis chooses a preset; a diagonal drag keeps scale resizing, so
     * that resizing never changes the ratio by accident. The direction is decided once the drag
     * has moved [reshapeSlop].
     */
    fun presetCorner(start: Rect, logical: Rect, stable: Rect, ctrl: Int,
        dx: Float, dy: Float, minWidth: Int, minHeight: Int,
        minimumScale: Float = MIN_SCALE, minimumVisibleShortSide: Int = 0,
        minAspect: Float = 0f, maxAspect: Float = 0f, orientationMargin: Int = 1,
        out: ScaledResize = ScaledResize(Rect(), Rect(), 1f, false),
        displayWidth: Int = stable.width(), displayHeight: Int = stable.height(),
        snap: AspectSnapState = AspectSnapState(logical.width().toFloat() / logical.height(),
            logical.width().toFloat() / logical.height()),
        reshapeSlop: Float = 0f): ScaledResize {
        if (start.isEmpty || logical.isEmpty || stable.isEmpty) {
            return unchanged(start, logical, out)
        }
        val from = inside(start, stable)
        val along = max(abs(dx), abs(dy))
        if (snap.reshaping == null && along > 0f && hypot(dx, dy) >= reshapeSlop) {
            snap.reshaping = min(abs(dx), abs(dy)) <= along * AXIS_DRAG_TANGENT
        }
        if (snap.reshaping != true) {
            return scaledCorner(start, logical, stable, ctrl, dx, dy, minWidth, minHeight,
                out, minimumScale, minimumVisibleShortSide)
        }
        val landscape = logical.width() > logical.height()
        // Activity aspect limits are expressed as long side / short side.
        val minimum = if (minAspect.isFinite() && minAspect > 1f) minAspect else 1f
        val maximum = if (maxAspect.isFinite() && maxAspect >= minimum) maxAspect
            else Float.POSITIVE_INFINITY
        var low = if (landscape) minimum else 1f / maximum
        var high = if (landscape) maximum else 1f / minimum
        low = max(low, minWidth.coerceAtLeast(1).toFloat() / stable.height())
        high = min(high, stable.width().toFloat() / minHeight.coerceAtLeast(1))
        if (low > high) {
            // An app whose minimum geometry cannot fit keeps its existing valid shape.
            return scaledCorner(start, logical, stable, ctrl, dx, dy, minWidth, minHeight,
                out, minimumScale, minimumVisibleShortSide)
        }
        val left = ctrl and CTRL_TYPE_LEFT != 0
        val top = ctrl and CTRL_TYPE_TOP != 0
        val requestedWidth = (from.width() + if (left) -dx else dx).coerceAtLeast(1f)
        val requestedHeight = (from.height() + if (top) -dy else dy).coerceAtLeast(1f)
        val oldAspect = logical.width().toFloat() / logical.height()
        if (abs(ln(requestedWidth / requestedHeight / oldAspect)) < .02f &&
            abs(ln(snap.selectedAspect / oldAspect)) < .02f &&
            oldAspect in low..high) {
            return scaledCorner(start, logical, stable, ctrl, dx, dy, minWidth, minHeight,
                out, minimumScale, minimumVisibleShortSide)
        }
        val availableWidth = if (left) from.right - stable.left else stable.right - from.left
        val availableHeight = if (top) from.bottom - stable.top else stable.bottom - from.top
        val presets = aspectPresets(displayWidth, displayHeight, snap.originalAspect,
            landscape, minAspect, maxAspect).filter { ratio ->
                ratio in low..high && min(availableHeight.toFloat(), availableWidth / ratio) >=
                    maxOf(minHeight * minimumScale, minWidth * minimumScale / ratio,
                        minimumVisibleShortSide / min(1f, ratio))
            }
        val aspect = snapAspect(requestedWidth / requestedHeight, presets, snap)
            ?: return scaledCorner(start, logical, stable, ctrl, dx, dy, minWidth, minHeight,
                out, minimumScale, minimumVisibleShortSide)
        val maxHeight = min(availableHeight.toFloat(), availableWidth / aspect)
        val minHeightVisible = maxOf(minHeight * minimumScale,
            minWidth * minimumScale / aspect, minimumVisibleShortSide / min(1f, aspect))
        if (maxHeight < minHeightVisible) {
            return scaledCorner(start, logical, stable, ctrl, dx, dy, minWidth, minHeight,
                out, minimumScale, minimumVisibleShortSide)
        }
        // Project onto the constrained ratio without changing the opposite corner.
        val height = ((requestedWidth * aspect + requestedHeight) / (aspect * aspect + 1f))
            .coerceIn(minHeightVisible, maxHeight)
        val width = height * aspect
        val requestedScale = sqrt(width * height / (logical.width().toFloat() * logical.height()))
        val lowerScale = maxOf(minimumScale, width / stable.width(), height / stable.height())
        val upperScale = minOf(1f, width / minWidth.coerceAtLeast(1),
            height / minHeight.coerceAtLeast(1))
        val scale = requestedScale.coerceIn(lowerScale.coerceAtMost(upperScale), upperScale)
        val maxLogicalWidth = min(stable.width(), (availableWidth / scale + 1e-3f).toInt())
        val maxLogicalHeight = min(stable.height(), (availableHeight / scale + 1e-3f).toInt())
        var w = (width / scale).roundToInt().coerceIn(
            minWidth.coerceAtLeast(1).coerceAtMost(maxLogicalWidth), maxLogicalWidth)
        var h = (height / scale).roundToInt().coerceIn(
            minHeight.coerceAtLeast(1).coerceAtMost(maxLogicalHeight), maxLogicalHeight)
        // A full dp of separation also preserves orientation after configuration rounding.
        val gap = orientationMargin.coerceAtLeast(1)
        if (landscape) low = max(low, 1f + gap.toFloat() / h)
        else high = min(high, (h - gap).coerceAtLeast(1).toFloat() / h)
        if (w < h * low) {
            val requiredWidth = kotlin.math.ceil(h * low).toInt()
            if (requiredWidth <= maxLogicalWidth) w = requiredWidth
            else h = (w / low).toInt()
        }
        if (w > h * high) {
            val requiredHeight = kotlin.math.ceil(w / high).toInt()
            if (requiredHeight <= maxLogicalHeight) h = requiredHeight
            else w = (h * high).toInt()
        }
        val visibleWidth = (w * scale).roundToInt()
        val visibleHeight = (h * scale).roundToInt()
        val x = if (left) from.right - visibleWidth else from.left
        val y = if (top) from.bottom - visibleHeight else from.top
        out.visible.set(x, y, x + visibleWidth, y + visibleHeight)
        out.logical.set(x.coerceIn(stable.left, stable.right - w),
            y.coerceIn(stable.top, stable.bottom - h), 0, 0)
        out.logical.right = out.logical.left + w
        out.logical.bottom = out.logical.top + h
        out.scale = scale
        out.commitsBounds = w != logical.width() || h != logical.height()
        out.atMinimum = requestedScale <= minimumScale + .001f ||
            minimumVisibleShortSide > 0 && min(visibleWidth, visibleHeight) <= minimumVisibleShortSide + 1
        return out
    }

    fun fixedLandscape(requested: Int, current: Rect): Boolean? = when {
        ActivityInfo.isFixedOrientationLandscape(requested) -> true
        ActivityInfo.isFixedOrientationPortrait(requested) -> false
        requested == ActivityInfo.SCREEN_ORIENTATION_LOCKED -> current.width() > current.height()
        else -> null
    }

    fun corner(start: Rect, stable: Rect, ctrl: Int, dx: Float, dy: Float,
        minWidth: Int, minHeight: Int, out: Rect = Rect()): Rect {
        if (start.isEmpty || stable.isEmpty) return out.apply { set(start) }
        val from = inside(start, stable)
        val w = from.width().toFloat()
        val h = from.height().toFloat()
        val left = ctrl and CTRL_TYPE_LEFT != 0
        val top = ctrl and CTRL_TYPE_TOP != 0
        val dw = if (left) -dx else dx
        val dh = if (top) -dy else dy
        val horizontal = ctrl and (CTRL_TYPE_LEFT or CTRL_TYPE_RIGHT) != 0
        val vertical = ctrl and (CTRL_TYPE_TOP or CTRL_TYPE_BOTTOM) != 0
        val scale = 1f + when {
            horizontal && vertical -> (dw * w + dh * h) / (w * w + h * h)
            horizontal -> dw / w
            else -> dh / h
        }
        val maxWidth = if (left) from.right - stable.left else stable.right - from.left
        val maxHeight = if (top) from.bottom - stable.top else stable.bottom - from.top
        val maxScale = min(maxWidth / w, maxHeight / h).coerceAtLeast(0.01f)
        val minScale = max(minWidth / w, minHeight / h).coerceAtMost(maxScale)
        val s = scale.coerceIn(minScale, maxScale)
        val width = (w * s).roundToInt().coerceAtLeast(1)
        val height = (h * s).roundToInt().coerceAtLeast(1)
        val x = if (left) from.right - width else from.left
        val y = if (top) from.bottom - height else from.top
        return out.apply { set(x, y, x + width, y + height) }
    }

    /**
     * [start]'s area at [aspect], or at the nearest ratio whose minimum size still fits [stable].
     * Null only when no ratio does.
     */
    fun aspectBounds(start: Rect, stable: Rect, aspect: Float, minWidth: Int,
        minHeight: Int, centerX: Float = start.exactCenterX(),
        centerY: Float = start.exactCenterY()): Rect? {
        if (start.isEmpty || stable.isEmpty || !aspect.isFinite() || aspect <= 0f) return null
        val lowWidth = minWidth.coerceAtLeast(1)
        val lowHeight = minHeight.coerceAtLeast(1)
        if (lowWidth > stable.width() || lowHeight > stable.height()) return null
        val ratio = aspect.coerceIn(lowWidth.toFloat() / stable.height(),
            stable.width().toFloat() / lowHeight)
        val width = sqrt(start.width().toFloat() * start.height() * ratio).coerceAtLeast(1f)
        val height = width / ratio
        val maxScale = min(stable.width() / width, stable.height() / height)
        val minScale = max(lowWidth / width, lowHeight / height)
        // At a limiting ratio the two bounds meet and may cross by a rounding error.
        val scale = 1f.coerceAtMost(maxScale).coerceAtLeast(minScale)
        val w = (width * scale).roundToInt().coerceIn(lowWidth, stable.width())
        val h = (height * scale).roundToInt().coerceIn(lowHeight, stable.height())
        val x = (centerX - w / 2f).roundToInt().coerceIn(stable.left, stable.right - w)
        val y = (centerY - h / 2f).roundToInt().coerceIn(stable.top, stable.bottom - h)
        return Rect(x, y, x + w, y + h)
    }

    fun scaledAspectBounds(start: Rect, logical: Rect, stable: Rect, aspect: Float,
        scale: Float, minWidth: Int, minHeight: Int, centerX: Float = start.exactCenterX(),
        centerY: Float = start.exactCenterY()): Rect? {
        val fitted = aspectBounds(logical, stable, aspect, minWidth, minHeight) ?: return null
        val width = (fitted.width() * scale).roundToInt().coerceAtLeast(1)
        val height = (fitted.height() * scale).roundToInt().coerceAtLeast(1)
        val left = (centerX - width / 2f).roundToInt().coerceIn(stable.left, stable.right - width)
        val top = (centerY - height / 2f).roundToInt().coerceIn(stable.top, stable.bottom - height)
        return Rect(left, top, left + width, top + height)
    }

    fun displayAspect(width: Int, height: Int, landscape: Boolean): Float {
        val short = min(width, height).coerceAtLeast(1).toFloat()
        val long = max(width, height).coerceAtLeast(1).toFloat()
        return if (landscape) long / short else short / long
    }
}
