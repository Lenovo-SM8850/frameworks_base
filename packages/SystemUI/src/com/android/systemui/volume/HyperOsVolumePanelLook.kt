/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.volume

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.media.AudioManager
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.ImageButton
import android.widget.LinearLayout
import androidx.annotation.DimenRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.core.view.doOnPreDraw
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePaddingRelative
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.app.animation.Interpolators
import com.android.app.tracing.coroutines.launchTraced
import com.android.internal.graphics.drawable.BackgroundBlurDrawable
import com.android.systemui.cos.VolumePanelLook
import com.android.systemui.res.R
import com.android.systemui.volume.dialog.sliders.ui.HyperOsVolumeSlider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * The volume panel of HyperOS 4: one column over the buttons for silent mode and do not disturb,
 * which opens into a card with a column for every stream. The card has the buttons of the other
 * panels where HyperOS has its timers.
 */
class HyperOsVolumePanelLook : VolumePanelLook {

    private var host: VolumePanelLook.PanelHost? = null

    override val overscrollEnabled: Boolean = false

    override val streams: Set<Int> =
        setOf(
            AudioManager.STREAM_MUSIC,
            AudioManager.STREAM_RING,
            AudioManager.STREAM_NOTIFICATION,
            AudioManager.STREAM_ALARM,
        )

    override val cardLayout: Int = R.layout.volume_dialog_hyperos

    override val floatingSliderLayout: Int = R.layout.volume_dialog_slider

    override val ringerColors: VolumePanelLook.RingerColors? = null

    override fun captionsIconColor(isEnabled: Boolean): Int =
        if (isEnabled) R.color.volume_panel_hyperos_accent else R.color.volume_panel_hyperos_icon

    override fun bindSettingsButton(button: ImageButton): Boolean = true

    override fun bindAppVolumeButton(button: ImageButton): Boolean = true

    override fun settingsIntent(): Intent = Intent(Settings.ACTION_SOUND_SETTINGS)

    override fun timeoutMillis(isExpanded: Boolean): Int =
        if (isExpanded) TIMEOUT_EXPANDED_MS else TIMEOUT_MS

    override fun placeWindow(window: Window, isExpanded: Boolean, isLeft: Boolean): Boolean {
        val resources = window.context.resources
        window.setGravity(
            (if (isLeft) Gravity.LEFT else Gravity.RIGHT) or Gravity.CENTER_VERTICAL
        )
        val isPortrait =
            resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE
        window.attributes =
            window.attributes.apply {
                y =
                    if (isPortrait) {
                        val rise = if (isExpanded) RISE_EXPANDED else RISE
                        -(resources.displayMetrics.heightPixels * rise).toInt()
                    } else {
                        0
                    }
            }
        return true
    }

    override fun applyShown(view: View, fraction: Float, isLeft: Boolean): Boolean {
        val scale = HIDDEN_SCALE + (1f - HIDDEN_SCALE) * fraction
        val shift = view.px(R.dimen.volume_panel_hyperos_shift) * (1f - fraction)
        view.alpha = fraction.coerceIn(0f, 1f)
        view.scaleX = scale
        view.scaleY = scale
        view.translationX = if (isLeft) -shift else shift
        return true
    }

    override fun onFloatingSliderAdded(container: View) {
        val columns = ((container.parent as? ViewGroup)?.childCount ?: 0) + 1
        val gap = container.px(R.dimen.volume_panel_hyperos_column_gap)
        val width = columnWidth(container, columns, gap)
        container.updateLayoutParams<ViewGroup.MarginLayoutParams> {
            this.width = width
            marginEnd = gap
        }
        mainColumn()?.let { main ->
            if (host?.isExpanded?.value == true) {
                main.updateLayoutParams<ViewGroup.LayoutParams> { this.width = width }
            }
        }
    }

    /** The width of a column: a bit less for more than three, and what fits for even more. */
    private fun columnWidth(view: View, columns: Int, gap: Int): Int {
        val usual =
            view.px(
                if (columns > USUAL_COLUMNS) R.dimen.volume_panel_hyperos_column_width
                else R.dimen.volume_panel_hyperos_column_width_expanded
            )
        val room =
            view.resources.displayMetrics.widthPixels -
                2 * view.px(R.dimen.volume_panel_hyperos_edge_expanded) -
                2 * view.px(R.dimen.volume_panel_hyperos_card_padding) -
                (columns - 1) * gap
        return minOf(usual, room / columns)
    }

    private fun mainColumn(): View? = host?.mainSliderContainer?.parent as? View

    @Composable
    override fun Slider(slider: VolumePanelLook.SliderHost) {
        val isExpanded by slider.isExpanded.collectAsStateWithLifecycle()
        HyperOsVolumeSlider(
            viewModel = slider.viewModel,
            hapticsViewModelFactory = slider.hapticsViewModelFactory,
            isExpanded = isExpanded,
        )
    }

