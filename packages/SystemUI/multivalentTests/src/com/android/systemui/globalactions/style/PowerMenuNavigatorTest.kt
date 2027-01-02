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
class PowerMenuNavigatorTest : SysuiTestCase() {
    private val done = mutableListOf<String>()
    private var asksHowToRestart = false
    private var time = 1000L

    private val content = contentWith(listOf("system", "recovery"))
    private val navigator =
        PowerMenuNavigator(content, ::roleOf, { asksHowToRestart }, { done += it }, { time })

    private fun contentWith(restartOptions: List<String>) =
        PowerMenuContent.of(
            listOf("power", "restart", "lockdown", "users"),
            restartOptions,
            users = listOf("owner", "guest"),
            soundModes = emptyList(),
            ::roleOf,
        )

    private fun roleOf(action: String) =
        when (action) {
            "power" -> PowerMenuRole.POWER_OFF
            "restart" -> PowerMenuRole.RESTART
            "users" -> PowerMenuRole.USERS
            else -> PowerMenuRole.OTHER
        }

    @Test
    fun tapOnPowerOff_asksFirst() {
        navigator.onTap("power")
        assertThat(done).isEmpty()
        assertThat(navigator.page).isEqualTo(PowerMenuPage.Confirm("power"))

        time += 1000
        navigator.onConfirm("power")
        assertThat(done).containsExactly("power")
    }

    @Test
    fun doubleTapOnPowerOff_doesNotConfirm() {
        navigator.onTap("power")
        time += 200
        navigator.onConfirm("power")
        assertThat(done).isEmpty()
    }

    @Test
    fun slide_doesItAtOnce() {
        navigator.onSlid("power")
        assertThat(done).containsExactly("power")
    }

    @Test
    fun restart_asksHow_onlyWithTheAdvancedRestart() {
        navigator.onSlid("restart")
        assertThat(done).containsExactly("restart")

        done.clear()
        asksHowToRestart = true
        navigator.onSlid("restart")
        assertThat(done).isEmpty()
        assertThat(navigator.page).isEqualTo(PowerMenuPage.Restart)

        time += 1000
        navigator.onTap("recovery")
        assertThat(done).containsExactly("recovery")
    }

    @Test
    fun restart_withoutOptions_isNotBlocked() {
        asksHowToRestart = true
        navigator.replaceContent(contentWith(emptyList()))
        navigator.onSlid("restart")
        assertThat(done).containsExactly("restart")
    }

    @Test
    fun otherActions_areDoneByATap() {
        navigator.onTap("lockdown")
        assertThat(done).containsExactly("lockdown")
    }

    @Test
    fun back_goesThroughThePages() {
        assertThat(navigator.back()).isFalse()

        navigator.openMore(listOf("users"))
        time += 1000
        navigator.onTap("users")
        assertThat(navigator.page).isEqualTo(PowerMenuPage.Users)

        assertThat(navigator.back()).isTrue()
        assertThat(navigator.page).isEqualTo(PowerMenuPage.More(listOf("users")))
        assertThat(navigator.back()).isTrue()
        assertThat(navigator.page).isEqualTo(PowerMenuPage.Main)
        assertThat(navigator.back()).isFalse()
    }

    @Test
    fun newActions_leaveThePage() {
        navigator.onTap("users")
        navigator.replaceContent(contentWith(emptyList()))
        assertThat(navigator.page).isEqualTo(PowerMenuPage.Main)
        assertThat(navigator.back()).isFalse()
    }
}
