/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.toast

import android.graphics.drawable.GradientDrawable
import android.provider.Settings
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.res.R
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class ToastLookTest : SysuiTestCase() {
    @Before
    fun setUp() {
        for (key in listOf(TOAST, SYSTEM)) {
            Settings.Secure.putString(mContext.contentResolver, key, null)
        }
    }

    private fun put(key: String, value: Int) =
        Settings.Secure.putInt(mContext.contentResolver, key, value)

    @Test
    fun unset_isTheStockToast() {
        assertThat(ToastLook.of(mContext)).isNull()
    }

    @Test
    fun followsTheSystemStyle_untilItIsSet() {
        put(SYSTEM, 7)
        assertThat(ToastLook.of(mContext)).isEqualTo(ToastLook.ONE_UI)
        put(TOAST, 2)
        assertThat(ToastLook.of(mContext)).isEqualTo(ToastLook.COLOR_OS)
        put(TOAST, 0)
        assertThat(ToastLook.of(mContext)).isNull()
    }

    @Test
    fun offset_isOnlyForToastsAtTheBottom() {
        val look = ToastLook.HYPER_OS
        val bottom = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        val top = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        assertThat(look.yOffset(mContext, false, bottom, 3)).isGreaterThan(3)
        assertThat(look.yOffset(mContext, true, bottom, 3)).isEqualTo(3)
        assertThat(look.yOffset(mContext, false, top, 3)).isEqualTo(3)
    }

    @Test
    fun apply_setsShape() {
        val toast = LayoutInflater.from(mContext).inflate(R.layout.text_toast, null)
        val icon = toast.requireViewById<ImageView>(R.id.icon)
        icon.visibility = View.GONE
        ToastLook.HYPER_OS.apply(toast, toast.requireViewById<TextView>(R.id.text), icon)
        val density = mContext.resources.displayMetrics.density
        assertThat((toast.background as GradientDrawable).cornerRadius).isEqualTo(16 * density)
        assertThat(toast.paddingLeft).isEqualTo(toast.paddingRight)
    }

    private companion object {
        const val TOAST = "toast_style"
        const val SYSTEM = "system_style"
    }
}
