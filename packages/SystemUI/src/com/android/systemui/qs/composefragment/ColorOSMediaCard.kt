/*
 * SPDX-FileCopyrightText: MiraCLO
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.composefragment

import android.app.PendingIntent
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.core.graphics.drawable.toBitmap
import com.android.systemui.cos.cosMediaLight
import com.android.systemui.media.controls.domain.pipeline.MediaDataManager
import com.android.systemui.media.controls.shared.MediaControlDrawables
import com.android.systemui.media.controls.shared.model.MediaAction
import com.android.systemui.media.controls.shared.model.MediaData
import com.android.systemui.res.R
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * keeps the media sessions shown in the ColorOS-style QS media slot.
 *
 * Fed by [MediaDataManager], which is the media pipeline in both the legacy (view) and the compose
 * media modes, so it works whichever one the device uses (some builds still use the legacy one).
 */
class ColorOSMediaSessions : MediaDataManager.Listener {
    private val entries = mutableStateMapOf<String, MediaData>()

    /** The session to show: a playing one first, otherwise the latest active one. */
    val current: MediaData?
        get() {
            val active = entries.values.filter { it.active }
            return active.lastOrNull { it.isPlaying == true } ?: active.lastOrNull()
        }

    val resumeAction: Runnable?
        get() =
            entries.values
                .filter { it.resumption && it.resumeAction != null }
                .maxByOrNull { it.lastActive }
                ?.resumeAction

    override fun onMediaDataLoaded(
        key: String,
        oldKey: String?,
        data: MediaData,
        immediately: Boolean,
    ) {
        if (oldKey != null && oldKey != key) entries.remove(oldKey)
        // Re-insert so the most recently updated session is last.
        entries.remove(key)
        entries[key] = data
    }

    override fun onMediaDataRemoved(key: String, userInitiated: Boolean) {
        entries.remove(key)
    }
}

@Composable
internal fun rememberColorOSMediaArtwork(icon: android.graphics.drawable.Icon?): State<ImageBitmap?> =
    key(icon) {
        val context = LocalContext.current
        produceState<ImageBitmap?>(initialValue = null) {
            value = icon?.let {
                withContext(Dispatchers.IO) {
                    runCatching { it.loadDrawable(context)?.toBitmap()?.asImageBitmap() }.getOrNull()
                }
            }
        }
    }

internal val LocalWideMedia = staticCompositionLocalOf { false }

private val ColorOSMediaArtSize = 50.dp
private val ColorOSMediaArtShape = RoundedCornerShape(10.dp)
private val ColorOSMediaButtonSize = 44.dp
private val ColorOSMediaOutputIconSize = 24.dp

/** The headphones of the output button are larger than its other icons, like in ColorOS. */
private val ColorOSMediaHeadphonesIconSize = 32.dp

/** The icon of the device the sound goes to, when it is not headphones. */
private val ColorOSMediaDeviceIconSize = 26.dp

/**
 * How much larger the text of the idle card is than the title style it is set in. The playing
 * card keeps its own title and artist sizes, only the idle text is scaled.
 */
private const val ColorOSIdleTextScale = 1.16f

/** The icon of the app in the top left while the art fills the card, as big as the output one. */
private val ColorOSMediaAppIconSize = ColorOSMediaOutputIconSize

/** Corner radius of the glass slot the card sits on, which the light along its edge follows. */
private val ColorOSMediaLightCorner = 32.dp

/** Colour of the text and icons of the card while the album art fills it. */
private val ColorOSMediaOnArt = Color.White

/** Darkening of the album art behind the text and the controls, from the top to the bottom. */
private const val ColorOSMediaScrimTop = 0.25f
private const val ColorOSMediaScrimBottom = 0.60f

/** Alpha of a control that cannot be used, like the dimmed glyphs of ColorOS when idle. */
private const val ColorOSMediaDimAlpha = 0.35f

