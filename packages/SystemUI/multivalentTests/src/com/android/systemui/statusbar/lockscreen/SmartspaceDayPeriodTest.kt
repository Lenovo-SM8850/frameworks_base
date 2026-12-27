/*
 * SPDX-FileCopyrightText: Evolution X
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.lockscreen

import android.graphics.Typeface
import android.text.SpannableString
import android.text.Spanned
import android.text.style.StyleSpan
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.google.common.truth.Truth.assertThat
import java.util.Locale
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class SmartspaceDayPeriodTest : SysuiTestCase() {
    @Test
    fun korean_putsThePeriodFirst() {
        assertThat(SmartspaceDayPeriod.fix("04:00 오후- 05:30 오후", Locale.KOREA))
            .isEqualTo("오후 4:00 - 오후 5:30")
    }

    @Test
    fun korean_onePeriodForARange() {
        assertThat(SmartspaceDayPeriod.fix("4:00 - 5:30 오후", Locale.KOREA))
            .isEqualTo("오후 4:00 - 5:30")
    }

    @Test
    fun korean_keepsCorrectText() {
        assertThat(SmartspaceDayPeriod.fix("오후 4:00", Locale.KOREA)).isEqualTo("오후 4:00")
    }

    @Test
    fun korean_keepsWordsThatStartWithThePeriod() {
        assertThat(SmartspaceDayPeriod.fix("4:00 오후반 수업", Locale.KOREA))
            .isEqualTo("4:00 오후반 수업")
    }

    @Test
    fun english_isUnchanged() {
        assertThat(SmartspaceDayPeriod.fix("04:00 PM - 05:30 PM", Locale.US))
            .isEqualTo("04:00 PM - 05:30 PM")
    }

    @Test
    fun styledText_keepsItsStyle() {
        val style = StyleSpan(Typeface.BOLD)
        val text = SpannableString("04:00 PM").apply { setSpan(style, 0, length, 0) }

        val styled = SmartspaceDayPeriod.styleLike(text, "PM 4:00") as Spanned

        assertThat(styled.toString()).isEqualTo("PM 4:00")
        assertThat(styled.getSpanStart(style)).isEqualTo(0)
        assertThat(styled.getSpanEnd(style)).isEqualTo(styled.length)
    }

    @Test
    fun partlyStyledText_isLeftAlone() {
        val text = SpannableString("04:00 PM").apply { setSpan(StyleSpan(Typeface.BOLD), 0, 5, 0) }

        assertThat(SmartspaceDayPeriod.styleLike(text, "PM 4:00")).isNull()
    }
}
