/*
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.quickactions.popups.ui.compose

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.statusbar.quickactions.popups.shared.model.QuickActionChipId
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class IslandOrderTest : SysuiTestCase() {

    private val media: QuickActionChipId = QuickActionChipId.MediaControl
    private val a: QuickActionChipId = QuickActionChipId.SystemEvent("a")
    private val b: QuickActionChipId = QuickActionChipId.SystemEvent("b")
    private val c: QuickActionChipId = QuickActionChipId.SystemEvent("c")

    private fun order(vararg ids: QuickActionChipId) = IslandOrder().update(ids.toList(), media)

    @Test
    fun update_first_playerGoesInTheBubble() {
        val order = order(media, a, b)

        assertThat(order.selected).isEqualTo(a)
        assertThat(order.companion).isEqualTo(media)
        assertThat(order.ring).containsExactly(a, media, b).inOrder()
    }

    @Test
    fun update_onlyPlayer_hasNoCompanion() {
        val order = order(media)

        assertThat(order.selected).isEqualTo(media)
        assertThat(order.companion).isNull()
        assertThat(order.move(1)).isEqualTo(order)
    }

    @Test
    fun update_sameChips_changesNothing() {
        val order = order(media, a, b).move(1)

        assertThat(order.update(listOf(b, media, a), media)).isEqualTo(order)
    }

    @Test
    fun update_newChip_isShownWithPlayerInTheBubble() {
        val order = order(a, media).update(listOf(a, b, media), media)

        assertThat(order.selected).isEqualTo(b)
        assertThat(order.companion).isEqualTo(media)
    }

    @Test
    fun update_newChipWithoutPlayer_putsShownChipInTheBubble() {
        val order = order(a).update(listOf(a, b), media)

        assertThat(order.selected).isEqualTo(b)
        assertThat(order.companion).isEqualTo(a)
    }

    @Test
    fun update_newPlayer_goesInTheBubble() {
        val order = order(a, b).update(listOf(media, a, b), media)

        assertThat(order.selected).isEqualTo(a)
        assertThat(order.companion).isEqualTo(media)
    }

    @Test
    fun update_newChipEnds_chipBeforeItComesBack() {
        val swiped = order(a, media).move(1)
        val order = swiped.update(listOf(a, media, b), media).update(listOf(a, media), media)

        assertThat(swiped.selected).isEqualTo(media)
        assertThat(order.selected).isEqualTo(media)
        assertThat(order.companion).isEqualTo(a)
    }

    @Test
    fun update_newChipsEndInAnyOrder_swipedPlayerComesBack() {
        val order =
            order(a, media)
                .move(1)
                .update(listOf(a, media, b), media)
                .update(listOf(a, media, b, c), media)

        assertThat(order.selected).isEqualTo(c)
        val cEnds = order.update(listOf(a, media, b), media)
        assertThat(cEnds.selected).isEqualTo(b)
        assertThat(cEnds.update(listOf(a, media), media).selected).isEqualTo(media)
        val bEnds = order.update(listOf(a, media, c), media)
        assertThat(bEnds.selected).isEqualTo(c)
        assertThat(bEnds.update(listOf(a, media), media).selected).isEqualTo(media)
    }

    @Test
    fun update_shownChipEnds_otherChipIsShownBeforePlayer() {
        val order = order(a, media, b, c).update(listOf(media, b, c), media)

        assertThat(order.selected).isEqualTo(b)
        assertThat(order.companion).isEqualTo(media)
    }

    @Test
    fun update_playerNotSpecial_newPlayerIsShown() {
        val order = IslandOrder().update(listOf(a), null).update(listOf(a, media), null)

        assertThat(order.selected).isEqualTo(media)
        assertThat(order.ring).containsExactly(a, media).inOrder()
    }

    @Test
    fun move_twoChips_swapsThemEitherWay() {
        val order = order(a, media)

        for (step in listOf(1, -1)) {
            assertThat(order.move(step).selected).isEqualTo(media)
            assertThat(order.move(step).companion).isEqualTo(a)
        }
    }

    @Test
    fun move_threeChips_nextShowsBubbleAndPreviousFillsIt() {
        val order = order(a, media, b)

        assertThat(order.move(1).selected).isEqualTo(media)
        assertThat(order.move(-1).companion).isEqualTo(a)
        assertThat(order.move(1).move(1).move(1).selected).isEqualTo(a)
    }
}
