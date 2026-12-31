/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.navigationbar.gestural

import android.annotation.ColorInt
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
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
import com.android.internal.policy.ScreenDecorationsUtils
import com.android.systemui.navigationbar.gestural.BackAppSwitcher.App
import com.android.systemui.navigationbar.gestural.BackAppSwitcher.Companion.LOADED_PREVIEWS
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
    private val loadPreview: (App, (Bitmap?) -> Unit) -> Unit,
    private val onClosed: (BackAppSwitcherView) -> Unit,
) : FrameLayout(context), Choreographer.FrameCallback {

    private val density = resources.displayMetrics.density
    private val screen = resources.configuration.windowConfiguration.maxBounds

    /** More than three apps go on to the side with more room for the finger. */
    private val isUpwards = apps.size > 3 && startY > screen.height() / 2

    /** The last app is where the finger is, with the one before it on one side. */
    private val slots =
        when {
            apps.size < 2 -> apps
            isUpwards -> apps.drop(2).reversed() + listOf(apps[0], apps[1])
            else -> listOf(apps[1], apps[0]) + apps.drop(2)
        }
    private val firstSlot =
        when {
            apps.size < 2 -> 0
            isUpwards -> apps.size - 2
            else -> 1
        }

    private val surface = context.getColor(R.color.materialColorSurfaceContainer)
    private val onSurface = context.getColor(R.color.materialColorOnSurface)
    private val accent = context.getColor(R.color.materialColorPrimaryContainer)
    private val onAccent = context.getColor(R.color.materialColorOnPrimaryContainer)

    private val opened = Spring(0f, 420f, 0.8f)
    private val cancelled = Spring(0f, 300f, 0.9f)
    private val highlight = Spring(firstSlot.toFloat(), 420f, 0.7f)
    private val appeared = slots.map { Spring(0f, 480f, 0.68f) }
    private val chosen = slots.map { Spring(0f, 520f, 0.64f) }

    private val panel = RectF()
    private val rect = RectF()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var blur: BackgroundBlurDrawable? = null
    private var backdropBlur: BackgroundBlurDrawable? = null
    private var labelBlurs: List<BackgroundBlurDrawable> = emptyList()
    private var backdropAlpha = 0f
    private var panelRadius = 0f
    private var panelAlpha = 0f

    private var tileRadius = 0f
    private val tiles: List<ImageView> = slots.map(::createTile)
    private val labels: List<TextView> = slots.map(::createLabel)
    private val hasPreview = BooleanArray(slots.size) { slots[it].preview != null }

    private var anchorY = startY
    /** Shorter than [STEP] when the finger could not get to the last app otherwise. */
    private val stepUp = fingerStep(startY, firstSlot)
    private val stepDown = fingerStep(screen.height() - startY, slots.lastIndex - firstSlot)
    private val cancelDistance = min(28.dp, edgeDistance(startX) * 0.6f)
    private val startDistance = edgeDistance(startX)
    private var slot = firstSlot
    /** Where the highlight goes: the chosen app, pulled a bit towards the finger. */
    private var follow = firstSlot.toFloat()
    private var fanCenterY = 0f
    private var launching = false
    private var closing = false
    private var lastFrameNanos = 0L
    private var isRunning = false

    // The window of the app on its way to the full screen
    private val growth = Spring(0f, 210f, 0.93f)
    private val growFrom = RectF()
    private val growTo = RectF()
    private var growFromRadius = 0f
    private var growSeconds = 0f
    private var onGrow: ((RectF, Float, Float) -> Unit)? = null
    private var onGrown: (() -> Unit)? = null
    private val screenRadius = ScreenDecorationsUtils.getWindowCornerRadius(context)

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
            run()
        }
        val moved = y - anchorY
        val position = firstSlot + moved / (if (moved < 0) stepUp else stepDown)
        // Changes a bit after the half, so that it does not jump between two apps
        if (abs(position - slot) > 0.62f) {
            val next = position.roundToInt().coerceIn(slots.indices)
            if (next != slot) {
                slot = next
                if (!isCancelled) tick()
                loadNearPreviews()
                run()
            }
        }
        // Gives a little with the finger, also past the first and the last app
        val pulled = slot + (position - slot).coerceIn(-0.6f, 0.6f) * MAGNET
        if (abs(pulled - follow) > 0.01f) {
            follow = pulled
            run()
        }
    }

    /** Everything but the chosen app and the blur behind it goes away. */
    fun launch() {
        launching = true
        follow = slot.toFloat()
        opened.target = 0f
        run()
    }

    /**
     * Grows from the chosen tile to [bounds]. [onFrame] gets the place, the corner radius and the
     * alpha of the app for each frame.
     */
    fun grow(bounds: RectF, onFrame: (RectF, Float, Float) -> Unit, onEnd: () -> Unit) {
        val tile = tiles[slot]
        val width = tile.width * tile.scaleX
        val height = tile.height * tile.scaleY
        val centerX = tile.translationX + tile.width / 2f
        val centerY = tile.translationY + tile.height / 2f
        growFrom.set(
            centerX - width / 2,
            centerY - height / 2,
            centerX + width / 2,
            centerY + height / 2,
        )
        growFromRadius = tileRadius * tile.scaleX
        growTo.set(bounds)
        growth.target = 1f
        onGrow = onFrame
        onGrown = onEnd
        run()
    }

    fun close() {
        launching = false
        closing = true
        opened.target = 0f
        appeared.forEach { it.target = 0f }
        run()
    }

    /** Nothing is left to see, the window goes at once. */
    fun finishClosing() {
        stop()
        onClosed(this)
    }

    private fun fingerStep(room: Float, steps: Int) =
        if (steps == 0) STEP.dp
        else ((room - EDGE_MARGIN.dp) / steps).coerceIn(MIN_STEP.dp, STEP.dp)

    /** With many apps, only the previews around the chosen one are in memory. */
    private fun loadNearPreviews() {
        if (style != STYLE_PREVIEWS || slots.size <= LOADED_PREVIEWS) return
        slots.indices.forEach { i ->
            val distance = abs(i - slot)
            if (distance <= NEAR_PREVIEWS && !hasPreview[i]) {
                hasPreview[i] = true
                loadPreview(slots[i]) {
                    if (hasPreview[i] && isAttachedToWindow) showPreview(tiles[i], slots[i], it)
                }
            } else if (distance > 2 * NEAR_PREVIEWS && hasPreview[i]) {
                hasPreview[i] = false
                showPreview(tiles[i], slots[i], null)
            }
        }
    }

    private fun tick() = performHapticFeedback(HapticFeedbackConstants.SEGMENT_TICK)

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val root = viewRootImpl
        if (canBlur && root != null) {
            // The same radius for all of them, the compositor then only blurs once
            backdropBlur = root.createBackgroundBlurDrawable()
            if (style != STYLE_PREVIEWS) blur = root.createBackgroundBlurDrawable()
            if (style == STYLE_CAPSULE || style == STYLE_FAN) {
                labelBlurs = labels.map { root.createBackgroundBlurDrawable() }
            }
        }
        loadNearPreviews()
        run()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        stop()
    }

    private fun run() {
        if (isRunning || !isAttachedToWindow) return
        isRunning = true
        lastFrameNanos = 0L
        Choreographer.getInstance().postFrameCallback(this)
    }

    private fun stop() {
        isRunning = false
        Choreographer.getInstance().removeFrameCallback(this)
    }

    override fun doFrame(frameTimeNanos: Long) {
        val seconds =
            if (lastFrameNanos == 0L) 0.008f
            else ((frameTimeNanos - lastFrameNanos) / 1e9f).coerceIn(0f, 0.034f)
        lastFrameNanos = frameTimeNanos

        opened.step(seconds)
        cancelled.step(seconds)
        highlight.target = follow
        highlight.step(seconds)
        slots.indices.forEach {
            // The app under the finger comes first
            val wait = (0.08f * abs(it - firstSlot)).coerceAtMost(0.6f)
            if (!closing && opened.value > wait) appeared[it].target = 1f
            chosen[it].target = if (it == slot && !isCancelled && !closing) 1f else 0f
            // The icon that turns into the app has to stay where it is
            if (!launching || it != slot) {
                appeared[it].step(seconds)
                chosen[it].step(seconds)
            }
        }
        if (width > 0) update()
        if (onGrow != null && stepGrowth(seconds)) return
        if (closing && opened.value < 0.02f) {
            finishClosing()
            return
        }
        // Nothing moves while the finger rests, so there is nothing to draw
        if (width > 0 && onGrow == null && isSettled()) {
            isRunning = false
            return
        }
        Choreographer.getInstance().postFrameCallback(this)
    }

    private fun isSettled() =
        opened.isAtRest &&
            cancelled.isAtRest &&
            highlight.isAtRest &&
            slots.indices.all {
                (launching && it == slot) || (appeared[it].isAtRest && chosen[it].isAtRest)
            }

    /** Returns true when the app is there. */
    private fun stepGrowth(seconds: Float): Boolean {
        growth.step(seconds)
        growSeconds += seconds
        val part = growth.value.coerceIn(0f, 1f)
        val done = part > 0.998f
        val progress = if (done) 1f else part
        rect.set(
            lerp(growFrom.left, growTo.left, progress),
            lerp(growFrom.top, growTo.top, progress),
            lerp(growFrom.right, growTo.right, progress),
            lerp(growFrom.bottom, growTo.bottom, progress),
        )
        // The app comes in over the tile, which grows with it below
        val appAlpha = (growSeconds / FADE_SECONDS).coerceIn(0f, 1f)
        val tile = tiles[slot]
        if (appAlpha < 1f) {
            val scale = rect.width() / tile.width
            tile.pivotX = tile.width / 2f
            tile.pivotY = 0f
            tile.scaleX = scale
            tile.scaleY = scale
            tile.translationX = rect.centerX() - tile.width / 2f
            tile.translationY = rect.top
        } else {
            tile.alpha = 0f
        }
        onGrow?.invoke(rect, lerp(growFromRadius, screenRadius, progress), appAlpha)
        if (!done) return false
        val end = onGrown
        onGrow = null
        onGrown = null
        stop()
        end?.invoke()
        return true
    }

    private fun lerp(from: Float, to: Float, part: Float) = from + (to - from) * part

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
        // Stays behind the app while it grows and goes when there is little left to see of it
        backdropAlpha =
            if (launching) {
                backdropAlpha.coerceAtMost(1f - ((growth.value - 0.55f) / 0.4f).coerceIn(0f, 1f))
            } else {
                panelAlpha
            }
        invalidate()
    }

    /** 1 for the app under the highlight, 0 one app away from it. */
    private fun nearness(index: Int) = (1f - abs(index - highlight.value)).coerceIn(0f, 1f)

    private fun updateRows(open: Float, shown: Float, panelWidth: Float) {
        val panelHeight = rowsHeight()
        val top = rowsTop(panelHeight)
        val scroll = rowsScroll(panelHeight, highlight.value)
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

        val isCapsule = style == STYLE_CAPSULE
        slots.indices.forEach { i ->
            val appear = appeared[i].value
            val choose = chosen[i].value
            val near = nearness(i)
            // The rows open up from the one under the finger
            val center =
                top + PADDING.dp + ROW.dp * (i + 0.5f) - scroll -
                    22.dp * (i - firstSlot) * (1f - appear)
            val push = (if (isCapsule) 10.dp else 4.dp) * near
            val x = inset + PADDING.dp + ROW.dp / 2 + slide + push - 28.dp * (1f - appear)
            val size = if (isCapsule) 0.8f + 0.34f * near else 0.86f + 0.14f * near
            // Rows that scroll out of the panel fade away at its edge
            val inside = min(center - top, top + panelHeight - center) - PADDING.dp
            val edge = if (!scrolls()) 1f else (inside / (ROW.dp / 2)).coerceIn(0f, 1f)
            val visibility = appear * shown * (0.7f + 0.3f * near) * edge
            place(tiles[i], x, center, size * (0.6f + 0.4f * appear), visibility, i)

            val label = labels[i]
            if (style == STYLE_CARDS) {
                val color = ColorUtils.blendARGB(onSurface, onAccent, near)
                label.setTextColor(color)
                placeLabel(label, x + ROW.dp / 2 + 2.dp, center, 1f, visibility, i)
            } else {
                val visible = choose.coerceAtLeast(0f)
                val start = inset + panelWidth + 12.dp - 24.dp * (1f - visible)
                placeLabel(label, start, center, 0.8f + 0.2f * visible, visible * shown, i)
            }
        }
    }

    private fun updateFan(open: Float, shown: Float) {
        val margin = 160.dp
        fanCenterY = anchorY.coerceIn(margin, (height - margin).coerceAtLeast(margin))
        val size = 2 * 186.dp
        setPanel(-size / 2, fanCenterY - size / 2, size, size, 0.3f + 0.7f * open, size / 2, true)
        slots.indices.forEach { i ->
            val appear = appeared[i].value
            val choose = chosen[i].value
            val near = nearness(i)
            // Opens like a hand fan, from the middle
            val steps = i - fanMiddle()
            val angle = fanAngle(steps) * appear.coerceIn(0f, 1.1f)
            // The others wait behind the edge of the screen
            val edge = ((100f - FAN_ANGLE * abs(steps)) / 20f).coerceIn(0f, 1f)
            val radius = (FAN_RADIUS.dp + 20.dp * near) * (0.35f + 0.65f * appear)
            val x = cos(angle) * radius
            val y = fanCenterY + sin(angle) * radius
            val scale = 0.5f + 0.35f * appear + 0.2f * near
            place(tiles[i], x, y, scale, appear * shown * (0.7f + 0.3f * near) * edge, i)
            val visible = choose.coerceAtLeast(0f)
            val start = x + 44.dp - 20.dp * (1f - visible)
            placeLabel(labels[i], start, y, 0.85f + 0.15f * visible, visible * shown, i)
        }
    }

    private fun fanAngle(steps: Float) = Math.toRadians((FAN_ANGLE * steps).toDouble()).toFloat()

    /** The place in the middle of the arc. Turns like a wheel when there are more than three apps. */
    private fun fanMiddle(): Float {
        val last = slots.lastIndex
        if (last < 3) return firstSlot.toFloat()
        val part = (last - 2f) / (last - 1f)
        val middle =
            if (isUpwards) 1 + highlight.value * part else 1 + (highlight.value - 1) * part
        return middle.coerceIn(1f, last - 1f)
    }

    private fun updatePreviews(shown: Float) {
        val tile = tiles[0]
        val margin = tile.height / 2f + 32.dp
        val centerY = anchorY.coerceIn(margin, (height - margin).coerceAtLeast(margin))
        val inset =
            (startDistance + 40.dp).coerceIn(24.dp, (width - tile.width - 24.dp).coerceAtLeast(24.dp))
        slots.indices.forEach { i ->
            val appear = appeared[i].value
            val offset = if (launching && i == slot) 0f else i - highlight.value
            val distance = abs(offset).coerceAtMost(1.6f)
            val x =
                inset + tile.width / 2f - 64.dp * (1f - appear) - 22.dp * distance +
                    12.dp * (1f - distance.coerceAtMost(1f))
            val y = centerY + offset * tile.height * 0.5f * (0.5f + 0.5f * appear)
            place(
                tiles[i],
                x,
                y,
                (1.06f - 0.24f * distance) * (0.7f + 0.3f * appear),
                appear * shown * (3.4f - abs(offset)).coerceIn(0f, 1f),
                i,
            )
            // A wheel of cards
            tiles[i].rotationX = (-14f * offset).coerceIn(-22f, 22f)
            // Further away is always further below
            tiles[i].translationZ =
                12.dp * (if (abs(offset) > 1.6f) 0.4f / (abs(offset) - 0.6f) else 2f - distance)
            tiles[i].imageAlpha = (255 * (1f - 0.45f * distance.coerceAtMost(1f))).roundToInt()

            val visible = chosen[i].value.coerceAtLeast(0f)
            tiles[i].foreground?.alpha = (255 * visible).roundToInt().coerceIn(0, 255)
            labels[i].translationZ = 40.dp
            val start = inset + 14.dp
            val bottom = centerY + tile.height / 2f - 30.dp
            placeLabel(labels[i], start, bottom, 0.85f + 0.15f * visible, visible * shown, i)
        }
    }

    private fun rowsTop(panelHeight: Float): Float {
        val first = ROW.dp * (firstSlot + 0.5f) - rowsScroll(panelHeight, firstSlot.toFloat())
        val top = anchorY - PADDING.dp - first
        return top.coerceIn(48.dp, (height - panelHeight - 48.dp).coerceAtLeast(48.dp))
    }

    private fun rowsHeight(): Float {
        val room = (height - 2 * 48.dp).coerceAtLeast(3 * ROW.dp)
        return min(ROW.dp * min(slots.size, MAX_ROWS) + 2 * PADDING.dp, room)
    }

    private fun scrolls() = ROW.dp * slots.size + 2 * PADDING.dp > rowsHeight() + 1f

    /** How far the rows are moved up, so that the one at [position] is in the panel. */
    private fun rowsScroll(panelHeight: Float, position: Float): Float {
        val hidden = ROW.dp * slots.size + 2 * PADDING.dp - panelHeight
        if (hidden <= 1f || slots.size < 2) return 0f
        return hidden * (position / slots.lastIndex).coerceIn(0f, 1f)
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
        if (backdropAlpha > 0f) {
            val strength = if (style == STYLE_PREVIEWS) 1f else 0.7f
            rect.set(0f, 0f, width.toFloat(), height.toFloat())
            drawGlass(
                canvas,
                backdropBlur,
                rect,
                0f,
                alpha(Color.BLACK, (if (backdropBlur != null) 0.24f else 0.4f) * backdropAlpha),
                strength * backdropAlpha,
            )
        }
        if (panelAlpha <= 0f) return
        labelBlurs.forEachIndexed { i, labelBlur ->
            val label = labels[i]
            if (label.alpha > 0f) {
                // The label scales from its edge
                val labelWidth = label.width * label.scaleX
                val labelHeight = label.height * label.scaleY
                val left = label.translationX + label.pivotX * (1f - label.scaleX)
                val top = label.translationY + label.pivotY * (1f - label.scaleY)
                rect.set(left, top, left + labelWidth, top + labelHeight)
                val color = alpha(surface, GLASS_ALPHA * label.alpha)
                drawGlass(canvas, labelBlur, rect, labelHeight / 2, color, label.alpha)
            } else {
                labelBlur.alpha = 0
            }
        }
        if (style == STYLE_PREVIEWS) return
        val glass = if (blur != null) GLASS_ALPHA else 0.96f
        drawGlass(canvas, blur, panel, panelRadius, alpha(surface, glass * panelAlpha), panelAlpha)

        val highlightAlpha = panelAlpha * (1f - cancelled.value.coerceIn(0f, 1f))
        if (style == STYLE_FAN) {
            // A disc that travels along the arc, behind the chosen icon
            val appear = appeared[slot].value.coerceIn(0f, 1f)
            val angle = fanAngle(highlight.value - fanMiddle())
            val radius = (FAN_RADIUS + 20).dp * (0.35f + 0.65f * appear)
            val x = cos(angle) * radius
            paint.color = alpha(accent, highlightAlpha * appear)
            canvas.drawCircle(
                if (fromLeft) x else width - x,
                fanCenterY + sin(angle) * radius,
                38.dp * appear,
                paint,
            )
        }
        if (style != STYLE_CARDS && style != STYLE_CAPSULE) return
        val panelHeight = rowsHeight()
        val scale = panel.height() / panelHeight
        val inset = PADDING.dp * scale
        // Stretches like a drop: the side it comes from lags behind
        val stretch = min(0.4f, abs(highlight.velocity) * 0.045f) * ROW.dp * scale
        val scroll = rowsScroll(panelHeight, highlight.value)
        val center =
            panel.top + inset + (ROW.dp * (highlight.value + 0.5f) - scroll) * scale
        val half = (ROW.dp / 2 - 2.dp) * scale
        val above = if (highlight.velocity > 0) stretch else 0f
        val below = if (highlight.velocity < 0) stretch else 0f
        val side = inset + stretch * 0.12f
        rect.set(panel.left + side, center - half - above, panel.right - side, center + half + below)
        paint.color = alpha(accent, highlightAlpha)
        canvas.drawRoundRect(rect, half, half, paint)
    }

    /** A blur of what is below the window with a color on top, or only the color without blur. */
    private fun drawGlass(
        canvas: Canvas,
        drawable: BackgroundBlurDrawable?,
        bounds: RectF,
        radius: Float,
        @ColorInt color: Int,
        strength: Float,
    ) {
        if (drawable == null) {
            paint.color = color
            canvas.drawRoundRect(bounds, radius, radius, paint)
            return
        }
        drawable.setColor(color)
        drawable.setBlurRadius(BLUR.dp.roundToInt())
        drawable.setCornerRadius(radius)
        drawable.alpha = (255 * strength).roundToInt().coerceIn(0, 255)
        drawable.setBounds(
            bounds.left.roundToInt(),
            bounds.top.roundToInt(),
            bounds.right.roundToInt(),
            bounds.bottom.roundToInt(),
        )
        drawable.draw(canvas)
    }

    private fun createTile(app: App): ImageView {
        val view = ImageView(context)
        if (style == STYLE_PREVIEWS) {
            val tileWidth = (screen.width() * 0.42f).coerceAtMost(220.dp)
            val tileHeight = (tileWidth * 1.5f).coerceAtMost(screen.height() * 0.5f)
            view.layoutParams = LayoutParams(tileWidth.roundToInt(), tileHeight.roundToInt())
            tileRadius = 28.dp
            view.background = rounded(surface, tileRadius)
            view.clipToOutline = true
            view.cameraDistance = 6000 * density
            view.foreground =
                rounded(Color.TRANSPARENT, tileRadius).apply {
                    setStroke(3.dp.roundToInt(), accent)
                    alpha = 0
                }
            showPreview(view, app, app.preview)
        } else {
            val size = (if (style == STYLE_FAN) 60.dp else ICON.dp).roundToInt()
            view.layoutParams = LayoutParams(size, size)
            // The app grows out of this shape
            tileRadius = size / 2f
            view.scaleType = ImageView.ScaleType.FIT_CENTER
            view.setImageDrawable(app.icon)
        }
        view.alpha = 0f
        return view
    }

    /** The top of the app at the full width, or its icon without a preview. */
    private fun showPreview(view: ImageView, app: App, preview: Bitmap?) {
        val tileWidth = view.layoutParams.width.toFloat()
        if (preview != null && preview.width > 0) {
            view.setPadding(0, 0, 0, 0)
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
                // The others get their glass in onDraw, this one lies on a preview
                if (style == STYLE_PREVIEWS || !canBlur) background = rounded(surface, 20.dp)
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

        val isAtRest: Boolean
            get() = abs(target - value) < 0.0015f && abs(velocity) < 0.02f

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

    private companion object {
        /** Movement of the finger from one app to the next */
        const val STEP = 52
        const val MIN_STEP = 10
        /** The finger does not have to go closer to the top or the bottom */
        const val EDGE_MARGIN = 72
        const val MAX_ROWS = 8
        const val NEAR_PREVIEWS = 4
        const val ROW = 64
        const val ICON = 48
        const val PADDING = 8
        const val CARD_WIDTH = 224
        const val CAPSULE_WIDTH = 80
        const val BLUR = 24
        const val GLASS_ALPHA = 0.58f
        const val FADE_SECONDS = 0.09f
        const val FAN_ANGLE = 48f
        const val FAN_RADIUS = 118
        const val MAGNET = 0.22f
    }
}
