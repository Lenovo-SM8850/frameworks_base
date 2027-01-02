/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.settingslib.look

import android.content.res.Resources
import androidx.activity.ComponentActivity
import androidx.annotation.StyleRes
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner

/**
 * Gives [activity] the look that the user chose. The setting is read once when the page is made,
 * and again when the user comes back to it. [widgets] is an overlay that all looks share.
 */
open class SettingsLookController
@JvmOverloads
constructor(
    protected val activity: ComponentActivity,
    @StyleRes private val widgets: Int = 0,
) : DefaultLifecycleObserver {

    private var choice: SettingsLookChoice? = null
    private var wasPaused = false

    init {
        activity.lifecycle.addObserver(this)
    }

    /** Puts the look on [theme]. To be called after each style that the activity sets itself. */
    fun applyTo(theme: Resources.Theme) {
        val choice = choice ?: SettingsLookChoice.read(activity).also { choice = it }
        choice.applyTo(theme, widgets)
    }

    override fun onResume(owner: LifecycleOwner) {
        shown += this
        if (wasPaused) refresh()
    }

    override fun onPause(owner: LifecycleOwner) {
        wasPaused = true
        shown -= this
    }

    override fun onDestroy(owner: LifecycleOwner) {
        shown -= this
    }

    private fun refresh() {
        val old = choice ?: return
        if (SettingsLookChoice.read(activity) != old) activity.recreate()
    }

    companion object {
        private val shown = mutableSetOf<SettingsLookController>()

        /** Draws the pages on the screen anew if the setting changed, in both panes. */
        @JvmStatic
        fun refreshAll() = shown.toList().forEach { it.refresh() }
    }
}
