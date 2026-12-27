/*
 * Copyright (C) 2026 The PenguinOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.quickactions.popups.ui.compose

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.offset
import androidx.compose.ui.zIndex
import com.android.systemui.statusbar.quickactions.popups.shared.model.PopupContentModel
import com.android.systemui.statusbar.quickactions.popups.shared.model.QuickActionChipId
import com.android.systemui.statusbar.quickactions.popups.shared.model.QuickActionChipModel
import kotlin.math.abs
import kotlin.math.sign
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The island opens every live activity as a stack once at least this many are running. */
internal const val ISLAND_STACK_MIN_CARDS = 2

/**
 * Live activities shown as stacked cards: newest kinds on top, the player last, as on COS.
 * Transient system events keep the single-card popup; the live updates of apps join the stack.
 */
internal fun islandCardStack(
    chips: List<QuickActionChipModel.PopupChip>
): List<QuickActionChipModel.PopupChip> {
    val live =
        chips.filter { chip ->
            val id = chip.chipId
            val transientEvent =
                id is QuickActionChipId.SystemEvent && !id.eventId.startsWith("live:")
            !transientEvent && chip.popupContent != PopupContentModel.None
        }
    val (media, others) = live.partition { it.chipId == QuickActionChipId.MediaControl }
    return others.asReversed() + media
}

/**
 * Every live activity as its own card under the island. The top card comes out of the island
 * with the popup; the others slide out from under it one after another, and slide back on close.
 * Swipe a card sideways to put that activity away.
 */
@Composable
internal fun IslandCardStack(
    chips: List<QuickActionChipModel.PopupChip>,
    isVisible: Boolean,
    swipeRoom: Dp,
    onTopCardHeight: (Float) -> Unit,
    onCardUsed: (QuickActionChipModel.PopupChip) -> Unit,
) {
    val config = LocalConfiguration.current
    val cardWidth = min(config.screenWidthDp.dp - StackSideMargin * 2, StackMaxWidth)
    val maxHeight = max(config.screenHeightDp.dp - StackVerticalClearance, StackMinHeight)

    val liveIds = chips.map { it.chipId }
    // Last model of every card, so a card that just ended can still animate away.
    val models = remember { HashMap<QuickActionChipId, QuickActionChipModel.PopupChip>() }
    chips.forEach { models[it.chipId] = it }
    val openedWith = remember { liveIds.toSet() }
    val rendered = remember { mutableStateListOf<QuickActionChipId>().apply { addAll(liveIds) } }
    LaunchedEffect(liveIds) {
        val merged = liveIds.toMutableList()
        rendered.forEachIndexed { index, id ->
            if (id !in merged) merged.add(index.coerceAtMost(merged.size), id)
        }
        if (merged != rendered.toList()) {
            rendered.clear()
            rendered.addAll(merged)
        }
    }
    val currentChips by rememberUpdatedState(chips)

    val scroll = rememberScrollState()
    // Every open starts at the top card, whatever an earlier open was scrolled to.
    LaunchedEffect(isVisible) { if (isVisible) scroll.scrollTo(0) }
    Column(
        modifier =
            Modifier.width(cardWidth)
                .heightIn(max = maxHeight)
                // The scroll clips its content, so it takes in the room the cards are swiped into.
                .overhang(swipeRoom)
                .verticalScroll(scroll)
                .padding(horizontal = swipeRoom)
    ) {
        rendered.forEachIndexed { index, id ->
            key(id) {
                val chip = models[id]
                if (chip != null) {
                    StackedCard(
                        chip = chip,
                        index = index,
                        entering = id !in openedWith,
                        present = id in liveIds,
                        stackVisible = isVisible,
                        scroll = scroll,
                        onTopCardHeight = if (index == 0) onTopCardHeight else null,
                        onRemoved = { rendered.remove(id) },
                        onUsed = { onCardUsed(chip) },
                        onDismiss = {
                            // Hiding the chip that holds the popup open would close the stack, so
                            // hand the popup to a card that stays first.
                            if (chip.isPopupShown) {
                                currentChips.firstOrNull { it.chipId != id }?.showPopup?.invoke()
                            }
                            chip.onDismissed?.invoke() ?: chip.hide()
                        },
                    )
                }
            }
        }
    }
}

/** Lays out the content [room] wider on both sides without taking more space for it. */
private fun Modifier.overhang(room: Dp): Modifier = layout { measurable, constraints ->
    val extra = room.roundToPx()
    val placeable = measurable.measure(constraints.offset(horizontal = extra * 2))
    layout(placeable.width - extra * 2, placeable.height) { placeable.place(-extra, 0) }
}

