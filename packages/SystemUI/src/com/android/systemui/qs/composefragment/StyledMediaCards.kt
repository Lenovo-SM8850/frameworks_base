/*
 * Copyright (C) 2026 The Evolution X Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.composefragment

import android.app.PendingIntent
import android.graphics.drawable.Drawable
import android.media.session.MediaController
import android.text.format.DateUtils
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Observer
import com.android.systemui.animation.Expandable
import com.android.systemui.common.shared.model.Icon as CommonIcon
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.media.controls.shared.model.MediaAction
import com.android.systemui.media.controls.shared.model.MediaData
import com.android.systemui.media.controls.ui.viewmodel.SeekBarViewModel
import com.android.systemui.media.remedia.shared.flag.MediaControlsInComposeFlag
import com.android.systemui.media.remedia.shared.model.MediaCardActionButtonLayout
import com.android.systemui.media.remedia.shared.model.MediaColorScheme
import com.android.systemui.media.remedia.shared.model.MediaSessionState
import com.android.systemui.media.remedia.ui.compose.LegacyMediaSource
import com.android.systemui.media.remedia.ui.compose.LocalLegacyMediaSource
import com.android.systemui.media.remedia.ui.compose.MediaUiBehavior
import com.android.systemui.media.remedia.ui.viewmodel.MediaCardGutsViewModel
import com.android.systemui.media.remedia.ui.viewmodel.MediaCardViewModel
import com.android.systemui.media.remedia.ui.viewmodel.MediaDeviceChipViewModel
import com.android.systemui.media.remedia.ui.viewmodel.MediaGutsButtonViewModel
import com.android.systemui.media.remedia.ui.viewmodel.MediaGutsSettingsButtonViewModel
import com.android.systemui.media.remedia.ui.viewmodel.MediaNavigationViewModel
import com.android.systemui.media.remedia.ui.viewmodel.MediaPlayPauseActionViewModel
import com.android.systemui.media.remedia.ui.viewmodel.MediaSecondaryActionViewModel
import com.android.systemui.media.remedia.ui.viewmodel.MediaViewModel
import com.android.systemui.res.R
import java.util.concurrent.Executor
import javax.inject.Provider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class StyledSeekSource(val models: Provider<SeekBarViewModel>, val executor: Executor)

internal val LocalStyledSeekSource = staticCompositionLocalOf<StyledSeekSource?> { null }

// Only cards without a navigation model need a separate observer. Keep it scoped to the
// visible session, including while the pager keeps adjacent pages composed.
@Composable
internal fun SessionSeekBar(
    data: MediaData,
    wave: Boolean,
    inline: Boolean,
) {
    val token = data.token ?: return
    if (data.resumption) return
    val source = LocalStyledSeekSource.current ?: return
    val context = LocalContext.current
    key(token, data.song, data.instanceId) {
        val model = remember(source) { source.models.get().apply { logSeek = {} } }
        var progress by remember { mutableStateOf<SeekBarViewModel.Progress?>(null) }
        DisposableEffect(model, context) {
            val observer = Observer<SeekBarViewModel.Progress> { progress = it }
            model.progress.observeForever(observer)
            // The background executor has a Looper for the MediaController callbacks.
            source.executor.execute {
                try {
                    model.updateController(MediaController(context, token))
                } catch (_: SecurityException) {
                    model.clearController()
                }
            }
            onDispose {
                model.progress.removeObserver(observer)
                model.onDestroy()
            }
        }
        SessionSeekProgress(model, progress, data.isPlaying == true, wave, inline)
    }
}

@Composable
private fun SessionSeekProgress(
    model: SeekBarViewModel,
    progress: SeekBarViewModel.Progress?,
    playing: Boolean,
    wave: Boolean,
    inline: Boolean,
) {
    val state = progress ?: return
    if (!state.enabled || !state.seekAvailable || state.duration <= 0) return
    val elapsed = state.elapsedTime ?: return
    var pending by remember(state.duration) { mutableStateOf<Int?>(null) }
    val position = (pending ?: elapsed).coerceIn(0, state.duration)
    val time = DateUtils.formatElapsedTime(position / 1000L)
    val duration = DateUtils.formatElapsedTime(state.duration / 1000L)
    StyledScrubBar(
        MediaNavigationViewModel.Showing(
            progress = position.toFloat() / state.duration,
            left = MediaSecondaryActionViewModel.None,
            right = MediaSecondaryActionViewModel.None,
            isSquiggly = playing,
            isScrubbing = pending != null,
            onScrubChange = { pending = (it * state.duration).toInt() },
            onScrubFinished = { _, commit ->
                if (commit) pending?.let { model.onSeek(it.toLong()) }
                pending = null
            },
            contentDescription = "$time / $duration",
            durationText = duration,
            progressText = time,
        ),
        compact = !inline,
        inline = inline,
        wave = wave,
    )
}

/** The cards a styled panel's media player pages through, and how to tell it which one shows. */
internal class StyledMediaCards(
    val cards: List<MediaCardViewModel>,
    val onCardSelected: (Int) -> Unit,
)

