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
    /** Usable area and handle dimensions that decide where handles rest. */
    data class Area(val stable: Rect, val displayWidth: Int, val size: Int, val peek: Int,
        val gap: Int, val gestureNavigation: Boolean)
    /** An opened group, valid while its edge groups exactly these windows. */
    data class OpenGroup(val right: Boolean, val taskIds: List<Int>)
    /** Resting bounds and touch areas by task or [groupId], and the grouped windows per edge. */
    class Arrangement(val bounds: Map<Int, Rect>, val touch: Map<Int, Rect>,
        private val groups: Map<Boolean, List<Entry>>) {
        fun isGrouped(entry: Entry) = entry.fractionX == null && entry.right in groups
        /** Grouped windows of an edge whose handles are due. */
        fun shown(right: Boolean): List<Entry> = groups[right].orEmpty().filter { it.shown }
        fun keeps(group: OpenGroup) = shown(group.right).map { it.taskId } == group.taskIds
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
        val bar = barAt(x, size) ?: return whole
        val aboveEnd = minOf(bar.top - gap, stable.bottom)
        val belowStart = maxOf(bar.bottom + gap, stable.top)
        val roomAbove = fits(stable.top, aboveEnd, size, gap)
        val roomBelow = fits(belowStart, stable.bottom, size, gap)
        if (roomAbove + roomBelow < edge.size) return whole
        val available = (stable.height() - size).coerceAtLeast(0)
        val preferred = edge.map { stable.top + (available * it.fractionY).roundToInt() }
        val above = preferred.count { it + size / 2 < bar.centerY() }
            .coerceIn((edge.size - roomBelow).coerceAtLeast(0), minOf(roomAbove, edge.size))
        return pack(preferred.take(above), stable.top, aboveEnd, size, size + gap) +
            pack(preferred.drop(above), belowStart, stable.bottom, size, size + gap)
    }

    private fun barAt(x: Int, size: Int): Rect? =
        occupied?.takeIf { it.left < x + size && it.right > x }

    private fun fits(top: Int, bottom: Int, size: Int, gap: Int): Int =
        ((bottom - top + gap) / (size + gap)).coerceAtLeast(0)

    /** Half behind a bare display edge, or wholly inside a side bar or cutout. */
    private fun dockX(right: Boolean, stable: Rect, displayWidth: Int, size: Int, peek: Int): Int =
        if (right) {
            if (stable.right < displayWidth) stable.right - size else displayWidth - peek
        } else {
            if (stable.left > 0) stable.left else peek - size
        }

    /** Windows by edge, for each edge that cannot show a handle for every one of them. */
    private fun groups(ordered: List<Entry>, area: Area): Map<Boolean, List<Entry>> =
        listOf(false, true).associateWith { right ->
            ordered.filter { it.fractionX == null && it.right == right }.sortedBy { it.fractionY }
        }.filter { (right, edge) -> needsGroup(edge.size, right, area) }

    private fun needsGroup(count: Int, right: Boolean, area: Area): Boolean {
        if (count < 2) return false
        val (stable, displayWidth, size, peek, gap) = area
        val bar = barAt(dockX(right, stable, displayWidth, size, peek), size)
        val room = if (bar == null) fits(stable.top, stable.bottom, size, gap) else
            fits(stable.top, minOf(bar.top - gap, stable.bottom), size, gap) +
                fits(maxOf(bar.bottom + gap, stable.top), stable.bottom, size, gap)
        if (count > room) return true
        val barHeight = if (bar == null) 0 else
            (minOf(bar.bottom, stable.bottom) - maxOf(bar.top, stable.top)).coerceAtLeast(0)
        return area.gestureNavigation && (count * size + barHeight) * 2 > stable.height()
    }

    /** [ordered] with one stand-in entry for the windows of each grouped edge. */
    fun placed(ordered: List<Entry>, area: Area): List<Entry> = placed(ordered, groups(ordered, area))

    private fun placed(ordered: List<Entry>, groups: Map<Boolean, List<Entry>>): List<Entry> =
        ordered.filter { it.fractionX != null || it.right !in groups } +
            groups.map { (right, members) ->
                Entry(groupId(right), members.first().userId, Rect(), right,
                    members.map { it.fractionY }.average().toFloat())
            }

    /** Where every handle rests; the windows of a closed group share the bounds of its handle. */
    fun arrange(ordered: List<Entry>, area: Area, reach: Int, open: OpenGroup? = null): Arrangement {
        val groups = groups(ordered, area)
        val placed = placed(ordered, groups)
        val bounds = positions(placed, area.stable, area.displayWidth, area.size, area.peek, area.gap)
            .toMutableMap()
        val touch = mutableMapOf<Int, Rect>()
        // The part of a docked handle that is on screen is a full touch target.
        val inward = maxOf(reach, area.size - area.peek)
        placed.forEach { touch[it.taskId] = touchBounds(it, bounds, inward) }
        groups.forEach { (right, members) ->
            val handle = bounds.getValue(groupId(right))
            members.forEach { bounds[it.taskId] = Rect(handle) }
            if (open?.right == right) {
                bounds += openBounds(members.filter { it.shown }, handle, right, area)
            }
            members.forEach { touch[it.taskId] = bounds.getValue(it.taskId) }
        }
        return Arrangement(bounds, touch, groups)
    }

    /** Lines up the handles of an opened group beside its edge, wrapping into further columns. */
    private fun openBounds(members: List<Entry>, handle: Rect, right: Boolean,
        area: Area): Map<Int, Rect> {
        val (stable, displayWidth, size, peek, gap) = area
        val step = size + gap
        val columns = members.chunked(fits(stable.top, stable.bottom, size, gap).coerceAtLeast(1))
        val height = (columns.firstOrNull()?.size ?: return emptyMap()) * step - gap
        val top = (handle.centerY() - height / 2).coerceIn(stable.top,
            maxOf(stable.top, stable.bottom - height))
        val bar = barAt(dockX(right, stable, displayWidth, size, peek), size)
        val first = if (right) minOf(stable.right, bar?.left ?: stable.right) - step
            else maxOf(stable.left, bar?.right ?: stable.left) + gap
        val result = mutableMapOf<Int, Rect>()
        columns.forEachIndexed { column, entries ->
            val x = (if (right) first - column * step else first + column * step)
                .coerceIn(stable.left, maxOf(stable.left, stable.right - size))
            entries.forEachIndexed { row, entry ->
                val y = top + row * step
                result[entry.taskId] = Rect(x, y, x + size, y + size)
            }
        }
        return result
    }

    /** What a free handle must avoid, including the inward touch area of docked handles. */
    private fun obstacles(entries: List<Entry>, positions: Map<Int, Rect>, size: Int,
        peek: Int): List<Rect> {
        val docked = entries.filter { it.fractionX == null }.associate { it.taskId to it.right }
        return positions.map { (id, bounds) ->
            when (docked[id]) {
                false -> Rect(bounds).apply { right += size - peek }
                true -> Rect(bounds).apply { left -= size - peek }
                else -> bounds
            }
        } + listOfNotNull(occupied)
    }

    fun handleBounds(entry: Entry, stable: Rect, displayWidth: Int, size: Int, peek: Int): Rect {
        val x = entry.fractionX?.let {
            stable.left + ((stable.width() - size).coerceAtLeast(0) * it).roundToInt()
        } ?: dockX(entry.right, stable, displayWidth, size, peek)
        val y = stable.top + ((stable.height() - size).coerceAtLeast(0) * entry.fractionY).roundToInt()
        return Rect(x, y, x + size, y + size)
    }

    fun positions(ordered: List<Entry>, stable: Rect, displayWidth: Int, size: Int,
        peek: Int, gap: Int): Map<Int, Rect> {
        val result = linkedMapOf<Int, Rect>()
        for (right in listOf(false, true)) {
            val edge = ordered.filter { it.fractionX == null && it.right == right }
                .sortedBy { it.fractionY }
            val ys = edgePositions(edge, dockX(right, stable, displayWidth, size, peek), stable,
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
                obstacles(ordered, result, size, peek), gap)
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
        val left = dockX(false, stable, displayWidth, size, peek) + size / 2
        val right = dockX(true, stable, displayWidth, size, peek) + size / 2
        if (requested.exactCenterX() <= left + snapDistance ||
            requested.exactCenterX() >= right - snapDistance) {
            move(taskId, requested.exactCenterX() >= displayWidth / 2f, y)
            return true
        }
        val others = ordered.filter { it.taskId != taskId }
        val occupied = obstacles(others,
            positions(others, stable, displayWidth, size, peek, gap), size, peek)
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

    companion object {
        /** Stands in for a task ID in an [Arrangement]; -1 is the invalid task. */
        fun groupId(right: Boolean): Int = if (right) -3 else -2
    }
}