/**
 * Media card for the ColorOS-style Quick Settings (two columns of the tile grid), laid out like
 * ColorOS: album art thumbnail at the top left, output switcher at the top right, title and artist,
 * then previous, play/pause and next in one row. The glass behind it comes from the slot, so the
 * card itself draws no background. Tapping the card opens the media app.
 */
@Composable
internal fun ColorOSMediaCard(
    data: MediaData,
    listening: () -> Boolean,
    onOpen: (PendingIntent) -> Unit,
    onOutputSwitcher: (MediaData) -> Unit,
    modifier: Modifier = Modifier,
    artFill: Boolean = false,
) {
    val context = LocalContext.current
    val artwork by rememberColorOSMediaArtwork(data.artwork)
    val buttons = data.semanticActions
    val playing = data.isPlaying == true
    val connecting =
        buttons?.playOrPause?.rebindId == com.android.internal.R.drawable.progress_small_material
    val outputEnabled = data.device?.enabled != false && !data.resumption
    val deviceIcon = rememberDrawableBitmap(data.device?.icon, ColorOSMediaDeviceIconSize)
    val route =
        if (data.playbackLocation == MediaData.PLAYBACK_LOCAL) {
            rememberColorOSMediaOutput()
        } else {
            ColorOSMediaOutput.Other
        }
    // With the art filling the card the text and icons sit on the art and not on the glass, so they
    // are light whatever the theme is. Without art there is nothing to fill, the thumbnail layout
    // stays.
    val art = artwork
    val artDrawable =
        remember(art) { art?.let { BitmapDrawable(context.resources, it.asAndroidBitmap()) } }
    val fillArt = artFill && art != null
    // The thumbnail is gone while the art fills the card, the icon of the app takes its place.
    val appIcon by
        produceState<Drawable?>(initialValue = null, data.appIcon, fillArt) {
            value =
                data.appIcon?.takeIf { fillArt }?.let { icon ->
                    withContext(Dispatchers.IO) {
                        runCatching { icon.loadDrawable(context) }.getOrNull()
                    }
                }
        }
    val appIconBitmap = rememberDrawableBitmap(appIcon, ColorOSMediaAppIconSize)
    val scheme = MaterialTheme.colorScheme
    val contentScheme =
        if (fillArt) {
            scheme.copy(onSurface = ColorOSMediaOnArt, onSurfaceVariant = ColorOSMediaOnArt)
        } else {
            scheme
        }
    val onSurface = contentScheme.onSurface

    val previousGlyph = painterResource(R.drawable.ic_coloros_media_previous)
    val nextGlyph = painterResource(R.drawable.ic_coloros_media_next)
    val playPauseGlyph =
        painterResource(
            if (playing) R.drawable.ic_coloros_media_pause else R.drawable.ic_coloros_media_play
        )

    // Only the standard previous and next actions get the ColorOS glyphs. The slots can also hold
    // a custom action of the app (like, shuffle, ...), which keeps the icon the app provides.
    val prev = buttons?.prevOrCustom
    val next = buttons?.nextOrCustom
    val prevIsStandard = prev != null && prev.icon === MediaControlDrawables.getPrevIcon(context)
    val nextIsStandard = next != null && next.icon === MediaControlDrawables.getNextIcon(context)

    // The light in the color of the art starts from the thumbnail. With the art over the whole
    // card the art is the light, so it has none.
    val density = LocalDensity.current
    val thumbnailCenter =
        with(density) {
            Offset(
                (16.dp + ColorOSMediaArtSize / 2).toPx(),
                (14.dp + ColorOSMediaArtSize / 2).toPx(),
            )
        }
    Box(
        modifier
            // The sweep goes round the card over the art and the light, when the track changes.
            .colorOSStatusGlow(
                data.song?.toString() to data.artist?.toString(),
                ColorOSMediaLightCorner,
            )
            .then(
                if (fillArt) {
                    Modifier
                } else {
                    Modifier.cosMediaLight(artDrawable, ColorOSMediaLightCorner, thumbnailCenter)
                }
            )
    ) {
        if (fillArt && art != null) {
            Image(
                bitmap = art,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
            // Keeps the text and the controls readable over bright art.
            Box(
                Modifier.matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color.Black.copy(alpha = ColorOSMediaScrimTop),
                                Color.Black.copy(alpha = ColorOSMediaScrimBottom),
                            )
                        )
                    )
            )
        }
        MaterialTheme(colorScheme = contentScheme) {
            ColorOSMediaLayout(
                modifier = Modifier.fillMaxSize(),
                showThumbnail = !fillArt,
                appIcon = appIconBitmap.takeIf { fillArt },
                description = listOfNotNull(data.song, data.artist, data.app).joinToString(", "),
                onClick = data.clickIntent?.let { intent -> { onOpen(intent) } },
                thumbnail = {
                    val bitmap = artwork
                    if (bitmap != null) {
                        Image(
                            bitmap = bitmap,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        ColorOSMediaNoteTile()
                    }
                },
                output = {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier =
                            Modifier.size(ColorOSMediaButtonSize)
                                .clip(CircleShape)
                                .clickable(enabled = outputEnabled) { onOutputSwitcher(data) }
                                .semantics {
                                    contentDescription = data.device?.name?.toString().orEmpty()
                                },
                    ) {
                        val tint =
                            onSurface.copy(alpha = if (outputEnabled) 1f else ColorOSMediaDimAlpha)
                        if (route == ColorOSMediaOutput.Wired || route == ColorOSMediaOutput.Bluetooth) {
                            Icon(
                                painter =
                                painterResource(
                                    if (route == ColorOSMediaOutput.Bluetooth) {
                                        R.drawable.ic_volume_media_bt
                                    } else {
                                        R.drawable.ic_coloros_volume_headphones
                                    },
                                ),
                                contentDescription = null,
                                tint = tint,
                                modifier = Modifier.size(ColorOSMediaHeadphonesIconSize),
                            )
                        } else if (deviceIcon != null) {
                            Icon(
                                bitmap = deviceIcon,
                                contentDescription = null,
                                tint = tint,
                                modifier = Modifier.size(ColorOSMediaDeviceIconSize),
                            )
                        } else {
                            Icon(
                                painter = painterResource(R.drawable.ic_media_home_devices),
                                contentDescription = null,
                                tint = tint,
                                modifier = Modifier.size(ColorOSMediaDeviceIconSize),
                            )
                        }
                    }
                },
                title = data.song?.toString().orEmpty(),
                subtitle = data.artist?.toString().orEmpty(),
                seek = {
                    if (listening()) SessionSeekBar(data, wave = false, inline = true)
                },
                controls = {
                    ColorOSMediaButton(
                        action = prev,
                        glyph = if (prevIsStandard) previousGlyph else null,
                        iconSize = 22.dp,
                    )
                    key(data.instanceId, data.token) {
                        ColorOSMediaButton(
                            action = buttons?.playOrPause,
                            glyph = playPauseGlyph,
                            iconSize = 26.dp,
                            loading = connecting && listening(),
                            playing = playing.takeIf { listening() && !connecting },
                        )
                    }
                    ColorOSMediaButton(
                        action = next,
                        glyph = if (nextIsStandard) nextGlyph else null,
                        iconSize = 22.dp,
                    )
                },
            )
        }
    }
}

