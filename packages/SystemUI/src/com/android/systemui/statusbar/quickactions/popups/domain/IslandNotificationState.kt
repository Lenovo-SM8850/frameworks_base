// SPDX-License-Identifier: Apache-2.0

package com.android.systemui.statusbar.quickactions.popups.domain

import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.statusbar.notification.headsup.HeadsUpManager
import java.util.concurrent.CopyOnWriteArraySet
import javax.inject.Inject

/** The islands that show notifications themselves, in place of heads-up notifications. */
@SysUISingleton
class IslandNotificationState @Inject constructor(private val headsUpManager: HeadsUpManager) {
    private val islands = CopyOnWriteArraySet<Any>()

    val isShowingNotifications: Boolean
        get() = islands.isNotEmpty()

    fun setShowingNotifications(island: Any, showing: Boolean) {
        val wasShowing = isShowingNotifications
        if (showing) islands.add(island) else islands.remove(island)
        if (!wasShowing && isShowingNotifications) {
            headsUpManager.releaseAllImmediately("IslandNotificationState")
        }
    }
}
