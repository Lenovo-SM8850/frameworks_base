// SPDX-License-Identifier: Apache-2.0

package com.android.systemui.qs.panels.ui.compose

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.compose.animation.Expandable
import com.android.systemui.common.ui.compose.Icon
import com.android.systemui.qs.footer.ui.viewmodel.FooterActionsViewModel
import com.android.systemui.qs.footer.ui.viewmodel.FooterTextButtonViewModel
import com.android.systemui.qs.panels.ui.viewmodel.TextFeedbackViewModel

/**
 * What the footer of the AOSP panel says, at the end of the open modular panel: that the device or
 * its network can be monitored. Without a note there is a space of [emptyHeight].
 */
@Composable
internal fun ModularQsNote(
    viewModel: FooterActionsViewModel,
    modifier: Modifier = Modifier,
    emptyHeight: Dp = 0.dp,
) {
    val context = LocalContext.current
    // The footer answers requests for the monitoring dialog, and this panel has none.
    LaunchedEffect(context, viewModel) { viewModel.observeDeviceMonitoringDialogRequests(context) }
    val security by viewModel.security.collectAsStateWithLifecycle(null)
    val feedback by
        viewModel.textFeedback.collectAsStateWithLifecycle(TextFeedbackViewModel.NoFeedback)
    val note: FooterTextButtonViewModel? =
        feedback as? TextFeedbackViewModel.LoadedTextFeedback ?: security
    if (note == null) {
        Spacer(Modifier.height(emptyHeight))
        return
    }
    Box(modifier.fillMaxWidth().padding(top = 4.dp), contentAlignment = Alignment.Center) {
        Expandable(
            color = Color.Transparent,
            shape = CircleShape,
            onClick = note.onClick?.let { click -> { expandable -> click(context, expandable) } },
            useModifierBasedImplementation = true,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = note.model.text,
                    color = ModularQsColors.onPanel(),
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (LocalModularQsLook.current.noteIcon) {
                    Icon(
                        icon = note.model.icon,
                        tint = ModularQsColors.onPanel(),
                        modifier = Modifier.size(15.dp),
                    )
                }
            }
        }
    }
}
