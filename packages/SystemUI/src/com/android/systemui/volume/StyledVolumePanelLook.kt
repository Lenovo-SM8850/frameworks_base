/*
 * Copyright (C) 2026 The PenguinOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.volume

import android.animation.LayoutTransition
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.media.AudioManager
import android.os.UserHandle
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.view.updateLayoutParams
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.app.animation.Interpolators
import com.android.app.tracing.coroutines.launchInTraced
import com.android.app.tracing.coroutines.launchTraced
import com.android.internal.graphics.drawable.BackgroundBlurDrawable
import com.android.systemui.charging.styles.OneUiFont
import com.android.systemui.cos.CosFont
import com.android.systemui.cos.VolumePanelLook
import com.android.systemui.cos.VolumePanelLooks
import com.android.systemui.res.R
import com.android.systemui.volume.dialog.sliders.ui.COS_VOLUME_HELD_SCALE
import com.android.systemui.volume.dialog.sliders.ui.COS_VOLUME_HELD_SHIFT
import com.android.systemui.volume.dialog.sliders.ui.CosVolumeSlim
import com.android.systemui.volume.dialog.sliders.ui.VolumePanelSlider
import javax.inject.Inject
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.onEach
import lineageos.providers.LineageSettings

class StyledVolumePanelLooks @Inject constructor() : VolumePanelLooks {
    override fun current(context: Context): VolumePanelLook? =
        VolumePanelStyle.current(context)
            .takeIf { it != VolumePanelStyle.DEFAULT && !it.isCompose && !it.isPlasma }
            ?.let {
                if (it == VolumePanelStyle.HYPER_OS) HyperOsVolumePanelLook()
                else StyledVolumePanelLook(it)
            }
}

class StyledVolumePanelLook(private val style: VolumePanelStyle) : VolumePanelLook {

    private val isMyUi = style == VolumePanelStyle.MYUI
    private val isCos = style == VolumePanelStyle.COLOR_OS
    private val isColumn = style == VolumePanelStyle.EXPANDABLE || isCos

    /** The name of the stream in the title of the One UI card. */
    private val oneUiTitle = MutableStateFlow<String?>(null)

    override val overscrollEnabled: Boolean = !style.isCard && !isCos

    override val streams: Set<Int> =
        setOf(
            AudioManager.STREAM_MUSIC,
            AudioManager.STREAM_RING,
            AudioManager.STREAM_NOTIFICATION,
            AudioManager.STREAM_ALARM,
            AudioManager.STREAM_VOICE_CALL,
        )

    override val cardLayout: Int? =
        when (style) {
            VolumePanelStyle.ONE_UI -> R.layout.volume_dialog_oneui
            VolumePanelStyle.MYUI -> R.layout.volume_dialog_myui
            else -> null
        }

    override fun timeoutMillis(isExpanded: Boolean): Int? =
        if (isCos && isExpanded) COS_EXPANDED_TIMEOUT_MS else null

    override val floatingSliderLayout: Int = R.layout.volume_dialog_slider

    override val ringerColors: VolumePanelLook.RingerColors? =
        if (isColumn) {
            VolumePanelLook.RingerColors(
                icon = R.color.volume_panel_expandable_icon_on_inactive,
                background = R.color.volume_panel_expandable_button_background,
                selectedIcon = R.color.volume_panel_expandable_icon_on_active,
                selectedBackground = R.color.volume_panel_expandable_track_active,
                hideCard = true,
            )
        } else {
            null
        }

    override fun bindCaptionsButton(button: ImageView) {
        button.setBackgroundResource(
            when (style) {
                VolumePanelStyle.ONE_UI -> R.drawable.volume_panel_oneui_captions_background
                VolumePanelStyle.MYUI -> R.drawable.volume_panel_myui_captions_background
                else -> R.drawable.volume_panel_expandable_captions_background
            }
        )
    }

    override fun captionsIconColor(isEnabled: Boolean): Int =
        when {
            style == VolumePanelStyle.ONE_UI -> R.color.volume_panel_oneui_icon
            isMyUi -> R.color.volume_panel_myui_icon
            isEnabled -> R.color.volume_panel_expandable_icon_on_active
            else -> R.color.volume_panel_expandable_icon_on_inactive
        }

    override fun bindSettingsButton(button: ImageButton): Boolean {
        if (isColumn) {
            button.setBackgroundResource(R.drawable.volume_panel_expandable_button_background)
            button.imageTintList =
                ColorStateList.valueOf(
                    button.context.getColor(R.color.volume_panel_expandable_icon_on_inactive)
                )
        }
        if (isMyUi) {
            button.setImageResource(R.drawable.ic_settings_24dp)
            return true
        }
        return false
    }

    override fun bindAppVolumeButton(button: ImageButton): Boolean {
        if (isColumn) {
            button.setBackgroundResource(R.drawable.volume_panel_expandable_button_background)
            button.imageTintList =
                ColorStateList.valueOf(
                    button.context.getColor(R.color.volume_panel_expandable_icon_on_inactive)
                )
        }
        // The card looks tint it in their layouts, like their settings button.
        return true
    }

    override fun settingsIntent(): Intent? =
        if (cardLayout != null || isCos) Intent(Settings.ACTION_SOUND_SETTINGS) else null

    override fun onFloatingSliderAdded(container: View) {
        if (isCos) {
            container.updateLayoutParams<ViewGroup.LayoutParams> {
                width =
                    container.context.resources.getDimensionPixelSize(
                        R.dimen.volume_panel_cos_slider_frame_width
                    )
            }
        }
        if (style == VolumePanelStyle.ONE_UI) {
            container.updateLayoutParams<ViewGroup.LayoutParams> {
                width =
                    container.context.resources.getDimensionPixelSize(
                        R.dimen.volume_panel_oneui_slider_width
                    )
            }
        }
        if (isMyUi) {
            container.updateLayoutParams<ViewGroup.LayoutParams> {
                width =
                    container.context.resources.getDimensionPixelSize(
                        R.dimen.volume_panel_myui_slider_width
                    )
            }
        }
    }

    @Composable
    override fun Slider(slider: VolumePanelLook.SliderHost) {
        val isExpanded by slider.isExpanded.collectAsStateWithLifecycle()
        VolumePanelSlider(
            viewModel = slider.viewModel,
            overscrollViewModel = slider.overscrollViewModel,
            hapticsViewModelFactory = slider.hapticsViewModelFactory,
            isVolumeDialogVertical = true,
            panelStyle = style,
            showLabel = isExpanded,
            onLabel = { oneUiTitle.value = it },
        )
    }

    override fun CoroutineScope.bindPanel(view: View, host: VolumePanelLook.PanelHost) {
        if (cardLayout != null) {
            bindCard(view, host)
        } else {
            bindColumn(view, host)
        }
        bindExpandButton(view, host)
    }

    private fun CoroutineScope.bindCard(view: View, host: VolumePanelLook.PanelHost) {
        host.addTouchableBounds(view)
        val cardView: View = if (isMyUi) view.requireViewById(R.id.volume_dialog_myui_card) else view
        val card: Drawable? =
            cardView.background?.let { if (host.showBlur) cardView.frostedCard(it, host) else it }
        if (host.showBlur && card != null) {
            launchTraced("SVPL#cardBlur") {
                host.isBlurSupported.collect { supported ->
                    cardView.applyCardBlurSupport(card, supported)
                }
            }
        }
        if (isMyUi) {
            cardView.background = card
            launchTraced("SVPL#cardCorners") {
                host.isExpanded.collect { isExpanded ->
                    card?.setCornerRadius(
                        cardView.context.resources
                            .getDimensionPixelSize(
                                if (isExpanded) {
                                    R.dimen.volume_panel_myui_background_corner_radius
                                } else {
                                    R.dimen.volume_panel_myui_collapsed_corner_radius
                                }
                            )
                            .toFloat()
                    )
                }
            }
        } else {
            view.findViewById<TextView>(R.id.volume_dialog_oneui_title)?.let { title ->
                if (OneUiFont.isUsed(view.context)) {
                    title.typeface = OneUiFont.typeface(view.context, 600)
                }
                launchTraced("SVPL#title") { oneUiTitle.filterNotNull().collect { title.text = it } }
            }
            launchTraced("SVPL#cardVisibility") {
                host.isExpanded.collect { isExpanded ->
                    cardView.background = if (isExpanded) card else null
                }
            }
        }
    }

    private fun bindColumn(view: View, host: VolumePanelLook.PanelHost) {
        view.requireViewById<View>(R.id.volume_dialog_background).visibility = View.INVISIBLE
        host.mainSliderContainer.updateLayoutParams<ConstraintLayout.LayoutParams> {
            height =
                view.context.resources.getDimensionPixelSize(
                    if (isCos) {
                        R.dimen.volume_panel_cos_slider_height
                    } else {
                        R.dimen.volume_panel_expandable_slider_height
                    }
                )
            if (isCos) verticalBias = COS_SLIDER_VERTICAL_BIAS
        }
        val floating = host.floatingSlidersContainer
        (floating as? LinearLayout)?.showDividers = LinearLayout.SHOW_DIVIDER_NONE
        (floating.layoutParams as? ViewGroup.MarginLayoutParams)?.let {
            it.topMargin = 0
            it.bottomMargin = 0
            floating.layoutParams = it
        }
        floating.layoutTransition = expandTransition(view)
    }

    private fun CoroutineScope.bindExpandButton(view: View, host: VolumePanelLook.PanelHost) {
        val button =
            view.findViewById<ImageButton>(R.id.volume_dialog_expand)
                ?: addExpandButton(view)
                ?: return
        button.visibility = View.VISIBLE
        if (isCos) {
            button.setBackgroundResource(R.drawable.volume_panel_cos_more_background)
            button.imageTintList = ColorStateList.valueOf(0xE6FFFFFF.toInt())
            button.updateLayoutParams<ViewGroup.LayoutParams> {
                width = view.resources.getDimensionPixelSize(R.dimen.volume_panel_cos_slider_width)
                height = view.resources.getDimensionPixelSize(R.dimen.volume_panel_cos_more_height)
            }
        } else if (style == VolumePanelStyle.EXPANDABLE) {
            button.setBackgroundResource(R.drawable.volume_panel_expandable_button_background)
            button.imageTintList =
                ColorStateList.valueOf(
                    view.context.getColor(R.color.volume_panel_expandable_icon_on_inactive)
                )
            if (isPanelOnLeft(view)) {
                button.rotation = 180f
            }
        }
        host.addTouchableBounds(button)
        if (isCos) {
            val shift =
                view.resources.getDimension(R.dimen.volume_panel_cos_slider_width) *
                    (1f - COS_SLIM_WIDTH) * 0.5f * (if (isPanelOnLeft(view)) -1f else 1f)
            // While the bar is held, the button below it goes along with it.
            val heldShift =
                view.resources.displayMetrics.density *
                    COS_VOLUME_HELD_SHIFT.value *
                    (if (isPanelOnLeft(view)) 1f else -1f)
            val heldDrop =
                view.resources.getDimension(R.dimen.volume_panel_cos_slider_height) *
                    (COS_VOLUME_HELD_SCALE - 1f)
            combine(CosVolumeSlim.slim, CosVolumeSlim.held) { slim, held -> slim to held }
                .onEach { (slim, held) ->
                    val scale = if (slim) 0f else if (held) COS_VOLUME_HELD_SCALE else 1f
                    button.animate()
                        .scaleX(scale)
                        .scaleY(scale)
                        .translationX(if (slim) shift else if (held) heldShift else 0f)
                        .translationY(if (held && !slim) heldDrop else 0f)
                        .setDuration(if (slim) 450 else 600)
                        .setInterpolator(Interpolators.EMPHASIZED_DECELERATE)
                }
                .launchInTraced("SVPL#cosSlim", this)
        }

        val title = if (isCos) addCosTitle(view) else null
        val toggle = View.OnClickListener {
            if (isCos && host.isExpanded.value) {
                view.collapseCosPanel(host, title)
            } else {
                host.toggleExpanded()
            }
        }
        button.setOnClickListener(toggle)

        val collapsedButton: ImageButton? =
            view.findViewById<ImageButton>(R.id.volume_dialog_expand_collapsed)?.also {
                it.setOnClickListener(toggle)
                host.addTouchableBounds(it)
            }

        if (isMyUi) {
            button.visibility = View.GONE
            view.findViewById<View>(R.id.volume_dialog_myui_done)?.setOnClickListener(toggle)
        }

        host.isExpanded
            .onEach { isExpanded ->
                if (isMyUi) {
                    view.applyMyUiChrome(isExpanded)
                    collapsedButton?.visibility = if (isExpanded) View.GONE else View.VISIBLE
                    return@onEach
                }
                if (isCos) {
                    view.applyCosChrome(isExpanded, title)
                }
                if (style == VolumePanelStyle.ONE_UI) {
                    view.applyOneUiChrome(isExpanded)
                    collapsedButton?.visibility = if (isExpanded) View.GONE else View.VISIBLE
                }
                button.setImageResource(
                    when {
                        style == VolumePanelStyle.ONE_UI -> R.drawable.ic_expand_less_rounded
                        isCos -> R.drawable.ic_volume_panel_cos_more
                        isExpanded -> R.drawable.ic_chevron_right
                        else -> R.drawable.ic_chevron_left
                    }
                )
                button.contentDescription =
                    view.context.getString(
                        if (isExpanded) {
                            R.string.volume_panel_collapse
                        } else {
                            R.string.volume_panel_expand
                        }
                    )
            }
            .launchInTraced("SVPL#isExpanded", this)
    }

    private fun addExpandButton(view: View): ImageButton? {
        val bottomSection =
            view.findViewById<ViewGroup>(R.id.volume_dialog_bottom_section_container)
                ?: return null
        val button =
            LayoutInflater.from(view.context)
                .inflate(R.layout.volume_dialog_expand_button, bottomSection, false) as ImageButton
        bottomSection.addView(button, 0)
        return button
    }

    /** The name of the expanded panel, over the sliders beside the sound mode button. */
    private fun addCosTitle(view: View): TextView? {
        val root = view as? ConstraintLayout ?: return null
        val title =
            TextView(view.context).apply {
                id = View.generateViewId()
                setText(R.string.volume_panel_oneui_title)
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, COS_TITLE_SIZE_SP)
                // There can be anything behind it.
                setShadowLayer(resources.displayMetrics.density * 4f, 0f, 0f, 0x66000000)
                typeface = CosFont.typeface(context, 400)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                gravity = Gravity.CENTER
                visibility = View.GONE
            }
        val params =
            ConstraintLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                startToStart = R.id.volume_dialog_floating_sliders_container
                endToEnd = R.id.volume_dialog_floating_sliders_container
                bottomToTop = R.id.volume_dialog_main_slider_container
                bottomMargin = (view.resources.displayMetrics.density * 20f).roundToInt()
            }
        root.addView(title, params)
        return title
    }

    /** The other sliders go back into the bar, and only then the panel has its small size. */
    private fun View.collapseCosPanel(host: VolumePanelLook.PanelHost, title: View?) {
        val floating = host.floatingSlidersContainer
        // A second tap while it is on the way.
        if (floating.getTag(R.id.volume_dialog_expand) == true) return
        floating.setTag(R.id.volume_dialog_expand, true)
        val isOnLeft = isPanelOnLeft(this)
        for (index in 0 until floating.childCount) {
            val slider = floating.getChildAt(index)
            val way = if (isOnLeft) -slider.left else floating.width - slider.right
            slider.animate()
                .alpha(0f)
                .translationX(way + slider.width * (if (isOnLeft) -1f else 1f))
                .setDuration(COS_COLLAPSE_MS)
                .setInterpolator(Interpolators.EMPHASIZED)
        }
        val chrome =
            listOf<View?>(
                title,
                findViewById<View>(R.id.volume_dialog_top_section_container),
                findViewById<View>(R.id.odi_captions_icon),
                findViewById<View>(R.id.app_volume_icon),
                findViewById<View>(R.id.volume_dialog_settings),
            )
        for (part in chrome) {
            part?.animate()
                ?.alpha(0f)
                ?.scaleX(COS_HIDDEN_SCALE)
                ?.scaleY(COS_HIDDEN_SCALE)
                ?.setStartDelay(0)
                ?.setDuration(COS_CHROME_HIDE_MS)
                ?.setInterpolator(Interpolators.EMPHASIZED_ACCELERATE)
        }
        floating.postDelayed(
            {
                floating.setTag(R.id.volume_dialog_expand, null)
                if (floating.isAttachedToWindow && host.isExpanded.value) host.toggleExpanded()
            },
            COS_COLLAPSE_MS,
        )
    }

    /** Shows what only the expanded panel has, which a collapse has faded out. */
    private fun View.appearCos() {
        animate().cancel()
        alpha = 0f
        scaleX = COS_HIDDEN_SCALE
        scaleY = COS_HIDDEN_SCALE
        animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .setStartDelay(150)
            .setDuration(350)
            .setInterpolator(Interpolators.EMPHASIZED_DECELERATE)
    }

    private fun View.applyCosChrome(isExpanded: Boolean, title: View?) {
        val expandedOnly =
            listOf<View?>(title, findViewById<View>(R.id.volume_dialog_top_section_container))
        for (part in expandedOnly) {
            part?.visibility = if (isExpanded) View.VISIBLE else View.GONE
            if (isExpanded) part?.appearCos()
        }
        // The buttons of the expanded panel, which the collapsed bar leaves out.
        val buttons =
            intArrayOf(R.id.odi_captions_icon, R.id.app_volume_icon, R.id.volume_dialog_settings)
        for (id in buttons) {
            findViewById<View>(id)?.apply {
                isEnabled = isExpanded
                if (isExpanded) {
                    appearCos()
                } else {
                    animate().cancel()
                    alpha = 0f
                }
            }
        }
    }

    private fun View.applyOneUiChrome(isExpanded: Boolean) {
        findViewById<View>(R.id.volume_dialog_oneui_header)?.visibility =
            if (isExpanded) View.VISIBLE else View.GONE
        minimumWidth =
            if (isExpanded) {
                context.resources.getDimensionPixelSize(R.dimen.volume_panel_oneui_min_width)
            } else {
                0
            }
    }

    private fun View.applyMyUiChrome(isExpanded: Boolean) {
        val expandedOnly = if (isExpanded) View.VISIBLE else View.GONE
        findViewById<View>(R.id.volume_dialog_myui_title)?.visibility = expandedOnly
        findViewById<View>(R.id.volume_dialog_myui_footer)?.visibility = expandedOnly
        findViewById<View>(R.id.volume_dialog_myui_sound_icon)?.visibility =
            if (isExpanded) View.GONE else View.VISIBLE
        findViewById<View>(R.id.odi_captions_icon)?.apply {
            alpha = if (isExpanded) 0f else 1f
            isEnabled = !isExpanded
        }
        findViewById<ConstraintLayout>(R.id.volume_dialog_myui_card)?.minWidth =
            if (isExpanded) {
                context.resources.getDimensionPixelSize(R.dimen.volume_panel_myui_expanded_width)
            } else {
                0
            }
        findViewById<View>(R.id.volume_dialog_main_slider_container)
            ?.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                marginStart =
                    if (isExpanded) {
                        context.resources.getDimensionPixelSize(
                            R.dimen.volume_panel_myui_slider_spacing
                        )
                    } else {
                        0
                    }
            }
    }

    private fun View.frostedCard(card: Drawable, host: VolumePanelLook.PanelHost): Drawable {
        if (card is LayerDrawable) {
            return card
        }
        val blurDrawable = viewRootImpl.createBackgroundBlurDrawable()
        blurDrawable.setCornerRadius(
            context.resources
                .getDimensionPixelSize(
                    if (isMyUi) {
                        R.dimen.volume_panel_myui_background_corner_radius
                    } else {
                        R.dimen.volume_panel_oneui_background_corner_radius
                    }
                )
                .toFloat()
        )
        blurDrawable.setBlurRadius(0)
        return LayerDrawable(arrayOf<Drawable>(blurDrawable, card.mutate())).also {
            applyCardBlurSupport(it, host.isBlurSupported.value)
        }
    }

    /**
     * in.
     */
    private fun expandTransition(view: View): LayoutTransition {
        val shift = view.resources.displayMetrics.density * 32f * (if (isPanelOnLeft(view)) -1 else 1)
        return LayoutTransition().apply {
            setAnimator(
                LayoutTransition.APPEARING,
                ObjectAnimator.ofPropertyValuesHolder(
                    null as Any?,
                    PropertyValuesHolder.ofFloat(View.ALPHA, 0f, 1f),
                    PropertyValuesHolder.ofFloat(View.TRANSLATION_X, shift, 0f),
                    PropertyValuesHolder.ofFloat(View.SCALE_Y, 0.85f, 1f),
                ),
            )
            setInterpolator(LayoutTransition.APPEARING, Interpolators.EMPHASIZED_DECELERATE)
            setDuration(LayoutTransition.APPEARING, 300)
            setStartDelay(LayoutTransition.APPEARING, 0)
            disableTransitionType(LayoutTransition.DISAPPEARING)
            disableTransitionType(LayoutTransition.CHANGE_APPEARING)
            disableTransitionType(LayoutTransition.CHANGE_DISAPPEARING)
        }
    }

    private fun Drawable.setCornerRadius(radius: Float) {
        when (this) {
            is LayerDrawable ->
                (0 until numberOfLayers).forEach { getDrawable(it).setCornerRadius(radius) }
            is BackgroundBlurDrawable -> setCornerRadius(radius)
            is GradientDrawable -> cornerRadius = radius
        }
    }

    private fun View.applyCardBlurSupport(card: Drawable, supported: Boolean) {
        val layers = card as? LayerDrawable ?: return
        (layers.getDrawable(0) as BackgroundBlurDrawable).setBlurRadius(
            if (supported) {
                context.resources.getDimensionPixelSize(
                    R.dimen.volume_dialog_background_surface_blur_radius
                )
            } else {
                0
            }
        )
        (layers.getDrawable(1) as GradientDrawable).setColor(
            context.getColor(
                when {
                    isMyUi && supported -> R.color.volume_panel_myui_background_blur
                    isMyUi -> R.color.volume_panel_myui_background_fallback
                    supported -> R.color.volume_panel_oneui_background_blur
                    else -> R.color.volume_panel_oneui_background_fallback
                }
            )
        )
    }

    private fun isPanelOnLeft(view: View): Boolean =
        LineageSettings.Secure.getIntForUser(
            view.context.contentResolver,
            LineageSettings.Secure.VOLUME_PANEL_ON_LEFT,
            0,
            UserHandle.USER_CURRENT,
        ) == 1
}

private const val COS_SLIDER_VERTICAL_BIAS = 0.25f
private const val COS_SLIM_WIDTH = 0.16f
private const val COS_EXPANDED_TIMEOUT_MS = 5000
private const val COS_COLLAPSE_MS = 600L
private const val COS_CHROME_HIDE_MS = 200L
private const val COS_HIDDEN_SCALE = 0.8f
private const val COS_TITLE_SIZE_SP = 16f
