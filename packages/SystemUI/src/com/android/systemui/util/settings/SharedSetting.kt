/*
 * Copyright (C) 2027 Synkaeon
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

package com.android.systemui.util.settings

import android.content.ContentResolver
import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import com.android.systemui.qs.shared.style.LiquidGlassUser

/**
 * Settings shown by many composables at once, such as the look of the quick settings tiles.
 *
 * Reading a setting of the current user is a binder call each time, as only the ones of the own
 * user are cached. A tile that reads and observes its settings itself makes more than ten of them
 * on the main thread. Here each setting is read and observed once for all of SystemUI.
 */
object SharedSetting {
    private val states = HashMap<String, MutableState<*>>()

    /**
     * The value [read] returns, read again when one of [uris] or the user changes. [id] names the
     * value, so the same id must always come with the same [uris] and [read].
     */
    @Synchronized
    fun <T> state(
        context: Context,
        id: String,
        uris: List<Uri>,
        read: (ContentResolver) -> T,
    ): State<T> {
        @Suppress("UNCHECKED_CAST")
        states[id]?.let {
            return it as State<T>
        }
        val resolver = context.applicationContext.contentResolver
        val state = mutableStateOf(read(resolver))
        states[id] = state
        val observer =
            object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) {
                    state.value = read(resolver)
                }
            }
        uris.forEach { resolver.registerContentObserver(it, false, observer, UserHandle.USER_ALL) }
        LiquidGlassUser.onSwitch { state.value = read(resolver) }
        return state
    }
}
