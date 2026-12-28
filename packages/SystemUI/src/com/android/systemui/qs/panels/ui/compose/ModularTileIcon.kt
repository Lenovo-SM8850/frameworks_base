/*
 * SPDX-FileCopyrightText: Evolution X
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.panels.ui.compose

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.cos.CosTileLottie
import com.android.systemui.cos.cosTileLottie
import com.android.systemui.qs.panels.ui.compose.infinitegrid.SmallTileContent

/**
 * The icon of a tile of the modular panel. A style with [ModularQsLook.tileClips] plays the clip of
 * the tile [spec] when [active] changes and rests on its ends. Other tiles have the icon of
 * [ModularQsLook.tileIcons], or what [iconProvider] has where that has none.
 */
@Composable
internal fun ModularTileIcon(
    spec: String?,
    active: Boolean,
    iconProvider: Context.() -> Icon,
    color: Color,
    size: @Composable () -> Dp,
    modifier: Modifier = Modifier,
) {
    val look = LocalModularQsLook.current
    val drawn =
        look.tileClips &&
            cosTileLottie(
                spec =
                    if (spec == "internet") {
                        CosTileLottie.internetSpec(LocalContext.current.iconProvider())
                    } else {
                        spec
                    },
                active = active,
                color = color,
                offColor = MaterialTheme.colorScheme.onSurface,
                size = size(),
                modifier = modifier,
            )
    if (!drawn) {
        val context = LocalContext.current
        val styleIcon = look.tileIcons?.tile(spec, active, context.iconProvider())
        SmallTileContent(
            iconProvider = styleIcon?.let { { Icon.Resource(it, null) } } ?: iconProvider,
            color = color,
            size = size,
            modifier = modifier,
        )
    }
}
