/*
 * SPDX-FileCopyrightText: Evolution X
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.synkaeon.scene.shade

import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.Kosmos.Fixture
import com.android.systemui.kosmos.applicationCoroutineScope
import com.android.systemui.util.settings.repository.lineageSystemSettingsRepository

val Kosmos.quickPulldownInteractor by Fixture {
    QuickPulldownInteractor(applicationCoroutineScope, lineageSystemSettingsRepository)
}
