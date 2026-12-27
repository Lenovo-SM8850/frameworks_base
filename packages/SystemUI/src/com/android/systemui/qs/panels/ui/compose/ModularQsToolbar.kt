/*
 * Copyright (C) 2026 Evolution X
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.panels.ui.compose

import android.provider.Settings
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import com.android.compose.animation.Expandable
import com.android.compose.animation.scene.ContentScope
import com.android.compose.animation.scene.ElementKey
import com.android.systemui.animation.Expandable as SystemUiExpandable
import com.android.systemui.common.shared.model.Icon as IconModel
import com.android.systemui.common.ui.compose.Icon as SystemUiIcon
import com.android.systemui.common.ui.compose.load
import com.android.systemui.compose.modifiers.sysuiResTag
import com.android.systemui.cos.cosSpotLight
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.qs.footer.ui.compose.rememberSystemSettingEnabled
import com.android.systemui.qs.footer.ui.viewmodel.FooterActionsButtonViewModel
import com.android.systemui.qs.panels.ui.viewmodel.toolbar.ToolbarViewModel
import com.android.systemui.res.R
import kotlin.math.roundToInt

private val EditButtonWidth = 62.dp
private val EditButtonHeight = 34.dp
private val ActionButtonSize = 48.dp
internal val ModularQsSideToolbarWidth = ActionButtonSize
private val RoundButtonSize = 40.dp
private val ActionIconSize = 24.dp
private val HeaderButtonWidth = 44.dp
private val CompactHeaderButtonWidth = 36.dp
private val HeaderButtonHeight = 44.dp
private val HeaderGridGap = 12.dp

private val HeaderElement = ElementKey("ModularQs-header")

/** The row above the tiles, the same element in both panels of the combined shade. */
@Composable
internal fun ContentScope.ModularQsHeader(
    viewModel: ToolbarViewModel,
    clock: (@Composable (Modifier) -> Unit)?,
    others: () -> Float,
    modifier: Modifier = Modifier,
) {
    Element(HeaderElement, modifier) { ModularQsToolbar(viewModel, clock, others) }
}

/**
 * The row above the panel with the editor, the settings, the power menu and the user.
 *
 * @param clock the time and date of the looks that show them, null where the panel has none
 * @param others how much of the buttons beside the settings one shows, as only the open panel has
 *   them
 */
