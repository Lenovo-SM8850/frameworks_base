/*
 * Copyright (C) 2026 Evolution X
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.panels.ui.compose

import android.provider.Settings
import androidx.compose.foundation.Image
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.android.compose.animation.Expandable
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

private val EditButtonWidth = 62.dp
private val EditButtonHeight = 34.dp
private val ActionButtonSize = 48.dp
internal val ModularQsSideToolbarWidth = ActionButtonSize
private val RoundButtonSize = 40.dp
private val ActionIconSize = 24.dp

/** The row above the open panel with the editor, the settings, the power menu and the user. */
@Composable
internal fun ModularQsToolbar(viewModel: ToolbarViewModel, modifier: Modifier = Modifier) {
    val look = LocalModularQsLook.current.toolbar
    val editViewModel =
        rememberViewModel("ModularQsToolbar") { viewModel.editModeButtonViewModelFactory.create() }
    val showEdit by rememberSystemSettingEnabled(Settings.System.QS_FOOTER_SHOW_EDIT)
    val showPower by rememberSystemSettingEnabled(Settings.System.QS_FOOTER_SHOW_POWER_MENU)
    val showSettings by rememberSystemSettingEnabled(Settings.System.QS_FOOTER_SHOW_SETTINGS)
    val onEdit: (() -> Unit)? =
        { editViewModel.onButtonClick() }
            .takeIf { showEdit && editViewModel.isEditButtonVisible }
    val isRound = look == ModularQsToolbarLook.ROUND
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        when (look) {
            ModularQsToolbarLook.OUTLINED_EDIT -> onEdit?.let { OutlinedEditButton(it) }
            ModularQsToolbarLook.ROUND -> onEdit?.let { EditAction(it, isRound = true) }
            ModularQsToolbarLook.TITLE ->
                Text(
                    text = stringResource(R.string.harmony_control_centre),
                    color = ModularQsColors.onPanel(),
                    style = MaterialTheme.typography.headlineSmall,
                )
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
        } else {
            Spacer(Modifier.weight(1f))
        }
        // The icons line up with the edge of the grid, not their touch targets.
        val edge = if (isRound) 0.dp else (ActionButtonSize - ActionIconSize) / 2
        Row(Modifier.offset(x = edge), Arrangement.spacedBy(if (isRound) 10.dp else 0.dp)) {
            if (look == ModularQsToolbarLook.END || look == ModularQsToolbarLook.TITLE) {
                onEdit?.let { EditAction(it, isRound = false) }
            }
            viewModel.settingsButtonViewModel
                ?.takeIf { showSettings }
                ?.let {
                    ToolbarAction(it, isRound, Modifier.sysuiResTag("settings_button_container"))
                }
            if (showPower) {
                ToolbarAction(
                    viewModel.powerButtonViewModel,
                    isRound,
                    Modifier.sysuiResTag("pm_lite"),
                )
            }
            viewModel.userSwitcherViewModel?.let {
                ToolbarAction(it, isRound, Modifier.sysuiResTag("multi_user_switch"))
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
    Column(
        modifier.width(ModularQsSideToolbarWidth),
        Arrangement.spacedBy(if (isRound) 10.dp else 0.dp),
        Alignment.CenterHorizontally,
    ) {
        if (showEdit && editViewModel.isEditButtonVisible) {
            EditAction({ editViewModel.onButtonClick() }, isRound)
        }
        viewModel.settingsButtonViewModel
            ?.takeIf { showSettings }
            ?.let {
                ToolbarAction(it, isRound, Modifier.sysuiResTag("settings_button_container"))
            }
        if (showPower) {
            ToolbarAction(viewModel.powerButtonViewModel, isRound, Modifier.sysuiResTag("pm_lite"))
        }
        viewModel.userSwitcherViewModel?.let {
            ToolbarAction(it, isRound, Modifier.sysuiResTag("multi_user_switch"))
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
private fun EditAction(onClick: () -> Unit, isRound: Boolean) {
    ActionButton({ onClick() }, null, isRound, Modifier.sysuiResTag("qs_edit_mode_button")) {
        EditIcon(22.dp)
    }
}

@Composable
private fun ToolbarAction(
    model: FooterActionsButtonViewModel,
    isRound: Boolean,
    modifier: Modifier = Modifier,
) {
    ActionButton(model.onClick, model.onLongClick, isRound, modifier) {
        when (val icon = model.icon) {
            // The picture of the user keeps its colors.
            is IconModel.Loaded -> {
                val picture = remember(icon.drawable) { icon.drawable.toBitmap().asImageBitmap() }
                Image(
                    picture,
                    contentDescription = icon.contentDescription?.load(),
                    modifier = Modifier.size(ActionIconSize).clip(CircleShape),
                )
            }
            is IconModel.Resource ->
                SystemUiIcon(
                    icon = icon,
                    tint = ModularQsColors.onPanel(),
                    modifier = Modifier.size(ActionIconSize),
                )
        }
    }
}

@Composable
private fun ActionButton(
    onClick: (SystemUiExpandable) -> Unit,
    onLongClick: ((SystemUiExpandable) -> Unit)?,
    isRound: Boolean,
    modifier: Modifier = Modifier,
    icon: @Composable () -> Unit,
) {
    val light =
        if (isRound && LocalModularQsLook.current.cosTouch) Modifier.cosSpotLight(CircleShape)
        else Modifier
    Expandable(
        color = if (isRound) ModularQsColors.surface() else Color.Transparent,
        shape = CircleShape,
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = if (isRound) modifier.modularSurface(CircleShape).then(light) else modifier,
        useModifierBasedImplementation = true,
        defaultMinSize = !isRound,
    ) {
        Box(
            Modifier.size(if (isRound) RoundButtonSize else ActionButtonSize),
            contentAlignment = Alignment.Center,
        ) {
            icon()
        }
    }
}
