/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.clocks

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.app.WallpaperManager.FLAG_LOCK
import android.app.WallpaperManager.FLAG_SYSTEM
import android.content.Context
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.os.SystemProperties
import android.os.UserHandle
import android.util.Log
import com.android.internal.os.BackgroundThread
import com.android.systemui.Dependency
import com.android.systemui.media.LockscreenArt
import com.android.systemui.media.MediaViewController
import com.android.systemui.res.R
import com.android.systemui.settings.UserTracker
import java.util.concurrent.Executor

/**
 * What lies behind the lock screen clock, as the [ClockTone] that can be read on it.
 *
 * The colors are the ones the wallpaper itself reports, of the whole picture and of the part behind
 * the clock. Each part is asked for once per wallpaper and then kept, also for the next lock screen,
 * so nothing is computed until the wallpaper or the cover art changes. There are listeners between
 * [start] and [stop] only.
 */
class ClockBackdrop(private val context: Context, private val onToneChanged: (ClockTone) -> Unit) {
    private val handler = Handler(Looper.getMainLooper())
    private val mainExecutor: Executor = context.mainExecutor
    private val userTracker: UserTracker = Dependency.get(UserTracker::class.java)
    private val wallpaperManager = WallpaperManager.getInstance(context)

    private var isStarted = false
    private var region: RectF? = null
    private var art: LockscreenArt? = null
    /** Only the answer to the last question counts. */
    private var question = 0
    private var regionRequest: RegionRequest? = null

    private val colorsListener =
        object : WallpaperManager.OnColorsChangedListener {
            override fun onColorsChanged(colors: WallpaperColors?, which: Int) {}

            override fun onColorsChanged(colors: WallpaperColors?, which: Int, userId: Int) {
                if (userId != userTracker.userId) return
                if (which and FLAG_LOCK == 0 && kept.hasOwnLockWallpaper) return
                kept.clear()
                ask()
            }
        }

    private val userCallback =
        object : UserTracker.Callback {
            override fun onUserChanged(newUser: Int, userContext: Context) = ask()
        }

    private val artListener =
        MediaViewController.LockscreenArtListener {
            if (art !== it) {
                art = it
                ask()
            }
        }

    /** The last answer for the current user, so that a new lock screen starts with it. */
    val lastTone: ClockTone?
        get() = kept.lastTone?.takeIf { kept.lastToneUser == userTracker.userId }

    fun start() {
        if (isStarted) return
        isStarted = true
        // The first listener of a process decides for all of them which user they hear about
        wallpaperManager.addOnColorsChangedListener(colorsListener, handler, UserHandle.USER_ALL)
        userTracker.addCallback(userCallback, mainExecutor)
        MediaViewController.getOrNull()?.addLockscreenArtListener(artListener)
        ask()
    }

    fun stop() {
        if (!isStarted) return
        isStarted = false
        question++
        wallpaperManager.removeOnColorsChangedListener(colorsListener, UserHandle.USER_ALL)
        userTracker.removeCallback(userCallback)
        MediaViewController.getOrNull()?.removeLockscreenArtListener(artListener)
        art = null
        cancelRegionRequest()
    }

    /** The part of the screen with the clock, each side from 0 to 1. */
    fun setRegion(left: Float, top: Float, right: Float, bottom: Float) {
        val rounded = roundRegion(left, top, right, bottom) ?: return
        if (rounded == region) return
        region = rounded
        ask()
    }

    private fun ask() {
        if (!isStarted) return
        val region = region ?: return
        val art = art
        val user = userTracker.userId
        val number = ++question
        BackgroundThread.getExecutor().execute {
            val tone =
                try {
                    if (art != null) toneOf(art, region) else toneOfWallpaper(user, region)
                } catch (e: RuntimeException) {
                    Log.w(TAG, "No colors behind the clock", e)
                    ClockTone.UNKNOWN
                }
            mainExecutor.execute {
                if (!isStarted || number != question) return@execute
                kept.lastTone = tone
                kept.lastToneUser = user
                onToneChanged(tone)
            }
        }
    }

    private fun toneOf(art: LockscreenArt, region: RectF): ClockTone {
        val colors = art.colorsOf(region) ?: return ClockTone.UNKNOWN
        return ClockContrast.choose(
            colors.allColors,
            colors.primaryColor.toArgb(),
            over(art.dim, scrimDim()),
        )
    }

