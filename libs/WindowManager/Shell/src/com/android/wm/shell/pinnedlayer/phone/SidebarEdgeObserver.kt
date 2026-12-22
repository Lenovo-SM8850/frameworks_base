// SPDX-License-Identifier: Apache-2.0
package com.android.wm.shell.pinnedlayer.phone

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Rect
import android.os.IBinder
import android.os.RemoteException
import android.os.UserHandle
import com.android.wm.shell.shared.sidebar.SidebarLaunchPolicy
import java.util.concurrent.Executor

/** Tracks the screen area of the sidebar's edge bar until it hides or its process dies. */
class SidebarEdgeObserver(
    private val context: Context,
    private val mainExecutor: Executor,
    private val onChanged: (Rect?) -> Unit,
) {
    private var owner: IBinder? = null
    private var ownerDeath: IBinder.DeathRecipient? = null

    fun start() {
        context.registerReceiver(object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val bounds = intent.getParcelableExtra(
                    SidebarLaunchPolicy.EXTRA_EDGE_BOUNDS, Rect::class.java)
                val sender = intent.extras?.getBinder(SidebarLaunchPolicy.EXTRA_EDGE_OWNER)
                mainExecutor.execute { update(sender, bounds) }
            }
        }, IntentFilter(SidebarLaunchPolicy.ACTION_EDGE_CHANGED),
            Manifest.permission.INTERNAL_SYSTEM_WINDOW, null, Context.RECEIVER_EXPORTED)
        // The sidebar may have reported its bar to an earlier Shell process.
        context.sendBroadcastAsUser(Intent(SidebarLaunchPolicy.ACTION_REQUEST_EDGE)
            .setPackage(SidebarLaunchPolicy.SIDEBAR_PACKAGE)
            .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY),
            UserHandle.SYSTEM, Manifest.permission.INTERNAL_SYSTEM_WINDOW)
    }

    fun update(sender: IBinder?, bounds: Rect?) {
        val visible = bounds?.takeIf { sender != null && !it.isEmpty }
        if (visible == null) {
            // A replaced process must not clear what its successor reported.
            if (sender != null && owner != null && sender != owner) return
            release()
            onChanged(null)
            return
        }
        if (sender != owner) {
            release()
            val death = IBinder.DeathRecipient { mainExecutor.execute { onOwnerDied(sender) } }
            try {
                sender!!.linkToDeath(death, 0)
            } catch (e: RemoteException) {
                onChanged(null)
                return
            }
            owner = sender
            ownerDeath = death
        }
        onChanged(visible)
    }

    private fun onOwnerDied(sender: IBinder?) {
        if (sender != owner) return
        owner = null
        ownerDeath = null
        onChanged(null)
    }

    private fun release() {
        ownerDeath?.let { owner?.unlinkToDeath(it, 0) }
        owner = null
        ownerDeath = null
    }
}
