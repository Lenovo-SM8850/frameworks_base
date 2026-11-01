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
import android.os.RemoteException
import android.provider.Settings
import android.util.Log
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ViewConfiguration
import com.android.internal.statusbar.IStatusBarService
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.plugins.FalsingManager
import com.android.systemui.plugins.statusbar.StatusBarStateController
import com.android.systemui.shade.domain.interactor.ShadeInteractor
import com.android.systemui.statusbar.StatusBarState
import com.android.systemui.statusbar.phone.CentralSurfaces
import com.android.systemui.tuner.TunerService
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
        private val statusBarService: IStatusBarService,
        @Main private val mainHandler: Handler,
        tunerService: TunerService,
) : GestureDetector.SimpleOnGestureListener() {

    private var doubleTapToSleepEnabled = false
    @Volatile private var tripleTapActionEnabled = false
    private val quickQsOffsetHeight: Int
    private var tapStartedOnSleepSurface = false
    private var doubleTapStartedOnSleepSurface = false

    /** A double tap was detected; a third tap within the timeout performs the selected action. */
    private var tripleTapArmed = false
    private var lastTapUpTime = 0L
    private var tripleTapDownTime = -1L
    private var lastTapX = 0f
    private var lastTapY = 0f
    private val deferredSleep = Runnable {
        tripleTapArmed = false
        val shade = shadeInteractor.get()
        if (!statusBarStateController.isDozing && shade.shadeExpansion <= 0f &&
                shade.qsExpansion <= 0f) {
            powerManager.goToSleep(lastTapUpTime, PowerManager.GO_TO_SLEEP_REASON_DOUBLE_TAP, 0)
        }
    }

    init {
        val contentObserver = object : ContentObserver(null) {
            override fun onChange(selfChange: Boolean) {
                doubleTapToSleepEnabled = LineageSettings.System.getInt(
                        context.contentResolver, LineageSettings.System.DOUBLE_TAP_SLEEP_GESTURE,
                        if (context.resources.getBoolean(org.lineageos.platform.internal.
                                R.bool.config_dt2sGestureEnabledByDefault)) 1 else 0) != 0
            }
        }
        context.contentResolver.registerContentObserver(
                LineageSettings.System.getUriFor(LineageSettings.System.DOUBLE_TAP_SLEEP_GESTURE),
                false, contentObserver)
        contentObserver.onChange(true)

        tunerService.addTunable(
                { _, newValue ->
                    tripleTapActionEnabled = TunerService.parseIntegerSwitch(newValue, false)
                },
                STATUS_BAR_TRIPLE_TAP_ACTION)

        quickQsOffsetHeight = context.resources.getDimensionPixelSize(
                com.android.internal.R.dimen.quick_qs_offset_height)
    }

    override fun onDown(e: MotionEvent): Boolean {
        if (handleThirdTap(e)) {
            // Do not let this tap start another double tap.
            tapStartedOnSleepSurface = false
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
        return false
    }

    override fun onDoubleTapEvent(e: MotionEvent): Boolean {
        doubleTapStartedOnSleepSurface =
            doubleTapStartedOnSleepSurface && isSleepSurface(e)
        if (e.actionMasked == MotionEvent.ACTION_CANCEL) {
            doubleTapStartedOnSleepSurface = false
            tapStartedOnSleepSurface = false
            return false
        }
        if (e.actionMasked != MotionEvent.ACTION_UP) {
            return false
        }

        val shouldSleep = doubleTapStartedOnSleepSurface && tapStartedOnSleepSurface &&
            !falsingManager.isFalseDoubleTap
        doubleTapStartedOnSleepSurface = false
        if (shouldSleep && tripleTapActionEnabled &&
                statusBarStateController.state == StatusBarState.SHADE) {
            tripleTapArmed = true
            lastTapUpTime = e.eventTime
            lastTapX = e.x
            lastTapY = e.y
            if (doubleTapToSleepEnabled) {
                // Leave time for a third tap before going to sleep.
                mainHandler.removeCallbacks(deferredSleep)
                mainHandler.postDelayed(deferredSleep, TRIPLE_TAP_TIMEOUT_MS)
            }
            return true
        }
        if (shouldSleep) {
            powerManager.goToSleep(e.eventTime, PowerManager.GO_TO_SLEEP_REASON_DOUBLE_TAP, 0)
        }
        return shouldSleep
    }

    /** Performs the triple-tap action when [e] is the tap that follows a detected double tap. */
    private fun handleThirdTap(e: MotionEvent): Boolean {
        // The status bar and the shade window both report the same tap.
        if (e.downTime == tripleTapDownTime) return true
        if (!tripleTapArmed) return false
        tripleTapArmed = false
        val slop = ViewConfiguration.get(context).scaledDoubleTapSlop
        if (e.eventTime - lastTapUpTime > TRIPLE_TAP_TIMEOUT_MS ||
                abs(e.x - lastTapX) > slop || abs(e.y - lastTapY) > slop ||
                !tripleTapActionEnabled || !isSleepSurface(e)) {
            return false
        }
        tripleTapDownTime = e.downTime
        mainHandler.removeCallbacks(deferredSleep)
        try {
            statusBarService.onStatusBarTripleTap(e.displayId)
        } catch (ex: RemoteException) {
            Log.w(TAG, "Could not perform the status bar triple tap action", ex)
        }
        return true
    }

    private fun isSleepSurface(e: MotionEvent): Boolean {
        val shade = shadeInteractor.get()
        // The legacy keyguard panel itself is expanded, so use normalized expansion rather
        // than isAnyExpanded. QS/shade contacts, including header taps, belong to their UI.
        val enabled = doubleTapToSleepEnabled ||
            tripleTapActionEnabled && statusBarStateController.state == StatusBarState.SHADE
        return !statusBarStateController.isDozing && enabled &&
            shade.shadeExpansion <= 0f && shade.qsExpansion <= 0f &&
            (e.y < quickQsOffsetHeight ||
                statusBarStateController.state == StatusBarState.KEYGUARD &&
                    !centralSurfaces.isBouncerShowing())
    }

    private companion object {
        const val TAG = "QQSGestureListener"
        const val TRIPLE_TAP_TIMEOUT_MS = 200L
        const val STATUS_BAR_TRIPLE_TAP_ACTION =
            "system:" + Settings.System.STATUS_BAR_TRIPLE_TAP_ACTION
    }
}
