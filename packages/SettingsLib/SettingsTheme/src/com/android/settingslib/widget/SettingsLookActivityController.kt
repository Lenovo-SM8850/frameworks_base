/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.settingslib.widget

import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.LifecycleOwner
import com.android.settingslib.look.SettingsLookController
import com.android.settingslib.widget.theme.R

/** Gives an activity with lists of preferences the look that the user chose, and its dialogs. */
class SettingsLookActivityController(private val fragmentActivity: FragmentActivity) :
    SettingsLookController(fragmentActivity, R.style.ThemeOverlay_SettingsLook_Widgets) {

    override fun onCreate(owner: LifecycleOwner) {
        if (SettingsLookDialogs.areAtBottom(fragmentActivity)) {
            fragmentActivity.supportFragmentManager.registerFragmentLifecycleCallbacks(
                SettingsLookDialogs, true /* recursive */)
        }
    }
}
