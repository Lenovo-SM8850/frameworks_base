/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.synkaeon.scene.lockscreen

import android.content.Context
import android.view.View
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.compose.animation.scene.ElementContentScope
import com.android.systemui.common.ui.ConfigurationState
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.plugins.keyguard.ui.composable.elements.BaseLockscreenElement.ElementSource
import com.android.systemui.plugins.keyguard.ui.composable.elements.LockscreenElement
import com.android.systemui.plugins.keyguard.ui.composable.elements.LockscreenElementProvider
import com.android.systemui.plugins.keyguard.ui.composable.elements.LockscreenScope
import com.android.systemui.res.R
import com.android.systemui.shade.ShadeDisplayAware
import com.android.systemui.statusbar.notification.icon.ui.viewbinder.AlwaysOnDisplayNotificationIconViewStore
import com.android.systemui.statusbar.notification.icon.ui.viewbinder.NotificationIconContainerViewBinder
import com.android.systemui.statusbar.notification.icon.ui.viewbinder.StatusBarIconViewBindingFailureTracker
import com.android.systemui.statusbar.notification.icon.ui.viewmodel.NotificationIconContainerAlwaysOnDisplayViewModel
import com.android.systemui.statusbar.notification.stack.shared.model.LockscreenNotificationLayout
import com.android.systemui.statusbar.notification.stack.ui.viewmodel.LockscreenNotificationSummaryViewModel
import com.android.systemui.statusbar.phone.NotificationIconContainer
import com.android.systemui.statusbar.ui.SystemBarUtilsState
import com.android.systemui.synkaeon.scene.SynkaeonLockscreenKeys
import javax.inject.Inject
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

/**
 * The icons or the number of the notifications above the shortcuts. A tap shows the cards. On the
 * always-on display they take the place of Google's icons, whose views they use.
 */
@SysUISingleton
class NotificationSummaryElementProvider
@Inject
constructor(
    @param:ShadeDisplayAware private val context: Context,
    private val viewModel: LockscreenNotificationSummaryViewModel,
    private val aodIconsViewModel: NotificationIconContainerAlwaysOnDisplayViewModel,
    private val iconViewStore: AlwaysOnDisplayNotificationIconViewStore,
    private val iconBindingFailureTracker: StatusBarIconViewBindingFailureTracker,
    @param:ShadeDisplayAware private val configurationState: ConfigurationState,
    @param:ShadeDisplayAware private val systemBarUtilsState: SystemBarUtilsState,
) : LockscreenElementProvider {
    override val elements: List<LockscreenElement> by lazy { listOf(NotificationSummaryElement()) }

    private inner class NotificationSummaryElement : LockscreenElement {
        override val key = SynkaeonLockscreenKeys.NotificationSummary
        override val context = this@NotificationSummaryElementProvider.context
        override val source = ElementSource.STANDARD

        @Composable
        override fun LockscreenScope<ElementContentScope>.LockscreenElement() {
            val layout by viewModel.layout.collectAsStateWithLifecycle()
            if (!layout.isSummary) return
            val count by viewModel.count.collectAsStateWithLifecycle(initialValue = 0)

            // The cards come at once, so nothing of this stays next to them.
            AnimatedVisibility(
                visible = count > 0,
                enter = fadeIn(),
                exit = ExitTransition.None,
                modifier = Modifier.burnInAware(isClock = false).nonAuthUI(),
            ) {
                Summary(layout, count)
            }
        }
    }

    @Composable
    private fun Summary(layout: LockscreenNotificationLayout, count: Int) {
        val isDozing by viewModel.isDozing.collectAsStateWithLifecycle()
        val dozeAmount by aodIconsViewModel.tintAlpha.collectAsStateWithLifecycle(initialValue = 0f)
        val text =
            LocalContext.current.resources.getQuantityString(
                R.plurals.lockscreen_notification_summary,
                count,
                count,
            )
        Box(
            contentAlignment = Alignment.Center,
            modifier =
                Modifier.padding(bottom = BOTTOM_SPACE)
                    .clip(CircleShape)
                    .clickable(
                        enabled = !isDozing,
                        onClickLabel =
                            stringResource(R.string.lockscreen_notification_summary_expand),
                        role = Role.Button,
                        onClick = viewModel::onClick,
                    )
                    .semantics { contentDescription = text }
                    .drawBehind {
                        val height = PILL_HEIGHT.toPx()
                        drawRoundRect(
                            color = PILL_COLOR,
                            topLeft = Offset(0f, (size.height - height) / 2f),
                            size = Size(size.width, height),
                            cornerRadius = CornerRadius(height / 2f),
                            alpha = (1f - dozeAmount).coerceIn(0f, 1f),
                        )
                    }
                    .height(TOUCH_SIZE)
                    .widthIn(min = TOUCH_SIZE)
                    .padding(horizontal = PILL_PADDING),
        ) {
            if (layout == LockscreenNotificationLayout.ICONS) {
                Icons()
            } else {
                Text(
                    text = text,
                    color = Color.White,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }

    @Composable
    private fun Icons() {
        val scope = rememberCoroutineScope()
        AndroidView(
            factory = { context ->
                NotificationIconContainer(context, null).also { container ->
                    // The row has one description for all of them.
                    container.importantForAccessibility =
                        View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                    scope.launch {
                        NotificationIconContainerViewBinder.bind(
                            container,
                            aodIconsViewModel,
                            configurationState,
                            systemBarUtilsState,
                            iconBindingFailureTracker,
                            iconViewStore,
                            icons = viewModel.icons,
                            iconColor = flowOf(android.graphics.Color.WHITE),
                        )
                    }
                }
            },
            modifier = Modifier.height(TOUCH_SIZE),
        )
    }

    private companion object {
        val TOUCH_SIZE = 48.dp
        val PILL_HEIGHT = 36.dp
        val PILL_PADDING = 16.dp
        val BOTTOM_SPACE = 8.dp
        /** White text on it is readable over every wallpaper. */
        val PILL_COLOR = Color.Black.copy(alpha = 0.6f)
    }
}
