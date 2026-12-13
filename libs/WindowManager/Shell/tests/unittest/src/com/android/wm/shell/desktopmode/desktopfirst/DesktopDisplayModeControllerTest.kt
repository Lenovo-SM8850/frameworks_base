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

package com.android.wm.shell.desktopmode.desktopfirst

import android.app.ActivityManager.RunningTaskInfo
import android.app.WindowConfiguration.WINDOWING_MODE_FREEFORM
import android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN
import android.app.WindowConfiguration.WINDOWING_MODE_UNDEFINED
import android.content.ContentResolver
import android.hardware.devicestate.DeviceState
import android.hardware.devicestate.DeviceStateManager
import android.hardware.input.InputManager
import android.os.Binder
import android.os.Handler
import android.platform.test.annotations.EnableFlags
import android.platform.test.annotations.UsesFlags
import android.platform.test.flag.junit.FlagsParameterization
import android.provider.Settings
import android.provider.Settings.Global.DEVELOPMENT_FORCE_DESKTOP_MODE_ON_EXTERNAL_DISPLAYS
import android.view.Display
import android.view.Display.DEFAULT_DISPLAY
import android.view.IWindowManager
import android.view.InputDevice
import android.view.WindowManager.TRANSIT_CHANGE
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED
import android.view.accessibility.AccessibilityManager
import android.window.DisplayAreaInfo
import android.window.WindowContainerToken
import android.window.WindowContainerTransaction
import android.window.WindowContainerTransaction.Change
import androidx.test.filters.SmallTest
import com.android.server.display.feature.flags.Flags as DisplayFlags
import com.android.testing.wm.util.MockToken
import com.android.wm.shell.RootTaskDisplayAreaOrganizer
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.TestRunningTaskInfoBuilder
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.common.ShellExecutor
import com.android.wm.shell.desktopmode.desktopwallpaperactivity.DesktopWallpaperActivityTokenProvider
import com.android.wm.shell.shared.desktopmode.FakeDesktopState
import com.android.wm.shell.sysui.ShellCommandHandler
import com.android.wm.shell.sysui.ShellController
import com.android.wm.shell.sysui.ShellInit
import com.android.wm.shell.sysui.UserChangeListener
import com.android.wm.shell.transition.Transitions
import com.google.common.truth.Truth.assertThat
import com.google.testing.junit.testparameterinjector.TestParameter
import com.google.testing.junit.testparameterinjector.TestParameterInjector
import com.google.testing.junit.testparameterinjector.TestParameterValuesProvider
import java.util.concurrent.Executor
import kotlin.test.assertNotNull
import org.junit.After
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.isNull
import org.mockito.Mockito.anyInt
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.same
import org.mockito.kotlin.whenever

/**
 * Test class for [DesktopDisplayModeController]
 *
 * Usage: atest WMShellUnitTests:DesktopDisplayModeControllerTest
 */
