/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.settingslib.spa.framework.theme

import android.content.Context
import android.view.ContextThemeWrapper
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.settingslib.look.R as LookR
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SettingsLookStyleTest {

    private val stock =
        ContextThemeWrapper(
            ApplicationProvider.getApplicationContext<Context>(),
            com.android.settingslib.spa.R.style.Theme_SpaLib,
        )

    @Test
    fun of_stockTheme_hasNoStyle() {
        assertThat(SettingsLookStyle.of(stock)).isNull()
    }

    @Test
    fun of_look_hasItsSizes() {
        stock.theme.applyStyle(LookR.style.ThemeOverlay_SettingsLook_HyperOs, true)

        val style = SettingsLookStyle.of(stock)!!

        assertThat(style.rowMinHeight.value).isWithin(0.5f).of(56.dp.value)
        assertThat(style.switchWidth.value).isWithin(0.5f).of(49.dp.value)
    }
}
