/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.navigationbar.gestural

import android.annotation.ColorInt
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Choreographer
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import com.android.internal.R
import com.android.internal.graphics.ColorUtils
import com.android.internal.graphics.drawable.BackgroundBlurDrawable
import com.android.systemui.animation.LaunchableView
import com.android.systemui.animation.LaunchableViewDelegate
import com.android.systemui.navigationbar.gestural.BackAppSwitcher.App
import com.android.systemui.navigationbar.gestural.BackAppSwitcher.Companion.STYLE_CAPSULE
import com.android.systemui.navigationbar.gestural.BackAppSwitcher.Companion.STYLE_CARDS
import com.android.systemui.navigationbar.gestural.BackAppSwitcher.Companion.STYLE_FAN
import com.android.systemui.navigationbar.gestural.BackAppSwitcher.Companion.STYLE_PREVIEWS
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Full screen, but only draws the apps. All movement comes from springs, one step for a frame. */
@SuppressLint("ViewConstructor")
class BackAppSwitcherView(
    context: Context,
    apps: List<App>,
    private val style: Int,
    private val fromLeft: Boolean,
    startX: Float,
    startY: Float,
    private val canBlur: Boolean,
    private val onClosed: (BackAppSwitcherView) -> Unit,
) : FrameLayout(context), Choreographer.FrameCallback {

    private val density = resources.displayMetrics.density
    private val screen = resources.configuration.windowConfiguration.maxBounds

    /** The last app is in the middle, where the finger is. */
    private val slots = if (apps.size > 1) listOf(apps[1], apps[0]) + apps.drop(2) else apps
    private val firstSlot = if (apps.size > 1) 1 else 0

    private val surface = context.getColor(R.color.materialColorSurfaceContainer)
    private val onSurface = context.getColor(R.color.materialColorOnSurface)
    private val accent = context.getColor(R.color.materialColorPrimaryContainer)
    private val onAccent = context.getColor(R.color.materialColorOnPrimaryContainer)

    private val opened = Spring(0f, 240f, 0.8f)
    private val cancelled = Spring(0f, 300f, 0.9f)
    private val highlight = Spring(firstSlot.toFloat(), 420f, 0.7f)
    private val appeared = slots.map { Spring(0f, 260f, 0.66f) }
    private val chosen = slots.map { Spring(0f, 420f, 0.62f) }

    private val panel = RectF()
    private val rect = RectF()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var blur: BackgroundBlurDrawable? = null
    private var panelRadius = 0f
    private var panelAlpha = 0f

    private val tiles: List<LaunchableImageView> = slots.map(::createTile)
    private val labels: List<TextView> = slots.map(::createLabel)

    private var anchorY = startY
    private val cancelDistance = min(28.dp, edgeDistance(startX) * 0.6f)
    private val startDistance = edgeDistance(startX)
    private var slot = firstSlot
    private var launching = false
    private var closing = false
    private var lastFrameNanos = 0L

    val chosenApp: App
        get() = slots[slot]

    var isCancelled = false
        private set

    init {
        setWillNotDraw(false)
        clipChildren = false
        // Everything is placed by hand from the edge of the gesture
        layoutDirection = LAYOUT_DIRECTION_LTR
        tiles.forEach { addView(it) }
        labels.forEach { addView(it) }
        opened.target = 1f
    }

    fun moveTo(x: Float, y: Float) {
        if (launching || closing) return
        val cancel = edgeDistance(x) < cancelDistance
        if (cancel != isCancelled) {
            isCancelled = cancel
            cancelled.target = if (cancel) 1f else 0f
            tick()
        }
        val position = firstSlot + (y - anchorY) / STEP.dp
        // Changes a bit after the half, so that it does not jump between two apps
        if (abs(position - slot) > 0.62f) {
            val next = position.roundToInt().coerceIn(slots.indices)
            if (next != slot) {
                slot = next
                if (!isCancelled) tick()
            }
        }
    }

    /** Everything but the chosen app goes away. Returns the view that grows into the app. */
    fun launch(): View {
        launching = true
        opened.target = 0f
        return tiles[slot]
    }

    fun close() {
        launching = false
        closing = true
        opened.target = 0f
        appeared.forEach { it.target = 0f }
    }

    private fun tick() = performHapticFeedback(HapticFeedbackConstants.SEGMENT_TICK)

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (canBlur) blur = viewRootImpl?.createBackgroundBlurDrawable()
        Choreographer.getInstance().postFrameCallback(this)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        Choreographer.getInstance().removeFrameCallback(this)
    }

    override fun doFrame(frameTimeNanos: Long) {
        val seconds =
            if (lastFrameNanos == 0L) 0.008f
            else ((frameTimeNanos - lastFrameNanos) / 1e9f).coerceIn(0f, 0.034f)
        lastFrameNanos = frameTimeNanos

        opened.step(seconds)
        cancelled.step(seconds)
        highlight.target = slot.toFloat()
        highlight.step(seconds)
        slots.indices.forEach {
            // The app under the finger comes first
            if (!closing && opened.value > 0.12f * abs(it - firstSlot)) appeared[it].target = 1f
            chosen[it].target = if (it == slot && !isCancelled && !closing) 1f else 0f
            // The icon that turns into the app has to stay where it is
            if (!launching || it != slot) {
                appeared[it].step(seconds)
                chosen[it].step(seconds)
            }
        }
        if (width > 0) update()
        if (closing && opened.value < 0.02f) {
            onClosed(this)
            return
        }
        Choreographer.getInstance().postFrameCallback(this)
    }

    private fun update() {
        val open = opened.value.coerceAtLeast(0f)
        val shown = min(1f, open * 1.3f) * (1f - 0.45f * cancelled.value.coerceIn(0f, 1f))
        when (style) {
            STYLE_CARDS -> updateRows(open, shown, CARD_WIDTH.dp)
            STYLE_CAPSULE -> updateRows(open, shown, CAPSULE_WIDTH.dp)
            STYLE_FAN -> updateFan(open, shown)
            STYLE_PREVIEWS -> updatePreviews(shown)
        }
        panelAlpha = shown.coerceIn(0f, 1f)
        invalidate()
    }

    private fun updateRows(open: Float, shown: Float, panelWidth: Float) {
        val panelHeight = ROW.dp * slots.size + 2 * PADDING.dp
        val top = rowsTop(panelHeight)
        // Beside the finger, not below it
        val inset =
            (startDistance + 32.dp).coerceIn(
                24.dp,
                (width - panelWidth - 16.dp).coerceAtLeast(24.dp),
            )
        val slide = -48.dp * (1f - open) - 20.dp * cancelled.value
        val scale = 0.62f + 0.38f * open - 0.06f * cancelled.value
        // Grows from the side of the finger
        setPanel(inset + slide, top, panelWidth, panelHeight, scale, 32.dp)

        slots.indices.forEach { i ->
            val center = top + PADDING.dp + ROW.dp * (i + 0.5f)
            val appear = appeared[i].value
            val choose = chosen[i].value
            val x = inset + PADDING.dp + ROW.dp / 2 + slide - 24.dp * (1f - appear)
            place(tiles[i], x, center, 0.88f + 0.12f * choose, appear * shown, i)

            val label = labels[i]
            if (style == STYLE_CARDS) {
                val color = ColorUtils.blendARGB(onSurface, onAccent, choose.coerceIn(0f, 1f))
                label.setTextColor(color)
                placeLabel(label, x + ROW.dp / 2 + 2.dp, center, 1f, appear * shown, i)
            } else {
                val visible = choose.coerceAtLeast(0f)
                val start = inset + panelWidth + 12.dp - 24.dp * (1f - visible)
                placeLabel(label, start, center, 0.8f + 0.2f * visible, visible * shown, i)
            }
        }
    }

    private fun updateFan(open: Float, shown: Float) {
        val margin = 160.dp
        val centerY = anchorY.coerceIn(margin, (height - margin).coerceAtLeast(margin))
        val size = 2 * 186.dp
        setPanel(-size / 2, centerY - size / 2, size, size, 0.3f + 0.7f * open, size / 2, true)
        slots.indices.forEach { i ->
            val appear = appeared[i].value
            val choose = chosen[i].value
            val angle = Math.toRadians((FAN_ANGLE * (i - firstSlot)).toDouble()).toFloat()
            val radius = (126.dp + 12.dp * choose) * appear
            val x = cos(angle) * radius
            val y = centerY + sin(angle) * radius
            place(tiles[i], x, y, 0.4f + 0.45f * appear + 0.15f * choose, appear * shown, i)
            val visible = choose.coerceAtLeast(0f)
            val start = x + 40.dp - 20.dp * (1f - visible)
            placeLabel(labels[i], start, y, 0.85f + 0.15f * visible, visible * shown, i)
        }
    }

    private fun updatePreviews(shown: Float) {
        panel.set(0f, 0f, width.toFloat(), height.toFloat())
        panelRadius = 0f
        val tile = tiles[0]
        val margin = tile.height / 2f + 32.dp
        val centerY = anchorY.coerceIn(margin, (height - margin).coerceAtLeast(margin))
        val inset =
            (startDistance + 40.dp).coerceIn(24.dp, (width - tile.width - 24.dp).coerceAtLeast(24.dp))
        slots.indices.forEach { i ->
            val appear = appeared[i].value
            val offset = if (launching && i == slot) 0f else i - highlight.value
            val distance = abs(offset).coerceAtMost(1.6f)
            val x = inset + tile.width / 2f - 64.dp * (1f - appear) - 10.dp * distance
            val y = centerY + offset * tile.height * 0.52f
            place(
                tiles[i],
                x,
                y,
                (1.04f - 0.22f * distance) * (0.7f + 0.3f * appear),
                appear * shown,
                i,
            )
            tiles[i].translationZ = 12.dp * (2f - distance)
            tiles[i].imageAlpha = (255 * (1f - 0.4f * distance.coerceAtMost(1f))).roundToInt()

            val visible = chosen[i].value.coerceAtLeast(0f)
            labels[i].translationZ = 40.dp
            val start = inset + 14.dp
            val bottom = centerY + tile.height / 2f - 30.dp
            placeLabel(labels[i], start, bottom, 0.85f + 0.15f * visible, visible * shown, i)
        }
    }

    private fun rowsTop(panelHeight: Float): Float {
        val top = anchorY - PADDING.dp - ROW.dp * (firstSlot + 0.5f)
        return top.coerceIn(48.dp, (height - panelHeight - 48.dp).coerceAtLeast(48.dp))
    }

    /** [start] is the distance to the edge of the gesture. */
    private fun setPanel(
        start: Float,
        top: Float,
        width: Float,
        height: Float,
        scale: Float,
        radius: Float,
        fromCenter: Boolean = false,
    ) {
        val centerY = top + height / 2
        val scaledStart = if (fromCenter) start + width * (1f - scale) / 2 else start
        val left = if (fromLeft) scaledStart else this.width - scaledStart - width * scale
        panel.set(
            left,
            centerY - height * scale / 2,
            left + width * scale,
            centerY + height * scale / 2,
        )
        panelRadius = radius * scale
    }

    /** [x] is the distance of the center to the edge of the gesture. */
    private fun place(view: View, x: Float, y: Float, scale: Float, alpha: Float, index: Int) {
        // The animation of the app reads the place of the icon, it takes over from here
        if (launching && index == slot) {
            view.alpha = 1f
            return
        }
        view.translationX = (if (fromLeft) x else width - x) - view.width / 2f
        view.translationY = y - view.height / 2f
        view.scaleX = scale
        view.scaleY = scale
        view.alpha = alpha.coerceIn(0f, 1f)
    }

    private fun placeLabel(
        view: TextView,
        start: Float,
        y: Float,
        scale: Float,
        alpha: Float,
        index: Int,
    ) {
        view.pivotX = if (fromLeft) 0f else view.width.toFloat()
        view.pivotY = view.height / 2f
        view.translationX = if (fromLeft) start else width - start - view.width
        view.translationY = y - view.height / 2f
        view.scaleX = scale
        view.scaleY = scale
        view.alpha = alpha.coerceIn(0f, 1f)
    }

    override fun onDraw(canvas: Canvas) {
        if (panelAlpha <= 0f) return
        canvas.drawColor(alpha(Color.BLACK, 0.28f * panelAlpha))

        val color = alpha(surface, (if (blur != null) 0.62f else 0.96f) * panelAlpha)
        val blurDrawable = blur
        if (blurDrawable != null) {
            blurDrawable.setColor(color)
            blurDrawable.setBlurRadius((BLUR.dp * panelAlpha).roundToInt())
            blurDrawable.setCornerRadius(panelRadius)
            blurDrawable.alpha = (255 * panelAlpha).roundToInt()
            blurDrawable.setBounds(
                panel.left.roundToInt(),
                panel.top.roundToInt(),
                panel.right.roundToInt(),
                panel.bottom.roundToInt(),
            )
            blurDrawable.draw(canvas)
        } else {
            paint.color = color
            canvas.drawRoundRect(panel, panelRadius, panelRadius, paint)
        }

        if (style != STYLE_CARDS && style != STYLE_CAPSULE) return
        val scale = panel.height() / (ROW.dp * slots.size + 2 * PADDING.dp)
        val inset = PADDING.dp * scale
        // Flattens a bit while it moves
        val squeeze = min(0.16f, abs(highlight.velocity) * 0.012f) * ROW.dp / 2
        val center = panel.top + inset + ROW.dp * scale * (highlight.value + 0.5f)
        val half = (ROW.dp / 2 - 2.dp - squeeze) * scale
        rect.set(panel.left + inset, center - half, panel.right - inset, center + half)
        paint.color = alpha(accent, panelAlpha * (1f - cancelled.value.coerceIn(0f, 1f)))
        canvas.drawRoundRect(rect, half, half, paint)
    }

    private fun createTile(app: App): LaunchableImageView {
        val view = LaunchableImageView(context)
        val preview = app.preview
        if (style == STYLE_PREVIEWS) {
            val tileWidth = (screen.width() * 0.42f).coerceAtMost(220.dp)
            val tileHeight = (tileWidth * 1.5f).coerceAtMost(screen.height() * 0.5f)
            view.layoutParams = LayoutParams(tileWidth.roundToInt(), tileHeight.roundToInt())
            view.background = rounded(surface, 28.dp)
            view.clipToOutline = true
            if (preview != null && preview.width > 0) {
                // The top of the app at the full width
                view.scaleType = ImageView.ScaleType.MATRIX
                view.imageMatrix =
                    Matrix().apply { setScale(tileWidth / preview.width, tileWidth / preview.width) }
                view.setImageBitmap(preview)
            } else {
                view.scaleType = ImageView.ScaleType.CENTER_INSIDE
                val padding = (tileWidth / 3).roundToInt()
                view.setPadding(padding, 0, padding, 0)
                view.setImageDrawable(app.icon)
            }
        } else {
            val size = (if (style == STYLE_FAN) 60.dp else ICON.dp).roundToInt()
            view.layoutParams = LayoutParams(size, size)
            // The app grows out of this shape
            view.background = rounded(surface, size / 2f)
            view.scaleType = ImageView.ScaleType.FIT_CENTER
            view.setImageDrawable(app.icon)
        }
        view.alpha = 0f
        return view
    }

    private fun createLabel(app: App) =
        TextView(context).apply {
            text = app.label
            typeface = Typeface.create("google-sans-text-medium", Typeface.NORMAL)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTextColor(onSurface)
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER_VERTICAL
            if (style == STYLE_CARDS) {
                maxWidth = (CARD_WIDTH.dp - ROW.dp - 2 * PADDING.dp - 14.dp).roundToInt()
            } else {
                maxWidth = 150.dp.roundToInt()
                background = rounded(surface, 20.dp)
                setPadding(16.dp.roundToInt(), 9.dp.roundToInt(), 16.dp.roundToInt(), 9.dp.roundToInt())
            }
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
            alpha = 0f
        }

    private fun rounded(@ColorInt color: Int, radius: Float) =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = radius
        }

    private fun alpha(@ColorInt color: Int, alpha: Float) =
        ColorUtils.setAlphaComponent(color, (255 * alpha).roundToInt().coerceIn(0, 255))

    private fun edgeDistance(x: Float) =
        if (fromLeft) x else screen.width() - x

    private val Int.dp: Float
        get() = this * density

    private class Spring(start: Float, private val stiffness: Float, damping: Float) {
        private val friction = 2 * damping * sqrt(stiffness)
        var value = start
            private set

        var velocity = 0f
            private set

        var target = start

        fun step(seconds: Float) {
            val part = seconds / STEPS
            repeat(STEPS) {
                velocity += (stiffness * (target - value) - friction * velocity) * part
                value += velocity * part
            }
        }

        private companion object {
            const val STEPS = 4
        }
    }

    /** The launch animation hides the view and needs [LaunchableView] to do that. */
    class LaunchableImageView(context: Context) : ImageView(context), LaunchableView {
        private val delegate =
            LaunchableViewDelegate(this, superSetVisibility = { super.setVisibility(it) })

        override fun setShouldBlockVisibilityChanges(block: Boolean) =
            delegate.setShouldBlockVisibilityChanges(block)

        override fun setVisibility(visibility: Int) = delegate.setVisibility(visibility)
    }

    private companion object {
        /** Movement of the finger from one app to the next */
        const val STEP = 52
        const val ROW = 64
        const val ICON = 48
        const val PADDING = 8
        const val CARD_WIDTH = 224
        const val CAPSULE_WIDTH = 80
        const val BLUR = 28
        const val FAN_ANGLE = 48f
    }
}
