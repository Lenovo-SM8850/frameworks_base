// SPDX-License-Identifier: Apache-2.0

package com.android.systemui.qs.panels.ui.media

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.compose.PlatformButton
import com.android.compose.PlatformOutlinedButton
import com.android.compose.dialog.AlertDialogContent
import com.android.internal.logging.InstanceId
import com.android.systemui.common.shared.model.Icon as IconModel
import com.android.systemui.common.shared.model.asImageBitmap
import com.android.systemui.common.ui.compose.PagerDots
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.media.remedia.domain.model.MediaSessionModel
import com.android.systemui.qs.panels.shared.model.AxMediaSurface
import com.android.systemui.qs.panels.ui.compose.LocalModularQsLook
import com.android.systemui.qs.panels.ui.compose.ModularQsLook
import com.android.systemui.qs.panels.ui.compose.StyledPanelDetailsController
import com.android.systemui.qs.panels.ui.viewmodel.AxMediaViewModel
import com.android.systemui.res.R
import javax.inject.Inject

/** The dialog of a media card that has no room for a seek bar. */
@SysUISingleton
class AxMediaDetailsDialog
@Inject
constructor(private val dialogs: StyledPanelDetailsController) {
    fun show(
        viewModel: AxMediaViewModel,
        surface: AxMediaSurface,
        sessionKey: InstanceId,
        look: ModularQsLook,
    ) {
        dialogs.show { dialog ->
            CompositionLocalProvider(LocalModularQsLook provides look) {
                AxMediaDetails(viewModel, surface, sessionKey, onDismiss = { dialog.dismiss() })
            }
        }
    }
}

/** A page for every session of [surface], starting at the one of [sessionKey]. */
@Composable
private fun AxMediaDetails(
    viewModel: AxMediaViewModel,
    surface: AxMediaSurface,
    sessionKey: InstanceId,
    onDismiss: () -> Unit,
) {
    val sessions = viewModel.visibleSessions(surface)
    val shadeExpanded by viewModel.isShadeExpanded.collectAsStateWithLifecycle()
    // The lock screen shows its card without the shade.
    val closed = sessions.isEmpty() || (surface != AxMediaSurface.LOCKSCREEN && !shadeExpanded)
    LaunchedEffect(closed) { if (closed) onDismiss() }

    val pagerState =
        rememberPagerState(
            initialPage = sessions.indexOfFirst { it.key == sessionKey }.coerceAtLeast(0)
        ) {
            sessions.size
        }
    val colors =
        AxMediaColors(
            primary = MaterialTheme.colorScheme.primary,
            onPrimary = MaterialTheme.colorScheme.onPrimary,
            background = MaterialTheme.colorScheme.surface,
            foreground = MaterialTheme.colorScheme.onSurface,
        )
    AlertDialogContent(
        title = { Text(sessions.getOrNull(pagerState.currentPage)?.appName.orEmpty()) },
        content = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                HorizontalPager(
                    state = pagerState,
                    pageSpacing = 16.dp,
                    key = { sessions[it].key },
                ) { page ->
                    sessions.getOrNull(page)?.let {
                        AxMediaDetailsPage(viewModel, it, colors, onDismiss)
                    }
                }
                if (sessions.size > 1) {
                    PagerDots(
                        pagerState = pagerState,
                        activeColor = colors.primary,
                        nonActiveColor = colors.foreground.copy(alpha = 0.3f),
                        modifier = Modifier.padding(top = 12.dp),
                    )
                }
            }
        },
        positiveButton = {
            PlatformButton(onClick = onDismiss) {
                Text(stringResource(R.string.quick_settings_done))
            }
        },
        neutralButton = {
            PlatformOutlinedButton(
                onClick = {
                    onDismiss()
                    viewModel.openSettings()
                }
            ) {
                Text(stringResource(R.string.controls_media_settings_button))
            }
        },
    )
}

@Composable
private fun AxMediaDetailsPage(
    viewModel: AxMediaViewModel,
    session: MediaSessionModel,
    colors: AxMediaColors,
    onDismiss: () -> Unit,
) {
    val description =
        stringResource(
            R.string.controls_media_playing_item_description,
            session.title,
            session.subtitle.orEmpty(),
            session.appName,
        )
    val artwork =
        remember(session.background) {
            (session.background as? IconModel.Loaded)?.asImageBitmap()
        }
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // The cover and the track open the app, as the card does.
        Column(
            modifier =
                Modifier.fillMaxWidth().clickable(onClickLabel = description, role = Role.Button) {
                    viewModel.openSession(session, null)
                    onDismiss()
                },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier =
                    Modifier.size(DetailsArtworkSize)
                        .clip(DetailsArtworkShape)
                        .background(colors.foreground.copy(alpha = 0.12f)),
            ) {
                if (artwork != null) {
                    Image(
                        bitmap = artwork,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(
                        painter = painterResource(R.drawable.ic_music_note),
                        contentDescription = null,
                        tint = colors.foreground,
                        modifier = Modifier.size(48.dp),
                    )
                }
            }
            Text(
                text = session.title,
                color = colors.foreground,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = session.subtitle.orEmpty(),
                color = colors.foreground.copy(alpha = 0.72f),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        MediaOutputChip(
            session = session,
            viewModel = viewModel,
            colors = colors,
            interactive = true,
            showLabel = true,
            compact = false,
        )
        Column(modifier = Modifier.fillMaxWidth()) {
            MediaSeekBar(
                session = session,
                viewModel = viewModel,
                colors = colors,
                dense = false,
                interactive = true,
                modifier = Modifier.fillMaxWidth(),
            )
            MediaTimestamps(session = session, viewModel = viewModel, colors = colors)
        }
        MediaControls(
            session = session,
            viewModel = viewModel,
            colors = colors,
            interactive = true,
            actionSize = 44.dp,
            maxActions = 5,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

private val DetailsArtworkSize = 128.dp
private val DetailsArtworkShape = RoundedCornerShape(16.dp)
