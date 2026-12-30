/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.navigationbar.gestural

import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.RectF
import android.os.Handler
import android.os.RemoteException
import android.util.Log
import android.view.IRemoteAnimationFinishedCallback
import android.view.IRemoteAnimationRunner
import android.view.RemoteAnimationTarget
import android.view.SurfaceControl
import android.view.SyncRtSurfaceTransactionApplier
import android.view.SyncRtSurfaceTransactionApplier.SurfaceParams
import android.window.RemoteTransition
import com.android.systemui.animation.RemoteAnimationRunnerCompat
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Grows the window of the app out of the chosen tile of [BackAppSwitcherView]. The app is there from
 * the first frame, above the blur of the switcher, which stays until the app covers it.
 */
class BackAppLaunchAnimation(
    private val view: BackAppSwitcherView,
    private val mainHandler: Handler,
) {
    // All of this is only used on the main thread
    private var window: RemoteAnimationTarget? = null
    private var finishedCallback: IRemoteAnimationFinishedCallback? = null
    private var applier: SyncRtSurfaceTransactionApplier? = null
    private var ended = false

    private val matrix = Matrix()
    private val crop = Rect()

    val transition: RemoteTransition
        get() = RemoteTransition(RemoteAnimationRunnerCompat.wrap(runner), TAG)

    private val runner =
        object : IRemoteAnimationRunner.Stub() {
            override fun onAnimationStart(
                transit: Int,
                apps: Array<out RemoteAnimationTarget>?,
                wallpapers: Array<out RemoteAnimationTarget>?,
                nonApps: Array<out RemoteAnimationTarget>?,
                callback: IRemoteAnimationFinishedCallback?,
            ) {
                mainHandler.postAtFrontOfQueue { start(apps, callback) }
            }

            override fun onAnimationCancelled() {
                mainHandler.post { cancel() }
            }
        }

    /** The system may never start the animation, for example when the app is gone. */
    fun cancelIfNotStarted() {
        if (window == null) cancel()
    }

    private fun start(
        apps: Array<out RemoteAnimationTarget>?,
        callback: IRemoteAnimationFinishedCallback?,
    ) {
        finishedCallback = callback
        val target =
            apps
                ?.filter { it.mode == RemoteAnimationTarget.MODE_OPENING && it.leash.isValid }
                ?.maxByOrNull { it.screenSpaceBounds.width() * it.screenSpaceBounds.height() }
        val root = view.viewRootImpl
        if (ended || target == null || root == null || !root.surfaceControl.isValid) {
            finish()
            view.close()
            return
        }
        try {
            // Above the blur and the other apps, which are all in the window of the switcher
            SurfaceControl.Transaction().use {
                it.reparent(target.leash, root.surfaceControl)
                    .setLayer(target.leash, WINDOW_LAYER)
                    .setAlpha(target.leash, 0f)
                    .show(target.leash)
                    .apply()
            }
        } catch (e: RuntimeException) {
            Log.w(TAG, "The window of the app is gone", e)
            finish()
            view.close()
            return
        }
        window = target
        applier = SyncRtSurfaceTransactionApplier(view)
        view.grow(RectF(target.screenSpaceBounds), ::applyFrame, ::end)
    }

    /** [bounds] and [radius] are those on the screen. */
    private fun applyFrame(bounds: RectF, radius: Float, alpha: Float) {
        val target = window ?: return
        if (ended || view.viewRootImpl == null || !target.leash.isValid) return
        val screen = target.screenSpaceBounds
        // The full width of the app, from its top. Never leaves a gap at any side.
        val scale = max(bounds.width() / screen.width(), bounds.height() / screen.height())
        val left = bounds.centerX() - screen.width() * scale / 2
        matrix.setScale(scale, scale)
        matrix.postTranslate(left, bounds.top)
        val cropLeft = (bounds.left - left) / scale
        crop.set(
            cropLeft.roundToInt(),
            0,
            (cropLeft + bounds.width() / scale).roundToInt(),
            (bounds.height() / scale).roundToInt(),
        )
        applier?.scheduleApply(
            SurfaceParams.Builder(target.leash)
                .withMatrix(matrix)
                .withWindowCrop(crop)
                // The scale of the window applies to its corners, too
                .withCornerRadius(radius / scale)
                .withAlpha(alpha)
                .withLayer(WINDOW_LAYER)
                .withVisibility(true)
                .build()
        )
    }

    private fun end() {
        if (ended) return
        ended = true
        finish()
        // The system takes the app back first, it would flicker otherwise
        val leash = window?.leash
        mainHandler.postDelayed({ view.finishClosing() }, REMOVE_WINDOW_DELAY_MS)
        mainHandler.postDelayed({ release(leash) }, RELEASE_LEASH_DELAY_MS)
    }

    private fun cancel() {
        if (ended) return
        ended = true
        finish()
        val leash = window?.leash
        if (leash == null) view.close() else view.finishClosing()
        mainHandler.postDelayed({ release(leash) }, RELEASE_LEASH_DELAY_MS)
    }

    private fun finish() {
        val callback = finishedCallback ?: return
        finishedCallback = null
        try {
            callback.onAnimationFinished()
        } catch (e: RemoteException) {
            Log.w(TAG, "Could not finish the animation", e)
        }
    }

    private fun release(leash: SurfaceControl?) {
        if (leash == null || !leash.isValid) return
        try {
            SurfaceControl.Transaction().use { it.reparent(leash, null).apply() }
        } catch (e: RuntimeException) {
            Log.w(TAG, "The leash is released already", e)
        }
    }

    private companion object {
        const val TAG = "BackAppLaunch"
        const val WINDOW_LAYER = 1000
        const val REMOVE_WINDOW_DELAY_MS = 150L
        const val RELEASE_LEASH_DELAY_MS = 600L
    }
}