/**
 * The media card of the ColorOS-style Quick Settings while nothing is playing: the same layout as
 * the playing card, with a placeholder tile, the cast icon and dimmed controls, like ColorOS.
 */
@Composable
internal fun ColorOSIdleMediaCard(modifier: Modifier = Modifier) {
    val onSurface = MaterialTheme.colorScheme.onSurface
    ColorOSMediaLayout(
        modifier = modifier,
        description = stringResource(R.string.qs_coloros_no_media),
        onClick = null,
        thumbnail = { ColorOSMediaNoteTile() },
        output = {
            Box(Modifier.size(ColorOSMediaButtonSize), contentAlignment = Alignment.Center) {
                Icon(
                    painter = painterResource(R.drawable.ic_coloros_media_output),
                    contentDescription = null,
                    tint = onSurface,
                    modifier = Modifier.size(ColorOSMediaOutputIconSize),
                )
            }
        },
        title = null,
        subtitle = stringResource(R.string.qs_coloros_no_media),
        controls = {
            ColorOSMediaButton(
                action = null,
                glyph = painterResource(R.drawable.ic_coloros_media_previous),
                iconSize = 22.dp,
            )
            ColorOSMediaButton(
                action = null,
                glyph = painterResource(R.drawable.ic_coloros_media_play),
                iconSize = 26.dp,
            )
            ColorOSMediaButton(
                action = null,
                glyph = painterResource(R.drawable.ic_coloros_media_next),
                iconSize = 22.dp,
            )
        },
    )
}

