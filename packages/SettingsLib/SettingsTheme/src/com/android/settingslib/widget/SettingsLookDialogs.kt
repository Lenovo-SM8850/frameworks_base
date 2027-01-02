/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.settingslib.widget

import android.content.Context
import android.util.TypedValue
import android.view.Gravity
import android.view.Window
import android.view.WindowManager
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import com.android.settingslib.look.R as LookR

/**
 * Moves the dialogs of a page to the bottom in a look that has them there. The theme gives them
 * their corner and the space to the edge, but it cannot place a window.
 */
internal object SettingsLookDialogs : FragmentManager.FragmentLifecycleCallbacks() {
    // From here on the other systems have their dialogs in the middle too.
    private const val TABLET_WIDTH_DP = 600
    private const val MAX_WIDTH_DP = 400

    /** Whether the theme of [context] has its dialogs at the bottom. */
    fun areAtBottom(context: Context): Boolean {
        val value = TypedValue()
        return context.theme.resolveAttribute(LookR.attr.settingsLookDialogAtBottom, value, true) &&
            value.data != 0 &&
            context.resources.configuration.smallestScreenWidthDp < TABLET_WIDTH_DP
    }

    override fun onFragmentStarted(manager: FragmentManager, fragment: Fragment) {
        val dialog = (fragment as? DialogFragment)?.dialog ?: return
        // Others, such as a sheet or a page without a frame, have a place of their own.
        if (dialog !is AlertDialog && dialog !is android.app.AlertDialog) return
        dialog.window?.let(::moveToBottom)
    }

    private fun moveToBottom(window: Window) {
        if (window.attributes.width == WindowManager.LayoutParams.MATCH_PARENT) return
        val metrics = window.context.resources.displayMetrics
        val width = minOf(metrics.widthPixels, (MAX_WIDTH_DP * metrics.density).toInt())
        window.setLayout(width, WindowManager.LayoutParams.WRAP_CONTENT)
        window.setGravity(Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
    }
}
