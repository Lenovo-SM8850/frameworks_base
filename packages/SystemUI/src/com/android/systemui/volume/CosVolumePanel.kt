/*
 * Copyright (C) 2026 The PenguinOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.volume

import android.animation.ValueAnimator
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Insets
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.DimenRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.util.lerp
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.CHAIN_PACKED
import androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.PARENT_ID
import androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.UNSET
import androidx.core.view.children
import androidx.core.view.doOnPreDraw
import androidx.core.view.updateLayoutParams
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.app.animation.Interpolators
import com.android.app.tracing.coroutines.launchInTraced
import com.android.app.tracing.coroutines.launchTraced
import com.android.internal.graphics.drawable.BackgroundBlurDrawable
import com.android.systemui.cos.CosFont
import com.android.systemui.cos.VolumePanelLook
import com.android.systemui.cos.rememberCosFont
import com.android.systemui.res.R
import com.android.systemui.volume.dialog.sliders.ui.COS_VOLUME_HELD_SCALE
import com.android.systemui.volume.dialog.sliders.ui.COS_VOLUME_HELD_SHIFT
import com.android.systemui.volume.dialog.sliders.ui.CosVolumeSlim
import com.android.systemui.volume.dialog.sliders.ui.VolumePanelSlider
import kotlin.math.ceil
import kotlin.math.max
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onEach

/**
 * The volume panel of ColorOS: one slider at the edge of the screen, which opens into a panel over
 * the whole blurred screen, with all sliders in the middle. A touch beside them closes it.
 */
