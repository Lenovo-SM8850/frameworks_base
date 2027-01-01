/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.systemui.shade.domain.interactor

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.log.table.TableLogBuffer
import com.android.systemui.log.table.logDiffsForTable
import com.android.systemui.scene.domain.SceneFrameworkTableLog
import com.android.systemui.shade.data.repository.ShadeConfigRepository
import com.android.systemui.shade.shared.flag.DualShadeFlag
import com.android.systemui.shade.shared.model.ShadeMode
import com.android.systemui.util.compose.state.SnapshotFlowBuilder
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

/**
 * Defines interface for classes that can provide state and business logic related to the mode of
 * the shade.
 */
interface ShadeModeInteractor {

    /** The version of the shade layout to use. */
    val shadeMode: ShadeMode
    /** Legacy adapter for [shadeMode]. Do not use in new Compose/State-based code. */
    @Deprecated("Prefer the more performant non-Flow version.", ReplaceWith("shadeMode"))
    val shadeModeFlow: Flow<ShadeMode>

    /**
     * Whether the shade layout should be full width (true) or floating (false).
     *
     * In a floating (aka wide) layout, notifications and quick settings each take up only up to
     * half the screen width (whether they are shown at the same time or not).
     *
     * In a full width (aka narrow) layout, they can each be as wide as the entire screen.
     *
     * Note: In non-Dual-Shade modes, this value may be `true` even when the screen is wide.
     */
    val isFullWidthShade: Boolean
    /** Legacy adapter for [isFullWidthShade] */
    @Deprecated("Prefer the more performant non-Flow version.", ReplaceWith("isFullWidthShade"))
    val isFullWidthShadeFlow: Flow<Boolean>

    /**
     * Whether quick settings use the whole width of the screen although [isFullWidthShade] is
     * `false`. Only in Dual Shade on a phone in landscape.
     */
    val isQuickSettingsOverBothHalves: Boolean
        get() = false

    /**
     * Whether the user keeps quick settings in one half of the screen where they could use both.
     * Nothing else is in the other half.
     */
    val isQuickSettingsInOneHalf: Boolean
        get() = false

    /**
     * Whether quick settings open from the top start and notifications from the top end, instead of
     * the other way round. Only meaningful in Dual Shade.
     */
    val areDualShadeSidesSwapped: Boolean
        get() = false

    /**
     * The horizontal alignment of the notification stack on the screen. This determines the
     * position of the notifications shade, lockscreen content columns, HUNs, etc.
     */
    @Deprecated(
        "Remove once unified_shade_dimensions is enabled by default",
        ReplaceWith("ShadeDimens.Notifications.horizontalAlignment"),
    )
    val notificationStackHorizontalAlignment: Alignment.Horizontal

    /** Convenience shortcut for querying whether the current [shadeMode] is [ShadeMode.Dual]. */
    val isDualShade: Boolean
        get() = shadeMode is ShadeMode.Dual

    /** Convenience shortcut for querying whether the current [shadeMode] is [ShadeMode.Split]. */
    val isSplitShade: Boolean
        get() = shadeMode is ShadeMode.Split
}

