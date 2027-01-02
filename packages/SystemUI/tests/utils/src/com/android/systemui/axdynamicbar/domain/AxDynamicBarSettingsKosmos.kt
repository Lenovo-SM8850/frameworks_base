/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.axdynamicbar.domain

import android.os.fakeExecutorHandler
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.settings.userTracker
import com.android.systemui.util.settings.fakeSettings

val Kosmos.axDynamicBarSettings by
    Kosmos.Fixture { AxDynamicBarSettings(fakeExecutorHandler, fakeSettings, userTracker) }
