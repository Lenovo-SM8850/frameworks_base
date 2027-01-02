/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.settingslib.spa.widget.dialog

import android.view.Gravity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import com.android.settingslib.spa.framework.theme.LocalSettingsLook

/** The shape of a dialog in the look of Settings, or [stock] without one. */
@Composable
internal fun lookDialogShape(stock: Shape): Shape = LocalSettingsLook.current?.dialogShape ?: stock

/** Moves the dialog that this is called in to the bottom, in a look that has them there. */
@Composable
internal fun PlaceLookDialog() {
    val look = LocalSettingsLook.current?.takeIf { it.isDialogAtBottom } ?: return
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window ?: return
    val margin = with(LocalDensity.current) { look.dialogMargin.roundToPx() }
    SideEffect {
        window.setGravity(Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        window.attributes = window.attributes.apply { y = margin }
    }
}
