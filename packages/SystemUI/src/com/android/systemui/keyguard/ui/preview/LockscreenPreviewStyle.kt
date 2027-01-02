/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.keyguard.ui.preview

import android.os.Bundle
import android.provider.Settings

/**
 * Settings of the lock screen that only count for one preview, by the name of the setting. What is
 * not here is shown as it is stored. Nothing of it is ever written.
 */
class LockscreenPreviewStyle(private val values: Map<String, String>) {

    operator fun contains(key: String) = key in values

    fun valueOr(key: String, stored: String?): String? = values[key] ?: stored

    fun intValue(key: String): Int? = values[key]?.trim()?.toIntOrNull()

    /** The clock style, or null if the stored one is shown. */
    val clockStyle: Int?
        get() = intValue(Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_STYLE)

    companion object {
        /** A bundle of strings in the request for a preview, or in a [MESSAGE_ID_STYLE]. */
        const val KEY_STYLE = "synkaeon_lockscreen_style"

        /** Shows other values in a preview that is already there. */
        const val MESSAGE_ID_STYLE = 5102

        val STORED = LockscreenPreviewStyle(emptyMap())

        /** Null without the bundle, which is how the wallpaper picker asks. */
        fun from(request: Bundle?): LockscreenPreviewStyle? {
            val bundle = request?.getBundle(KEY_STYLE) ?: return null
            val values = HashMap<String, String>()
            for (key in bundle.keySet()) {
                bundle.getString(key)?.let { values[key] = it }
            }
            return LockscreenPreviewStyle(values)
        }
    }
}
