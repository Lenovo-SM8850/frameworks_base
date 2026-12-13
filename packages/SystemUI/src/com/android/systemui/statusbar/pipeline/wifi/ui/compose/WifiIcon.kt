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

import android.graphics.drawable.BitmapDrawable
import android.net.wifi.ScanResult
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.cos.CosFeature
import com.android.systemui.cos.rememberCosFeature
import com.android.systemui.res.R
import com.android.systemui.statusbar.WifiStandardController
import com.android.systemui.statusbar.pipeline.shared.ui.CosWifiDrawable
import com.android.systemui.statusbar.pipeline.shared.ui.composable.ActivityIndicators
import com.android.systemui.statusbar.pipeline.shared.ui.composable.themedWifiIcon
import com.android.systemui.statusbar.shared.ui.compose.StatusBarIcon
import com.android.systemui.statusbar.systemstatusicons.ui.viewmodel.SystemStatusIconViewModel

/** Composable for displaying a wifi icon. */
@Composable
fun WifiIcon(viewModel: SystemStatusIconViewModel.Wifi, modifier: Modifier = Modifier) {
    val stock = viewModel.icon ?: return
    val themed = themedWifiIcon((stock as? Icon.Resource)?.resId)
    val strength = viewModel.signalLevel
    // The ColorOS fan draws its own activity arrows. An icon of a theme stays as it is.
    if (rememberCosFeature(CosFeature.MobileIcons) && strength != null && themed == null) {
        val receiving = viewModel.isActivityContainerVisible && viewModel.isActivityInVisible
        val sending = viewModel.isActivityContainerVisible && viewModel.isActivityOutVisible
        val fan =
            remember(strength, receiving, sending) {
                CosWifiDrawable(strength).apply { setActivity(receiving, sending) }
            }
        Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
            viewModel.voWifiIcon?.let {
                StatusBarIcon(
                    icon = it,
                    iconHeightDp = dimensionResource(R.dimen.status_bar_composable_icon_height),
                    modifier = Modifier.padding(end = 3.dp),
                )
            }
            WifiSignalIcon(
                Icon.Loaded(fan, stock.contentDescription),
                dimensionResource(viewModel.iconSpecs.heightRes),
            )
        }
        return
    }
    val resources = LocalResources.current
    val icon =
        remember(stock, themed) {
            themed?.let {
                Icon.Loaded(
                    BitmapDrawable(resources, it.asAndroidBitmap()),
                    stock.contentDescription,
                )
            } ?: stock
        }
    val voWifiIcon = viewModel.voWifiIcon
    Box(modifier = modifier) {
        if (voWifiIcon != null || viewModel.isActivityContainerVisible) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (voWifiIcon != null) {
                    StatusBarIcon(
                        icon = voWifiIcon,
                        iconHeightDp =
                            dimensionResource(R.dimen.status_bar_composable_icon_height),
                        modifier = Modifier.padding(end = 3.dp),
                    )
                }
                if (viewModel.isActivityContainerVisible) {
                    Column {
                        ActivityIndicators(
                            isActivityInVisible = viewModel.isActivityInVisible,
                            isActivityOutVisible = viewModel.isActivityOutVisible,
                            color = LocalContentColor.current,
                        )
                    }
                }
                WifiSignalIcon(icon, dimensionResource(viewModel.iconSpecs.heightRes))
            }
        } else {
            WifiSignalIcon(icon, dimensionResource(viewModel.iconSpecs.heightRes))
        }
    }
}

/** The signal icon, with the Wi-Fi standard in its lower end corner if that is turned on. */
@Composable
private fun WifiSignalIcon(icon: Icon, height: Dp) {
    val context = LocalContext.current
    val wifiStandard by
        remember(context) { WifiStandardController.wifiStandard(context) }
            .collectAsStateWithLifecycle(initialValue = ScanResult.WIFI_STANDARD_UNKNOWN)
    val standardIcon = WifiStandardController.iconRes(wifiStandard)
    if (standardIcon == null) {
        StatusBarIcon(icon = icon, iconHeightDp = height)
        return
    }
    // The number only fills a corner of its drawable, so draw that larger than the signal icon.
    Box {
        StatusBarIcon(
            icon = icon,
            iconHeightDp = height,
            modifier = Modifier.align(Alignment.CenterStart).padding(end = height * 0.32f),
        )
        StatusBarIcon(
            icon = Icon.Resource(standardIcon, contentDescription = null),
            iconHeightDp = height * 1.5f,
            modifier = Modifier.align(Alignment.CenterEnd).offset(y = height * -0.125f),
        )
    }
}
