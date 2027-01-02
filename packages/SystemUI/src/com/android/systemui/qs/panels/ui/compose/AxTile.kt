/*
 * Copyright (C) 2025-2026 AxionOS
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.systemui.qs.panels.ui.compose

import android.content.Context
import android.content.res.Resources
import android.service.quicksettings.Tile.STATE_ACTIVE
import android.service.quicksettings.Tile.STATE_INACTIVE
import android.service.quicksettings.Tile.STATE_UNAVAILABLE
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalSoundEffect
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.trace
import com.android.compose.animation.Expandable
import com.android.compose.animation.bounceable
import com.android.compose.animation.rememberExpandableController
import com.android.compose.animation.scene.ContentScope
import com.android.compose.modifiers.thenIf
import com.android.mechanics.compose.modifier.verticalFadeContentReveal
import com.android.mechanics.compose.modifier.verticalTactileSurfaceReveal
import com.android.systemui.Flags
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.cos.CosSpotLightMedium
import com.android.systemui.cos.cosPress
import com.android.systemui.cos.cosSpotLight
import com.android.systemui.haptics.msdl.qs.TileHapticsViewModel
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.qs.flags.QsDetailedView
import com.android.systemui.qs.panels.shared.model.AxQsSpan
import com.android.systemui.qs.panels.ui.compose.BounceableInfo
import com.android.systemui.qs.panels.ui.compose.infinitegrid.CommonTileDefaults.InactiveTileCornerRadius
import com.android.systemui.qs.panels.ui.compose.infinitegrid.CommonTileDefaults.longPressLabelMoreDetails
import com.android.systemui.qs.panels.ui.compose.infinitegrid.CommonTileDefaults.longPressLabelSettings
import com.android.systemui.qs.panels.ui.compose.infinitegrid.SmallTileContent
import com.android.systemui.qs.panels.ui.compose.infinitegrid.TileColors
import com.android.systemui.qs.panels.ui.compose.infinitegrid.bounceScale
import com.android.systemui.qs.panels.ui.compose.infinitegrid.rememberTileHaptic
import com.android.systemui.qs.panels.ui.compose.infinitegrid.verticalSquish
import com.android.systemui.qs.panels.ui.viewmodel.AccessibilityUiState
import com.android.systemui.qs.panels.ui.viewmodel.BounceableTileViewModel
import com.android.systemui.qs.panels.ui.viewmodel.DetailsViewModel
import com.android.systemui.qs.panels.ui.viewmodel.IconProvider
import com.android.systemui.qs.panels.ui.viewmodel.TileUiState
import com.android.systemui.qs.panels.ui.viewmodel.TileViewModel
import com.android.systemui.qs.panels.ui.viewmodel.toIconProvider
import com.android.systemui.qs.panels.ui.viewmodel.toUiState
import com.android.systemui.qs.pipeline.shared.TileSpec
import com.android.systemui.qs.tileimpl.QSTileImpl
import com.android.systemui.qs.tiles.RemixSoundTile
import com.android.systemui.qs.tiles.ringer.QuietSoundEffect
import com.android.systemui.qs.tiles.ringer.RingerModeFeedback
import com.android.systemui.qs.ui.compose.borderOnFocus
import com.android.systemui.res.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@Composable
fun ContentScope.AxTile(
    tile: TileViewModel,
    iconOnly: Boolean,
    squishiness: () -> Float,
    coroutineScope: CoroutineScope,
    bounceableInfo: BounceableInfo?,
    tileHapticsViewModelFactory: TileHapticsViewModel.Factory?,
    interactionSource: MutableInteractionSource?,
    modifier: Modifier = Modifier,
    isVisible: () -> Boolean = { true },
    requestToggleTextFeedback: (TileSpec) -> Unit = {},
    detailsViewModel: DetailsViewModel?,
    enableRevealEffect: Boolean = false,
    span: AxQsSpan = if (iconOnly) AxQsSpan.TileDefault else AxQsSpan.TileWideDefault,
    fillHeight: Boolean = span.rows > 1,
    compactIconSize: Dp = AxTileDefaults.IconSize,
    tileShapeOverride: RoundedCornerShape? = null,
) {
    // The tile answers in the mode it changes to, not in the old one.
    if (RingerModeFeedback.isAnsweredBy(tile.spec) && LocalSoundEffect.current != QuietSoundEffect) {
        CompositionLocalProvider(LocalSoundEffect provides QuietSoundEffect) {
            AxTile(
                tile = tile,
                iconOnly = iconOnly,
                squishiness = squishiness,
                coroutineScope = coroutineScope,
                bounceableInfo = bounceableInfo,
                tileHapticsViewModelFactory = tileHapticsViewModelFactory,
                interactionSource = interactionSource,
                modifier = modifier,
                isVisible = isVisible,
                requestToggleTextFeedback = requestToggleTextFeedback,
                detailsViewModel = detailsViewModel,
                enableRevealEffect = enableRevealEffect,
                span = span,
                fillHeight = fillHeight,
                compactIconSize = compactIconSize,
                tileShapeOverride = tileShapeOverride,
            )
        }
        return
    }
    trace(tile.spec.spec) {
        val compact = span.columns == 1
        val currentBounceableInfo by rememberUpdatedState(bounceableInfo)
        val res = axResources()

        val tileUiState by
            produceState(tile.currentState.toUiState(res), tile, res) {
                tile.state.collect { value = it.toUiState(res) }
            }

        val icon by
            produceState(tile.currentState.toIconProvider(), tile) {
                tile.state.collect { value = it.toIconProvider() }
            }

        // A style may draw the sound mode tile lit in every mode, the mode is in its icon and
        // colors.
        val soundAccent =
            if (tile.spec.spec == RemixSoundTile.TILE_SPEC) {
                ModularQsColors.palette.soundAccents?.let { (ring, other) ->
                    if (icon.showsSilencedRinger()) other else ring
                }
            } else {
                null
            }
        val uiState =
            if (soundAccent != null) {
                tileUiState.copy(visualState = STATE_ACTIVE)
            } else {
                tileUiState
            }
        val isClickable = uiState.visualState != STATE_UNAVAILABLE
        val toggleStatus = LocalColorOSTileStatus.current

        val isDualTarget = uiState.handlesToggleClick
        val is2x2 = span.columns == 2 && span.rows == 2
        val isOneByOne = span.columns == 1 && span.rows == 1
        val look = LocalModularQsLook.current
        val stateColors =
            AxTileColorsDefaults.getColorForState(
                uiState,
                compact,
                isDualTarget,
                is2x2,
                isOneByOne,
            )
        val colors =
            if (uiState.visualState == STATE_ACTIVE) {
                ModularQsColors.accented(tile.spec.spec, stateColors, isOneByOne, soundAccent)
            } else {
                stateColors
            }
        val hapticsViewModel: TileHapticsViewModel? =
            if (rememberTileHaptic()) {
                rememberViewModel(traceName = "TileHapticsViewModel") {
                    tileHapticsViewModelFactory?.create(tile)
                }
            } else {
                null
            }

        val defaultTileShape =
            when {
                span.rows == 1 -> look.pillShape
                else -> LocalModularQsLook.current.cardShape
            }
        val tileShape = tileShapeOverride ?: defaultTileShape
        val animatedColor by animateColorAsState(colors.background, label = "QSTileBackgroundColor")
        val animatedChipColor by
            animateColorAsState(colors.iconBackground, label = "QSTileIconChipColor")

        val surfaceRevealModifier: Modifier
        val contentRevealModifier: Modifier
        if (enableRevealEffect) {
            surfaceRevealModifier =
                Modifier.verticalTactileSurfaceReveal(label = tile.spec.spec)
            contentRevealModifier = Modifier.verticalFadeContentReveal(label = tile.spec.spec)
        } else {
            surfaceRevealModifier = Modifier
            contentRevealModifier = Modifier
        }

        val ownInteractionSource = remember { MutableInteractionSource() }
        val pressSource = interactionSource ?: ownInteractionSource
        val touchModifier =
            if (look.cosTouch) {
                Modifier.cosPress(pressSource).cosSpotLight(tileShape, CosSpotLightMedium)
            } else if (look.hyperOsTouch) {
                Modifier.hyperOsPress(pressSource)
            } else {
                Modifier
            }

        AxTileExpandable(
            color = { animatedColor },
            shape = tileShape,
            squishiness = squishiness,
            hapticsViewModel = hapticsViewModel,
            modifier =
                modifier
                    .then(surfaceRevealModifier)
                    .fillMaxWidth()
                    .then(touchModifier)
                    .modularSurface(tileShape)
                    .thenIf(currentBounceableInfo != null && !look.cosTouch) {
                        Modifier.bounceable(
                            currentBounceableInfo!!.bounceable,
                            currentBounceableInfo!!.previousTile,
                            currentBounceableInfo!!.nextTile,
                            orientation = Orientation.Horizontal,
                            bounceEnd = currentBounceableInfo!!.bounceEnd,
                        )
                    }
                    .borderOnFocus(color = MaterialTheme.colorScheme.secondary, tileShape.topEnd),
        ) { expandable ->
            // A tile with an icon to toggle it shows its details, which lead on to the settings.
            val useLongClickToSettings = !(isDualTarget && isClickable)
            val longClick: (() -> Unit)? =
                {
                    hapticsViewModel?.setTileInteractionState(
                        TileHapticsViewModel.TileInteractionState.LONG_CLICKED
                    )

                    if (useLongClickToSettings) {
                        tile.settingsClick(expandable)
                    } else {
                        tile.mainClick(expandable)
                    }
                }
                .takeIf { !useLongClickToSettings || uiState.handlesSettingsClick }

            val bounceContainer = uiState.isToggleable && (compact || !isDualTarget)
            val contentBounceable =
                remember(currentBounceableInfo) {
                    currentBounceableInfo?.bounceable ?: BounceableTileViewModel()
                }
            AxTileContainer(
                interactionSource =
                    if (look.cosTouch || look.hyperOsTouch) pressSource
                    else interactionSource.takeIf { bounceContainer },
                onClick = onClick@{
                    if (!isClickable) return@onClick

                    val hasDetails =
                        QsDetailedView.isEnabled &&
                            detailsViewModel?.onTileClicked(tile.spec) == true
                    if (hasDetails) return@onClick

                    if (compact && isDualTarget) {
                        tile.toggleClick()
                    } else {
                        tile.mainClick(expandable)
                    }

                    hapticsViewModel?.setTileInteractionState(
                        TileHapticsViewModel.TileInteractionState.CLICKED
                    )

                    coroutineScope.launch {
                        if (!bounceContainer) {
                            currentBounceableInfo?.bounceable?.animateContentBounce(compact)
                        }
                    }
                    if (uiState.isToggleable && compact) {
                        requestToggleTextFeedback(tile.spec)
                        toggleStatus?.onToggled(tile, tileUiState)
                    }
                },
                onLongClick = longClick,
                accessibilityUiState = uiState.accessibilityUiState,
                iconOnly = compact,
                isDualTarget = isDualTarget,
                longPressShowsDetails = !useLongClickToSettings,
                fillHeight = fillHeight,
                modifier = contentRevealModifier,
            ) {
                val iconProvider: Context.() -> Icon = { getAxTileIcon(icon = icon) }
                AnimatedContent(
                    targetState = compact,
                    transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
                    label = "AxTileLayout",
                    modifier = Modifier.fillMaxSize(),
                ) { isCompact ->
                    Box(Modifier.fillMaxSize()) {
                        if (isCompact) {
                            if (isOneByOne && look.labelInTile) {
                                Column(
                                    modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center,
                                ) {
                                    SmallTileContent(
                                        iconProvider = iconProvider,
                                        color = colors.icon,
                                        size = { AxTileDefaults.IconSize },
                                    )
                                    // Measured last, so that it gives way to a large label.
                                    Spacer(Modifier.weight(1f, fill = false).height(8.dp))
                                    Text(
                                        text = uiState.label,
                                        color = colors.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                        textAlign = TextAlign.Center,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            } else if (isOneByOne) {
                                ModularTileIcon(
                                    spec = tile.spec.spec,
                                    active = uiState.visualState == STATE_ACTIVE,
                                    iconProvider = iconProvider,
                                    color = colors.icon,
                                    size = { compactIconSize },
                                    modifier =
                                        Modifier.align(Alignment.Center).bounceScale {
                                            contentBounceable.iconBounceScale
                                        },
                                )
                            } else {
                                Box(
                                    modifier =
                                        Modifier.align(Alignment.Center)
                                            .bounceScale { contentBounceable.iconBounceScale }
                                            .size(
                                                AxTileDefaults.LargeIconContainerSize *
                                                    LocalTileScale.current
                                            )
                                            .background(animatedChipColor, CircleShape),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    ModularTileIcon(
                                        spec = tile.spec.spec,
                                        active = uiState.visualState == STATE_ACTIVE,
                                        iconProvider = iconProvider,
                                        color = colors.icon,
                                        size = { compactIconSize },
                                    )
                                }
                            }
                        } else if (is2x2 && tile.spec.spec == BLUETOOTH_TILE_SPEC) {
                            ModularBluetoothTileContent(
                                label = uiState.label,
                                secondaryLabel = uiState.secondaryLabel,
                                iconProvider = iconProvider,
                                colors = colors,
                                isActive = uiState.visualState == STATE_ACTIVE,
                                onToggle =
                                    {
                                        hapticsViewModel?.setTileInteractionState(
                                            TileHapticsViewModel.TileInteractionState.CLICKED
                                        )
                                        tile.toggleClick()
                                    }
                                    .takeIf { isDualTarget && isClickable },
                            )
                        } else {
                            val iconShape by AxTileColorsDefaults.animateIconShapeAsState(uiState.visualState)
                            val secondaryClick: (() -> Unit)? =
                                {
                                    hapticsViewModel?.setTileInteractionState(
                                        TileHapticsViewModel.TileInteractionState.CLICKED
                                    )
                                    tile.toggleClick()
                                }
                                .takeIf { isDualTarget }
                            AxLargeTileContent(
                                spec = tile.spec.spec,
                                label = uiState.label,
                                secondaryLabel = uiState.secondaryLabel,
                                iconProvider = iconProvider,
                                sideDrawable = uiState.sideDrawable,
                                colors = colors,
                                iconShape = iconShape,
                                tileState = uiState.visualState,
                                toggleClick = secondaryClick,
                                onLongClick = longClick,
                                longPressShowsDetails = !useLongClickToSettings,
                                accessibilityUiState = uiState.accessibilityUiState,
                                squishiness = squishiness,
                                span = span,
                                textScale = { contentBounceable.textBounceScale },
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AxTileExpandable(
    color: () -> Color,
    shape: Shape,
    squishiness: () -> Float,
    hapticsViewModel: TileHapticsViewModel?,
    modifier: Modifier = Modifier,
    content: @Composable (com.android.systemui.animation.Expandable) -> Unit,
) {
    Expandable(
        controller = rememberExpandableController(color = color, shape = shape),
        modifier = modifier.clip(shape).verticalSquish(squishiness),
        useModifierBasedImplementation = true,
    ) {
        content(hapticsViewModel?.createStateAwareExpandable(it) ?: it)
    }
}

@Composable
fun AxTileContainer(
    onClick: (() -> Unit)?,
    onLongClick: (() -> Unit)?,
    accessibilityUiState: AccessibilityUiState,
    iconOnly: Boolean,
    isDualTarget: Boolean,
    interactionSource: MutableInteractionSource?,
    modifier: Modifier = Modifier,
    longPressShowsDetails: Boolean = isDualTarget,
    fillHeight: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val tileHeight = AxTileDefaults.TileHeight * LocalTileScale.current
    Box(
        modifier =
            modifier
                .thenIf(fillHeight) { Modifier.fillMaxHeight() }
                .thenIf(!fillHeight) { Modifier.height(tileHeight) }
                .fillMaxWidth()
                .axTileCombinedClickable(
                    onClick = onClick ?: {},
                    onLongClick = onLongClick,
                    accessibilityUiState = accessibilityUiState,
                    interactionSource = interactionSource,
                    iconOnly = iconOnly,
                    isDualTarget = isDualTarget,
                    longPressShowsDetails = longPressShowsDetails,
                ),
        content = content,
    )
}

@Composable
private fun Modifier.axTileCombinedClickable(
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    accessibilityUiState: AccessibilityUiState,
    interactionSource: MutableInteractionSource?,
    iconOnly: Boolean,
    isDualTarget: Boolean,
    longPressShowsDetails: Boolean,
): Modifier {
    val longPressLabel =
        if (longPressShowsDetails) longPressLabelMoreDetails() else longPressLabelSettings()
    return combinedClickable(
            onClick = onClick,
            onLongClick = onLongClick,
            onClickLabel = accessibilityUiState.clickLabel,
            onLongClickLabel = longPressLabel,
            hapticFeedbackEnabled = !Flags.msdlFeedback() && rememberTileHaptic(),
            interactionSource = interactionSource,
        )
        .semantics {
            val accessibilityRole =
                if (iconOnly && isDualTarget) {
                    Role.Switch
                } else {
                    accessibilityUiState.accessibilityRole
                }
            if (accessibilityRole == Role.Switch) {
                accessibilityUiState.toggleableState?.let { toggleableState = it }
            }
            role = accessibilityRole
            stateDescription = accessibilityUiState.stateDescription
        }
        .thenIf(iconOnly) {
            Modifier.semantics { contentDescription = accessibilityUiState.contentDescription }
        }
}

internal fun Context.getAxTileIcon(icon: IconProvider): Icon {
    return icon.icon?.let {
        when (it) {
            is QSTileImpl.ResourceIcon -> Icon.Resource(it.resId, null)
            is QSTileImpl.DrawableIconWithRes ->
                Icon.Loaded(it.getDrawable(this), null, it.resourceId)
            else -> Icon.Loaded(it.getDrawable(this), null)
        }
    } ?: Icon.Resource(R.drawable.ic_error_outline, null)
}

object AxTileColorsDefaults {
    val ActiveIconCornerRadius = 16.dp
    val ActiveTileCornerRadius = 24.dp

    @Composable
    @ReadOnlyComposable
    fun backgroundTileColors(): Color {
        return ModularQsColors.surface()
    }

    @Composable
    @ReadOnlyComposable
    fun activeTileColors(): TileColors =
        TileColors(
            background = backgroundTileColors(),
            iconBackground = MaterialTheme.colorScheme.primary,
            label = MaterialTheme.colorScheme.onSurface,
            secondaryLabel = MaterialTheme.colorScheme.onSurface,
            icon = MaterialTheme.colorScheme.onPrimary,
        )

    @Composable
    @ReadOnlyComposable
    fun inactiveTileColors(): TileColors {
        val onSurface = MaterialTheme.colorScheme.onSurface
        return TileColors(
            background = backgroundTileColors(),
            iconBackground = ModularQsColors.chip(),
            label = onSurface,
            secondaryLabel = onSurface,
            icon = ModularQsColors.palette.offIcon,
        )
    }

    @Composable
    @ReadOnlyComposable
    fun unavailableTileColors(): TileColors {
        val bgColor = ModularQsColors.unavailableSurface()
        // On glass the usual 38% disappears.
        val alpha = if (ModularQsColors.palette.surfaceOffGlass != null) .55f else .38f
        val textColor = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha)
        return TileColors(
            background = bgColor,
            iconBackground = ModularQsColors.palette.unavailableChip ?: bgColor,
            label = textColor,
            secondaryLabel = textColor,
            icon = ModularQsColors.palette.unavailableIcon ?: textColor,
        )
    }

    @Composable
    @ReadOnlyComposable
    fun activeDualTargetTileColors(): TileColors =
        TileColors(
            background = backgroundTileColors(),
            iconBackground = MaterialTheme.colorScheme.primary,
            label = MaterialTheme.colorScheme.onSurface,
            secondaryLabel = MaterialTheme.colorScheme.onSurface,
            icon = MaterialTheme.colorScheme.onPrimary,
        )

    @Composable
    @ReadOnlyComposable
    fun inactiveDualTileColors(): TileColors {
        val onSurface = MaterialTheme.colorScheme.onSurface
        return TileColors(
            background = backgroundTileColors(),
            iconBackground = ModularQsColors.chip(),
            label = onSurface,
            secondaryLabel = onSurface,
            icon = ModularQsColors.palette.offIcon,
        )
    }

    @Composable
    @ReadOnlyComposable
    fun dualTargetTileColors(state: Int): TileColors =
        when (state) {
            STATE_ACTIVE -> activeDualTargetTileColors()
            STATE_INACTIVE -> inactiveDualTileColors()
            else -> unavailableTileColors()
        }

    @Composable
    @ReadOnlyComposable
    fun activeCompactTileColors(): TileColors =
        TileColors(
            background = MaterialTheme.colorScheme.primary,
            iconBackground = Color.Transparent,
            label = MaterialTheme.colorScheme.onPrimary,
            secondaryLabel = MaterialTheme.colorScheme.onPrimary,
            icon = MaterialTheme.colorScheme.onPrimary,
        )

    @Composable
    @ReadOnlyComposable
    fun inactiveCompactTileColors(): TileColors =
        TileColors(
            background = ModularQsColors.palette.smallSurface ?: backgroundTileColors(),
            iconBackground = Color.Transparent,
            label = MaterialTheme.colorScheme.onSurface,
            secondaryLabel = MaterialTheme.colorScheme.onSurface,
            icon = ModularQsColors.palette.offIcon,
        )

    @Composable
    @ReadOnlyComposable
    fun compactTileColors(state: Int): TileColors =
        when (state) {
            STATE_ACTIVE -> activeCompactTileColors()
            STATE_INACTIVE -> inactiveCompactTileColors()
            else ->
                unavailableTileColors().let {
                    val palette = ModularQsColors.palette
                    val chip = palette.unavailableChip.takeIf { palette.smallSurface != null }
                    it.copy(background = chip ?: it.background)
                }
        }

    @Composable
    @ReadOnlyComposable
    fun getColorForState(
        uiState: TileUiState,
        iconOnly: Boolean,
        isDualTarget: Boolean = false,
        is2x2: Boolean = false,
        isOneByOne: Boolean = false,
    ): TileColors {
        if (isOneByOne) {
            return compactTileColors(uiState.visualState)
        }
        ModularQsColors.palette.litTileText?.let {
            return litTileColors(uiState.visualState, it)
        }
        return when (uiState.visualState) {
            STATE_ACTIVE -> activeTileColors()
            STATE_INACTIVE -> inactiveTileColors()
            else -> unavailableTileColors()
        }
    }

    @Composable
    fun animateIconShapeAsState(state: Int): State<RoundedCornerShape> {
        return animateShapeAsState(
            state = state,
            activeCornerRadius = ActiveIconCornerRadius,
            label = "AxQSTileCornerRadius",
        )
    }

    @Composable
    fun animateTileShapeAsState(state: Int): State<RoundedCornerShape> {
        return animateShapeAsState(
            state = state,
            activeCornerRadius = ActiveTileCornerRadius,
            label = "AxQSTileIconCornerRadius",
        )
    }

    @Composable
    fun animateShapeAsState(
        state: Int,
        activeCornerRadius: Dp,
        label: String,
    ): State<RoundedCornerShape> {
        val animatedCornerRadius by
            animateDpAsState(
                targetValue =
                    if (state == STATE_ACTIVE) {
                        activeCornerRadius
                    } else {
                        InactiveTileCornerRadius
                    },
                label = label,
            )

        return remember {
            val corner =
                object : CornerSize {
                    override fun toPx(shapeSize: Size, density: Density): Float {
                        return with(density) { animatedCornerRadius.toPx() }
                    }
                }
            mutableStateOf(RoundedCornerShape(corner))
        }
    }
}

/** Whether the sound mode tile shows one of the icons of a ringer that does not ring. */
private fun IconProvider.showsSilencedRinger(): Boolean {
    val resId =
        when (val tileIcon = icon) {
            is QSTileImpl.DrawableIconWithRes -> tileIcon.resourceId
            is QSTileImpl.ResourceIcon -> tileIcon.resId
            else -> null
        }
    return resId == R.drawable.ic_volume_ringer_vibrate || resId == R.drawable.ic_volume_ringer_mute
}

@Composable
@ReadOnlyComposable
private fun axResources(): Resources {
    LocalConfiguration.current
    return LocalResources.current
}