@SmallTest
@RunWith(TestParameterInjector::class)
@UsesFlags(com.android.server.display.feature.flags.Flags::class)
class DesktopDisplayModeControllerTest(
    @TestParameter(valuesProvider = FlagsParameterizationProvider::class)
    flags: FlagsParameterization
) : ShellTestCase() {
    private val shellInit = mock<ShellInit>()
    private val shellCommandHandler = mock<ShellCommandHandler>()
    private val shellController = mock<ShellController>()
    private val transitions = mock<Transitions>()
    private val rootTaskDisplayAreaOrganizer = mock<RootTaskDisplayAreaOrganizer>()
    private val mockWindowManager = mock<IWindowManager>()
    private val mockAccessibilityManager = mock<AccessibilityManager>()
    private val shellTaskOrganizer = mock<ShellTaskOrganizer>()
    private val desktopWallpaperActivityTokenProvider =
        mock<DesktopWallpaperActivityTokenProvider>()
    private val inputManager = mock<InputManager>()
    private val displayController = mock<DisplayController>()
    private val mainHandler = mock<Handler>()
    private val mainExecutor = mock<ShellExecutor>()
    private val deviceStateManager = mock<DeviceStateManager>()

    @get:Rule val temporaryFolder = TemporaryFolder()

    private lateinit var accessoryPreferences: DesktopAccessoryPreferences
    private lateinit var controller: DesktopDisplayModeController

    private val runningTasks = mutableListOf<RunningTaskInfo>()
    private val freeformTask =
        TestRunningTaskInfoBuilder().setWindowingMode(WINDOWING_MODE_FREEFORM).build()
    private val fullscreenTask =
        TestRunningTaskInfoBuilder().setWindowingMode(WINDOWING_MODE_FULLSCREEN).build()
    private val defaultTDA = DisplayAreaInfo(MockToken().token(), DEFAULT_DISPLAY, 0)
    private val externalTDA = DisplayAreaInfo(MockToken().token(), EXTERNAL_DISPLAY_ID, 0)
    private val wallpaperToken = MockToken().token()
    private val defaultDisplay = mock<Display>()
    private val externalDisplay = mock<Display>()
    private val touchpadDevice = mock<InputDevice>()
    private val keyboardDevice = mock<InputDevice>()
    private val connectedDeviceIds = mutableListOf<Int>()
    private val tabletModeListenerCaptor =
        ArgumentCaptor.forClass(InputManager.OnTabletModeChangedListener::class.java)
    private lateinit var tabletModeListener: InputManager.OnTabletModeChangedListener
    private lateinit var desktopState: FakeDesktopState

    private lateinit var extendedDisplaySettingsRestoreSession:
        ExtendedDisplaySettingsRestoreSession

    init {
        mSetFlagsRule.setFlagsParameterization(flags)
    }

    @Before
    fun setUp() {
        desktopState = FakeDesktopState()
        extendedDisplaySettingsRestoreSession =
            ExtendedDisplaySettingsRestoreSession(context.contentResolver)
        whenever(shellController.currentUserId).thenReturn(USER_ID)
        whenever(rootTaskDisplayAreaOrganizer.getDisplayIds())
            .thenReturn(intArrayOf(DEFAULT_DISPLAY))
        whenever(transitions.startTransition(anyInt(), any(), isNull())).thenReturn(Binder())
        whenever(rootTaskDisplayAreaOrganizer.getDisplayAreaInfo(DEFAULT_DISPLAY))
            .thenReturn(defaultTDA)
        whenever(rootTaskDisplayAreaOrganizer.getDisplayAreaInfo(EXTERNAL_DISPLAY_ID))
            .thenReturn(externalTDA)
        accessoryPreferences =
            DesktopAccessoryPreferences(temporaryFolder.root, Executor { it.run() })
        controller =
            DesktopDisplayModeController(
                context,
                shellInit,
                shellCommandHandler,
                shellController,
                transitions,
                rootTaskDisplayAreaOrganizer,
                mockWindowManager,
                mockAccessibilityManager,
                shellTaskOrganizer,
                desktopWallpaperActivityTokenProvider,
                inputManager,
                displayController,
                mainHandler,
                mainExecutor,
                desktopState,
                deviceStateManager,
                accessoryPreferences,
            )
        runningTasks.add(freeformTask)
        runningTasks.add(fullscreenTask)
        whenever(shellTaskOrganizer.getRunningTasks(anyInt())).thenReturn(ArrayList(runningTasks))
        whenever(desktopWallpaperActivityTokenProvider.getToken()).thenReturn(wallpaperToken)
        whenever(displayController.getDisplay(DEFAULT_DISPLAY)).thenReturn(defaultDisplay)
        whenever(displayController.getDisplay(EXTERNAL_DISPLAY_ID)).thenReturn(externalDisplay)
        desktopState.canEnterDesktopMode = true
        whenever(touchpadDevice.supportsSource(InputDevice.SOURCE_TOUCHPAD)).thenReturn(true)
        whenever(touchpadDevice.isEnabled()).thenReturn(true)
        whenever(inputManager.getInputDevice(TOUCHPAD_DEVICE_ID)).thenReturn(touchpadDevice)
        whenever(keyboardDevice.isFullKeyboard()).thenReturn(true)
        whenever(keyboardDevice.isVirtual()).thenReturn(false)
        whenever(keyboardDevice.isEnabled()).thenReturn(true)
        whenever(inputManager.getInputDevice(KEYBOARD_DEVICE_ID)).thenReturn(keyboardDevice)
        whenever(inputManager.inputDeviceIds).thenAnswer { connectedDeviceIds.toIntArray() }
        setTouchpadConnected(false)
        setKeyboardConnected(false)

        verify(inputManager)
            .registerOnTabletModeChangedListener(tabletModeListenerCaptor.capture(), any())
        tabletModeListener = tabletModeListenerCaptor.value
    }

    @After
    fun tearDown() {
        extendedDisplaySettingsRestoreSession.restore()
    }

    private fun testDisplayWindowingModeSwitchOnDisplayConnected(expectToSwitch: Boolean) {
        defaultTDA.configuration.windowConfiguration.windowingMode = WINDOWING_MODE_FULLSCREEN
        whenever(mockWindowManager.getWindowingMode(anyInt())).thenReturn(WINDOWING_MODE_FULLSCREEN)
        setExtendedMode(true)

        connectExternalDisplay()
        if (expectToSwitch) {
            // Assumes [connectExternalDisplay] properly triggered the switching transition.
            // Will verify the transition later along with [disconnectExternalDisplay].
            defaultTDA.configuration.windowConfiguration.windowingMode = WINDOWING_MODE_FREEFORM
        }
        disconnectExternalDisplay()

        if (expectToSwitch) {
            val arg = argumentCaptor<WindowContainerTransaction>()
            verify(shellTaskOrganizer, times(2)).applyTransaction(arg.capture())
            assertThat(arg.firstValue.changes[defaultTDA.token.asBinder()]?.windowingMode)
                .isEqualTo(WINDOWING_MODE_FREEFORM)
            assertThat(arg.firstValue.changes[wallpaperToken.asBinder()]?.windowingMode)
                .isEqualTo(WINDOWING_MODE_FULLSCREEN)
            assertThat(arg.secondValue.changes[defaultTDA.token.asBinder()]?.windowingMode)
                .isEqualTo(WINDOWING_MODE_FULLSCREEN)
            assertThat(arg.secondValue.changes[wallpaperToken.asBinder()]?.windowingMode)
                .isEqualTo(WINDOWING_MODE_FULLSCREEN)
        } else {
            verify(transitions, never()).startTransition(eq(TRANSIT_CHANGE), any(), isNull())
        }
    }

    @Test
    fun displayWindowingModeSwitchOnDisplayConnected() {
        testDisplayWindowingModeSwitchOnDisplayConnected(/* expectToSwitch= */ true)
    }

    @Test
    fun testTargetWindowingMode(@TestParameter param: FormFactorBasedTargetModeTestCase) {
        if (param.hasExternalDisplay) {
            connectExternalDisplay()
        } else {
            disconnectExternalDisplay()
        }
        setExtendedMode(param.extendedDisplayEnabled)
        desktopState.overrideDesktopModeSupportPerDisplay[DEFAULT_DISPLAY] =
            param.isDefaultDisplayDesktopEligible
        setTouchpadConnected(param.hasAnyTouchpadDevice)
        setKeyboardConnected(param.hasAnyKeyboardDevice)

        assertThat(controller.getTargetWindowingModeForDefaultDisplay())
            .isEqualTo(param.expectedWindowingMode)
    }

    @Test
    fun displayWindowingModeSwitch_existingTasksOnConnected() {
        defaultTDA.configuration.windowConfiguration.windowingMode = WINDOWING_MODE_FULLSCREEN
        whenever(mockWindowManager.getWindowingMode(anyInt())).thenReturn(WINDOWING_MODE_FULLSCREEN)
        setExtendedMode(true)

        connectExternalDisplay()

        val arg = argumentCaptor<WindowContainerTransaction>()
        verify(shellTaskOrganizer, times(1)).applyTransaction(arg.capture())
        assertNull(arg.firstValue.changes[freeformTask.token.asBinder()])
        assertThat(arg.firstValue.changes[fullscreenTask.token.asBinder()]?.windowingMode)
            .isEqualTo(WINDOWING_MODE_FULLSCREEN)
    }

    @Test
    fun displayWindowingModeSwitch_existingTasksOnDisconnected() {
        defaultTDA.configuration.windowConfiguration.windowingMode = WINDOWING_MODE_FREEFORM
        whenever(mockWindowManager.getWindowingMode(anyInt())).thenAnswer {
            WINDOWING_MODE_FULLSCREEN
        }
        setExtendedMode(true)

        disconnectExternalDisplay()

        val arg = argumentCaptor<WindowContainerTransaction>()
        verify(shellTaskOrganizer, times(1)).applyTransaction(arg.capture())
        assertNull(arg.firstValue.changes[freeformTask.token.asBinder()])
        assertThat(arg.firstValue.changes[fullscreenTask.token.asBinder()]?.windowingMode)
            .isEqualTo(WINDOWING_MODE_UNDEFINED)
    }

    @Test
    @EnableFlags(DisplayFlags.FLAG_ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT)
    fun externalDisplayWindowingMode() {
        externalTDA.configuration.windowConfiguration.windowingMode = WINDOWING_MODE_FULLSCREEN
        setExtendedMode(true)

        controller.updateExternalDisplayWindowingMode(EXTERNAL_DISPLAY_ID)

        val arg = argumentCaptor<WindowContainerTransaction>()
        verify(transitions, times(1)).startTransition(eq(TRANSIT_CHANGE), arg.capture(), isNull())
        assertThat(arg.firstValue.changes[externalTDA.token.asBinder()]?.windowingMode)
            .isEqualTo(WINDOWING_MODE_FREEFORM)
    }

    @Test
    fun defaultDisplay_taskMoveAllowed_noWindowingModeChange() {
        defaultTDA.configuration.windowConfiguration.windowingMode = WINDOWING_MODE_FREEFORM
        setExtendedMode(true)
        whenever(rootTaskDisplayAreaOrganizer.getDisplayIds())
            .thenReturn(intArrayOf(DEFAULT_DISPLAY, EXTERNAL_DISPLAY_ID))

        controller.updateDefaultDisplayWindowingMode()

        val arg = argumentCaptor<WindowContainerTransaction>()
        verify(shellTaskOrganizer, times(1)).applyTransaction(arg.capture())
        verify(transitions, never()).startTransition(any(), any(), any())
        arg.firstValue.assertTaskMoveAllowed(defaultTDA.token, allowed = true)
    }

    @Test
    fun defaultDisplay_taskMoveAllowed_withWindowingModeChange() {
        defaultTDA.configuration.windowConfiguration.windowingMode = WINDOWING_MODE_FULLSCREEN
        setExtendedMode(true)
        whenever(rootTaskDisplayAreaOrganizer.getDisplayIds())
            .thenReturn(intArrayOf(DEFAULT_DISPLAY, EXTERNAL_DISPLAY_ID))

        controller.updateDefaultDisplayWindowingMode()

        val arg = argumentCaptor<WindowContainerTransaction>()
        verify(shellTaskOrganizer, times(1)).applyTransaction(arg.capture())
        arg.firstValue.assertTaskMoveAllowed(defaultTDA.token, allowed = true)
    }

    @Test
    @EnableFlags(DisplayFlags.FLAG_ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT)
    fun externalDisplay_taskMoveAllowed_noWindowingModeChange() {
        externalTDA.configuration.windowConfiguration.windowingMode = WINDOWING_MODE_FREEFORM
        setExtendedMode(true)
        whenever(rootTaskDisplayAreaOrganizer.getDisplayIds())
            .thenReturn(intArrayOf(DEFAULT_DISPLAY, EXTERNAL_DISPLAY_ID))

        controller.updateExternalDisplayWindowingMode(EXTERNAL_DISPLAY_ID)

        val arg = argumentCaptor<WindowContainerTransaction>()
        verify(shellTaskOrganizer, times(1)).applyTransaction(arg.capture())
        verify(transitions, never()).startTransition(any(), any(), any())
        arg.firstValue.assertTaskMoveAllowed(externalTDA.token, allowed = true)
    }

    @Test
    @EnableFlags(DisplayFlags.FLAG_ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT)
    fun externalDisplay_taskMoveAllowed_withWindowingModeChange() {
        externalTDA.configuration.windowConfiguration.windowingMode = WINDOWING_MODE_FULLSCREEN
        setExtendedMode(true)
        whenever(rootTaskDisplayAreaOrganizer.getDisplayIds())
            .thenReturn(intArrayOf(DEFAULT_DISPLAY, EXTERNAL_DISPLAY_ID))

        controller.updateExternalDisplayWindowingMode(EXTERNAL_DISPLAY_ID)

        val arg = argumentCaptor<WindowContainerTransaction>()
        verify(transitions, times(1)).startTransition(eq(TRANSIT_CHANGE), arg.capture(), isNull())
        assertThat(arg.firstValue.changes[externalTDA.token.asBinder()]?.windowingMode)
            .isEqualTo(WINDOWING_MODE_FREEFORM)
        arg.firstValue.assertTaskMoveAllowed(externalTDA.token, allowed = true)
    }

    @Test
    fun lidClosed_overridesNoPeripherals() {
        val callbackCaptor =
            ArgumentCaptor.forClass(DeviceStateManager.DeviceStateCallback::class.java)
        verify(deviceStateManager).registerCallback(any(), callbackCaptor.capture())
        val callback = callbackCaptor.value
        val state = mock<DeviceState>()
        whenever(state.hasProperty(DeviceState.PROPERTY_LAPTOP_HARDWARE_CONFIGURATION_LID_CLOSED))
            .thenReturn(true)

        // No touchpad/keyboard connected
        setTouchpadConnected(false)
        setKeyboardConnected(false)
        setExtendedMode(true)
        desktopState.overrideDesktopModeSupportPerDisplay[DEFAULT_DISPLAY] = true
        connectExternalDisplay()
        callback.onDeviceStateChanged(state)

        assertThat(controller.getTargetWindowingModeForDefaultDisplay())
            .isEqualTo(WINDOWING_MODE_FREEFORM)
    }

    @Test
    @EnableFlags(DisplayFlags.FLAG_ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT)
    fun onUserChange_updatesWindowingMode() {
        val initRunnableCaptor = argumentCaptor<Runnable>()
        verify(shellInit).addInitCallback(initRunnableCaptor.capture(), same(controller))
        initRunnableCaptor.firstValue.run()
        val callbackCaptor = argumentCaptor<UserChangeListener>()
        verify(shellController).addUserChangeListener(callbackCaptor.capture())
        val userChangeListener = callbackCaptor.firstValue

        whenever(rootTaskDisplayAreaOrganizer.getDisplayIds())
            .thenReturn(intArrayOf(DEFAULT_DISPLAY, EXTERNAL_DISPLAY_ID))
        defaultTDA.configuration.windowConfiguration.windowingMode = WINDOWING_MODE_FULLSCREEN
        externalTDA.configuration.windowConfiguration.windowingMode = WINDOWING_MODE_FULLSCREEN
        whenever(mockWindowManager.getWindowingMode(anyInt())).thenReturn(WINDOWING_MODE_FULLSCREEN)
        setExtendedMode(true)

        userChangeListener.onUserChanged(10, context)

        // Verify that direct transaction is applied for default display, and transition for
        // external display
        val defaultArg = argumentCaptor<WindowContainerTransaction>()
        verify(shellTaskOrganizer, times(1)).applyTransaction(defaultArg.capture())
        assertThat(defaultArg.firstValue.changes[defaultTDA.token.asBinder()]?.windowingMode)
            .isEqualTo(WINDOWING_MODE_FREEFORM)

        val externalArg = argumentCaptor<WindowContainerTransaction>()
        verify(transitions, times(1))
            .startTransition(eq(TRANSIT_CHANGE), externalArg.capture(), isNull())
        assertThat(externalArg.firstValue.changes[externalTDA.token.asBinder()]?.windowingMode)
            .isEqualTo(WINDOWING_MODE_FREEFORM)
    }

    @Test
    fun onTabletModeChanged_accessibilityEventFired() {
        whenever(mockAccessibilityManager.isEnabled).thenReturn(true)

        tabletModeListener.onTabletModeChanged(0, true)

        val argumentCaptor = ArgumentCaptor.forClass(AccessibilityEvent::class.java)
        verify(mockAccessibilityManager).sendAccessibilityEvent(argumentCaptor.capture())
        val a11yEvent = argumentCaptor.value
        assertThat(a11yEvent.eventType).isEqualTo(TYPE_NOTIFICATION_STATE_CHANGED)
    }

    @Test
    fun keyboardOptedOut_withTouchpad_isTouchFirst() {
        useAccessoryKeyboard()
        setTouchpadConnected(true)
        setKeyboardConnected(true)
        accessoryPreferences.set(USER_ID, listOf(KEYBOARD_KEY), false)

        assertThat(controller.getTargetWindowingModeForDefaultDisplay())
            .isEqualTo(WINDOWING_MODE_FULLSCREEN)
    }

    @Test
    fun keyboardWithoutStoredChoice_withTouchpad_isDesktopFirst() {
        useAccessoryKeyboard()
        setTouchpadConnected(true)
        setKeyboardConnected(true)

        assertThat(controller.getTargetWindowingModeForDefaultDisplay())
            .isEqualTo(WINDOWING_MODE_FREEFORM)
    }

    @Test
    fun keyboardOptedIn_withoutTouchpad_isDesktopFirst() {
        useAccessoryKeyboard()
        setKeyboardConnected(true)
        accessoryPreferences.set(USER_ID, listOf(KEYBOARD_KEY), true)

        assertThat(controller.getTargetWindowingModeForDefaultDisplay())
            .isEqualTo(WINDOWING_MODE_FREEFORM)
    }

    @Test
    fun keyboardWithoutStoredChoice_withoutTouchpad_isTouchFirst() {
        useAccessoryKeyboard()
        setKeyboardConnected(true)

        assertThat(controller.getTargetWindowingModeForDefaultDisplay())
            .isEqualTo(WINDOWING_MODE_FULLSCREEN)
    }

    @Test
    @EnableFlags(
        DisplayFlags.FLAG_ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT,
    )
    fun extendedDisplayOptedOut_isTouchFirst() {
        useExtendedDisplay()
        accessoryPreferences.set(USER_ID, listOf(DISPLAY_KEY), false)

        assertThat(controller.getTargetWindowingModeForDefaultDisplay())
            .isEqualTo(WINDOWING_MODE_FULLSCREEN)
    }

    @Test
    @EnableFlags(
        DisplayFlags.FLAG_ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT,
    )
    fun extendedDisplayWithoutStoredChoice_isDesktopFirst() {
        useExtendedDisplay()

        assertThat(controller.getTargetWindowingModeForDefaultDisplay())
            .isEqualTo(WINDOWING_MODE_FREEFORM)
    }

    @Test
    @EnableFlags(
        DisplayFlags.FLAG_ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT,
    )
    fun extendedDisplayOptedOut_keyboardWithoutStoredChoice_withTouchpad_isDesktopFirst() {
        useExtendedDisplay()
        useAccessoryKeyboard()
        setTouchpadConnected(true)
        setKeyboardConnected(true)
        accessoryPreferences.set(USER_ID, listOf(DISPLAY_KEY), false)

        assertThat(controller.getTargetWindowingModeForDefaultDisplay())
            .isEqualTo(WINDOWING_MODE_FREEFORM)
    }

    @Test
    @EnableFlags(
        DisplayFlags.FLAG_ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT,
    )
    fun displayWithoutUniqueId_behavesAsWithoutStoredChoice() {
        useExtendedDisplay(uniqueId = null)

        assertThat(controller.getTargetWindowingModeForDefaultDisplay())
            .isEqualTo(WINDOWING_MODE_FREEFORM)

        controller.onUserDesktopModeChoice(DEFAULT_DISPLAY, enabled = false)?.invoke()

        assertThat(accessoryPreferences.entries(USER_ID)).isEmpty()
        assertThat(controller.getTargetWindowingModeForDefaultDisplay())
            .isEqualTo(WINDOWING_MODE_FREEFORM)
    }

    @Test
    @EnableFlags(
        DisplayFlags.FLAG_ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT,
    )
    fun onUserDesktopModeChoice_off_storesKeyboardAndDisplayAndIsTouchFirst() {
        useExtendedDisplay()
        useAccessoryKeyboard()
        setTouchpadConnected(true)
        setKeyboardConnected(true)

        controller.onUserDesktopModeChoice(DEFAULT_DISPLAY, enabled = false)?.invoke()

        assertThat(accessoryPreferences.entries(USER_ID))
            .containsExactly(KEYBOARD_KEY to false, DISPLAY_KEY to false)
        assertThat(controller.getTargetWindowingModeForDefaultDisplay())
            .isEqualTo(WINDOWING_MODE_FULLSCREEN)
    }

    @Test
    fun onUserDesktopModeChoice_on_storesKeyboardAndIsDesktopFirst() {
        useAccessoryKeyboard()
        setKeyboardConnected(true)

        controller.onUserDesktopModeChoice(DEFAULT_DISPLAY, enabled = true)?.invoke()

        assertThat(accessoryPreferences.entries(USER_ID)).containsExactly(KEYBOARD_KEY to true)
        assertThat(controller.getTargetWindowingModeForDefaultDisplay())
            .isEqualTo(WINDOWING_MODE_FREEFORM)
    }

    @Test
    fun onUserDesktopModeChoice_noAccessory_storesNothing() {
        val commit = controller.onUserDesktopModeChoice(DEFAULT_DISPLAY, enabled = false)

        assertNull(commit)
        assertThat(accessoryPreferences.entries(USER_ID)).isEmpty()
    }

    @Test
    fun onUserDesktopModeChoice_nonDefaultDisplay_storesNothing() {
        useAccessoryKeyboard()
        setKeyboardConnected(true)

        val commit = controller.onUserDesktopModeChoice(EXTERNAL_DISPLAY_ID, enabled = false)

        assertNull(commit)
        assertThat(accessoryPreferences.entries(USER_ID)).isEmpty()
    }

    @Test
    fun onUserDesktopModeChoice_storesNothingUntilCommitted() {
        useAccessoryKeyboard()
        setKeyboardConnected(true)

        val commit = controller.onUserDesktopModeChoice(DEFAULT_DISPLAY, enabled = false)

        assertNotNull(commit)
        assertThat(accessoryPreferences.entries(USER_ID)).isEmpty()
    }

    @Test
    fun onUserDesktopModeChoice_userChangedBeforeCommit_storesForCapturedUser() {
        useAccessoryKeyboard()
        setKeyboardConnected(true)

        val commit = controller.onUserDesktopModeChoice(DEFAULT_DISPLAY, enabled = false)
        whenever(shellController.currentUserId).thenReturn(OTHER_USER_ID)
        commit!!.invoke()

        assertThat(accessoryPreferences.entries(USER_ID)).containsExactly(KEYBOARD_KEY to false)
        assertThat(accessoryPreferences.entries(OTHER_USER_ID)).isEmpty()
    }

    @Test
    fun onUserDesktopModeChoice_keyboardChangedBeforeCommit_storesForCapturedKeyboard() {
        useAccessoryKeyboard()
        setKeyboardConnected(true)

        val commit = controller.onUserDesktopModeChoice(DEFAULT_DISPLAY, enabled = true)
        setKeyboardConnected(false)
        commit!!.invoke()

        assertThat(accessoryPreferences.entries(USER_ID)).containsExactly(KEYBOARD_KEY to true)
    }

    @Test
    fun choiceStoredForOtherUser_isNotApplied() {
        useAccessoryKeyboard()
        setTouchpadConnected(true)
        setKeyboardConnected(true)
        accessoryPreferences.set(OTHER_USER_ID, listOf(KEYBOARD_KEY), false)

        assertThat(controller.getTargetWindowingModeForDefaultDisplay())
            .isEqualTo(WINDOWING_MODE_FREEFORM)

        whenever(shellController.currentUserId).thenReturn(OTHER_USER_ID)

        assertThat(controller.getTargetWindowingModeForDefaultDisplay())
            .isEqualTo(WINDOWING_MODE_FULLSCREEN)
    }

    @Test
    fun preferredKeyboardDisconnect_exitsOnce() {
        useAccessoryKeyboard()
        val choices = mutableListOf<Boolean>()
        controller.onAccessoryChoice = { choices.add(it) }
        accessoryPreferences.set(USER_ID, listOf(KEYBOARD_KEY), true)
        setKeyboardConnected(true)
        controller.updateDefaultDisplayWindowingMode()
        controller.updateDefaultDisplayWindowingMode()
        setKeyboardConnected(false)
        controller.updateDefaultDisplayWindowingMode()
        controller.updateDefaultDisplayWindowingMode()

        assertThat(choices).containsExactly(true, false).inOrder()
    }

    @Test
    fun optedOutDisplayConnect_overridesConnectedKeyboardUntilNewChoice() {
        useAccessoryKeyboard()
        val choices = mutableListOf<Boolean>()
        controller.onAccessoryChoice = { choices.add(it) }
        accessoryPreferences.set(USER_ID, listOf(KEYBOARD_KEY), true)
        accessoryPreferences.set(USER_ID, listOf(DISPLAY_KEY), false)
        setKeyboardConnected(true)
        controller.updateDefaultDisplayWindowingMode()
        useExtendedDisplay()
        controller.updateDefaultDisplayWindowingMode()

        assertThat(choices).containsExactly(true, false).inOrder()
        assertThat(controller.getTargetWindowingModeForDefaultDisplay())
            .isEqualTo(WINDOWING_MODE_FULLSCREEN)

        controller.onUserDesktopModeChoice(DEFAULT_DISPLAY, enabled = true)?.invoke()
        assertThat(controller.getTargetWindowingModeForDefaultDisplay())
            .isEqualTo(WINDOWING_MODE_FREEFORM)
        disconnectExternalDisplay()
        assertThat(choices).containsExactly(true, false, false).inOrder()
        assertThat(controller.getTargetWindowingModeForDefaultDisplay())
            .isEqualTo(WINDOWING_MODE_FULLSCREEN)
    }

    @Test
    fun floatingConversion_keepsKeyboardPreferenceUntilReconnect() {
        useAccessoryKeyboard()
        accessoryPreferences.set(USER_ID, listOf(KEYBOARD_KEY), true)
        setKeyboardConnected(true)
        controller.updateDefaultDisplayWindowingMode()

        controller.onDesktopSessionEnded()
        controller.updateDefaultDisplayWindowingMode()
        assertThat(controller.getTargetWindowingModeForDefaultDisplay())
            .isEqualTo(WINDOWING_MODE_FULLSCREEN)
        assertThat(accessoryPreferences.get(USER_ID, KEYBOARD_KEY)).isTrue()

        setKeyboardConnected(false)
        controller.updateDefaultDisplayWindowingMode()
        setKeyboardConnected(true)
        controller.updateDefaultDisplayWindowingMode()
        assertThat(controller.getTargetWindowingModeForDefaultDisplay())
            .isEqualTo(WINDOWING_MODE_FREEFORM)
    }

    @Test
    fun disconnectInTransition_exitsOnceAfterIdle() {
        val choices = connectOptedInDisplay()

        disconnectInTransition()

        assertThat(controller.getTargetWindowingModeForDefaultDisplay())
            .isEqualTo(WINDOWING_MODE_FULLSCREEN)
        val posted = postedRunnable()
        verify(transitions, never()).runOnIdle(any())
        posted.run()
        assertThat(choices).containsExactly(true)
        idleRunnable().run()
        disconnectExternalDisplay()
        assertThat(choices).containsExactly(true, false).inOrder()
    }

    @Test
    fun disconnectInTransition_newerChoiceBeforeIdle_dropsExit() {
        val choices = connectOptedInDisplay()
        disconnectInTransition()
        postedRunnable().run()

        controller.onUserDesktopModeChoice(DEFAULT_DISPLAY, enabled = true)
        idleRunnable().run()

        assertThat(choices).containsExactly(true)
    }

    @Test
    fun disconnectInTransition_sessionEndedBeforeIdle_dropsExit() {
        val choices = connectOptedInDisplay()
        disconnectInTransition()
        postedRunnable().run()

        controller.onDesktopSessionEnded()
        idleRunnable().run()

        assertThat(choices).containsExactly(true)
    }

    @Test
    fun disconnectInTransition_reconnectBeforeIdle_dropsExit() {
        val choices = connectOptedInDisplay()
        disconnectInTransition()
        postedRunnable().run()

        connectExternalDisplay()
        idleRunnable().run()

        assertThat(choices).containsExactly(true, true)
    }

    @Test
    fun disconnectInTransition_addedBeforeDisplayAreaBeforeIdle_dropsExit() {
        val choices = connectOptedInDisplay()
        disconnectInTransition()
        postedRunnable().run()

        // The root task display area is not listed yet.
        controller.cancelDeferredExitForDisplay(EXTERNAL_DISPLAY_ID)
        idleRunnable().run()

        assertThat(choices).containsExactly(true)
    }

    @Test
    fun disconnectInTransition_virtualDisplayAddedBeforeIdle_stillExits() {
        val choices = connectOptedInDisplay()
        disconnectInTransition()
        postedRunnable().run()
        val virtualDisplay = mock<Display>()
        whenever(virtualDisplay.type).thenReturn(Display.TYPE_VIRTUAL)
        whenever(displayController.getDisplay(VIRTUAL_DISPLAY_ID)).thenReturn(virtualDisplay)

        controller.cancelDeferredExitForDisplay(VIRTUAL_DISPLAY_ID)
        idleRunnable().run()

        assertThat(choices).containsExactly(true, false).inOrder()
    }

    @Test
    fun disconnectInTransition_userChangedBeforeIdle_dropsExit() {
        val choices = connectOptedInDisplay()
        disconnectInTransition()
        postedRunnable().run()

        whenever(shellController.currentUserId).thenReturn(OTHER_USER_ID)
        idleRunnable().run()

        assertThat(choices).containsExactly(true)
    }

    @Test
    fun disconnectWithoutTransition_exitsImmediately() {
        val choices = connectOptedInDisplay()

        disconnectExternalDisplay()

        assertThat(choices).containsExactly(true, false).inOrder()
        verify(mainExecutor, never()).executeDelayed(any(), any())
    }

    private fun connectOptedInDisplay(): List<Boolean> {
        val choices = mutableListOf<Boolean>()
        controller.onAccessoryChoice = { choices.add(it) }
        accessoryPreferences.set(USER_ID, listOf(DISPLAY_KEY), true)
        useExtendedDisplay()
        return choices
    }

    // The display is still listed while its disconnect is requested and gone afterwards.
    private fun disconnectInTransition() {
        controller.updateDefaultDisplayWindowingMode(
            WindowContainerTransaction(),
            EXTERNAL_DISPLAY_ID,
        )
        whenever(rootTaskDisplayAreaOrganizer.getDisplayIds())
            .thenReturn(intArrayOf(DEFAULT_DISPLAY))
    }

    private fun postedRunnable(): Runnable {
        val captor = argumentCaptor<Runnable>()
        verify(mainExecutor).executeDelayed(captor.capture(), eq(0L))
        return captor.firstValue
    }

    private fun idleRunnable(): Runnable {
        val captor = argumentCaptor<Runnable>()
        verify(transitions).runOnIdle(captor.capture())
        return captor.firstValue
    }

    private fun useAccessoryKeyboard() {
        desktopState.overrideDesktopModeSupportPerDisplay[DEFAULT_DISPLAY] = true
        whenever(keyboardDevice.vendorId).thenReturn(KEYBOARD_VENDOR_ID)
        whenever(keyboardDevice.productId).thenReturn(KEYBOARD_PRODUCT_ID)
    }

    private fun useExtendedDisplay(uniqueId: String? = DISPLAY_UNIQUE_ID) {
        desktopState.overrideDesktopModeSupportPerDisplay[DEFAULT_DISPLAY] = true
        whenever(externalDisplay.type).thenReturn(Display.TYPE_EXTERNAL)
        whenever(externalDisplay.uniqueId).thenReturn(uniqueId)
        connectExternalDisplay()
        setExtendedMode(true)
    }

    private fun connectExternalDisplay() {
        whenever(rootTaskDisplayAreaOrganizer.getDisplayIds())
            .thenReturn(intArrayOf(DEFAULT_DISPLAY, EXTERNAL_DISPLAY_ID))
        controller.updateDefaultDisplayWindowingMode()
    }

    private fun disconnectExternalDisplay() {
        whenever(rootTaskDisplayAreaOrganizer.getDisplayIds())
            .thenReturn(intArrayOf(DEFAULT_DISPLAY))
        controller.updateDefaultDisplayWindowingMode()
    }

    private fun setExtendedMode(enabled: Boolean) {
        if (DisplayFlags.enableDisplayContentModeManagement()) {
            desktopState.overrideDesktopModeSupportPerDisplay[EXTERNAL_DISPLAY_ID] = enabled
        } else {
            Settings.Global.putInt(
                context.contentResolver,
                DEVELOPMENT_FORCE_DESKTOP_MODE_ON_EXTERNAL_DISPLAYS,
                if (enabled) 1 else 0,
            )
        }
    }

    private fun setTouchpadConnected(connected: Boolean) {
        if (connected) {
            connectedDeviceIds.add(TOUCHPAD_DEVICE_ID)
        } else {
            connectedDeviceIds.remove(TOUCHPAD_DEVICE_ID)
        }
    }

    private fun setKeyboardConnected(connected: Boolean) {
        if (connected) {
            connectedDeviceIds.add(KEYBOARD_DEVICE_ID)
        } else {
            connectedDeviceIds.remove(KEYBOARD_DEVICE_ID)
        }
    }

    private fun WindowContainerTransaction.assertTaskMoveAllowed(
        container: WindowContainerToken,
        allowed: Boolean,
    ) {
        val change = changes[container.asBinder()]
        assertNotNull(change)
        assertThat(change.isTaskMoveAllowed).isTrue()
        assertThat(change.changeMask and Change.CHANGE_IS_TASK_MOVE_ALLOWED).isNotEqualTo(0)
    }

    private class ExtendedDisplaySettingsRestoreSession(
        private val contentResolver: ContentResolver
    ) {
        private val settingName = DEVELOPMENT_FORCE_DESKTOP_MODE_ON_EXTERNAL_DISPLAYS
        private val initialValue = Settings.Global.getInt(contentResolver, settingName, 0)

        fun restore() {
            Settings.Global.putInt(contentResolver, settingName, initialValue)
        }
    }

    private class FlagsParameterizationProvider : TestParameterValuesProvider() {
        override fun provideValues(
            context: TestParameterValuesProvider.Context
        ): List<FlagsParameterization> {
            return FlagsParameterization.allCombinationsOf(
                DisplayFlags.FLAG_ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT
            )
        }
    }

    companion object {
        const val EXTERNAL_DISPLAY_ID = 100
        const val TOUCHPAD_DEVICE_ID = 10
        const val KEYBOARD_DEVICE_ID = 11
        const val KEYBOARD_VENDOR_ID = 0x12ab
        const val KEYBOARD_PRODUCT_ID = 0x34
        const val KEYBOARD_KEY = "keyboard:12ab:0034"
        const val DISPLAY_UNIQUE_ID = "local:1"
        const val VIRTUAL_DISPLAY_ID = 7
        const val USER_ID = 0
        const val OTHER_USER_ID = 10
        val DISPLAY_KEY =
            DesktopAccessoryPreferences.displayKey(Display.TYPE_EXTERNAL, DISPLAY_UNIQUE_ID)!!

        enum class FormFactorBasedTargetModeTestCase(
            val hasExternalDisplay: Boolean,
            val extendedDisplayEnabled: Boolean,
            val isDefaultDisplayDesktopEligible: Boolean,
            val hasAnyTouchpadDevice: Boolean,
            val hasAnyKeyboardDevice: Boolean,
            val expectedWindowingMode: Int,
        ) {
            EXTERNAL_EXTENDED_NO_PROJECTED_TOUCHPAD_KEYBOARD(
                hasExternalDisplay = true,
                extendedDisplayEnabled = true,
                isDefaultDisplayDesktopEligible = true,
                hasAnyTouchpadDevice = true,
                hasAnyKeyboardDevice = true,
                expectedWindowingMode = WINDOWING_MODE_FREEFORM,
            ),
            NO_EXTERNAL_EXTENDED_NO_PROJECTED_TOUCHPAD_KEYBOARD(
                hasExternalDisplay = false,
                extendedDisplayEnabled = true,
                isDefaultDisplayDesktopEligible = true,
                hasAnyTouchpadDevice = true,
                hasAnyKeyboardDevice = true,
                expectedWindowingMode = WINDOWING_MODE_FREEFORM,
            ),
            EXTERNAL_MIRROR_NO_PROJECTED_TOUCHPAD_KEYBOARD(
                hasExternalDisplay = true,
                extendedDisplayEnabled = false,
                isDefaultDisplayDesktopEligible = true,
                hasAnyTouchpadDevice = true,
                hasAnyKeyboardDevice = true,
                expectedWindowingMode = WINDOWING_MODE_FREEFORM,
            ),
            NO_EXTERNAL_MIRROR_NO_PROJECTED_TOUCHPAD_KEYBOARD(
                hasExternalDisplay = false,
                extendedDisplayEnabled = false,
                isDefaultDisplayDesktopEligible = true,
                hasAnyTouchpadDevice = true,
                hasAnyKeyboardDevice = true,
                expectedWindowingMode = WINDOWING_MODE_FREEFORM,
            ),
            EXTERNAL_EXTENDED_PROJECTED_TOUCHPAD_KEYBOARD(
                hasExternalDisplay = true,
                extendedDisplayEnabled = true,
                isDefaultDisplayDesktopEligible = false,
                hasAnyTouchpadDevice = true,
                hasAnyKeyboardDevice = true,
                expectedWindowingMode = WINDOWING_MODE_FULLSCREEN,
            ),
            NO_EXTERNAL_EXTENDED_PROJECTED_TOUCHPAD_KEYBOARD(
                hasExternalDisplay = false,
                extendedDisplayEnabled = true,
                isDefaultDisplayDesktopEligible = false,
                hasAnyTouchpadDevice = true,
                hasAnyKeyboardDevice = true,
                expectedWindowingMode = WINDOWING_MODE_FULLSCREEN,
            ),
            EXTERNAL_MIRROR_PROJECTED_TOUCHPAD_KEYBOARD(
                hasExternalDisplay = true,
                extendedDisplayEnabled = false,
                isDefaultDisplayDesktopEligible = false,
                hasAnyTouchpadDevice = true,
                hasAnyKeyboardDevice = true,
                expectedWindowingMode = WINDOWING_MODE_FULLSCREEN,
            ),
            NO_EXTERNAL_MIRROR_PROJECTED_TOUCHPAD_KEYBOARD(
                hasExternalDisplay = false,
                extendedDisplayEnabled = false,
                isDefaultDisplayDesktopEligible = false,
                hasAnyTouchpadDevice = true,
                hasAnyKeyboardDevice = true,
                expectedWindowingMode = WINDOWING_MODE_FULLSCREEN,
            ),
            EXTERNAL_EXTENDED_NO_PROJECTED_NO_TOUCHPAD_KEYBOARD(
                hasExternalDisplay = true,
                extendedDisplayEnabled = true,
                isDefaultDisplayDesktopEligible = true,
                hasAnyTouchpadDevice = false,
                hasAnyKeyboardDevice = true,
                expectedWindowingMode = WINDOWING_MODE_FREEFORM,
            ),
            NO_EXTERNAL_EXTENDED_NO_PROJECTED_NO_TOUCHPAD_KEYBOARD(
                hasExternalDisplay = false,
                extendedDisplayEnabled = true,
                isDefaultDisplayDesktopEligible = true,
                hasAnyTouchpadDevice = false,
                hasAnyKeyboardDevice = true,
                expectedWindowingMode = WINDOWING_MODE_FULLSCREEN,
            ),
            EXTERNAL_MIRROR_NO_PROJECTED_NO_TOUCHPAD_KEYBOARD(
                hasExternalDisplay = true,
                extendedDisplayEnabled = false,
                isDefaultDisplayDesktopEligible = true,
                hasAnyTouchpadDevice = false,
                hasAnyKeyboardDevice = true,
                expectedWindowingMode = WINDOWING_MODE_FULLSCREEN,
            ),
            NO_EXTERNAL_MIRROR_NO_PROJECTED_NO_TOUCHPAD_KEYBOARD(
                hasExternalDisplay = false,
                extendedDisplayEnabled = false,
                isDefaultDisplayDesktopEligible = true,
                hasAnyTouchpadDevice = false,
                hasAnyKeyboardDevice = true,
                expectedWindowingMode = WINDOWING_MODE_FULLSCREEN,
            ),
            EXTERNAL_EXTENDED_PROJECTED_NO_TOUCHPAD_KEYBOARD(
                hasExternalDisplay = true,
                extendedDisplayEnabled = true,
                isDefaultDisplayDesktopEligible = false,
                hasAnyTouchpadDevice = false,
                hasAnyKeyboardDevice = true,
                expectedWindowingMode = WINDOWING_MODE_FULLSCREEN,
            ),
            NO_EXTERNAL_EXTENDED_PROJECTED_NO_TOUCHPAD_KEYBOARD(
                hasExternalDisplay = false,
                extendedDisplayEnabled = true,
                isDefaultDisplayDesktopEligible = false,
                hasAnyTouchpadDevice = false,
                hasAnyKeyboardDevice = true,
                expectedWindowingMode = WINDOWING_MODE_FULLSCREEN,
            ),
            EXTERNAL_MIRROR_PROJECTED_NO_TOUCHPAD_KEYBOARD(
                hasExternalDisplay = true,
                extendedDisplayEnabled = false,
                isDefaultDisplayDesktopEligible = false,
                hasAnyTouchpadDevice = false,
                hasAnyKeyboardDevice = true,
                expectedWindowingMode = WINDOWING_MODE_FULLSCREEN,
            ),
            NO_EXTERNAL_MIRROR_PROJECTED_NO_TOUCHPAD_KEYBOARD(
                hasExternalDisplay = false,
                extendedDisplayEnabled = false,
                isDefaultDisplayDesktopEligible = false,
                hasAnyTouchpadDevice = false,
                hasAnyKeyboardDevice = true,
                expectedWindowingMode = WINDOWING_MODE_FULLSCREEN,
            ),
            EXTERNAL_EXTENDED_NO_PROJECTED_TOUCHPAD_NO_KEYBOARD(
                hasExternalDisplay = true,
                extendedDisplayEnabled = true,
                isDefaultDisplayDesktopEligible = true,
                hasAnyTouchpadDevice = true,
                hasAnyKeyboardDevice = false,
                expectedWindowingMode = WINDOWING_MODE_FREEFORM,
            ),
            NO_EXTERNAL_EXTENDED_NO_PROJECTED_TOUCHPAD_NO_KEYBOARD(
                hasExternalDisplay = false,
                extendedDisplayEnabled = true,
                isDefaultDisplayDesktopEligible = true,
                hasAnyTouchpadDevice = true,
                hasAnyKeyboardDevice = false,
                expectedWindowingMode = WINDOWING_MODE_FULLSCREEN,
            ),
            EXTERNAL_MIRROR_NO_PROJECTED_TOUCHPAD_NO_KEYBOARD(
                hasExternalDisplay = true,
                extendedDisplayEnabled = false,
                isDefaultDisplayDesktopEligible = true,
                hasAnyTouchpadDevice = true,
                hasAnyKeyboardDevice = false,
                expectedWindowingMode = WINDOWING_MODE_FULLSCREEN,
            ),
            NO_EXTERNAL_MIRROR_NO_PROJECTED_TOUCHPAD_NO_KEYBOARD(
                hasExternalDisplay = false,
                extendedDisplayEnabled = false,
                isDefaultDisplayDesktopEligible = true,
                hasAnyTouchpadDevice = true,
                hasAnyKeyboardDevice = false,
                expectedWindowingMode = WINDOWING_MODE_FULLSCREEN,
            ),
            EXTERNAL_EXTENDED_PROJECTED_TOUCHPAD_NO_KEYBOARD(
                hasExternalDisplay = true,
                extendedDisplayEnabled = true,
                isDefaultDisplayDesktopEligible = false,
                hasAnyTouchpadDevice = true,
                hasAnyKeyboardDevice = false,
                expectedWindowingMode = WINDOWING_MODE_FULLSCREEN,
            ),
            NO_EXTERNAL_EXTENDED_PROJECTED_TOUCHPAD_NO_KEYBOARD(
                hasExternalDisplay = false,
                extendedDisplayEnabled = true,
                isDefaultDisplayDesktopEligible = false,
                hasAnyTouchpadDevice = true,
                hasAnyKeyboardDevice = false,
                expectedWindowingMode = WINDOWING_MODE_FULLSCREEN,
            ),
            EXTERNAL_MIRROR_PROJECTED_TOUCHPAD_NO_KEYBOARD(
                hasExternalDisplay = true,
                extendedDisplayEnabled = false,
                isDefaultDisplayDesktopEligible = false,
                hasAnyTouchpadDevice = true,
                hasAnyKeyboardDevice = false,
                expectedWindowingMode = WINDOWING_MODE_FULLSCREEN,
            ),
            NO_EXTERNAL_MIRROR_PROJECTED_TOUCHPAD_NO_KEYBOARD(
                hasExternalDisplay = false,
                extendedDisplayEnabled = false,
                isDefaultDisplayDesktopEligible = false,
                hasAnyTouchpadDevice = true,
                hasAnyKeyboardDevice = false,
                expectedWindowingMode = WINDOWING_MODE_FULLSCREEN,
            ),
            EXTERNAL_EXTENDED_NO_PROJECTED_NO_TOUCHPAD_NO_KEYBOARD(
                hasExternalDisplay = true,
                extendedDisplayEnabled = true,
                isDefaultDisplayDesktopEligible = true,
                hasAnyTouchpadDevice = false,
                hasAnyKeyboardDevice = false,
                expectedWindowingMode = WINDOWING_MODE_FREEFORM,
            ),
            NO_EXTERNAL_EXTENDED_NO_PROJECTED_NO_TOUCHPAD_NO_KEYBOARD(
                hasExternalDisplay = false,
                extendedDisplayEnabled = true,
                isDefaultDisplayDesktopEligible = true,
                hasAnyTouchpadDevice = false,
                hasAnyKeyboardDevice = false,
                expectedWindowingMode = WINDOWING_MODE_FULLSCREEN,
            ),
            EXTERNAL_MIRROR_NO_PROJECTED_NO_TOUCHPAD_NO_KEYBOARD(
                hasExternalDisplay = true,
                extendedDisplayEnabled = false,
                isDefaultDisplayDesktopEligible = true,
                hasAnyTouchpadDevice = false,
                hasAnyKeyboardDevice = false,
                expectedWindowingMode = WINDOWING_MODE_FULLSCREEN,
            ),
            NO_EXTERNAL_MIRROR_NO_PROJECTED_NO_TOUCHPAD_NO_KEYBOARD(
                hasExternalDisplay = false,
                extendedDisplayEnabled = false,
                isDefaultDisplayDesktopEligible = true,
                hasAnyTouchpadDevice = false,
                hasAnyKeyboardDevice = false,
                expectedWindowingMode = WINDOWING_MODE_FULLSCREEN,
            ),
            EXTERNAL_EXTENDED_PROJECTED_NO_TOUCHPAD_NO_KEYBOARD(
                hasExternalDisplay = true,
                extendedDisplayEnabled = true,
                isDefaultDisplayDesktopEligible = false,
                hasAnyTouchpadDevice = false,
                hasAnyKeyboardDevice = false,
                expectedWindowingMode = WINDOWING_MODE_FULLSCREEN,
            ),
            NO_EXTERNAL_EXTENDED_PROJECTED_NO_TOUCHPAD_NO_KEYBOARD(
                hasExternalDisplay = false,
                extendedDisplayEnabled = true,
                isDefaultDisplayDesktopEligible = false,
                hasAnyTouchpadDevice = false,
                hasAnyKeyboardDevice = false,
                expectedWindowingMode = WINDOWING_MODE_FULLSCREEN,
            ),
            EXTERNAL_MIRROR_PROJECTED_NO_TOUCHPAD_NO_KEYBOARD(
                hasExternalDisplay = true,
                extendedDisplayEnabled = false,
                isDefaultDisplayDesktopEligible = false,
                hasAnyTouchpadDevice = false,
                hasAnyKeyboardDevice = false,
                expectedWindowingMode = WINDOWING_MODE_FULLSCREEN,
            ),
            NO_EXTERNAL_MIRROR_PROJECTED_NO_TOUCHPAD_NO_KEYBOARD(
                hasExternalDisplay = false,
                extendedDisplayEnabled = false,
                isDefaultDisplayDesktopEligible = false,
                hasAnyTouchpadDevice = false,
                hasAnyKeyboardDevice = false,
                expectedWindowingMode = WINDOWING_MODE_FULLSCREEN,
            ),
        }
    }
}
