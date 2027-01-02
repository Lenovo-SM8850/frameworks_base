/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.volume.dialog.sliders.ui

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class HyperOsVolumeSliderTest : SysuiTestCase() {
    @Test
    fun columnIsOnlyPulledPastItsEnds() {
        assertThat(hyperOsVolumePull(0f)).isEqualTo(0f)
        assertThat(hyperOsVolumePull(.5f)).isEqualTo(0f)
        assertThat(hyperOsVolumePull(1f)).isEqualTo(0f)
        assertThat(hyperOsVolumePull(1.5f)).isGreaterThan(0f)
        assertThat(hyperOsVolumePull(1.5f)).isLessThan(.5f)
        assertThat(hyperOsVolumePull(-.5f)).isWithin(1e-5f).of(-hyperOsVolumePull(1.5f))
    }
}
