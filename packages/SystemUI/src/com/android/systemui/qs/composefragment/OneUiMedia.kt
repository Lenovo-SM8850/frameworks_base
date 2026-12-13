/*
 * Copyright (C) 2026 The PenguinOS Project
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

package com.android.systemui.qs.composefragment

import android.animation.ValueAnimator
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.android.compose.modifiers.thenIf
import com.android.systemui.cos.LocalCosSeekColor
import com.android.systemui.cos.cosSeekGlow
import com.android.systemui.cos.rememberCosMediaColor
import com.android.systemui.media.remedia.shared.flag.MediaControlsInComposeFlag
import com.android.systemui.media.remedia.ui.compose.LocalLegacyMediaSource
import com.android.systemui.media.remedia.ui.compose.MediaUiBehavior
import com.android.systemui.media.remedia.ui.viewmodel.MediaCardViewModel
import com.android.systemui.media.remedia.ui.viewmodel.MediaNavigationViewModel
import com.android.systemui.media.remedia.ui.viewmodel.MediaSecondaryActionViewModel
import com.android.systemui.media.remedia.ui.viewmodel.MediaViewModel
import com.android.systemui.qs.shared.style.glassRim
import com.android.systemui.res.R
import kotlin.math.PI
import kotlin.math.sin
import com.android.systemui.common.shared.model.Icon as CommonIcon

private val OneUiArtworkCorner = 28.dp
private val OneUiMediaControlSize = 40.dp
private val OneUiPageDotSize = 5.dp

/** The wide media card of the One UI panel, a pager when there is more than one session. */
@Composable
fun OneUiMediaCard(
    viewModelFactory: MediaViewModel.Factory,
    behavior: MediaUiBehavior,
    modifier: Modifier = Modifier,
    interactive: Boolean = true,
    height: Dp? = null,
    empty: @Composable () -> Unit = {},
) {
    CompositionLocalProvider(LocalMediaCardInteractive provides interactive) {
        val mediaCards = rememberStyledMediaCards(viewModelFactory, behavior, "OneUiMediaCard")
        val cards = mediaCards.cards
        // The media host can count a session the cards leave out, so the panel may ask for the
        // card while it has none to show: draw [empty] in its place then.
        if (cards.isEmpty()) {
            empty()
            return@CompositionLocalProvider
        }
        val pagerState = rememberPagerState(pageCount = { cards.size })
        LaunchedEffect(pagerState, cards.size) {
            snapshotFlow { pagerState.settledPage }
                .collect { if (it < cards.size) mediaCards.onCardSelected(it) }
        }
        HorizontalPager(state = pagerState, pageSpacing = PageGap, modifier = modifier) { page ->
            val card = cards[page]
            val seekColor = rememberCosMediaColor((card.background as? CommonIcon.Loaded)?.drawable)
            CompositionLocalProvider(LocalCosSeekColor provides seekColor) {
                OneUiWideMediaCard(
                    card = card,
                    navigation = card.navigation,
                    active = interactive && page == pagerState.currentPage,
                    height = height ?: maxOf(qsModuleHeight(2), 168.dp),
                    dots = { OneUiPageDots(cards.size, pagerState.currentPage) },
                )
            }
        }
    }
}

@Composable
private fun OneUiWideMediaCard(
    card: MediaCardViewModel,
    navigation: MediaNavigationViewModel,
    active: Boolean,
    height: Dp,
    dots: @Composable () -> Unit,
) {
    val shape = RoundedCornerShape(OneUiArtworkCorner)
    MediaCardContainer(card, shape) {
        Row(
            modifier =
                Modifier.fillMaxWidth()
                    .height(height)
                    .clip(shape)
                    .background(glassSurface())
                    .glassRim(shape)
                    .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Artwork(
                card.background,
                Modifier.fillMaxHeight().aspectRatio(1f).clip(RoundedCornerShape(12.dp)),
            )
            Column(
                modifier = Modifier.weight(1f).fillMaxHeight().padding(start = 14.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.Top) {
                    Box(Modifier.weight(1f).padding(end = 8.dp)) { OneUiTrackText(card) }
                    Column(
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        OneUiOutputButton(card)
                        dots()
                    }
                }
                OneUiTransport(card, navigation)
                if (MediaControlsInComposeFlag.isEnabled) {
                    StyledScrubBar(navigation, compact = true, wave = true, active = active)
                } else if (active) {
                    LocalLegacyMediaSource.current?.current?.invoke()?.let {
                        SessionSeekBar(it, wave = true, inline = false)
                    }
                }
            }
        }
    }
}