/**
 * Layout shared by the playing and the idle card. [title] is skipped when null, so the idle text
 * sits on the artist line. The top left corner holds the thumbnail, or with [showThumbnail] off the
 * [appIcon], if there is one.
 */
@Composable
private fun ColorOSMediaLayout(
    modifier: Modifier,
    showThumbnail: Boolean = true,
    appIcon: ImageBitmap? = null,
    description: String,
    onClick: (() -> Unit)?,
    thumbnail: @Composable () -> Unit,
    output: @Composable () -> Unit,
    title: String?,
    subtitle: String,
    seek: @Composable () -> Unit = {},
    controls: @Composable () -> Unit,
) {
    val onSurface = MaterialTheme.colorScheme.onSurface
    val wide = LocalWideMedia.current
    Box(modifier) {
        Column(
            modifier =
                Modifier.fillMaxSize()
                    .clickable(enabled = onClick != null) { onClick?.invoke() }
                    .semantics { contentDescription = description }
                    // Side insets are applied per item: the controls sit closer to the edges
                    // than the text, and the row ends 3dp above the bottom like ColorOS.
                    .padding(top = 14.dp, bottom = 3.dp)
        ) {
            val textInset = Modifier.padding(start = 16.dp, end = 12.dp)
            if (wide) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 52.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (showThumbnail) {
                        Box(Modifier.size(ColorOSMediaArtSize).clip(ColorOSMediaArtShape)) {
                            thumbnail()
                        }
                    } else if (appIcon != null) {
                        Icon(
                            bitmap = appIcon,
                            contentDescription = null,
                            tint = onSurface,
                            modifier = Modifier.size(ColorOSMediaAppIconSize),
                        )
                    }
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        MediaTrackLabels(title, subtitle, Modifier)
                    }
                }
                Spacer(Modifier.weight(1f))
                Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) { seek() }
            } else if (showThumbnail) {
                Box(
                    Modifier.padding(start = 16.dp)
                        .size(ColorOSMediaArtSize)
                        .clip(ColorOSMediaArtShape)
                ) {
                    thumbnail()
                }
            } else if (appIcon != null) {
                Icon(
                    bitmap = appIcon,
                    contentDescription = null,
                    tint = onSurface,
                    modifier = Modifier.padding(start = 16.dp).size(ColorOSMediaAppIconSize),
                )
            }
            if (!wide) {
                Spacer(Modifier.weight(1f))
                MediaTrackLabels(title, subtitle, textInset)
            }
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                // 44dp targets with 5dp inset: the prev/next icons are centred 27dp from the edges.
                modifier = Modifier.fillMaxWidth().padding(start = 5.dp, end = 5.dp, top = 2.dp),
            ) {
                controls()
            }
        }
        // The output button is centred 26dp below the top and 27dp from the right edge.
        Box(Modifier.align(Alignment.TopEnd).padding(top = 4.dp, end = 5.dp)) { output() }
    }
}

