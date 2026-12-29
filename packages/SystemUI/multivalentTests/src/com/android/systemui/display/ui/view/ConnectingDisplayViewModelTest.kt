/*
 * Copyright (C) 2025 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.systemui.display.ui.view

import android.content.Context
import android.content.ContextWrapper
import android.content.res.Resources
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.RequiresFlagsDisabled
import android.platform.test.annotations.RequiresFlagsEnabled
import android.testing.TestableLooper
import android.view.Display.DEFAULT_DISPLAY
import android.view.View
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.app.displaylib.ExternalDisplayConnectionType
import com.android.app.displaylib.ExternalDisplayConnectionType.DESKTOP
import com.android.app.displaylib.ExternalDisplayConnectionType.NOT_SPECIFIED
import com.android.server.display.feature.flags.Flags.FLAG_ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT
import com.android.systemui.SysuiTestCase
import com.android.systemui.display.data.repository.KioskModeRepository
import com.android.systemui.display.domain.interactor.ConnectedDisplayInteractor
import com.android.systemui.display.domain.interactor.ConnectedDisplayInteractor.PendingDisplay
import com.android.systemui.display.domain.interactor.connectedDisplayInteractor
import com.android.systemui.display.ui.viewmodel.ConnectingDisplayViewModel
import com.android.systemui.keyguard.data.repository.fakeKeyguardRepository
import com.android.systemui.kosmos.applicationCoroutineScope
import com.android.systemui.kosmos.mainCoroutineContext
import com.android.systemui.kosmos.testDispatcher
import com.android.systemui.kosmos.testScope
import com.android.systemui.kosmos.useUnconfinedTestDispatcher
import com.android.systemui.res.R
import com.android.systemui.statusbar.phone.SystemUIBottomSheetDialog
import com.android.systemui.statusbar.phone.systemUIDialogDismissReceiverFactory
import com.android.systemui.statusbar.policy.AccessibilityManagerWrapper
import com.android.systemui.testKosmos
import com.android.systemui.util.settings.SecureSettings
import com.android.window.flags.Flags
import com.android.wm.shell.shared.desktopmode.FakeDesktopState
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyString
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.spy
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@SmallTest
@RequiresFlagsEnabled(FLAG_ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT)
@RunWith(AndroidJUnit4::class)
@TestableLooper.RunWithLooper(setAsMainLooper = true)
class ConnectingDisplayViewModelTest : SysuiTestCase() {
    private val kosmos = testKosmos().useUnconfinedTestDispatcher()
    private val testScope = kosmos.testScope
    private val connectedDisplayInteractor = kosmos.connectedDisplayInteractor
    private val keyguardRepository = kosmos.fakeKeyguardRepository
    private val kioskModeRepository: KioskModeRepository = mock()
    private val secureSettings: SecureSettings = mock()
    private val desktopState = FakeDesktopState()
    private val accessibilityManagerWrapper: AccessibilityManagerWrapper = mock()
    private val delegateFactory: ExternalDisplayConnectionDialogDelegate.Factory = mock()
    private val bottomSheetDialogFactory: SystemUIBottomSheetDialog.Factory = mock()

    private lateinit var underTest: ConnectingDisplayViewModel

    @Before
    fun setUp() {
        underTest = createViewModel()
    }

    private fun createViewModel(
        viewModelContext: Context = context,
        interactor: ConnectedDisplayInteractor = connectedDisplayInteractor,
    ) =
        ConnectingDisplayViewModel(
            context = viewModelContext,
            desktopState = desktopState,
            secureSettings = secureSettings,
            keyguardRepository = keyguardRepository,
            kioskModeRepository = kioskModeRepository,
            connectedDisplayInteractor = interactor,
            scope = kosmos.applicationCoroutineScope,
            coroutineContext = kosmos.mainCoroutineContext,
            bgDispatcher = kosmos.testDispatcher,
            accessibilityManagerWrapper = accessibilityManagerWrapper,
            delegateFactory = delegateFactory,
            bottomSheetDialogFactory = bottomSheetDialogFactory,
            externalDisplayDialogWindowLayout = mock(),
            dialogFactory = mock(),
            dismissReceiverFactory = kosmos.systemUIDialogDismissReceiverFactory,
        )

    @Test
    @RequiresFlagsDisabled(Flags.FLAG_ENABLE_EXTERNAL_DISPLAY_CONNECTION_WHILE_LOCKED)
    fun handleNewPendingDisplay_keyguardShowingInExtendedMode_ignoresDisplay() = testScope.runTest {
        val pendingDisplay = FakePendingDisplay(id = 100)
        desktopState.overrideDesktopModeSupportPerDisplay[DEFAULT_DISPLAY] = true
        whenever(kioskModeRepository.isInKioskMode).thenReturn(MutableStateFlow(false))
        whenever(secureSettings.getInt(anyString(), anyInt())).thenReturn(0)

        underTest.handleNewPendingDisplay(
            pendingDisplay = pendingDisplay,
            isKeyguardShowing = true,
            isInKioskMode = false,
            concurrentDisplaysInProgress = false,
        )

        assertThat(pendingDisplay.isEnabled).isNull()
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_EXTERNAL_DISPLAY_CONNECTION_WHILE_LOCKED)
    fun handleNewPendingDisplay_keyguardShowingInExtendedMode_enablesDisplay() = testScope.runTest {
        val pendingDisplay = FakePendingDisplay(id = 101)
        desktopState.overrideDesktopModeSupportPerDisplay[DEFAULT_DISPLAY] = true
        whenever(kioskModeRepository.isInKioskMode).thenReturn(MutableStateFlow(false))
        whenever(secureSettings.getInt(anyString(), anyInt())).thenReturn(0)

        underTest.handleNewPendingDisplay(
            pendingDisplay = pendingDisplay,
            isKeyguardShowing = true,
            isInKioskMode = false,
            concurrentDisplaysInProgress = false,
        )

        assertThat(pendingDisplay.isEnabled).isNotNull()
        assertThat(pendingDisplay.isEnabled).isTrue()
    }

    @Test
    @DisableFlags(com.android.systemui.Flags.FLAG_ENABLE_COMPOSE_EXTERNAL_DISPLAY_DIALOG)
    fun start_notKioskNotConcurrent_passesStateToDialog() =
        assertDialogState(isInKioskMode = false, concurrentDisplaysInProgress = false)

    @Test
    @DisableFlags(com.android.systemui.Flags.FLAG_ENABLE_COMPOSE_EXTERNAL_DISPLAY_DIALOG)
    fun start_notKioskConcurrent_passesStateToDialog() =
        assertDialogState(isInKioskMode = false, concurrentDisplaysInProgress = true)

    @Test
    @DisableFlags(com.android.systemui.Flags.FLAG_ENABLE_COMPOSE_EXTERNAL_DISPLAY_DIALOG)
    fun start_kioskNotConcurrent_passesStateToDialog() =
        assertDialogState(isInKioskMode = true, concurrentDisplaysInProgress = false)

    @Test
    @DisableFlags(com.android.systemui.Flags.FLAG_ENABLE_COMPOSE_EXTERNAL_DISPLAY_DIALOG)
    fun start_kioskConcurrent_passesStateToDialog() =
        assertDialogState(isInKioskMode = true, concurrentDisplaysInProgress = true)

    @Test
    fun savedDesktop_writeFails_noAccessibilityFeedback() = testScope.runTest {
        val pendingDisplay = FakePendingDisplay(id = 1, connectionType = DESKTOP)
        setUpMirrorSetting(current = 1, writeSucceeds = false)

        connect(underTest, pendingDisplay)

        assertThat(pendingDisplay.isEnabled).isFalse()
        verify(accessibilityManagerWrapper, never()).sendAccessibilityEvent(any())
    }

    @Test
    fun savedDesktop_settingUnchanged_sendsAccessibilityFeedback() = testScope.runTest {
        val pendingDisplay = FakePendingDisplay(id = 1, connectionType = DESKTOP)
        setUpMirrorSetting(current = 0, writeSucceeds = false)

        connect(underTest, pendingDisplay)

        assertThat(pendingDisplay.isEnabled).isTrue()
        verify(accessibilityManagerWrapper).sendAccessibilityEvent(any())
    }

    @Test
    fun savedDesktop_writeSucceeds_sendsAccessibilityFeedback() = testScope.runTest {
        val pendingDisplay = FakePendingDisplay(id = 1, connectionType = DESKTOP)
        setUpMirrorSetting(current = 1, writeSucceeds = true)

        connect(underTest, pendingDisplay)

        assertThat(pendingDisplay.isEnabled).isTrue()
        verify(accessibilityManagerWrapper).sendAccessibilityEvent(any())
    }

    @Test
    fun extendedMode_writeFails_noToast() = testScope.runTest {
        val resources = connectInExtendedMode(current = 1, writeSucceeds = false)

        verify(resources, never()).getText(R.string.connected_display_connection_text)
    }

    @Test
    fun extendedMode_settingUnchanged_showsToast() = testScope.runTest {
        val resources = connectInExtendedMode(current = 0, writeSucceeds = false)

        verify(resources).getText(R.string.connected_display_connection_text)
    }

    @Test
    fun extendedMode_writeSucceeds_showsToast() = testScope.runTest {
        val resources = connectInExtendedMode(current = 1, writeSucceeds = true)

        verify(resources).getText(R.string.connected_display_connection_text)
    }

    @Test
    @DisableFlags(com.android.systemui.Flags.FLAG_ENABLE_COMPOSE_EXTERNAL_DISPLAY_DIALOG)
    fun dialogDesktop_writeFails_noAccessibilityFeedback() = testScope.runTest {
        setUpMirrorSetting(current = 1, writeSucceeds = false)

        val pendingDisplay = chooseDesktopInDialog()

        assertThat(pendingDisplay.isEnabled).isFalse()
        verify(accessibilityManagerWrapper, never()).sendAccessibilityEvent(any())
    }

    @Test
    @DisableFlags(com.android.systemui.Flags.FLAG_ENABLE_COMPOSE_EXTERNAL_DISPLAY_DIALOG)
    fun dialogDesktop_writeSucceeds_sendsAccessibilityFeedback() = testScope.runTest {
        setUpMirrorSetting(current = 1, writeSucceeds = true)

        val pendingDisplay = chooseDesktopInDialog()

        assertThat(pendingDisplay.isEnabled).isTrue()
        verify(accessibilityManagerWrapper).sendAccessibilityEvent(any())
    }

    private fun setUpMirrorSetting(current: Int, writeSucceeds: Boolean) {
        whenever(secureSettings.getIntForUser(anyString(), anyInt(), anyInt())).thenReturn(current)
        whenever(secureSettings.putIntForUser(anyString(), anyInt(), anyInt()))
            .thenReturn(writeSucceeds)
        whenever(accessibilityManagerWrapper.isEnabled).thenReturn(true)
    }

    private suspend fun connect(
        viewModel: ConnectingDisplayViewModel,
        pendingDisplay: PendingDisplay,
    ) {
        viewModel.handleNewPendingDisplay(
            pendingDisplay = pendingDisplay,
            isKeyguardShowing = false,
            isInKioskMode = false,
            concurrentDisplaysInProgress = false,
        )
    }

    /** Returns the resources that the toast text would be read from. */
    private suspend fun connectInExtendedMode(current: Int, writeSucceeds: Boolean): Resources {
        desktopState.overrideDesktopModeSupportPerDisplay[DEFAULT_DISPLAY] = true
        setUpMirrorSetting(current, writeSucceeds)
        val spiedResources = spy(context.resources)
        val spiedContext =
            object : ContextWrapper(context) {
                override fun getResources() = spiedResources
            }

        connect(createViewModel(viewModelContext = spiedContext), FakePendingDisplay(id = 1))

        return spiedResources
    }

    private fun stubDialog() {
        whenever(
                delegateFactory.create(
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                )
            )
            .thenReturn(mock())
        whenever(bottomSheetDialogFactory.create(any(), any(), any())).thenReturn(mock())
    }

    private suspend fun chooseDesktopInDialog(): FakePendingDisplay {
        val pendingDisplay = FakePendingDisplay(id = 1)
        stubDialog()
        connect(underTest, pendingDisplay)

        val onStartDesktop = argumentCaptor<View.OnClickListener>()
        verify(delegateFactory)
            .create(
                any(),
                any(),
                any(),
                any(),
                onStartDesktop.capture(),
                any(),
                any(),
                any(),
            )
        onStartDesktop.firstValue.onClick(mock())
        return pendingDisplay
    }

    private fun assertDialogState(isInKioskMode: Boolean, concurrentDisplaysInProgress: Boolean) =
        testScope.runTest {
            val interactor: ConnectedDisplayInteractor = mock()
            whenever(interactor.pendingDisplay).thenReturn(flowOf(FakePendingDisplay(id = 1)))
            whenever(interactor.concurrentDisplaysInProgress)
                .thenReturn(flowOf(concurrentDisplaysInProgress))
            whenever(interactor.connectedDisplayRemoval).thenReturn(emptyFlow())
            whenever(kioskModeRepository.isInKioskMode)
                .thenReturn(MutableStateFlow(isInKioskMode))
            stubDialog()

            createViewModel(interactor = interactor).start()
            advanceTimeBy(250)
            runCurrent()

            verify(delegateFactory)
                .create(
                    eq(concurrentDisplaysInProgress),
                    any(),
                    eq(isInKioskMode),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                )
        }

    private class FakePendingDisplay(
        override val id: Int,
        override val connectionType: ExternalDisplayConnectionType = NOT_SPECIFIED,
    ) : PendingDisplay {
        var isEnabled: Boolean? = null

        override suspend fun updateConnectionPreference(
            connectionType: ExternalDisplayConnectionType
        ) {}

        override suspend fun enable() {
            isEnabled = true
        }

        override suspend fun ignore() {
            isEnabled = false
        }
    }
}
