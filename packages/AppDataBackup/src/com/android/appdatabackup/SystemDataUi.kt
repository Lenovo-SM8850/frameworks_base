/*
 * Copyright (C) 2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.android.appdatabackup

import android.app.appbackup.AppDataBackupRestoreManager
import android.os.UserHandle
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Message
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

/** The data types that Swift Backup has too. */
internal val swiftDataTypes = listOf(
    AppDataBackupRestoreManager.DATA_TYPE_CALL_LOGS,
    AppDataBackupRestoreManager.DATA_TYPE_MESSAGES,
    AppDataBackupRestoreManager.DATA_TYPE_WIFI,
)

/** The service backs up and restores messages only for the device owner user. */
internal fun isAllowedForUser(type: Int): Boolean =
    type != AppDataBackupRestoreManager.DATA_TYPE_MESSAGES || UserHandle.myUserId() == UserHandle.USER_SYSTEM

internal val systemDataTypes = swiftDataTypes + systemDataApps.keys

internal fun systemDataLabel(type: Int): Int = when (type) {
    AppDataBackupRestoreManager.DATA_TYPE_CALL_LOGS -> R.string.system_calls
    AppDataBackupRestoreManager.DATA_TYPE_MESSAGES -> R.string.system_messages
    AppDataBackupRestoreManager.DATA_TYPE_WIFI -> R.string.system_wifi
    AppDataBackupRestoreManager.DATA_TYPE_HOME_SCREEN -> R.string.system_home_screen
    AppDataBackupRestoreManager.DATA_TYPE_SANDBOX -> R.string.system_sandbox
    AppDataBackupRestoreManager.DATA_TYPE_GAME_SPACE -> R.string.system_game_space
    AppDataBackupRestoreManager.DATA_TYPE_GAME_TUNING -> R.string.system_game_tuning
    AppDataBackupRestoreManager.DATA_TYPE_DOLBY -> R.string.system_dolby
    else -> R.string.system_data
}

internal fun systemDataHelp(type: Int): Int = when (type) {
    AppDataBackupRestoreManager.DATA_TYPE_CALL_LOGS -> R.string.system_calls_help
    AppDataBackupRestoreManager.DATA_TYPE_MESSAGES -> R.string.system_messages_help
    AppDataBackupRestoreManager.DATA_TYPE_WIFI -> R.string.system_wifi_help
    AppDataBackupRestoreManager.DATA_TYPE_HOME_SCREEN -> R.string.system_home_screen_help
    AppDataBackupRestoreManager.DATA_TYPE_SANDBOX -> R.string.system_sandbox_help
    AppDataBackupRestoreManager.DATA_TYPE_GAME_SPACE -> R.string.system_game_space_help
    AppDataBackupRestoreManager.DATA_TYPE_GAME_TUNING -> R.string.system_game_tuning_help
    AppDataBackupRestoreManager.DATA_TYPE_DOLBY -> R.string.system_dolby_help
    else -> R.string.system_data
}

@Composable
internal fun systemDataRestoreMessage(type: Int): String = when (type) {
    AppDataBackupRestoreManager.DATA_TYPE_CALL_LOGS,
    AppDataBackupRestoreManager.DATA_TYPE_MESSAGES -> stringResource(R.string.system_restore_message)
    AppDataBackupRestoreManager.DATA_TYPE_WIFI -> stringResource(R.string.system_wifi_restore_message)
    AppDataBackupRestoreManager.DATA_TYPE_HOME_SCREEN -> stringResource(R.string.system_home_screen_restore_message)
    AppDataBackupRestoreManager.DATA_TYPE_SANDBOX -> stringResource(R.string.system_sandbox_restore_message)
    AppDataBackupRestoreManager.DATA_TYPE_GAME_SPACE,
    AppDataBackupRestoreManager.DATA_TYPE_GAME_TUNING,
    AppDataBackupRestoreManager.DATA_TYPE_DOLBY ->
        stringResource(R.string.system_settings_restore_message, stringResource(systemDataLabel(type)))
    else -> stringResource(R.string.system_data)
}

internal fun systemDataIcon(type: Int) = when (type) {
    AppDataBackupRestoreManager.DATA_TYPE_CALL_LOGS -> Icons.Rounded.Call
    AppDataBackupRestoreManager.DATA_TYPE_MESSAGES -> Icons.AutoMirrored.Rounded.Message
    AppDataBackupRestoreManager.DATA_TYPE_WIFI -> Icons.Rounded.Wifi
    AppDataBackupRestoreManager.DATA_TYPE_HOME_SCREEN -> Icons.Rounded.Home
    AppDataBackupRestoreManager.DATA_TYPE_SANDBOX -> Icons.Rounded.Shield
    AppDataBackupRestoreManager.DATA_TYPE_GAME_SPACE -> Icons.Rounded.SportsEsports
    AppDataBackupRestoreManager.DATA_TYPE_GAME_TUNING -> Icons.Rounded.Tune
    AppDataBackupRestoreManager.DATA_TYPE_DOLBY -> Icons.Rounded.GraphicEq
    else -> Icons.Rounded.Backup
}

@Composable
internal fun SystemDataCards(types: Set<Int>, enabled: Boolean, onBackup: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(bottom = 16.dp), Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.system_data), style = MaterialTheme.typography.titleMediumEmphasized)
        systemDataTypes.filter { it in types }.forEach { type ->
            Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    BackupEmblem(systemDataIcon(type), Modifier.size(48.dp))
                    Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
                        Text(stringResource(systemDataLabel(type)), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(systemDataHelp(type)), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(onClick = { onBackup(type) }, enabled = enabled) {
                        Text(stringResource(R.string.action_back_up))
                    }
                }
            }
        }
    }
}
