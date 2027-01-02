/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.globalactions.style

import android.content.Context
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import com.android.systemui.globalactions.GlobalActionsDialogLite.Action
import com.android.systemui.res.R

/** All pages of the power menu in a [look]. */
@Composable
internal fun StyledPowerMenuScreen(
    look: PowerMenuLook,
    navigator: PowerMenuNavigator<Action>,
    version: Int,
    openness: () -> Float,
    notice: CharSequence?,
    hasLongPress: (Action) -> Boolean,
    onLongPress: (Action) -> Unit,
    onKeySettings: (() -> Unit)?,
    onBack: () -> Unit,
    onTapOutside: () -> Unit,
    onClose: () -> Unit,
) {
    val menu = PowerMenuScope(look, navigator, version, hasLongPress, onLongPress)
    val currentOnTapOutside by rememberUpdatedState(onTapOutside)
    MaterialTheme(colorScheme = remember { darkColorScheme() }) {
        Box(
            Modifier.fillMaxSize()
                .pointerInput(Unit) { detectTapGestures { currentOnTapOutside() } }
                .graphicsLayer {
                    val amount = openness()
                    alpha = amount
                    scaleX = CLOSED_SCALE + (1 - CLOSED_SCALE) * amount
                    scaleY = scaleX
                }
                .semantics {
                    dismiss {
                        onClose()
                        true
                    }
                }
                .safeDrawingPadding(),
            contentAlignment = Alignment.Center,
        ) {
            Crossfade(navigator.page, animationSpec = tween(PAGE_MILLIS), label = "page") { page ->
                when (page) {
                    PowerMenuPage.Main -> menu.MainPage(notice, onKeySettings)
                    is PowerMenuPage.More ->
                        menu.ListPage(
                            title = stringResource(com.android.internal.R.string.more_item_label),
                            actions = page.actions,
                            onBack = onBack,
                        )
                    PowerMenuPage.Restart ->
                        menu.ListPage(
                            title =
                                stringResource(com.android.internal.R.string.global_action_restart),
                            actions = navigator.content.restartOptions,
                            onBack = onBack,
                        )
                    PowerMenuPage.Users ->
                        menu.ListPage(
                            title = stringResource(R.string.global_action_users),
                            actions = navigator.content.users,
                            onBack = onBack,
                            isTinted = false,
                        )
                    PowerMenuPage.SoundModes ->
                        menu.ListPage(
                            title = stringResource(R.string.qs_sound_tile_label),
                            actions = navigator.content.soundModes,
                            onBack = onBack,
                        )
                    is PowerMenuPage.Confirm -> menu.ConfirmPage(page.action, onBack)
                }
            }
        }
    }
}

/** What all parts of the menu need. [version] is here so that a new state draws them again. */
private class PowerMenuScope(
    val look: PowerMenuLook,
    val navigator: PowerMenuNavigator<Action>,
    val version: Int,
    val hasLongPress: (Action) -> Boolean,
    val onLongPress: (Action) -> Unit,
) {
    val content
        get() = navigator.content

    fun fillOf(action: Action): Color =
        when (navigator.roleOf(action)) {
            PowerMenuRole.POWER_OFF -> look.powerOffFill
            PowerMenuRole.RESTART -> look.restartFill
            PowerMenuRole.EMERGENCY -> look.emergencyFill
            else -> look.buttonFill
        }

    /** Says how to slide and offers both actions without it. They ask first, like the names do. */
    @Composable
    fun Modifier.sliderSemantics(
        first: Action?,
        second: Action?,
        isVertical: Boolean,
        isRtl: Boolean,
    ): Modifier {
        val context = LocalContext.current
        val firstHint =
            when {
                isVertical -> R.string.power_menu_slide_up
                isRtl -> R.string.power_menu_slide_right
                else -> R.string.power_menu_slide_left
            }
        val secondHint =
            when {
                isVertical -> R.string.power_menu_slide_down
                isRtl -> R.string.power_menu_slide_left
                else -> R.string.power_menu_slide_right
            }
        val firstLabel = first?.let { labelOf(it, context) }
        val secondLabel = second?.let { labelOf(it, context) }
        val description =
            listOfNotNull(
                    firstLabel?.let { stringResource(firstHint, it) },
                    secondLabel?.let { stringResource(secondHint, it) },
                )
                .joinToString("\n")
        return semantics {
            contentDescription = description
            customActions =
                listOfNotNull(first?.to(firstLabel), second?.to(secondLabel)).map { (action, label) ->
                    CustomAccessibilityAction(label.orEmpty()) {
                        navigator.onTap(action)
                        true
                    }
                }
        }
    }

    /** A tap and, where the action has one, a long press. */
    @OptIn(ExperimentalFoundationApi::class)
    @Composable
    fun Modifier.actionClickable(action: Action): Modifier =
        combinedClickable(
            enabled = action.isEnabled,
            role = Role.Button,
            onLongClick =
                if (hasLongPress(action)) {
                    { onLongPress(action) }
                } else {
                    null
                },
            onClick = { navigator.onTap(action) },
        )
}

