/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.settingslib.spa.framework.theme

import android.content.Context
import android.util.TypedValue
import androidx.annotation.AttrRes
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.android.settingslib.look.R as LookR
import com.android.settingslib.look.SettingsLook

/** The sizes of a [SettingsLook] for Compose, taken from the theme of the activity. */
@Immutable
class SettingsLookStyle private constructor(context: Context) {
    val corner = dimension(context, LookR.attr.settingsLookCorner)
    val sideMargin = dimension(context, LookR.attr.settingsLookSideMargin)
    val groupGap = dimension(context, LookR.attr.settingsLookGroupGap)
    val rowMinHeight = dimension(context, LookR.attr.settingsLookRowMinHeight)
    val dividerHeight = dimension(context, LookR.attr.settingsLookDividerHeight)
    val switchWidth = dimension(context, LookR.attr.settingsLookSwitchWidth)
    val switchHeight = dimension(context, LookR.attr.settingsLookSwitchHeight)
    val switchThumb = dimension(context, LookR.attr.settingsLookSwitchThumb)
    val switchInset = dimension(context, LookR.attr.settingsLookSwitchInset)
    val cardShape = RoundedCornerShape(corner)
    val dialogShape = RoundedCornerShape(dimension(context, LookR.attr.settingsLookDialogCorner))
    val dialogMargin = dimension(context, LookR.attr.settingsLookDialogMargin)

    /** Large screens have their dialogs in the middle in every look. */
    val isDialogAtBottom =
        (resolve(context, LookR.attr.settingsLookDialogAtBottom)?.data ?: 0) != 0 &&
            context.resources.configuration.smallestScreenWidthDp < TABLET_WIDTH_DP

    // Without the widgets of SettingsLibSettingsTheme only the grays have colors.
    private val page = color(context, LookR.attr.settingsLookPageColor)
    private val card = color(context, LookR.attr.settingsLookCardColor)
    private val dialog = color(context, LookR.attr.settingsLookDialogColor)
    private val divider = color(context, LookR.attr.settingsLookDividerColor)

    /** The color of the line between two rows, [default] without a color of its own. */
    fun dividerColor(default: Color): Color = divider ?: default

    /** [scheme] with the page, the cards and the dialogs in the colors of the look. */
    internal fun applyTo(scheme: ColorScheme): ColorScheme =
        scheme.copy(
            surfaceContainer = page ?: scheme.surfaceContainer,
            surfaceContainerHigh = dialog ?: scheme.surfaceContainerHigh,
            surfaceBright = card ?: scheme.surfaceBright,
        )

    private fun dimension(context: Context, @AttrRes attr: Int): Dp {
        val metrics = context.resources.displayMetrics
        val value = resolve(context, attr) ?: return 0.dp
        return (value.getDimension(metrics) / metrics.density).dp
    }

    private fun color(context: Context, @AttrRes attr: Int): Color? {
        val value = resolve(context, attr) ?: return null
        return Color(
            if (value.resourceId != 0) context.getColor(value.resourceId) else value.data)
    }

    private fun resolve(context: Context, @AttrRes attr: Int): TypedValue? =
        TypedValue().takeIf { context.theme.resolveAttribute(attr, it, true) }

    internal companion object {
        private const val TABLET_WIDTH_DP = 600

        /** The style of [context], or null with the stock look. */
        fun of(context: Context): SettingsLookStyle? =
            if (SettingsLook.of(context) == SettingsLook.STOCK) null else SettingsLookStyle(context)
    }
}

/** The look that the user chose for Settings, or null with the stock look. */
val LocalSettingsLook = staticCompositionLocalOf<SettingsLookStyle?> { null }

/** Whether a row has a line below it in a look that has lines. */
internal val LocalRowDivider = compositionLocalOf { false }

@Composable
internal fun rememberSettingsLook(): SettingsLookStyle? {
    val context = LocalContext.current
    return remember(context, LocalConfiguration.current) { SettingsLookStyle.of(context) }
}

/** The line between this row and the next one. It starts at [start], where the text is. */
@Composable
internal fun Modifier.rowDivider(start: Dp, end: Dp): Modifier {
    val look = LocalSettingsLook.current ?: return this
    if (!LocalRowDivider.current) return this
    val color = look.dividerColor(MaterialTheme.colorScheme.outlineVariant)
    return drawWithContent {
        drawContent()
        val height = look.dividerHeight.toPx().coerceAtLeast(1f)
        val left = if (layoutDirection == LayoutDirection.Ltr) start else end
        drawRect(
            color = color,
            topLeft = Offset(left.toPx(), size.height - height),
            size = Size((size.width - start.toPx() - end.toPx()).coerceAtLeast(0f), height),
        )
    }
}
