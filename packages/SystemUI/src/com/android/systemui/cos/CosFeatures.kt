/*
 * Copyright (C) 2026 The PenguinOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.cos

import android.app.ActivityManager
import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import com.android.systemui.qs.shared.style.LiquidGlassUser
import com.android.systemui.statusbar.notification.stack.shared.model.LockscreenNotificationLayout
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class CosFeature(
    val key: String,
    val defaultOn: Boolean = false,
    /** Whether the switch for all parts sets this one while it has no value of its own. */
    val followsAll: Boolean = true,
) {
    AppMotion("cos_app_motion", defaultOn = true),
    Recents("cos_recents"),
    Shade("cos_shade"),
    QuickSettings("cos_qs"),
    MediaLights("cos_media"),
    LockscreenMedia("cos_lockscreen_media"),
    LockscreenGlass("cos_lockscreen_glass"),
    Clock("cos_clock"),
    Volume("cos_volume"),
    MobileIcons("cos_mobile_icons"),
    NotificationPile("cos_notification_pile", followsAll = false);

    companion object {
        const val ALL = "cos_experience"
    }
}

object CosFeatures {
    private val states = HashMap<CosFeature, MutableStateFlow<Boolean>>()

    /** Cheap, as it reads the kept state. */
    @JvmStatic
    fun isOn(context: Context, feature: CosFeature): Boolean = state(context, feature).value

    private fun read(context: Context, feature: CosFeature): Boolean {
        if (feature == CosFeature.Shade) migrateShadeDefault(context)
        val resolver = context.contentResolver
        if (
            feature == CosFeature.NotificationPile && LockscreenNotificationLayout.isPile(resolver)
        ) {
            return true
        }
        val user = UserHandle.USER_CURRENT
        val default = if (feature.defaultOn) 1 else 0
        val all =
            if (feature.followsAll) {
                Settings.Secure.getIntForUser(resolver, CosFeature.ALL, default, user)
            } else {
                default
            }
        return Settings.Secure.getIntForUser(resolver, feature.key, all, user) == 1
    }

    @Volatile private var shadeDefaultMigratedUser = UserHandle.USER_NULL

    /**
     * The Shade part used to turn itself on while neither it nor the master switch was set, when
     * the ColorOS Liquid Glass style or the ColorOS QS panel was picked, so picking a QS layout
     * changed the whole shade. It is off until it is set now, as each part is. Once, set it for
     * whom that old default had it on, so their shade stays as it is.
     */
    private fun migrateShadeDefault(context: Context) {
        val user = ActivityManager.getCurrentUser()
        if (shadeDefaultMigratedUser == user) return
        shadeDefaultMigratedUser = user
        val resolver = context.contentResolver
        if (Settings.Secure.getIntForUser(resolver, SHADE_DEFAULT_MIGRATED, 0, user) == 1) return
        if (
            Settings.Secure.getStringForUser(resolver, CosFeature.ALL, user) == null &&
                Settings.Secure.getStringForUser(resolver, CosFeature.Shade.key, user) == null &&
                (Settings.Secure.getIntForUser(
                    resolver,
                    LIQUID_GLASS_STYLE,
                    0,
                    user,
                ) == LIQUID_GLASS_STYLE_COLOROS ||
                    Settings.System.getIntForUser(
                        resolver,
                        QS_PANEL_STYLE,
                        0,
                        user,
                    ) == QS_PANEL_STYLE_COLOROS)
        ) {
            Settings.Secure.putIntForUser(resolver, CosFeature.Shade.key, 1, user)
        }
        Settings.Secure.putIntForUser(resolver, SHADE_DEFAULT_MIGRATED, 1, user)
    }

    private const val SHADE_DEFAULT_MIGRATED = "cos_shade_default_migrated"
    private const val LIQUID_GLASS_STYLE = "liquid_glass_style"
    private const val LIQUID_GLASS_STYLE_COLOROS = 1
    private const val QS_PANEL_STYLE = "qs_panel_style"
    private const val QS_PANEL_STYLE_COLOROS = 2

    @JvmStatic
    fun state(context: Context, feature: CosFeature): StateFlow<Boolean> =
        synchronized(states) {
            states.getOrPut(feature) {
                val app = context.applicationContext
                MutableStateFlow(read(app, feature)).also { flow ->
                    val observer =
                        object : ContentObserver(Handler(Looper.getMainLooper())) {
                            override fun onChange(selfChange: Boolean) {
                                flow.value = read(app, feature)
                            }
                        }
                    val resolver = app.contentResolver
                    resolver.registerContentObserver(
                        Settings.Secure.getUriFor(CosFeature.ALL),
                        false,
                        observer,
                        UserHandle.USER_ALL,
                    )
                    resolver.registerContentObserver(
                        Settings.Secure.getUriFor(feature.key),
                        false,
                        observer,
                        UserHandle.USER_ALL,
                    )
                    if (feature == CosFeature.NotificationPile) {
                        // It is also one of the layouts of the lock screen.
                        resolver.registerContentObserver(
                            Settings.Secure.getUriFor(LockscreenNotificationLayout.SETTING),
                            false,
                            observer,
                            UserHandle.USER_ALL,
                        )
                    }
                    LiquidGlassUser.onSwitch { flow.value = read(app, feature) }
                    // It may have changed before the observers were there.
                    flow.value = read(app, feature)
                }
            }
        }
}

@Composable
fun rememberCosFeature(feature: CosFeature): Boolean {
    val on by CosFeatures.state(LocalContext.current, feature).collectAsState()
    return on
}