    override fun CoroutineScope.bindPanel(view: View, host: VolumePanelLook.PanelHost) {
        this@HyperOsVolumePanelLook.host = host
        val card: LinearLayout = view.requireViewById(R.id.volume_dialog_hyperos_card)
        val silent: ImageButton = view.requireViewById(R.id.volume_dialog_hyperos_silent)
        val dnd: ImageButton = view.requireViewById(R.id.volume_dialog_hyperos_dnd)
        val expand: View = view.requireViewById(R.id.volume_dialog_expand)
        val main: View = view.requireViewById(R.id.volume_dialog_hyperos_main)
        host.addTouchableBounds(card)
        expand.setOnClickListener { host.toggleExpanded() }

        val context = view.context
        val audioManager = context.getSystemService(AudioManager::class.java)!!
        val notificationManager = context.getSystemService(NotificationManager::class.java)!!
        silent.setOnClickListener {
            host.resetTimeout()
            launch(Dispatchers.IO) {
                val isSilent = audioManager.ringerModeInternal == AudioManager.RINGER_MODE_SILENT
                audioManager.ringerModeInternal =
                    if (isSilent) AudioManager.RINGER_MODE_NORMAL
                    else AudioManager.RINGER_MODE_SILENT
            }
        }
        dnd.setOnClickListener {
            host.resetTimeout()
            launch(Dispatchers.IO) {
                val isOn = notificationManager.zenMode != Settings.Global.ZEN_MODE_OFF
                notificationManager.setZenMode(
                    if (isOn) Settings.Global.ZEN_MODE_OFF
                    else Settings.Global.ZEN_MODE_IMPORTANT_INTERRUPTIONS,
                    /* conditionId= */ null,
                    TAG,
                    /* fromUser= */ true,
                )
            }
        }

        val modes =
            context
                .broadcasts(
                    AudioManager.INTERNAL_RINGER_MODE_CHANGED_ACTION,
                    NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED,
                )
                .map {
                    Modes(
                        isSilent =
                            audioManager.ringerModeInternal == AudioManager.RINGER_MODE_SILENT,
                        isDnd = notificationManager.zenMode != Settings.Global.ZEN_MODE_OFF,
                    )
                }
                .distinctUntilChanged()
                .flowOn(Dispatchers.IO)

        val cardSurface = Surface(card, R.dimen.volume_panel_hyperos_card_radius, host.showBlur)
        val mainSurface = Surface(main, R.dimen.volume_panel_hyperos_column_radius, host.showBlur)
        val silentSurface =
            Surface(silent, R.dimen.volume_panel_hyperos_column_radius, host.showBlur)
        val dndSurface = Surface(dnd, R.dimen.volume_panel_hyperos_column_radius, host.showBlur)

        launchTraced("HOSVPL#expanded") {
            var isFirst = true
            host.isExpanded.collect { isExpanded ->
                view.arrange(isExpanded)
                expand.visibility = if (isExpanded) View.GONE else View.VISIBLE
                if (isExpanded && !isFirst) card.grow()
                isFirst = false
            }
        }
        launchTraced("HOSVPL#surfaces") {
            combine(host.isExpanded, host.isBlurSupported, modes) { isExpanded, blur, modes ->
                    Triple(isExpanded, blur, modes)
                }
                .collect { (isExpanded, blur, modes) ->
                    // Only what lies on the wallpaper is blurred: the card, or what it replaces.
                    if (isExpanded) cardSurface.showBackground(blur) else cardSurface.hide()
                    // The slider draws its own track on the card.
                    if (isExpanded) mainSurface.hide() else mainSurface.showBackground(blur)
                    silent.applyMode(
                        silentSurface,
                        modes.isSilent,
                        R.color.volume_panel_hyperos_silent,
                        isExpanded,
                        blur,
                    )
                    dnd.applyMode(
                        dndSurface,
                        modes.isDnd,
                        R.color.volume_panel_hyperos_dnd,
                        isExpanded,
                        blur,
                    )
                }
        }
    }

    private fun ImageButton.applyMode(
        surface: Surface,
        isOn: Boolean,
        onColor: Int,
        isExpanded: Boolean,
        blur: Boolean,
    ) {
        val radius =
            if (isExpanded) px(R.dimen.volume_panel_hyperos_button_height_expanded) / 2
            else px(R.dimen.volume_panel_hyperos_column_radius)
        surface.setRadius(radius.toFloat())
        when {
            isOn -> surface.show(context.getColor(R.color.volume_panel_hyperos_icon))
            isExpanded -> surface.show(context.getColor(R.color.volume_panel_hyperos_track))
            else -> surface.showBackground(blur)
        }
        imageTintList =
            ColorStateList.valueOf(
                context.getColor(if (isOn) onColor else R.color.volume_panel_hyperos_icon)
            )
        // The name of the button stays, and its state is read after it.
        stateDescription =
            context.getString(if (isOn) R.string.switch_bar_on else R.string.switch_bar_off)
    }

