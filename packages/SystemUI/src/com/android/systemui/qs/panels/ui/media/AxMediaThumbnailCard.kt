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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.android.systemui.common.shared.model.Icon as IconModel
import com.android.systemui.common.shared.model.asImageBitmap
import com.android.systemui.media.remedia.domain.model.MediaSessionModel
import com.android.systemui.qs.panels.ui.compose.LocalModularQsLook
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
        // The seek bar needs its height more than the art does in a low card.
        val artSize =
            if (wide) (maxHeight - EdgePadding - SeekRowHeight - ActionsHeight).coerceIn(24.dp, ArtSize)
            else ArtSize
        MediaThumbnail(
            session = session,
            // Art that fills the card is not in its corner as well.
            appIcon = LocalModularQsLook.current.mediaArtFill,
            tint = colors.foreground,
            modifier = Modifier.padding(start = EdgePadding, top = EdgePadding).size(artSize),
        )
        MediaOutputChip(
            session = session,
            viewModel = viewModel,
            colors = colors,
            interactive = interactive,
            showLabel = false,
            compact = false,
            plain = true,
            modifier = Modifier.align(Alignment.TopEnd).padding(top = TouchInset, end = TouchInset),
        )
        if (wide) {
            Box(
                contentAlignment = Alignment.CenterStart,
                modifier =
                    Modifier.fillMaxWidth()
                        .padding(
                            start = EdgePadding + artSize + EdgePadding,
                            top = EdgePadding,
                            end = EdgePadding + IconSize + 8.dp,
                        )
                        .height(artSize),
            ) {
                MediaNames(session, colors)
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier =
                    Modifier.fillMaxSize().padding(top = EdgePadding + artSize, bottom = ActionsHeight),
            ) {
                SeekRow(session, viewModel, colors, interactive)
            }
        } else {
            Box(
                contentAlignment = Alignment.CenterStart,
                modifier =
                    Modifier.fillMaxSize()
                        .padding(
                            start = EdgePadding,
                            top = EdgePadding + artSize + 4.dp,
                            end = 8.dp,
                            bottom = ActionsHeight + 4.dp,
                        ),
            ) {
                MediaNames(session, colors)
            }
        }
        val canPlay = session != null
        // Less than the touch target where three do not fit side by side.
        val actionWidth = (maxWidth - TouchInset * 2) / maxActions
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
                modifier =
                    Modifier.align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = TouchInset),
            )
        }
    }
}

@Composable
private fun MediaNames(session: MediaSessionModel?, colors: AxMediaColors) {
    val title = session?.title?.takeIf { it.isNotBlank() }
    val subtitle = session?.subtitle.orEmpty()
    val secondary = colors.foreground.copy(alpha = SecondaryAlpha)
    val look = LocalModularQsLook.current
    // Large text can be higher than the art, but there is room above and below it.
    Column(Modifier.fillMaxWidth().wrapContentHeight(unbounded = true)) {
        AnimatedMediaText(
            text = title ?: stringResource(R.string.qs_media_tile_idle),
            color = if (session != null) colors.foreground else secondary,
            style = look.mediaTitleStyle ?: TitleStyle,
            textAlign = TextAlign.Start,
            marquee = false,
            modifier = Modifier.fillMaxWidth(),
        )
        if (subtitle.isNotEmpty()) {
            AnimatedMediaText(
                text = subtitle,
                color = secondary,
                style = look.mediaSubtitleStyle ?: SubtitleStyle,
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
) {
    val durationMs = session?.durationMs?.coerceAtLeast(0L) ?: 0L
    val elapsedMs = ((session?.let(viewModel::progress) ?: 0f) * durationMs).toLong()
    val secondary = colors.foreground.copy(alpha = SecondaryAlpha)
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(horizontal = EdgePadding),
        ) {
            Text(DateUtils.formatElapsedTime(elapsedMs / 1000L), color = secondary, style = TimeStyle)
            MediaSeekBar(
                session = session,
                viewModel = viewModel,
                colors = colors,
                dense = false,
                interactive = interactive,
                thumb = false,
                modifier = Modifier.weight(1f),
            )
            Text(DateUtils.formatElapsedTime(durationMs / 1000L), color = secondary, style = TimeStyle)
        }
    }
}

/** The album art or the icon of the app, or a note, on a faint tile. */
@Composable
private fun MediaThumbnail(
    session: MediaSessionModel?,
    appIcon: Boolean,
    tint: Color,
    modifier: Modifier,
) {
    val artwork = session?.background?.takeUnless { appIcon }
    val bitmap = remember(artwork) { (artwork as? IconModel.Loaded)?.asImageBitmap() }
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.clip(ArtShape).background(tint.copy(alpha = 0.12f)),
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else if (appIcon && session != null) {
            MediaAppIcon(session = session, size = IconSize, tint = tint)
        } else {
            Icon(
                painter = painterResource(R.drawable.ic_music_note),
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(IconSize),
            )
        }
    }
}

private val EdgePadding = 14.dp
private val ArtSize = 42.dp
private val ArtShape = RoundedCornerShape(13.dp)
private val IconSize = 24.dp

/** The icons are as far from the edges as the art, in the middle of touch targets of 48dp. */
private val TouchInset = 2.dp
private val ActionsHeight = 36.dp
private val SeekRowHeight = 32.dp

/** The middle of the album art, which the light of a new one comes from. */
internal val ThumbnailCenter = EdgePadding + ArtSize / 2

private const val SecondaryAlpha = 0.55f
private val TitleStyle = TextStyle(fontSize = 14.sp, lineHeight = 19.sp)
private val SubtitleStyle = TextStyle(fontSize = 12.sp, lineHeight = 16.sp)
private val TimeStyle = TextStyle(fontSize = 12.sp, fontFeatureSettings = "tnum")
