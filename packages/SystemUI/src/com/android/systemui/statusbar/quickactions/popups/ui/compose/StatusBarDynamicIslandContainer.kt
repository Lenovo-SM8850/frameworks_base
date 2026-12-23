/*
 * Copyright (C) 2026 The Android Open Source Project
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

package com.android.systemui.statusbar.quickactions.popups.ui.compose

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.android.systemui.statusbar.quickactions.popups.shared.model.SystemEventKind
import com.android.systemui.statusbar.quickactions.popups.shared.model.PopupContentModel
import com.android.systemui.statusbar.quickactions.popups.shared.model.QuickActionChipId
import com.android.systemui.statusbar.quickactions.popups.shared.model.QuickActionChipModel
import kotlin.math.abs
import kotlin.math.sign
import kotlinx.coroutines.launch

/** Phone-only centered dynamic island that pages through active popup chips. */
@Composable
fun StatusBarDynamicIslandContainer(
    chips: List<QuickActionChipModel.PopupChip>,
    onMediaControlPopupVisibilityChanged: (Boolean) -> Unit,
    onIslandBoundsChanged: (android.graphics.Rect) -> Unit = {},
    onIslandActiveChanged: (Boolean) -> Unit = {},
    onIslandExpandedChanged: (Boolean) -> Unit = {},
    appHandleBounds: List<android.graphics.Rect> = emptyList(),
    hasHiddenChips: Boolean = false,
    onRestoreHiddenChips: () -> Unit = {},
    modifier: Modifier = Modifier,
    sideEdge: DynamicIslandCutoutEdge? = null,
) {
    val cutoutSpec =
        if (sideEdge != null) {
            rememberDynamicIslandSideCutoutSpec(sideEdge)
        } else {
            rememberDynamicIslandCutoutSpec()
        }
    // The ColorOS island is drawn on a top camera only; a side-docked pill keeps our own look.
    val cos = sideEdge == null
    var popupAnchorChip by remember { mutableStateOf<QuickActionChipModel.PopupChip?>(null) }
    var popupCoversShell by remember { mutableStateOf(false) }
    var popupVisible by remember { mutableStateOf(false) }
    var anchorBounds by remember { mutableStateOf<Rect?>(null) }
    var companionChipBounds by remember { mutableStateOf<Rect?>(null) }
    // Where a popup opened from the peek chip grows from; null for one opened from the main chip.
    var peekOriginBounds by remember { mutableStateOf<Rect?>(null) }
    // Where the island was placed before it is shifted onto the camera; NaN until first placed.
    var naturalCenterX by remember { mutableFloatStateOf(Float.NaN) }
    val cameraCenterX = if (sideEdge == null) cutoutSpec.cutoutCenterX else null
    // Tablets show the desktop-windowing app handle at the top centre, where the island sits.
    // Step the island aside so the handle stays visible and tappable. Phones keep their layout.
    val avoidAppHandles =
        sideEdge == null && cameraCenterX == null && dynamicIslandAvoidsAppHandles()
    var islandBounds by remember { mutableStateOf(Rect.Zero) }
    val appHandleGapPx = with(LocalDensity.current) { AppHandleGap.toPx() }
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val appHandleShift by
        animateFloatAsState(
            targetValue =
                if (avoidAppHandles) {
                    appHandleClearance(islandBounds, appHandleBounds, appHandleGapPx, isRtl)
                } else {
                    0f
                },
            animationSpec = tween(300, easing = FastOutSlowInEasing),
            label = "islandAppHandleShift",
        )

    // As on iOS, the player starts out in the round bubble when another task is running. The bubble
    // stands in for the page dots. A side-docked pill has its own cues.
    var savedOrder by remember { mutableStateOf(IslandOrder()) }
    val order =
        savedOrder.update(
            chips.map { it.chipId },
            bubbleFirst = if (cos) QuickActionChipId.MediaControl else null,
        )
    SideEffect { savedOrder = order }
    val orderedChips = order.ring.mapNotNull { id -> chips.firstOrNull { it.chipId == id } }
    val selectedChip = chips.firstOrNull { it.chipId == order.selected }
    val shownChip = chips.firstOrNull { it.isPopupShown }

    val companionChip =
        if (cos) chips.firstOrNull { it.chipId == order.companion } else null

    val stackChips = remember(chips) { islandCardStack(chips) }
    // Chosen when the popup opens and kept until it closes, so dismissing cards never swaps the
    // stack for the single card while it is open.
    var stacked by remember { mutableStateOf(false) }

    LaunchedEffect(shownChip) {
        if (shownChip != null) {
            if (popupAnchorChip == null) {
                peekOriginBounds =
                    if (shownChip.chipId == companionChip?.chipId) {
                        companionChipBounds
                    } else {
                        null
                    }
                stacked =
                    cos &&
                        stackChips.size >= ISLAND_STACK_MIN_CARDS &&
                        stackChips.any { it.chipId == shownChip.chipId }
            }
            // A popup opened from the peek chip leaves the main chip where it is.
            if (peekOriginBounds == null && popupAnchorChip?.chipId != shownChip.chipId) {
                savedOrder = order.select(shownChip.chipId)
            }
            popupAnchorChip = shownChip
            popupVisible = true
        } else if (popupAnchorChip != null) {
            popupVisible = false
        }
    }

    LaunchedEffect(chips) {
        onMediaControlPopupVisibilityChanged(
            chips.any { it.chipId == QuickActionChipId.MediaControl && it.isPopupShown }
        )
    }

    // A card opened from the bubble closes into the island once the bubble is gone.
    val showCompanion = companionChip != null
    LaunchedEffect(showCompanion) { if (!showCompanion) peekOriginBounds = null }

    var exiting by remember { mutableStateOf(false) }
    SideEffect { if (selectedChip != null && cos) exiting = true }
    // The spot of a swiped-away island stays, to take the swipe that brings it back.
    val hasChip =
        selectedChip != null || exiting || popupAnchorChip != null || hasHiddenChips
    LaunchedEffect(hasChip) { onIslandActiveChanged(hasChip) }

    val isExpanded = shownChip != null || popupAnchorChip != null
    LaunchedEffect(isExpanded) { onIslandExpandedChanged(isExpanded) }

    LaunchedEffect(selectedChip, exiting) {
        if (selectedChip == null && !exiting) {
            onIslandBoundsChanged(android.graphics.Rect())
        }
    }

    fun selectRelative(direction: Int) {
        val moved = order.move(direction)
        if (moved.selected == order.selected) return
        savedOrder = moved
        if (popupVisible) {
            chips.firstOrNull { it.chipId == moved.selected }?.showPopup?.invoke()
        }
    }

    Box(
        modifier =
            modifier
                .padding(
                    start =
                        if (sideEdge != null || cutoutSpec.anchor == DynamicIslandAnchor.START) {
                            0.dp
                        } else {
                            8.dp
                        },
                    end = if (sideEdge != null) 0.dp else 8.dp,
                )
                .then(
                    if (cameraCenterX != null) {
                        Modifier.onPlaced { naturalCenterX = it.boundsInWindow().center.x }
                            .graphicsLayer {
                                val natural = naturalCenterX
                                translationX =
                                    if (natural.isNaN()) 0f else cameraCenterX - natural
                            }
                    } else {
                        Modifier.offset(x = cutoutSpec.horizontalOffset)
                    }
                )
                .then(
                    if (avoidAppHandles) {
                        Modifier.onPlaced { islandBounds = it.boundsInWindow() }
                            .graphicsLayer { translationX = appHandleShift }
                    } else {
                        Modifier
                    }
                )
                .onGloballyPositioned { coordinates ->
                    if (selectedChip != null || exiting) {
                        val b = coordinates.islandBoundsInWindow()
                        onIslandBoundsChanged(
                            android.graphics.Rect(
                                b.left.toInt(),
                                b.top.toInt(),
                                b.right.toInt(),
                                b.bottom.toInt(),
                            )
                        )
                    } else {
                        onIslandBoundsChanged(android.graphics.Rect())
                    }
                }
                // Docked to a side camera: turn the whole pill with its edge. The reported bounds
                // above are of the turned pill.
                .rotatedLayout(sideEdge?.quarterTurns ?: 0),
        contentAlignment = Alignment.Center,
    ) {
        if (chips.isEmpty() && hasHiddenChips) {
            SwipeToRestoreArea(onRestoreHiddenChips)
        }
        if (cos) {
            // The shell outlives the selected chip so it can shrink back into the camera hole.
            val leaving = remember { arrayOfNulls<QuickActionChipModel.PopupChip>(1) }
            var present by remember { mutableStateOf(false) }
            if (selectedChip != null) {
                leaving[0] = selectedChip
                SideEffect { present = true }
            }
            val chip = selectedChip ?: leaving[0]
            if (chip != null && (selectedChip != null || present)) {
                val currentSelectRelative by
                    rememberUpdatedState { direction: Int -> selectRelative(direction) }
                // The way that the next chip comes in from: the side of the bubble.
                val endSign = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
                val pull = remember { Animatable(0f) }
                val bubble = companionChip
                val (_, heightScale) = rememberDynamicIslandSizeScale()
                val bubbleDiameter = CosIsland.height(cutoutSpec.holeSize, heightScale)
                val bubbleShown = bubble != null && selectedChip != null && popupAnchorChip == null
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // Keeps the island centred while the bubble sits at its end.
                    if (bubble != null) {
                        Spacer(Modifier.width(bubbleDiameter + DynamicIslandCompanionGap))
                    }
                    CosIslandShell(
                        key = chip.chipId,
                        visible = selectedChip != null,
                        popupOwnsShell = popupCoversShell && peekOriginBounds == null,
                        hole = cutoutSpec.holeSize,
                        rim = rememberIslandRim(chip),
                        slide = -order.step * endSign,
                        pull = { pull.value },
                        onGone = {
                            present = false
                            exiting = false
                            leaving[0] = null
                        },
                        modifier =
                            Modifier.swipeToSwitch(
                                enabled = bubble != null && selectedChip != null,
                                pull = pull,
                            ) { towardsEnd ->
                                currentSelectRelative(if (towardsEnd == (endSign > 0)) -1 else 1)
                            },
                    ) { acceptingTap ->
                        StatusBarDynamicIslandChip(
                            viewModel = chip,
                            pageCount = 1,
                            cutoutSpec = cutoutSpec,
                            onChipBoundsChanged = { bounds ->
                                // The shift onto the camera is applied after the first layout.
                                anchorBounds =
                                    if (cameraCenterX == null) bounds
                                    else bounds.translate(cameraCenterX - bounds.center.x, 0f)
                            },
                            onTap = { if (acceptingTap && selectedChip != null) chip.showPopup() },
                            cos = true,
                        )
                    }
                    if (bubble != null) {
                        Spacer(Modifier.width(DynamicIslandCompanionGap))
                        CosIslandBubble(
                            chip = bubble,
                            visible = bubbleShown,
                            diameter = bubbleDiameter,
                            endSign = endSign,
                            pull = { pull.value },
                            modifier = Modifier.zIndex(-1f),
                        ) {
                            companionChipBounds = it
                        }
                    }
                }
            }
        } else if (selectedChip != null) {
            AnimatedContent(
                targetState = selectedChip.chipId,
                transitionSpec = {
                    if (targetState == initialState) {
                        fadeIn(animationSpec = tween(150)) togetherWith
                            fadeOut(animationSpec = tween(150))
                    } else {
                        val slideDirection =
                            if (
                                order.ring.indexOf(targetState) >
                                    order.ring.indexOf(initialState)
                            ) {
                                1
                            } else {
                                -1
                            }
                        (slideInHorizontally(
                            animationSpec = tween(220),
                            initialOffsetX = { fullWidth -> slideDirection * fullWidth / 2 },
                        ) + fadeIn(animationSpec = tween(180))) togetherWith
                            (slideOutHorizontally(
                                animationSpec = tween(200),
                                targetOffsetX = { fullWidth -> -slideDirection * fullWidth / 3 },
                            ) + fadeOut(animationSpec = tween(140)))
                    }
                },
                label = "dynamic_island_chip",
            ) { chipId ->
                val chip = chips.firstOrNull { it.chipId == chipId } ?: return@AnimatedContent
                // The gesture handler below keeps running across recompositions, so it reads the
                // latest pager state. Otherwise a swipe pages through a list that has since
                // changed.
                val currentSelectRelative by rememberUpdatedState { direction: Int -> selectRelative(direction) }
                var horizontalDragPx by remember(chipId, orderedChips.size) { mutableFloatStateOf(0f) }
                val thresholdPx = with(LocalDensity.current) { 36.dp.toPx() }

                ProvideDynamicIslandPillTurns(sideEdge?.quarterTurns ?: 0) {
                    StatusBarDynamicIslandChip(
                        viewModel = chip,
                        pageCount = orderedChips.size,
                        pageIndex = order.ring.indexOf(chipId).coerceAtLeast(0),
                        onNextPage = { selectRelative(1) },
                        cutoutSpec = cutoutSpec,
                        onChipBoundsChanged = { bounds -> anchorBounds = bounds },
                        modifier =
                            Modifier.pointerInput(orderedChips.size, chip.chipId) {
                                detectHorizontalDragGestures(
                                    onDragEnd = {
                                        when {
                                            horizontalDragPx <= -thresholdPx -> currentSelectRelative(1)
                                            horizontalDragPx >= thresholdPx -> currentSelectRelative(-1)
                                        }
                                        horizontalDragPx = 0f
                                    },
                                    onDragCancel = { horizontalDragPx = 0f },
                                    onHorizontalDrag = { change, dragAmount ->
                                        horizontalDragPx += dragAmount
                                        if (orderedChips.size > 1 && abs(horizontalDragPx) > 8f) {
                                            change.consume()
                                        }
                                    },
                                )
                            },
                        onTap = {
                            if (chip.isPopupShown) chip.hidePopup() else chip.showPopup()
                        },
                    )
                }
            }
        }

        popupAnchorChip?.let { anchoredChip ->
            // A new anchor is held when the bubble the card came from is gone.
            val heldBounds =
                key(peekOriginBounds != null) {
                    rememberHeldIslandBounds(peekOriginBounds ?: anchorBounds, held = true)
                }
            // The first bounds can be those of the chip before, so a card that closes takes the
            // width that the island has by then.
            val popupBounds =
                anchorBounds?.takeIf {
                    cos &&
                        !popupVisible &&
                        peekOriginBounds == null &&
                        heldBounds != null &&
                        abs(it.top - heldBounds.top) < 1f &&
                        abs(it.center.x - heldBounds.center.x) < 1f
                } ?: heldBounds
            StatusBarPopup(
                viewModel = anchoredChip,
                isVisible = popupVisible,
                chipBoundsInScreen = popupBounds,
                anchorCenterX = cameraCenterX,
                sideEdge = sideEdge,
                cos = cos,
                stackedChips = if (stacked) stackChips else null,
                onCardUsed = { card ->
                    // The player can be used from the bubble without taking the island.
                    if (card.chipId != QuickActionChipId.MediaControl) {
                        savedOrder = order.select(card.chipId)
                    }
                },
                appHandleBounds = appHandleBounds,
                onShellCovered = { popupCoversShell = it },
                onHidden = {
                    popupCoversShell = false
                    popupAnchorChip = null
                    peekOriginBounds = null
                    stacked = false
                },
            )
        }
    }
}