    /** Moves the parts of the panel to their places in the column or in the card. */
    private fun View.arrange(isExpanded: Boolean) {
        val edge =
            px(
                if (isExpanded) R.dimen.volume_panel_hyperos_edge_expanded
                else R.dimen.volume_panel_hyperos_edge
            )
        updatePaddingRelative(start = edge, end = edge)
        val card: LinearLayout = requireViewById(R.id.volume_dialog_hyperos_card)
        val padding = if (isExpanded) px(R.dimen.volume_panel_hyperos_card_padding) else 0
        card.setPadding(padding, padding, padding, padding)

        if (!isExpanded) {
            requireViewById<View>(R.id.volume_dialog_hyperos_main)
                .updateLayoutParams<ViewGroup.LayoutParams> {
                    width = px(R.dimen.volume_panel_hyperos_column_width)
                }
        }
        val gap =
            px(
                if (isExpanded) R.dimen.volume_panel_hyperos_column_gap
                else R.dimen.volume_panel_hyperos_button_gap
            )
        val modes: LinearLayout = requireViewById(R.id.volume_dialog_hyperos_modes)
        modes.orientation = if (isExpanded) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        modes.updateLayoutParams<ViewGroup.MarginLayoutParams> { topMargin = gap }
        for (i in 0 until modes.childCount) {
            modes.getChildAt(i).updateLayoutParams<LinearLayout.LayoutParams> {
                width = if (isExpanded) 0 else ViewGroup.LayoutParams.MATCH_PARENT
                height =
                    px(
                        if (isExpanded) R.dimen.volume_panel_hyperos_button_height_expanded
                        else R.dimen.volume_panel_hyperos_button_height
                    )
                weight = if (isExpanded) 1f else 0f
                topMargin = if (isExpanded || i == 0) 0 else gap
                marginStart = if (isExpanded && i > 0) gap else 0
            }
            val inset = px(R.dimen.volume_panel_hyperos_icon_margin) / if (isExpanded) 1 else 2
            modes.getChildAt(i).setPadding(0, inset, 0, inset)
        }
        requireViewById<View>(R.id.volume_dialog_hyperos_footer).visibility =
            if (isExpanded) View.VISIBLE else View.GONE
    }

    /** Lets the card come out of the column that it takes the place of. */
    private fun View.grow() {
        animate().cancel()
        scaleX = HIDDEN_SCALE
        scaleY = HIDDEN_SCALE
        alpha = 0f
        doOnPreDraw {
            // The dialog has the other direction on the left side.
            pivotX = if (layoutDirection == View.LAYOUT_DIRECTION_RTL) 0f else width.toFloat()
            pivotY = 0f
            animate()
                .scaleX(1f)
                .scaleY(1f)
                .alpha(1f)
                .setDuration(GROW_MS)
                .setInterpolator(Interpolators.EMPHASIZED_DECELERATE)
                .start()
        }
    }

    private data class Modes(val isSilent: Boolean, val isDnd: Boolean)

    /** The background of [view], with a blur behind it where the system has one. */
    private class Surface(private val view: View, @DimenRes radius: Int, showBlur: Boolean) {
        private val blur: BackgroundBlurDrawable? =
            if (showBlur) view.viewRootImpl?.createBackgroundBlurDrawable() else null
        private val fill = GradientDrawable()

        init {
            blur?.setBlurRadius(0)
            setRadius(view.px(radius).toFloat())
            view.background = if (blur != null) LayerDrawable(arrayOf<Drawable>(blur, fill)) else fill
        }

        fun setRadius(radius: Float) {
            blur?.setCornerRadius(radius)
            fill.cornerRadius = radius
        }

        /** The grey of the panel, which the wallpaper shines through where it is blurred. */
        fun showBackground(isBlurred: Boolean) {
            val hasBlur = isBlurred && blur != null
            blur?.setBlurRadius(
                if (hasBlur) view.px(R.dimen.volume_dialog_background_surface_blur_radius) else 0
            )
            fill.setColor(
                view.context.getColor(
                    if (hasBlur) R.color.volume_panel_hyperos_background_blur
                    else R.color.volume_panel_hyperos_background
                )
            )
        }

        fun show(color: Int) {
            blur?.setBlurRadius(0)
            fill.setColor(color)
        }

        fun hide() = show(Color.TRANSPARENT)
    }

    private companion object {
        const val TAG = "HyperOsVolumePanel"
        const val TIMEOUT_MS = 2000
        const val TIMEOUT_EXPANDED_MS = 5000
        const val USUAL_COLUMNS = 3
        const val HIDDEN_SCALE = .8f
        const val GROW_MS = 300L

        /** How far the panel is above the middle of the screen, as a part of its height. */
        const val RISE = .136f
        const val RISE_EXPANDED = .113f
    }
}

private fun View.px(@DimenRes dimen: Int): Int = resources.getDimensionPixelSize(dimen)

/** Emits once, and then for each of the broadcasts of the system with one of [actions]. */
private fun Context.broadcasts(vararg actions: String): Flow<Unit> =
    callbackFlow {
            val receiver =
                object : BroadcastReceiver() {
                    override fun onReceive(context: Context, intent: Intent) {
                        trySend(Unit)
                    }
                }
            val filter = IntentFilter().apply { actions.forEach(::addAction) }
            registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            trySend(Unit)
            awaitClose { unregisterReceiver(receiver) }
        }
        .conflate()