@Composable
private fun OneUiTrackText(card: MediaCardViewModel) {
    Column {
        Text(
            text = card.title,
            color = MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = card.subtitle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun OneUiTransport(card: MediaCardViewModel, navigation: MediaNavigationViewModel) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MediaControl(
            navigation.left,
            OneUiMediaControlSize,
            iconRes = R.drawable.ic_coloros_media_previous,
        )
        card.playPauseAction?.let { play ->
            play.icon?.let { icon ->
                MediaControl(
                    MediaSecondaryActionViewModel.Action(icon, play.onClick),
                    OneUiMediaControlSize + 4.dp,
                    iconRes = playPauseIcon(play.state),
                )
            }
        }
        MediaControl(
            navigation.right,
            OneUiMediaControlSize,
            iconRes = R.drawable.ic_coloros_media_next,
        )
    }
}

@Composable
private fun OneUiOutputButton(card: MediaCardViewModel) {
    val action = card.outputSwitcherChipButton as? MediaSecondaryActionViewModel.Action ?: return
    Box(
        Modifier.size(OneUiMediaControlSize + 4.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)),
        contentAlignment = Alignment.Center,
    ) {
        MediaControl(action, OneUiMediaControlSize)
    }
}

@Composable
private fun OneUiPageDots(count: Int, current: Int) {
    if (count < 2) return
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(count) { index ->
            Box(
                Modifier.size(OneUiPageDotSize)
                    .clip(CircleShape)
                    .background(
                        MaterialTheme.colorScheme.onSurface.copy(
                            alpha = if (index == current) 0.9f else 0.3f
                        )
                    )
            )
        }
    }
}

