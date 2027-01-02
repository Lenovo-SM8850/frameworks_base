/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.doze

import android.app.AlarmManager
import android.hardware.display.AmbientDisplayConfiguration
import android.os.Handler
import androidx.test.annotation.UiThreadTest
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.dock.DockManager
import com.android.systemui.doze.DozeMachine.State
import com.android.systemui.keyguard.WakefulnessLifecycle
import com.android.systemui.settings.UserTracker
import com.android.systemui.util.settings.FakeSettings
import com.android.systemui.util.wakelock.WakeLockFake
import com.google.common.truth.Truth.assertThat
import java.util.Optional
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.atLeastOnce
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

/** Runs with a real [DozeMachine], as what counts is where the machine ends up. */
@SmallTest
@RunWith(AndroidJUnit4::class)
@UiThreadTest
class DozeAodOnDemandTest : SysuiTestCase() {
    private val alarmManager = mock<AlarmManager>()
    private val dozeHost = mock<DozeHost>()
    private val config = mock<AmbientDisplayConfiguration>()
    private val userTracker = mock<UserTracker>()
    private val dozeLog = mock<DozeLog>()
    private val dockManager = mock<DockManager>()
    private val secureSettings = FakeSettings()
    private val wakeLock = WakeLockFake()
    private val service = DozeServiceFake()

    private lateinit var underTest: DozeAodOnDemand
    private lateinit var machine: DozeMachine

    @Before
    fun setUp() {
        whenever(userTracker.userId).thenReturn(USER)
        whenever(config.alwaysOnEnabled(USER)).thenReturn(true)
        underTest =
            DozeAodOnDemand(
                mock<Handler>(),
                alarmManager,
                dozeHost,
                config,
                userTracker,
                secureSettings,
                dozeLog,
            )
        machine =
            DozeMachine(
                service,
                config,
                wakeLock,
                mock<WakefulnessLifecycle>(),
                dozeLog,
                dockManager,
                Optional.empty(),
                dozeHost,
                arrayOf<DozeMachine.Part>(underTest),
                userTracker,
            )
    }

    @Test
    fun withoutSetting_staysOnWithoutAlarm() {
        machine.requestState(State.INITIALIZED)

        assertThat(machine.state).isEqualTo(State.DOZE_AOD)
        verifyNoAlarm()
        assertThat(underTest.show()).isFalse()
        assertThat(underTest.isEnabled()).isFalse()
    }

    @Test
    fun unknownValue_staysOn() {
        secureSettings.putIntForUser(AodShowMode.SETTING, 9, USER)
        machine.requestState(State.INITIALIZED)

        verifyNoAlarm()
    }

    @Test
    fun settingOfAnotherUser_staysOn() {
        secureSettings.putIntForUser(AodShowMode.SETTING, AodShowMode.TAP.value, USER + 1)
        machine.requestState(State.INITIALIZED)

        verifyNoAlarm()
    }

    @Test
    fun tap_goesOffAfterTheTime() {
        start(AodShowMode.TAP)
        assertThat(machine.state).isEqualTo(State.DOZE_AOD)

        fireAlarm()

        assertThat(machine.state).isEqualTo(State.DOZE)
        // Nothing of ours keeps the phone awake
        assertThat(wakeLock.isHeld).isFalse()
    }

    @Test
    fun tap_showsAgain_andGoesOffAgain() {
        start(AodShowMode.TAP)
        fireAlarm()

        assertThat(underTest.show()).isTrue()
        assertThat(machine.state).isEqualTo(State.DOZE_AOD)

        fireAlarm()
        assertThat(machine.state).isEqualTo(State.DOZE)
    }

    @Test
    fun tap_whileShown_wakesUpAsUsual() {
        start(AodShowMode.TAP)

        assertThat(underTest.show()).isFalse()
        assertThat(machine.state).isEqualTo(State.DOZE_AOD)
    }

    @Test
    fun tap_whileSuppressed_wakesUpAsUsual() {
        start(AodShowMode.TAP)
        fireAlarm()

        whenever(dozeHost.isAlwaysOnSuppressed).thenReturn(true)
        assertThat(underTest.show()).isFalse()

        whenever(dozeHost.isAlwaysOnSuppressed).thenReturn(false)
        whenever(dozeHost.isPowerSaveActive).thenReturn(true)
        assertThat(underTest.show()).isFalse()
        assertThat(machine.state).isEqualTo(State.DOZE)
    }

