/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.pipeline.wifi.ui.compose

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.style.SystemStyle
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class WifiShapeTest : SysuiTestCase() {
    @Test
    fun stock_hasNoShape() {
        assertThat(WifiShape.of(SystemStyle.STOCK)).isNull()
        for (style in SystemStyle.entries - SystemStyle.STOCK) {
            assertThat(WifiShape.of(style)).isNotNull()
        }
    }

    @Test
    fun litParts_goFromNoneToAll() {
        for (shape in WifiShape.entries) {
            assertThat(shape.litParts(0)).isEqualTo(0)
            assertThat(shape.litParts(4)).isEqualTo(shape.parts.size)
            assertThat((0..4).map { shape.litParts(it) }).isInOrder()
        }
    }

    @Test
    fun litParts_hyperOs_hasOneLevelLess() {
        assertThat((0..4).map { WifiShape.HYPER_OS.litParts(it) })
            .containsExactly(0, 1, 2, 2, 3)
            .inOrder()
    }
}
