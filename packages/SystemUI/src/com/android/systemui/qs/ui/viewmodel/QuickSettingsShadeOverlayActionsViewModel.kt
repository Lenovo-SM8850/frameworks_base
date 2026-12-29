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

package com.android.systemui.qs.ui.viewmodel

import com.android.compose.animation.scene.Back
import com.android.compose.animation.scene.Swipe
import com.android.compose.animation.scene.UserAction
import com.android.compose.animation.scene.UserActionResult
import com.android.compose.animation.scene.UserActionResult.HideOverlay
import com.android.compose.animation.scene.UserActionResult.ReplaceByOverlay
import com.android.systemui.qs.panels.data.repository.AxQsSettingsRepository
import com.android.systemui.qs.panels.ui.viewmodel.EditModeViewModel
import com.android.systemui.scene.domain.interactor.LegacySceneInteractor
import com.android.systemui.scene.shared.model.Overlays
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.scene.shared.model.TransitionKeys.SwipeBetweenShades
import com.android.systemui.scene.ui.viewmodel.SceneContainerArea.BottomEdge
import com.android.systemui.scene.ui.viewmodel.SceneContainerArea.TopEdgeStartHalf
import com.android.systemui.scene.ui.viewmodel.UserActionsViewModel
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** Models the UI state for the user actions for navigating to other scenes or overlays. */
class QuickSettingsShadeOverlayActionsViewModel
@AssistedInject
constructor(
    private val editModeViewModel: EditModeViewModel,
    private val qsSettingsRepository: AxQsSettingsRepository,
    private val sceneInteractor: LegacySceneInteractor,
) : UserActionsViewModel() {

    override suspend fun hydrateActions(setActions: (Map<UserAction, UserActionResult>) -> Unit) {
        combine(
                editModeViewModel.isEditingFlow,
                sceneInteractor.currentScene.map { it == Scenes.Lockscreen }.distinctUntilChanged(),
            ) { isEditing, isOnLockscreen ->
                val hideQuickSettings = HideOverlay(Overlays.QuickSettingsShade)
                buildMap {
                    if (isEditing) {
                        // When editing, the back gesture is handled outside of this view-model.
                        // The editor of the modular panel can't move out with the finger.
                        if (qsSettingsRepository.style.value == null) {
                            put(Swipe.Up(fromSource = BottomEdge), hideQuickSettings)
                        }
                    } else {
                        put(Back, hideQuickSettings)
                        put(Swipe.Up, hideQuickSettings)
                        if (!isOnLockscreen) {
                            put(
                                Swipe.End,
                                ReplaceByOverlay(Overlays.NotificationsShade, SwipeBetweenShades),
                            )
                        }
                    }

                    put(
                        Swipe.Down(fromSource = TopEdgeStartHalf),
                        ReplaceByOverlay(Overlays.NotificationsShade),
                    )
                }
            }
            .collect { actions -> setActions(actions) }
    }

    @AssistedFactory
    interface Factory {
        fun create(): QuickSettingsShadeOverlayActionsViewModel
    }
}