@Composable
private fun MediaTrackLabels(title: String?, subtitle: String, textInset: Modifier) {
    val onSurface = MaterialTheme.colorScheme.onSurface
    if (title != null) {
        Text(
            text = title,
            modifier = textInset,
            color = onSurface,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
    Text(
        text = subtitle,
        modifier = textInset,
        color =
        if (title != null) {
            onSurface.copy(alpha = 0.75f)
        } else {
            onSurface.copy(alpha = 0.5f)
        },
        style =
        if (title != null) {
            MaterialTheme.typography.bodySmall
        } else {
            MaterialTheme.typography.titleSmall.scaled(ColorOSIdleTextScale)
        },
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/** This style with the font size and the line height multiplied by [factor]. */
private fun TextStyle.scaled(factor: Float): TextStyle =
    copy(
        fontSize = if (fontSize.isSpecified) fontSize * factor else fontSize,
        lineHeight = if (lineHeight.isSpecified) lineHeight * factor else lineHeight,
    )

/** Placeholder for the album art: a faint tile with a music note. */
@Composable
private fun ColorOSMediaNoteTile() {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.fillMaxSize().background(Color.White.copy(alpha = 0.12f)),
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_music_note),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
            modifier = Modifier.size(24.dp),
        )
    }
}

// Split the triangle into two pieces that can move apart without touching the action drawable.
@Composable
private fun PlayPauseGlyph(playing: Boolean, tint: Color, iconSize: Dp) {
    val progress by animateFloatAsState(if (playing) 1f else 0f, label = "playPause")
    val path = remember { Path() }
    Canvas(Modifier.size(iconSize)) {
        val t = progress.coerceIn(0f, 1f)
        val height = size.height * 0.34f
        fun piece(left: Float, right: Float, start: Float, end: Float) {
            path.reset()
            path.moveTo(left * size.width, center.y - start * height)
            path.lineTo(right * size.width, center.y - end * height)
            path.lineTo(right * size.width, center.y + end * height)
            path.lineTo(left * size.width, center.y + start * height)
            path.close()
            drawPath(path, tint)
        }
        val middle = (1f + t) / 2
        piece(0.24f, 0.55f - 0.14f * t, 1f, middle)
        piece(0.55f + 0.04f * t, 0.86f - 0.10f * t, middle, t)
    }
}

/**
 * One transport button. Uses [glyph] when given, otherwise the icon of [action] (a custom action
 * of the app). Without a usable action the button is dimmed, and a null [action] with no [glyph]
 * leaves an empty slot, so the other buttons keep their place.
 */
@Composable
private fun ColorOSMediaButton(
    action: MediaAction?,
    glyph: Painter?,
    iconSize: Dp,
    loading: Boolean = false,
    playing: Boolean? = null,
) {
    val enabled = action?.action != null
    val tint = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else ColorOSMediaDimAlpha)
    val actionIcon = rememberDrawableBitmap(if (glyph == null) action?.icon else null, iconSize, actionIcon = true)
    Box(
        contentAlignment = Alignment.Center,
        modifier =
            Modifier.size(ColorOSMediaButtonSize)
                .clip(CircleShape)
                .clickable(enabled = enabled) { action?.action?.run() }
                .semantics { contentDescription = action?.contentDescription?.toString().orEmpty() },
    ) {
        if (loading) {
            ColorOSLoadingDots(MaterialTheme.colorScheme.onSurface)
        } else if (playing != null && enabled) {
            PlayPauseGlyph(playing, tint, iconSize)
        } else if (glyph != null) {
            Icon(
                painter = glyph,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(iconSize),
            )
        } else if (actionIcon != null) {
            Icon(
                bitmap = actionIcon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(iconSize),
            )
        }
    }
}

