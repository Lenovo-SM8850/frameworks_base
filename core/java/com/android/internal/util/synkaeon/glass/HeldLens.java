/*
 * SPDX-FileCopyrightText: Evolution X
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.internal.util.synkaeon.glass;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.RuntimeShader;

/**
 * The lens that a tab bar shows under the finger. Unlike glass at rest it bends outwards: a band
 * along its edge shows what lies just outside of it, and the middle stays as it is.
 */
final class HeldLens {

    /** Depth of the band, as a part of half the height of the lens. */
    private static final float BAND = 0.6f;
    /** How far the very edge looks outside, as a part of the band. */
    private static final float REACH = 0.29f;
    private static final float DISPERSION = 0.11f;

    private static final String SHADER = ""
            + "uniform shader content;\n"
            + "uniform float4 shape;\n"
            + "uniform float band;\n"
            + "uniform float reach;\n"
            + "uniform float dispersion;\n"
            + "uniform float press;\n"
            + "uniform float density;\n"
            + "\n"
            + "half4 main(float2 coord) {\n"
            + "  float2 halfSize = (shape.zw - shape.xy) * 0.5;\n"
            + "  float2 p = coord - (shape.xy + shape.zw) * 0.5;\n"
            + "  float r = min(halfSize.x, halfSize.y);\n"
            + "  float2 q = max(abs(p) - (halfSize - r), 0.0);\n"
            + "  float l = length(q);\n"
            + "  float depth = r - l;\n"
            + "  if (depth < -1.0) return half4(0.0);\n"
            + "  float2 n = l > 0.0 ? sign(p) * q / l : float2(0.0);\n"
            // The view gets closer to the outline towards the middle of the band and then returns.
            + "  float u = clamp(depth / band, 0.0, 1.0);\n"
            + "  float bend = (reach - 0.3 * u) * (1.0 - smoothstep(0.45, 0.55, u));\n"
            + "  float2 shift = n * bend * band * press;\n"
            + "  float2 split = shift * dispersion;\n"
            + "  half4 color = content.eval(coord + shift);\n"
            + "  if (dot(split, split) > 0.25) {\n"
            + "    color.r = content.eval(coord + shift + split).r;\n"
            + "    color.b = content.eval(coord + shift - split).b;\n"
            + "  }\n"
            // Light runs along the top and bottom and fades inwards. The sides have a dark line.
            + "  float inside = max(depth, 0.0) / density;\n"
            + "  float upright = n.y * n.y;\n"
            + "  float line = 0.27 * (1.0 - smoothstep(1.0, 1.5, inside));\n"
            + "  float glow = 0.06 * exp(-inside / 1.8);\n"
            + "  float side = 0.12 * (1.0 - smoothstep(0.5, 0.9, inside)) * (1.0 - upright);\n"
            + "  color.rgb += half3((max(line, glow) * upright - side * step(0.001, l)) * press);\n"
            + "  float alpha = smoothstep(-0.75, 0.75, depth);\n"
            + "  return half4(clamp(color.rgb, 0.0, 1.0), 1.0) * alpha;\n"
            + "}\n";

    private final RuntimeShader mShader = new RuntimeShader(SHADER);
    private final RenderNode mNode = new RenderNode("LiquidTabBarLens");
    private final Paint mFill = new Paint();

    HeldLens() {
        mShader.setFloatUniform("reach", REACH);
        mShader.setFloatUniform("dispersion", DISPERSION);
        // Any content will do, the node shows only what is behind it.
        mFill.setColor(0x01000000);
    }

    /** Draws the lens over what is on the canvas at rect, as far as it is pressed. */
    void draw(Canvas canvas, RectF rect, float press, float density) {
        if (press < 0.01f || rect.isEmpty() || !canvas.isHardwareAccelerated()) return;
        float band = Math.max(Math.min(rect.width(), rect.height()) / 2f * BAND, 1f);
        // The node covers what the edge looks at, which would be cut off outside of it.
        int pad = (int) Math.ceil(band * REACH * (1f + DISPERSION)) + 2;
        int left = (int) Math.floor(rect.left) - pad;
        int top = (int) Math.floor(rect.top) - pad;
        int right = (int) Math.ceil(rect.right) + pad;
        int bottom = (int) Math.ceil(rect.bottom) + pad;
        mShader.setFloatUniform("shape", rect.left - left, rect.top - top, rect.right - left,
                rect.bottom - top);
        mShader.setFloatUniform("band", band);
        mShader.setFloatUniform("press", Math.min(press, 1f));
        mShader.setFloatUniform("density", density);
        mNode.setPosition(left, top, right, bottom);
        mNode.setBackdropRenderEffect(RenderEffect.createRuntimeShaderEffect(mShader, "content"));
        Canvas c = mNode.beginRecording(right - left, bottom - top);
        c.drawRect(0f, 0f, 1f, 1f, mFill);
        mNode.endRecording();
        canvas.drawRenderNode(mNode);
    }
}
