/*
 * Copyright (C) 2026 Evolution X
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.panels.ui.compose

import android.content.res.Configuration
import androidx.annotation.ColorRes
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.DeviceFontFamilyName
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.android.compose.theme.LocalAndroidColorScheme
import com.android.systemui.charging.styles.OneUiFont
import com.android.systemui.cos.inFamily
import com.android.systemui.cos.rememberCosFont
import com.android.systemui.qs.panels.shared.model.AxQsControl
import com.android.systemui.qs.panels.shared.model.AxQsSpan
import com.android.systemui.qs.panels.shared.model.ModularQsStyle
import com.android.systemui.qs.panels.shared.model.NothingQsPalette
import com.android.systemui.qs.panels.ui.compose.infinitegrid.TileColors
import com.android.systemui.qs.shared.style.ColorOsPanelGlass
import com.android.systemui.qs.shared.style.colorOsGlassOn
import com.android.systemui.qs.shared.style.glassBlurRegion
import com.android.systemui.qs.shared.style.glassRim
import com.android.systemui.qs.shared.style.isLightGlass
import com.android.systemui.qs.shared.style.liquidGlassCosStyle
import com.android.systemui.qs.shared.style.shadeGlassControl
import com.android.systemui.qs.shared.style.shadeGlassOn
import com.android.systemui.qs.shared.style.shadeGlassSurface
import com.android.systemui.res.R
import kotlin.math.ceil
import kotlin.math.roundToInt

/** Colors of the modular panel that the Material color scheme has no role for. */
@Immutable
data class ModularQsPalette(
    /** Tiles and controls that are off. */
    val surface: Color,
    /** Tiles that can't be used. */
    val unavailableSurface: Color,
    /** Tiles of one cell that are off, null for [surface]. */
    val smallSurface: Color? = null,
    /** The circle behind the icon of a tile that is off. */
    val chip: Color,
    val active: Color,
    val content: Color,
    val contentOnActive: Color,
    /** The icon of a tile that is off. */
    val offIcon: Color = content,
    /**
     * The circle behind the icon of a tile that can't be used, null for [unavailableSurface]. With
     * a [smallSurface] it is that of such a tile of one cell as well.
     */
    val unavailableChip: Color? = null,
    /** The icon of a tile that can't be used, null for a faint [content]. */
    val unavailableIcon: Color? = null,
    val sliderTrack: Color,
    val sliderFill: Color,
    val sliderIconOnFill: Color,
    val volumeIconOnFill: Color = sliderIconOnFill,
    val sliderIconOnTrack: Color = content,
    /** The alpha that the fill of a slider starts with, unless the slider is almost full. */
    val sliderFillStartAlpha: Float = 1f,
    /** The icon of the brightness slider while automatic brightness is on, null for no change. */
    val autoBrightnessIcon: Color? = null,
    /** The icon of the sound mode that is picked in the ringer control. */
    val ringerIcon: Color = contentOnActive,
    /** Whether the surfaces are Liquid Glass while it is on. */
    val glass: Boolean = false,
    /** A light edge around the surfaces while they aren't Liquid Glass. */
    val rim: Brush? = null,
    /**
     * The color of [surface] without glass while the surfaces are glass on the ColorOS panel, for
     * what has none behind it. Null while they are not.
     */
    val surfaceOffGlass: Color? = null,
    /** The colors of the tiles that don't have the ones of the others while they are on. */
    val tileAccents: Map<String, ModularQsAccent> = emptyMap(),
    /**
     * The colors of the sound mode tile, of the ring mode and of the other modes, where the style
     * draws it lit in every mode. Null where it is on in the ring mode only.
     */
    val soundAccents: Pair<ModularQsAccent, ModularQsAccent>? = null,
    /** The text of wide tiles that are lit as a whole while they are on, null for the others. */
    val litTileText: ModularQsLitTileText? = null,
)

data class ModularQsAccent(val active: Color, val content: Color)

/** Where the actions of the panel are and what they look like. */
enum class ModularQsToolbarLook {
    /** An outlined editor button at the start, the other actions at the end. */
    OUTLINED_EDIT,
    /** The same with a round surface behind each of them. */
    ROUND,
    /** Everything at the end. */
    END,
    /** The name of the panel at the start and everything else at the end. */
    TITLE,
    /** The time and date where the panel has them, then edit, power, settings and user. */
    CLOCK,
}

