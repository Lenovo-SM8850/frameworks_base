/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.notification.stack.domain.interactor

import com.android.systemui.keyguard.domain.interactor.keyguardInteractor
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.Kosmos.Fixture
import com.android.systemui.kosmos.applicationCoroutineScope
import com.android.systemui.scene.domain.interactor.sceneInteractor
import com.android.systemui.statusbar.notification.data.repository.activeNotificationListRepository
import com.android.systemui.util.settings.data.repository.userAwareSecureSettingsRepository

val Kosmos.lockscreenNotificationLayoutInteractor by Fixture {
    LockscreenNotificationLayoutInteractor(
        scope = applicationCoroutineScope,
        settingsRepository = userAwareSecureSettingsRepository,
        activeNotificationsRepository = activeNotificationListRepository,
        headsUpNotificationInteractor = headsUpNotificationInteractor,
        keyguardInteractor = keyguardInteractor,
        sceneInteractor = { sceneInteractor },
    )
}
