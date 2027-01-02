/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.globalactions.style

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.Dialog
import android.content.Context
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.Window
import android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
import android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.android.app.animation.Interpolators
import com.android.systemui.globalactions.GlobalActionsDialogLite.Action
import com.android.systemui.res.R
import com.android.systemui.statusbar.BlurUtils
import com.android.systemui.style.SystemStyle

/**
 * The power menu in the look of a [SystemStyle], in place of the dialogs of [SystemStyle.STOCK].
 * What an action does and whether it may be shown is up to the [Host].
 */
class StyledPowerMenuDialog(
    context: Context,
    style: SystemStyle,
    content: PowerMenuContent<Action>,
    private val host: Host,
    private val blurUtils: BlurUtils,
    /** A text that has to be read before the menu is used, or null. */
    private val notice: CharSequence?,
) :
    Dialog(context, R.style.Theme_SystemUI_Dialog_GlobalActionsLite),
    LifecycleOwner,
    SavedStateRegistryOwner {

    interface Host {
        fun roleOf(action: Action): PowerMenuRole

        fun hasLongPress(action: Action): Boolean

        /** Whether to offer the ways to restart before it restarts. */
        fun asksHowToRestart(): Boolean

        /** Closes the menu and does [action]. */
        fun onAction(action: Action)

        /** Whether the settings of the power button can be opened now. */
        fun hasKeySettings(): Boolean

        /** Closes the menu and opens the settings of the power button. */
        fun onKeySettings()

        /** Closes the menu and does what a long press on [action] does. */
        fun onLongPress(action: Action)

        fun onUserInteraction()

        /** The menu is about to close because of a tap beside it. */
        fun onTapOutside()

        /** The menu is about to close because of the back gesture. */
        fun onBack()
    }

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateRegistryController = SavedStateRegistryController.create(this)
    private val look = PowerMenuLook.of(context, style)
    private val navigator =
        PowerMenuNavigator(content, host::roleOf, host::asksHowToRestart, host::onAction)

    /** Changes when the text, the icon or the state of an action did. */
    private var actionsVersion by mutableIntStateOf(0)

    /** From 0 for closed to 1 for open. */
    private var openness by mutableFloatStateOf(0f)
    private var opennessAnimator: ValueAnimator? = null
    private var isClosing = false
    private lateinit var backdrop: PowerMenuBackdrop

    override val lifecycle: Lifecycle
        get() = lifecycleRegistry

    override val savedStateRegistry
        get() = savedStateRegistryController.savedStateRegistry

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The title bar would take the top of the screen, even without a title.
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        window?.apply {
            setType(WindowManager.LayoutParams.TYPE_VOLUME_OVERLAY)
            // The pages name themselves, with a title the first one would be read twice.
            setTitle("")
            addFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM)
            // The backdrop dims, so that it can fade together with the blur.
            clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDecorFitsSystemWindows(false)
            attributes =
                attributes.apply {
                    fitInsetsTypes = 0
                    layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                }
            isNavigationBarContrastEnforced = false
            setLayout(MATCH_PARENT, MATCH_PARENT)
            insetsController?.setSystemBarsAppearance(
                0,
                APPEARANCE_LIGHT_STATUS_BARS or APPEARANCE_LIGHT_NAVIGATION_BARS,
            )
            // The blur of all dialogs would be a second one on top of the backdrop.
            decorView.setTagInternal(com.android.internal.R.id.ax_dialog_blur_owned, true)
        }

        backdrop = PowerMenuBackdrop(context, blurUtils, look.blurredDim, look.plainDim)
        val composeView =
            ComposeView(context).apply {
                setContent {
                    StyledPowerMenuScreen(
                        look = look,
                        navigator = navigator,
                        version = actionsVersion,
                        openness = { openness },
                        notice = notice,
                        hasLongPress = host::hasLongPress,
                        onLongPress = host::onLongPress,
                        onKeySettings =
                            if (look.hasKeySettings && host.hasKeySettings()) host::onKeySettings
                            else null,
                        onBack = ::goBack,
                        onTapOutside = {
                            host.onTapOutside()
                            close()
                        },
                        onClose = ::close,
                    )
                }
            }
        savedStateRegistryController.performRestore(null)
        setContentView(
            FrameLayout(context).apply {
                // Compose looks for them on the topmost view of the content.
                setViewTreeLifecycleOwner(this@StyledPowerMenuDialog)
                setViewTreeSavedStateRegistryOwner(this@StyledPowerMenuDialog)
                addView(backdrop, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
                addView(composeView, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            }
        )
        lifecycleRegistry.currentState = Lifecycle.State.CREATED
    }

    override fun onStart() {
        super.onStart()
        lifecycleRegistry.currentState = Lifecycle.State.RESUMED
        animateTo(1f, OPEN_MILLIS) {}
    }

    override fun onStop() {
        opennessAnimator?.cancel()
        opennessAnimator = null
        super.onStop()
    }

    /** Closes the menu with an animation, [dismiss] does it at once. */
    fun close() {
        if (!isShowing || isClosing) return
        isClosing = true
        animateTo(0f, CLOSE_MILLIS) { dismiss() }
    }

    override fun dismiss() {
        opennessAnimator?.cancel()
        opennessAnimator = null
        if (lifecycleRegistry.currentState != Lifecycle.State.INITIALIZED) {
            lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
        }
        super.dismiss()
    }

    /** Shows [content], after the user has changed the actions or what they may do. */
    fun setActions(content: PowerMenuContent<Action>) {
        navigator.replaceContent(content)
        actionsVersion++
    }

    /** Shows the new state of the actions, which are still the same. */
    fun updateActions() {
        actionsVersion++
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = goBack()

    private fun goBack() {
        if (navigator.back()) return
        host.onBack()
        close()
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        host.onUserInteraction()
        // A tap while the menu fades away must not do anything.
        return isClosing || super.dispatchTouchEvent(ev)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        host.onUserInteraction()
        return isClosing || super.dispatchKeyEvent(event)
    }

    private fun animateTo(target: Float, duration: Long, onEnd: () -> Unit) {
        opennessAnimator?.cancel()
        var isCancelled = false
        opennessAnimator =
            ValueAnimator.ofFloat(openness, target).apply {
                this.duration = duration
                interpolator = Interpolators.STANDARD_DECELERATE
                val from = openness
                addUpdateListener {
                    openness = from + (target - from) * it.animatedFraction
                    backdrop.setAmount(openness)
                }
                addListener(
                    object : AnimatorListenerAdapter() {
                        override fun onAnimationCancel(animation: Animator) {
                            isCancelled = true
                        }

                        override fun onAnimationEnd(animation: Animator) {
                            if (!isCancelled) onEnd()
                        }
                    }
                )
                start()
            }
    }

    private companion object {
        const val OPEN_MILLIS = 300L
        const val CLOSE_MILLIS = 200L
    }
}