/** Sizes and shapes of a style, as they are on a phone that is 412dp wide. */
@Immutable
data class ModularQsLook(
    val spacing: Dp,
    /** The space at each side of the grid, as a part of the width of the panel. */
    val sidePaddingFraction: Float,
    val cardCorner: Dp,
    /** The corners of anything that is a capsule in most styles, null for a capsule. */
    val pillCorner: Dp? = null,
    /** The width of a cell for a height of 1. */
    val cellAspect: Float = 1f,
    val pillIconContainer: Dp,
    /** The size of the icon in the circle of a wide tile. */
    val pillIcon: Dp = 24.dp,
    /** The circle around the icon of a tile that is two rows high. */
    val cardIconContainer: Dp = 48.dp,
    /** The part of a small tile that its icon takes. */
    val tileIconFraction: Float = 1f / 3,
    /** The part of its cell that a tile or button of one cell takes. */
    val singleCellFraction: Float = 1f,
    /** Whether a tile or button of one cell is round in a cell that is not square. */
    val roundSingleCells: Boolean = false,
    /** The part of the height of a row that a horizontal slider takes. */
    val sliderHeightFraction: Float = 1f,
    val pillStartPadding: Dp,
    val pillLabelSpacing: Dp = 10.dp,
    /** The icon of a button such as the sound mode, and the one of dark mode, a smaller drawing. */
    val buttonIcon: Dp = 24.dp,
    val darkModeIcon: Dp = buttonIcon,
    /** The part of the width of its bar that the icon of a slider takes, null for a set size. */
    val sliderIconFraction: Float? = null,
    /** How far the middle of that icon is from the start of the bar, as a part of its width. */
    val sliderIconCenter: Float = 0.5f,
    /** The part of its height that the icon of the volume slider takes, null for a set size. */
    val volumeIconFraction: Float? = null,
    /** Whether a small tile has its label under the icon, inside the tile. */
    val labelInTile: Boolean = false,
    /** The label under a tile, which has up to [TILE_LABEL_LINES] lines. */
    val tileLabelHeight: Dp = 28.dp,
    val tileLabelStyle: TextStyle = TextStyle(lineHeight = 14.sp),
    /** The space between rows with labels under the tiles, null for what the labels leave of it. */
    val labelRowGap: Dp? = null,
    /** Whether the fill of a slider ends in the shape of its track instead of a flat edge. */
    val roundSliderFill: Boolean = false,
    /** Whether the played part of the media progress is a wave. */
    val waveProgress: Boolean = false,
    /** Whether the ringer control shows every icon instead of dots. */
    val ringerIcons: Boolean = false,
    val toolbar: ModularQsToolbarLook,
    /** The circles of [com.android.systemui.qs.panels.shared.model.AxQsControl.TILES]. */
    val cardTileSize: Dp = 58.dp,
    /** The part of those circles that their icon takes. */
    val cardTileIconFraction: Float = tileIconFraction,
    val cardTileColumns: Int = 4,
    /** The room between two rows of those circles. */
    val cardTileGap: Dp = 12.dp,
    /** The icons of the sliders and how they follow the level. */
    val sliderIcons: ModularSliderIcons = ModularSliderIcons.STANDARD,
    /** Whether tiles and sliders press, stretch and light up under the finger as on ColorOS. */
    val cosTouch: Boolean = false,
    /** Whether the icons of the tiles play the clips of ColorOS when they are toggled. */
    val tileClips: Boolean = false,
    /** The icons that common tiles and the sound modes have in place of their own. */
    val tileIcons: ModularTileIcons? = null,
    /** Whether the sound mode button is off in silent mode only, not while the phone rings. */
    val soundModeOffWhenSilent: Boolean = false,
    /** Whether the media card is a plain surface with the album art in its corner. */
    val mediaThumbnail: Boolean = false,
    /**
     * How much larger what is in that card is than it is made, on a phone that is 412dp wide. Null
     * to keep its size on every screen.
     */
    val mediaThumbnailScale: Float? = null,
    /** Whether the art fills that card instead, with the icon of the app in the corner. */
    val mediaArtFill: Boolean = false,
    /** Whether the media card names its output at the start and has a button in words for it. */
    val mediaOutputButton: Boolean = false,
    /** The lines the title of a wide tile wraps over before it ends in an ellipsis. */
    val tileTitleLines: Int = 1,
    /** Whether the page dots are all round, with a highlight that follows the swipe. */
    val roundPageDots: Boolean = false,
    /** Whether anything of one cell is a circle where [pillCorner] is for what is wider. */
    val roundCells: Boolean = false,
    /** The size of the icon in a flat slider, null for the usual one. */
    val sliderIconSize: Dp? = null,
    /** The level from which on that icon has its color on the fill, null for where it is. */
    val sliderIconLitLevel: Float? = null,
    /** Whether tiles and sliders press and follow the finger as on HyperOS. */
    val hyperOsTouch: Boolean = false,
    /** The names in the media card with the art in its corner, null for the usual ones. */
    val mediaTitleStyle: TextStyle? = null,
    val mediaSubtitleStyle: TextStyle? = null,
) {
    val pillShape: RoundedCornerShape =
        when {
            pillCorner == null -> RoundedCornerShape(percent = 50)
            roundCells -> roundCellShape(pillCorner)
            else -> RoundedCornerShape(pillCorner)
        }
    val cardShape: RoundedCornerShape = RoundedCornerShape(cardCorner)
}

