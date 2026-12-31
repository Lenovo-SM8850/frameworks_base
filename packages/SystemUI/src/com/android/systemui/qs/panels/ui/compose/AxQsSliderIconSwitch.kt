// SPDX-License-Identifier: Apache-2.0

package com.android.systemui.qs.panels.ui.compose

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import com.android.systemui.res.R

private val IconTouchTarget = 48.dp

private class AxQsIconSpot {
    var coordinates: LayoutCoordinates? = null
}

/**
 * Makes a switch of the icon of a slider. The slider takes all its touches itself, so a tap is told
 * apart there, by where the icon is, and a drag that starts on the icon still moves the slider.
 */
internal class AxQsSliderIconSwitch {
    private var slider: LayoutCoordinates? = null
    // A slider may have an icon at each of its ends.
    private val icons = mutableSetOf<AxQsIconSpot>()

    /** For the slider: calls [onTap] for a tap on the icon while [enabled]. */
    fun sliderModifier(enabled: () -> Boolean, onTap: () -> Unit): Modifier =
        Modifier.onGloballyPositioned { slider = it }
            .pointerInput(onTap) {
                val minTarget = IconTouchTarget.toPx()
                awaitEachGesture {
                    val down =
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    if (!enabled() || !isOnIcon(down.position, minTarget)) return@awaitEachGesture
                    withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                        while (true) {
                            val change =
                                axQsTapChange(
                                    awaitPointerEvent(PointerEventPass.Initial).changes,
                                    down.id,
                                    down.position,
                                    viewConfiguration.touchSlop,
                                ) ?: break
                            if (!change.pressed) {
                                change.consume()
                                if (enabled()) onTap()
                                break
                            }
                            // The slider, which consumes what it drags, has had it by the last pass.
                            val after = awaitPointerEvent(PointerEventPass.Final)
                            if (after.changes.any { it.id == down.id && it.isConsumed }) break
                        }
                    }
                }
            }

    /** For the icon, which also is the switch of screen readers. */
    @Composable
    fun iconModifier(label: String, checked: Boolean, onToggle: () -> Unit): Modifier {
        val spot = remember { AxQsIconSpot() }
        DisposableEffect(spot) {
            icons.add(spot)
            onDispose { icons.remove(spot) }
        }
        val state = stringResource(if (checked) R.string.switch_bar_on else R.string.switch_bar_off)
        return Modifier.onGloballyPositioned { spot.coordinates = it }
            .semantics(mergeDescendants = true) {
                role = Role.Switch
                contentDescription = label
                stateDescription = state
                toggleableState = ToggleableState(checked)
                onClick {
                    onToggle()
                    true
                }
            }
    }

    private fun isOnIcon(position: Offset, minTarget: Float): Boolean {
        val node = slider?.takeIf { it.isAttached } ?: return false
        return icons.any { spot ->
            val icon = spot.coordinates?.takeIf { it.isAttached } ?: return@any false
            axQsIconTouchTarget(node.localBoundingBoxOf(icon, clipBounds = false), minTarget)
                .contains(position)
        }
    }
}

/**
 * The change of [pointer] in [changes] while its gesture can still be a tap: no other finger is
 * down, nothing has consumed it and it is within [slop] of [start]. Null once it cannot.
 */
internal fun axQsTapChange(
    changes: List<PointerInputChange>,
    pointer: PointerId,
    start: Offset,
    slop: Float,
): PointerInputChange? {
    if (changes.any { it.id != pointer && (it.pressed || it.previousPressed) }) return null
    return changes
        .firstOrNull { it.id == pointer }
        ?.takeIf { !it.isConsumed && (it.position - start).getDistance() < slop }
}

/** [icon] grown around its center to at least [minSize] on each side. */
internal fun axQsIconTouchTarget(icon: Rect, minSize: Float): Rect {
    val halfWidth = maxOf(icon.width, minSize) / 2
    val halfHeight = maxOf(icon.height, minSize) / 2
    return Rect(
        left = icon.center.x - halfWidth,
        top = icon.center.y - halfHeight,
        right = icon.center.x + halfWidth,
        bottom = icon.center.y + halfHeight,
    )
}
