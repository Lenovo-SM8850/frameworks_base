/*
 * Copyright (C) 2025-2026 crDroid Android Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

// QSPaginatedRowsRepository.kt
package com.android.systemui.qs.panels.data.repository

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.database.ContentObserver
import android.net.Uri
import android.os.UserHandle
import android.provider.Settings
import com.android.systemui.common.ui.data.repository.ConfigurationRepository
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.res.R
import com.android.systemui.shade.ShadeDisplayAware
import com.android.systemui.util.kotlin.emitOnStart
import com.android.systemui.util.kotlin.mapDirect
import javax.inject.Inject
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

@SysUISingleton
class QSPaginatedRowsRepository
@Inject
constructor(
    @Application private val context: Context,
    @ShadeDisplayAware private val resources: Resources,
    @ShadeDisplayAware private val configurationRepository: ConfigurationRepository,
    @Background private val backgroundContext: CoroutineContext,
) {
    private fun settingsChanges(): Flow<Unit> = callbackFlow {
        val uris: List<Uri> = listOf(
            Settings.System.getUriFor(Settings.System.QS_TILES_ROWS),
            Settings.System.getUriFor(Settings.System.QS_TILES_ROWS_LANDSCAPE)
        )
        val observer = object : ContentObserver(null) {
            override fun onChange(selfChange: Boolean, uri: Uri?) {
                trySend(Unit)
            }
        }
        val cr = context.contentResolver
        uris.forEach { cr.registerContentObserver(it, false, observer, UserHandle.USER_ALL) }
        awaitClose { cr.unregisterContentObserver(observer) }
    }

    private val fitWriteLock = Mutex()

    private fun readStoredRows(isLandscape: Boolean): Int? {
        val key = if (isLandscape) Settings.System.QS_TILES_ROWS_LANDSCAPE
                  else Settings.System.QS_TILES_ROWS
        return Settings.System.getStringForUser(
            context.contentResolver,
            key,
            UserHandle.USER_CURRENT,
        )?.toIntOrNull()
    }

    private fun readRows(): Int {
        val isLandscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val def = resources.getInteger(R.integer.quick_settings_paginated_grid_num_rows)
        return (readStoredRows(isLandscape) ?: def).coerceAtLeast(1)
    }

    /** Whether a numeric rows value is stored for the current orientation. */
    fun readIsRowsSet(): Boolean {
        val isLandscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        return readStoredRows(isLandscape) != null
    }

    /**
     * Records the height-filling row count for [isLandscape] so Evolver can expose it as the top
     * and default of its rows slider. Writes off the main thread only when the value changes,
     * one record at a time, so that the last measurement is the one stored.
     */
    suspend fun recordFitRows(rows: Int, isLandscape: Boolean) {
        if (rows <= 0) return
        val key = if (isLandscape) KEY_ROWS_FIT_LANDSCAPE else KEY_ROWS_FIT_PORTRAIT
        withContext(backgroundContext) {
            fitWriteLock.withLock {
                // A newer measurement cancels this one, which may still take the free lock after it.
                ensureActive()
                val cr = context.contentResolver
                val current =
                    Settings.System.getStringForUser(cr, key, UserHandle.USER_CURRENT)
                        ?.toIntOrNull()
                if (current != rows) {
                    Settings.System.putIntForUser(cr, key, rows, UserHandle.USER_CURRENT)
                }
            }
        }
    }

    private val changes: Flow<Unit> =
        merge(configurationRepository.onConfigurationChange, settingsChanges()).emitOnStart()

    val rows: Flow<Int> = changes.mapDirect { readRows() }

    val isRowsSet: Flow<Boolean> = changes.mapDirect { readIsRowsSet() }

    val defaultRows: Int =
        resources.getInteger(R.integer.quick_settings_paginated_grid_num_rows)

    companion object {
        private const val FIT_KEY_SUFFIX = "_fit"
        private val KEY_ROWS_FIT_PORTRAIT = Settings.System.QS_TILES_ROWS + FIT_KEY_SUFFIX
        private val KEY_ROWS_FIT_LANDSCAPE =
            Settings.System.QS_TILES_ROWS_LANDSCAPE + FIT_KEY_SUFFIX
    }
}
