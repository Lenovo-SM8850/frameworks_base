// SPDX-License-Identifier: Apache-2.0

package com.android.systemui.qs.panels.data.repository

import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.applicationCoroutineScope
import com.android.systemui.kosmos.testDispatcher
import com.android.systemui.user.data.repository.userRepository
import com.android.systemui.util.settings.fakeSettings

val Kosmos.axQsSettingsRepository by
    Kosmos.Fixture {
        AxQsSettingsRepository(
            systemSettings = fakeSettings,
            secureSettings = fakeSettings,
            userRepository = userRepository,
            applicationScope = applicationCoroutineScope,
            backgroundDispatcher = testDispatcher,
        )
    }