/**
 * The media cards of the MyUI, Harmony and One UI panels. The compose media pipeline only runs
 * while the media controls are in compose, so without that the cards come from the legacy one,
 * like the ColorOS card and the Media tile, and there is one card for the session they show.
 */
@Composable
internal fun rememberStyledMediaCards(
    viewModelFactory: MediaViewModel.Factory,
    behavior: MediaUiBehavior,
    traceName: String,
): StyledMediaCards {
    if (MediaControlsInComposeFlag.isEnabled) {
        val context = LocalContext.current
        val viewModel =
            rememberViewModel(traceName) {
                viewModelFactory.create(
                    context = context,
                    carouselVisibility = behavior.carouselVisibility,
                )
            }
        return StyledMediaCards(viewModel.cards, viewModel::onCardSelected)
    }
    return StyledMediaCards(listOfNotNull(rememberLegacyMediaCard()), onCardSelected = {})
}

@Composable
private fun rememberLegacyMediaCard(): MediaCardViewModel? {
    val source = LocalLegacyMediaSource.current
    val data = source?.current?.invoke()
    val context = LocalContext.current
    val artwork by
        produceState<CommonIcon?>(initialValue = null, data?.artwork) {
            value =
                data?.artwork?.let { artwork ->
                    withContext(Dispatchers.IO) {
                        runCatching { artwork.loadDrawable(context)?.toIcon() }.getOrNull()
                    }
                }
        }
    val appIcon by
        produceState<CommonIcon?>(initialValue = null, data?.appIcon, data?.packageName) {
            value =
                withContext(Dispatchers.IO) {
                    runCatching {
                            data?.appIcon?.loadDrawable(context)
                                ?: data?.packageName?.let {
                                    context.packageManager.getApplicationIcon(it)
                                }
                        }
                        .getOrNull()
                        ?.toIcon()
                }
        }
    val outputDescription = stringResource(R.string.controls_media_output_chip)
    if (source == null || data == null) return null
    return LegacyMediaCardViewModel(
        data = data,
        source = source,
        icon = appIcon ?: CommonIcon.Resource(R.drawable.ic_media_home_devices, null),
        background = artwork,
        outputDescription = outputDescription,
    )
}

