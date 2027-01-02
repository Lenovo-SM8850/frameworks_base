/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.globalactions.style

/** What the power menu of a style has to know about an action to place it. */
enum class PowerMenuRole {
    POWER_OFF,
    RESTART,
    EMERGENCY,
    /** Opens the list of the users. */
    USERS,
    /** Opens the list of the sound modes. */
    SOUND_MODE,
    OTHER,
}

/**
 * The actions of the power menu in a style. [powerOff] and [restart] get the large controls, all
 * [others] stay in the order that the user has set.
 */
class PowerMenuContent<T : Any>
private constructor(
    val powerOff: T?,
    val restart: T?,
    val others: List<T>,
    /** The ways to restart, for when the advanced restart is on. */
    val restartOptions: List<T>,
    val users: List<T>,
    val soundModes: List<T>,
    private val emergency: T?,
) {
    /** The actions beside the large controls, and the ones that are behind "More". */
    class Row<T>(val shown: List<T>, val more: List<T>)

    /**
     * Splits [others] for a row with [places]. If they do not fit, the last place is for the button
     * "More". An emergency call never is behind it.
     */
    fun row(places: Int): Row<T> {
        if (others.size <= places) return Row(others, emptyList())
        val shown = others.take((places - 1).coerceAtLeast(1)).toMutableList()
        if (emergency != null && emergency !in shown) shown[shown.lastIndex] = emergency
        return Row(shown, others.filter { it !in shown })
    }

    companion object {
        /**
         * Places [actions], which are all that may be shown now. An action that opens an empty list
         * is left out.
         */
        @JvmStatic
        fun <T : Any> of(
            actions: List<T>,
            restartOptions: List<T>,
            users: List<T>,
            soundModes: List<T>,
            roleOf: (T) -> PowerMenuRole,
        ): PowerMenuContent<T> {
            val powerOff = actions.firstOrNull { roleOf(it) == PowerMenuRole.POWER_OFF }
            val restart = actions.firstOrNull { roleOf(it) == PowerMenuRole.RESTART }
            val others =
                actions.filter {
                    when (roleOf(it)) {
                        PowerMenuRole.POWER_OFF,
                        PowerMenuRole.RESTART -> false
                        PowerMenuRole.USERS -> users.isNotEmpty()
                        PowerMenuRole.SOUND_MODE -> soundModes.isNotEmpty()
                        PowerMenuRole.EMERGENCY,
                        PowerMenuRole.OTHER -> true
                    }
                }
            return PowerMenuContent(
                powerOff,
                restart,
                others,
                restartOptions.toList(),
                users.toList(),
                soundModes.toList(),
                others.firstOrNull { roleOf(it) == PowerMenuRole.EMERGENCY },
            )
        }
    }
}
