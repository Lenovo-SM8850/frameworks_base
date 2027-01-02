/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.panels.ui.compose

import android.graphics.Typeface
import android.service.quicksettings.Tile.STATE_ACTIVE
import android.service.quicksettings.Tile.STATE_INACTIVE
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.SpringSpec
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.DeviceFontFamilyName
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.android.systemui.cos.cosPress
import com.android.systemui.cos.cosSpring
import com.android.systemui.qs.panels.ui.compose.infinitegrid.TileColors
import com.android.systemui.qs.shared.style.isLightGlass
import com.android.systemui.qs.shared.style.shadeGlassOn
import kotlinx.coroutines.launch

/**
 * Google Sans Flex, as wide as the font of HyperOS. Only for when it [isTextTuned], as a font that
 * the user has picked comes first.
 */
private val HyperOsFont =
    FontFamily(
        listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.Bold).map {
            Font(
                DeviceFontFamilyName(TEXT_FONT),
                weight = it,
                variationSettings =
                    FontVariation.Settings(
                        FontVariation.weight(it.weight),
                        FontVariation.width(TEXT_WIDTH),
                    ),
            )
        }
    )

/** The text of a wide tile, the colors of a style that lights the whole tile while it is on. */
@Immutable data class ModularQsLitTileText(val label: Color, val secondaryLabel: Color)

/**
 * The control center of HyperOS 4. Its sizes are for a screen that is 393dp wide, those that grow
 * with the cells are larger here by what the panel scales them down there.
 */
private val HyperOsLook =
    ModularQsLook(
        spacing = 15.dp,
        sidePaddingFraction = 0.082f,
        cardCorner = 24.dp,
        pillCorner = 24.dp,
        roundCells = true,
        // The icon has no circle, this is the space that it takes.
        pillIconContainer = 36.dp,
        pillIcon = 36.dp,
        cardIconContainer = 36.dp,
        tileIconFraction = 0.5f,
        singleCellFraction = 0.95f,
        pillStartPadding = 17.dp,
        pillLabelSpacing = 6.dp,
        buttonIcon = 34.dp,
        darkModeIcon = 30.dp,
        tileLabelHeight = 32.dp,
        tileLabelStyle =
            TextStyle(fontSize = 12.sp, lineHeight = 14.sp, fontWeight = FontWeight.Normal),
        labelRowGap = 14.dp,
        toolbar = ModularQsToolbarLook.END,
        sliderIcons = ModularSliderIcons.HYPER_OS,
        sliderIconSize = 34.dp,
        sliderIconLitLevel = 0.12f,
        mediaThumbnail = true,
        hyperOsTouch = true,
        mediaTitleStyle =
            TextStyle(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
        mediaSubtitleStyle =
            TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Normal),
    )

/** The same with text that looks like the one of HyperOS. */
private val HyperOsTunedLook =
    HyperOsLook.copy(
        tileLabelStyle = HyperOsLook.tileLabelStyle.tuned(),
        mediaTitleStyle = HyperOsLook.mediaTitleStyle?.tuned(),
        mediaSubtitleStyle = HyperOsLook.mediaSubtitleStyle?.tuned(),
    )

internal fun hyperOsLook(): ModularQsLook = if (isTextTuned()) HyperOsTunedLook else HyperOsLook

/**
 * Dark tiles that turn white, with an icon in a color of its own. HyperOS has them in both themes,
 * as it has no other colors for the night. Light surfaces can't carry white text and white tiles,
 * so what is on is filled with the color there: on light glass, and [inEditor] in the light theme.
 */
@Composable
internal fun hyperOsPalette(inEditor: Boolean): ModularQsPalette {
    val light = isLightGlass
    val isOnLight = light && (inEditor || shadeGlassOn)
    val content = if (isOnLight) MaterialTheme.colorScheme.onSurface else Color.White
    val surface =
        when {
            isOnLight -> Color.White.copy(alpha = .55f)
            // The shade is not dimmed in the light theme, which HyperOS does behind its tiles.
            light -> Color.Black.copy(alpha = .5f)
            else -> Color.Black.copy(alpha = .4f)
        }
    fun accent(color: Color) =
        if (isOnLight) ModularQsAccent(color, Color.White) else ModularQsAccent(HyperOsOn, color)
    val default = accent(HyperOsBlue)
    val orange = accent(HyperOsOrange)
    val violet = accent(HyperOsViolet)
    val unavailable = content.copy(alpha = .3f)
    return ModularQsPalette(
        surface = surface,
        unavailableSurface = surface.copy(alpha = surface.alpha * .95f),
        chip = content.copy(alpha = .16f),
        active = default.active,
        content = content,
        contentOnActive = default.content,
        unavailableIcon = unavailable,
        sliderTrack = surface,
        sliderFill = HyperOsOn,
        sliderIconOnFill = HyperOsOrange,
        volumeIconOnFill = HyperOsBlue,
        sliderIconOnTrack = HyperOsSliderIcon,
        glass = true,
        tileAccents =
            mapOf(
                "cell" to accent(HyperOsGreen),
                "flashlight" to orange,
                "night" to orange,
                "battery" to orange,
                "dnd" to violet,
                "modes_dnd" to violet,
            ),
        litTileText =
            if (isOnLight) ModularQsLitTileText(Color.White, Color.White.copy(alpha = .7f))
            else ModularQsLitTileText(Color.Black, Color.Black.copy(alpha = .5f)),
    )
}

