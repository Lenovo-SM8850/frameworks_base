/*
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.quickactions.popups.ui.compose

import com.android.systemui.statusbar.quickactions.popups.shared.model.QuickActionChipId

/**
 * The chips in the order that a swipe on the island goes through them. The island shows
 * [selected], and the bubble beside it shows [companion], the one after it.
 */
internal data class IslandOrder(
    val ring: List<QuickActionChipId> = emptyList(),
    val selected: QuickActionChipId? = null,
    /** The chips that new ones took the island from. The last one comes back when its one ends. */
    val replaced: List<QuickActionChipId> = emptyList(),
    /** The way the last swipe went, or 0 if [selected] did not come from a swipe. */
    val step: Int = 0,
) {
    val companion: QuickActionChipId?
        get() = if (ring.size > 1) ring[(ring.indexOf(selected) + 1).mod(ring.size)] else null

    /**
     * Takes over the chips that there are now. A new chip goes on the island, except for
     * [bubbleFirst], which starts out in the bubble if there is any other chip. Without a
     * [bubbleFirst] the ring keeps the order of [ids].
     */
    fun update(ids: List<QuickActionChipId>, bubbleFirst: QuickActionChipId?): IslandOrder {
        if (ids.isEmpty()) return IslandOrder()
        val kept = ring.filter { it in ids }
        if (kept.isEmpty()) {
            val first = ids.firstOrNull { it != bubbleFirst } ?: ids.first()
            return IslandOrder(ids, first).withCompanion(bubbleFirst)
        }

        var next = copy(ring = kept, replaced = replaced.filter { it in ids })
        if (selected !in kept) {
            val back = next.replaced.lastOrNull()
            next =
                if (back != null) {
                    IslandOrder(kept, back, next.replaced.dropLast(1))
                } else {
                    val first = kept.firstOrNull { it != bubbleFirst } ?: kept.first()
                    IslandOrder(kept, first).withCompanion(bubbleFirst)
                }
        }
        for (id in ids.filter { it !in ring }) {
            next =
                if (id == bubbleFirst) {
                    next.copy(ring = next.ring + id).withCompanion(id)
                } else {
                    val before = if (bubbleFirst in next.ring) bubbleFirst else next.selected
                    val at = next.ring.indexOf(before)
                    IslandOrder(
                        ring = next.ring.take(at) + id + next.ring.drop(at),
                        selected = id,
                        replaced = next.replaced + listOfNotNull(next.selected),
                    )
                }
        }
        return if (bubbleFirst == null) next.copy(ring = ids) else next
    }

    /** Goes [by] chips on. 1 swaps the bubble in, and -1 puts the shown chip in the bubble. */
    fun move(by: Int): IslandOrder =
        if (ring.size <= 1) {
            this
        } else {
            IslandOrder(ring, ring[(ring.indexOf(selected) + by).mod(ring.size)], step = by)
        }

    fun select(id: QuickActionChipId): IslandOrder =
        if (id == selected || id !in ring) this else IslandOrder(ring, id)

    private fun withCompanion(id: QuickActionChipId?): IslandOrder {
        if (id == null || id == selected || id !in ring) return this
        val others = ring - id
        val at = others.indexOf(selected) + 1
        return copy(ring = others.take(at) + id + others.drop(at))
    }
}