/**
 * The round bubble beside the COS island: the player artwork or the next task, as on iOS. When the
 * island switches, its old chip comes out into the bubble and the one in the bubble goes in.
 */
@Composable
private fun CosIslandBubble(
    chip: QuickActionChipModel.PopupChip,
    visible: Boolean,
    diameter: Dp,
    endSign: Int,
    pull: () -> Float,
    modifier: Modifier = Modifier,
    onBoundsChanged: (Rect) -> Unit,
) {
    val view = LocalView.current
    val currentId by rememberUpdatedState(chip.chipId)
    // The status bar can be lower than the island, which draws past it, and so does the bubble.
    Box(
        modifier
            .requiredSize(diameter)
            // Where it rests, whatever moves in it.
            .onGloballyPositioned { onBoundsChanged(it.boundsInScreen(view)) }
            .graphicsLayer { translationX = pull() },
        contentAlignment = Alignment.Center,
    ) {
        AnimatedVisibility(
            visible = visible,
            enter = scaleIn(tween(300, easing = CosIsland.Move), initialScale = 0.3f) + fadeIn(tween(200)),
            exit = scaleOut(tween(220, easing = CosIsland.Move), targetScale = 0.3f) + fadeOut(tween(150)),
        ) {
            AnimatedContent(
                targetState = chip,
                contentKey = { it.chipId },
                transitionSpec = {
                    val enter =
                        slideInHorizontally(tween(400, 120, CosIsland.Move)) { -it * endSign } +
                            fadeIn(tween(200, 120))
                    val exit =
                        slideOutHorizontally(tween(240, easing = CosIsland.Move)) {
                            -it * endSign
                        } + scaleOut(tween(240, easing = CosIsland.Move), 0.6f) + fadeOut(tween(160, 60))
                    ContentTransform(enter, exit, sizeTransform = null)
                },
                label = "dynamic_island_bubble",
            ) { shown ->
                CompanionChip(
                    viewModel = shown,
                    diameter = diameter,
                    onTap = { if (shown.chipId == currentId) shown.showPopup() },
                )
            }
        }
    }
}

