/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.pipeline.shared.ui

import com.android.systemui.style.SystemStyle

/**
 * The signal bars of another system, in sp. All of them are [HEIGHT] high. ColorOS and HyperOS have
 * no fifth bar, so theirs are made to match the other four.
 *
 * With two SIMs in one icon, the active one has the [stackedHeights] and the other one is a row of
 * bars of [dotHeight] below it.
 */
enum class SignalBars(
    val barWidth: Float,
    val gap: Float,
    val corner: Float,
    /** The opacity of a bar that is not reached. */
    val offAlpha: Float,
    val heights: List<Float>,
    val dotHeight: Float,
    val stackedHeights: List<Float>,
) {
    COLOR_OS_FOUR(
        barWidth = 2.4f,
        gap = 1.6f,
        corner = 1f,
        offAlpha = .3f,
        heights = listOf(4.5f, 7f, 9.5f, 12f),
        dotHeight = 2.4f,
        stackedHeights = listOf(2.4f, 4.6f, 6.5f, 8.6f),
    ),
    COLOR_OS_FIVE(
        barWidth = 2.1f,
        gap = 1.25f,
        corner = .9f,
        offAlpha = .3f,
        heights = listOf(4.2f, 6.15f, 8.1f, 10.05f, 12f),
        dotHeight = 2.1f,
        stackedHeights = listOf(2.1f, 3.75f, 5.4f, 7.05f, 8.7f),
    ),
    ONE_UI_FOUR(
        barWidth = 1.6f,
        gap = 1.5f,
        corner = .8f,
        offAlpha = .4f,
        heights = listOf(3.2f, 6.1f, 9.1f, 12f),
        dotHeight = 2.55f,
        stackedHeights = listOf(2.55f, 4.55f, 6.5f, 8.5f),
    ),
    ONE_UI_FIVE(
        barWidth = 1.4f,
        gap = 1.05f,
        corner = .7f,
        offAlpha = .4f,
        heights = listOf(3.2f, 5.4f, 7.6f, 9.8f, 12f),
        dotHeight = 2.55f,
        stackedHeights = listOf(2.55f, 4f, 5.5f, 7f, 8.5f),
    ),
    HYPER_OS_FOUR(
        barWidth = 2.5f,
        gap = 1.75f,
        corner = .65f,
        offAlpha = .4f,
        heights = listOf(4f, 6.25f, 9.35f, 12f),
        dotHeight = 2.5f,
        stackedHeights = listOf(2.5f, 4.5f, 6.5f, 8.5f),
    ),
    HYPER_OS_FIVE(
        barWidth = 2.1f,
        gap = 1.3f,
        corner = .55f,
        offAlpha = .4f,
        heights = listOf(4f, 6f, 8f, 10f, 12f),
        dotHeight = 2.1f,
        stackedHeights = listOf(2.5f, 4f, 5.5f, 7f, 8.5f),
    );

    val width: Float
        get() = barWidth * heights.size + gap * (heights.size - 1)

    companion object {
        const val HEIGHT = 12f

        /** The bars of [style] for a signal with [numberOfBars], null for the stock ones. */
        fun of(style: SystemStyle, numberOfBars: Int): SignalBars? {
            val isFive = numberOfBars == 5
            return when (style) {
                SystemStyle.STOCK -> null
                SystemStyle.COLOR_OS -> if (isFive) COLOR_OS_FIVE else COLOR_OS_FOUR
                SystemStyle.ONE_UI -> if (isFive) ONE_UI_FIVE else ONE_UI_FOUR
                SystemStyle.HYPER_OS -> if (isFive) HYPER_OS_FIVE else HYPER_OS_FOUR
            }
        }
    }
}

/** What is wrong with a signal. */
enum class SignalMark {
    NONE,
    /** No network at all, which the other systems show in their own way. */
    NO_SERVICE,
    /** There is a signal, but no internet with it. */
    NO_INTERNET;

    companion object {
        /** A signal without service has the level 0 and [isMarked], see MobileIconInteractor. */
        fun of(level: Int, isMarked: Boolean): SignalMark =
            when {
                !isMarked -> NONE
                level == 0 -> NO_SERVICE
                else -> NO_INTERNET
            }
    }
}
