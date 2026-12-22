/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.panels.ui.compose

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.android.systemui.qs.panels.ui.viewmodel.TileUiState
import com.android.systemui.qs.panels.ui.viewmodel.TileViewModel
import com.android.systemui.qs.panels.ui.viewmodel.toUiState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** Takes the round tiles toggled in the ColorOS panel to the status line above them. */
@Stable
internal class ColorOSTileStatus {
    class Request(val tile: TileViewModel, val before: Int)

    var request by mutableStateOf<Request?>(null)
        private set

    fun onToggled(tile: TileViewModel, uiState: TileUiState) {
        request = Request(tile, uiState.visualState)
    }

    fun clear() {
        request = null
    }
}

internal val LocalColorOSTileStatus = compositionLocalOf<ColorOSTileStatus?> { null }

/** How long a tile has to report its new state, and how long the state stays on screen. */
private const val TILE_STATUS_WAIT_MILLIS = 3000L
private const val TILE_STATUS_SHOW_MILLIS = 1500L

/** The name and new state of the tile toggled last, for a moment. The tile reads it out itself. */
@Composable
internal fun ColorOSTileStatusLine(
    status: ColorOSTileStatus,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val resources = LocalResources.current
    var text by remember { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }
    val request = status.request
    LaunchedEffect(request) {
        visible = false
        if (request == null) return@LaunchedEffect
        val changed =
            withTimeoutOrNull(TILE_STATUS_WAIT_MILLIS) {
                request.tile.state.first {
                    !it.isTransient && it.toUiState(resources).visualState != request.before
                }
            }
        if (changed != null) {
            val uiState = changed.toUiState(resources)
            val state = uiState.accessibilityUiState.stateDescription.substringBefore(", ")
            text = "${uiState.label} · $state"
            visible = true
            delay(TILE_STATUS_SHOW_MILLIS)
        }
        status.clear()
    }
    val alpha by
        animateFloatAsState(
            if (visible) 1f else 0f,
            tween(if (visible) 300 else 200),
            label = "colorOSTileStatus",
        )
    Text(
        text = text,
        color = color,
        style = MaterialTheme.typography.titleSmall,
        textAlign = TextAlign.Center,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.graphicsLayer { this.alpha = alpha }.clearAndSetSemantics {},
    )
}