private const val TABLET_MIN_WIDTH_DP = 600
private val AppHandleGap = 8.dp

/** Whether the island steps aside for app handles: tablets only, phones keep their layout. */
@Composable
internal fun dynamicIslandAvoidsAppHandles(): Boolean =
    LocalConfiguration.current.smallestScreenWidthDp >= TABLET_MIN_WIDTH_DP

/**
 * How far to move an island at [island] so it clears every app handle it overlaps, stepping
 * towards the end side and leaving [gapPx] between them. Zero when nothing overlaps.
 */
private fun appHandleClearance(
    island: Rect,
    appHandles: List<android.graphics.Rect>,
    gapPx: Float,
    isRtl: Boolean,
): Float {
    if (island.width <= 0f) return 0f
    var left = island.left
    repeat(appHandles.size) {
        val hit =
            appHandles.firstOrNull {
                !it.isEmpty &&
                    it.left < left + island.width &&
                    it.right > left &&
                    it.top < island.bottom &&
                    it.bottom > island.top
            } ?: return left - island.left
        left = if (isRtl) hit.left - gapPx - island.width else hit.right + gapPx
    }
    return left - island.left
}

/** Where the swiped-away island was: a sideways swipe brings it back, a pull down opens the shade. */
@Composable
private fun SwipeToRestoreArea(onRestore: () -> Unit) {
    val slopPx = with(LocalDensity.current) { 24.dp.toPx() }
    val restore by rememberUpdatedState(onRestore)
    Box(
        Modifier.size(width = RestoreAreaWidth, height = RestoreAreaHeight).pointerInput(Unit) {
            var dragged = 0f
            var restored = false
            detectHorizontalDragGestures(
                onDragStart = {
                    dragged = 0f
                    restored = false
                },
                onHorizontalDrag = { change, amount ->
                    change.consume()
                    dragged += amount
                    if (!restored && abs(dragged) >= slopPx) {
                        restored = true
                        restore()
                    }
                },
            )
        }
    )
}

