/*
 * Copyright (C) 2023 The LineageOS Project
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

package com.android.systemui.shade

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.PowerManager
import android.os.SystemClock
import android.os.UserHandle
import android.provider.Settings
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ViewConfiguration
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.plugins.FalsingManager
import com.android.systemui.plugins.statusbar.StatusBarStateController
import com.android.systemui.qs.shared.style.LiquidGlassUser
import com.android.systemui.shade.domain.interactor.ShadeInteractor
import com.android.systemui.statusbar.StatusBarState
import com.android.systemui.statusbar.phone.CentralSurfaces
import dagger.Lazy
import lineageos.providers.LineageSettings
import javax.inject.Inject
import kotlin.math.abs

@SysUISingleton
class QQSGestureListener @Inject constructor(
        private val context: Context,
        private val falsingManager: FalsingManager,
        private val powerManager: PowerManager,
        private val statusBarStateController: StatusBarStateController,
        private val centralSurfaces: CentralSurfaces,
        private val shadeInteractor: Lazy<ShadeInteractor>,
        @Main private val mainHandler: Handler,
) : GestureDetector.SimpleOnGestureListener() {

    private var doubleTapToSleepEnabled = false
    private val quickQsOffsetHeight: Int
    private var tapStartedOnSleepSurface = false
    private var doubleTapStartedOnSleepSurface = false

    private var tripleTapToFreeformEnabled = false
    private var doubleTapStartedOnStatusBar = false
    private var lastDoubleTapUpTime = 0L
    private var lastDoubleTapX = 0f
    private var lastDoubleTapY = 0f
    private val doubleTapSlop = ViewConfiguration.get(context).scaledDoubleTapSlop
    private val deferredSleep = Runnable {
        val shade = shadeInteractor.get()
        if (!statusBarStateController.isDozing && shade.shadeExpansion <= 0f &&
                shade.qsExpansion <= 0f) {
            goToSleep(SystemClock.uptimeMillis())
        }
    }

    init {
        val contentObserver = object : ContentObserver(null) {
            override fun onChange(selfChange: Boolean) {
                doubleTapToSleepEnabled = LineageSettings.System.getIntForUser(
                        context.contentResolver, LineageSettings.System.DOUBLE_TAP_SLEEP_GESTURE,
                        if (context.resources.getBoolean(org.lineageos.platform.internal.
                                R.bool.config_dt2sGestureEnabledByDefault)) 1 else 0,
                        UserHandle.USER_CURRENT) != 0
            }
        }
        context.contentResolver.registerContentObserver(
                LineageSettings.System.getUriFor(LineageSettings.System.DOUBLE_TAP_SLEEP_GESTURE),
                false, contentObserver, UserHandle.USER_ALL)
        contentObserver.onChange(true)

        val freeformObserver = object : ContentObserver(null) {
            override fun onChange(selfChange: Boolean) {
                tripleTapToFreeformEnabled = Settings.System.getIntForUser(
                        context.contentResolver, Settings.System.STATUS_BAR_TRIPLE_TAP_FREEFORM, 0,
                        UserHandle.USER_CURRENT) != 0
            }
        }
        context.contentResolver.registerContentObserver(
                Settings.System.getUriFor(Settings.System.STATUS_BAR_TRIPLE_TAP_FREEFORM),
                false, freeformObserver, UserHandle.USER_ALL)
        freeformObserver.onChange(true)
        LiquidGlassUser.onSwitch {
            contentObserver.onChange(true)
            freeformObserver.onChange(true)
        }

        quickQsOffsetHeight = context.resources.getDimensionPixelSize(
                com.android.internal.R.dimen.quick_qs_offset_height)
    }

    override fun onDown(e: MotionEvent): Boolean {
        // GestureDetector starts over after a double tap, so the third tap arrives here.
        if (isThirdTap(e)) {
            lastDoubleTapUpTime = 0L
            tapStartedOnSleepSurface = false
            mainHandler.removeCallbacks(deferredSleep)
            FreeformStarter.openCurrentApp(context, e.displayId)
            return false
        }
        tapStartedOnSleepSurface = isSleepSurface(e)
        return false
    }

    override fun onSingleTapUp(e: MotionEvent): Boolean {
        tapStartedOnSleepSurface = tapStartedOnSleepSurface && isSleepSurface(e)
        return false
    }

    override fun onDoubleTap(e: MotionEvent): Boolean {
        // GestureDetector reports this before onDown for the second tap.
        doubleTapStartedOnSleepSurface = tapStartedOnSleepSurface && isSleepSurface(e)
        doubleTapStartedOnStatusBar = isFreeformSurface(e)
        return false
    }

    override fun onDoubleTapEvent(e: MotionEvent): Boolean {
        doubleTapStartedOnSleepSurface =
            doubleTapStartedOnSleepSurface && isSleepSurface(e)
        if (e.actionMasked == MotionEvent.ACTION_CANCEL) {
            doubleTapStartedOnSleepSurface = false
            doubleTapStartedOnStatusBar = false
            tapStartedOnSleepSurface = false
            return false
        }
        if (e.actionMasked != MotionEvent.ACTION_UP) {
            return false
        }

        val shouldSleep = doubleTapStartedOnSleepSurface && tapStartedOnSleepSurface &&
            !falsingManager.isFalseDoubleTap
        doubleTapStartedOnSleepSurface = false
        val mayBecomeTripleTap = doubleTapStartedOnStatusBar && isFreeformSurface(e)
        doubleTapStartedOnStatusBar = false
        if (mayBecomeTripleTap) {
            lastDoubleTapUpTime = e.eventTime
            lastDoubleTapX = e.x
            lastDoubleTapY = e.y
        }
        if (shouldSleep) {
            if (mayBecomeTripleTap) {
                // Leave time for a third tap before turning the screen off.
                mainHandler.removeCallbacks(deferredSleep)
                mainHandler.postDelayed(deferredSleep, TRIPLE_TAP_TIMEOUT_MS)
            } else {
                goToSleep(e.eventTime)
            }
        }
        return shouldSleep
    }

    private fun goToSleep(time: Long) {
        powerManager.goToSleep(time, PowerManager.GO_TO_SLEEP_REASON_DOUBLE_TAP, 0)
    }

    private fun isThirdTap(e: MotionEvent): Boolean =
        lastDoubleTapUpTime != 0L && isFreeformSurface(e) &&
            e.eventTime - lastDoubleTapUpTime <= TRIPLE_TAP_TIMEOUT_MS &&
            abs(e.x - lastDoubleTapX) <= doubleTapSlop &&
            abs(e.y - lastDoubleTapY) <= doubleTapSlop

    private fun isFreeformSurface(e: MotionEvent): Boolean {
        val shade = shadeInteractor.get()
        // There is only an app to open while unlocked with the shade closed.
        return tripleTapToFreeformEnabled && !statusBarStateController.isDozing &&
            statusBarStateController.state == StatusBarState.SHADE &&
            shade.shadeExpansion <= 0f && shade.qsExpansion <= 0f && e.y < quickQsOffsetHeight
    }

    private fun isSleepSurface(e: MotionEvent): Boolean {
        val shade = shadeInteractor.get()
        // The legacy keyguard panel itself is expanded, so use normalized expansion rather
        // than isAnyExpanded. QS/shade contacts, including header taps, belong to their UI.
        return !statusBarStateController.isDozing && doubleTapToSleepEnabled &&
            shade.shadeExpansion <= 0f && shade.qsExpansion <= 0f &&
            (e.y < quickQsOffsetHeight ||
                statusBarStateController.state == StatusBarState.KEYGUARD &&
                    !centralSurfaces.isBouncerShowing())
    }

    private companion object {
        const val TRIPLE_TAP_TIMEOUT_MS = 250L
    }
}
