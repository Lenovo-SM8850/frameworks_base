/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.navigationbar.gestural

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.ActivityTaskManager
import android.app.WindowConfiguration
import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.os.Handler
import android.os.UserHandle
import android.util.Log
import android.view.Display
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import com.android.systemui.animation.ActivityTransitionAnimator
import com.android.systemui.animation.DelegateActivityTransitionController
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.shared.system.ActivityManagerWrapper
import com.android.systemui.statusbar.phone.createActivityOptions
import java.util.concurrent.Executor
import javax.inject.Inject

/**
 * The last three apps beside the finger, when it stays in place during a back gesture. Moving it up
 * or down chooses one, lifting it opens that app out of its icon. Back at the edge it cancels.
 *
 * [EdgeBackGestureHandler] calls this from the thread of the back gesture, the window lives on the
 * main thread.
 */
@SysUISingleton
class BackAppSwitcher
@Inject
constructor(
    @Application private val context: Context,
    @Main private val mainHandler: Handler,
    @Background private val bgExecutor: Executor,
    private val transitionAnimator: ActivityTransitionAnimator,
) {
    class App(val taskId: Int, val label: String, val icon: Drawable, val preview: Bitmap?)

    @Volatile private var style = STYLE_OFF
    @Volatile private var apps: List<App> = emptyList()
    @Volatile private var loadId = 0
    @Volatile private var loading = false

    // Main thread only
    private var window: BackAppSwitcherView? = null

    fun setStyle(value: Int) {
        style = if (value in STYLE_CARDS..STYLE_PREVIEWS) value else STYLE_OFF
        if (style == STYLE_OFF) forget()
    }

    fun isEnabled() = style != STYLE_OFF

    fun isLoading() = loading

    /** Loads the apps, so that they are there when the window opens. */
    fun prepare() {
        val id = ++loadId
        val withPreviews = style == STYLE_PREVIEWS
        apps = emptyList()
        loading = true
        bgExecutor.execute {
            val loaded =
                try {
                    loadApps(withPreviews)
                } catch (e: Exception) {
                    Log.w(TAG, "Could not load the recent apps", e)
                    emptyList()
                }
            if (id == loadId) {
                apps = loaded
                loading = false
            }
        }
    }

    /** Drops icons and previews of a gesture that did not open the window. */
    fun forget() {
        loadId++
        loading = false
        apps = emptyList()
    }

    /** Returns false when there is no app to go to, the back gesture then goes on. */
    fun show(fromLeft: Boolean, x: Float, y: Float): Boolean {
        val shown = apps
        val shownStyle = style
        if (shown.isEmpty() || shownStyle == STYLE_OFF) return false
        forget()
        mainHandler.post { open(shown, shownStyle, fromLeft, x, y) }
        return true
    }

    fun onTouch(action: Int, x: Float, y: Float) {
        mainHandler.post {
            val view = window ?: return@post
            when (action) {
                MotionEvent.ACTION_MOVE -> view.moveTo(x, y)
                MotionEvent.ACTION_UP -> {
                    view.moveTo(x, y)
                    if (view.isCancelled) view.close() else launch(view)
                }
                MotionEvent.ACTION_CANCEL -> view.close()
            }
        }
    }

    private fun loadApps(withPreviews: Boolean): List<App> {
        val activityManager = ActivityManagerWrapper.getInstance()
        val current = activityManager.getRunningTask()?.taskId
        val userId = activityManager.currentUserId
        return ActivityTaskManager.getInstance()
            .getRecentTasks(MAX_TASKS, ActivityManager.RECENT_IGNORE_UNAVAILABLE, userId)
            .asSequence()
            .filter {
                it.taskId != current &&
                    it.activityType == WindowConfiguration.ACTIVITY_TYPE_STANDARD &&
                    (it.displayId == Display.DEFAULT_DISPLAY ||
                        it.displayId == Display.INVALID_DISPLAY)
            }
            .mapNotNull { loadApp(it, withPreviews) }
            .take(MAX_APPS)
            .toList()
    }

    private fun loadApp(task: ActivityManager.RecentTaskInfo, withPreview: Boolean): App? {
        val component = task.realActivity ?: task.baseIntent.component ?: return null
        val user = UserHandle.of(task.userId)
        val packageManager = context.createContextAsUser(user, 0).packageManager
        return try {
            val app = packageManager.getActivityInfo(component, 0).applicationInfo
            App(
                task.taskId,
                app.loadLabel(packageManager).toString(),
                packageManager.getUserBadgedIcon(app.loadIcon(packageManager), user),
                if (withPreview) {
                    ActivityManagerWrapper.getInstance().getTaskThumbnail(task.taskId, true).thumbnail
                } else {
                    null
                },
            )
        } catch (e: Exception) {
            Log.w(TAG, "Skipping $component", e)
            null
        }
    }

    private fun open(apps: List<App>, style: Int, fromLeft: Boolean, x: Float, y: Float) {
        window?.let { remove(it) }
        val windowContext =
            context.createWindowContext(
                context
                    .getSystemService(DisplayManager::class.java)!!
                    .getDisplay(Display.DEFAULT_DISPLAY),
                WindowManager.LayoutParams.TYPE_NAVIGATION_BAR_PANEL,
                null,
            )
        val windowManager = windowContext.getSystemService(WindowManager::class.java)!!
        val view =
            BackAppSwitcherView(
                windowContext,
                apps,
                style,
                fromLeft,
                x,
                y,
                canBlur = windowManager.isCrossWindowBlurEnabled,
                onClosed = ::remove,
            )
        try {
            windowManager.addView(view, layoutParams())
        } catch (e: RuntimeException) {
            Log.e(TAG, "Could not add the window", e)
            return
        }
        window = view
        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }

    private fun remove(view: BackAppSwitcherView) {
        if (window === view) window = null
        if (view.isAttachedToWindow) {
            view.context.getSystemService(WindowManager::class.java)!!.removeViewImmediate(view)
        }
    }

    private fun launch(view: BackAppSwitcherView) {
        val taskId = view.chosenApp.taskId
        val source = view.launch()
        // The window must not stay when the system never starts the animation
        mainHandler.postDelayed({ remove(view) }, LAUNCH_TIMEOUT_MS)
        try {
            val controller =
                ActivityTransitionAnimator.Controller.fromView(source)?.let {
                    LaunchController(it, view)
                }
            transitionAnimator.startIntentWithAnimation(controller) { adapter ->
                start(taskId, createActivityOptions(Display.DEFAULT_DISPLAY, adapter))
            }
        } catch (e: Exception) {
            Log.e(TAG, "Could not open task $taskId", e)
            view.close()
        }
    }

    @SuppressLint("MissingPermission")
    private fun start(taskId: Int, options: Bundle) =
        ActivityTaskManager.getService().startActivityFromRecents(taskId, options)

    /** Removes the window when the app has grown out of the icon. */
    private inner class LaunchController(
        controller: ActivityTransitionAnimator.Controller,
        private val view: BackAppSwitcherView,
    ) : DelegateActivityTransitionController(controller) {
        override fun onIntentStarted(willAnimate: Boolean) {
            delegate.onIntentStarted(willAnimate)
            if (!willAnimate) view.close()
        }

        override fun onTransitionAnimationEnd(isExpandingFullyAbove: Boolean) {
            delegate.onTransitionAnimationEnd(isExpandingFullyAbove)
            // Let the animator take its views out of the window first
            view.visibility = View.INVISIBLE
            mainHandler.post { remove(view) }
        }

        override fun onTransitionAnimationCancelled(newKeyguardOccludedState: Boolean?) {
            delegate.onTransitionAnimationCancelled(newKeyguardOccludedState)
            view.close()
        }
    }

    private fun layoutParams() =
        WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_NAVIGATION_BAR_PANEL,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                    WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT,
            )
            .apply {
                title = TAG
                windowAnimations = 0
                fitInsetsTypes = 0
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                privateFlags =
                    privateFlags or
                        WindowManager.LayoutParams.PRIVATE_FLAG_EXCLUDE_FROM_SCREEN_MAGNIFICATION
                setTrustedOverlay()
            }

    companion object {
        private const val TAG = "BackAppSwitcher"

        // Values of Settings.System.BACK_GESTURE_APP_SWITCHER
        const val STYLE_OFF = 0
        const val STYLE_CARDS = 1
        const val STYLE_CAPSULE = 2
        const val STYLE_FAN = 3
        const val STYLE_PREVIEWS = 4

        const val MAX_APPS = 3
        private const val MAX_TASKS = 12
        private const val LAUNCH_TIMEOUT_MS = 2500L
    }
}
