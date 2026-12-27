// SPDX-License-Identifier: Apache-2.0

package com.android.systemui.qs.panels.domain.startable

import com.android.app.tracing.coroutines.launchTraced
import com.android.systemui.CoreStartable
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.qs.panels.data.repository.QsSliderSettingsRepository
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope

/** Keeps the slider settings with the panel style, also while no panel is shown. */
@SysUISingleton
class QsSliderDefaultsStartable
@Inject
constructor(
    private val repository: QsSliderSettingsRepository,
    @Background private val scope: CoroutineScope,
) : CoreStartable {
    override fun start() {
        scope.launchTraced("QsSliderDefaultsStartable") { repository.followPanelStyle() }
    }
}
