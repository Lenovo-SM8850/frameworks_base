/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.notification.stack.domain.interactor

import android.graphics.Point
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.compose.animation.scene.ObservableTransitionState
import com.android.systemui.SysuiTestCase
import com.android.systemui.flags.DisableSceneContainer
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.keyguard.data.repository.fakeKeyguardRepository
import com.android.systemui.keyguard.domain.interactor.keyguardClockInteractor
import com.android.systemui.keyguard.shared.model.ClockSize
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.advanceTimeBy
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.useUnconfinedTestDispatcher
import com.android.systemui.notifications.data.model.CallType
import com.android.systemui.notifications.data.repository.ActiveNotificationsStoreImpl
import com.android.systemui.scene.data.repository.sceneContainerRepository
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.shade.domain.interactor.enableSingleShade
import com.android.systemui.statusbar.notification.data.model.activeNotificationModel
import com.android.systemui.statusbar.notification.data.repository.activeNotificationListRepository
import com.android.systemui.statusbar.notification.stack.data.repository.FakeHeadsUpRowRepository
import com.android.systemui.statusbar.notification.stack.data.repository.headsUpNotificationRepository
import com.android.systemui.statusbar.notification.stack.shared.model.LockscreenNotificationLayout
import com.android.systemui.testKosmos
import com.android.systemui.user.data.repository.userRepository
import com.android.systemui.util.settings.fakeSettings
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.flowOf
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class LockscreenNotificationLayoutInteractorTest : SysuiTestCase() {

    private val kosmos = testKosmos().useUnconfinedTestDispatcher()
    private val Kosmos.underTest by Kosmos.Fixture { lockscreenNotificationLayoutInteractor }

    @Test
    @EnableSceneContainer
    fun withoutSetting_cards() =
        kosmos.runTest {
            val isPresent by collectLastValue(underTest.areCardsPresent)
            setNotifications("a", "b")

            assertThat(underTest.layout.value).isEqualTo(LockscreenNotificationLayout.CARDS)
            assertThat(underTest.isCollapsed.value).isFalse()
            assertThat(isPresent).isTrue()
            assertThat(underTest.areCardsPresentValue).isTrue()
        }

    @Test
    @DisableSceneContainer
    fun withoutSceneContainer_iconsAreCards() =
        kosmos.runTest {
            setLayout(LockscreenNotificationLayout.ICONS)

            assertThat(underTest.layout.value).isEqualTo(LockscreenNotificationLayout.CARDS)
            assertThat(underTest.isCollapsed.value).isFalse()
        }

    @Test
    @EnableSceneContainer
    fun icons_keepTheLargeClock() =
        kosmos.runTest {
            enableSingleShade()
            val clockSize by collectLastValue(keyguardClockInteractor.clockSize)
            setNotifications("a", "b")
            assertThat(clockSize).isEqualTo(ClockSize.SMALL)

            setLayout(LockscreenNotificationLayout.ICONS)
            assertThat(clockSize).isEqualTo(ClockSize.LARGE)

            underTest.expand()
            assertThat(clockSize).isEqualTo(ClockSize.SMALL)
        }

    @Test
    @EnableSceneContainer
    fun collapsed_onlyKeptCardsAreDisplayed() =
        kosmos.runTest {
            enableSingleShade()
            showLockscreen()
            setNotifications("a", "b")
            val config by
                collectLastValue(
                    lockscreenNotificationsInteractor.getLockscreenDisplayConfig { _, _ -> 5 }
                )
            assertThat(config).isEqualTo(LockscreenDisplayConfig(true, 5))

            setLayout(LockscreenNotificationLayout.NUMBER)
            assertThat(config).isEqualTo(LockscreenDisplayConfig(true, 0, isCollapsed = true))

            headsUpNotificationRepository.setNotifications(FakeHeadsUpRowRepository(key = "a"))
            assertThat(config).isEqualTo(LockscreenDisplayConfig(true, 1, isCollapsed = true))

            underTest.expand()
            assertThat(config).isEqualTo(LockscreenDisplayConfig(true, 5))
        }

    @Test
    @EnableSceneContainer
    fun call_staysWithWhatIsAboveIt() =
        kosmos.runTest {
            val isPresent by collectLastValue(underTest.areCardsPresent)
            setLayout(LockscreenNotificationLayout.ICONS)
            setNotifications("navigation", "call", "message", call = "call")

            assertThat(underTest.keptCards.value).containsExactly("navigation", "call").inOrder()
            assertThat(isPresent).isTrue()
        }

    @Test
    @EnableSceneContainer
    fun expanded_collapsesWhileDozing() =
        kosmos.runTest {
            showLockscreen()
            setLayout(LockscreenNotificationLayout.ICONS)
            underTest.expand()
            assertThat(underTest.isCollapsed.value).isFalse()

            fakeKeyguardRepository.setIsDozing(true)
            runCurrent()
            assertThat(underTest.isCollapsed.value).isTrue()
        }

    @Test
    @EnableSceneContainer
    fun expanded_collapsesWithTapNextToTheCards() =
        kosmos.runTest {
            showLockscreen()
            setLayout(LockscreenNotificationLayout.ICONS)
            underTest.expand()

            fakeKeyguardRepository.lastRootViewTapPosition.value = Point(1, 2)
            runCurrent()
            assertThat(underTest.isCollapsed.value).isTrue()
        }

    private fun Kosmos.setLayout(layout: LockscreenNotificationLayout) {
        // Started first, so that it sees the change
        underTest
        fakeSettings.putIntForUser(
            LockscreenNotificationLayout.SETTING,
            layout.value,
            userRepository.getSelectedUserInfo().id,
        )
        runCurrent()
    }

    private fun Kosmos.showLockscreen() {
        underTest
        sceneContainerRepository.setTransitionState(
            flowOf(ObservableTransitionState.Idle(Scenes.Lockscreen))
        )
        advanceTimeBy(50)
    }

    private fun Kosmos.setNotifications(vararg keys: String, call: String? = null) {
        activeNotificationListRepository.activeNotifications.value =
            ActiveNotificationsStoreImpl.Builder()
                .apply {
                    keys.forEach { key ->
                        addIndividualNotif(
                            activeNotificationModel(
                                key = key,
                                callType = if (key == call) CallType.Ongoing else CallType.None,
                            )
                        )
                    }
                }
                .build()
        runCurrent()
    }
}
