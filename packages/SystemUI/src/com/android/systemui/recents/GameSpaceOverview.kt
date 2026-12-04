// SPDX-License-Identifier: Apache-2.0

package com.android.systemui.recents

import android.content.Context
import android.content.Intent
import android.os.UserHandle
import com.android.systemui.CoreStartable
import com.android.systemui.LauncherProxyService
import javax.inject.Inject

class GameSpaceOverview @Inject constructor(
    private val context: Context,
    private val launcherProxyService: LauncherProxyService,
) : CoreStartable {
    override fun start() {
        launcherProxyService.addCallback(object : LauncherProxyService.LauncherProxyListener {
            override fun onOverviewVisibilityChanged(visible: Boolean) {
                sendOverviewVisibility(visible)
            }

            override fun onConnectionChanged(isConnected: Boolean) {
                if (!isConnected) sendOverviewVisibility(false)
            }
        })
    }

    private fun sendOverviewVisibility(visible: Boolean) {
        val intent = Intent(ACTION_OVERVIEW_VISIBILITY_CHANGED)
            .setPackage(GAME_SPACE_PACKAGE)
            .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY or Intent.FLAG_RECEIVER_FOREGROUND)
            .putExtra(KEY_VISIBLE, visible)
        context.sendBroadcastAsUser(intent, UserHandle.CURRENT)
    }

    companion object {
        private const val GAME_SPACE_PACKAGE = "io.chaldeaprjkt.gamespace"
        private const val ACTION_OVERVIEW_VISIBILITY_CHANGED =
            "io.chaldeaprjkt.gamespace.action.OVERVIEW_VISIBILITY_CHANGED"
        private const val KEY_VISIBLE = "visible"
    }
}
