/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.notification.stack

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.statusbar.notification.row.ExpandableView
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.verifyNoInteractions
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
class ColorOsPileTest : SysuiTestCase() {
    private val ambientState = mock<AmbientState> { on { isShadeExpanded } doReturn true }
    private val pile = ColorOsPile()

    @After
    fun tearDown() {
        setOn(false)
    }

    private fun setOn(isEnabled: Boolean, windowHeightDp: Int = 800) {
        val configuration = Configuration().apply { screenHeightDp = windowHeightDp }
        val resources = mock<Resources> { on { this.configuration } doReturn configuration }
        val context = mock<Context> { on { this.resources } doReturn resources }
        ColorOsPileStyle.update(context, isEnabled)
    }

    private fun mode(isOnLockScreen: Boolean) = pile.modeFor(ambientState, isOnLockScreen)

    @Test
    fun off_stockEverywhere() {
        setOn(false)
        assertThat(mode(isOnLockScreen = false)).isEqualTo(ColorOsPileStyle.MODE_OFF)
        assertThat(mode(isOnLockScreen = true)).isEqualTo(ColorOsPileStyle.MODE_OFF)
    }

    @Test
    fun off_doesNotTouchTheCards() {
        whenever(ambientState.pileMode).thenReturn(ColorOsPileStyle.MODE_OFF)
        val card = mock<ExpandableView>()
        pile.apply(listOf(card), ambientState, stackTop = 0f)
        verifyNoInteractions(card)
    }

    @Test
    fun on_shadeAndLockScreen() {
        setOn(true)
        assertThat(mode(isOnLockScreen = false)).isEqualTo(ColorOsPileStyle.MODE_SHADE)
        assertThat(mode(isOnLockScreen = true)).isEqualTo(ColorOsPileStyle.MODE_LOCK_SCREEN)
    }

    @Test
    fun on_lowWindow_stock() {
        setOn(true, windowHeightDp = 400)
        assertThat(mode(isOnLockScreen = false)).isEqualTo(ColorOsPileStyle.MODE_OFF)
    }

    @Test
    fun on_closedShade_stock() {
        setOn(true)
        whenever(ambientState.isShadeExpanded).thenReturn(false)
        assertThat(mode(isOnLockScreen = false)).isEqualTo(ColorOsPileStyle.MODE_OFF)
    }

    @Test
    fun on_pulsingOrAlwaysOnDisplay_stock() {
        setOn(true)
        whenever(ambientState.dozeAmount).thenReturn(1f)
        assertThat(mode(isOnLockScreen = true)).isEqualTo(ColorOsPileStyle.MODE_OFF)
        whenever(ambientState.dozeAmount).thenReturn(0f)
        whenever(ambientState.isPulsing).thenReturn(true)
        assertThat(mode(isOnLockScreen = true)).isEqualTo(ColorOsPileStyle.MODE_OFF)
    }
}
