/*
 * Copyright (C) 2024 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.systemui.shade.domain.interactor

import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.provider.Settings
import androidx.compose.ui.Alignment
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.Flags.FLAG_DUAL_SHADE
import com.android.systemui.SysuiTestCase
import com.android.systemui.common.ui.data.repository.fakeConfigurationRepository
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.useUnconfinedTestDispatcher
import com.android.systemui.res.R
import com.android.systemui.shade.shared.model.ShadeMode
import com.android.systemui.shared.settings.data.repository.secureSettingsRepository
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
@EnableSceneContainer
class ShadeModeInteractorImplTest : SysuiTestCase() {

    private val kosmos = testKosmos().useUnconfinedTestDispatcher()
    private val Kosmos.underTest by Kosmos.Fixture { shadeModeInteractor }

    @Test
    @DisableFlags(FLAG_DUAL_SHADE)
    fun legacyShadeMode_narrowScreen_singleShade() = kosmos.runTest {
        enableSingleShade(wideLayout = false)

        assertThat(underTest.shadeMode).isEqualTo(ShadeMode.Single)
    }

    @Test
    @DisableFlags(FLAG_DUAL_SHADE)
    fun legacyShadeMode_narrowLargeScreen_singleShade() = kosmos.runTest {
        // This simulates the case of a tablet or certain unfolded foldables in portrait mode.
        enableSingleShade(wideLayout = false)

        assertThat(underTest.shadeMode).isEqualTo(ShadeMode.Single)
    }

    @Test
    @DisableFlags(FLAG_DUAL_SHADE)
    fun legacyShadeMode_wideScreen_singleShade() = kosmos.runTest {
        enableSingleShade(wideLayout = true)

        assertThat(underTest.shadeMode).isEqualTo(ShadeMode.Single)
    }

    @Test
    @DisableFlags(FLAG_DUAL_SHADE)
    fun legacyShadeMode_wideScreen_splitShade() = kosmos.runTest {
        enableSplitShade()

        assertThat(underTest.shadeMode).isEqualTo(ShadeMode.Split)
    }

    @Test
    @DisableFlags(FLAG_DUAL_SHADE)
    fun legacyIsFullWidthShade_singleShadeWide_true() = kosmos.runTest {
        enableSingleShade(wideLayout = true)

        assertThat(underTest.isFullWidthShade).isTrue()
    }

    @Test
    @DisableFlags(FLAG_DUAL_SHADE)
    fun legacyIsFullWidthShade_singleShadeNarrow_true() = kosmos.runTest {
        enableSingleShade(wideLayout = false)

        assertThat(underTest.isFullWidthShade).isTrue()
    }

    @Test
    @DisableFlags(FLAG_DUAL_SHADE)
    fun legacyIsFullWidthShade_splitShade_false() = kosmos.runTest {
        enableSplitShade()

        assertThat(underTest.isFullWidthShade).isFalse()
    }

    @Test
    @EnableFlags(FLAG_DUAL_SHADE)
    fun defaultShadeMode_singleShadeOverridden_dualShade() = kosmos.runTest {
        overrideResource(R.bool.config_dualShadeEnabledByDefault, true)
        enableSingleShade()

        assertThat(underTest.shadeMode).isEqualTo(ShadeMode.Single)

        overrideResource(com.android.settingslib.R.bool.config_useDualShadeSetting, false)
        fakeConfigurationRepository.onConfigurationChange()

        assertThat(underTest.shadeMode).isEqualTo(ShadeMode.Dual)
    }

    @Test
    @EnableFlags(FLAG_DUAL_SHADE)
    fun shadeMode_dualShadeOffInSplitLayout_isSplit() = kosmos.runTest {
        enableSplitShade()

        assertThat(underTest.shadeMode).isEqualTo(ShadeMode.Split)
        assertThat(underTest.isFullWidthShade).isFalse()
    }

    @Test
    @EnableFlags(FLAG_DUAL_SHADE)
    fun shadeMode_dualShadeReplacedInSplitLayout_isSplit() = kosmos.runTest {
        overrideResource(R.bool.config_replaceDualShadeWithSplitShade, true)
        enableDualShade(wideLayout = true)

        assertThat(underTest.shadeMode).isEqualTo(ShadeMode.Split)
        assertThat(underTest.isFullWidthShade).isFalse()
    }

    @Test
    @EnableFlags(FLAG_DUAL_SHADE)
    fun shadeMode_dualShadeReplacedInNarrowLayout_isDual() = kosmos.runTest {
        overrideResource(R.bool.config_replaceDualShadeWithSplitShade, true)
        enableDualShade(wideLayout = false)

        assertThat(underTest.shadeMode).isEqualTo(ShadeMode.Dual)
    }

    @Test
    @EnableFlags(FLAG_DUAL_SHADE)
    fun usesBothHalves_settingOn_isDualOverBothHalves() = kosmos.runTest {
        overrideResource(R.bool.config_replaceDualShadeWithSplitShade, true)
        enableDualShade(wideLayout = true)
        setUsesBothHalves(true)

        // The setting is on by default.
        assertThat(underTest.shadeMode).isEqualTo(ShadeMode.Dual)
        assertThat(underTest.isFullWidthShade).isFalse()
        assertThat(underTest.isQuickSettingsOverBothHalves).isTrue()
    }

    @Test
    @EnableFlags(FLAG_DUAL_SHADE)
    fun usesBothHalves_settingTurnedOffAndOn_isDualInItsHalfAndOverBothAgain() = kosmos.runTest {
        overrideResource(R.bool.config_replaceDualShadeWithSplitShade, true)
        enableDualShade(wideLayout = true)
        setUsesBothHalves(true)

        setFullWidthLandscapeSetting(false)

        assertThat(underTest.shadeMode).isEqualTo(ShadeMode.Dual)
        assertThat(underTest.isFullWidthShade).isFalse()
        assertThat(underTest.isQuickSettingsOverBothHalves).isFalse()
        assertThat(underTest.isQuickSettingsInOneHalf).isTrue()

        setFullWidthLandscapeSetting(true)

        assertThat(underTest.shadeMode).isEqualTo(ShadeMode.Dual)
        assertThat(underTest.isQuickSettingsOverBothHalves).isTrue()
        assertThat(underTest.isQuickSettingsInOneHalf).isFalse()
    }

    @Test
    @EnableFlags(FLAG_DUAL_SHADE)
    fun usesBothHalves_dualShadeOff_isSplitWithEitherSetting() = kosmos.runTest {
        enableSplitShade()
        setUsesBothHalves(true)

        assertThat(underTest.shadeMode).isEqualTo(ShadeMode.Split)
        assertThat(underTest.isQuickSettingsOverBothHalves).isFalse()

        setFullWidthLandscapeSetting(false)

        assertThat(underTest.shadeMode).isEqualTo(ShadeMode.Split)
        assertThat(underTest.isQuickSettingsOverBothHalves).isFalse()
    }

    @Test
    @EnableFlags(FLAG_DUAL_SHADE)
    fun narrowLandscape_isSplitWithEitherSetting() = kosmos.runTest {
        // A phone in landscape has the split layout from any width on, but not the wide one.
        overrideResource(R.bool.config_replaceDualShadeWithSplitShade, true)
        enableDualShade(wideLayout = false)
        overrideResource(R.bool.config_use_split_notification_shade, true)
        setUsesBothHalves(false)

        assertThat(underTest.shadeMode).isEqualTo(ShadeMode.Split)
        assertThat(underTest.isQuickSettingsOverBothHalves).isFalse()

        setFullWidthLandscapeSetting(false)

        assertThat(underTest.shadeMode).isEqualTo(ShadeMode.Split)
        assertThat(underTest.isQuickSettingsOverBothHalves).isFalse()
    }

    @Test
    @EnableFlags(FLAG_DUAL_SHADE)
    fun portrait_isFullWidthDualWithEitherSetting() = kosmos.runTest {
        enableDualShade(wideLayout = false)

        assertThat(underTest.shadeMode).isEqualTo(ShadeMode.Dual)
        assertThat(underTest.isFullWidthShade).isTrue()
        assertThat(underTest.isQuickSettingsOverBothHalves).isFalse()

        setFullWidthLandscapeSetting(false)

        assertThat(underTest.shadeMode).isEqualTo(ShadeMode.Dual)
        assertThat(underTest.isFullWidthShade).isTrue()
        assertThat(underTest.isQuickSettingsOverBothHalves).isFalse()
    }

    @Test
    @EnableFlags(FLAG_DUAL_SHADE)
    fun largeScreen_isDualInItsHalfWithEitherSetting() = kosmos.runTest {
        overrideResource(R.bool.config_replaceDualShadeWithSplitShade, false)
        enableDualShade(wideLayout = true)

        assertThat(underTest.shadeMode).isEqualTo(ShadeMode.Dual)
        assertThat(underTest.isQuickSettingsOverBothHalves).isFalse()

        setFullWidthLandscapeSetting(false)

        assertThat(underTest.shadeMode).isEqualTo(ShadeMode.Dual)
        assertThat(underTest.isQuickSettingsOverBothHalves).isFalse()
    }

    @Test
    @EnableFlags(FLAG_DUAL_SHADE)
    fun swapSidesSetting_movesNotificationsToTheEnd() = kosmos.runTest {
        overrideResource(R.bool.config_notificationShadeOnTopEnd, false)
        overrideResource(R.bool.config_dualShadeSidesSwapped, false)
        enableDualShade(wideLayout = true)

        assertThat(underTest.areDualShadeSidesSwapped).isFalse()
        assertThat(underTest.notificationStackHorizontalAlignment).isEqualTo(Alignment.Start)

        secureSettingsRepository.setBoolean(Settings.Secure.DUAL_SHADE_SWAP_SIDES, true)

        assertThat(underTest.areDualShadeSidesSwapped).isTrue()
        assertThat(underTest.notificationStackHorizontalAlignment).isEqualTo(Alignment.End)
    }

    private fun Kosmos.setUsesBothHalves(usesBothHalves: Boolean) {
        overrideResource(R.bool.config_shadeUsesBothHalves, usesBothHalves)
        fakeConfigurationRepository.onConfigurationChange()
    }

    private suspend fun Kosmos.setFullWidthLandscapeSetting(isEnabled: Boolean) {
        secureSettingsRepository.setBoolean(
            Settings.Secure.DUAL_SHADE_FULL_WIDTH_LANDSCAPE,
            isEnabled,
        )
    }

    @Test
    @EnableFlags(FLAG_DUAL_SHADE)
    fun shadeMode_wideScreenDefault_isDual() = kosmos.runTest {
        enableDualShade(wideLayout = true)

        assertThat(underTest.shadeMode).isEqualTo(ShadeMode.Dual)
    }

    @Test
    @EnableFlags(FLAG_DUAL_SHADE)
    fun shadeMode_narrowScreenDefault_isDual() = kosmos.runTest {
        enableDualShade(wideLayout = false)

        assertThat(underTest.shadeMode).isEqualTo(ShadeMode.Dual)
    }

    @Test
    @EnableFlags(FLAG_DUAL_SHADE)
    fun isFullWidthShade_singleShadeNarrow_true() = kosmos.runTest {
        enableSingleShade(wideLayout = false)

        assertThat(underTest.isFullWidthShade).isTrue()
    }

    @Test
    @EnableFlags(FLAG_DUAL_SHADE)
    fun isFullWidthShade_singleShadeWide_true() = kosmos.runTest {
        enableSingleShade(wideLayout = true)

        assertThat(underTest.isFullWidthShade).isTrue()
    }

    @Test
    @EnableFlags(FLAG_DUAL_SHADE)
    fun isFullWidthShade_dualShadeNarrow_true() = kosmos.runTest {
        enableDualShade(wideLayout = false)

        assertThat(underTest.isFullWidthShade).isTrue()
    }

    @Test
    @EnableFlags(FLAG_DUAL_SHADE)
    fun isFullWidthShade_dualShadeWide_false() = kosmos.runTest {
        enableDualShade(wideLayout = true)

        assertThat(underTest.isFullWidthShade).isFalse()
    }
}
