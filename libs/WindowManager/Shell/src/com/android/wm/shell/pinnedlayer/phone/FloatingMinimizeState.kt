// SPDX-License-Identifier: Apache-2.0
package com.android.wm.shell.pinnedlayer.phone

import android.graphics.Rect
import kotlin.math.roundToInt

/** Minimized task geometry and normalized handle positions, independent of overlay views. */
class FloatingMinimizeState {
    data class Entry(val taskId: Int, val userId: Int, val bounds: Rect,
        var right: Boolean, var fractionY: Float, var fractionX: Float? = null) {
        /** Set once the window has gone; until then the handle only reserves its place. */
        var shown = false
    }
    val entries = linkedMapOf<Int, Entry>()
    /** Display area of another edge bar that handles must stay clear of. */
    var occupied: Rect? = null
    fun minimize(taskId: Int, userId: Int, bounds: Rect, right: Boolean, fractionY: Float) {
        val previous = entries[taskId]
        entries[taskId] = Entry(taskId, userId, Rect(bounds), right,
            (previous?.fractionY ?: fractionY).coerceIn(0f, 1f), previous?.fractionX)
            .apply { shown = previous?.shown == true }
    }
    /** Shows the handles of [taskIds]; returns whether any was still waiting. */
    fun show(taskIds: Collection<Int>): Boolean {
        val waiting = taskIds.mapNotNull { entries[it] }.filter { !it.shown }
        waiting.forEach { it.shown = true }
        return waiting.isNotEmpty()
    }
    fun move(taskId: Int, right: Boolean, fractionY: Float) {
        entries[taskId]?.apply {
            this.right = right
            this.fractionY = fractionY.coerceIn(0f, 1f)
            fractionX = null
        }
    }
    /** Packs adjacent handles while retaining their requested relative positions. */
    fun stackPositions(ordered: List<Entry>, top: Int, bottom: Int, size: Int,
        preferredGap: Int): List<Int> {
        val available = (bottom - top - size).coerceAtLeast(0)
        return pack(ordered.map { top + (available * it.fractionY).roundToInt() }, top, bottom,
            size, preferredGap)
    }

    private fun pack(preferred: List<Int>, top: Int, bottom: Int, size: Int,
        preferredGap: Int): List<Int> {
        if (preferred.isEmpty()) return emptyList()
        val available = (bottom - top - size).coerceAtLeast(0)
        val gap = if (preferred.size == 1) 0 else
            preferredGap.coerceAtMost(available / (preferred.size - 1))
        val positions = preferred.toMutableList()
        for (index in positions.indices) {
            val minimum = if (index == 0) top else positions[index - 1] + gap
            positions[index] = maxOf(positions[index], minimum)
        }
        positions[positions.lastIndex] = minOf(positions.last(), top + available)
        for (index in positions.lastIndex - 1 downTo 0) {
            positions[index] = minOf(positions[index], positions[index + 1] - gap)
        }
        return positions
    }

    /** Packs one edge above and below [occupied], or over it when there is no room beside it. */
    private fun edgePositions(edge: List<Entry>, x: Int, stable: Rect, size: Int, gap: Int): List<Int> {
        val whole = stackPositions(edge, stable.top, stable.bottom, size, size + gap)
        val bar = occupied?.takeIf { it.left < x + size && it.right > x } ?: return whole
        fun fits(top: Int, bottom: Int) = ((bottom - top + gap) / (size + gap)).coerceAtLeast(0)
        val aboveEnd = minOf(bar.top - gap, stable.bottom)
        val belowStart = maxOf(bar.bottom + gap, stable.top)
        val roomAbove = fits(stable.top, aboveEnd)
        val roomBelow = fits(belowStart, stable.bottom)
        if (roomAbove + roomBelow < edge.size) return whole
        val available = (stable.height() - size).coerceAtLeast(0)
        val preferred = edge.map { stable.top + (available * it.fractionY).roundToInt() }
        val above = preferred.count { it + size / 2 < bar.centerY() }
            .coerceIn((edge.size - roomBelow).coerceAtLeast(0), minOf(roomAbove, edge.size))
        return pack(preferred.take(above), stable.top, aboveEnd, size, size + gap) +
            pack(preferred.drop(above), belowStart, stable.bottom, size, size + gap)
    }

    fun handleBounds(entry: Entry, stable: Rect, displayWidth: Int, size: Int, peek: Int): Rect {
        val x = entry.fractionX?.let {
            stable.left + ((stable.width() - size).coerceAtLeast(0) * it).roundToInt()
        } ?: if (entry.right) displayWidth - peek else peek - size
        val y = stable.top + ((stable.height() - size).coerceAtLeast(0) * entry.fractionY).roundToInt()
        return Rect(x, y, x + size, y + size)
    }

    fun positions(ordered: List<Entry>, stable: Rect, displayWidth: Int, size: Int,
        peek: Int, gap: Int): Map<Int, Rect> {
        val result = linkedMapOf<Int, Rect>()
        for (right in listOf(false, true)) {
            val edge = ordered.filter { it.fractionX == null && it.right == right }
                .sortedBy { it.fractionY }
            val ys = edgePositions(edge, if (right) displayWidth - peek else peek - size, stable,
                size, gap)
            edge.forEachIndexed { index, entry ->
                result[entry.taskId] = handleBounds(entry, stable, displayWidth, size, peek).apply {
                    offsetTo(left, ys[index])
                }
            }
        }
        ordered.filter { it.fractionX != null }.forEach { entry ->
            val preferred = handleBounds(entry, stable, displayWidth, size, peek)
            result[entry.taskId] = freeBounds(preferred, stable,
                result.values + listOfNotNull(occupied), gap)
        }
        return result
    }