private val NothingLook =
    ModularQsLook(
        spacing = 22.dp,
        sidePaddingFraction = 0.0777f,
        cardCorner = 20.dp,
        pillIconContainer = 55.dp,
        pillStartPadding = 8.dp,
        toolbar = ModularQsToolbarLook.OUTLINED_EDIT,
    )

private val ColorOsLook =
    ModularQsLook(
        spacing = 16.dp,
        sidePaddingFraction = 0.10f,
        cardCorner = 32.dp,
        pillIconContainer = 48.dp,
        pillIcon = 27.dp,
        cardIconContainer = 48.dp,
        tileIconFraction = 0.45f,
        pillStartPadding = 11.dp,
        pillLabelSpacing = 7.dp,
        tileLabelStyle = TextStyle(fontSize = 12.sp, lineHeight = 14.sp),
        labelRowGap = 0.dp,
        ringerIcons = true,
        toolbar = ModularQsToolbarLook.ROUND,
        sliderIcons = ModularSliderIcons.COLOROS,
        sliderIconFraction = 0.39f,
        sliderIconCenter = 0.45f,
        cosTouch = true,
        tileClips = true,
        tileIcons = ModularTileIcons.COLOROS,
        mediaThumbnail = true,
        // The sizes are those of ColorOS, whose panel is 360dp wide.
        mediaThumbnailScale = 412f / 360f,
        tileTitleLines = 2,
        roundPageDots = true,
    )

private val MyUiLook =
    ModularQsLook(
        spacing = 18.dp,
        sidePaddingFraction = 0.05f,
        cardCorner = 22.dp,
        pillCorner = 22.dp,
        cellAspect = 166f / 188f,
        pillIconContainer = 40.dp,
        pillStartPadding = 14.dp,
        labelInTile = true,
        waveProgress = true,
        mediaOutputButton = true,
        toolbar = ModularQsToolbarLook.END,
    )

private val HarmonyLook =
    ModularQsLook(
        spacing = 12.dp,
        sidePaddingFraction = 0.045f,
        cardCorner = 24.dp,
        pillIconContainer = 55.dp,
        pillIcon = 33.dp,
        cardIconContainer = 55.dp,
        tileIconFraction = 0.5f,
        singleCellFraction = 0.9f,
        pillStartPadding = 14.dp,
        pillLabelSpacing = 6.dp,
        buttonIcon = 36.dp,
        darkModeIcon = 35.dp,
        mediaThumbnail = true,
        toolbar = ModularQsToolbarLook.TITLE,
        cardTileSize = 49.dp,
        cardTileIconFraction = 0.6f,
        cardTileGap = 22.dp,
        cardTileColumns = 5,
    )

private val OneUiLook =
    ModularQsLook(
        spacing = 8.dp,
        sidePaddingFraction = 0.039f,
        // Half the height of a row, as the card of tiles has the corners of the other tiles.
        cardCorner = 34.dp,
        // A row is 68dp high where the screen is 393dp wide.
        cellAspect = 1.25f,
        pillIconContainer = 47.dp,
        pillIcon = 28.dp,
        cardIconContainer = 47.dp,
        tileIconFraction = 0.5f,
        singleCellFraction = 0.876f,
        roundSingleCells = true,
        sliderHeightFraction = 56f / 68f,
        cardTileSize = 44.dp,
        cardTileIconFraction = 0.6f,
        cardTileGap = 22.dp,
        pillStartPadding = 14.dp,
        pillLabelSpacing = 6.dp,
        buttonIcon = 36.dp,
        darkModeIcon = 35.dp,
        volumeIconFraction = 0.45f,
        sliderIcons = ModularSliderIcons.ONE_UI,
        tileIcons = ModularTileIcons.ONE_UI,
        soundModeOffWhenSilent = true,
        roundSliderFill = true,
        waveProgress = true,
        mediaOutputButton = true,
        toolbar = ModularQsToolbarLook.CLOCK,
    )

