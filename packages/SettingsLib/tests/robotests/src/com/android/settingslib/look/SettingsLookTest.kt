/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.settingslib.look

import android.view.ContextThemeWrapper
import android.view.View
import android.widget.LinearLayout
import androidx.preference.Preference
import androidx.test.core.app.ApplicationProvider
import com.android.settingslib.widget.SettingsLookRows
import com.android.settingslib.widget.theme.R as ThemeR
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SettingsLookTest {

    private val settings = mutableMapOf<String, Int>()
    private val stock =
        ContextThemeWrapper(
            ApplicationProvider.getApplicationContext(),
            ThemeR.style.Theme_SettingsBase_Expressive,
        )
    private val oneUi =
        ContextThemeWrapper(stock, ThemeR.style.Theme_SettingsBase_Expressive).apply {
            theme.applyStyle(ThemeR.style.ThemeOverlay_SettingsLook_Widgets, true)
            theme.applyStyle(R.style.ThemeOverlay_SettingsLook_OneUi, true)
        }

    private fun read() = SettingsLookChoice.read { key, default -> settings[key] ?: default }

    @Test
    fun read_nothingSet_isStock() {
        assertThat(read()).isEqualTo(SettingsLookChoice(SettingsLook.STOCK, false))
    }

    @Test
    fun read_followsTheSystemStyle() {
        settings["system_style"] = 8
        assertThat(read().look).isEqualTo(SettingsLook.HYPER_OS)

        settings["settings_look"] = -1
        assertThat(read().look).isEqualTo(SettingsLook.HYPER_OS)
    }

    @Test
    fun read_ownLookWins() {
        settings["system_style"] = 8
        settings["settings_look"] = 0
        assertThat(read().look).isEqualTo(SettingsLook.STOCK)

        settings["settings_look"] = 2
        assertThat(read().look).isEqualTo(SettingsLook.COLOR_OS)
    }

    @Test
    fun read_unknownValue_isStock() {
        settings["settings_look"] = 5
        assertThat(read().look).isEqualTo(SettingsLook.STOCK)
    }

    @Test
    fun read_grayOnlyWithALook() {
        settings["settings_look_gray"] = 1
        assertThat(read().isGray).isFalse()

        settings["settings_look"] = 7
        assertThat(read().isGray).isTrue()
    }

    @Test
    fun of_isTheLookOfTheTheme() {
        assertThat(SettingsLook.of(stock)).isEqualTo(SettingsLook.STOCK)
        assertThat(SettingsLook.of(oneUi)).isEqualTo(SettingsLook.ONE_UI)
    }

    @Test
    fun backgroundFor_stockKeepsItsDrawables() {
        for (drawable in STOCK_BACKGROUNDS) {
            assertThat(SettingsLookRows.backgroundFor(stock, drawable)).isEqualTo(drawable)
        }
    }

    @Test
    fun backgroundFor_aLookHasOneForEach() {
        val looks = STOCK_BACKGROUNDS.map { SettingsLookRows.backgroundFor(oneUi, it) }

        assertThat(looks).containsNoDuplicates()
        assertThat(looks).containsNoneIn(STOCK_BACKGROUNDS)
        looks.forEach { assertThat(oneUi.getDrawable(it)).isNotNull() }
    }

    @Test
    fun backgroundFor_theLineStartsAtTheText() {
        val preference = Preference(oneUi).apply { isIconSpaceReserved = true }

        assertThat(
                SettingsLookRows.backgroundFor(
                    oneUi, ThemeR.drawable.settingslib_round_background_top, preference))
            .isEqualTo(ThemeR.drawable.settingslib_look_background_top_icon)
    }

    @Test
    fun adapt_lowersOnlyRowsOfTheStockHeight() {
        val density = oneUi.resources.displayMetrics.density
        val row = LinearLayout(oneUi)
        val own = View(oneUi).apply { minimumHeight = (100 * density).toInt() }
        val stockHeight =
            oneUi.resources.getDimensionPixelSize(ThemeR.dimen.settingslib_expressive_space_large3)
        row.minimumHeight = stockHeight
        row.addView(own)

        SettingsLookRows.adapt(row)

        assertThat(row.minimumHeight).isLessThan(stockHeight)
        assertThat(own.minimumHeight).isEqualTo((100 * density).toInt())
    }

    private companion object {
        val STOCK_BACKGROUNDS = listOf(
            ThemeR.drawable.settingslib_round_background,
            ThemeR.drawable.settingslib_round_background_top,
            ThemeR.drawable.settingslib_round_background_center,
            ThemeR.drawable.settingslib_round_background_bottom,
            ThemeR.drawable.settingslib_round_background_selected,
            ThemeR.drawable.settingslib_round_background_top_selected,
            ThemeR.drawable.settingslib_round_background_center_selected,
            ThemeR.drawable.settingslib_round_background_bottom_selected,
            ThemeR.drawable.settingslib_round_background_highlighted,
            ThemeR.drawable.settingslib_round_background_top_highlighted,
            ThemeR.drawable.settingslib_round_background_center_highlighted,
            ThemeR.drawable.settingslib_round_background_bottom_highlighted,
        )
    }
}
