/*
 * Copyright (C) 2026 Evolution X
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.panels.ui.compose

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
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Refresh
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
import androidx.compose.ui.graphics.vector.ImageVector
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

/**
 * The row above the tiles, the same element in the collapsed and in the open panel.
 *
 * @param clock the time and date of the look that shows them, null where the panel has none
 * @param others how much of the buttons beside the settings one shows, as only the open panel has
 *   them
 */
@Composable
internal fun ContentScope.ModularQsHeader(
    viewModel: ToolbarViewModel,
    clock: (@Composable (Modifier) -> Unit)?,
    modifier: Modifier = Modifier,
    others: () -> Float = { 1f },
) {
    Element(HeaderElement, modifier) { ModularQsToolbar(viewModel, clock, others) }
}

/** The row with the editor, the settings and the power menu. */
@Composable
private fun ModularQsToolbar(
    viewModel: ToolbarViewModel,
    clock: (@Composable (Modifier) -> Unit)?,
    others: () -> Float,
) {
    val look = LocalModularQsLook.current.toolbar
    val editViewModel =
        rememberViewModel("ModularQsToolbar") { viewModel.editModeButtonViewModelFactory.create() }
    val onEdit: (() -> Unit)? =
        { editViewModel.onButtonClick() }.takeIf { editViewModel.isEditButtonVisible }
    // Buttons that don't show keep their room, so that nothing moves when they come in.
    val othersShown by remember(others) { derivedStateOf { others() > 0f } }
    val fade = Modifier.graphicsLayer { alpha = others() }
    val isRound = look == ModularQsToolbarLook.ROUND
    val isHeader = look == ModularQsToolbarLook.TITLE || look == ModularQsToolbarLook.CLOCK
    val compact = LocalConfiguration.current.smallestScreenWidthDp < LargeScreenWidthDp
    // The header buttons are narrower than they are high on a phone, to leave room beside them.
    val buttonSize =
        if (isHeader) {
            DpSize(if (compact) CompactHeaderButtonWidth else HeaderButtonWidth, HeaderButtonHeight)
        } else {
            actionButtonSize(isRound)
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
            ModularQsToolbarLook.ROUND -> onEdit?.let { EditAction(it, isRound = true) }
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
            // The title and the time take the free width themselves.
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
            if (look == ModularQsToolbarLook.END || isHeader) {
                onEdit?.let {
                    if (othersShown) {
                        EditAction(it, isRound = false, fade, buttonSize, iconSize)
                    } else {
                        Spacer(Modifier.size(buttonSize))
                    }
                }
            }
            val settings: @Composable () -> Unit = {
                viewModel.settingsButtonViewModel?.let {
                    ToolbarAction(
                        it,
                        isRound,
                        "settings_button_container",
                        size = buttonSize,
                        iconSize = iconSize,
                    )
                }
            }
            val power: @Composable () -> Unit = {
                if (othersShown) {
                    ToolbarAction(
                        viewModel.powerButtonViewModel,
                        isRound,
                        "pm_lite",
                        fade,
                        buttonSize,
                        iconSize,
                    )
                } else {
                    Spacer(Modifier.size(buttonSize))
                }
            }
            if (look == ModularQsToolbarLook.CLOCK) {
                power()
                settings()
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
                            "multi_user_switch",
                            grow.then(fade),
                            buttonSize,
                            iconSize,
                        )
                    }
            } else {
                settings()
                power()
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
    val isRound = LocalModularQsLook.current.toolbar == ModularQsToolbarLook.ROUND
    Column(
        modifier.width(ModularQsSideToolbarWidth),
        Arrangement.spacedBy(if (isRound) 10.dp else 0.dp),
        Alignment.CenterHorizontally,
    ) {
        if (editViewModel.isEditButtonVisible) {
            EditAction({ editViewModel.onButtonClick() }, isRound)
        }
        viewModel.settingsButtonViewModel?.let {
            ToolbarAction(it, isRound, "settings_button_container")
        }
        ToolbarAction(viewModel.powerButtonViewModel, isRound, "pm_lite")
    }
}

/** The buttons of the editor in the place of [ModularQsSideToolbar]. */
@Composable
internal fun ModularQsSideEditToolbar(
    onLeave: () -> Unit,
    onDone: () -> Unit,
    onReset: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isRound = LocalModularQsLook.current.toolbar == ModularQsToolbarLook.ROUND
    Column(
        modifier.width(ModularQsSideToolbarWidth),
        Arrangement.spacedBy(if (isRound) 10.dp else 0.dp),
        Alignment.CenterHorizontally,
    ) {
        EditorAction(
            onLeave,
            Icons.AutoMirrored.Outlined.ArrowBack,
            stringResource(com.android.internal.R.string.action_bar_up_description),
            isRound,
            "qs_edit_leave_button",
        )
        EditorAction(
            onDone,
            Icons.Outlined.Check,
            stringResource(R.string.quick_settings_done),
            isRound,
            "qs_edit_done_button",
        )
        EditorAction(
            onReset,
            Icons.Outlined.Refresh,
            stringResource(com.android.internal.R.string.reset),
            isRound,
            "qs_edit_reset_button",
        )
    }
}

@Composable
private fun EditorAction(
    onClick: () -> Unit,
    icon: ImageVector,
    description: String,
    isRound: Boolean,
    tag: String,
) {
    ActionButton({ onClick() }, null, isRound, tag, actionButtonSize(isRound)) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = ModularQsColors.onPanel(),
            modifier = Modifier.size(ActionIconSize),
        )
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

/** The size of a button that is not in a row with a title or the time. */
private fun actionButtonSize(isRound: Boolean): DpSize {
    val size = if (isRound) RoundButtonSize else ActionButtonSize
    return DpSize(size, size)
}

@Composable
private fun EditAction(
    onClick: () -> Unit,
    isRound: Boolean,
    modifier: Modifier = Modifier,
    size: DpSize = actionButtonSize(isRound),
    iconSize: Dp = ActionIconSize,
) {
    ActionButton({ onClick() }, null, isRound, "qs_edit_mode_button", size, modifier) {
        // The pencil fills more of its box than the other icons.
        EditIcon(iconSize - 2.dp)
    }
}

@Composable
private fun ToolbarAction(
    model: FooterActionsButtonViewModel,
    isRound: Boolean,
    tag: String,
    modifier: Modifier = Modifier,
    size: DpSize = actionButtonSize(isRound),
    iconSize: Dp = ActionIconSize,
) {
    ActionButton(model.onClick, model.onLongClick, isRound, tag, size, modifier) {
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
    tag: String,
    size: DpSize,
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