/** The panel in landscape and on large screens, where the time stays in the header above it. */
private val OneUiWideLook = OneUiLook.copy(toolbar = ModularQsToolbarLook.END)

private val LocalModularQsPalette = staticCompositionLocalOf<ModularQsPalette?> { null }
private val LocalOnPanelColor = staticCompositionLocalOf { Color.Unspecified }
val LocalModularQsLook = staticCompositionLocalOf { NothingLook }

/** Whether the panel only has a side of the screen, as in Dual Shade on a wide one. */
val LocalQsSidePanel = staticCompositionLocalOf { false }

/** The smallest width of a large screen, in dp. */
internal const val LargeScreenWidthDp = 600

/** Whether this is a phone in portrait. */
@Composable
@ReadOnlyComposable
internal fun isPhoneInPortrait(): Boolean {
    val configuration = LocalConfiguration.current
    return configuration.smallestScreenWidthDp < LargeScreenWidthDp &&
        configuration.orientation != Configuration.ORIENTATION_LANDSCAPE
}

/** Whether the panel is as wide as a screen in landscape. */
@Composable
@ReadOnlyComposable
internal fun isLandscapeQsPanel(): Boolean {
    val isSidePanel = LocalQsSidePanel.current
    val orientation = LocalConfiguration.current.orientation
    return orientation == Configuration.ORIENTATION_LANDSCAPE && !isSidePanel
}

/** The place in its cell of an item with [span], which is [control] if it is not a tile. */
@Composable
@ReadOnlyComposable
internal fun Modifier.inQsCell(span: AxQsSpan, control: AxQsControl? = null): Modifier {
    val look = LocalModularQsLook.current
    val single = if (span == AxQsSpan.TileDefault) look.singleCellFraction else 1f
    val height = if (control?.isHorizontalSlider == true) look.sliderHeightFraction else single
    if (single == 1f && height == 1f) return this
    return layout { measurable, constraints ->
        val cell = IntSize(constraints.maxWidth, constraints.maxHeight)
        val size =
            if (look.roundSingleCells && span == AxQsSpan.TileDefault) {
                val side = (minOf(cell.width, cell.height) * single).roundToInt()
                IntSize(side, side)
            } else {
                IntSize((cell.width * single).roundToInt(), (cell.height * height).roundToInt())
            }
        val placeable = measurable.measure(Constraints.fixed(size.width, size.height))
        layout(cell.width, cell.height) {
            placeable.place((cell.width - size.width) / 2, (cell.height - size.height) / 2)
        }
    }
}

/** The size of the icon in a tile of one cell that is [tileSize] wide. */
internal fun ModularQsLook.tileIconSize(tileSize: Dp): Dp {
    // A size that was rounded to pixels can be a bit over the one it came from.
    val isCardTile = tileSize <= cardTileSize + 1.dp
    val fraction = if (isCardTile) cardTileIconFraction else tileIconFraction
    return (tileSize * fraction).coerceAtLeast(AxTileDefaults.IconSize)
}

/** The height of the names under tiles, with space for all lines at a large font size. */
@Composable
@ReadOnlyComposable
internal fun ModularQsLook.localTileLabelHeight(): Dp {
    val lineHeight = tileLabelStyle.lineHeight
    // Text takes whole pixels for each line, and drops one that does not fit. Where the font is
    // higher than its line, it also takes the difference once.
    val height =
        with(LocalDensity.current) {
            val lines = ceil(lineHeight.toPx()) * TILE_LABEL_LINES + ceil(TileLabelFontSpace.toPx())
            (ceil(TileLabelTopPadding.toPx()) + lines).toDp()
        }
    return maxOf(tileLabelHeight, height)
}

/** The space between rows of tiles that are [spacing] apart without labels. */
internal fun ModularQsLook.tileRowGap(spacing: Dp, hasLabels: Boolean): Dp =
    if (hasLabels) labelRowGap ?: (spacing - TileLabelSecondLine).coerceAtLeast(0.dp) else spacing

/** What a second line adds to the height of the names, which the gap below them gives up. */
private val TileLabelSecondLine = 11.dp

internal const val TILE_LABEL_LINES = 2

/** The space above names of more than one line, which start at the same height as those of one. */
internal val TileLabelTopPadding = 4.dp

/** What the font of the names can be higher than its line. */
private val TileLabelFontSpace = 3.sp

