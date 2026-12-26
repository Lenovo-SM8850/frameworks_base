// SPDX-License-Identifier: Apache-2.0

package com.android.systemui.qs.panels.shared.model

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class AxQsGridPositionTest : SysuiTestCase() {

    @Test
    fun parse_takesAPlaceOfTheGrid() {
        assertThat(AxQsGridPosition.parse("0:0")).isEqualTo(AxQsGridPosition(0, 0))
        assertThat(AxQsGridPosition.parse("15:99")).isEqualTo(AxQsGridPosition(15, 99))
    }

    @Test
    fun parse_dropsAPlaceOutsideTheGrid() {
        listOf("16:0", "0:100", "0:100000000", "-1:0", "0:-1", "1", "a:b").forEach {
            assertThat(AxQsGridPosition.parse(it)).isNull()
        }
    }
}
