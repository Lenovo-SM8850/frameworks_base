package com.android.systemui.scene.ui.composable.transitions

import com.android.compose.animation.scene.TransitionBuilder
import com.android.systemui.notifications.ui.composable.Notifications

fun TransitionBuilder.goneToQuickSettingsTransition(durationScale: Double = 1.0) {
    toQuickSettingsSceneTransition(durationScale = durationScale)

    // In transitions from scenes that already contain notifications (e.g. Lockscreen -> QS or
    // Shade -> QS), StackPlaceholder is present in both scenes and animates smoothly.
    // However, in Gone -> QS, the notifications only pass by, from the top of the screen to where
    // they rest below it. Keep them hidden until they are there.
    fractionRange(start = .99f) {
        fade(Notifications.Elements.StackPlaceholder)
    }
}
