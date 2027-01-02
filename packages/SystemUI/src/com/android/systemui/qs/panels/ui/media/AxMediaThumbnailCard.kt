// SPDX-License-Identifier: Apache-2.0

package com.android.systemui.qs.panels.ui.media

import android.text.format.DateUtils
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.android.systemui.common.shared.model.Icon as IconModel
import com.android.systemui.common.shared.model.asImageBitmap
import com.android.systemui.media.remedia.domain.model.MediaSessionModel
import com.android.systemui.qs.panels.ui.compose.LocalModularQsLook
import com.android.systemui.qs.panels.ui.compose.LocalTileScale
import com.android.systemui.qs.panels.ui.viewmodel.AxMediaViewModel
import com.android.systemui.res.R

/**
 * The media card with the album art in its corner and the output at the other side.
 *
 * @param wide whether the names are beside the art, over a seek bar, and not under it
 */
@Composable
internal fun ThumbnailMediaContent(
    session: MediaSessionModel?,
    viewModel: AxMediaViewModel,
    colors: AxMediaColors,
    interactive: Boolean,
    wide: Boolean,
    maxActions: Int,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val cardHeight = maxHeight
        val fullScale = thumbnailScale()
        // The card of other styles keeps the font of the system.
        val family =
            if (LocalModularQsLook.current.mediaThumbnailScale == null) null
            else MaterialTheme.typography.titleSmall.fontFamily
        val sizes =
            remember(fullScale, wide, cardHeight, family) {
                // Everything is larger only as far as it fits in the height.
                val fitting = cardHeight / if (wide) WideContentHeight else ContentHeight
                ThumbnailSizes(minOf(fullScale, maxOf(fitting, 1f)), family)
            }
        // The seek bar needs its height more than the art does in a low card.
        val artSize =
            if (wide) {
                (maxHeight - sizes.edge - SeekRowHeight - sizes.actionsHeight)
                    .coerceIn(24.dp, sizes.art)
            } else {
                sizes.art
            }
        MediaThumbnail(
            session = session,
            // Art that fills the card is not in its corner as well.
            appIcon = LocalModularQsLook.current.mediaArtFill,
            tint = colors.foreground,
            sizes = sizes,
            modifier = Modifier.padding(start = sizes.edge, top = sizes.edge).size(artSize),
        )
        MediaOutputChip(
            session = session,
            viewModel = viewModel,
            colors = colors,
            interactive = interactive,
            showLabel = false,
            compact = false,
            plain = true,
            plainIconSize = sizes.icon,
            modifier =
                Modifier.align(Alignment.TopEnd)
                    .padding(top = sizes.touchInset, end = sizes.touchInset),
        )
        if (wide) {
            Box(
                contentAlignment = Alignment.CenterStart,
                modifier =
                    Modifier.fillMaxWidth()
                        .padding(
                            start = sizes.edge + artSize + sizes.edge,
                            top = sizes.edge,
                            end = sizes.edge + sizes.icon + 8.dp,
                        )
                        .height(artSize),
            ) {
                MediaNames(session, colors, sizes)
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier =
                    Modifier.fillMaxSize()
                        .padding(top = sizes.edge + artSize, bottom = sizes.actionsHeight),
            ) {
                SeekRow(session, viewModel, colors, interactive, sizes)
            }
        } else {
            Box(
                contentAlignment = Alignment.CenterStart,
                modifier =
                    Modifier.fillMaxSize()
                        .padding(
                            start = sizes.edge,
                            top = sizes.edge + artSize + sizes.nameGap,
                            end = 8.dp,
                            bottom = sizes.actionsHeight + sizes.nameGap,
                        ),
            ) {
                MediaNames(session, colors, sizes)
            }
        }
        val canPlay = session != null
        // Less than the touch target where three do not fit side by side.
        val actionWidth = (maxWidth - sizes.touchInset * 2) / maxActions
        CompositionLocalProvider(LocalMediaActionMinWidth provides minOf(48.dp, actionWidth)) {
            MediaControls(
                session = session,
                viewModel = viewModel,
                colors =
                    if (canPlay) colors
                    else colors.copy(foreground = colors.foreground.copy(alpha = SecondaryAlpha)),
                interactive = interactive,
                actionSize = minOf(40.dp, actionWidth),
                maxActions = maxActions,
                arrangement = if (wide) Arrangement.SpaceEvenly else Arrangement.SpaceBetween,
                actionIconSize = sizes.actionIcon,
                modifier =
                    Modifier.align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = sizes.touchInset)
                        .padding(bottom = sizes.actionsInset),
            )
        }
    }
}