/** Draw our own pulse so the connecting drawable stays bound to the other player. */
@Composable
private fun ColorOSLoadingDots(color: Color) {
    val transition = rememberInfiniteTransition(label = "mediaLoading")
    val phase by
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 3f,
            animationSpec = infiniteRepeatable(tween(1000, easing = LinearEasing)),
            label = "dotPhase",
        )
    Canvas(Modifier.size(24.dp)) {
        val spacing = size.width / 3
        repeat(3) { index ->
            val distance = abs(phase - index)
            val pulse = (1f - minOf(distance, 3f - distance)).coerceAtLeast(0f)
            drawCircle(
                color = color,
                radius = 3.dp.toPx() * (0.5f + 0.5f * pulse),
                center = Offset(spacing * (index + 0.5f), center.y),
            )
        }
    }
}

/**
 * Returns a static snapshot of a drawable of the media pipeline (an action icon or the output
 * device icon).
 *
 * These [Drawable]s are shared with the stock media player (the QQS/QS player binds the very same
 * instance to its ImageButton), so they must never be handed to a Compose painter.
 * `rememberDrawablePainter` takes over the drawable: it replaces its callback, starts it when it is
 * an [android.graphics.drawable.Animatable] and overwrites its colour filter. For the play/pause
 * AnimatedVectorDrawable that runs the pause to play morph, which left the stock QQS player showing
 * a play glyph while media was playing, and the white filter beat the player's own tint, giving a
 * white icon on its light button.
 *
 * So a private copy is drawn once into a bitmap instead, which shows the icon in its initial,
 * non-animated frame and leaves the original untouched.
 */
@Composable
private fun rememberDrawableBitmap(
    icon: Drawable?,
    size: Dp,
    actionIcon: Boolean = false,
): ImageBitmap? {
    val resources = LocalContext.current.resources
    val sizePx = with(LocalDensity.current) { size.roundToPx() }.coerceAtLeast(1)
    return remember(icon, sizePx, actionIcon) {
        snapshotColorOSMediaDrawable(icon, resources, sizePx, actionIcon)?.asImageBitmap()
    }
}

internal fun snapshotColorOSMediaDrawable(
    source: Drawable?,
    resources: android.content.res.Resources,
    sizePx: Int,
    actionIcon: Boolean,
): android.graphics.Bitmap? = source?.let {
    val copy = it.constantState?.newDrawable(resources)?.mutate() ?: it
    if (actionIcon && copy !== source) {
        copy.state = source.state.filterNot {
            it == -android.R.attr.state_enabled || it == android.R.attr.state_pressed ||
                it == android.R.attr.state_focused || it == android.R.attr.state_hovered
        }.plus(android.R.attr.state_enabled).distinct().toIntArray()
        copy.level = source.level
        copy.alpha = 255
        copy.clearColorFilter()
        copy.setTint(android.graphics.Color.WHITE)
        copy.jumpToCurrentState()
    }
    runCatching {
        val w = copy.intrinsicWidth
        val h = copy.intrinsicHeight
        if (w <= 0 || h <= 0 || w == h) {
            copy.toBitmap(sizePx, sizePx)
        } else {
            // An app's icon need not be square: fit it in the square instead of stretching it.
            val fit = sizePx / maxOf(w, h).toFloat()
            val dw = (w * fit).roundToInt().coerceAtLeast(1)
            val dh = (h * fit).roundToInt().coerceAtLeast(1)
            val bitmap =
                android.graphics.Bitmap.createBitmap(
                    sizePx,
                    sizePx,
                    android.graphics.Bitmap.Config.ARGB_8888,
                )
            val left = (sizePx - dw) / 2
            val top = (sizePx - dh) / 2
            copy.setBounds(left, top, left + dw, top + dh)
            copy.draw(android.graphics.Canvas(bitmap))
            bitmap
        }
    }.getOrNull()
}
