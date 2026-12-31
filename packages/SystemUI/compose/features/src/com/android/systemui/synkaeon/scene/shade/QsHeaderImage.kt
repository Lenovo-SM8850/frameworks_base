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

package com.android.systemui.synkaeon.scene.shade

import android.content.res.Configuration
import android.graphics.drawable.Drawable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.compose.animation.scene.ContentKey
import com.android.compose.animation.scene.ContentScope
import com.android.compose.animation.scene.ElementKey
import com.android.compose.animation.scene.LowestZIndexContentPicker
import com.android.compose.animation.scene.MovableElementKey
import com.android.compose.animation.scene.StaticElementContentPicker
import com.android.compose.animation.scene.content.state.TransitionState
import com.android.compose.animation.scene.util.ImmutableArraySet.Companion.immutableArraySetOf
import com.android.compose.lifecycle.DisposableEffectWithLifecycle
import com.android.internal.util.android.QsHeaderImageGeometry
import com.android.systemui.scene.shared.model.Scenes
import kotlin.math.roundToInt

/** The QS header image, shared by the collapsed shade and the Quick Settings below it. */
val QsHeaderImageElement =
    MovableElementKey(
        "QsHeaderImage",
        QsHeaderImageContentPicker,
    )

/**
 * Draws the image below the header and the tiles of both scenes when going from one to the other.
 * In all other transitions only one of the scenes has the image, so it must be drawn there: the
 * scene with the lowest z-order would be the one behind the shade, which doesn't have it.
 */
private object QsHeaderImageContentPicker : StaticElementContentPicker {
    override val contents = immutableArraySetOf<ContentKey>(Scenes.Shade, Scenes.QuickSettings)

    override fun contentDuringTransition(
        element: ElementKey,
        transition: TransitionState.Transition,
        fromContentZIndex: Long,
        toContentZIndex: Long,
    ): ContentKey {
        val isInFromContent = transition.fromContent in contents
        val isInToContent = transition.toContent in contents
        return when {
            isInFromContent && !isInToContent -> transition.fromContent
            isInToContent && !isInFromContent -> transition.toContent
            else ->
                LowestZIndexContentPicker.contentDuringTransition(
                    element,
                    transition,
                    fromContentZIndex,
                    toContentZIndex,
                )
        }
    }
}

/**
 * The Synkaeon QS header image, drawn at the top of the shade and of the Quick Settings scene,
 * behind the header.
 * The image fades out at its bottom edge (a little more than half of its height, as in the legacy
 * shade) and the shadow setting dims it. Like before, it is not shown in landscape.
 */
@Composable
fun ContentScope.QsHeaderImageLayer(
    interactor: QsHeaderImageInteractor,
    modifier: Modifier = Modifier,
) {
    val config by interactor.config.collectAsStateWithLifecycle()
    if (!config.isEnabled) return
    if (LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE) return

    MovableElement(QsHeaderImageElement, modifier) {
        content { QsHeaderImageContent(interactor, config) }
    }
}

/**
 * [QsHeaderImageLayer] for the panels of Dual Shade, which have an image each.
 *
 * It must not fade on its own. When one panel replaces the other they move across each other, and
 * the two images only blend into one while both are opaque.
 */
@Composable
fun QsHeaderImagePanelLayer(interactor: QsHeaderImageInteractor, modifier: Modifier = Modifier) {
    val config by interactor.config.collectAsStateWithLifecycle()
    if (!config.isEnabled) return
    if (LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE) return

    // Unbounded, the panel must uncover the image while it grows and not resize it.
    Box(modifier.wrapContentHeight(Alignment.Top, unbounded = true)) {
        QsHeaderImageContent(interactor, config)
    }
}

@Composable
private fun QsHeaderImageContent(
    interactor: QsHeaderImageInteractor,
    config: QsHeaderImageConfig,
) {
    val image by interactor.image.collectAsStateWithLifecycle()
    val player = interactor.player
    SideEffect { player.show(image) }
    if (image.drawable == null) return

    // The panels of Dual Shade stay composed while they are hidden.
    DisposableEffectWithLifecycle(player) {
        player.acquire()
        onDispose { player.release() }
    }

    val fadeFraction = 0.555f
    Spacer(
        modifier =
            Modifier.fillMaxWidth()
                .height(config.heightDp.dp)
                .graphicsLayer {
                    alpha = (255 - config.shadow) / 255f
                    compositingStrategy = CompositingStrategy.Offscreen
                }
                .drawWithContent {
                    drawContent()
                    val fadeStart = size.height * (1f - fadeFraction)
                    drawRect(
                        brush =
                            Brush.verticalGradient(
                                0f to Color.Black,
                                (fadeStart / size.height) to Color.Black,
                                1f to Color.Transparent,
                            ),
                        blendMode = BlendMode.DstIn,
                    )
                }
                .drawBehind {
                    player.frame // Redraw on every new frame.
                    player.drawable?.let { drawFramed(it, config) }
                }
    )
}

/** A centre crop with the zoom and position of [config] applied. */
private fun DrawScope.drawFramed(drawable: Drawable, config: QsHeaderImageConfig) {
    val width = drawable.intrinsicWidth.takeIf { it > 0 } ?: size.width.roundToInt()
    val height = drawable.intrinsicHeight.takeIf { it > 0 } ?: size.height.roundToInt()
    if (width <= 0 || height <= 0) return
    val geometry = FloatArray(3)
    QsHeaderImageGeometry.calculate(
        width.toFloat(),
        height.toFloat(),
        size.width,
        size.height,
        config.zoom,
        config.positionX,
        config.positionY,
        geometry,
    )
    val (scale, left, top) = geometry
    drawable.setBounds(0, 0, width, height)
    clipRect {
        withTransform({
            translate(left, top)
            scale(scale, scale, pivot = Offset.Zero)
        }) {
            drawIntoCanvas { drawable.draw(it.nativeCanvas) }
        }
    }
}
