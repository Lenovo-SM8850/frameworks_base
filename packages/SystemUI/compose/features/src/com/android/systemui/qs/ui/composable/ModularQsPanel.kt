/*
 * Copyright (C) 2026 The YugenAOSP Project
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

package com.android.systemui.qs.ui.composable

import android.content.Intent
import android.media.AudioManager
import android.provider.Settings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import com.android.compose.animation.scene.ContentScope
import com.android.compose.lifecycle.DisposableEffectWithLifecycle
import com.android.compose.lifecycle.LaunchedEffectWithLifecycle
import com.android.settingslib.volume.data.repository.AudioRepository
import com.android.settingslib.volume.shared.model.AudioStream
import com.android.systemui.bluetooth.connecteddevices.ConnectedBluetoothDevicesInteractor
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.haptics.msdl.qs.TileHapticsViewModel
import com.android.systemui.plugins.ActivityStarter
import com.android.systemui.qs.composefragment.ui.GridAnchor
import com.android.systemui.qs.panels.data.repository.AxQsSettingsRepository
import com.android.systemui.qs.panels.domain.interactor.RemixQsInteractor
import com.android.systemui.qs.panels.shared.model.AxMediaSurface
import com.android.systemui.qs.panels.shared.model.ModularQsStyle
import com.android.systemui.qs.panels.shared.model.NothingQsPalette
import com.android.systemui.qs.panels.ui.compose.AxQsCollapsedPanel
import com.android.systemui.qs.panels.ui.compose.AxQsControlPreview
import com.android.systemui.qs.panels.ui.compose.AxQsMixedGrid
import com.android.systemui.qs.panels.ui.compose.ColorOSTileStatus
import com.android.systemui.qs.panels.ui.compose.LocalColorOSTileStatus
import com.android.systemui.qs.panels.ui.compose.LocalConnectedBluetoothDevices
import com.android.systemui.qs.panels.ui.compose.LocalQsSidePanel
import com.android.systemui.qs.panels.ui.compose.LocalStyledPanelDetails
import com.android.systemui.qs.panels.ui.compose.ModularQsClock
import com.android.systemui.qs.panels.ui.compose.ModularQsSideToolbar
import com.android.systemui.qs.panels.ui.compose.ModularQsTheme
import com.android.systemui.qs.panels.ui.compose.QsWithSideToolbar
import com.android.systemui.qs.panels.ui.compose.StyledPanelDetails
import com.android.systemui.qs.panels.ui.compose.StyledPanelDetailsController
import com.android.systemui.qs.panels.ui.compose.glassAlpha
import com.android.systemui.qs.panels.ui.compose.isPhoneInPortrait
import com.android.systemui.qs.panels.ui.edit.AxQsEditUi
import com.android.systemui.qs.panels.ui.viewmodel.AxMediaViewModel
import com.android.systemui.qs.panels.ui.viewmodel.AxQsViewModel
import com.android.systemui.qs.panels.ui.viewmodel.EditModeViewModel
import com.android.systemui.qs.panels.ui.viewmodel.toolbar.ToolbarViewModel
import com.android.systemui.qs.shared.style.GlassFade
import com.android.systemui.qs.shared.ui.QuickSettings.Elements
import com.android.systemui.qs.tiles.ringer.LocalRingerSliderViewModel
import com.android.systemui.qs.tiles.ringer.RingerSliderViewModel
import com.android.systemui.qs.ui.viewmodel.QuickSettingsContainerViewModel
import com.android.systemui.res.R
import com.android.systemui.shade.domain.interactor.ShadeModeInteractor
import com.android.systemui.volume.panel.component.volume.slider.ui.viewmodel.AudioStreamSliderViewModel
import javax.inject.Inject
import javax.inject.Provider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** What the modular panel needs beyond the view models of the scene or overlay that shows it. */
class ModularQsPanel
internal constructor(
    val axQsViewModel: AxQsViewModel,
    val axMediaViewModel: AxMediaViewModel,
    val toolbarViewModel: ToolbarViewModel,
    private val mediaVolumeSliderViewModel: AudioStreamSliderViewModel,
    private val callVolumeSliderViewModel: AudioStreamSliderViewModel,
    val audioMode: StateFlow<Int>,
    val ringerSliderViewModel: RingerSliderViewModel,
    val sliderDetails: StyledPanelDetails,
    val tileHapticsViewModelFactory: TileHapticsViewModel.Factory,
    val bluetoothDevicesInteractor: ConnectedBluetoothDevicesInteractor,
    private val shadeModeInteractor: ShadeModeInteractor,
    private val activityStarter: ActivityStarter,
) {
    /** The stream the volume keys change: the call one during a call, the media one otherwise. */
    var volumeSliderViewModel by mutableStateOf(mediaVolumeSliderViewModel)
        private set

    fun onAudioMode(mode: Int) {
        volumeSliderViewModel =
            when (mode) {
                AudioManager.MODE_IN_CALL,
                AudioManager.MODE_IN_COMMUNICATION -> callVolumeSliderViewModel
                else -> mediaVolumeSliderViewModel
            }
    }

    /** Whether Quick Settings has a panel of its own, apart from the notifications. */
    val isDualShade: Boolean
        get() = shadeModeInteractor.isDualShade

    /** Whether the panel shows the time and date itself, so that the header above it doesn't. */
    @Composable
    @ReadOnlyComposable
    fun hasClock(): Boolean = axQsViewModel.style.collapsedPanel && isPhoneInPortrait()

    internal fun openDisplaySettings() =
        activityStarter.postStartActivityDismissingKeyguard(
            Intent(Settings.ACTION_DISPLAY_SETTINGS),
            /* delay= */ 0,
        )
}

