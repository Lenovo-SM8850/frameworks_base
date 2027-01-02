/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.globalactions.style

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class PowerMenuContentTest : SysuiTestCase() {
    private fun content(
        vararg actions: String,
        users: List<String> = listOf("owner", "guest"),
        soundModes: List<String> = listOf("ring", "mute"),
        restartOptions: List<String> = listOf("system", "recovery"),
    ) =
        PowerMenuContent.of(actions.toList(), restartOptions, users, soundModes, ::roleOf)

    private fun roleOf(action: String) =
        when (action) {
            "power" -> PowerMenuRole.POWER_OFF
            "restart" -> PowerMenuRole.RESTART
            "emergency" -> PowerMenuRole.EMERGENCY
            "users" -> PowerMenuRole.USERS
            "silent" -> PowerMenuRole.SOUND_MODE
            else -> PowerMenuRole.OTHER
        }

    @Test
    fun powerOffAndRestartAreApart_theRestKeepsItsOrder() {
        val content = content("lockdown", "power", "screenshot", "restart", "emergency")
        assertThat(content.powerOff).isEqualTo("power")
        assertThat(content.restart).isEqualTo("restart")
        assertThat(content.others).containsExactly("lockdown", "screenshot", "emergency").inOrder()
    }

    @Test
    fun actionsThatTheUserTurnedOffAreMissing() {
        val content = content("lockdown")
        assertThat(content.powerOff).isNull()
        assertThat(content.restart).isNull()
        assertThat(content.others).containsExactly("lockdown")
    }

    @Test
    fun anActionThatOpensAnEmptyListIsLeftOut() {
        val content = content("users", "silent", "power", users = emptyList())
        assertThat(content.others).containsExactly("silent")
    }

    @Test
    fun row_showsAllThatFit() {
        val row = content("power", "a", "b", "c", "d").row(4)
        assertThat(row.shown).containsExactly("a", "b", "c", "d").inOrder()
        assertThat(row.more).isEmpty()
    }

    @Test
    fun row_keepsAPlaceForMore_andLosesNothing() {
        val row = content("a", "b", "c", "d", "e", "restart").row(4)
        assertThat(row.shown).containsExactly("a", "b", "c").inOrder()
        assertThat(row.more).containsExactly("d", "e").inOrder()
    }

    @Test
    fun row_neverHidesTheEmergencyCall() {
        val row = content("a", "b", "c", "d", "emergency").row(4)
        assertThat(row.shown).containsExactly("a", "b", "emergency").inOrder()
        assertThat(row.more).containsExactly("c", "d").inOrder()
    }
}