    @Test
    fun tap_withAodOff_wakesUpAsUsual() {
        whenever(config.alwaysOnEnabled(USER)).thenReturn(false)
        start(AodShowMode.TAP)

        assertThat(machine.state).isEqualTo(State.DOZE)
        verifyNoAlarm()
        assertThat(underTest.show()).isFalse()
    }

    @Test
    fun notifications_tapWakesUpAsUsual() {
        start(AodShowMode.NOTIFICATIONS)
        fireAlarm()

        assertThat(underTest.show()).isFalse()
        assertThat(machine.state).isEqualTo(State.DOZE)
    }

    @Test
    fun pulse_cancelsTheTime_andShowsAfterIt() {
        start(AodShowMode.NOTIFICATIONS)
        machine.requestPulse(DozeLog.PULSE_REASON_NOTIFICATION)
        verify(alarmManager).cancel(any<AlarmManager.OnAlarmListener>())
        machine.requestState(State.DOZE_PULSING)

        machine.requestState(State.DOZE_PULSE_DONE)
        assertThat(machine.state).isEqualTo(State.DOZE_AOD)

        fireAlarm()
        assertThat(machine.state).isEqualTo(State.DOZE)
    }

    @Test
    fun pulseFromOff_showsAfterIt() {
        start(AodShowMode.NOTIFICATIONS)
        fireAlarm()

        machine.requestPulse(DozeLog.PULSE_REASON_NOTIFICATION)
        machine.requestState(State.DOZE_PULSING)
        machine.requestState(State.DOZE_PULSE_DONE)
        assertThat(machine.state).isEqualTo(State.DOZE_AOD)

        fireAlarm()
        assertThat(machine.state).isEqualTo(State.DOZE)
    }

    @Test
    fun canceledAlarm_thatStillFires_doesNotEndThePulse() {
        start(AodShowMode.TAP)
        val stale = lastAlarm()
        machine.requestPulse(DozeLog.PULSE_REASON_NOTIFICATION)
        machine.requestState(State.DOZE_PULSING)

        stale.onAlarm()

        assertThat(machine.state).isEqualTo(State.DOZE_PULSING)
    }

    @Test
    fun paused_keepsTheTimeAndGoesOff() {
        start(AodShowMode.TAP)
        machine.requestState(State.DOZE_AOD_PAUSING)
        machine.requestState(State.DOZE_AOD_PAUSED)

        fireAlarm()

        assertThat(machine.state).isEqualTo(State.DOZE)
        verify(alarmManager, times(1)).schedule()
    }

    @Test
    fun uncovered_doesNotStartTheTimeAgain() {
        start(AodShowMode.TAP)
        machine.requestState(State.DOZE_AOD_PAUSING)
        machine.requestState(State.DOZE_AOD)

        verify(alarmManager, times(1)).schedule()
        verify(alarmManager, never()).cancel(any<AlarmManager.OnAlarmListener>())
    }

    @Test
    fun docked_staysOn() {
        whenever(dockManager.isDocked).thenReturn(true)
        start(AodShowMode.TAP)

        assertThat(machine.state).isEqualTo(State.DOZE_AOD_DOCKED)
        verifyNoAlarm()
    }

    @Test
    fun finish_releasesTheAlarm() {
        start(AodShowMode.TAP)
        val stale = lastAlarm()

        machine.requestState(State.FINISH)
        verify(alarmManager).cancel(any<AlarmManager.OnAlarmListener>())

        stale.onAlarm()
        assertThat(machine.state).isEqualTo(State.FINISH)
        assertThat(wakeLock.isHeld).isFalse()
    }

    @Test
    fun destroy_releasesTheAlarm() {
        start(AodShowMode.TAP)

        machine.destroy()

        verify(alarmManager).cancel(any<AlarmManager.OnAlarmListener>())
    }

    private fun start(mode: AodShowMode) {
        secureSettings.putIntForUser(AodShowMode.SETTING, mode.value, USER)
        machine.requestState(State.INITIALIZED)
    }

    private fun AlarmManager.schedule() =
        setExact(any(), any(), anyOrNull(), any<AlarmManager.OnAlarmListener>(), anyOrNull())

    private fun lastAlarm(): AlarmManager.OnAlarmListener {
        val captor = argumentCaptor<AlarmManager.OnAlarmListener>()
        verify(alarmManager, atLeastOnce())
            .setExact(any(), any(), anyOrNull(), captor.capture(), anyOrNull())
        return captor.lastValue
    }

    private fun fireAlarm() = lastAlarm().onAlarm()

    private fun verifyNoAlarm() = verify(alarmManager, never()).schedule()

    private companion object {
        const val USER = 10
    }
}
