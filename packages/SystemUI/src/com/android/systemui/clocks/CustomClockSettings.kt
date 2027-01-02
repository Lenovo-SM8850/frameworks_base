/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.clocks

import android.content.Context
import android.os.UserHandle
import android.provider.Settings
import com.android.systemui.CoreStartable
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.settings.UserTracker
import com.android.systemui.util.settings.SecureSettings
import com.android.systemui.util.settings.SettingsProxyExt.observerFlow
import java.util.concurrent.Executor
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.json.JSONException
import org.json.JSONObject

/** The rules for the settings of the lock screen clock that more than one view depends on. */
@SysUISingleton
class CustomClockSettings @Inject constructor(private val secureSettings: SecureSettings) {

    /**
     * The clocks used to be white until a color was chosen. Now they match the wallpaper, but not
     * for somebody who had one of them before: their white is stored here, once. The step counts as
     * done for everybody else too, so a clock that is chosen later matches the wallpaper.
     */
    fun keepColorOfExistingClock(user: Int) {
        if (secureSettings.getIntForUser(COLOR_STEP_DONE, 0, user) == 1) return
        val hasClock = secureSettings.getIntForUser(STYLE, 0, user) != 0
        if (hasClock && secureSettings.getStringForUser(COLOR_MODE, user) == null) {
            secureSettings.putStringForUser(COLOR_MODE, ClockStyle.COLOR_MODE_DEFAULT, user)
        }
        secureSettings.putIntForUser(COLOR_STEP_DONE, 1, user)
    }

    /**
     * A clock was chosen in the wallpaper picker, which only knows the clocks of Google. Ours would
     * stay in front of it, so the last choice wins.
     */
    fun onPluginClockStored(user: Int) {
        if (!isPluginClock(secureSettings.getStringForUser(FACE, user))) return
        if (secureSettings.getIntForUser(STYLE, 0, user) == 0) return
        secureSettings.putIntForUser(STYLE, 0, user)
    }

    companion object {
        const val COLOR_STEP_DONE = "lock_screen_custom_clock_color_step_done"
        private const val STYLE = Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_STYLE
        private const val COLOR_MODE = Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_COLOR_MODE
        private const val FACE = Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_FACE

        /** [ClockStyle] stores a 0 when it takes over, and a choice is always an object. */
        internal fun isPluginClock(face: String?): Boolean =
            try {
                face != null && JSONObject(face).length() > 0
            } catch (e: JSONException) {
                false
            }

        /** The color mode of the current user, where [stored] is null if none was chosen. */
        fun colorMode(context: Context, stored: String?): String =
            stored
                ?: colorModeWithoutChoice(
                    isStepDone =
                        Settings.Secure.getIntForUser(
                            context.contentResolver,
                            COLOR_STEP_DONE,
                            0,
                            UserHandle.USER_CURRENT,
                        ) == 1
                )

        /** Before the step it is not known yet whether the white of an existing clock stays. */
        internal fun colorModeWithoutChoice(isStepDone: Boolean): String =
            if (isStepDone) ClockStyle.COLOR_MODE_AUTO else ClockStyle.COLOR_MODE_DEFAULT
    }
}

/** Keeps [CustomClockSettings] up to date for each user that comes to the front. */
@SysUISingleton
class CustomClockStartable
@Inject
constructor(
    @Application private val scope: CoroutineScope,
    @Background private val backgroundDispatcher: CoroutineDispatcher,
    @Background private val backgroundExecutor: Executor,
    private val secureSettings: SecureSettings,
    private val userTracker: UserTracker,
    private val settings: CustomClockSettings,
) : CoreStartable {

    private val userCallback =
        object : UserTracker.Callback {
            override fun onUserChanged(newUser: Int, userContext: Context) =
                settings.keepColorOfExistingClock(newUser)
        }

    override fun start() {
        userTracker.addCallback(userCallback, backgroundExecutor)
        scope.launch(context = backgroundDispatcher) {
            settings.keepColorOfExistingClock(userTracker.userId)
            secureSettings
                .observerFlow(
                    UserHandle.USER_ALL,
                    Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_FACE,
                )
                .collect { settings.onPluginClockStored(userTracker.userId) }
        }
    }
}
