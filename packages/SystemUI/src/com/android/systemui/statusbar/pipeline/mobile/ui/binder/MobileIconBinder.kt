/*
 * Copyright (C) 2022 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.systemui.statusbar.pipeline.mobile.ui.binder

import android.annotation.ColorInt
import android.content.res.ColorStateList
import android.graphics.drawable.Drawable
import android.view.View
import android.view.View.GONE
import android.view.View.VISIBLE
import android.view.ViewGroup
import android.view.ViewGroup.MarginLayoutParams
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.Space
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.android.app.tracing.coroutines.launchTraced as launch
import com.android.settingslib.graph.SignalDrawable
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.common.ui.binder.ContentDescriptionViewBinder
import com.android.systemui.common.ui.binder.IconViewBinder
import com.android.systemui.cos.CosFeature
import com.android.systemui.cos.CosFeatures
import com.android.systemui.lifecycle.repeatWhenAttached
import com.android.systemui.plugins.DarkIconDispatcher
import com.android.systemui.res.R
import com.android.systemui.statusbar.StatusBarIconView
import com.android.systemui.statusbar.connectivity.ThemeIconController
import com.android.systemui.statusbar.StatusBarIconView.STATE_HIDDEN
import com.android.systemui.statusbar.core.NewStatusBarIcons
import com.android.systemui.statusbar.pipeline.mobile.domain.model.SignalIconModel
import com.android.systemui.statusbar.pipeline.mobile.ui.MobileViewLogger
import com.android.systemui.statusbar.pipeline.mobile.ui.viewmodel.LocationBasedMobileViewModel
import com.android.systemui.statusbar.pipeline.shared.ui.CosNetworkTypeDrawable
import com.android.systemui.statusbar.pipeline.shared.ui.cosNetworkTypeParts
import com.android.systemui.statusbar.pipeline.shared.ui.binder.ModernStatusBarViewBinding
import com.android.systemui.statusbar.pipeline.shared.ui.binder.ModernStatusBarViewVisibilityHelper
import com.android.systemui.util.kotlin.pairwiseBy
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map

data class MobileIconColors(@ColorInt val tint: Int, @ColorInt val contrast: Int)

object MobileIconBinder {
    /** Binds the view to the view-model, continuing to update the former based on the latter */
    @JvmStatic
    fun bind(
        view: ViewGroup,
        viewModel: LocationBasedMobileViewModel,
        @StatusBarIconView.VisibleState initialVisibilityState: Int = STATE_HIDDEN,
        logger: MobileViewLogger,
    ): ModernStatusBarViewBinding {
        val mobileGroupView = view.requireViewById<ViewGroup>(R.id.mobile_group)
        val activityContainer = view.requireViewById<View>(R.id.inout_container)
        val activityIn = view.requireViewById<ImageView>(R.id.mobile_in)
        val activityOut = view.requireViewById<ImageView>(R.id.mobile_out)
        val networkTypeView = view.requireViewById<ImageView>(R.id.mobile_type)
        val networkTypeContainer = view.requireViewById<FrameLayout>(R.id.mobile_type_container)
        val iconView = view.requireViewById<ImageView>(R.id.mobile_signal)
        // The ColorOS bars and network type label are a part of the ColorOS experience.
        val cosIcons = CosFeatures.state(view.context, CosFeature.MobileIcons)
        val stockDrawable = SignalDrawable(view.context)
        val cosDrawable =
            com.android.systemui.statusbar.pipeline.shared.ui.CosSignalDrawable(
                view.context,
                mobileSignalHeightSp,
            )
        // Shows the bars of the style in use at packedState, and returns the level shown.
        fun setSignal(packedState: Int): Int {
            val drawable: Drawable = if (cosIcons.value) cosDrawable else stockDrawable
            iconView.setImageDrawable(drawable)
            drawable.level = packedState
            return packedState and 0xff
        }
        val mobileHdView = view.requireViewById<ImageView>(R.id.mobile_hd)
        val mobileHdSpace = view.requireViewById<Space>(R.id.mobile_hd_space)
        val mobileHdBadgeView = view.requireViewById<ImageView>(R.id.mobile_hd_badge)
        val endSideRoamingView = view.requireViewById<ImageView>(R.id.mobile_roaming_updated)
        val dotView = view.requireViewById<StatusBarIconView>(R.id.status_bar_dot)
        val signalContainer = iconView.parent as View
        var networkType: Icon.Resource? = null
        var shownLabel: Any? = null
        var showInlineHd = false

        // Keep the network label over the first bar. With the ColorOS bars HD is a part of
        // that label: a line below the network type, or in its place while none is shown.
        fun updateCosLabelOverlap() {
            val type = networkType
            val parts =
                if (cosIcons.value && type != null) {
                    cosNetworkTypeParts(view.context, type.resId)
                } else {
                    null
                }
            val cosBars =
                iconView.drawable === cosDrawable && viewModel.networkTypeBackground.value == null
            val hdInLabel = showInlineHd && cosBars && (parts != null || type == null)
            val useCosLabel = cosBars && (parts != null || hdInLabel)
            val label = Triple(type, parts, hdInLabel)
            if (label == shownLabel) {
                // The view already shows it.
            } else if (parts != null || hdInLabel) {
                networkTypeView.setImageDrawable(
                    CosNetworkTypeDrawable(
                        view.context,
                        parts?.first.orEmpty(),
                        parts?.second.orEmpty(),
                        mobileTypeHeightSp,
                        hdInLabel,
                    )
                )
                val hdDescription =
                    if (hdInLabel) view.context.getString(R.string.status_bar_hd_calling) else null
                ContentDescriptionViewBinder.bind(type?.contentDescription, networkTypeView)
                if (hdDescription != null) {
                    networkTypeView.contentDescription =
                        listOfNotNull(networkTypeView.contentDescription, hdDescription)
                            .joinToString()
                }
            } else if (type != null) {
                IconViewBinder.bind(type, networkTypeView)
            }
            shownLabel = label
            val typeVisibility = if (type != null || hdInLabel) VISIBLE else GONE
            if (networkTypeContainer.visibility != typeVisibility) {
                networkTypeContainer.visibility = typeVisibility
                view.requestLayout()
            }
            mobileHdView.isVisible = showInlineHd && !hdInLabel
            mobileHdSpace.isVisible = mobileHdView.isVisible && typeVisibility != VISIBLE

            // A network type drawn as bare glyphs needs less room before the signal icon than
            // one on a background.
            val typeParams = networkTypeContainer.layoutParams as MarginLayoutParams
            val typeMarginEnd =
                view.resources.getDimensionPixelSize(
                    if (useCosLabel || viewModel.networkTypeBackground.value != null) {
                        R.dimen.status_bar_mobile_type_container_margin_end
                    } else {
                        R.dimen.status_bar_mobile_type_signal_margin_end
                    }
                )
            if (NewStatusBarIcons.isEnabled && typeParams.marginEnd != typeMarginEnd) {
                typeParams.marginEnd = typeMarginEnd
                networkTypeContainer.layoutParams = typeParams
            }

            // The mark covers the upper corner of the signal icon. Move the icon along until
            // its rising edge is clear of the mark.
            val signalParams = iconView.layoutParams as MarginLayoutParams
            val signalInset =
                if (mobileHdView.isVisible) {
                    view.resources.getDimensionPixelSize(R.dimen.status_bar_mobile_hd_signal_inset)
                } else {
                    0
                }
            if (signalParams.marginStart != signalInset) {
                signalParams.marginStart = signalInset
                iconView.layoutParams = signalParams
            }

            // Next to the signal icon the separate badge needs the gap a network type has.
            val badgeParams = mobileHdBadgeView.layoutParams as MarginLayoutParams
            val badgeMarginEnd =
                view.resources.getDimensionPixelSize(
                    if (typeVisibility == VISIBLE) {
                        R.dimen.status_bar_hd_badge_margin_end
                    } else {
                        R.dimen.status_bar_hd_badge_signal_margin_end
                    }
                )
            if (badgeParams.marginEnd != badgeMarginEnd) {
                badgeParams.marginEnd = badgeMarginEnd
                mobileHdBadgeView.layoutParams = badgeParams
            }

            val overlap =
                if (useCosLabel) {
                    (networkTypeContainer.layoutParams as MarginLayoutParams).marginEnd +
                        Math.round(cosDrawable.barWidthPx)
                } else {
                    0
                }
            val layoutParams = signalContainer.layoutParams as MarginLayoutParams
            if (layoutParams.marginStart != -overlap) {
                layoutParams.marginStart = -overlap
                signalContainer.layoutParams = layoutParams
            }
        }
        // Display and font size changes rescale the type container margin and the bars.
        view.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            view.post { updateCosLabelOverlap() }
        }

        view.isVisible = viewModel.isVisible.value
        iconView.isVisible = true

        // TODO(b/238425913): We should log this visibility state.
        @StatusBarIconView.VisibleState
        val visibilityState: MutableStateFlow<Int> = MutableStateFlow(initialVisibilityState)

        val iconTint: MutableStateFlow<MobileIconColors> =
            MutableStateFlow(
                MobileIconColors(
                    tint = DarkIconDispatcher.DEFAULT_ICON_TINT,
                    contrast = DarkIconDispatcher.DEFAULT_INVERSE_ICON_TINT,
                )
            )
        val decorTint: MutableStateFlow<Int> = MutableStateFlow(viewModel.defaultColor)

        var isCollecting = false

        view.repeatWhenAttached {
            lifecycleScope.launch {
                repeatOnLifecycle(Lifecycle.State.CREATED) {
                    // isVisible controls the visibility state of the outer group, and thus it needs
                    // to run in the CREATED lifecycle so it can continue to watch while invisible
                    // See (b/291031862) for details
                    launch {
                        viewModel.isVisible.collect { isVisible ->
                            viewModel.verboseLogger?.logBinderReceivedVisibility(
                                view,
                                viewModel.subscriptionId,
                                isVisible,
                            )
                            view.isVisible = isVisible
                            // [StatusIconContainer] can get out of sync sometimes. Make sure to
                            // request another layout when this changes.
                            view.requestLayout()
                        }
                    }
                }
            }

            lifecycleScope.launch {
                repeatOnLifecycle(Lifecycle.State.STARTED) {
                    logger.logCollectionStarted(view, viewModel)
                    isCollecting = true

                    launch {
                        visibilityState.collect { state ->
                            ModernStatusBarViewVisibilityHelper.setVisibilityState(
                                state,
                                mobileGroupView,
                                dotView,
                            )

                            view.requestLayout()
                        }
                    }

                    // Set the icon for the triangle
                    launch {
                        var lastCellularIcon: SignalIconModel.CellularTypeIconModel? = null

                        val refreshCallback = Runnable {
                            val icon = lastCellularIcon ?: return@Runnable
                            val themed = ThemeIconController
                                .getThemedSignalIcon(view.context, icon.level, icon.numberOfLevels)
                            if (themed != null) {
                                iconView.setImageDrawable(themed)
                            } else {
                                setSignal(icon.toSignalDrawableState())
                            }
                            updateCosLabelOverlap()
                            mobileGroupView.invalidate()
                        }
                        ThemeIconController.registerRefreshCallback(refreshCallback)
                        launch { cosIcons.drop(1).collect { refreshCallback.run() } }

                        try {
                        viewModel.icon
                            .pairwiseBy(initialValue = null) { oldIcon, newIcon ->
                                // Make sure we requestLayout if the number of levels changes
                                val shouldRequestLayout =
                                    when {
                                        oldIcon == null -> true
                                        oldIcon::class != newIcon::class &&
                                            (oldIcon is SignalIconModel.Satellite ||
                                                newIcon is SignalIconModel.Satellite) -> true
                                        oldIcon is SignalIconModel.CellularTypeIconModel &&
                                            newIcon is SignalIconModel.CellularTypeIconModel -> {
                                            oldIcon.numberOfLevels != newIcon.numberOfLevels
                                        }
                                        else -> false
                                    }
                                Pair(shouldRequestLayout, newIcon)
                            }
                            .collect { (shouldRequestLayout, newIcon) ->
                                if (newIcon is SignalIconModel.CellularTypeIconModel) {
                                    lastCellularIcon = newIcon
                                    val packedSignalDrawableState = newIcon.toSignalDrawableState()
                                    viewModel.verboseLogger
                                        ?.logBinderReceivedSignalCellularTypeIcon(
                                            parentView = view,
                                            subId = viewModel.subscriptionId,
                                            icon = newIcon,
                                            packedSignalDrawableState = packedSignalDrawableState,
                                            shouldRequestLayout = shouldRequestLayout,
                                        )
                                    val themedDrawable = ThemeIconController
                                        .getThemedSignalIcon(
                                            view.context,
                                            newIcon.level,
                                            newIcon.numberOfLevels
                                        )
                                    val unpackedLevel =
                                        if (themedDrawable != null) {
                                            iconView.setImageDrawable(themedDrawable)
                                            packedSignalDrawableState and 0xff
                                        } else {
                                            setSignal(packedSignalDrawableState)
                                        }
                                    viewModel.verboseLogger?.logBinderSignalIconResult(
                                        parentView = view,
                                        subId = viewModel.subscriptionId,
                                        unpackedLevel = unpackedLevel,
                                    )
                                } else if (newIcon is SignalIconModel.Satellite) {
                                    viewModel.verboseLogger?.logBinderReceivedSignalSatelliteIcon(
                                        parentView = view,
                                        subId = viewModel.subscriptionId,
                                        icon = newIcon,
                                    )
                                    IconViewBinder.bind(newIcon.icon, iconView)
                                }
                                updateCosLabelOverlap()

                                if (shouldRequestLayout) {
                                    iconView.requestLayout()
                                }
                            }
                        } finally {
                            ThemeIconController.unregisterRefreshCallback(refreshCallback)
                        }
                    }

                    launch {
                        viewModel.contentDescription.distinctUntilChanged().collect {
                            MobileContentDescriptionViewBinder.bind(it, view)
                        }
                    }

                    // Set the network type icon
                    launch {
                        viewModel.networkTypeIcon
                            .combine(cosIcons) { dataTypeId, cos -> dataTypeId to cos }
                            .distinctUntilChanged()
                            .collect { (dataTypeId, _) ->
                                viewModel.verboseLogger?.logBinderReceivedNetworkTypeIcon(
                                    view,
                                    viewModel.subscriptionId,
                                    dataTypeId,
                                )
                                networkType = dataTypeId
                                updateCosLabelOverlap()
                            }
                    }

                    // Set the network type background
                    launch {
                        viewModel.networkTypeBackground.collect { background ->
                            networkTypeContainer.setBackgroundResource(background?.resId ?: 0)
                            updateCosLabelOverlap()

                            // Tint will invert when this bit changes
                            if (background?.resId != null) {
                                networkTypeContainer.backgroundTintList =
                                    ColorStateList.valueOf(iconTint.value.tint)
                                networkTypeView.imageTintList =
                                    ColorStateList.valueOf(iconTint.value.contrast)
                            } else {
                                networkTypeView.imageTintList =
                                    ColorStateList.valueOf(iconTint.value.tint)
                            }
                        }
                    }

                    // Set the mobile HD indicator (VoLTE/VoNR). Hide the separate view when the
                    // indicator is combined into the signal icon (legacy status bar icons only).
                    launch {
                        combine(
                                viewModel.showHd,
                                viewModel.icon.map { icon ->
                                    !NewStatusBarIcons.isEnabled &&
                                        icon is SignalIconModel.CellularTypeIconModel.Cellular &&
                                        icon.showVolte
                                },
                            ) { isHd, combinedHd -> isHd && !combinedHd }
                            .distinctUntilChanged()
                            .collect { isHd ->
                                if (showInlineHd != isHd) view.requestLayout()
                                showInlineHd = isHd
                                updateCosLabelOverlap()
                            }
                    }

                    // Set the separate HD calling badge
                    launch {
                        viewModel.showHdBadge.distinctUntilChanged().collect { showBadge ->
                            if (mobileHdBadgeView.isVisible != showBadge) view.requestLayout()
                            mobileHdBadgeView.isVisible = showBadge
                        }
                    }

                    // Set the roaming indicator (single SIM - end side)
                    launch {
                        viewModel.isRoamingVisible.distinctUntilChanged().collect { isRoaming ->
                            endSideRoamingView.isVisible = isRoaming
                        }
                    }

                    // Set the activity indicators
                    launch { viewModel.activityInVisible.collect { activityIn.isVisible = it } }

                    launch { viewModel.activityOutVisible.collect { activityOut.isVisible = it } }

                    launch {
                        viewModel.activityContainerVisible.collect {
                            activityContainer.isVisible = it
                        }
                    }

                    // Set the tint
                    launch {
                        iconTint.collect { colors ->
                            val tint = ColorStateList.valueOf(colors.tint)
                            val contrast = ColorStateList.valueOf(colors.contrast)

                            iconView.imageTintList = tint

                            // If the bg is visible, tint it and use the contrast for the fg
                            if (viewModel.networkTypeBackground.value != null) {
                                networkTypeContainer.backgroundTintList = tint
                                networkTypeView.imageTintList = contrast
                            } else {
                                networkTypeView.imageTintList = tint
                            }

                            endSideRoamingView.imageTintList = tint
                            mobileHdView.imageTintList = tint
                            mobileHdBadgeView.imageTintList = tint
                            activityIn.imageTintList = tint
                            activityOut.imageTintList = tint
                            dotView.setDecorColor(colors.tint)
                        }
                    }

                    launch { decorTint.collect { tint -> dotView.setDecorColor(tint) } }

                    try {
                        awaitCancellation()
                    } finally {
                        isCollecting = false
                        logger.logCollectionStopped(view, viewModel)
                    }
                }
            }
        }

        return object : ModernStatusBarViewBinding {
            override fun getShouldIconBeVisible(): Boolean {
                return viewModel.isVisible.value
            }

            override fun onVisibilityStateChanged(@StatusBarIconView.VisibleState state: Int) {
                visibilityState.value = state
            }

            override fun onIconTintChanged(newTint: Int, contrastTint: Int) {
                iconTint.value = MobileIconColors(tint = newTint, contrast = contrastTint)
            }

            override fun onDecorTintChanged(newTint: Int) {
                decorTint.value = newTint
            }

            override fun isCollecting(): Boolean {
                return isCollecting
            }
        }
    }
}

// Heights of the mobile_signal and mobile_type views: status_bar_mobile_*_size, or their _updated
// versions with the new status bar icons. The ColorOS drawables are scaled to the views, so these
// have to match for them to be drawn at their own size.
private val mobileSignalHeightSp: Float
    get() = if (NewStatusBarIcons.isEnabled) 12f else 15f
private val mobileTypeHeightSp: Float
    get() = if (NewStatusBarIcons.isEnabled) 12f else 16f
