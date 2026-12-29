/*
 * SPDX-FileCopyrightText: Evolution X
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.scene.ui.composable.transitions

import androidx.compose.animation.core.tween
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.LayoutDirection
import com.android.compose.animation.scene.ContentKey
import com.android.compose.animation.scene.ElementKey
import com.android.compose.animation.scene.ElementStateScope
import com.android.compose.animation.scene.PropertyTransformationBuilder
import com.android.compose.animation.scene.TransitionBuilder
import com.android.compose.animation.scene.UserActionDistance
import com.android.compose.animation.scene.content.state.TransitionState
import com.android.compose.animation.scene.reveal.ContainerRevealHaptics
import com.android.compose.animation.scene.transformation.InterpolatedPropertyTransformation
import com.android.compose.animation.scene.transformation.PropertyTransformation
import com.android.compose.animation.scene.transformation.PropertyTransformationScope
import com.android.mechanics.behavior.VerticalExpandContainerSpec
import com.android.systemui.notifications.ui.composable.Notifications
import com.android.systemui.notifications.ui.composable.NotificationsShade
import com.android.systemui.plugins.keyguard.ui.composable.elements.LockscreenElementKeys
import com.android.systemui.qs.ui.composable.QuickSettingsShade
import com.android.systemui.scene.shared.model.Overlays
import kotlin.math.max
import kotlin.math.min

/*
 * One side of Dual Shade takes the place of the other. The scrim is the same element on both sides
 * and is left out, so it stays as it is.
 */

/** The other side is pulled down over the open notifications. */
fun TransitionBuilder.notificationsShadeToQuickSettingsShadeTransition(
    shadeExpansionMotion: VerticalExpandContainerSpec,
    revealHaptics: ContainerRevealHaptics,
) {
    toQuickSettingsShadeTransition(
        shadeExpansionMotion = shadeExpansionMotion,
        revealHaptics = revealHaptics,
        fadeScrim = false,
    )
    fractionRange(end = OutgoingEnd) { fadeNotificationsShade() }
}

/** The other side is pulled down over the open quick settings. */
fun TransitionBuilder.quickSettingsShadeToNotificationsShadeTransition(
    shadeExpansionMotion: VerticalExpandContainerSpec,
    revealHaptics: ContainerRevealHaptics,
) {
    toNotificationsShadeTransition(
        enableSharedElements = false,
        shadeExpansionMotion = shadeExpansionMotion,
        revealHaptics = revealHaptics,
        fadeScrim = false,
    )
    fractionRange(end = OutgoingQuickSettingsEnd) { fadeQuickSettingsShade() }
}

/** The chip of the other side is tapped. */
fun TransitionBuilder.betweenShadesClickTransition() {
    spec = tween(durationMillis = ClickDurationMillis)
    fadeNotificationsShade()
    fadeQuickSettingsShade()
}

/** One side moves out over its own edge with the finger, the other in from the opposite edge. */
fun TransitionBuilder.betweenShadesSwipeTransition(
    shadeExpansionMotion: VerticalExpandContainerSpec
) {
    distance = UserActionDistance { _, _, _ -> sidewaysDistance() ?: 0f }
    transformation(NotificationsShade.Elements.Panel) { SlideOut(towardsStart = true) }
    transformation(QuickSettingsShade.Elements.Panel) { SlideOut(towardsStart = false) }
    // A panel over the full width has the status bar in it.
    if (shadeExpansionMotion.isFloating) {
        fade(NotificationsShade.Elements.StatusBar)
        fade(QuickSettingsShade.Elements.StatusBar)
    }
}

/**
 * How far both panels move, or null before they are measured. That is to the edge of its side for
 * a panel, or through the whole screen where both are on the same side.
 */
private fun ElementStateScope.sidewaysDistance(): Float? {
    val layoutWidth = Overlays.NotificationsShade.targetSize()?.width ?: return null
    fun toLeftAndRight(panel: ElementKey, content: ContentKey): Pair<Float, Float>? {
        val offset = panel.targetOffset(content) ?: return null
        val size = panel.targetSize(content) ?: return null
        return offset.x + size.width to layoutWidth - offset.x
    }
    val (left, right) =
        toLeftAndRight(NotificationsShade.Elements.Panel, Overlays.NotificationsShade)
            ?: return null
    val (otherLeft, otherRight) =
        toLeftAndRight(QuickSettingsShade.Elements.Panel, Overlays.QuickSettingsShade)
            ?: return null
    return if ((left < right) == (otherLeft < otherRight)) maxOf(left, right, otherLeft, otherRight)
    else max(min(left, right), min(otherLeft, otherRight))
}

private class SlideOut(private val towardsStart: Boolean) :
    InterpolatedPropertyTransformation<Offset> {
    override val property = PropertyTransformation.Property.Offset

    override fun PropertyTransformationScope.transform(
        content: ContentKey,
        element: ElementKey,
        transition: TransitionState.Transition,
        idleValue: Offset,
    ): Offset {
        val distance = sidewaysDistance() ?: content.targetSize()?.width?.toFloat() ?: 0f
        val towardsLeft = towardsStart == (layoutDirection == LayoutDirection.Ltr)
        return Offset(idleValue.x + if (towardsLeft) -distance else distance, idleValue.y)
    }
}

private fun PropertyTransformationBuilder.fadeNotificationsShade() {
    fade(NotificationsShade.Elements.Panel)
    fade(NotificationsShade.Elements.StatusBar)
    fade(LockscreenElementKeys.Clock.Small)
    fade(LockscreenElementKeys.MediaCarousel)
    fade(Notifications.Elements.StackPlaceholder)
    fade(Notifications.Elements.EmptyShadeContent)
}

private fun PropertyTransformationBuilder.fadeQuickSettingsShade() {
    fade(QuickSettingsShade.Elements.Panel)
    fade(QuickSettingsShade.Elements.StatusBar)
    fade(QuickSettingsShade.Elements.Header)
    fade(QuickSettingsShade.Elements.Toolbar)
}

/** By when the side that leaves is gone. */
private const val OutgoingEnd = .86f
/** The notifications are over the quick settings, and are all there by then. */
private const val OutgoingQuickSettingsEnd = .5f
private const val ClickDurationMillis = 100