/** Creates the modular panel. Nothing of it is created while the AOSP panel is used. */
@SysUISingleton
class ModularQsPanelFactory
@Inject
constructor(
    settingsRepository: AxQsSettingsRepository,
    private val axQsViewModelFactory: AxQsViewModel.Factory,
    private val axMediaViewModel: Provider<AxMediaViewModel>,
    private val toolbarViewModelFactory: ToolbarViewModel.Factory,
    private val volumeSliderViewModelFactory: AudioStreamSliderViewModel.Factory,
    private val audioRepository: AudioRepository,
    private val detailsController: Provider<StyledPanelDetailsController>,
    private val ringerSliderViewModel: Provider<RingerSliderViewModel>,
    private val tileHapticsViewModelFactory: TileHapticsViewModel.Factory,
    private val bluetoothDevicesInteractor: Provider<ConnectedBluetoothDevicesInteractor>,
    /** The Remix style, which the AOSP panel draws. */
    val remixQsInteractor: RemixQsInteractor,
    private val shadeModeInteractor: ShadeModeInteractor,
    private val activityStarter: ActivityStarter,
) {
    val style: StateFlow<ModularQsStyle?> = settingsRepository.style

    // Shared by the scenes and overlays, so that they agree on what was dismissed.
    private val mediaViewModel by lazy { axMediaViewModel.get() }

    internal fun create(style: ModularQsStyle, coroutineScope: CoroutineScope): ModularQsPanel {
        return ModularQsPanel(
            axQsViewModel = axQsViewModelFactory.create(style),
            axMediaViewModel = mediaViewModel,
            toolbarViewModel = toolbarViewModelFactory.create(),
            mediaVolumeSliderViewModel =
                createVolumeSliderViewModel(AudioManager.STREAM_MUSIC, coroutineScope),
            callVolumeSliderViewModel =
                createVolumeSliderViewModel(AudioManager.STREAM_VOICE_CALL, coroutineScope),
            audioMode = audioRepository.mode,
            ringerSliderViewModel = ringerSliderViewModel.get(),
            sliderDetails =
                detailsController.get().let {
                    StyledPanelDetails(
                        it::showBrightness,
                        it::showVolume,
                        it.volumeRequests,
                    )
                },
            tileHapticsViewModelFactory = tileHapticsViewModelFactory,
            bluetoothDevicesInteractor = bluetoothDevicesInteractor.get(),
            shadeModeInteractor = shadeModeInteractor,
            activityStarter = activityStarter,
        )
    }

    private fun createVolumeSliderViewModel(stream: Int, coroutineScope: CoroutineScope) =
        volumeSliderViewModelFactory.create(
            AudioStreamSliderViewModel.FactoryAudioStreamWrapper(AudioStream(stream)),
            coroutineScope,
        )
}

