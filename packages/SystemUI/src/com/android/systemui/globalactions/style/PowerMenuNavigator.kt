/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.globalactions.style

import android.os.SystemClock
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** What the power menu shows now. */
internal sealed interface PowerMenuPage<out T> {
    data object Main : PowerMenuPage<Nothing>

    /** The [actions] that did not fit on [Main]. */
    data class More<T>(val actions: List<T>) : PowerMenuPage<T>

    data object Restart : PowerMenuPage<Nothing>

    data object Users : PowerMenuPage<Nothing>

    data object SoundModes : PowerMenuPage<Nothing>

    /** Asks whether [action] is meant. */
    data class Confirm<T>(val action: T) : PowerMenuPage<T>
}

/**
 * Leads from a button of the power menu to its action. Power off and restart are never done by a
 * single tap: the slider does them, a button asks first or opens the choice of how to restart.
 */
@Stable
internal class PowerMenuNavigator<T : Any>(
    content: PowerMenuContent<T>,
    val roleOf: (T) -> PowerMenuRole,
    private val asksHowToRestart: () -> Boolean,
    private val perform: (T) -> Unit,
    private val now: () -> Long = SystemClock::uptimeMillis,
) {
    var content by mutableStateOf(content)
        private set

    var page by mutableStateOf<PowerMenuPage<T>>(PowerMenuPage.Main)
        private set

    private var previous: PowerMenuPage<T> = PowerMenuPage.Main
    private var pageOpenedAt = Long.MIN_VALUE

    /** Shows [new] actions. A page whose actions are gone is left. */
    fun replaceContent(new: PowerMenuContent<T>) {
        content = new
        if (page != PowerMenuPage.Main) open(PowerMenuPage.Main)
        previous = PowerMenuPage.Main
    }

    fun openMore(actions: List<T>) {
        if (acceptsTap()) open(PowerMenuPage.More(actions))
    }

    fun onTap(action: T) {
        if (!acceptsTap()) return
        when (roleOf(action)) {
            PowerMenuRole.POWER_OFF -> open(PowerMenuPage.Confirm(action))
            PowerMenuRole.RESTART ->
                if (!openRestartOptions()) open(PowerMenuPage.Confirm(action))
            PowerMenuRole.USERS -> open(PowerMenuPage.Users)
            PowerMenuRole.SOUND_MODE -> open(PowerMenuPage.SoundModes)
            PowerMenuRole.EMERGENCY,
            PowerMenuRole.OTHER -> perform(action)
        }
    }

    /** The button of [PowerMenuPage.Confirm]. */
    fun onConfirm(action: T) {
        if (acceptsTap()) perform(action)
    }

    /** The slider reached the end of [action] and the finger was lifted. */
    fun onSlid(action: T) {
        if (roleOf(action) != PowerMenuRole.RESTART || !openRestartOptions()) perform(action)
    }

    /** Goes back by a page. Returns false on the first one. */
    fun back(): Boolean {
        if (page == PowerMenuPage.Main) return false
        val target = previous
        previous = PowerMenuPage.Main
        open(target, isBack = true)
        return true
    }

    private fun openRestartOptions(): Boolean {
        if (content.restartOptions.isEmpty() || !asksHowToRestart()) return false
        open(PowerMenuPage.Restart)
        return true
    }

    private fun open(target: PowerMenuPage<T>, isBack: Boolean = false) {
        if (!isBack) previous = if (page == target) PowerMenuPage.Main else page
        page = target
        pageOpenedAt = now()
    }

    /** The second tap of a double tap must not land on what has just come up under the finger. */
    private fun acceptsTap() =
        pageOpenedAt == Long.MIN_VALUE || now() - pageOpenedAt >= TAP_GUARD_MILLIS

    private companion object {
        const val TAP_GUARD_MILLIS = 350L
    }
}
