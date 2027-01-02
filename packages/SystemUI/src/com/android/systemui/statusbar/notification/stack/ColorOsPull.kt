/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.notification.stack

import kotlin.math.abs

/**
 * Spreads the cards when the list is pulled past one of its ends, as ColorOS does: each card moves
 * a bit more than the one before it. After letting go the card at that end goes back on a spring,
 * and each of the others follows its neighbour on a stiffer one.
 *
 * It has no clock of its own. [set] gets what the finger or a fling does, and [step] has to be
 * called for each frame while [isSpringing].
 */
class ColorOsPull {
    private var offsets = FloatArray(0)
    private var velocities = FloatArray(0)
    private var count = 0

    /** How far the list is pulled, above 0 past the top and below 0 past the bottom. */
    private var distance = 0f
    private var last = 0f
    /** Lets a finger take the cards up where the springs have them. */
    private var ratio = 1f
    private var isTopLead = true

    /** Whether the cards are on their way back. */
    var isSpringing = false
        private set

    /**
     * @param pulled how far past the end the list is, in the way that the finger went
     * @param isHeld whether that comes from a finger, and not from an animation
     * @return whether the cards have to move
     */
    fun set(pulled: Float, isHeld: Boolean): Boolean {
        val goesFurther = pulled * last >= 0f && abs(pulled) > abs(last)
        last = pulled
        if (pulled != 0f && (isHeld || (goesFurther && !isSpringing))) {
            if (isSpringing) {
                isSpringing = false
                val reached = reached()
                ratio = if (reached * pulled > 0f) minOf(reached / pulled, MAX_RATIO) else 1f
            }
            distance = pulled * ratio
            velocities.fill(0f)
            hold()
            return true
        }
        if (isSpringing || distance == 0f) return false
        if (isHeld) {
            // The finger brought the list back to its end.
            clear()
        } else {
            isTopLead = distance > 0f
            distance = 0f
            ratio = 1f
            isSpringing = true
        }
        return true
    }

    /** Sets how many cards there are. New ones have no way to go back. */
    fun setCount(cards: Int) {
        if (cards == count) return
        if (cards > offsets.size) {
            val size = maxOf(16, cards * 2)
            offsets = offsets.copyOf(size)
            velocities = velocities.copyOf(size)
        }
        for (i in minOf(cards, count) until offsets.size) {
            offsets[i] = 0f
            velocities[i] = 0f
        }
        count = cards
        if (distance != 0f) hold()
    }

    /** How far the card [i] is from its place. */
    fun offset(i: Int): Float = if (i in 0 until count) offsets[i] else 0f

    fun clear() {
        distance = 0f
        ratio = 1f
        isSpringing = false
        offsets.fill(0f)
        velocities.fill(0f)
    }

    /** Moves the springs on by [seconds]. [pixel] is how large a dp is. */
    fun step(seconds: Float, pixel: Float) {
        if (!isSpringing) return
        val steps = maxOf(1, (minOf(seconds, MAX_STEP_S) / SPRING_STEP_S + 0.5f).toInt())
        val time = minOf(seconds, MAX_STEP_S) / steps
        repeat(steps) {
            // From the far end, so that each card follows where its neighbour was.
            if (isTopLead) {
                for (i in count - 1 downTo 1) spring(i, offsets[i - 1], isLead = false, time)
                if (count > 0) spring(0, 0f, isLead = true, time)
            } else {
                for (i in 0 until count - 1) spring(i, offsets[i + 1], isLead = false, time)
                if (count > 0) spring(count - 1, 0f, isLead = true, time)
            }
        }
        for (i in 0 until count) {
            if (abs(offsets[i]) > REST * pixel || abs(velocities[i]) > REST_SPEED * pixel) return
        }
        clear()
    }

    private fun spring(i: Int, end: Float, isLead: Boolean, time: Float) {
        val stiffness = if (isLead) LEAD_STIFFNESS else FOLLOW_STIFFNESS
        val damping = if (isLead) LEAD_DAMPING else FOLLOW_DAMPING
        velocities[i] += (stiffness * (end - offsets[i]) - damping * velocities[i]) * time
        offsets[i] += velocities[i] * time
    }

    private fun hold() {
        for (i in 0 until count) {
            val steps = if (distance > 0f) i else count - i
            offsets[i] = distance * (FIRST + STEP * steps)
        }
    }

    /** The pull that would have the card at the end where the spring has it now. */
    private fun reached(): Float =
        when {
            count == 0 -> 0f
            isTopLead -> offsets[0] / FIRST
            else -> offsets[count - 1] / (FIRST + STEP)
        }

    private companion object {
        const val FIRST = 0.24f
        const val STEP = 0.06f
        const val LEAD_STIFFNESS = 483.6f
        const val LEAD_DAMPING = 85f
        const val FOLLOW_STIFFNESS = 1895.4f
        const val FOLLOW_DAMPING = 67f
        const val SPRING_STEP_S = 0.001f
        const val MAX_STEP_S = 0.05f
        const val REST = 0.1f
        const val REST_SPEED = 1f
        const val MAX_RATIO = 4f
    }
}