object ModularQsColors {
    /** The colors of the style. Only for what is drawn in [ModularQsTheme]. */
    val palette: ModularQsPalette
        @Composable @ReadOnlyComposable
        get() = checkNotNull(LocalModularQsPalette.current) { "Not in ModularQsTheme" }

    @Composable @ReadOnlyComposable fun surface(): Color = palette.surface

    /** The color of a surface that isn't a [modularSurface]. */
    @Composable
    @ReadOnlyComposable
    fun surfaceOffGlass(): Color = palette.surfaceOffGlass ?: palette.surface

    @Composable @ReadOnlyComposable fun unavailableSurface(): Color = palette.unavailableSurface

    @Composable @ReadOnlyComposable fun chip(): Color = palette.chip

    /** What is drawn straight on the panel, which a palette doesn't always color itself. */
    @Composable
    @ReadOnlyComposable
    fun onPanel(): Color =
        LocalOnPanelColor.current.takeOrElse { MaterialTheme.colorScheme.onSurface }

    /** The active color for lines, dots and text. White would be lost on a light panel. */
    @Composable
    @ReadOnlyComposable
    fun accentOnPanel(): Color {
        val palette = LocalModularQsPalette.current ?: return MaterialTheme.colorScheme.primary
        val isLost = palette.active.luminance() > .5f && palette.content.luminance() < .5f
        return if (isLost) palette.content else palette.active
    }

    /** What is drawn on [accentOnPanel]. */
    @Composable
    @ReadOnlyComposable
    fun contentOnAccent(): Color {
        val onPrimary = MaterialTheme.colorScheme.onPrimary
        val isDarkOnDark = accentOnPanel().luminance() < .5f && onPrimary.luminance() < .5f
        return if (isDarkOnDark) Color.White else onPrimary
    }

    @Composable @ReadOnlyComposable fun sliderTrack(): Color = palette.sliderTrack

    @Composable @ReadOnlyComposable fun sliderFill(): Color = palette.sliderFill

    /** Gives a tile that is on the colors it has instead of the ones of the others. */
    @Composable
    @ReadOnlyComposable
    fun accented(
        spec: String,
        colors: TileColors,
        isSmall: Boolean,
        soundAccent: ModularQsAccent? = null,
    ): TileColors {
        val accent = soundAccent ?: palette.tileAccents[spec] ?: return colors
        return if (isSmall) {
            colors.copy(background = accent.active, label = accent.content, icon = accent.content)
        } else if (palette.litTileText != null && colors.iconBackground == Color.Transparent) {
            colors.copy(background = accent.active, icon = accent.content)
        } else {
            colors.copy(iconBackground = accent.active, icon = accent.content)
        }
    }
}

/** The edge of a surface of the panel: the one of Liquid Glass with its blur, or the style's. */
@Composable
fun Modifier.modularSurface(shape: Shape): Modifier {
    val palette = ModularQsColors.palette
    return when {
        palette.surfaceOffGlass != null ->
            glassBlurRegion(
                shape,
                material = ColorOsPanelGlass.tileMaterial,
                panel = ColorOsPanelGlass::visibility,
            )
        palette.glass && shadeGlassOn -> glassRim(shape)
        palette.rim != null -> border(1.dp, palette.rim, shape)
        else -> this
    }
}

