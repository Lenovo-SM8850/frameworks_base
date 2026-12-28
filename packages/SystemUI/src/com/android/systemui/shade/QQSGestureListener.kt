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
import android.os.Handler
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
import com.android.systemui.tuner.TunerService
import dagger.Lazy
import javax.inject.Inject
import kotlin.math.abs

@SysUISingleton
class QQSGestureListener @Inject constructor(
        private val context: Context,
        private val falsingManager: FalsingManager,
        private val statusBarStateController: StatusBarStateController,
        private val shadeInteractor: Lazy<ShadeInteractor>,
        private val statusBarService: IStatusBarService,
        @Main private val mainHandler: Handler,
        tunerService: TunerService,
) : GestureDetector.SimpleOnGestureListener() {

    @Volatile private var doubleTapActionEnabled = true
    @Volatile private var tripleTapActionEnabled = false
    private val quickQsOffsetHeight: Int
    private var tapStartedOnStatusBar = false
    private var doubleTapStartedOnStatusBar = false

    /** A double tap was detected; a third tap within the timeout performs its own action. */
    private var tripleTapArmed = false
    private var lastTapUpTime = 0L
    private var lastTapDisplayId = 0
    private var doubleTapDownTime = -1L
    private var tripleTapDownTime = -1L
    private var tripleTapPending = false
    private var tripleTapDownX = 0f
    private var tripleTapDownY = 0f
    private var lastTapX = 0f
    private var lastTapY = 0f
    private val deferredDoubleTap = Runnable {
        tripleTapArmed = false
        if (isStatusBarOnly()) {
            reportTaps(lastTapDisplayId, tapCount = 2)
        }
    }

    init {
        tunerService.addTunable(
                { key, newValue ->
                    when (key) {
                        STATUS_BAR_DOUBLE_TAP_ACTION ->
                            doubleTapActionEnabled = TunerService.parseIntegerSwitch(newValue, true)
                        STATUS_BAR_TRIPLE_TAP_ACTION ->
                            tripleTapActionEnabled =
                                TunerService.parseIntegerSwitch(newValue, false)
                    }
                },
                STATUS_BAR_DOUBLE_TAP_ACTION,
                STATUS_BAR_TRIPLE_TAP_ACTION)

        quickQsOffsetHeight = context.resources.getDimensionPixelSize(
                com.android.internal.R.dimen.quick_qs_offset_height)
    }

    override fun onDown(e: MotionEvent): Boolean {
        if (claimThirdTap(e)) {
            // Do not let this tap start another double tap.
            tapStartedOnStatusBar = false
            return false
        }
        tapStartedOnStatusBar = isOnStatusBar(e)
        return false
    }

    override fun onSingleTapUp(e: MotionEvent): Boolean {
        tapStartedOnStatusBar = tapStartedOnStatusBar && isOnStatusBar(e)
        performTripleTap(e)
        return false
    }

    override fun onDoubleTap(e: MotionEvent): Boolean {
        // GestureDetector reports this before onDown for the second tap.
        doubleTapStartedOnStatusBar = tapStartedOnStatusBar && isOnStatusBar(e)
        return false
    }

    override fun onDoubleTapEvent(e: MotionEvent): Boolean {
        doubleTapStartedOnStatusBar =
            doubleTapStartedOnStatusBar && isOnStatusBar(e)
        if (e.actionMasked == MotionEvent.ACTION_CANCEL) {
            doubleTapStartedOnStatusBar = false
            tapStartedOnStatusBar = false
            return false
        }
        if (e.actionMasked != MotionEvent.ACTION_UP) {
            return false
        }

        val isDoubleTap = doubleTapStartedOnStatusBar && tapStartedOnStatusBar &&
            !falsingManager.isFalseDoubleTap
        doubleTapStartedOnStatusBar = false
        // The status bar and the shade window both report the same tap.
        if (!isDoubleTap || e.downTime == doubleTapDownTime) {
            return isDoubleTap
        }
        doubleTapDownTime = e.downTime
        if (tripleTapActionEnabled) {
            tripleTapArmed = true
            lastTapUpTime = e.eventTime
            lastTapDisplayId = e.displayId
            lastTapX = e.x
            lastTapY = e.y
            if (doubleTapActionEnabled) {
                // Leave time for a third tap before performing the action.
                mainHandler.removeCallbacks(deferredDoubleTap)
                mainHandler.postDelayed(deferredDoubleTap, TRIPLE_TAP_TIMEOUT_MS)
            }
        } else {
            reportTaps(e.displayId, tapCount = 2)
        }
        return true
    }

    /** Claims [e] as the touch that follows a detected double tap, dropping the double tap. */
    private fun claimThirdTap(e: MotionEvent): Boolean {
        // The status bar and the shade window both report the same tap.
        if (e.downTime == tripleTapDownTime) return true
        if (!tripleTapArmed) return false
        tripleTapArmed = false
        val slop = ViewConfiguration.get(context).scaledDoubleTapSlop
        if (e.eventTime - lastTapUpTime > TRIPLE_TAP_TIMEOUT_MS ||
                abs(e.x - lastTapX) > slop || abs(e.y - lastTapY) > slop ||
                !tripleTapActionEnabled || !isOnStatusBar(e)) {
            return false
        }
        tripleTapDownTime = e.downTime
        tripleTapPending = true
        tripleTapDownX = e.rawX
        tripleTapDownY = e.rawY
        mainHandler.removeCallbacks(deferredDoubleTap)
        return true
    }

    /** GestureDetector reports no single tap up for a drag or a cancelled touch. */
    private fun performTripleTap(e: MotionEvent) {
        if (!tripleTapPending || e.downTime != tripleTapDownTime) return
        tripleTapPending = false
        // GestureDetector checks the tap slop on moves only, not on the up.
        val dx = e.rawX - tripleTapDownX
        val dy = e.rawY - tripleTapDownY
        val slop = ViewConfiguration.get(context).scaledTouchSlop
        if (dx * dx + dy * dy > slop * slop) return
        if (tripleTapActionEnabled && isOnStatusBar(e)) {
            reportTaps(e.displayId, tapCount = 3)
        }
    }

    private fun reportTaps(displayId: Int, tapCount: Int) {
        try {
            statusBarService.onStatusBarMultiTap(displayId, tapCount)
        } catch (ex: RemoteException) {
            Log.w(TAG, "Could not perform the status bar tap action", ex)
        }
    }

    private fun isOnStatusBar(e: MotionEvent): Boolean =
        (doubleTapActionEnabled || tripleTapActionEnabled) && isStatusBarOnly() &&
            e.y < quickQsOffsetHeight

    /** Taps on the lock screen, the shade and the quick settings belong to their own UI. */
    private fun isStatusBarOnly(): Boolean {
        val shade = shadeInteractor.get()
        return statusBarStateController.state == StatusBarState.SHADE &&
            !statusBarStateController.isDozing &&
            shade.shadeExpansion <= 0f && shade.qsExpansion <= 0f
    }

    private companion object {
        const val TAG = "QQSGestureListener"
        const val TRIPLE_TAP_TIMEOUT_MS = 200L
        const val STATUS_BAR_DOUBLE_TAP_ACTION =
            "system:" + Settings.System.STATUS_BAR_DOUBLE_TAP_ACTION
        const val STATUS_BAR_TRIPLE_TAP_ACTION =
            "system:" + Settings.System.STATUS_BAR_TRIPLE_TAP_ACTION
    }
}
