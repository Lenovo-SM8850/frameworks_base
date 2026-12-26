// SPDX-License-Identifier: Apache-2.0

package com.android.systemui.qs.panels.ui.compose

import androidx.compose.ui.geometry.Rect
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class AxQsSliderIconSwitchTest : SysuiTestCase() {

    @Test
    fun smallIcon_growsAroundItsCenter() {
        assertThat(axQsIconTouchTarget(Rect(40f, 10f, 60f, 30f), 48f))
            .isEqualTo(Rect(26f, -4f, 74f, 44f))
    }

    @Test
    fun largeIcon_keepsItsSize() {
        assertThat(axQsIconTouchTarget(Rect(0f, 0f, 60f, 50f), 48f))
            .isEqualTo(Rect(0f, 0f, 60f, 50f))
    }
}