/** The colors of a wide tile without a circle behind its icon. */
@Composable
@ReadOnlyComposable
internal fun litTileColors(state: Int, text: ModularQsLitTileText): TileColors =
    when (state) {
        STATE_ACTIVE ->
            TileColors(
                background = ModularQsColors.palette.active,
                iconBackground = Color.Transparent,
                label = text.label,
                secondaryLabel = text.secondaryLabel,
                icon = ModularQsColors.palette.contentOnActive,
            )
        STATE_INACTIVE ->
            AxTileColorsDefaults.inactiveTileColors().let {
                it.copy(
                    iconBackground = Color.Transparent,
                    secondaryLabel = it.label.copy(alpha = it.label.alpha * .5f),
                )
            }
        else ->
            AxTileColorsDefaults.unavailableTileColors().let {
                it.copy(
                    iconBackground = Color.Transparent,
                    label = it.icon,
                    secondaryLabel = it.icon,
                )
            }
    }

/**
 * The text of the panel, as wide, high and heavy as in HyperOS, or only in its sizes in a font that
 * the user has picked. The title of a wide tile is larger than in the other styles.
 */
internal fun hyperOsTypography(base: Typography): Typography {
    val sized =
        base.copy(
            titleSmall =
                base.titleSmall.copy(
                    fontSize = 15.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.Medium,
                ),
            bodySmall =
                base.bodySmall.copy(
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    fontWeight = FontWeight.Normal,
                ),
        )
    if (!isTextTuned()) return sized
    return sized.copy(
        headlineSmall = sized.headlineSmall.tuned(),
        titleMedium = sized.titleMedium.tuned(),
        titleSmall = sized.titleSmall.tuned(),
        bodyMedium = sized.bodyMedium.tuned(),
        bodySmall = sized.bodySmall.tuned(),
        labelLarge = sized.labelLarge.tuned(),
        labelMedium = sized.labelMedium.tuned(),
        labelSmall = sized.labelSmall.tuned(),
    )
}

/** Whether Google Sans Flex is there, and not replaced by a font that the user has picked. */
private fun isTextTuned(): Boolean {
    val font = Typeface.getSystemTypeface(TEXT_FONT) ?: return false
    return Typeface.create(TEXT_FONT, Typeface.NORMAL) === font
}

/** Makes up for the letters of [HyperOsFont], which are lower than those of HyperOS. */
private fun TextStyle.tuned(): TextStyle =
    copy(fontFamily = HyperOsFont, fontSize = fontSize * TEXT_SCALE)

/** A circle for what is about as wide as high, and corners of [corner] for what is longer. */
internal fun roundCellShape(corner: Dp): RoundedCornerShape =
    RoundedCornerShape(RoundCellCorner(corner))

private data class RoundCellCorner(val corner: Dp) : CornerSize {
    override fun toPx(shapeSize: Size, density: Density): Float {
        val half = shapeSize.minDimension / 2
        if (shapeSize.maxDimension <= shapeSize.minDimension * LONGEST_CELL) return half
        return with(density) { corner.toPx() }.coerceAtMost(half)
    }
}

/** A tile gets smaller under the finger and springs back. */
@Composable
internal fun Modifier.hyperOsPress(interaction: InteractionSource): Modifier =
    cosPress(interaction, pressedScale = PRESSED_SCALE, press = PressSpring, release = ReleaseSpring)

/**
 * A slider that is pulled past its end moves along a bit and grows, or gets smaller at the bottom.
 * How far it is pulled is counted from the [level] it had, as the finger can be anywhere on it.
 */
@Composable
internal fun Modifier.hyperOsSliderDrag(level: MutableFloatState?): Modifier {
    val pull = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    return pointerInput(level) {
            awaitEachGesture {
                val down =
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                val start = level?.floatValue ?: 0f
                try {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        val moved = (down.position.y - change.position.y) / size.height
                        val target = hyperOsPull(start + moved)
                        if (target != pull.targetValue) {
                            scope.launch { pull.animateTo(target, DragSpring) }
                        }
                    }
                } finally {
                    if (pull.targetValue != 0f) {
                        scope.launch { pull.animateTo(0f, DragEndSpring) }
                    }
                }
            }
        }
        .graphicsLayer {
            val part = pull.value * PULL_PART
            scaleX = 1f + part
            scaleY = 1f + part
            translationY = -size.height * part
        }
}

/** How far a slider is pulled at [level], negative below its start. It gets harder to pull. */
internal fun hyperOsPull(level: Float): Float {
    val over =
        when {
            level > 1f -> level - 1f
            level < 0f -> level
            else -> return 0f
        }
    val part = (kotlin.math.abs(over) / PULL_LIMIT).coerceAtMost(1f)
    val resisted = (part * part * part / 3f - part * part + part) * PULL_LIMIT
    return if (over < 0f) -resisted else resisted
}

private const val TEXT_FONT = "google-sans-flex"
private const val TEXT_WIDTH = 105f
private const val TEXT_SCALE = 1.03f

private const val PRESSED_SCALE = .9f
private const val PULL_LIMIT = 5f
private const val PULL_PART = .05f
/** A cell is not always a square, but what takes two of them is more than twice as long. */
private const val LONGEST_CELL = 1.5f

private val PressSpring: SpringSpec<Float> = cosSpring(bounce = 0f, response = 1f)
private val ReleaseSpring: SpringSpec<Float> = cosSpring(bounce = .05f, response = .35f)
private val DragSpring: SpringSpec<Float> = cosSpring(bounce = .2f, response = .2f)
private val DragEndSpring: SpringSpec<Float> = cosSpring(bounce = 0f, response = .35f)

private val HyperOsOn = Color(0xEBFFFFFF)
private val HyperOsBlue = Color(0xFF3482FF)
private val HyperOsGreen = Color(0xFF1DCD3A)
private val HyperOsOrange = Color(0xFFFF9F05)
private val HyperOsViolet = Color(0xFF7767F9)
private val HyperOsSliderIcon = Color(0xFF959595)