internal class CosVolumePanel(
    private val view: ConstraintLayout,
    private val host: VolumePanelLook.PanelHost,
    private val moreButton: ImageButton,
) {
    private val resources = view.resources
    private val main = host.mainSliderContainer
    private val floating = host.floatingSlidersContainer
    private val ringer: View = view.requireViewById(R.id.volume_dialog_top_section_container)
    private val buttonRow: LinearLayout =
        view.requireViewById(R.id.volume_dialog_bottom_section_container)

    private val outside = addOutside()
    private val titleIcon = addTitleIcon()
    private val title = addTitle()

    /** What the expanded panel has on top of the sliders and the button that opens it. */
    private val expandedOnly: List<View> =
        listOf(titleIcon, title, ringer) + buttonRow.children.filter { it !== moreButton }

    private val backdrop = Surface(view)
    private val moreSurface = Surface(moreButton)
    private var backdropAnimator: ValueAnimator? = null
    /** How far the backdrop is there for the expanded panel, and how far the panel is shown. */
    private var backdropAmount = 0f
    private var shownAmount = 1f

    private var insets: Insets =
        view.rootWindowInsets?.getInsets(
            WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
        ) ?: Insets.NONE
    private var isOpen = false
    private var isClosing = false
    private var areColumnsOpen = false

    private val blurSupport: StateFlow<Boolean> =
        if (host.showBlur) host.isBlurSupported else MutableStateFlow(false)
    private val areNamesShown = MutableStateFlow(false)

    // The dialog has the other direction on the left side.
    private val isOnLeft: Boolean
        get() = view.layoutDirection == View.LAYOUT_DIRECTION_RTL

    private val isLandscape: Boolean
        get() = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    fun CoroutineScope.bind() {
        view.updateLayoutParams<ViewGroup.LayoutParams> {
            width = ViewGroup.LayoutParams.MATCH_PARENT
        }
        // Not on the panel itself, which moves and fades.
        (view.parent as? View)?.background = backdrop.drawable
        applyBackdrop()
        moreButton.background = moreSurface.drawable
        moreButton.imageTintList = ColorStateList.valueOf(MORE_ICON_COLOR)
        moreButton.setImageResource(R.drawable.ic_volume_panel_cos_more)
        moreButton.setOnClickListener { if (isOpen) close() else host.toggleExpanded() }
        host.addTouchableBounds(moreButton, outside)
        expandedOnly.forEach { it.hide() }
        coverOutside(false)
        place()
        view.addOnLayoutChangeListener { _, l, t, r, b, oldL, oldT, oldR, oldB ->
            // The screen was turned.
            if (r - l != oldR - oldL || b - t != oldB - oldT) view.post { place() }
        }

        host.isExpanded
            .onEach { isExpanded ->
                arrange(isExpanded)
                moreButton.contentDescription =
                    view.context.getString(
                        if (isExpanded) R.string.volume_panel_collapse
                        else R.string.volume_panel_expand
                    )
            }
            .launchInTraced("CVP#isExpanded", this)
        launchTraced("CVP#surfaces") {
            combine(host.isExpanded, blurSupport) { isExpanded, blur -> isExpanded to blur }
                .collect { (isExpanded, blur) -> applySurfaces(isExpanded, blur) }
        }
        bindSlim()
    }

    /** While the bar is slim or held, the button below it goes along with it. */
    private fun CoroutineScope.bindSlim() {
        val density = resources.displayMetrics.density
        val slimShift = px(R.dimen.volume_panel_cos_slider_width) * (1f - SLIM_WIDTH) * 0.5f
        val heldShift = density * COS_VOLUME_HELD_SHIFT.value
        val heldDrop = px(R.dimen.volume_panel_cos_slider_height) * (COS_VOLUME_HELD_SCALE - 1f)
        combine(CosVolumeSlim.slim, CosVolumeSlim.held) { slim, held -> slim to held }
            .onEach { (slim, held) ->
                val scale = if (slim) 0f else if (held) COS_VOLUME_HELD_SCALE else 1f
                val outward = if (isOnLeft) -1f else 1f
                moreButton
                    .animate()
                    .scaleX(scale)
                    .scaleY(scale)
                    .translationX(
                        if (slim) slimShift * outward else if (held) -heldShift * outward else 0f
                    )
                    .translationY(if (held && !slim) heldDrop else 0f)
                    .setStartDelay(0)
                    .setDuration(if (slim) 450 else 600)
                    .setInterpolator(Interpolators.EMPHASIZED_DECELERATE)
            }
            .launchInTraced("CVP#slim", this)
    }

    fun applyInsets(insets: Insets) {
        if (this.insets == insets) return
        this.insets = insets
        place()
    }

    /** The bar comes in from the edge. The expanded panel fades with what is behind it. */
    fun applyShown(fraction: Float, isLeft: Boolean) {
        if (isOpen) {
            shownAmount = fraction.coerceIn(0f, 1f)
            view.alpha = shownAmount
            view.translationX = 0f
            applyBackdrop()
        } else {
            val way = (main.width + barEdge()).toFloat()
            view.alpha = ceil(fraction)
            view.translationX = lerp(if (isLeft) -way else way, 0f, fraction)
        }
    }

    /** Called for each of the other sliders whenever there are new ones. */
    fun onColumnAdded(column: View) {
        if (!host.isExpanded.value) return
        // The sliders can be here before the change of the state is.
        arrange(isExpanded = true)
        val columnWidth = columnWidth()
        column.updateLayoutParams<ViewGroup.LayoutParams> { width = columnWidth }
        main.updateLayoutParams<ViewGroup.LayoutParams> { width = columnWidth }
        if (!areColumnsOpen) {
            areColumnsOpen = true
            view.doOnPreDraw { openColumns() }
        }
    }

    private fun arrange(isExpanded: Boolean) {
        if (isOpen == isExpanded) return
        isOpen = isExpanded
        isClosing = false
        areColumnsOpen = false
        areNamesShown.value = false
        coverOutside(isExpanded)
        place()
        if (isExpanded) {
            expandedOnly.forEach { it.appear() }
            fadeBackdrop(1f, BACKDROP_SHOW_MS)
            // It stays where it is until the other sliders are there.
            main.doOnPreDraw { if (isOpen && !areColumnsOpen) it.moveToBar() }
        } else {
            expandedOnly.forEach { it.hide() }
            fadeBackdrop(0f, 0)
            main.animate().cancel()
            main.translationX = 0f
            main.translationY = 0f
        }
        moreButton.appear()
    }

    /** Puts the parts of the panel where they are in the bar or in the expanded panel. */
    private fun place() {
        val buttonSize = px(R.dimen.volume_panel_cos_button_size)
        val buttonSpace = px(R.dimen.volume_panel_cos_title_margin)
        main.updateLayoutParams<ConstraintLayout.LayoutParams> {
            topToTop = PARENT_ID
            bottomToTop = UNSET
            bottomToBottom = PARENT_ID
            endToEnd = PARENT_ID
            marginStart = 0
            if (isOpen) {
                startToStart = UNSET
                startToEnd = floating.id
                marginEnd = 0
                width = columnWidth()
                // On its side the screen has no room to have the title and the buttons further off.
                topMargin = if (isLandscape) px(R.dimen.volume_dialog_button_size) else 0
                bottomMargin = if (isLandscape) insets.bottom + buttonSize + buttonSpace else 0
                height = px(R.dimen.volume_panel_cos_column_height)
                if (isLandscape) {
                    height = height.coerceAtMost(screenHeight() - topMargin - bottomMargin)
                }
                verticalBias = if (isLandscape) 0.5f else COLUMNS_BIAS
            } else {
                startToEnd = UNSET
                startToStart = PARENT_ID
                horizontalBias = 1f
                marginEnd = barEdge()
                width = px(R.dimen.volume_panel_cos_slider_frame_width)
                topMargin = 0
                bottomMargin = 0
                height = px(R.dimen.volume_panel_cos_slider_height)
                verticalBias = BAR_BIAS
            }
        }
        floating.updateLayoutParams<ConstraintLayout.LayoutParams> {
            topMargin = 0
            bottomMargin = 0
            startToStart = if (isOpen) PARENT_ID else UNSET
            endToStart = if (isOpen) main.id else R.id.volume_dialog_background
            horizontalChainStyle = CHAIN_PACKED
        }
        for (column in floating.children) {
            column.updateLayoutParams<ViewGroup.LayoutParams> { width = columnWidth() }
        }
        titleIcon.visibility = if (isLandscape) View.GONE else View.VISIBLE
        titleIcon.updateLayoutParams<ConstraintLayout.LayoutParams> {
            verticalBias = if (isLandscape) TITLE_BIAS_LANDSCAPE else TITLE_BIAS
        }
        ringer.updateLayoutParams<ViewGroup.MarginLayoutParams> {
            bottomMargin = px(R.dimen.volume_panel_cos_ringer_margin)
        }
        placeButtons(buttonSize)
    }

    private fun placeButtons(buttonSize: Int) {
        buttonRow.orientation = if (isOpen) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        buttonRow.updateLayoutParams<ConstraintLayout.LayoutParams> {
            val side = if (isOpen) PARENT_ID else R.id.volume_dialog_background
            startToStart = side
            endToEnd = side
            topToTop = if (isOpen) PARENT_ID else UNSET
            topToBottom = if (isOpen) UNSET else main.id
            bottomToBottom = if (isOpen) PARENT_ID else UNSET
            topMargin = if (isOpen) 0 else px(R.dimen.volume_panel_cos_more_margin)
            bottomMargin = if (isOpen && isLandscape) insets.bottom else 0
            verticalBias = if (isLandscape) 1f else BUTTONS_BIAS
        }
        for (button in buttonRow.children) {
            button.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                val size = if (isOpen) buttonSize else px(R.dimen.volume_dialog_button_size)
                width = size
                height = size
                marginStart =
                    if (isOpen && button !== moreButton) px(R.dimen.volume_panel_cos_button_gap)
                    else 0
            }
        }
        if (!isOpen) {
            moreButton.updateLayoutParams<ViewGroup.LayoutParams> {
                width = px(R.dimen.volume_panel_cos_slider_width)
                height = px(R.dimen.volume_panel_cos_more_height)
            }
        }
        moreSurface.setRadius(moreButton.layoutParams.height / 2f)
    }

    private fun screenWidth(): Int =
        view.width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels

    private fun screenHeight(): Int =
        view.height.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels

    /** How far the bar is from the edge of the screen. */
    private fun barEdge(): Int {
        val edge =
            (if (isOnLeft) insets.left else insets.right) + px(R.dimen.volume_panel_cos_slider_edge)
        return if (isLandscape) max(edge, px(R.dimen.volume_panel_cos_slider_edge_land)) else edge
    }

    /** The width of a slider with its name, or what fits when there are many of them. */
    private fun columnWidth(): Int {
        val room = screenWidth() - 2 * px(R.dimen.volume_panel_cos_column_edge)
        return minOf(px(R.dimen.volume_panel_cos_column_width), room / (floating.childCount + 1))
    }

    /** All sliders come out of the place of the bar, the one that goes the furthest first. */
    private fun openColumns() {
        if (!isOpen) return
        areNamesShown.value = true
        (floating.children + main).forEachIndexed { index, column ->
            column.animate().cancel()
            column.moveToBar()
            if (column !== main) column.alpha = 0f
            column
                .animate()
                .alpha(1f)
                .translationX(0f)
                .translationY(0f)
                .setStartDelay(index * COLUMN_DELAY_MS)
                .setDuration((COLUMN_MS - index * COLUMN_STEP_MS).coerceAtLeast(COLUMN_MIN_MS))
                .setInterpolator(Interpolators.EMPHASIZED_DECELERATE)
        }
    }

    /** The other sliders go back into the bar, and only then the panel has its small size. */
    private fun close() {
        // A second tap while it is on the way.
        if (isClosing) return
        isClosing = true
        areNamesShown.value = false
        fadeBackdrop(0f, CLOSE_MS / 2)
        for (column in floating.children + main) {
            column
                .animate()
                .alpha(if (column === main) 1f else 0f)
                .translationX(column.wayToBarX())
                .translationY(column.wayToBarY())
                .setStartDelay(0)
                .setDuration(CLOSE_MS)
                .setInterpolator(Interpolators.EMPHASIZED)
        }
        for (part in expandedOnly + moreButton) {
            part
                .animate()
                .alpha(0f)
                .scaleX(HIDDEN_SCALE)
                .scaleY(HIDDEN_SCALE)
                .setStartDelay(0)
                .setDuration(CHROME_HIDE_MS)
                .setInterpolator(Interpolators.EMPHASIZED_ACCELERATE)
        }
        view.postDelayed(
            { if (view.isAttachedToWindow && isOpen && isClosing) host.toggleExpanded() },
            CLOSE_MS,
        )
    }

    private fun View.moveToBar() {
        translationX = wayToBarX()
        translationY = wayToBarY()
    }

    private fun View.wayToBarX(): Float {
        val fromEdge = barEdge() + px(R.dimen.volume_panel_cos_slider_frame_width) / 2f
        val barCenter = if (isOnLeft) fromEdge else view.width - fromEdge
        val parentLeft = if (this === main) 0 else floating.left
        return barCenter - (parentLeft + left + width / 2f)
    }

    private fun View.wayToBarY(): Float {
        val barTop = (view.height - px(R.dimen.volume_panel_cos_slider_height)) * BAR_BIAS
        val parentTop = if (this === main) 0 else floating.top
        return barTop - (parentTop + top)
    }

    private fun View.appear() {
        animate().cancel()
        alpha = 0f
        scaleX = HIDDEN_SCALE
        scaleY = HIDDEN_SCALE
        isEnabled = true
        animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .setStartDelay(150)
            .setDuration(350)
            .setInterpolator(Interpolators.EMPHASIZED_DECELERATE)
    }

    /** Takes the touches beside the sliders, or leaves them to the app. */
    private fun coverOutside(isCovered: Boolean) {
        outside.visibility = if (isCovered) View.VISIBLE else View.INVISIBLE
        outside.scaleX = if (isCovered) 1f else 0f
        outside.scaleY = if (isCovered) 1f else 0f
    }

    /** Without a size on the screen it does not take the touches for the app behind it. */
    private fun View.hide() {
        animate().cancel()
        alpha = 0f
        scaleX = 0f
        scaleY = 0f
        isEnabled = false
    }

    private fun applySurfaces(isExpanded: Boolean, blur: Boolean) {
        backdrop.show(
            if (blur) R.color.volume_panel_cos_backdrop_blur
            else R.color.volume_panel_cos_backdrop_fallback,
            if (blur) px(R.dimen.volume_panel_cos_backdrop_blur_radius) else 0,
        )
        moreSurface.show(
            when {
                isExpanded -> R.color.volume_panel_cos_track_expanded
                blur -> R.color.volume_panel_cos_track_blur
                else -> R.color.volume_panel_cos_track_fallback
            },
            if (blur && !isExpanded) px(R.dimen.volume_panel_cos_slider_blur_radius) else 0,
        )
    }

    private fun fadeBackdrop(amount: Float, duration: Long) {
        backdropAnimator?.cancel()
        backdropAnimator =
            ValueAnimator.ofFloat(backdropAmount, amount).apply {
                this.duration = duration
                interpolator = Interpolators.STANDARD
                addUpdateListener {
                    backdropAmount = it.animatedValue as Float
                    applyBackdrop()
                }
                start()
            }
    }

    /** Only the opacity changes, as each new radius would be one more blur for the frame. */
    private fun applyBackdrop() {
        backdrop.drawable.alpha = (255 * backdropAmount * shownAmount).toInt()
    }

    /** The rest of the screen behind the expanded panel. */
    private fun addOutside(): View =
        View(view.context).also {
            it.contentDescription = view.context.getString(R.string.accessibility_desc_close)
            it.isSoundEffectsEnabled = false
            it.setOnClickListener { host.dismiss() }
            view.addView(
                it,
                0,
                ConstraintLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ),
            )
        }

    private fun addTitleIcon(): ImageView =
        ImageView(view.context).also {
            val size = px(R.dimen.volume_panel_cos_title_icon_size)
            it.id = View.generateViewId()
            it.setImageResource(R.drawable.ic_speaker_on)
            it.imageTintList = ColorStateList.valueOf(Color.WHITE)
            it.scaleType = ImageView.ScaleType.FIT_CENTER
            it.layoutDirection = View.LAYOUT_DIRECTION_LTR
            it.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            view.addView(
                it,
                ConstraintLayout.LayoutParams(size, size).apply {
                    startToStart = PARENT_ID
                    endToEnd = PARENT_ID
                    topToTop = PARENT_ID
                    bottomToBottom = PARENT_ID
                },
            )
        }

    private fun addTitle(): TextView =
        TextView(view.context).also {
            it.setText(R.string.volume_panel_oneui_title)
            it.setTextColor(Color.WHITE)
            it.setTextSize(TypedValue.COMPLEX_UNIT_SP, TITLE_SIZE_SP)
            it.typeface = CosFont.typeface(view.context, 400)
            it.maxLines = 1
            it.ellipsize = TextUtils.TruncateAt.END
            it.gravity = Gravity.CENTER
            it.isAccessibilityHeading = true
            view.addView(
                it,
                ConstraintLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    )
                    .apply {
                        startToStart = PARENT_ID
                        endToEnd = PARENT_ID
                        topToBottom = titleIcon.id
                        topMargin = px(R.dimen.volume_panel_cos_title_margin)
                    },
            )
        }

    private fun px(@DimenRes dimen: Int): Int = resources.getDimensionPixelSize(dimen)

    @Composable
    fun Slider(slider: VolumePanelLook.SliderHost) {
        val isExpanded by slider.isExpanded.collectAsStateWithLifecycle()
        val isBlurred by blurSupport.collectAsStateWithLifecycle()
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            VolumePanelSlider(
                viewModel = slider.viewModel,
                overscrollViewModel = slider.overscrollViewModel,
                hapticsViewModelFactory = slider.hapticsViewModelFactory,
                isVolumeDialogVertical = true,
                panelStyle = VolumePanelStyle.COLOR_OS,
                showLabel = isExpanded,
                isBlurred = isBlurred,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
            if (isExpanded) SliderName(slider)
        }
    }

    /** The name of the stream under its slider, which the slider itself has for TalkBack. */
    @Composable
    private fun SliderName(slider: VolumePanelLook.SliderHost) {
        val state by slider.viewModel.state.collectAsStateWithLifecycle(null)
        val isShown by areNamesShown.collectAsStateWithLifecycle()
        val alpha by
            animateFloatAsState(if (isShown) 1f else 0f, tween(NAME_MS), label = "cosVolumeName")
        val size = dimensionResource(R.dimen.volume_panel_cos_name_size)
        Text(
            text = state?.label.orEmpty(),
            color = ComposeColor.White,
            // It has to fit under the slider with any size of the font.
            fontSize = with(LocalDensity.current) { size.toSp() },
            lineHeight = with(LocalDensity.current) { (size * 1.25f).toSp() },
            fontFamily = rememberCosFont(),
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier =
                Modifier.padding(top = dimensionResource(R.dimen.volume_panel_cos_name_margin))
                    .height(dimensionResource(R.dimen.volume_panel_cos_name_height))
                    .graphicsLayer { this.alpha = alpha }
                    .clearAndSetSemantics {},
        )
    }

    /** A color, with a blur of the screen behind [view] under it where the system has one. */
    private inner class Surface(private val view: View) {
        private val blur: BackgroundBlurDrawable? =
            if (host.showBlur) view.viewRootImpl?.createBackgroundBlurDrawable() else null
        private val fill = GradientDrawable()
        val drawable: Drawable =
            if (blur != null) LayerDrawable(arrayOf<Drawable>(blur, fill)) else fill

        init {
            blur?.setBlurRadius(0)
            // The color is its own, also while Liquid Glass is on.
            blur?.setMaterial(BackgroundBlurDrawable.MATERIAL_PLAIN)
        }

        fun setRadius(radius: Float) {
            blur?.setCornerRadius(radius)
            fill.cornerRadius = radius
        }

        fun show(color: Int, blurRadius: Int) {
            blur?.setBlurRadius(blurRadius)
            // Without a blur it would cut a hole into what is behind this surface.
            blur?.alpha = if (blurRadius > 0) fill.alpha else 0
            fill.setColor(view.context.getColor(color))
        }
    }

    private companion object {
        /** Where the bar and the parts of the expanded panel are in the height of the screen. */
        const val BAR_BIAS = 0.24f
        const val COLUMNS_BIAS = 0.47f
        const val TITLE_BIAS = 0.12f
        const val TITLE_BIAS_LANDSCAPE = 0.04f
        const val BUTTONS_BIAS = 0.8f

        const val TITLE_SIZE_SP = 16f
        const val MORE_ICON_COLOR = 0xE6FFFFFF.toInt()
        const val SLIM_WIDTH = 0.16f
        const val HIDDEN_SCALE = 0.8f

        const val BACKDROP_SHOW_MS = 200L
        const val COLUMN_MS = 900L
        const val COLUMN_STEP_MS = 100L
        const val COLUMN_MIN_MS = 300L
        const val COLUMN_DELAY_MS = 33L
        const val CLOSE_MS = 600L
        const val CHROME_HIDE_MS = 200L
        const val NAME_MS = 200
    }
}