    private fun toneOfWallpaper(user: Int, region: RectF): ClockTone {
        val lockId = wallpaperManager.getWallpaperIdForUser(FLAG_LOCK, user)
        val hasOwn = lockId > 0
        val id = if (hasOwn) lockId else wallpaperManager.getWallpaperIdForUser(FLAG_SYSTEM, user)
        kept.keepOnly(user, id, hasOwn)
        // The home wallpaper, if there is no other one for the lock screen
        val whole =
            kept.whole
                ?: wallpaperManager.getWallpaperColors(FLAG_LOCK, user)?.also { kept.whole = it }
                ?: return ClockTone.UNKNOWN
        val part = kept.partOf(region)
        if (part == null) mainExecutor.execute { requestRegion(user, id, region) }
        return ClockContrast.choose(
            (part ?: whole).allColors,
            whole.primaryColor.toArgb(),
            over(effectDim(hasOwn), scrimDim()),
        )
    }

    /** Asks the wallpaper for the colors of a part of it, and stops listening with the answer. */
    private fun requestRegion(user: Int, id: Int, region: RectF) {
        if (!isStarted || art != null || region != this.region) return
        if (regionRequest?.isFor(user, id, region) == true) return
        cancelRegionRequest()
        regionRequest = RegionRequest(user, id, region).also { it.start() }
    }

    private fun cancelRegionRequest() {
        regionRequest?.stop()
        regionRequest = null
    }

    private inner class RegionRequest(
        private val user: Int,
        private val id: Int,
        private val region: RectF,
    ) : WallpaperManager.LocalWallpaperColorConsumer {
        private val manager = WallpaperManager.getInstance(userTracker.userContext)

        fun isFor(user: Int, id: Int, region: RectF) =
            user == this.user && id == this.id && region == this.region

        fun start() = manager.addOnColorsChangedListener(this, listOf(region), FLAG_LOCK)

        fun stop() = manager.removeOnColorsChangedListener(this)

        // On a binder thread, in a loop over the listeners, so it cannot leave them here
        override fun onColorsChanged(area: RectF?, colors: WallpaperColors?) {
            mainExecutor.execute {
                if (regionRequest !== this) return@execute
                cancelRegionRequest()
                kept.keepPart(user, id, region, colors)
                ask()
            }
        }
    }

    /** The dimming of AeonLab's wallpaper effects, which the reported colors do not have. */
    private fun effectDim(hasOwnLockWallpaper: Boolean): Float {
        val isDimmed =
            when (SystemProperties.getInt("persist.sys.wallpaper.dim_enabled", 0)) {
                1 -> true
                2 -> hasOwnLockWallpaper
                3 -> !hasOwnLockWallpaper
                else -> false
            }
        if (!isDimmed) return 0f
        return SystemProperties.getInt("persist.sys.wallpaper.dim_level", 10) / 100f
    }

    private fun scrimDim(): Float = context.resources.getFloat(R.dimen.lockscreen_behind_scrim_alpha)

    /** What is known about the wallpaper of one user. */
    private class Kept {
        private var user = UserHandle.USER_NULL
        private var id = 0
        private val parts = HashMap<RectF, WallpaperColors?>()

        @get:Synchronized
        @set:Synchronized
        var whole: WallpaperColors? = null

        @Volatile
        var hasOwnLockWallpaper = false
            private set

        // Main thread only
        var lastTone: ClockTone? = null
        var lastToneUser = UserHandle.USER_NULL

        @Synchronized
        fun clear() {
            whole = null
            parts.clear()
        }

        @Synchronized
        fun keepOnly(user: Int, id: Int, hasOwnLockWallpaper: Boolean) {
            this.hasOwnLockWallpaper = hasOwnLockWallpaper
            if (this.user == user && this.id == id) return
            this.user = user
            this.id = id
            clear()
        }

        /** The whole picture stands in for a part the wallpaper could not tell about. */
        @Synchronized
        fun partOf(region: RectF): WallpaperColors? =
            if (region in parts) parts[region] ?: whole else null

        @Synchronized
        fun keepPart(user: Int, id: Int, region: RectF, colors: WallpaperColors?) {
            if (this.user == user && this.id == id) parts[region] = colors
        }
    }

    companion object {
        private const val TAG = "ClockBackdrop"
        private const val STEPS = 20f

        private val kept = Kept()

        /** How dark [first] and [second] are on top of each other. */
        private fun over(first: Float, second: Float) = 1f - (1f - first) * (1f - second)

        /**
         * In steps of a twentieth of the screen, so that small moves of the clock do not ask again.
         * The wallpaper counts the sides from 0 up to 1, without the 1 itself.
         */
        internal fun roundRegion(left: Float, top: Float, right: Float, bottom: Float): RectF? {
            if (!(right > left && bottom > top)) return null
            fun down(value: Float) =
                (kotlin.math.floor(value * STEPS) / STEPS).coerceIn(0f, 1f - 3 / STEPS)
            fun up(value: Float, from: Float) =
                (kotlin.math.ceil(value * STEPS) / STEPS).coerceIn(from + 1 / STEPS, 1f - 1 / STEPS)
            val x = down(left)
            val y = down(top)
            return RectF(x, y, up(right, x), up(bottom, y))
        }
    }
}
