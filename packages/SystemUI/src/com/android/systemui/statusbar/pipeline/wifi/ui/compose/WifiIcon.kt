/*
 * Copyright (C) 2026 The Android Open Source Project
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

package com.android.systemui.statusbar.pipeline.wifi.ui.compose

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.cos.CosFeature
import com.android.systemui.cos.rememberCosFeature
import com.android.systemui.statusbar.connectivity.ThemeIconController
import com.android.systemui.statusbar.pipeline.shared.ui.CosWifiDrawable
import com.android.systemui.statusbar.pipeline.shared.ui.composable.ActivityIndicators
import com.android.systemui.statusbar.shared.ui.compose.StatusBarIcon
import com.android.systemui.statusbar.systemstatusicons.ui.viewmodel.SystemStatusIconViewModel

/** Composable for displaying a wifi icon. */
@Composable
fun WifiIcon(viewModel: SystemStatusIconViewModel.Wifi, modifier: Modifier = Modifier) {
    val icon = viewModel.icon ?: return
    var displayed = icon
    val strength = viewModel.signalLevel
    if (rememberCosFeature(CosFeature.MobileIcons) && strength != null && icon is Icon.Resource) {
        val context = LocalContext.current
        val version by ThemeIconController.themeVersion.collectAsStateWithLifecycle()
        val themed = remember(context, icon.resId, version) {
            ThemeIconController.getThemedWifiIcon(context, icon.resId)
        }
        if (themed == null) {
            val receiving = viewModel.isActivityContainerVisible && viewModel.isActivityInVisible
            val sending = viewModel.isActivityContainerVisible && viewModel.isActivityOutVisible
            val fan = remember(strength, receiving, sending) {
                CosWifiDrawable(strength).apply { setActivity(receiving, sending) }
            }
            StatusBarIcon(icon = Icon.Loaded(fan, icon.contentDescription), modifier = modifier)
            return
        }
        displayed = Icon.Loaded(themed, icon.contentDescription)
    }
    Box(modifier = modifier) {
        if (viewModel.isActivityContainerVisible) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column {
                    ActivityIndicators(
                        isActivityInVisible = viewModel.isActivityInVisible,
                        isActivityOutVisible = viewModel.isActivityOutVisible,
                        color = LocalContentColor.current,
                    )
                }
                StatusBarIcon(icon = displayed)
            }
        } else {
            StatusBarIcon(icon = displayed)
        }
    }
}