/** Rounds the edge at which the stack cuts a card off, like the glass behind it. */
private fun Modifier.roundCut(part: () -> Offset?): Modifier = drawWithCache {
    val path = Path()
    val corner = CornerRadius(StackCutCorner.toPx())
    onDrawWithContent {
        val top = part()?.x?.coerceAtLeast(0f) ?: 0f
        val bottom = part()?.y?.coerceAtMost(size.height) ?: size.height
        if (top <= 0f && bottom >= size.height) {
            drawContent()
        } else if (bottom - top >= 1f) {
            path.reset()
            path.addRoundRect(RoundRect(0f, top, size.width, bottom, corner))
            clipPath(path) { this@onDrawWithContent.drawContent() }
        }
    }
}

@Composable
private fun StackedCard(
    chip: QuickActionChipModel.PopupChip,
    index: Int,
    entering: Boolean,
    present: Boolean,
    stackVisible: Boolean,
    scroll: ScrollState,
    onTopCardHeight: ((Float) -> Unit)?,
    onRemoved: () -> Unit,
    onDismiss: () -> Unit,
    onUsed: () -> Unit,
) {
    val visibleState = remember { MutableTransitionState(!entering) }
    visibleState.targetState = present
    LaunchedEffect(visibleState.isIdle, visibleState.currentState, present) {
        if (visibleState.isIdle && !visibleState.currentState && !present) onRemoved()
    }

    // 0 = tucked under the top card, 1 = in place. The top card rides the popup's own reveal.
    val open = remember { Animatable(if (entering || index == 0) 1f else 0f) }
    LaunchedEffect(stackVisible) {
        if (stackVisible) {
            val durationScale = currentCoroutineContext()[MotionDurationScale]?.scaleFactor ?: 1f
            delay(((StackStaggerBaseMs + index * StackStaggerMs) * durationScale).toLong())
            open.animateTo(1f, tween(StackCardInMs, easing = CosCardGrow))
        } else if (index > 0) {
            open.animateTo(0f, tween(StackCardOutMs, easing = CosCardEase))
        }
    }

    var topInStack by remember { mutableFloatStateOf(0f) }
    val swipe = rememberIslandCardSwipe(onDismiss)
    val currentOnUsed by rememberUpdatedState(onUsed)
    val interactive by rememberUpdatedState(stackVisible && present)
    val cardAlpha = remember { { (open.value * 1.6f).coerceAtMost(1f) * swipe.alpha } }
    val parentGlassAlpha = LocalIslandGlassAlpha.current
    // The part of the card inside the stack, in the pixels of the card.
    val visiblePart = remember(scroll) {
        {
            val f = open.value
            val scale = StackTuckedScale + (1f - StackTuckedScale) * f
            val top = topInStack * f - scroll.value
            if (scroll.viewportSize <= 0) null
            else Offset(-top / scale, (scroll.viewportSize - top) / scale)
        }
    }

    AnimatedVisibility(
        visibleState = visibleState,
        modifier =
            Modifier.zIndex(-index.toFloat()).onPlaced { topInStack = it.positionInParent().y },
        enter =
            expandVertically(spring(dampingRatio = 0.9f, stiffness = 380f), Alignment.Top) +
                fadeIn(tween(220, delayMillis = 80)) +
                scaleIn(tween(320, easing = CosCardGrow), initialScale = 0.92f),
        exit =
            shrinkVertically(tween(320, easing = CosCardEase), Alignment.Top) +
                fadeOut(tween(160)) +
                scaleOut(tween(260, easing = CosCardEase), targetScale = 0.92f),
    ) {
        // The window blur does not fade with the content of a card that comes or goes.
        val presence by
            transition.animateFloat(
                transitionSpec = {
                    if (targetState == EnterExitState.Visible) tween(220, delayMillis = 80)
                    else tween(160)
                },
                label = "island card presence",
            ) {
                if (it == EnterExitState.Visible) 1f else 0f
            }
        Box(
            modifier =
                Modifier.fillMaxWidth()
                    .padding(bottom = StackGap)
                    .islandCardSwipe(swipe)
                    .graphicsLayer {
                        val f = open.value
                        translationY = -topInStack * (1f - f)
                        val scale = StackTuckedScale + (1f - StackTuckedScale) * f
                        scaleX = scale
                        scaleY = scale
                        transformOrigin = TransformOrigin(0.5f, 0f)
                        alpha = (f * 1.6f).coerceAtMost(1f)
                    }
                    .roundCut(visiblePart)
                    .then(
                        if (onTopCardHeight != null) {
                            Modifier.onSizeChanged { onTopCardHeight(it.height.toFloat()) }
                        } else {
                            Modifier
                        }
                    ),
            propagateMinConstraints = true,
        ) {
            CompositionLocalProvider(
                LocalIslandGlassAlpha provides { parentGlassAlpha() * cardAlpha() * presence },
                LocalIslandCardVisible provides visiblePart,
            ) {
                Box(Modifier.pointerInput(Unit) {
                    awaitEachGesture {
                        var used = awaitFirstDown(requireUnconsumed = false).isConsumed
                        while (!used) {
                            val event = awaitPointerEvent()
                            used = event.changes.any { it.isConsumed }
                            if (event.changes.none { it.pressed }) break
                        }
                        if (used && interactive) currentOnUsed()
                    }
                }) {
                    IslandPopupContent(chip, fillWidth = true)
                }
            }
        }
    }
}

