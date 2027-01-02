/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.style

import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.provider.Settings
import androidx.annotation.VisibleForTesting
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import com.android.systemui.cos.CosFeature
import com.android.systemui.cos.CosFeatures
import com.android.systemui.qs.shared.style.LiquidGlassUser
import com.android.systemui.style.SystemStyle.Part
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The styles of the parts that change while they are on the screen. Each one is read once, and
 * again only when one of its settings or the user changes.
 */
object SystemStyles {
    private val states = HashMap<Any, MutableStateFlow<SystemStyle>>()

    /** The style of [part] for the current user. */
    fun state(context: Context, part: Part): StateFlow<SystemStyle> =
        state(context, part, part.uris) { SystemStyle.of(it, part) }

    /**
     * The style of the mobile signal. It is that of [Part.STATUS_BAR_SIGNAL], but the ColorOS
     * experience has a switch for the mobile icons, which still counts as long as the part has no
     * style of its own.
     */
    fun mobileSignal(context: Context): StateFlow<SystemStyle> {
        val uris =
            Part.STATUS_BAR_SIGNAL.uris +
                listOf(CosFeature.MobileIcons.key, CosFeature.ALL).map {
                    Settings.Secure.getUriFor(it)
                }
        return state(context, CosFeature.MobileIcons, uris, ::readMobileSignal)
    }

    private fun readMobileSignal(context: Context): SystemStyle =
        mobileSignal(
            part = SystemStyle.of(context, Part.STATUS_BAR_SIGNAL),
            isOwn = SystemStyle.isOwn(context, Part.STATUS_BAR_SIGNAL),
            isCosOn = CosFeatures.read(context, CosFeature.MobileIcons),
            isCosSet =
                Settings.Secure.getStringForUser(
                    context.contentResolver,
                    CosFeature.MobileIcons.key,
                    UserHandle.USER_CURRENT,
                ) != null,
        )

    @VisibleForTesting
    fun mobileSignal(
        part: SystemStyle,
        isOwn: Boolean,
        isCosOn: Boolean,
        isCosSet: Boolean,
    ): SystemStyle =
        when {
            isOwn -> part
            isCosOn -> SystemStyle.COLOR_OS
            // Turned off by hand while the whole system is ColorOS
            part == SystemStyle.COLOR_OS && isCosSet -> SystemStyle.STOCK
            else -> part
        }

    private fun state(
        context: Context,
        key: Any,
        uris: List<Uri>,
        read: (Context) -> SystemStyle,
    ): StateFlow<SystemStyle> =
        synchronized(states) {
            states.getOrPut(key) {
                val app = context.applicationContext
                MutableStateFlow(read(app)).also { flow ->
                    val observer =
                        object : ContentObserver(Handler(Looper.getMainLooper())) {
                            override fun onChange(selfChange: Boolean) {
                                flow.value = read(app)
                            }
                        }
                    for (uri in uris) {
                        app.contentResolver.registerContentObserver(
                            uri,
                            false,
                            observer,
                            UserHandle.USER_ALL,
                        )
                    }
                    LiquidGlassUser.onSwitch { flow.value = read(app) }
                    // It may have changed before the observers were there.
                    flow.value = read(app)
                }
            }
        }
}

@Composable
fun rememberSystemStyle(part: Part): SystemStyle {
    val style by SystemStyles.state(LocalContext.current, part).collectAsState()
    return style
}

/** The style of the mobile signal, see [SystemStyles.mobileSignal]. */
@Composable
fun rememberMobileSignalStyle(): SystemStyle {
    val style by SystemStyles.mobileSignal(LocalContext.current).collectAsState()
    return style
}
