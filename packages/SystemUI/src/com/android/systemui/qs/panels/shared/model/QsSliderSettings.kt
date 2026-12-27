// SPDX-License-Identifier: Apache-2.0

package com.android.systemui.qs.panels.shared.model

/** Which sliders the panel has, by [android.provider.Settings.System.QS_SHOW_VOLUME_SLIDER]. */
enum class QsSliderMode(val settingValue: Int) {
    BRIGHTNESS(0),
    BESIDE(1),
    VOLUME(2),
    BELOW(3);

    companion object {
        fun fromSetting(value: Int): QsSliderMode =
            entries.firstOrNull { it.settingValue == value } ?: BRIGHTNESS
    }
}

/** The values of [android.provider.Settings.System.QS_BRIGHTNESS_SLIDER_SHAPE], in order. */
enum class QsSliderShape {
    STYLE,
    CIRCLE,
    ROUNDED_SQUARE,
    SQUARE,
}

/** The slider settings that a panel style has values of its own for, and gets when it is picked. */
data class QsSliderDefaults(
    val visibility: BrightnessSliderVisibility = BrightnessSliderVisibility.QS_ONLY,
    val mode: QsSliderMode = QsSliderMode.BRIGHTNESS,
    val shape: QsSliderShape = QsSliderShape.STYLE,
    val position: BrightnessSliderPosition = BrightnessSliderPosition.TOP,
)

/** The defaults of [style], null for the AOSP panel. They are what the layout of the style has. */
fun qsSliderDefaults(style: ModularQsStyle?): QsSliderDefaults =
    when (style) {
        null -> QsSliderDefaults()
        ModularQsStyle.NOTHING_OS,
        ModularQsStyle.COLOR_OS,
        ModularQsStyle.HARMONY -> QsSliderDefaults(mode = QsSliderMode.BESIDE)
        ModularQsStyle.MY_UI ->
            QsSliderDefaults(
                visibility = BrightnessSliderVisibility.QS_AND_QQS,
                mode = QsSliderMode.BESIDE,
            )
        ModularQsStyle.ONE_UI ->
            QsSliderDefaults(
                visibility = BrightnessSliderVisibility.QS_AND_QQS,
                mode = QsSliderMode.BELOW,
                position = BrightnessSliderPosition.BOTTOM,
            )
    }

/**
 * The slider settings for the current user.
 *
 * @property autoSwitch whether the brightness slider can switch automatic brightness
 * @property ringer whether there is a control for the ringer mode
 * @property hasBrightness whether the display with the shade has a brightness to set
 */
data class QsSliderSettings(
    val visibility: BrightnessSliderVisibility = BrightnessSliderVisibility.QS_ONLY,
    val mode: QsSliderMode = QsSliderMode.BRIGHTNESS,
    val shape: QsSliderShape = QsSliderShape.STYLE,
    val position: BrightnessSliderPosition = BrightnessSliderPosition.TOP,
    val haptics: Boolean = true,
    val autoSwitch: Boolean = true,
    val ringer: Boolean = true,
    val hasBrightness: Boolean = true,
) {
    /** Where the open panel of [style], or its [collapsed] one, has which sliders. */
    fun placement(style: ModularQsStyle, collapsed: Boolean): QsSliderPlacement {
        val defaults = qsSliderDefaults(style)
        val shown =
            if (collapsed) visibility == BrightnessSliderVisibility.QS_AND_QQS
            else visibility != BrightnessSliderVisibility.HIDDEN
        // Below the brightness slider, the collapsed panel of One UI has no room for another one.
        val onlyBrightness =
            mode == QsSliderMode.BRIGHTNESS ||
                (collapsed && style == ModularQsStyle.ONE_UI && mode == QsSliderMode.BELOW)
        return QsSliderPlacement(
            brightness = shown && hasBrightness && mode != QsSliderMode.VOLUME,
            volume = shown && !onlyBrightness,
            beside = mode == QsSliderMode.BESIDE,
            position = position,
            isStyleDefault = position == defaults.position && mode == defaults.mode,
            inGrid =
                position == defaults.position &&
                    (mode == defaults.mode ||
                        mode == QsSliderMode.BRIGHTNESS ||
                        mode == QsSliderMode.VOLUME),
        )
    }
}

/**
 * @property beside whether the two sliders share a row
 * @property position the side of the tiles that sliders outside of the grid are at
 * @property isStyleDefault whether the settings ask for nothing else than the style, so that a slider
 *   which was taken out of the layout of the panel stays out
 * @property inGrid whether the sliders stay where the layout of the panel has them, because the
 *   settings do not ask for another place
 */
data class QsSliderPlacement(
    val brightness: Boolean,
    val volume: Boolean,
    val beside: Boolean,
    val position: BrightnessSliderPosition,
    val isStyleDefault: Boolean,
    val inGrid: Boolean,
) {
    /** The controls that the grid leaves out. */
    fun hiddenControls(ringer: Boolean): Set<String> = buildSet {
        if (!brightness || !inGrid) addAll(BRIGHTNESS_CONTROL_IDS)
        if (!volume || !inGrid) addAll(VOLUME_CONTROL_IDS)
        if (!ringer) {
            add(AxQsControl.RINGER.id)
            add(AxQsControl.SOUND_MODE.id)
        }
    }
}

val BRIGHTNESS_CONTROL_IDS =
    listOf(AxQsControl.BRIGHTNESS.id, AxQsControl.BRIGHTNESS_HORIZONTAL.id)
val VOLUME_CONTROL_IDS = listOf(AxQsControl.VOLUME.id, AxQsControl.VOLUME_HORIZONTAL.id)
