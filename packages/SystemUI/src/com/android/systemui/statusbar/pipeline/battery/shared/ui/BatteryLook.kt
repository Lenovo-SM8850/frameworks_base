/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.pipeline.battery.shared.ui

import com.android.systemui.statusbar.pipeline.battery.data.repository.BatteryRepository

/** What a battery in the look of another system tells with its colors and signs. */
enum class BatteryState {
    NORMAL,
    LOW,
    CHARGING,
    /** Plugged in, but not charging to protect the battery. */
    PROTECTED,
    POWER_SAVE,
    UNKNOWN,
}

/** The sign that a battery has in it or next to it. */
enum class BatterySign {
    BOLT,
    SHIELD,
    LEAF,
    WARNING,
    QUESTION,
}

/** When the batteries of the other systems change what they show. [lowLevel] is still low. */
enum class BatteryLook(private val lowLevel: Int) {
    COLOR_OS(20),
    ONE_UI(15),
    HYPER_OS(19);

    fun state(level: Int?, attribution: BatteryGlyph?): BatteryState =
        when {
            level == null || attribution is BatteryGlyph.Question -> BatteryState.UNKNOWN
            attribution is BatteryGlyph.Plus -> BatteryState.POWER_SAVE
            attribution is BatteryGlyph.Defend -> BatteryState.PROTECTED
            attribution is BatteryGlyph.Bolt -> BatteryState.CHARGING
            level <= lowLevel -> BatteryState.LOW
            else -> BatteryState.NORMAL
        }

    /** The sign for [state]. ColorOS and HyperOS show the battery saver only with a color. */
    fun sign(state: BatteryState, level: Int?): BatterySign? =
        when (state) {
            BatteryState.UNKNOWN -> BatterySign.QUESTION
            BatteryState.PROTECTED -> BatterySign.SHIELD
            BatteryState.CHARGING -> BatterySign.BOLT
            BatteryState.NORMAL,
            BatteryState.LOW,
            BatteryState.POWER_SAVE ->
                when {
                    this != ONE_UI -> null
                    isNearlyEmpty(level) -> BatterySign.WARNING
                    state == BatteryState.POWER_SAVE -> BatterySign.LEAF
                    else -> null
                }
        }

    /**
     * How much of the battery is filled, from 0 to 1. The round ends of One UI would hide the
     * levels near them, so it has steps there.
     */
    fun filled(level: Int?): Float {
        val share = (level ?: 0).coerceIn(0, 100) / 100f
        return when {
            this != ONE_UI -> share
            isNearlyEmpty(level) -> 0f
            share <= ONE_UI_LOW_FILL -> ONE_UI_LOW_FILL
            share >= ONE_UI_FULL_FROM -> 1f
            else -> share
        }
    }

    companion object {
        private const val ONE_UI_NEARLY_EMPTY = 4
        private const val ONE_UI_LOW_FILL = .15f
        private const val ONE_UI_FULL_FROM = .96f

        private fun isNearlyEmpty(level: Int?) = level != null && level <= ONE_UI_NEARLY_EMPTY

        /** The look of a [BatteryRepository.batteryIconStyle], null for our own batteries. */
        fun of(iconStyle: Int): BatteryLook? =
            when (iconStyle) {
                BatteryRepository.ICON_STYLE_COLOR_OS -> COLOR_OS
                BatteryRepository.ICON_STYLE_ONE_UI -> ONE_UI
                BatteryRepository.ICON_STYLE_HYPER_OS -> HYPER_OS
                else -> null
            }
    }
}