/** A card for a session of the legacy media pipeline, which has no progress to show. */
private class LegacyMediaCardViewModel(
    private val data: MediaData,
    private val source: LegacyMediaSource,
    override val icon: CommonIcon,
    override val background: CommonIcon?,
    outputDescription: String,
) : MediaCardViewModel {
    private val buttons = data.semanticActions

    override val key: Any = data.instanceId

    override val colorScheme: MediaColorScheme? = null

    override val title: String =
        data.song?.toString()?.takeIf { it.isNotEmpty() } ?: data.app.orEmpty()

    override val subtitle: String = data.artist?.toString().orEmpty()

    override val isExplicit: Boolean = data.isExplicit

    override val actionButtonLayout: MediaCardActionButtonLayout =
        if (buttons != null) {
            MediaCardActionButtonLayout.WithPlayPause
        } else {
            MediaCardActionButtonLayout.SecondaryActionsOnly(data.actionsToShowInCompact)
        }

    override val playPauseAction: MediaPlayPauseActionViewModel? =
        buttons?.playOrPause?.let { play ->
            MediaPlayPauseActionViewModel(
                state =
                    if (data.isPlaying == true) MediaSessionState.Playing
                    else MediaSessionState.Paused,
                icon = play.icon?.toIcon(),
                onClick = play.action?.let { action -> { action.run() } },
            )
        }

    override val navigation: MediaNavigationViewModel =
        MediaNavigationViewModel.Hidden(
            left = buttons?.prevOrCustom.toSecondaryAction(reserve = buttons?.reservePrev == true),
            right = buttons?.nextOrCustom.toSecondaryAction(reserve = buttons?.reserveNext == true),
        )

    override val additionalActions: List<MediaSecondaryActionViewModel> =
        if (buttons != null) {
            listOfNotNull(buttons.custom0, buttons.custom1).map { it.toSecondaryAction() }
        } else {
            data.actions.map { action ->
                action.icon?.let { icon ->
                    MediaSecondaryActionViewModel.Action(
                        icon = icon.toIcon(),
                        onClick = action.actionIntent?.let { intent -> { intent.sendQuietly() } },
                    )
                } ?: MediaSecondaryActionViewModel.None
            }
        }

    override val guts: MediaCardGutsViewModel =
        MediaCardGutsViewModel(
            isVisible = false,
            text = "",
            primaryAction = MediaGutsButtonViewModel(text = "", onClick = {}),
            settingsButton =
                MediaGutsSettingsButtonViewModel(
                    icon = CommonIcon.Resource(R.drawable.ic_media_settings, null),
                    onClick = {},
                ),
            onLongClick = {},
        )

    private val outputIcon: CommonIcon =
        data.device?.icon?.toIcon()
            ?: CommonIcon.Resource(R.drawable.ic_media_home_devices, null)

    override val outputSwitcherChip: MediaDeviceChipViewModel =
        MediaDeviceChipViewModel(
            icon = outputIcon,
            text = data.device?.name,
            onClick = { source.outputSwitcher(data) },
            defaultDescription = outputDescription,
        )

    override val deviceSuggestionChip: MediaDeviceChipViewModel? = null

    override val outputSwitcherChipButton: MediaSecondaryActionViewModel.Action =
        MediaSecondaryActionViewModel.Action(
            icon = outputIcon,
            onClick = { source.outputSwitcher(data) },
        )

    override val onClick: (Expandable) -> Unit = { data.clickIntent?.let(source.open) }

    override val contentDescription: String =
        listOfNotNull(data.song, data.artist, data.app).joinToString(", ")

    override val onLongClick: () -> Unit = {}
}

private fun Drawable.toIcon(): CommonIcon.Loaded =
    CommonIcon.Loaded(constantState?.newDrawable()?.mutate() ?: this, contentDescription = null)

private fun PendingIntent.sendQuietly() {
    try {
        send()
    } catch (e: PendingIntent.CanceledException) {
        // The app took the action back, there is nothing to do.
    }
}

private fun MediaAction?.toSecondaryAction(
    reserve: Boolean = false
): MediaSecondaryActionViewModel {
    val icon = this?.icon
    val runnable = this?.action
    return when {
        icon != null ->
            MediaSecondaryActionViewModel.Action(
                icon = icon.toIcon(),
                onClick = runnable?.let { { it.run() } },
            )
        reserve -> MediaSecondaryActionViewModel.ReserveSpace
        else -> MediaSecondaryActionViewModel.None
    }
}