/** Gives the content the colors, the sizes and the scale of a style of the modular panel. */
@Composable
fun ModularQsTheme(
    style: ModularQsStyle,
    nothingPalette: NothingQsPalette,
    colorOsArtFill: Boolean,
    colorOsColorfulTiles: Boolean,
    isEditor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val palette =
        when (style) {
            ModularQsStyle.NOTHING_OS -> nothingQsPalette(nothingPalette)
            ModularQsStyle.COLOR_OS -> colorOsPalette(colorOsColorfulTiles)
            ModularQsStyle.MY_UI -> myUiPalette()
            ModularQsStyle.HARMONY -> harmonyPalette()
            ModularQsStyle.ONE_UI -> oneUiPalette()
            ModularQsStyle.HYPER_OS -> hyperOsPalette(isEditor)
        }.onGlass()
    val look =
        when (style) {
            ModularQsStyle.NOTHING_OS -> NothingLook
            ModularQsStyle.COLOR_OS ->
                remember(colorOsArtFill) { ColorOsLook.copy(mediaArtFill = colorOsArtFill) }
            ModularQsStyle.MY_UI -> MyUiLook
            ModularQsStyle.HARMONY -> HarmonyLook
            ModularQsStyle.ONE_UI -> if (isPhoneInPortrait()) OneUiLook else OneUiWideLook
            ModularQsStyle.HYPER_OS -> hyperOsLook()
        }
    // The other palettes are over the shade of the system, which can be dark in the light theme.
    val isOverShade =
        style == ModularQsStyle.HYPER_OS ||
            (style == ModularQsStyle.NOTHING_OS && nothingPalette != NothingQsPalette.FLAT)
    val onPanel = if (isOverShade) MaterialTheme.colorScheme.onSurface else palette.content
    val cosFont = rememberCosFont().takeIf { style == ModularQsStyle.COLOR_OS }
    val systemTypography = MaterialTheme.typography
    val typography =
        remember(systemTypography, cosFont) {
            cosFont?.let { systemTypography.inFamily(it) } ?: systemTypography
        }
    MaterialTheme(
        typography =
            when (style) {
                ModularQsStyle.HYPER_OS -> hyperOsTypography(systemTypography)
                ModularQsStyle.ONE_UI -> oneUiTypography()
                else -> typography
            },
        colorScheme =
            MaterialTheme.colorScheme.copy(
                primary = palette.active,
                onPrimary = palette.contentOnActive,
                onSurface = palette.content,
                onSurfaceVariant = palette.content.copy(alpha = .65f),
            ),
    ) {
        CompositionLocalProvider(
            LocalModularQsPalette provides palette,
            LocalModularQsLook provides look,
            LocalOnPanelColor provides onPanel,
            LocalTileScale provides computeTileScale(),
            content = content,
        )
    }
}

/** The surfaces of Liquid Glass, for the styles that have no colors of their own for them. */
@Composable
private fun ModularQsPalette.onGlass(): ModularQsPalette =
    if (glass && shadeGlassOn) {
        val cosStyle = liquidGlassCosStyle()
        val light = isLightGlass
        val surface = if (cosStyle && !light) Color.Transparent else shadeGlassSurface
        copy(
            surface = surface,
            unavailableSurface = if (light) surface.copy(alpha = surface.alpha * .6f) else surface,
            chip = if (light || smallSurface != null) chip else shadeGlassControl,
            sliderTrack = surface,
        )
    } else if (rim != null && colorOsGlassOn) {
        copy(
            surface = Color.Transparent,
            unavailableSurface = Color.Transparent,
            sliderTrack = Color.Transparent,
            surfaceOffGlass = surface,
        )
    } else {
        this
    }

@Composable
private fun isDarkPanel(): Boolean = MaterialTheme.colorScheme.surface.luminance() < 0.5f

/**
 * Active tiles share a blue circle and a white icon unless [colorfulTiles] is set. Then each tile
 * has its own icon color on a white circle, or its own circle color on a light panel.
 *
 * The panel is only light without the ColorOS shade, whose glass is dark and has white content in
 * both themes. That comes from [com.android.systemui.qs.shared.style.GlassTheme].
 */
@Composable
private fun colorOsPalette(colorfulTiles: Boolean): ModularQsPalette {
    val dark = isDarkPanel()
    val whiteCircles = dark && colorfulTiles
    // White, as the platform has a color of the wallpaper in it.
    val content =
        if (dark) Color.White.copy(alpha = .9f) else MaterialTheme.colorScheme.onSurface
    val chip = if (dark) Color.White.copy(alpha = .2f) else Color.Black.copy(alpha = .075f)
    val surface = Color.White.copy(alpha = if (dark) .14f else .55f)
    fun accent(color: Color) =
        if (whiteCircles) ModularQsAccent(ColorOsActive, color)
        else ModularQsAccent(color, Color.White)
    val default = accent(ColorOsBlue)
    // Dark ink on the white circle. There is no circle of that color in the light theme.
    val ink = accent(if (whiteCircles) ColorOsInk else ColorOsBlue)
    return ModularQsPalette(
        surface = surface,
        unavailableSurface = surface.copy(alpha = surface.alpha * .6f),
        chip = chip,
        active = default.active,
        content = content,
        contentOnActive = default.content,
        unavailableChip = chip,
        unavailableIcon = content.copy(alpha = .3f),
        sliderTrack = surface,
        sliderFill = Color.White.copy(alpha = .8f),
        sliderIconOnFill = Color.Black.copy(alpha = .7f),
        volumeIconOnFill = ColorOsBlue,
        sliderIconOnTrack =
            if (dark || colorOsGlassOn) Color.White.copy(alpha = .3f)
            else Color.Black.copy(alpha = .7f),
        autoBrightnessIcon = ColorOsAmber,
        ringerIcon = if (whiteCircles) ColorOsRed else Color.White,
        glass = true,
        rim = if (dark) ColorOsRimDark else ColorOsRimLight,
        tileAccents =
            if (colorfulTiles) {
                mapOf(
                    "cell" to accent(ColorOsGreen),
                    "hotspot" to accent(ColorOsGreen),
                    "airplane" to accent(ColorOsOrange),
                    "rotation" to accent(ColorOsRed),
                    "screenrecord" to accent(ColorOsRed),
                    "flashlight" to accent(ColorOsViolet),
                    "dnd" to accent(ColorOsViolet),
                    "modes_dnd" to accent(ColorOsViolet),
                    "battery" to accent(ColorOsYellow),
                    "night" to accent(ColorOsYellow),
                    "dark" to ink,
                )
            } else {
                emptyMap()
            },
        soundAccents =
            if (!colorfulTiles) {
                default to default
            } else if (dark) {
                accent(ColorOsRed).let { it to it }
            } else {
                accent(ColorOsRingBlue) to accent(ColorOsRed)
            },
    )
}

