/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.media

import android.app.WallpaperColors
import android.graphics.Bitmap
import android.graphics.RectF
import androidx.annotation.WorkerThread

/**
 * The cover art that covers the lock screen wallpaper.
 *
 * @param dim how much black lies over it, from 0 to 1
 */
class LockscreenArt(private val bitmap: Bitmap, val dim: Float) {
    private val colors = HashMap<RectF, WallpaperColors>()

    /** The colors of a part of the picture, each side from 0 to 1. Computed once for each part. */
    @WorkerThread
    @Synchronized
    fun colorsOf(region: RectF): WallpaperColors? {
        colors[region]?.let {
            return it
        }
        if (bitmap.isRecycled) return null
        val left = (region.left * bitmap.width).toInt().coerceIn(0, bitmap.width - 1)
        val top = (region.top * bitmap.height).toInt().coerceIn(0, bitmap.height - 1)
        val width = (region.width() * bitmap.width).toInt().coerceIn(1, bitmap.width - left)
        val height = (region.height() * bitmap.height).toInt().coerceIn(1, bitmap.height - top)
        val part = Bitmap.createBitmap(bitmap, left, top, width, height)
        return WallpaperColors.fromBitmap(part).also {
            colors[RectF(region)] = it
            // For the whole picture it is the same one
            if (part !== bitmap) part.recycle()
        }
    }
}
