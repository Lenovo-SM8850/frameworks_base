/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.globalactions.style

import kotlin.math.abs

/** The two ends of the slider: the top and the bottom one, or the start and the end one. */
enum class PowerSliderEnd {
    FIRST,
    SECOND,
}

/**
 * How the knob of the slider moves. Its offset is 0 in the middle, negative on the way to
 * [PowerSliderEnd.FIRST] and positive on the way to [PowerSliderEnd.SECOND]. An end without an
 * action can't be reached, the knob only gives way a little.
 */
class PowerSliderTravel(
    length: Float,
    knobSize: Float,
    inset: Float,
    private val hasFirst: Boolean,
    private val hasSecond: Boolean,
) {
    /** The offset of the knob at an end. */
    val max = ((length - knobSize) / 2 - inset).coerceAtLeast(0f)

    /** The offset after the finger has moved by [pull] since the knob was in the middle. */
    fun offsetFor(pull: Float): Float {
        val isFree = if (pull < 0) hasFirst else hasSecond
        if (isFree) return pull.coerceIn(-max, max)
        if (max == 0f) return 0f
        return max * BLOCKED_TRAVEL * pull / (abs(pull) + max)
    }

    /** How far the knob is on its way to an end, from 0 to 1. */
    fun progress(offset: Float): Float = if (max == 0f) 0f else (abs(offset) / max).coerceAtMost(1f)

    /**
     * The end that triggers its action if the finger is lifted at [offset]. [current] is the one
     * before, which the knob has to leave clearly, or the haptics would rattle at the edge.
     */
    fun endAt(offset: Float, current: PowerSliderEnd?): PowerSliderEnd? {
        val side = if (offset < 0) PowerSliderEnd.FIRST else PowerSliderEnd.SECOND
        val needed = if (side == current) LEAVE_PROGRESS else REACH_PROGRESS
        return side.takeIf { progress(offset) >= needed }
    }

    companion object {
        private const val REACH_PROGRESS = .96f
        private const val LEAVE_PROGRESS = .88f
        private const val BLOCKED_TRAVEL = .12f
    }
}

/** How the slider lies in the room that it has, and how long it is. */
class PowerSliderFit private constructor(val isVertical: Boolean, val length: Float) {
    companion object {
        /**
         * The slider stands upright if its [length] fits between the two names, lies down if it
         * only fits that way, and else is shortened in the direction with more room.
         */
        fun of(
            length: Float,
            minLength: Float,
            width: Float,
            height: Float,
            nameWidth: Float,
            nameHeight: Float,
        ): PowerSliderFit {
            val upright = height - 2 * nameHeight
            val lying = width - 2 * nameWidth
            return when {
                upright >= length -> PowerSliderFit(true, length)
                lying >= length -> PowerSliderFit(false, length)
                upright >= lying -> PowerSliderFit(true, upright.coerceAtLeast(minLength))
                else -> PowerSliderFit(false, lying.coerceAtLeast(minLength))
            }
        }
    }
}
