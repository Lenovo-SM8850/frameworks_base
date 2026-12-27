/*
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.appdatabackup

import android.app.appbackup.AppDataBackupRestoreManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Process
import android.os.UserHandle
import java.io.IOException

private const val SANDBOX_PACKAGE = "com.crdroid.sandbox"

/** An app that saves and restores its own data for the backup service. */
internal class SystemDataApp(val packageName: String, private val mainUserOnly: Boolean = false) {

    /** Returns what the app says about its data, or null if there is no such app for this user. */
    fun status(context: Context): Bundle? {
        if (mainUserOnly && UserHandle.myUserId() != UserHandle.USER_SYSTEM) return null
        val authority = "$packageName.databackup"
        val provider = context.packageManager.resolveContentProvider(authority, 0)
        if (provider == null || provider.packageName != packageName ||
            provider.applicationInfo.uid != Process.myUid()) return null
        val client = context.contentResolver.acquireUnstableContentProviderClient(authority)
            ?: throw IOException("$packageName could not be started")
        val status = client.use { it.call("status", null, null) }
            ?: throw IOException("$packageName does not support backups")
        status.getString("error")?.let { throw IOException(it) }
        return status
    }
}

internal val systemDataApps = mapOf(
    AppDataBackupRestoreManager.DATA_TYPE_HOME_SCREEN to
        SystemDataApp("com.google.android.apps.nexuslauncher"),
    AppDataBackupRestoreManager.DATA_TYPE_SANDBOX to SystemDataApp(SANDBOX_PACKAGE, mainUserOnly = true),
    AppDataBackupRestoreManager.DATA_TYPE_GAME_SPACE to SystemDataApp("io.chaldeaprjkt.gamespace"),
    AppDataBackupRestoreManager.DATA_TYPE_GAME_TUNING to
        SystemDataApp("io.github.miner7222.gametuning"),
    AppDataBackupRestoreManager.DATA_TYPE_DOLBY to SystemDataApp("org.lunaris.dolby"),
)

/** The Sandbox lock; it answers with RESULT_OK once the user has passed it. */
internal fun sandboxLockIntent(): Intent = Intent("com.crdroid.sandbox.action.AUTHENTICATE")
    .setClassName(SANDBOX_PACKAGE, "$SANDBOX_PACKAGE.AuthenticateActivity")