@Composable
private fun PowerMenuScope.MainPage(notice: CharSequence?, onKeySettings: (() -> Unit)?) {
    val title = stringResource(com.android.internal.R.string.global_actions)
    Column(
        Modifier.fillMaxSize().semantics { paneTitle = title },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (notice != null) Notice(notice)
        val slider = look.slider
        if (slider != null && (content.powerOff != null || content.restart != null)) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                SliderWithNames(slider)
            }
            ButtonRow(Modifier.padding(top = 16.dp, bottom = 28.dp))
        } else {
            Box(Modifier.weight(1f).fillMaxWidth()) { ButtonGrid() }
        }
        if (onKeySettings != null) KeySettingsLink(onKeySettings)
    }
}

/** The way to choose what the power button does, as it may have opened this menu by mistake. */
@Composable
private fun PowerMenuScope.KeySettingsLink(onClick: () -> Unit) {
    Box(
        Modifier.padding(bottom = 36.dp)
            .clip(RoundedCornerShape(26.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp)
            .widthIn(min = 200.dp)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            stringResource(R.string.power_menu_key_settings),
            style = textStyle(17.sp, FontWeight.SemiBold),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Something that the user has to know, like that Extend Unlock is off from now on. */
@Composable
private fun PowerMenuScope.Notice(text: CharSequence) {
    Text(
        text.toString(),
        style = textStyle(14.sp, FontWeight.Medium),
        modifier =
            Modifier.padding(horizontal = 24.dp, vertical = 12.dp)
                .background(look.buttonFill, CircleShape)
                .padding(horizontal = 20.dp, vertical = 10.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
    )
}

/** The slider and the names of its two actions, which are buttons for who can't or won't drag. */
@Composable
private fun PowerMenuScope.SliderWithNames(slider: PowerMenuLook.Slider) {
    val first = if (slider.isPowerOffFirst) content.powerOff else content.restart
    val second = if (slider.isPowerOffFirst) content.restart else content.powerOff
    val firstSide = first?.let { PowerSliderSide(iconOf(it, slider.iconSize), fillOf(it)) }
    val secondSide = second?.let { PowerSliderSide(iconOf(it, slider.iconSize), fillOf(it)) }
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        // Room for a name of one line above and below, or of two lines beside the slider.
        val nameHeight = NameMinHeight + slider.nameGap
        val nameWidth = NameMinWidth * fontScale.coerceIn(1f, 1.5f) + slider.nameGap
        val fit =
            PowerSliderFit.of(
                slider.length.value,
                minLength = (slider.knobSize * 2 + slider.inset * 2).value,
                width = maxWidth.value,
                height = maxHeight.value,
                nameWidth = nameWidth.value,
                nameHeight = nameHeight.value,
            )
        val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        val bar =
            @Composable {
                PowerSlider(
                    look = slider,
                    first = firstSide,
                    second = secondSide,
                    isVertical = fit.isVertical,
                    length = fit.length.dp,
                    onSlid = { end ->
                        val action = if (end == PowerSliderEnd.FIRST) first else second
                        if (action != null) navigator.onSlid(action)
                    },
                    modifier = Modifier.sliderSemantics(first, second, fit.isVertical, isRtl),
                )
            }
        if (fit.isVertical) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                SliderName(first, slider, Modifier.padding(bottom = slider.nameGap))
                bar()
                SliderName(second, slider, Modifier.padding(top = slider.nameGap))
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val name = Modifier.width(nameWidth - slider.nameGap)
                SliderName(first, slider, Modifier.padding(end = slider.nameGap).then(name))
                bar()
                SliderName(second, slider, Modifier.padding(start = slider.nameGap).then(name))
            }
        }
    }
}

@Composable
private fun PowerMenuScope.SliderName(
    action: Action?,
    slider: PowerMenuLook.Slider,
    modifier: Modifier,
) {
    if (action == null) {
        // Keeps the slider in the middle.
        Spacer(modifier.heightIn(min = NameMinHeight))
        return
    }
    Box(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .actionClickable(action)
            .heightIn(min = NameMinHeight)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            labelOf(action, LocalContext.current),
            style = textStyle(slider.nameSize, FontWeight.Medium),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** What is beside the slider, in one row. What does not fit is behind "More". */
@Composable
private fun PowerMenuScope.ButtonRow(modifier: Modifier) {
    if (content.others.isEmpty()) return
    BoxWithConstraints(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val itemWidth = ItemWidth * LocalDensity.current.fontScale.coerceIn(1f, 1.4f)
        val places = (maxWidth / itemWidth).toInt().coerceIn(2, MAX_ROW)
        val row = content.row(places)
        Row(verticalAlignment = Alignment.Top) {
            for (action in row.shown) ActionButton(action, itemWidth)
            if (row.more.isNotEmpty()) MoreButton(row.more, itemWidth)
        }
    }
}

/** Everything as round buttons, with power off and restart first. */
@Composable
private fun PowerMenuScope.ButtonGrid() {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val large = listOfNotNull(content.powerOff, content.restart)
        val itemWidth = GridItemWidth * LocalDensity.current.fontScale.coerceIn(1f, 1.4f)
        val isWide = maxWidth > maxHeight
        val fits = (maxWidth / itemWidth).toInt().coerceAtLeast(1)
        val row = content.row(if (isWide) (2 * fits - large.size).coerceAtLeast(2) else MAX_GRID)
        val others = row.shown.size + if (row.more.isEmpty()) 0 else 1
        // Two by two while that is enough, like the large ones above them.
        val columns = if (others <= 2) 2 else 3
        Column(
            Modifier.fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .heightIn(min = this@BoxWithConstraints.maxHeight)
                .padding(vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (isWide) {
                CenteredFlow(fits) {
                    for (action in large) ActionButton(action, itemWidth)
                    for (action in row.shown) ActionButton(action, itemWidth)
                    if (row.more.isNotEmpty()) MoreButton(row.more, itemWidth)
                }
            } else {
                CenteredFlow(2) { for (action in large) ActionButton(action, itemWidth) }
                CenteredFlow(columns.coerceAtMost(fits)) {
                    for (action in row.shown) ActionButton(action, itemWidth)
                    if (row.more.isNotEmpty()) MoreButton(row.more, itemWidth)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CenteredFlow(columns: Int, content: @Composable () -> Unit) {
    FlowRow(
        horizontalArrangement = Arrangement.Center,
        verticalArrangement = Arrangement.spacedBy(20.dp),
        maxItemsInEachRow = columns,
    ) {
        content()
    }
}

/** A page with a title, the [actions] as buttons and a way back. */
@Composable
private fun PowerMenuScope.ListPage(
    title: String,
    actions: List<Action>,
    onBack: () -> Unit,
    isTinted: Boolean = true,
) {
    SubPage(title, stringResource(R.string.accessibility_back), onBack) {
        val itemWidth = GridItemWidth * LocalDensity.current.fontScale.coerceIn(1f, 1.4f)
        BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            val columns = (maxWidth / itemWidth).toInt().coerceIn(1, MAX_ROW)
            CenteredFlow(if (actions.size == 4 && columns == 3) 2 else columns) {
                for (action in actions) ActionButton(action, itemWidth, isTinted)
            }
        }
    }
}

/** Asks whether [action] is meant, with one large button for it. */
@Composable
private fun PowerMenuScope.ConfirmPage(action: Action, onBack: () -> Unit) {
    val label = labelOf(action, LocalContext.current)
    SubPage(title = null, stringResource(R.string.cancel), onBack, paneTitle = label) {
        RoundButton(
            label = label,
            icon = iconOf(action, ConfirmIconSize),
            size = ConfirmButtonSize,
            fill = fillOf(action),
            labelSize = 18.sp,
            modifier =
                Modifier.widthIn(min = GridItemWidth)
                    .clip(RoundedCornerShape(24.dp))
                    .clickable(role = Role.Button) { navigator.onConfirm(action) },
            iconSize = ConfirmIconSize,
        )
    }
}

@Composable
private fun PowerMenuScope.SubPage(
    title: String?,
    backLabel: String,
    onBack: () -> Unit,
    paneTitle: String = title.orEmpty(),
    content: @Composable () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize().semantics { this.paneTitle = paneTitle }) {
        Column(
            Modifier.fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .heightIn(min = this@BoxWithConstraints.maxHeight)
                .padding(horizontal = 16.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(32.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (title != null) {
                Text(
                    title,
                    style = textStyle(20.sp, FontWeight.SemiBold),
                    modifier = Modifier.semantics { heading() },
                )
            }
            content()
            Text(
                backLabel,
                style = textStyle(15.sp, FontWeight.Medium),
                modifier =
                    Modifier.clip(CircleShape)
                        .background(look.buttonFill)
                        .clickable(role = Role.Button, onClick = onBack)
                        .heightIn(min = 48.dp)
                        .padding(horizontal = 28.dp, vertical = 13.dp),
            )
        }
    }
}

@Composable
private fun PowerMenuScope.ActionButton(action: Action, width: Dp, isTinted: Boolean = true) {
    RoundButton(
        label = labelOf(action, LocalContext.current),
        icon = iconOf(action, if (isTinted) look.buttonIconSize else look.buttonSize),
        size = look.buttonSize,
        fill = fillOf(action),
        labelSize = look.labelSize,
        modifier =
            Modifier.width(width)
                .clip(RoundedCornerShape(16.dp))
                .actionClickable(action)
                .alpha(if (action.isEnabled) 1f else DISABLED_ALPHA),
        isTinted = isTinted,
    )
}

@Composable
private fun PowerMenuScope.MoreButton(actions: List<Action>, width: Dp) {
    val context = LocalContext.current
    RoundButton(
        label = stringResource(com.android.internal.R.string.more_item_label),
        icon =
            remember(context) {
                context
                    .getDrawable(R.drawable.ic_more_vert)
                    ?.mutate()
                    ?.toBitmap(MORE_ICON_PX, MORE_ICON_PX)
                    ?.asImageBitmap()
            },
        size = look.buttonSize,
        fill = look.buttonFill,
        labelSize = look.labelSize,
        modifier =
            Modifier.width(width)
                .clip(RoundedCornerShape(16.dp))
                .clickable(role = Role.Button) { navigator.openMore(actions) },
    )
}

/** An icon in a circle with the [label] under it. One that is not tinted fills the circle. */
@Composable
private fun PowerMenuScope.RoundButton(
    label: String,
    icon: ImageBitmap?,
    size: Dp,
    fill: Color,
    labelSize: TextUnit,
    modifier: Modifier,
    iconSize: Dp = look.buttonIconSize,
    isTinted: Boolean = true,
) {
    Column(
        modifier.padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(size).background(fill, CircleShape), contentAlignment = Alignment.Center) {
            if (icon != null) {
                Image(
                    icon,
                    contentDescription = null,
                    modifier = Modifier.size(if (isTinted) iconSize else size),
                    colorFilter = if (isTinted) WhiteTint else null,
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            label,
            style = textStyle(labelSize, FontWeight.Medium),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}

@Composable
private fun PowerMenuScope.iconOf(action: Action, size: Dp): ImageBitmap? {
    val context = LocalContext.current
    val pixels = with(LocalDensity.current) { size.roundToPx() }
    return remember(context, action, version, pixels) {
        action.getIcon(context)?.toBitmap(pixels, pixels)?.asImageBitmap()
    }
}

private fun labelOf(action: Action, context: Context): String =
    action.message?.toString()
        ?: action.messageResId.takeIf { it != 0 }?.let(context::getString).orEmpty()

private fun PowerMenuScope.textStyle(size: TextUnit, weight: FontWeight) =
    TextStyle(
        color = Color.White,
        fontSize = size,
        fontWeight = weight,
        fontFamily = look.fontFamily,
        shadow = look.textShadow,
        textAlign = TextAlign.Center,
    )

private val WhiteTint = ColorFilter.tint(Color.White)
private val NameMinHeight = 48.dp
private val NameMinWidth = 104.dp
private val ItemWidth = 84.dp
private val GridItemWidth = 116.dp
private val ConfirmButtonSize = 96.dp
private val ConfirmIconSize = 40.dp
private const val MORE_ICON_PX = 96
private const val MAX_ROW = 4
private const val MAX_GRID = 6
private const val CLOSED_SCALE = .94f
private const val DISABLED_ALPHA = .4f
private const val PAGE_MILLIS = 150