/** The modular panel to show in place of the AOSP one, null while that one is used. */
@Composable
fun rememberModularQsPanel(factory: ModularQsPanelFactory): ModularQsPanel? {
    // Followed also while nothing is visible, so that the panel is there when the shade opens.
    val style by factory.style.collectAsState()
    return style?.let { style ->
        key(style) {
            val coroutineScope = rememberCoroutineScope()
            val panel =
                remember(factory, coroutineScope) { factory.create(style, coroutineScope) }
            LaunchedEffectWithLifecycle(panel) {
                coroutineScope {
                    launch { panel.axQsViewModel.activate() }
                    launch { panel.toolbarViewModel.activate() }
                    launch { panel.audioMode.collect(panel::onAudioMode) }
                }
            }
            panel
        }
    }
}

/**
 * Ends editing when this content of the shade is left with the shade closed, and not when the open
 * shade moves to another content.
 *
 * @param onClosed what else to reset then
 */
@Composable
fun ContentScope.StopEditingWhenShadeCloses(
    editModeViewModel: EditModeViewModel,
    onClosed: () -> Unit = {},
) {
    val state = layoutState
    val currentOnClosed by rememberUpdatedState(onClosed)
    DisposableEffectWithLifecycle(key1 = editModeViewModel, key2 = state) {
        onDispose {
            if (
                editModeViewModel.onEditorHostHidden(state.currentScene, state.currentOverlays)
            ) {
                currentOnClosed()
            }
        }
    }
}

/**
 * The grid of the modular panel, as high as its content.
 *
 * @param compact whether these are the rows above the notifications of the combined shade
 * @param inset the space that the host already leaves at each side
 * @param smallCells whether to limit the size of the cells, for a host with little height
 * @param showClock whether the open panel has the time and date beside its buttons
 */
@Composable
fun ContentScope.ModularQsGrid(
    panel: ModularQsPanel,
    containerViewModel: QuickSettingsContainerViewModel,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    inset: Dp = 0.dp,
    smallCells: Boolean = false,
    showClock: Boolean = false,
) {
    // The scenes are always composed, so the tiles have to be told when they are visible.
    var listening by remember { mutableStateOf(false) }
    LifecycleStartEffect(Unit) {
        listening = true
        onStopOrDispose { listening = false }
    }
    val clock: @Composable (Modifier) -> Unit = { clockModifier ->
        ModularQsClock(containerViewModel.shadeHeaderViewModel, clockModifier)
    }
    val isCollapsedPanel = compact && panel.hasClock()
    ModularQsWidth(panel, modifier) { panelModifier, hasOwnWidth ->
        Box(panelModifier.fillMaxWidth()) {
            GridAnchor()
            val gridInset = if (hasOwnWidth) 0.dp else inset
            if (isCollapsedPanel) {
                AxQsCollapsedPanel(
                    tiles = containerViewModel.tileGridViewModel.tileViewModels,
                    toolbarViewModel = panel.toolbarViewModel,
                    axQsViewModel = panel.axQsViewModel,
                    brightnessSliderViewModel = containerViewModel.brightnessSliderViewModel,
                    tileHapticsViewModelFactory = panel.tileHapticsViewModelFactory,
                    // A part of this panel, so only the setting that hides it everywhere counts.
                    showBrightness = containerViewModel.isBrightnessSliderVisible,
                    onBrightnessDetails = panel::openDisplaySettings,
                    listening = { listening },
                    inset = gridInset,
                    clock = clock,
                )
                return@Box
            }
            // The blur of the glass ignores the alpha of the layers above it, so it has to be told
            // how far the panel is faded in. Without that it shows before the tiles do.
            GlassFade({ if (compact) 1f else glassAlpha(Elements.QuickSettingsContent) }) {
                val grid: @Composable () -> Unit = {
                    AxQsMixedGrid(
                        tiles = containerViewModel.tileGridViewModel.tileViewModels,
                        toolbarViewModel = panel.toolbarViewModel,
                        axQsViewModel = panel.axQsViewModel,
                        mediaViewModel = panel.axMediaViewModel,
                        mediaViewModelFactory = containerViewModel.mediaViewModelFactory,
                        tileHapticsViewModelFactory = panel.tileHapticsViewModelFactory,
                        detailsViewModel = containerViewModel.detailsViewModel,
                        brightnessSliderViewModel = containerViewModel.brightnessSliderViewModel,
                        volumeSliderViewModel = panel.volumeSliderViewModel,
                        compact = compact,
                        listening = { listening },
                        inset = gridInset,
                        smallCells = smallCells,
                        clock = clock.takeIf { showClock },
                        modifier =
                            if (compact) Modifier
                            else Modifier.element(Elements.QuickSettingsContent),
                    )
                }
                if (compact) {
                    grid()
                } else {
                    QsWithSideToolbar(
                        toolbar = { ModularQsSideToolbar(panel.toolbarViewModel) },
                        content = grid,
                    )
                }
            }
        }
    }
}

