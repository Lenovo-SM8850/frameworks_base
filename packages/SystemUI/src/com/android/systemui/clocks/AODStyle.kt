/*
 * Copyright (C) 2023-2024 the risingOS Android Project
 * Copyright (C) 2024-2026 Lunaris AOSP 
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.android.systemui.clocks

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.drawable.Drawable
import android.media.ThumbnailUtils
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.View
import android.widget.ImageView
import android.widget.RelativeLayout
import com.android.internal.os.BackgroundThread
import com.android.settingslib.drawable.CircleFramedDrawable
import com.android.systemui.Dependency
import com.android.systemui.plugins.statusbar.StatusBarStateController
import com.android.systemui.res.R
import com.android.systemui.tuner.TunerService

class AODStyle @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : RelativeLayout(context, attrs), TunerService.Tunable {

    private val tunerService: TunerService = Dependency.get(TunerService::class.java)
    private val statusBarStateController: StatusBarStateController =
        Dependency.get(StatusBarStateController::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val random = java.util.Random()

    private var aodImageView: ImageView? = null
    private var currImagePath: String? = null
    private var aodImageSwitch = false
    // The image belongs to the custom clocks. Their settings can arrive in any order.
    private val aodImageEnabled: Boolean
        get() = aodImageSwitch && customClockEnabled
    private var imageLoaded = false
    private var customClockEnabled = false
    private var isDozing = false

    private var currentShiftX = 0
    private var currentShiftY = 0

    private val burnInProtectionRunnable = object : Runnable {
        override fun run() {
            if (!isDozing) return
            currentShiftX = random.nextInt(BURN_IN_PROTECTION_MAX_SHIFT * 2) - BURN_IN_PROTECTION_MAX_SHIFT
            currentShiftY = random.nextInt(BURN_IN_PROTECTION_MAX_SHIFT * 2) - BURN_IN_PROTECTION_MAX_SHIFT
            aodImageView?.apply {
                translationX = currentShiftX.toFloat()
                translationY = currentShiftY.toFloat()
            }
            invalidate()
            handler.postDelayed(this, BURN_IN_PROTECTION_INTERVAL)
        }
    }

    private val statusBarStateListener = object : StatusBarStateController.StateListener {
        override fun onStateChanged(newState: Int) {}

        override fun onDozingChanged(dozing: Boolean) {
            if (isDozing == dozing) return
            isDozing = dozing
            updateAodImageView()
            if (isDozing) {
                startBurnInProtection()
            } else {
                stopBurnInProtection()
            }
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        tunerService.addTunable(
            this,
            ClockStyle.CLOCK_STYLE_KEY,
            CUSTOM_AOD_IMAGE_URI_KEY,
            CUSTOM_AOD_IMAGE_ENABLED_KEY,
        )
        statusBarStateController.addCallback(statusBarStateListener)
        loadAodImage()
        statusBarStateListener.onDozingChanged(statusBarStateController.isDozing)
    }

    override fun onFinishInflate() {
        super.onFinishInflate()
        aodImageView = findViewById(R.id.custom_aod_image_view)
        loadAodImage()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        statusBarStateController.removeCallback(statusBarStateListener)
        tunerService.removeTunable(this)
        handler.removeCallbacks(burnInProtectionRunnable)
        aodImageView?.apply {
            animate().cancel()
            setImageDrawable(null)
        }
        imageLoaded = false
        isDozing = false
    }

    override fun onTuningChanged(key: String?, newValue: String?) {
        when (key) {
            ClockStyle.CLOCK_STYLE_KEY -> {
                val clockStyle = TunerService.parseInteger(newValue, 0)
                customClockEnabled = clockStyle != 0
            }
            CUSTOM_AOD_IMAGE_URI_KEY -> {
                if (newValue != currImagePath) {
                    // Another user may have no image, and must not see the one of the last user
                    currImagePath = newValue
                    imageLoaded = false
                    aodImageView?.setImageDrawable(null)
                    loadAodImage()
                }
            }
            CUSTOM_AOD_IMAGE_ENABLED_KEY -> {
                aodImageSwitch = TunerService.parseIntegerSwitch(newValue, false)
            }
        }
    }

    private fun startBurnInProtection() {
        handler.removeCallbacks(burnInProtectionRunnable)
        handler.postDelayed(burnInProtectionRunnable, BURN_IN_PROTECTION_INTERVAL)
    }

    private fun stopBurnInProtection() {
        handler.removeCallbacks(burnInProtectionRunnable)
        aodImageView?.apply {
            translationX = 0f
            translationY = 0f
        }
    }

    private fun updateAodImageView() {
        val imageView = aodImageView
        if (imageView == null || !aodImageEnabled) {
            imageView?.visibility = View.GONE
            return
        }
        loadAodImage()
        if (isDozing) {
            imageView.visibility = View.VISIBLE
            imageView.scaleX = 0f
            imageView.scaleY = 0f
            imageView.animate()
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(500)
                .withEndAction { startBurnInProtection() }
                .start()
        } else {
            imageView.animate()
                .scaleX(0f)
                .scaleY(0f)
                .setDuration(250)
                .withEndAction {
                    imageView.visibility = View.GONE
                    stopBurnInProtection()
                }
                .start()
        }
    }

    private fun loadAodImage() {
        val imageView = aodImageView ?: return
        val path = currImagePath
        if (path.isNullOrEmpty() || imageLoaded) return
        imageLoaded = true

        val size = context.resources.getDimension(R.dimen.custom_aod_image_size).toInt()
        BackgroundThread.getExecutor().execute {
            val image = decodeAodImage(path, size)
            handler.post {
                // Another image was chosen, or the view is gone
                if (path != currImagePath || !isAttachedToWindow) return@post
                imageLoaded = image != null
                if (image != null) imageView.setImageDrawable(image)
                else imageView.visibility = View.GONE
            }
        }
    }

    private fun decodeAodImage(path: String, size: Int): Drawable? =
        try {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, options)
            var sample = 1
            while (minOf(options.outWidth, options.outHeight) / (sample * 2) >= size) sample *= 2
            options.inJustDecodeBounds = false
            options.inSampleSize = sample
            BitmapFactory.decodeFile(path, options)?.let { bitmap ->
                CircleFramedDrawable(ThumbnailUtils.extractThumbnail(bitmap, size, size), size)
            }
        } catch (e: Exception) {
            null
        }

    companion object {
        private const val CUSTOM_AOD_IMAGE_URI_KEY = "system:custom_aod_image_uri"
        private const val CUSTOM_AOD_IMAGE_ENABLED_KEY = "system:custom_aod_image_enabled"

        private const val BURN_IN_PROTECTION_INTERVAL = 60_000L
        private const val BURN_IN_PROTECTION_MAX_SHIFT = 4
    }
}
