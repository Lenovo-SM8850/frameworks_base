/*
 * Copyright (C) 2026 RisingOS Revived Android Project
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

package com.android.systemui.synkaeon.scene

import com.android.systemui.synkaeon.scene.lockscreen.ClockStyleElementProvider
import com.android.systemui.synkaeon.scene.lockscreen.DynamicBarElementProvider
import com.android.systemui.synkaeon.scene.lockscreen.FaceUnlockIconElementProvider
import com.android.systemui.synkaeon.scene.lockscreen.LockscreenViewsElementProvider
import com.android.systemui.synkaeon.scene.lockscreen.NotificationSummaryElementProvider
import com.android.systemui.plugins.keyguard.ui.composable.elements.LockscreenElementProvider
import dagger.Binds
import dagger.Module
import dagger.multibindings.IntoSet

/** Binds the Synkaeon lockscreen elements into Google's lockscreen element set. */
@Module
interface SynkaeonLockscreenElementsModule {
    @Binds
    @IntoSet
    fun clockStyleElementProvider(impl: ClockStyleElementProvider): LockscreenElementProvider

    @Binds
    @IntoSet
    fun dynamicBarElementProvider(impl: DynamicBarElementProvider): LockscreenElementProvider

    @Binds
    @IntoSet
    fun faceUnlockIconElementProvider(
        impl: FaceUnlockIconElementProvider
    ): LockscreenElementProvider

    @Binds
    @IntoSet
    fun lockscreenViewsElementProvider(
        impl: LockscreenViewsElementProvider
    ): LockscreenElementProvider

    @Binds
    @IntoSet
    fun notificationSummaryElementProvider(
        impl: NotificationSummaryElementProvider
    ): LockscreenElementProvider
}
