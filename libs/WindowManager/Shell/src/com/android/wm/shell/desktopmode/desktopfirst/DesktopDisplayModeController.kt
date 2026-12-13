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

import android.app.WindowConfiguration.ACTIVITY_TYPE_STANDARD
import android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN
import android.app.WindowConfiguration.WINDOWING_MODE_UNDEFINED
import android.app.WindowConfiguration.windowingModeToString
import android.content.Context
import android.hardware.devicestate.DeviceState
import android.hardware.devicestate.DeviceStateManager
import android.hardware.input.InputManager
import android.os.Handler
import android.os.SystemProperties
import android.provider.Settings
import android.provider.Settings.Global.DEVELOPMENT_FORCE_DESKTOP_MODE_ON_EXTERNAL_DISPLAYS
import android.util.IndentingPrintWriter
import android.view.Display.DEFAULT_DISPLAY
import android.view.IWindowManager
import android.view.InputDevice
import android.view.WindowManager.TRANSIT_CHANGE
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED
import android.view.accessibility.AccessibilityManager
import android.widget.Toast
import android.window.DesktopExperienceFlags
import android.window.WindowContainerTransaction
import com.android.internal.annotations.VisibleForTesting
import com.android.internal.protolog.ProtoLog
import com.android.wm.shell.R
import com.android.wm.shell.RootTaskDisplayAreaOrganizer
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.common.ShellExecutor
import com.android.wm.shell.desktopmode.desktopwallpaperactivity.DesktopWallpaperActivityTokenProvider
import com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_DESKTOP_MODE
import com.android.wm.shell.shared.annotations.ShellMainThread
import com.android.wm.shell.shared.desktopmode.DesktopState
import com.android.wm.shell.sysui.ShellCommandHandler
import com.android.wm.shell.sysui.ShellController
import com.android.wm.shell.sysui.ShellInit
import com.android.wm.shell.sysui.UserChangeListener
import com.android.wm.shell.transition.Transitions
import java.io.PrintWriter