@Composable
internal fun StyledScrubBar(
    navigation: MediaNavigationViewModel,
    compact: Boolean = false,
    inline: Boolean = false,
    wave: Boolean = false,
    active: Boolean = true,
) {
    val showing = navigation as? MediaNavigationViewModel.Showing ?: return
    val currentShowing by rememberUpdatedState(showing)
    val interactive = LocalMediaCardInteractive.current
    var touching by remember { mutableStateOf(false) }
    val rest = if (compact) 4.dp else 6.dp
    val thickness by animateDpAsState(if (touching) 10.dp else rest, label = "ScrubBar")
    val scrubbable = active && interactive && showing.onScrubChange != null
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    fun position(x: Float, width: Int): Float {
        val fraction = (x / width.coerceAtLeast(1)).coerceIn(0f, 1f)
        return if (rtl) 1f - fraction else fraction
    }
    val progressText: @Composable () -> Unit = {
        Text(
            text = showing.progressText,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelSmall,
        )
    }
    val durationText: @Composable () -> Unit = {
        Text(
            text = showing.durationText,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelSmall,
        )
    }
    val bar: @Composable (Modifier) -> Unit = { barModifier ->
        Box(
            modifier =
            barModifier
                .height(if (compact) 16.dp else 24.dp)
                .then(
                    if (wave) {
                        Modifier
                    } else {
                        Modifier.cosSeekGlow(showing.progress, showing.isSquiggly, touching)
                    },
                )
                .progressSemantics(showing.progress.coerceIn(0f, 1f))
                .semantics {
                    contentDescription = showing.contentDescription
                    if (scrubbable) {
                        setProgress { value ->
                            currentShowing.onScrubChange?.invoke(value.coerceIn(0f, 1f))
                            currentShowing.onScrubFinished?.invoke(Offset.Zero, true)
                            true
                        }
                    }
                }
                .thenIf(scrubbable) {
                    Modifier.pointerInput(rtl) {
                        detectTapGestures(
                            onPress = {
                                touching = true
                                tryAwaitRelease()
                                touching = false
                            },
                            onTap = {
                                currentShowing.onScrubChange?.invoke(
                                    position(it.x, size.width),
                                )
                                currentShowing.onScrubFinished?.invoke(Offset.Zero, true)
                            },
                        )
                    }
                        .pointerInput(rtl) {
                            var total = Offset.Zero
                            detectHorizontalDragGestures(
                                onDragStart = {
                                    total = Offset.Zero
                                    touching = true
                                },
                                onDragEnd = {
                                    touching = false
                                    currentShowing.onScrubFinished?.invoke(total, true)
                                },
                                onDragCancel = {
                                    touching = false
                                    currentShowing.onScrubFinished?.invoke(Offset.Zero, false)
                                },
                            ) { change, dragAmount ->
                                total += Offset(dragAmount, 0f)
                                currentShowing.onScrubChange?.invoke(
                                    position(change.position.x, size.width),
                                )
                            }
                        }
                },
            contentAlignment = Alignment.Center,
        ) {
            if (wave && active && interactive && showing.isSquiggly && !touching &&
                !showing.isScrubbing && ValueAnimator.areAnimatorsEnabled()
            ) {
                OneUiWave(showing.progress)
            } else {
                Box(Modifier.fillMaxWidth().height(thickness).clip(CircleShape)) {
                    Box(
                        Modifier.fillMaxSize()
                            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.2f)),
                    )
                    Box(
                        Modifier.fillMaxWidth(showing.progress.coerceIn(0f, 1f))
                            .fillMaxHeight()
                            .background(MaterialTheme.colorScheme.onSurface),
                    )
                }
            }
        }
    }
    if (inline) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            progressText()
            bar(Modifier.weight(1f))
            durationText()
        }
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(if (compact) 0.dp else 4.dp)) {
        bar(Modifier.fillMaxWidth())
        Row(modifier = Modifier.fillMaxWidth()) {
            progressText()
            Spacer(Modifier.weight(1f))
            durationText()
        }
    }
}

@Composable
private fun OneUiWave(progress: Float) {
    val seed = LocalCosSeekColor.current
    val ink = MaterialTheme.colorScheme.onSurface
    val color = if (seed == 0) ink else lerp(Color(seed), ink, 0.26f)
    val path = remember { Path() }
    val phase =
        rememberInfiniteTransition(label = "playback")
            .animateFloat(
                initialValue = 0f,
                targetValue = (2 * PI).toFloat(),
                animationSpec = infiniteRepeatable(tween(1600, easing = LinearEasing)),
                label = "wave",
            )
    Canvas(Modifier.fillMaxSize()) {
        val end = size.width * progress.coerceIn(0f, 1f)
        val y = center.y
        val angle = phase.value
        val wavelength = 26.dp.toPx()
        val amplitude = minOf(3.dp.toPx(), y / 2)
        val steps = (end / 1.5.dp.toPx()).toInt().coerceAtLeast(1)
        val direction = if (layoutDirection == LayoutDirection.Rtl) -1f else 1f
        scale(direction, 1f) {
            drawLine(ink.copy(alpha = 0.22f), Offset(end, y), Offset(size.width, y), 3.dp.toPx())
            if (end > 0f) {
                path.reset()
                path.moveTo(0f, y)
                for (step in 1..steps) {
                    val x = end * step / steps
                    val taper = (minOf(x, end - x) / amplitude.coerceAtLeast(1f)).coerceIn(0f, 1f)
                    val wave = sin(x / wavelength * (2 * PI).toFloat() - angle)
                    path.lineTo(x, y + wave * taper * amplitude)
                }
                drawPath(path, color, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round))
            }
            drawCircle(color, 3.dp.toPx(), Offset(end, y))
        }
    }
}
