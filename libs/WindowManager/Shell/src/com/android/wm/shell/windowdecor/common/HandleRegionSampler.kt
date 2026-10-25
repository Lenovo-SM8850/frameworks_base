// SPDX-License-Identifier: Apache-2.0
package com.android.wm.shell.windowdecor.common

import android.app.TaskInfo
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.View
import com.android.internal.os.BackgroundThread
import com.android.wm.shell.common.SurfaceFrameRate
import com.android.wm.shell.shared.handles.RegionSamplingHelper
import java.util.concurrent.Executor

/** Reuses navigation-handle sampling and its luminance hysteresis behind one visible handle. */
class HandleRegionSampler(private val view: View, private val tint: (Boolean) -> Unit) : AutoCloseable {
    private val handler = Handler(Looper.myLooper() ?: Looper.getMainLooper())
    private val region = Rect()
    private var visible = false
    private var fallbackLight = false
    private var unavailable = false
    private var closed = false
    var sampledLight: Boolean? = null
        private set
    private var helper: RegionSamplingHelper? = null
    private var samplingContext: List<Int>? = null
    private var generation = 0
    private var isSampled = false
    private val main = Executor { handler.post(it) }
    private val background = Executor { command ->
        val commandGeneration = generation
        BackgroundThread.getExecutor().execute {
            try { command.run() } catch (e: SecurityException) {
                handler.post { if (!closed && generation == commandGeneration) {
                    unavailable = true; stop(); sampledLight = null; tint(fallbackLight)
                } }
            } catch (e: UnsupportedOperationException) {
                handler.post { if (!closed && generation == commandGeneration) {
                    unavailable = true; stop(); sampledLight = null; tint(fallbackLight)
                } }
            }
        }
    }
    private val motionListener: () -> Unit = {
        if (!closed) {
            // The last sample stays until the next one. Every page change in an app is such a
            // motion, and the color would flash if it were dropped.
            if (SurfaceFrameRate.isInteracting) pause() else schedule()
        }
    }
    private val start = Runnable {
        if (closed || !visible || unavailable || SurfaceFrameRate.isInteracting ||
            region.isEmpty || view.display?.displayId != 0 || !view.isAttachedToWindow) {
            if (!closed) tint(sampledLight ?: fallbackLight)
            return@Runnable
        }
        // A missing stop layer would include the handle itself in the sample.
        if (view.viewRootImpl?.surfaceControl?.isValid != true) {
            schedule()
            return@Runnable
        }
        val sampleGeneration = generation
        val sampler = helper ?: object : RegionSamplingHelper(view,
            object : RegionSamplingHelper.SamplingCallback {
                override fun onRegionDarknessChanged(isRegionDark: Boolean) {
                    if (!closed && visible && generation == sampleGeneration) {
                        isSampled = true
                        sampledLight = isRegionDark
                        tint(isRegionDark)
                    }
                }
                override fun getSampledRegion(sampledView: View) = region
                override fun isSamplingEnabled() = visible && !closed && !unavailable
            }, main, background) {
            override fun onViewDetachedFromWindow(view: View) { stop() }
        }.also { helper = it }
        sampler.setWindowVisible(true)
        sampler.start(region)
        requestFrame(sampleGeneration, FRAME_REQUESTS)
    }
    private val attachment = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(view: View) { schedule() }
        override fun onViewDetachedFromWindow(view: View) { invalidate() }
    }
    init {
        view.addOnAttachStateChangeListener(attachment)
        SurfaceFrameRate.addInteractionListener(motionListener)
    }

    fun update(bounds: Rect, visible: Boolean, fallbackLight: Boolean) {
        val moved = region != bounds
        val shown = this.visible != visible
        // The app asked for the other color while nothing is sampled, so the last sample is old.
        if (this.fallbackLight != fallbackLight && helper == null) sampledLight = null
        this.fallbackLight = fallbackLight
        this.visible = visible
        if (moved || shown) {
            if (moved) invalidate() else pause()
            region.set(bounds)
            if (visible) schedule()
        } else if (sampledLight == null) tint(fallbackLight)
    }

    /** Samples belong to one task and display geometry, even when screen bounds are unchanged. */
    fun updateTask(task: TaskInfo) {
        val next = listOf(task.taskId, task.userId, task.displayId,
            task.configuration.windowConfiguration.rotation,
            view.display?.displayId ?: -1, view.display?.rotation ?: -1)
        if (samplingContext == next) return
        samplingContext = next
        unavailable = false
        invalidate()
        schedule()
    }

    private fun invalidate() {
        pause()
        sampledLight = null
        if (!closed) tint(fallbackLight)
    }

    private fun pause() {
        generation++
        isSampled = false
        stop()
        helper?.let {
            view.removeOnAttachStateChangeListener(it)
            view.removeOnLayoutChangeListener(it)
            it.stopAndDestroy()
        }
        helper = null
    }

    /** Samples only come with a new frame, and a still screen has none. */
    private fun requestFrame(sampleGeneration: Int, remaining: Int) {
        if (remaining == 0) return
        handler.postDelayed({
            if (!closed && visible && !isSampled && generation == sampleGeneration) {
                view.invalidate()
                requestFrame(sampleGeneration, remaining - 1)
            }
        }, FRAME_REQUEST_DELAY_MS)
    }

    fun setVisible(visible: Boolean) { update(region, visible, fallbackLight) }

    private fun schedule() {
        handler.removeCallbacks(start)
        if (visible && !closed && !unavailable && !SurfaceFrameRate.isInteracting) {
            handler.postDelayed(start, 80)
        }
    }

    private fun stop() {
        handler.removeCallbacks(start)
        helper?.setWindowVisible(false)
        helper?.stop()
    }

    override fun close() {
        if (closed) return
        closed = true
        SurfaceFrameRate.removeInteractionListener(motionListener)
        invalidate()
        view.removeOnAttachStateChangeListener(attachment)
    }

    private companion object {
        const val FRAME_REQUESTS = 3
        const val FRAME_REQUEST_DELAY_MS = 100L
    }
}