private val RestoreAreaWidth = 120.dp
private val RestoreAreaHeight = 32.dp

/**
 * Switches the island once a sideways swipe gets far or fast enough. Until then [pull] follows the
 * finger a little. Up and down is left to the shade.
 */
@Composable
private fun Modifier.swipeToSwitch(
    enabled: Boolean,
    pull: Animatable<Float, AnimationVector1D>,
    onSwitch: (towardsRight: Boolean) -> Unit,
): Modifier {
    val scope = rememberCoroutineScope()
    val currentEnabled by rememberUpdatedState(enabled)
    val currentOnSwitch by rememberUpdatedState(onSwitch)
    return pointerInput(Unit) {
        val distance = SwitchDistance.toPx()
        val flingDistance = SwitchFlingDistance.toPx()
        val flingVelocity = SwitchFlingVelocity.toPx()
        val tracker = VelocityTracker()
        var dragged = 0f
        var switched = false
        fun release() {
            scope.launch { pull.animateTo(0f, tween(300, easing = CosIsland.Move)) }
        }
        fun switch() {
            switched = true
            currentOnSwitch(dragged > 0f)
            release()
        }
        detectHorizontalDragGestures(
            onDragStart = {
                dragged = 0f
                switched = false
                tracker.resetTracking()
            },
            onDragEnd = {
                val velocity = tracker.calculateVelocity().x
                val flung =
                    abs(velocity) >= flingVelocity &&
                        abs(dragged) >= flingDistance &&
                        sign(velocity) == sign(dragged)
                if (!switched && currentEnabled && flung) switch() else release()
            },
            onDragCancel = { release() },
        ) { change, amount ->
            change.consume()
            tracker.addPosition(change.uptimeMillis, change.position)
            dragged += amount
            if (!switched && currentEnabled) {
                if (abs(dragged) >= distance) {
                    switch()
                } else {
                    scope.launch { pull.snapTo(dragged * SwitchPull) }
                }
            }
        }
    }
}

private val SwitchDistance = 30.dp
private val SwitchFlingDistance = 8.dp
private val SwitchFlingVelocity = 250.dp
private const val SwitchPull = 0.4f

internal fun QuickActionChipModel.PopupChip.isCallChip(): Boolean =
    (popupContent as? PopupContentModel.SystemEvent)?.kind == SystemEventKind.Call