/**
 * White on translucent cards. The circles behind what is off are darker than the card in the light
 * theme and lighter in the dark one, where the white of what is on is toned down.
 */
@Composable
private fun oneUiPalette(): ModularQsPalette {
    val surface = LocalAndroidColorScheme.current.surfaceEffect1
    val dark = isDarkPanel()
    val content = MaterialTheme.colorScheme.onSurface
    val chip = (if (dark) Color.White else Color.Black).copy(alpha = .25f)
    val active = if (dark) OneUiActiveDark else OneUiActive
    return ModularQsPalette(
        surface = surface,
        unavailableSurface = surface.copy(alpha = surface.alpha * .6f),
        smallSurface = chip,
        chip = chip,
        active = active,
        content = content,
        contentOnActive = OneUiInk,
        offIcon = if (dark) OneUiActive.copy(alpha = .5f) else content.copy(alpha = .6f),
        // The colors of a tile that is on, faded out.
        unavailableChip = active.copy(alpha = .4f),
        unavailableIcon = OneUiInk.copy(alpha = OneUiInk.alpha * .5f),
        sliderTrack = surface,
        sliderFill = if (dark) OneUiSliderFillDark else Color.White,
        sliderFillStartAlpha = .5f,
        sliderIconOnFill = OneUiSliderIcon.copy(alpha = .85f),
        // White would not stand out from the light track.
        sliderIconOnTrack = if (dark) Color.White else content,
        glass = true,
    )
}

/** The text sizes of One UI, in its font where that is used. */
@Composable
private fun oneUiTypography(): Typography {
    val base = MaterialTheme.typography
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    return remember(base, context, configuration) {
        val sized =
            base.copy(
                headlineSmall = base.headlineSmall.copy(fontSize = 23.sp),
                titleSmall = base.titleSmall.copy(fontSize = 13.sp, lineHeight = 18.sp),
                bodyMedium = base.bodyMedium.copy(fontSize = 15.sp),
                bodySmall = base.bodySmall.copy(fontSize = 11.sp, lineHeight = 15.sp),
                labelSmall = base.labelSmall.copy(fontSize = 11.sp),
            )
        if (!OneUiFont.isUsed(context)) return@remember sized
        fun TextStyle.oneUi(weight: FontWeight): TextStyle =
            copy(fontFamily = OneUiFontFamily, fontWeight = weight)
        sized.copy(
            headlineSmall = sized.headlineSmall.oneUi(FontWeight.SemiBold),
            titleLarge = sized.titleLarge.oneUi(FontWeight.SemiBold),
            titleMedium = sized.titleMedium.oneUi(FontWeight.SemiBold),
            titleSmall = sized.titleSmall.oneUi(FontWeight.SemiBold),
            bodyLarge = sized.bodyLarge.oneUi(FontWeight.Normal),
            bodyMedium = sized.bodyMedium.oneUi(FontWeight.Normal),
            bodySmall = sized.bodySmall.oneUi(FontWeight.Normal),
            labelLarge = sized.labelLarge.oneUi(FontWeight.Medium),
            labelMedium = sized.labelMedium.oneUi(FontWeight.Medium),
            labelSmall = sized.labelSmall.oneUi(FontWeight.Medium),
        )
    }
}

