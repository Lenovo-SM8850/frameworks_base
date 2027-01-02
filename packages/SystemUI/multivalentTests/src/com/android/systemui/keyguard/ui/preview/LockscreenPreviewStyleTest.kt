/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.keyguard.ui.preview

import android.os.Bundle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.keyguard.shared.model.ClockSizeSetting
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class LockscreenPreviewStyleTest : SysuiTestCase() {

    @Test
    fun requestOfThePicker_hasNone() {
        assertThat(LockscreenPreviewStyle.from(Bundle())).isNull()
        assertThat(LockscreenPreviewStyle.from(null)).isNull()
    }

    @Test
    fun values_coverTheStoredOnes() {
        val style = LockscreenPreviewStyle(mapOf("a" to "5"))
        assertThat(style.valueOr("a", "1")).isEqualTo("5")
        assertThat(style.valueOr("b", "1")).isEqualTo("1")
        assertThat(style.valueOr("b", null)).isNull()
    }

    @Test
    fun clockSize_isOnlyThereWithAValue() {
        assertThat(LockscreenPreviewStyle.STORED.clockSize).isNull()
        assertThat(LockscreenPreviewStyle(mapOf(CLOCK_SIZE to "0")).clockSize)
            .isEqualTo(ClockSizeSetting.SMALL)
        assertThat(LockscreenPreviewStyle(mapOf(CLOCK_SIZE to "1")).clockSize)
            .isEqualTo(ClockSizeSetting.DYNAMIC)
    }

    @Test
    fun clockSize_isSmallAboveWidgets() {
        val values = mapOf(CLOCK_SIZE to "1", "lockscreen_widgets_enabled" to "1")
        assertThat(LockscreenPreviewStyle(values).clockSize).isEqualTo(ClockSizeSetting.SMALL)
    }

    @Test
    fun valuesOfAnotherKind_areLeftOut() {
        val values =
            Bundle().apply {
                putString("lock_screen_custom_clock_style", "not a number")
                putInt("lockscreen_shortcut_style", 2)
            }
        val style =
            LockscreenPreviewStyle.from(
                Bundle().apply { putBundle(LockscreenPreviewStyle.KEY_STYLE, values) }
            )!!
        assertThat(style.clockStyle).isNull()
        assertThat("lockscreen_shortcut_style" in style).isFalse()
    }

    private companion object {
        const val CLOCK_SIZE = "lockscreen_use_double_line_clock"
    }
}