/** Controls the display windowing mode in desktop mode */
class DesktopDisplayModeController(
    private val context: Context,
    shellInit: ShellInit,
    private val shellCommandHandler: ShellCommandHandler,
    private val shellController: ShellController,
    private val transitions: Transitions,
    private val rootTaskDisplayAreaOrganizer: RootTaskDisplayAreaOrganizer,
    private val windowManager: IWindowManager,
    private val accessibilityManager: AccessibilityManager,
    private val shellTaskOrganizer: ShellTaskOrganizer,
    private val desktopWallpaperActivityTokenProvider: DesktopWallpaperActivityTokenProvider,
    private val inputManager: InputManager,
    private val displayController: DisplayController,
    @ShellMainThread private val mainHandler: Handler,
    @ShellMainThread private val mainExecutor: ShellExecutor,
    private val desktopState: DesktopState,
    private val deviceStateManager: DeviceStateManager,
    private val accessoryPreferences: DesktopAccessoryPreferences,
) {

    /**
     * Debug flag to indicate whether to force default display to be in desktop-first mode
     * regardless of required factors.
     */
    private val FORCE_DESKTOP_FIRST_ON_DEFAULT_DISPLAY =
        SystemProperties.getBoolean(
            "persist.wm.debug.force_desktop_first_on_default_display_for_testing",
            false,
        )

    /**
     * Pending windowing modes mapped to displayId; entries cleared via clearPendingWindowingMode
     * when applicable transition has finished and we can refer to the windowing mode directly.
     */
    private val pendingTransitionWindowingModes = mutableMapOf<Int, Int>()

    private val inputDeviceListener =
        object : InputManager.InputDeviceListener {
            override fun onInputDeviceAdded(deviceId: Int) {
                updateDefaultDisplayWindowingMode()
            }

            override fun onInputDeviceChanged(deviceId: Int) {
                updateDefaultDisplayWindowingMode()
            }

            override fun onInputDeviceRemoved(deviceId: Int) {
                updateDefaultDisplayWindowingMode()
            }
        }

    private val tabletModeChangeListener =
        InputManager.OnTabletModeChangedListener { _, inTabletMode ->
            if (!accessibilityManager.isEnabled) return@OnTabletModeChangedListener
            val eventTextId =
                if (inTabletMode) {
                    R.string.enter_tablet_mode_text
                } else {
                    R.string.exit_tablet_mode_text
                }

            val event =
                AccessibilityEvent(TYPE_NOTIFICATION_STATE_CHANGED).apply {
                    className = Toast::class.java.name
                    packageName = context.opPackageName
                    text.add(context.getString(eventTextId))
                }
            accessibilityManager.sendAccessibilityEvent(event)
        }

    // True if the last notified device state is eligible for desktop-first.
    private var isDesktopFirstDeviceState = false

    private val deviceStateCallback =
        object : DeviceStateManager.DeviceStateCallback {
            override fun onDeviceStateChanged(state: DeviceState) {
                val newIsDesktopFirstDeviceState =
                    // When the lid is fully closed (i.e., LID_CLOSED or DOCKED), usually touchpad
                    // or keyboard are disabled but we want to keep desktop-first mode.
                    state.hasProperty(
                        DeviceState.PROPERTY_LAPTOP_HARDWARE_CONFIGURATION_LID_CLOSED
                    ) ||
                        state.hasProperty(
                            DeviceState.PROPERTY_LAPTOP_HARDWARE_CONFIGURATION_DOCKED
                        ) ||
                        // When the lid is opened, the keyboard and touchpad get activated so in
                        // theory we don't need to override the desktop-first state by this OPEN
                        // state. But because the activation of input devices may have a slight
                        // delay which causes glitches, we here include this OPEN state in the list.
                        state.hasProperty(
                            DeviceState.PROPERTY_LAPTOP_HARDWARE_CONFIGURATION_LID_OPEN
                        )
                if (newIsDesktopFirstDeviceState == isDesktopFirstDeviceState) {
                    return
                }
                isDesktopFirstDeviceState = newIsDesktopFirstDeviceState
                updateDefaultDisplayWindowingMode()
            }
        }

    init {
        shellInit.addInitCallback({ onInit() }, this)
        inputManager.registerInputDeviceListener(inputDeviceListener, mainHandler)
        inputManager.registerOnTabletModeChangedListener(tabletModeChangeListener, mainHandler)
        deviceStateManager.registerCallback(mainExecutor, deviceStateCallback)
    }

    private fun onInit() {
        shellCommandHandler.addDumpCallback(this::dump, this)
        shellController.addUserChangeListener(
            object : UserChangeListener {
                override fun onUserChanged(newUserId: Int, userContext: Context) {
                    val displayIds = rootTaskDisplayAreaOrganizer.displayIds.toSet()
                    ProtoLog.v(
                        WM_SHELL_DESKTOP_MODE,
                        "onUserChanged newUserId=%d displays=%s",
                        newUserId,
                        displayIds,
                    )
                    // Changing a user results in reconfiguring a display so we here ensure the
                    // windowing mode.
                    displayIds.forEach { displayId ->
                        if (displayId == DEFAULT_DISPLAY) {
                            updateDefaultDisplayWindowingMode()
                        } else {
                            updateExternalDisplayWindowingMode(displayId)
                        }
                    }
                }
            }
        )
    }

    /**
     * Returns whether the given [displayId] is desktop first or about to be.
     *
     * In general, [RootTaskDisplayAreaOrganizer.isDisplayDesktopFirst] should be used to check the
     * current state, but this method accounts for intermediate states before transitions are fully
     * applied.
     */
    fun isDisplayDesktopFirstOrPending(displayId: Int): Boolean {
        return if (pendingTransitionWindowingModes.contains(displayId)) {
            pendingTransitionWindowingModes[displayId] == DESKTOP_FIRST_DISPLAY_WINDOWING_MODE
        } else rootTaskDisplayAreaOrganizer.isDisplayDesktopFirst(displayId)
    }

    /** Clears the pending windowing mode for the given [displayId]. */
    fun clearPendingWindowingModeTransition(displayId: Int) {
        pendingTransitionWindowingModes.remove(displayId)
    }

    fun updateExternalDisplayWindowingMode(
        displayId: Int,
        transitionWct: WindowContainerTransaction? = null,
    ) {
        if (!DesktopExperienceFlags.ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT.isTrue) return

        val desktopModeSupported = desktopState.isDesktopModeSupportedOnDisplay(displayId)
        if (!desktopModeSupported) return

        // An external display should always be a freeform display when desktop mode is enabled.
        updateDisplayWindowingMode(displayId, DESKTOP_FIRST_DISPLAY_WINDOWING_MODE, transitionWct)
    }

    var onAccessoryChoice: ((Boolean) -> Unit)? = null
    private var accessoryUser: Int? = null
    private var connectedKeys = emptySet<String>()
    private var suppressDesktopFirst = false
    // Changes whenever a desktop exit still waiting for a display disconnect must not run.
    private var deferredExitGeneration = 0

    fun onDesktopSessionEnded() {
        deferredExitGeneration++
        suppressDesktopFirst = true
        updateDefaultDisplayWindowingMode()
    }

    /** A reconnected display can be reported before [connectedDisplayKeys] can see it. */
    fun cancelDeferredExitForDisplay(displayId: Int) {
        val display = displayController.getDisplay(displayId) ?: return
        if (DesktopAccessoryPreferences.displayKey(display) != null) deferredExitGeneration++
    }

    private fun applyAccessoryChanges(excluded: Int?, inDisconnect: Boolean) {
        val userId = shellController.currentUserId
        if (accessoryUser != userId) {
            accessoryUser = userId
            connectedKeys = emptySet()
            suppressDesktopFirst = false
            deferredExitGeneration++
        }
        val displayKeys = connectedDisplayKeys(excluded)
        val keys = (keyboardKeys().filterNotNull() + displayKeys).toSet()
        if (keys == connectedKeys) return
        val attached = keys - connectedKeys
        val detached = connectedKeys - keys
        connectedKeys = keys
        val exit =
            detached.any { accessoryPreferences.get(userId, it) == true } ||
                attached.any { accessoryPreferences.get(userId, it) == false }
        val enter = attached.any { accessoryPreferences.get(userId, it) == true }
        if (enter || attached.any { it in displayKeys }) deferredExitGeneration++
        // A remaining keyboard or display must not undo an explicit exit on the next input event.
        if (exit || enter) {
            suppressDesktopFirst = exit
            if (exit && inDisconnect) {
                exitDesktopAfterDisconnect(userId)
            } else {
                onAccessoryChoice?.invoke(!exit)
            }
        } else if (attached.isNotEmpty()) {
            suppressDesktopFirst = false
        }
    }

    // The disconnect transition counts as pending only after its request has returned.
    private fun exitDesktopAfterDisconnect(userId: Int) {
        val generation = ++deferredExitGeneration
        mainExecutor.executeDelayed(
            {
                transitions.runOnIdle {
                    if (
                        generation == deferredExitGeneration &&
                            userId == shellController.currentUserId
                    ) {
                        onAccessoryChoice?.invoke(false)
                    }
                }
            },
            0,
        )
    }

    fun updateDefaultDisplayWindowingMode(
        transitionWct: WindowContainerTransaction? = null,
        externalDisplayToExclude: Int? = null,
    ) {
        // Only a display disconnect passes a transaction for the default display.
        applyAccessoryChanges(externalDisplayToExclude, inDisconnect = transitionWct != null)
        updateDisplayWindowingMode(
            DEFAULT_DISPLAY,
            getTargetWindowingModeForDefaultDisplay(externalDisplayToExclude),
            transitionWct,
        )
    }

    /**
     * Captures the current user and the connected keyboards and displays for the user's desktop
     * mode choice. Returns the action that stores the choice for them and applies it, or null if
     * there is nothing to store.
     */
    fun onUserDesktopModeChoice(displayId: Int, enabled: Boolean): (() -> Unit)? {
        if (displayId != DEFAULT_DISPLAY) return null
        deferredExitGeneration++
        val userId = shellController.currentUserId
        val keys = (keyboardKeys().filterNotNull() + connectedDisplayKeys()).distinct()
        if (keys.isEmpty()) return null
        return {
            ProtoLog.v(WM_SHELL_DESKTOP_MODE, "onUserDesktopModeChoice enabled=%b keys=%s", enabled, keys)
            accessoryPreferences.set(userId, keys, enabled)
            if (userId == shellController.currentUserId) {
                suppressDesktopFirst = !enabled
                updateDefaultDisplayWindowingMode()
            }
        }
    }

    private fun updateDisplayWindowingMode(
        displayId: Int,
        targetDisplayWindowingMode: Int,
        transitionWct: WindowContainerTransaction?,
    ) {
        val tdaInfo = rootTaskDisplayAreaOrganizer.getDisplayAreaInfo(displayId)
        // A non-organized display (e.g., non-trusted virtual displays used in CTS) doesn't have
        // TDA.
        if (tdaInfo == null) {
            ProtoLog.w(
                WM_SHELL_DESKTOP_MODE,
                "updateDisplayWindowingMode cannot find DisplayAreaInfo for displayId=%d. This " +
                    " could happen when the display is a non-trusted virtual display.",
                displayId,
            )
            return
        }
        val taskMoveAllowed = targetDisplayWindowingMode == DESKTOP_FIRST_DISPLAY_WINDOWING_MODE

        val currentDisplayWindowingMode = tdaInfo.configuration.windowConfiguration.windowingMode
        if (currentDisplayWindowingMode == targetDisplayWindowingMode) {
            // If the windowing mode is already as needed, just make sure that the task move allowed
            // bit is set correctly.
            // LINT.IfChange(setIsTaskMoveAllowed)
            val wct = WindowContainerTransaction()
            wct.setIsTaskMoveAllowed(tdaInfo.token, taskMoveAllowed)
            shellTaskOrganizer.applyTransaction(wct)
            // LINT.ThenChange(/libs/WindowManager/Shell/src/com/android/wm/shell/desktopmode/multidesks/RootTaskDesksOrganizer.kt:updateTaskMoveAllowed)

            // Already in the target mode.
            return
        }

        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "Changing display#%d's windowing mode from %s to %s",
            displayId,
            windowingModeToString(currentDisplayWindowingMode),
            windowingModeToString(targetDisplayWindowingMode),
        )

        val wct = transitionWct ?: WindowContainerTransaction()
        wct.setWindowingMode(tdaInfo.token, targetDisplayWindowingMode)
        wct.setIsTaskMoveAllowed(tdaInfo.token, taskMoveAllowed)
        shellTaskOrganizer
            .getRunningTasks(displayId)
            .filter { it.activityType == ACTIVITY_TYPE_STANDARD }
            .forEach {
                // With multi-desks, display windowing mode doesn't affect the windowing
                // mode of freeform tasks but fullscreen tasks which are the direct children
                // of TDA.
                if (it.windowingMode == WINDOWING_MODE_FULLSCREEN) {
                    if (targetDisplayWindowingMode == DESKTOP_FIRST_DISPLAY_WINDOWING_MODE) {
                        wct.setWindowingMode(it.token, WINDOWING_MODE_FULLSCREEN)
                    } else {
                        wct.setWindowingMode(it.token, WINDOWING_MODE_UNDEFINED)
                    }
                }
            }
        // The override windowing mode of DesktopWallpaper can be UNDEFINED on fullscreen-display
        // right after the first launch while its resolved windowing mode is FULLSCREEN. We here
        // it has the FULLSCREEN override windowing mode.
        desktopWallpaperActivityTokenProvider.getToken(displayId)?.let { token ->
            wct.setWindowingMode(token, WINDOWING_MODE_FULLSCREEN)
        }
        if (transitionWct == null) {
            if (displayId == DEFAULT_DISPLAY) {
                // Directly apply the transaction on default display because the changes between
                // Desktop-first-mode and Touch-first-mode don't have visible changes on the
                // windows, e.g. fullscreen task remains fullscreen, windowed task remains windowed.
                // Note that this was done because starting a Transition might cause a flicker due
                // to ScreenshotFreezer taking an opaque screenshot of the TDA alone,without the
                // wallpaper surface.
                shellTaskOrganizer.applyTransaction(wct)
            } else {
                transitions.startTransition(TRANSIT_CHANGE, wct, /* handler= */ null)
            }
        } else {
            // If transition is not started now, update pending windowing mode so
            // other handlers can refer against it; ensure that this is cleared
            // when the transition is ultimately started.
            pendingTransitionWindowingModes[displayId] = targetDisplayWindowingMode
        }
    }

    // Do not directly use this method to check the state of desktop-first mode. Use
    // [RootTaskDisplayAreaOrganizer.isDisplayDesktopFirst] instead.
    private fun canDesktopFirstModeBeEnabledOnDefaultDisplay(
        displayToExclude: Int? = null
    ): Boolean {
        if (FORCE_DESKTOP_FIRST_ON_DEFAULT_DISPLAY) {
            ProtoLog.w(
                WM_SHELL_DESKTOP_MODE,
                "FORCE_DESKTOP_FIRST_ON_DEFAULT_DISPLAY is enabled. Forcing desktop-first for " +
                    " testing purposes.",
            )
            return true
        }

        val isDefaultDisplayDesktopEligible = isDefaultDisplayDesktopEligible()
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "canDesktopFirstModeBeEnabledOnDefaultDisplay: isDefaultDisplayDesktopEligible=%b",
            isDefaultDisplayDesktopEligible,
        )
        if (isDefaultDisplayDesktopEligible) {
            val isExtendedDisplayEnabled = isExtendedDisplayEnabled()
            val hasExternalDisplay = hasExternalDisplay(displayToExclude)
            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "canDesktopFirstModeBeEnabledOnDefaultDisplay: isExtendedDisplayEnabled=%b" +
                    " hasExternalDisplay=%b",
                isExtendedDisplayEnabled,
                hasExternalDisplay,
            )
            if (
                isExtendedDisplayEnabled &&
                    hasExternalDisplay &&
                    !isOptedOut(extendedDisplayKeys(displayToExclude))
            ) {
                return true
            }
            val hasAnyTouchpadDevice = hasAnyTouchpadDevice()
            val hasAnyPhysicalKeyboardDevice = hasAnyPhysicalKeyboardDevice()
            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "canDesktopFirstModeBeEnabledOnDefaultDisplay: hasAnyTouchpadDevice=%b" +
                    " hasAnyPhysicalKeyboardDevice=%b",
                hasAnyTouchpadDevice,
                hasAnyPhysicalKeyboardDevice,
            )
            if (
                hasAnyTouchpadDevice &&
                    hasAnyPhysicalKeyboardDevice &&
                    !isOptedOut(keyboardKeys())
            ) {
                return true
            }
            if (isOptedIn(keyboardKeys() + connectedDisplayKeys(displayToExclude))) {
                ProtoLog.v(WM_SHELL_DESKTOP_MODE,
                    "canDesktopFirstModeBeEnabledOnDefaultDisplay: desktop mode was turned on " +
                        "for a connected keyboard or display"
                )
                return true
            }
            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "canDesktopFirstModeBeEnabledOnDefaultDisplay: isDesktopFirstDeviceState=%b",
                isDesktopFirstDeviceState,
            )
            if (isDesktopFirstDeviceState) {
                return true
            }
        }
        return false
    }

    // Do not directly use this method to check the state of desktop-first mode. Use
    // [RootTaskDisplayAreaOrganizer.isDisplayDesktopFirst] instead.
    @VisibleForTesting
    fun getTargetWindowingModeForDefaultDisplay(externalDisplayToExclude: Int? = null): Int {
        if (!suppressDesktopFirst && canDesktopFirstModeBeEnabledOnDefaultDisplay(externalDisplayToExclude)) {
            return DESKTOP_FIRST_DISPLAY_WINDOWING_MODE
        }

        return TOUCH_FIRST_DISPLAY_WINDOWING_MODE
    }

    private fun isExtendedDisplayEnabled(): Boolean {
        if (DesktopExperienceFlags.ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT.isTrue) {
            return rootTaskDisplayAreaOrganizer
                .getDisplayIds()
                .filter { it != DEFAULT_DISPLAY }
                .any { displayId -> desktopState.isDesktopModeSupportedOnDisplay(displayId) }
        }

        return 0 !=
            Settings.Global.getInt(
                context.contentResolver,
                DEVELOPMENT_FORCE_DESKTOP_MODE_ON_EXTERNAL_DISPLAYS,
                0,
            )
    }

    // In a disconnect transition, the display will be gone before the DisplayInfos in
    // rootTaskDisplayAreaOrganizer are updated. To account for this, exclude the
    // disconnected display.
    private fun hasExternalDisplay(displayToExclude: Int? = null) =
        rootTaskDisplayAreaOrganizer.getDisplayIds().any {
            it != DEFAULT_DISPLAY && it != displayToExclude
        }

    private fun hasAnyTouchpadDevice() =
        inputManager.inputDeviceIds.any { deviceId ->
            inputManager.getInputDevice(deviceId)?.let { device ->
                device.supportsSource(InputDevice.SOURCE_TOUCHPAD) && device.isEnabled()
            } ?: false
        }

    private fun hasAnyPhysicalKeyboardDevice() =
        inputManager.inputDeviceIds.any { deviceId ->
            inputManager.getInputDevice(deviceId)?.let { device ->
                !device.isVirtual() && device.isFullKeyboard() && device.isEnabled()
            } ?: false
        }

    private fun physicalKeyboards(): List<InputDevice> =
        inputManager.inputDeviceIds.toList().mapNotNull { deviceId ->
            inputManager.getInputDevice(deviceId)?.takeIf { device ->
                !device.isVirtual() && device.isFullKeyboard() && device.isEnabled()
            }
        }

    private fun keyboardKeys(): List<String?> =
        physicalKeyboards().map { DesktopAccessoryPreferences.keyboardKey(it) }

    // Keys of the displays that count for the extended display trigger. A display without a key
    // is kept as null: it can neither be opted in nor out.
    private fun extendedDisplayKeys(displayToExclude: Int?): List<String?> {
        if (!DesktopExperienceFlags.ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT.isTrue) return emptyList()
        return rootTaskDisplayAreaOrganizer.displayIds
            .filter { it != displayToExclude && it != DEFAULT_DISPLAY && desktopState.isDesktopModeSupportedOnDisplay(it) }
            .map { displayId ->
                displayController.getDisplay(displayId)?.let {
                    DesktopAccessoryPreferences.displayKey(it)
                }
            }
    }

    private fun connectedDisplayKeys(displayToExclude: Int? = null): List<String> =
        rootTaskDisplayAreaOrganizer.displayIds
            .filter { it != displayToExclude && it != DEFAULT_DISPLAY }
            .mapNotNull { displayId ->
                displayController.getDisplay(displayId)?.let {
                    DesktopAccessoryPreferences.displayKey(it)
                }
            }

    private fun isOptedOut(keys: List<String?>): Boolean {
        val userId = shellController.currentUserId
        return keys.isNotEmpty() &&
            keys.all { it != null && accessoryPreferences.get(userId, it) == false }
    }

    private fun isOptedIn(keys: List<String?>): Boolean {
        val userId = shellController.currentUserId
        return keys.any { it != null && accessoryPreferences.get(userId, it) == true }
    }

    private fun isDefaultDisplayDesktopEligible(): Boolean {
        return desktopState.isDesktopModeSupportedOnDisplay(DEFAULT_DISPLAY)
    }

    private fun dump(originalWriter: PrintWriter, prefix: String) {
        val pw = IndentingPrintWriter(originalWriter, "  ", prefix)

        pw.println(TAG)
        pw.increaseIndent()
        pw.println(
            "targetWindowingModeForDefaultDisplay=" + getTargetWindowingModeForDefaultDisplay()
        )
        pw.println(
            "canDesktopFirstModeBeEnabledOnDefaultDisplay=" +
                canDesktopFirstModeBeEnabledOnDefaultDisplay()
        )
        pw.println("isDefaultDisplayDesktopEligible=" + isDefaultDisplayDesktopEligible())
        pw.println("isExtendedDisplayEnabled=" + isExtendedDisplayEnabled())
        pw.println("hasExternalDisplay=" + hasExternalDisplay())
        pw.println(
            "FORCE_DESKTOP_FIRST_ON_DEFAULT_DISPLAY=" + FORCE_DESKTOP_FIRST_ON_DEFAULT_DISPLAY
        )
        pw.println("hasAnyTouchpadDevice=" + hasAnyTouchpadDevice())
        pw.println("hasAnyPhysicalKeyboardDevice=" + hasAnyPhysicalKeyboardDevice())
        pw.println("keyboardKeys=" + keyboardKeys())
        pw.println("connectedDisplayKeys=" + connectedDisplayKeys())
        pw.println(
            "accessoryPreferences=" + accessoryPreferences.entries(shellController.currentUserId)
        )
        pw.println("isDesktopFirstDeviceState=" + isDesktopFirstDeviceState)

        pw.println("Current Desktop Display Modes:")
        pw.increaseIndent()
        rootTaskDisplayAreaOrganizer.displayIds.forEach { displayId ->
            val isDesktopFirst = rootTaskDisplayAreaOrganizer.isDisplayDesktopFirst(displayId)
            pw.println("Display#$displayId isDesktopFirst=$isDesktopFirst")
        }
    }

    companion object {
        private const val TAG = "DesktopDisplayModeController"
    }
}