    /** Extends an edge handle inward by up to [reach] without covering what lies next to it. */
    fun touchBounds(entry: Entry, positions: Map<Int, Rect>, reach: Int): Rect {
        val bounds = Rect(positions.getValue(entry.taskId))
        if (entry.fractionX != null) return bounds
        val beside = (positions.filterKeys { it != entry.taskId }.values + listOfNotNull(occupied))
            .filter { it.top < bounds.bottom && it.bottom > bounds.top }
        if (entry.right) {
            bounds.left = beside.filter { it.left < bounds.left }
                .fold(bounds.left - reach) { limit, it -> maxOf(limit, minOf(it.right, bounds.left)) }
        } else {
            bounds.right = beside.filter { it.right > bounds.right }
                .fold(bounds.right + reach) { limit, it -> minOf(limit, maxOf(it.left, bounds.right)) }
        }
        return bounds
    }

    /** Whether a drag of [dx] pulled an edge handle far enough inward to detach it. */
    fun leavesEdge(entry: Entry, dx: Int, escapeDistance: Int): Boolean =
        entry.fractionX == null && (if (entry.right) -dx else dx) > escapeDistance

    /** Requested handle bounds for a drag; a [docked] handle only slides along its edge. */
    fun dragBounds(start: Rect, dx: Int, dy: Int, docked: Boolean): Rect =
        Rect(start).apply { offset(if (docked) 0 else dx, dy) }

    /** Keeps a dragged handle on screen; a [docked] one stays partly behind its edge. */
    fun visibleDragBounds(requested: Rect, docked: Boolean, stable: Rect): Rect =
        Rect(requested).apply {
            offsetTo(if (docked) left else left.coerceIn(stable.left,
                (stable.right - width()).coerceAtLeast(stable.left)),
                top.coerceIn(stable.top, (stable.bottom - height()).coerceAtLeast(stable.top)))
        }

    /** Returns whether the handle landed on a screen edge. */
    fun drop(taskId: Int, requested: Rect, ordered: List<Entry>, stable: Rect,
        displayWidth: Int, size: Int, peek: Int, gap: Int, snapDistance: Int): Boolean {
        val entry = entries[taskId] ?: return false
        val y = (requested.top - stable.top).toFloat() / (stable.height() - size).coerceAtLeast(1)
        if (requested.exactCenterX() <= snapDistance ||
            requested.exactCenterX() >= displayWidth - snapDistance) {
            move(taskId, requested.exactCenterX() >= displayWidth / 2f, y)
            return true
        }
        val occupied = positions(ordered.filter { it.taskId != taskId }, stable,
            displayWidth, size, peek, gap).values + listOfNotNull(occupied)
        val bounds = freeBounds(requested, stable, occupied, gap)
        entry.fractionX = ((bounds.left - stable.left).toFloat() /
            (stable.width() - size).coerceAtLeast(1)).coerceIn(0f, 1f)
        entry.fractionY = ((bounds.top - stable.top).toFloat() /
            (stable.height() - size).coerceAtLeast(1)).coerceIn(0f, 1f)
        return false
    }

    private fun freeBounds(requested: Rect, stable: Rect, occupied: Collection<Rect>, gap: Int): Rect {
        val maxX = (stable.right - requested.width()).coerceAtLeast(stable.left)
        val maxY = (stable.bottom - requested.height()).coerceAtLeast(stable.top)
        val preferred = Rect(requested).apply {
            offsetTo(left.coerceIn(stable.left, maxX), top.coerceIn(stable.top, maxY))
        }
        val padded = occupied.map { Rect(it).apply { inset(-gap, -gap) } }
        if (padded.none { Rect.intersects(preferred, it) }) return preferred
        val xs = linkedSetOf(preferred.left, stable.left, maxX)
        val ys = linkedSetOf(preferred.top, stable.top, maxY)
        occupied.forEach {
            xs.add((it.left - requested.width() - gap).coerceIn(stable.left, maxX))
            xs.add((it.right + gap).coerceIn(stable.left, maxX))
            ys.add((it.top - requested.height() - gap).coerceIn(stable.top, maxY))
            ys.add((it.bottom + gap).coerceIn(stable.top, maxY))
        }
        var best: Rect? = null
        var distance = Double.POSITIVE_INFINITY
        for (x in xs) for (y in ys) {
            val candidate = Rect(x, y, x + requested.width(), y + requested.height())
            if (padded.any { Rect.intersects(candidate, it) }) continue
            val dx = (x - preferred.left).toDouble()
            val dy = (y - preferred.top).toDouble()
            val squared = dx * dx + dy * dy
            if (squared < distance) {
                best = candidate
                distance = squared
            }
        }
        return best ?: if (gap > 0) freeBounds(preferred, stable, occupied, 0) else preferred
    }

    fun remove(taskId: Int): Entry? = entries.remove(taskId)
}