@Composable
fun ModularQsEdit(
    panel: ModularQsPanel,
    containerViewModel: QuickSettingsContainerViewModel,
    modifier: Modifier = Modifier,
) {
    // The dark grey palette has white labels in both themes, which the cards of the editor don't
    // suit in the light one.
    val palette =
        panel.axQsViewModel.nothingPalette.takeUnless {
            it == NothingQsPalette.CLASSIC && !isSystemInDarkTheme()
        } ?: NothingQsPalette.TRANSLUCENT
    ModularQsWidth(panel, modifier, palette, isEditor = true) { panelModifier, _ ->
        AxQsEditUi(
            editModeViewModel = containerViewModel.editModeViewModel,
            axQsViewModel = panel.axQsViewModel,
            controlPreview = { control, span, columns, style ->
                AxQsControlPreview(
                    control = control,
                    span = span,
                    maxColumns = columns,
                    verticalSliderStyle = style,
                    brightnessViewModel = containerViewModel.brightnessSliderViewModel,
                    volumeViewModel = panel.volumeSliderViewModel,
                    mediaViewModel = panel.axMediaViewModel,
                    modifier = Modifier.fillMaxSize(),
                )
            },
            animateItemBounds = true,
            isMediaIdle = {
                !panel.axMediaViewModel.hasVisibleSessions(AxMediaSurface.CONTROL)
            },
            modifier = panelModifier,
        )
    }
}

/**
 * Gives [content] the locals of the panel, and on a large screen the width that the panel has at
 * the side of it, in the middle, unless it is in Split Shade. [content] gets the modifier that is
 * left for it to apply, and whether it has that width.
 */
@Composable
private fun ModularQsWidth(
    panel: ModularQsPanel,
    modifier: Modifier,
    nothingPalette: NothingQsPalette = panel.axQsViewModel.nothingPalette,
    isEditor: Boolean = false,
    content: @Composable (modifier: Modifier, hasOwnWidth: Boolean) -> Unit,
) {
    val hasOwnWidth =
        LocalConfiguration.current.smallestScreenWidthDp >= 600 &&
            !LocalQsSidePanel.current &&
            !LocalInSplitShade.current
    if (!hasOwnWidth) {
        ModularQsLocals(panel, nothingPalette, isEditor) { content(modifier, false) }
        return
    }
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        Box(Modifier.width(dimensionResource(R.dimen.overlay_panel_width))) {
            ModularQsLocals(panel, nothingPalette, isEditor) { content(Modifier, true) }
        }
    }
}

@Composable
private fun ModularQsLocals(
    panel: ModularQsPanel,
    nothingPalette: NothingQsPalette = panel.axQsViewModel.nothingPalette,
    isEditor: Boolean = false,
    content: @Composable () -> Unit,
) {
    QuickSettingsTheme {
        ModularQsTheme(
            style = panel.axQsViewModel.style,
            nothingPalette = nothingPalette,
            colorOsArtFill = panel.axQsViewModel.colorOsArtFill,
            colorOsColorfulTiles =
                panel.axQsViewModel.colorOsTileColors.useColorfulTiles(panel.isDualShade),
            isEditor = isEditor,
        ) {
            val tileStatus = remember { ColorOSTileStatus() }
            CompositionLocalProvider(
                LocalColorOSTileStatus provides tileStatus,
                LocalRingerSliderViewModel provides panel.ringerSliderViewModel,
                LocalStyledPanelDetails provides panel.sliderDetails,
                LocalConnectedBluetoothDevices provides panel.bluetoothDevicesInteractor.devices,
                content = content,
            )
        }
    }
}