@Composable
private fun MediaNames(
    session: MediaSessionModel?,
    colors: AxMediaColors,
    sizes: ThumbnailSizes,
) {
    val title = session?.title?.takeIf { it.isNotBlank() }
    val subtitle = session?.subtitle.orEmpty()
    val secondary = colors.foreground.copy(alpha = SecondaryAlpha)
    val look = LocalModularQsLook.current
    // Large text can be higher than the art, but there is room above and below it.
    Column(Modifier.fillMaxWidth().wrapContentHeight(unbounded = true)) {
        AnimatedMediaText(
            text = title ?: stringResource(R.string.qs_media_tile_idle),
            color = if (session != null) colors.foreground else secondary,
            style = look.mediaTitleStyle ?: sizes.titleStyle,
            textAlign = TextAlign.Start,
            marquee = false,
            modifier = Modifier.fillMaxWidth(),
        )
        if (subtitle.isNotEmpty()) {
            AnimatedMediaText(
                text = subtitle,
                color = secondary,
                style = look.mediaSubtitleStyle ?: sizes.subtitleStyle,
                textAlign = TextAlign.Start,
                marquee = false,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** The seek bar between the time that has passed and the length. */
@Composable
private fun SeekRow(
    session: MediaSessionModel?,
    viewModel: AxMediaViewModel,
    colors: AxMediaColors,
    interactive: Boolean,
    sizes: ThumbnailSizes,
) {
    val durationMs = session?.durationMs?.coerceAtLeast(0L) ?: 0L
    val elapsedMs = ((session?.let(viewModel::progress) ?: 0f) * durationMs).toLong()
    val secondary = colors.foreground.copy(alpha = SecondaryAlpha)
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(horizontal = sizes.edge),
        ) {
            Text(DateUtils.formatElapsedTime(elapsedMs / 1000L), color = secondary, style = sizes.timeStyle)
            MediaSeekBar(
                session = session,
                viewModel = viewModel,
                colors = colors,
                dense = false,
                interactive = interactive,
                thumb = false,
                modifier = Modifier.weight(1f),
            )
            Text(DateUtils.formatElapsedTime(durationMs / 1000L), color = secondary, style = sizes.timeStyle)
        }
    }
}

/** The album art or the icon of the app, or a note, on a faint tile. */
@Composable
private fun MediaThumbnail(
    session: MediaSessionModel?,
    appIcon: Boolean,
    tint: Color,
    sizes: ThumbnailSizes,
    modifier: Modifier,
) {
    val artwork = session?.background?.takeUnless { appIcon }
    val bitmap = remember(artwork) { (artwork as? IconModel.Loaded)?.asImageBitmap() }
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.clip(sizes.artShape).background(tint.copy(alpha = 0.12f)),
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else if (appIcon && session != null) {
            MediaAppIcon(session = session, size = sizes.icon, tint = tint)
        } else {
            Icon(
                painter = painterResource(R.drawable.ic_music_note),
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(sizes.icon),
            )
        }
    }
}

/** The sizes of what is in the card, [scale] times as large as it is made. */
@Immutable
private class ThumbnailSizes(scale: Float, family: FontFamily?) {
    val edge = 14.dp * scale
    val art = 42.dp * scale
    val artShape = RoundedCornerShape(13.dp * scale)
    val icon = 24.dp * scale
    val nameGap = 4.dp * scale
    val actionsHeight = 36.dp * scale
    /** The icons of the actions, null for what goes with their touch targets. */
    val actionIcon = icon.takeIf { scale != 1f }
    /** The icons are as far from the edges as the art, in the middle of touch targets of 48dp. */
    val touchInset = (edge - (TouchTarget - icon) / 2).coerceAtLeast(0.dp)
    val actionsInset = (actionsHeight - icon - (TouchTarget - icon) / 2).coerceAtLeast(0.dp)
    val titleStyle =
        TextStyle(fontSize = 14.sp * scale, lineHeight = 19.sp * scale, fontFamily = family)
    val subtitleStyle =
        TextStyle(fontSize = 12.sp * scale, lineHeight = 16.sp * scale, fontFamily = family)
    val timeStyle =
        TextStyle(
            fontSize = 12.sp * scale,
            fontFeatureSettings = "tnum",
            fontFamily = family,
        )
}

/** How much larger the content of the card is than it is made, where there is room for it. */
@Composable
@ReadOnlyComposable
private fun thumbnailScale(): Float =
    LocalModularQsLook.current.mediaThumbnailScale?.let { it * LocalTileScale.current } ?: 1f

/** The middle of the album art, which the light of a new one comes from. */
@Composable
@ReadOnlyComposable
internal fun thumbnailCenter(): Dp = (14.dp + 42.dp / 2) * thumbnailScale()

private val TouchTarget = 48.dp
private val SeekRowHeight = 32.dp

/** What the content needs at its own size, with the art over the names or beside them. */
private val ContentHeight = 136.dp
private val WideContentHeight = 124.dp

private const val SecondaryAlpha = 0.55f