private val StackSideMargin = 16.dp
internal val StackMaxWidth = 420.dp
private val StackGap = 8.dp
private val StackVerticalClearance = 72.dp
private val StackCutCorner = 28.dp
private val StackMinHeight = 160.dp
private const val StackTuckedScale = 0.9f
private const val StackStaggerBaseMs = 90L
private const val StackStaggerMs = 45L
private const val StackCardInMs = 380
private const val StackCardOutMs = 260

/** Moves a card aside with the finger, and puts its activity away if it is let go far enough. */
@Stable
internal class IslandCardSwipe(private val scope: CoroutineScope, private val onDismiss: () -> Unit) {
    private val offset = Animatable(0f)
    var width by mutableFloatStateOf(0f)

    val translation: Float
        get() = offset.value

    val alpha: Float
        get() = if (width > 0f) (1f - abs(offset.value) / width).coerceIn(0f, 1f) else 1f

    /** Whether the card was swiped away. */
    var gone = false
        private set

    suspend fun reset() {
        gone = false
        offset.snapTo(0f)
    }

    fun dragBy(amount: Float) {
        scope.launch { offset.snapTo(offset.value + amount) }
    }

    fun settle() {
        scope.launch { offset.animateTo(0f, spring(dampingRatio = 0.75f, stiffness = 500f)) }
    }

    fun release(velocity: Float, flingVelocity: Float, flingDistance: Float) {
        scope.launch {
            val at = offset.value
            val flung =
                abs(velocity) >= flingVelocity &&
                    abs(at) >= flingDistance &&
                    sign(velocity) == sign(at)
            if (abs(at) > width * CardDismissFraction || flung) {
                offset.animateTo(sign(at) * width, tween(180, easing = CosCardEase))
                gone = true
                onDismiss()
            } else {
                settle()
            }
        }
    }
}

@Composable
internal fun rememberIslandCardSwipe(onDismiss: () -> Unit): IslandCardSwipe {
    val scope = rememberCoroutineScope()
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    return remember(scope) { IslandCardSwipe(scope) { currentOnDismiss() } }
}

internal fun Modifier.islandCardSwipe(swipe: IslandCardSwipe, enabled: Boolean = true): Modifier =
    onSizeChanged { swipe.width = it.width.toFloat() }
        .pointerInput(swipe, enabled) {
            if (!enabled) return@pointerInput
            val flingVelocity = CardFlingVelocity.toPx()
            val flingDistance = CardFlingDistance.toPx()
            val tracker = VelocityTracker()
            detectHorizontalDragGestures(
                onDragStart = {
                    // Another card can have come in at the same size.
                    swipe.width = size.width.toFloat()
                    tracker.resetTracking()
                },
                onDragEnd = {
                    swipe.release(tracker.calculateVelocity().x, flingVelocity, flingDistance)
                },
                onDragCancel = { swipe.settle() },
            ) { change, amount ->
                change.consume()
                tracker.addPosition(change.uptimeMillis, change.position)
                swipe.dragBy(amount)
            }
        }
        .graphicsLayer {
            translationX = swipe.translation
            alpha = swipe.alpha
        }

private const val CardDismissFraction = 0.3f
private val CardFlingVelocity = 600.dp
private val CardFlingDistance = 16.dp