class ShadeModeInteractorImpl
@Inject
constructor(
    @Background applicationScope: CoroutineScope,
    private val shadeConfigRepository: ShadeConfigRepository,
    @param:SceneFrameworkTableLog private val tableLogBuffer: TableLogBuffer,
    @param:Main private val snapshotFlowBuilder: SnapshotFlowBuilder,
) : ShadeModeInteractor {

    init {
        applicationScope.launch {
            snapshotFlowBuilder
                .snapshotFlow { isFullWidthShade }
                .logDiffsForTable(
                    tableLogBuffer = tableLogBuffer,
                    columnName = "isFullWidthShade",
                    initialValue = isFullWidthShade,
                )
                .collect()
        }

        applicationScope.launch {
            snapshotFlowBuilder
                .snapshotFlow { shadeMode }
                .logDiffsForTable(tableLogBuffer = tableLogBuffer, initialValue = shadeMode)
                .collect()
        }
    }

    private val isDualShadeEnabled: Boolean
        get() {
            if (!DualShadeFlag.isEnabled) {
                return false
            }

            if (
                shadeConfigRepository.legacyUseSplitShade &&
                    shadeConfigRepository.replaceDualShadeWithSplitShade &&
                    !shadeConfigRepository.usesBothHalves
            ) {
                return false
            }

            return if (shadeConfigRepository.useDualShadeSetting) {
                shadeConfigRepository.isDualShadeSettingEnabled
            } else {
                shadeConfigRepository.isDualShadeEnabledByDefault
            }
        }

    override val isFullWidthShade: Boolean
        get() {
            return if (isDualShadeEnabled) {
                shadeConfigRepository.isFullWidthShade
            } else {
                // The combined shade is split in landscape, also while the user could choose Dual
                // Shade instead.
                !shadeConfigRepository.legacyUseSplitShade
            }
        }

    @Deprecated("Prefer the more performant non-Flow version.", ReplaceWith("isFullWidthShade"))
    override val isFullWidthShadeFlow: Flow<Boolean> = snapshotFlowBuilder.snapshotFlow {
        isFullWidthShade
    }

    private val canQuickSettingsUseBothHalves: Boolean
        get() = isDualShadeEnabled && !isFullWidthShade && shadeConfigRepository.usesBothHalves

    override val isQuickSettingsOverBothHalves: Boolean
        get() =
            canQuickSettingsUseBothHalves &&
                shadeConfigRepository.isFullWidthLandscapeSettingEnabled

    override val isQuickSettingsInOneHalf: Boolean
        get() =
            canQuickSettingsUseBothHalves &&
                !shadeConfigRepository.isFullWidthLandscapeSettingEnabled

    override val areDualShadeSidesSwapped: Boolean
        get() = shadeConfigRepository.areDualShadeSidesSwapped

    override val shadeMode: ShadeMode
        get() {
            return when {
                isDualShadeEnabled -> ShadeMode.Dual
                isFullWidthShade -> ShadeMode.Single
                else -> ShadeMode.Split
            }
        }

    @Deprecated("Prefer the more performant non-Flow version.", ReplaceWith("shadeMode"))
    override val shadeModeFlow: Flow<ShadeMode> = snapshotFlowBuilder.snapshotFlow { shadeMode }

    @Deprecated(
        "Remove once unified_shade_dimensions is enabled by default",
        ReplaceWith("ShadeDimens.Notifications.horizontalAlignment"),
    )
    override val notificationStackHorizontalAlignment: Alignment.Horizontal
        get() {
            return when (shadeMode) {
                is ShadeMode.Single -> Alignment.CenterHorizontally
                is ShadeMode.Split -> Alignment.End
                is ShadeMode.Dual -> {
                    if (isFullWidthShade) {
                        Alignment.CenterHorizontally
                    } else if (shadeConfigRepository.isNotificationShadeOnTopEnd) {
                        Alignment.End
                    } else {
                        Alignment.Start
                    }
                }
            }
        }
}

open class ShadeModeInteractorEmptyImpl
@Inject
constructor(@param:Main private val snapshotFlowBuilder: SnapshotFlowBuilder) :
    ShadeModeInteractor {
    override val shadeMode: ShadeMode by mutableStateOf(ShadeMode.Single)
    @Deprecated("Prefer the more performant non-Flow version.", ReplaceWith("shadeMode"))
    override val shadeModeFlow: Flow<ShadeMode> = snapshotFlowBuilder.snapshotFlow { shadeMode }

    override val isFullWidthShade: Boolean by mutableStateOf(true)
    @Deprecated("Prefer the more performant non-Flow version.", ReplaceWith("isFullWidthShade"))
    override val isFullWidthShadeFlow: Flow<Boolean> = snapshotFlowBuilder.snapshotFlow {
        isFullWidthShade
    }

    @Deprecated(
        "Remove once unified_shade_dimensions is enabled by default",
        ReplaceWith("ShadeDimens.Notifications.horizontalAlignment"),
    )
    override val notificationStackHorizontalAlignment: Alignment.Horizontal by
        mutableStateOf(Alignment.CenterHorizontally)
}