@Composable
private fun ModularQsToolbar(
    viewModel: ToolbarViewModel,
    clock: (@Composable (Modifier) -> Unit)?,
    others: () -> Float,
) {
    val look = LocalModularQsLook.current.toolbar
    val editViewModel =
        rememberViewModel("ModularQsToolbar") { viewModel.editModeButtonViewModelFactory.create() }
    val showEdit by rememberSystemSettingEnabled(Settings.System.QS_FOOTER_SHOW_EDIT)
    val showPower by rememberSystemSettingEnabled(Settings.System.QS_FOOTER_SHOW_POWER_MENU)
    val showSettings by rememberSystemSettingEnabled(Settings.System.QS_FOOTER_SHOW_SETTINGS)
    val onEdit: (() -> Unit)? =
        { editViewModel.onButtonClick() }
            .takeIf { showEdit && editViewModel.isEditButtonVisible }
    // Buttons that don't show keep their room, so that nothing moves when they come in.
    val othersShown by remember(others) { derivedStateOf { others() > 0f } }
    val fade = Modifier.graphicsLayer { alpha = others() }
    val isRound = look == ModularQsToolbarLook.ROUND
    val isHeader = look == ModularQsToolbarLook.TITLE || look == ModularQsToolbarLook.CLOCK
    val compact = LocalConfiguration.current.smallestScreenWidthDp < LargeScreenWidthDp
    // The header buttons are narrower than they are high on a phone, to leave room beside them.
    val buttonSize =
        when {
            isRound -> DpSize(RoundButtonSize, RoundButtonSize)
            isHeader ->
                DpSize(
                    if (compact) CompactHeaderButtonWidth else HeaderButtonWidth,
                    HeaderButtonHeight,
                )
            else -> DpSize(ActionButtonSize, ActionButtonSize)
        }
    val iconSize = if (isHeader) buttonSize.width / 2 else ActionIconSize
    // The grid adds its own spacing under the row.
    val gridGap =
        if (isHeader) {
            (HeaderGridGap - AxTileDefaults.TileSpacing * LocalTileScale.current)
                .coerceAtLeast(0.dp)
        } else {
            0.dp
        }
    Row(
        Modifier.fillMaxWidth().padding(bottom = gridGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when (look) {
            ModularQsToolbarLook.OUTLINED_EDIT -> onEdit?.let { OutlinedEditButton(it) }
            ModularQsToolbarLook.ROUND ->
                onEdit?.let { EditAction(it, isRound = true, buttonSize) }
            ModularQsToolbarLook.TITLE ->
                Text(
                    text = stringResource(R.string.harmony_control_centre),
                    color = ModularQsColors.onPanel(),
                    style = MaterialTheme.typography.headlineSmall,
                    maxLines = 1,
                    // Narrow panels leave little room beside the buttons.
                    autoSize =
                        TextAutoSize.StepBased(
                            minFontSize = 14.sp,
                            maxFontSize = MaterialTheme.typography.headlineSmall.fontSize,
                        ),
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            ModularQsToolbarLook.CLOCK -> clock?.invoke(Modifier.weight(1f))
            ModularQsToolbarLook.END -> Unit
        }
        // ColorOS shows the new state of a toggled round tile between the buttons.
        val tileStatus = LocalColorOSTileStatus.current.takeIf { isRound }
        if (tileStatus != null) {
            ColorOSTileStatusLine(
                tileStatus,
                color = ModularQsColors.onPanel(),
                modifier =
                    Modifier.weight(1f).padding(horizontal = LocalModularQsLook.current.spacing),
            )
        } else if (
            look != ModularQsToolbarLook.TITLE &&
                (look != ModularQsToolbarLook.CLOCK || clock == null)
        ) {
            Spacer(Modifier.weight(1f))
        }
        // The icons line up with the edge of the grid, not their touch targets.
        val edge = if (isRound) 0.dp else (buttonSize.width - iconSize) / 2
        val gap =
            when {
                isRound -> 10.dp
                isHeader && !compact -> 4.dp
                else -> 0.dp
            }
        Row(Modifier.offset(x = edge), Arrangement.spacedBy(gap)) {
            val edit: @Composable () -> Unit = {
                if (
                    look == ModularQsToolbarLook.END ||
                        look == ModularQsToolbarLook.TITLE ||
                        look == ModularQsToolbarLook.CLOCK
                ) {
                    onEdit?.let {
                        if (othersShown) {
                            EditAction(it, isRound = false, buttonSize, iconSize, fade)
                        } else {
                            Spacer(Modifier.size(buttonSize))
                        }
                    }
                }
            }
            val settings: @Composable () -> Unit = {
                viewModel.settingsButtonViewModel
                    ?.takeIf { showSettings }
                    ?.let {
                        ToolbarAction(
                            it,
                            isRound,
                            buttonSize,
                            iconSize,
                            "settings_button_container",
                        )
                    }
            }
            val power: @Composable () -> Unit = {
                if (showPower && othersShown) {
                    ToolbarAction(
                        viewModel.powerButtonViewModel,
                        isRound,
                        buttonSize,
                        iconSize,
                        "pm_lite",
                        fade,
                    )
                } else if (showPower) {
                    Spacer(Modifier.size(buttonSize))
                }
            }
            edit()
            if (look == ModularQsToolbarLook.CLOCK) {
                power()
                settings()
            } else {
                settings()
                power()
            }
            viewModel.userSwitcherViewModel
                ?.takeIf { othersShown }
                ?.let {
                    // It grows from the end of the row, where the settings button makes room.
                    val grow =
                        Modifier.layout { measurable, constraints ->
                            val placeable = measurable.measure(constraints)
                            val width = (placeable.width * others()).roundToInt()
                            layout(width, placeable.height) { placeable.placeRelative(0, 0) }
                        }
                    ToolbarAction(
                        it,
                        isRound,
                        buttonSize,
                        iconSize,
                        "multi_user_switch",
                        grow.then(fade),
                    )
                }
        }
    }
}

/** The buttons of [ModularQsToolbar] below each other, at the side of the panel in landscape. */
@Composable
internal fun ModularQsSideToolbar(viewModel: ToolbarViewModel, modifier: Modifier = Modifier) {
    val editViewModel =
        rememberViewModel("ModularQsSideToolbar") {
            viewModel.editModeButtonViewModelFactory.create()
        }
    val showEdit by rememberSystemSettingEnabled(Settings.System.QS_FOOTER_SHOW_EDIT)
    val showPower by rememberSystemSettingEnabled(Settings.System.QS_FOOTER_SHOW_POWER_MENU)
    val showSettings by rememberSystemSettingEnabled(Settings.System.QS_FOOTER_SHOW_SETTINGS)
    val isRound = LocalModularQsLook.current.toolbar == ModularQsToolbarLook.ROUND
    val buttonSize =
        if (isRound) DpSize(RoundButtonSize, RoundButtonSize)
        else DpSize(ActionButtonSize, ActionButtonSize)
    Column(
        modifier.width(ModularQsSideToolbarWidth),
        Arrangement.spacedBy(if (isRound) 10.dp else 0.dp),
        Alignment.CenterHorizontally,
    ) {
        if (showEdit && editViewModel.isEditButtonVisible) {
            EditAction({ editViewModel.onButtonClick() }, isRound, buttonSize)
        }
        viewModel.settingsButtonViewModel
            ?.takeIf { showSettings }
            ?.let {
                ToolbarAction(
                    it,
                    isRound,
                    buttonSize,
                    ActionIconSize,
                    "settings_button_container",
                )
            }
        if (showPower) {
            ToolbarAction(
                viewModel.powerButtonViewModel,
                isRound,
                buttonSize,
                ActionIconSize,
                "pm_lite",
            )
        }
        viewModel.userSwitcherViewModel?.let {
            ToolbarAction(
                it,
                isRound,
                buttonSize,
                ActionIconSize,
                "multi_user_switch",
            )
        }
    }
}

@Composable
private fun OutlinedEditButton(onClick: () -> Unit) {
    Expandable(
        color = Color.Transparent,
        shape = CircleShape,
        onClick = { onClick() },
        modifier = Modifier.sysuiResTag("qs_edit_mode_button"),
        useModifierBasedImplementation = true,
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier =
                Modifier.width(EditButtonWidth)
                    .height(EditButtonHeight)
                    .border(1.dp, ModularQsColors.onPanel().copy(alpha = .3f), CircleShape),
        ) {
            EditIcon(18.dp)
        }
    }
}

@Composable
private fun EditIcon(size: Dp) {
    Icon(
        imageVector = Icons.Outlined.Edit,
        contentDescription = stringResource(R.string.accessibility_quick_settings_edit),
        tint = ModularQsColors.onPanel(),
        modifier = Modifier.size(size),
    )
}

@Composable
private fun EditAction(
    onClick: () -> Unit,
    isRound: Boolean,
    size: DpSize,
    iconSize: Dp = ActionIconSize,
    modifier: Modifier = Modifier,
) {
    ActionButton(
        { onClick() },
        null,
        isRound,
        size,
        "qs_edit_mode_button",
        modifier,
    ) {
        // The pencil fills more of its box than the other icons.
        EditIcon(iconSize - 2.dp)
    }
}

@Composable
private fun ToolbarAction(
    model: FooterActionsButtonViewModel,
    isRound: Boolean,
    size: DpSize,
    iconSize: Dp,
    tag: String,
    modifier: Modifier = Modifier,
) {
    ActionButton(model.onClick, model.onLongClick, isRound, size, tag, modifier) {
        when (val icon = model.icon) {
            // The picture of the user keeps its colors.
            is IconModel.Loaded -> {
                val picture = remember(icon.drawable) { icon.drawable.toBitmap().asImageBitmap() }
                Image(
                    picture,
                    contentDescription = icon.contentDescription?.load(),
                    modifier = Modifier.size(iconSize).clip(CircleShape),
                )
            }
            is IconModel.Resource ->
                SystemUiIcon(
                    icon = icon,
                    tint = ModularQsColors.onPanel(),
                    modifier = Modifier.size(iconSize),
                )
        }
    }
}

@Composable
private fun ActionButton(
    onClick: (SystemUiExpandable) -> Unit,
    onLongClick: ((SystemUiExpandable) -> Unit)?,
    isRound: Boolean,
    size: DpSize,
    tag: String,
    modifier: Modifier = Modifier,
    icon: @Composable () -> Unit,
) {
    val light =
        if (isRound && LocalModularQsLook.current.cosTouch) Modifier.cosSpotLight(CircleShape)
        else Modifier
    val button: @Composable (Modifier) -> Unit = { buttonModifier ->
        Expandable(
            color = Color.Transparent,
            shape = CircleShape,
            onClick = onClick,
            onLongClick = onLongClick,
            modifier = buttonModifier.sysuiResTag(tag),
            useModifierBasedImplementation = true,
            defaultMinSize = !isRound && size.width >= ActionButtonSize,
        ) {
            Box(Modifier.size(size).then(light), contentAlignment = Alignment.Center) { icon() }
        }
    }
    if (!isRound) {
        button(modifier)
        return
    }
    // The surface is as large as the button, not its touch target. It is outside the expandable,
    // which draws nothing while its dialog shows or closes.
    Box(modifier, contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(size)
                .modularSurface(CircleShape)
                .background(ModularQsColors.surface(), CircleShape)
        )
        button(Modifier)
    }
}