@OptIn(ExperimentalTextApi::class)
private val OneUiFontFamily =
    DeviceFontFamilyName(OneUiFont.FAMILY).let { name ->
        FontFamily(
            Font(name, FontWeight.Normal),
            Font(name, FontWeight.Medium),
            Font(name, FontWeight.SemiBold),
            Font(name, FontWeight.Bold),
        )
    }

/** Plain cards that turn to the opposite of the theme. */
@Composable
private fun myUiPalette(): ModularQsPalette {
    val scheme = MaterialTheme.colorScheme
    val surface = LocalAndroidColorScheme.current.surfaceEffect1
    val onActive =
        colorResource(
            if (isDarkPanel()) android.R.color.system_primary_light
            else android.R.color.system_primary_dark
        )
    return ModularQsPalette(
        surface = surface,
        unavailableSurface = surface.copy(alpha = surface.alpha * .6f),
        chip = scheme.onSurface.copy(alpha = .16f),
        active = scheme.inverseSurface,
        content = scheme.onSurface,
        contentOnActive = onActive,
        sliderTrack = surface,
        sliderFill = scheme.inverseSurface,
        sliderIconOnFill = onActive,
        glass = true,
    )
}

/** The blue of HarmonyOS on light cards. */
@Composable
private fun harmonyPalette(): ModularQsPalette {
    val content = MaterialTheme.colorScheme.onSurface
    val surface = LocalAndroidColorScheme.current.surfaceEffect1
    return ModularQsPalette(
        surface = surface,
        unavailableSurface = surface.copy(alpha = surface.alpha * .6f),
        chip = content.copy(alpha = .1f),
        active = HarmonyBlue,
        content = content,
        contentOnActive = Color.White,
        sliderTrack = surface,
        sliderFill = HarmonyBlue,
        sliderIconOnFill = Color.White,
        glass = true,
    )
}

private val OneUiActive = Color(0xFFFCFCFF)
private val OneUiActiveDark = Color(0xFFD5D5D5)
private val OneUiInk = Color(0xD9252528)
private val HarmonyBlue = Color(0xFF0A59F7)
private val OneUiSliderFillDark = Color(0xFFE5E5E5)
private val OneUiSliderIcon = Color(0xFF252525)
private val ColorOsBlue = Color(0xFF0066FF)
private val ColorOsAmber = Color(0xFFF2A900)
private val ColorOsGreen = Color(0xFF00990F)
private val ColorOsOrange = Color(0xFFEB6E00)
private val ColorOsRed = Color(0xFFDB382C)
private val ColorOsViolet = Color(0xFF5A47FF)
private val ColorOsYellow = Color(0xFFEBAB22)
/** The ring mode has a blue circle on the light panel. */
private val ColorOsRingBlue = Color(0xFF1A7CFF)
private val ColorOsInk = Color(0xFF333333)
private val ColorOsActive = Color(0xCCFFFFFF)

// Lit from the top left and the bottom right, with the sides fading out in between.
private val ColorOsRimDark = colorOsRim(.3f, .04f)
private val ColorOsRimLight = colorOsRim(.8f, .2f)

private fun colorOsRim(lit: Float, side: Float): Brush =
    Brush.linearGradient(
        0f to Color.White.copy(alpha = lit),
        .5f to Color.White.copy(alpha = side),
        1f to Color.White.copy(alpha = lit),
    )

@Composable
private fun nothingQsPalette(palette: NothingQsPalette): ModularQsPalette {
    val classic = palette == NothingQsPalette.CLASSIC
    @Composable
    @ReadOnlyComposable
    fun pick(@ColorRes os: Int, @ColorRes legacy: Int): Color =
        colorResource(if (classic) legacy else os)

    val surface = pick(R.color.nothing_os_surface, R.color.nothing_qs_surface)
    return ModularQsPalette(
        surface = surface,
        unavailableSurface = surface.copy(alpha = .6f),
        chip = pick(R.color.nothing_os_icon_circle, R.color.nothing_qs_icon_circle),
        active = pick(R.color.nothing_os_active, R.color.nothing_qs_active),
        content = if (classic) Color.White else colorResource(R.color.nothing_os_content),
        contentOnActive =
            if (classic) Color.Black else colorResource(R.color.nothing_os_content_on_active),
        sliderTrack = pick(R.color.nothing_os_slider_track, R.color.nothing_qs_surface),
        sliderFill = pick(R.color.nothing_os_slider_fill, R.color.nothing_qs_slider_fill),
        sliderIconOnFill =
            pick(R.color.nothing_os_slider_icon_on_fill, R.color.nothing_qs_slider_icon_on_fill),
    )
}
