// SPDX-License-Identifier: Apache-2.0

package com.android.systemui.qs.panels.ui.edit

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.qs.panels.shared.model.AxQsSpan
import com.android.systemui.qs.panels.shared.model.ModularQsConfig
import com.android.systemui.qs.panels.shared.model.ModularQsStyle
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class AxQsEditDraftTest : SysuiTestCase() {

    private val saved =
        ModularQsConfig(tiles = listOf("a", "b"), spans = mapOf("a" to AxQsSpan(2, 1)))

    private val draft =
        AxQsEditDraft(
            style = ModularQsStyle.ONE_UI,
            userId = 0,
            startConfig = saved,
            startTiles = listOf("a", "b", "c"),
        )

    @Test
    fun untouched_savesNothingOverChangesMadeElsewhere() {
        val elsewhere = saved.copy(tiles = listOf("b", "a"), tileColumns = 5)

        assertThat(draft.configToSave(elsewhere)).isEqualTo(elsewhere)
        assertThat(draft.tilesToSave(listOf("c", "a", "d"), minimum = 1)).isNull()
    }

    @Test
    fun merge_takesTheDraftForWhatItChanged() {
        val edited =
            draft.copy(
                config =
                    saved.copy(
                        tiles = listOf("b", "a"),
                        spans = saved.spans + ("b" to AxQsSpan(2, 2)),
                    )
            )
        val elsewhere =
            saved.copy(spans = mapOf("a" to AxQsSpan(3, 1)), showTileLabels = false)

        assertThat(edited.configToSave(elsewhere))
            .isEqualTo(
                ModularQsConfig(
                    tiles = listOf("b", "a"),
                    spans = mapOf("a" to AxQsSpan(3, 1), "b" to AxQsSpan(2, 2)),
                    showTileLabels = false,
                )
            )
    }

    @Test
    fun discard_leavesTheStartStateUntouched() {
        val edited =
            draft
                .copy(config = saved.copy(tileColumns = 5))
                .addTile("d", currentTiles = listOf("a", "b", "c"))

        assertThat(edited.startConfig).isEqualTo(saved)
        assertThat(edited.startTiles).containsExactly("a", "b", "c").inOrder()
        assertThat(draft.config).isEqualTo(saved)
        assertThat(draft.tiles).containsExactly("a", "b", "c").inOrder()
    }

    @Test
    fun reset_onlyChangesTheDraft() {
        val reset = draft.reset(defaultTiles = listOf("b", "d"))

        assertThat(reset.config).isEqualTo(ModularQsConfig())
        assertThat(reset.startConfig).isEqualTo(saved)
        assertThat(draft.config).isEqualTo(saved)
        assertThat(draft.tiles).containsExactly("a", "b", "c").inOrder()
    }

    @Test
    fun reset_thenDone_savesTheDefaults() {
        val reset = draft.reset(defaultTiles = listOf("d", "b"))

        assertThat(reset.configToSave(saved.copy(tileColumns = 5))).isEqualTo(ModularQsConfig())
        assertThat(reset.tilesToSave(listOf("a", "b", "c"), minimum = 1))
            .containsExactly("d", "b")
            .inOrder()
    }

    @Test
    fun tilesToSave_keepsTheMinimum() {
        val reset = draft.reset(defaultTiles = listOf("a", "b"))

        assertThat(reset.tilesToSave(listOf("a", "c"), minimum = 2)).isNull()
        assertThat(reset.tilesToSave(listOf("a", "c"), minimum = 1)).containsExactly("a")
    }

    @Test
    fun externalRemove_isNotBroughtBack() {
        val edited = draft.addTile("d", currentTiles = listOf("a", "b", "c"))

        assertThat(edited.tilesToSave(listOf("a", "c"), minimum = 1))
            .containsExactly("a", "c", "d")
            .inOrder()
    }

    @Test
    fun externalAdd_isKept() {
        val edited = draft.addTile("d", currentTiles = listOf("a", "b", "c"))

        assertThat(edited.tilesToSave(listOf("e", "a", "b", "c"), minimum = 1))
            .containsExactly("e", "a", "b", "c", "d")
            .inOrder()
    }

    @Test
    fun addTile_removedElsewhere_addsItAgain() {
        val edited = draft.addTile("b", currentTiles = listOf("a", "c"))

        assertThat(edited.tilesToSave(listOf("a", "c"), minimum = 1))
            .containsExactly("a", "c", "b")
            .inOrder()
    }

    @Test
    fun removeTile_takesAnAdditionBack() {
        val current = listOf("a", "b", "c")
        val edited = draft.addTile("d", current).removeTile("d")

        assertThat(edited.tilesToSave(current, minimum = 1)).isNull()
    }

    @Test
    fun removeTile_leavesATileThatWasThere() {
        assertThat(draft.removeTile("a")).isEqualTo(draft)
    }

    @Test
    fun removeTile_afterReset_takesBackOnlyWhatWasAdded() {
        val current = listOf("a", "b", "c")
        val reset = draft.reset(listOf("a", "d"))
        val edited = reset.addTile("b", current).removeTile("b")

        assertThat(edited.tilesToSave(current, minimum = 1)).containsExactly("a", "d")
        assertThat(edited.removeTile("d")).isEqualTo(edited)
        assertThat(edited.tilesToSave(current, minimum = 3)).isNull()
    }
}
