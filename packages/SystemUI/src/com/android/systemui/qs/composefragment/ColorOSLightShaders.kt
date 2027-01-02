/*
 * Copyright (C) 2026 The PenguinOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.composefragment

/** Shader pieces of [ColorOSEdgeSweep] and [ColorOSCardLight]. */
internal object ColorOSLightShaders {
    /** How far a point is outside a box of half the size [extent] with round corners. */
    const val EDGE_DISTANCE =
        """
        float edgeDistance(float2 p, float2 extent, float corner) {
            float2 inner = extent - corner;
            float2 past = abs(p) - inner;
            if (past.x > 0.0 && past.y > 0.0) {
                return length(past) - corner;
            }
            return max(past.x, past.y) - corner;
        }
        """

    /**
     * Two lights on the edge, one at the part `at` of the way round, which starts in the middle of
     * the top and goes clockwise, and a second one on the other side.
     *
     * Each is full up to `reach.x` or `reach.z` of the way round from its middle and gone at
     * `reach.y` or `reach.w`. From the edge inwards it is full up to `depth.x` or `depth.z` and gone
     * at `depth.y` or `depth.w`, sooner for a higher `sharpness`.
     */
    const val EDGE_LIGHT =
        """
        float wayRound(float2 p, float2 extent) {
            float2 unit = p / extent;
            float2 side = abs(unit);
            float2 hit = p / max(max(side.x, side.y), 0.0001);
            float halfWay = 2.0 * (extent.x + extent.y);
            float way;
            if (side.y > side.x) {
                way = unit.y < 0.0 ? hit.x : halfWay - hit.x;
            } else {
                way = halfWay * 0.5 + hit.y;
                way = unit.x > 0.0 ? way : 2.0 * halfWay - way;
            }
            return fract(way / (2.0 * halfWay));
        }

        float fadeOut(float value, float full, float gone) {
            return clamp((gone - value) / max(gone - full, 0.0001), 0.0, 1.0);
        }

        float2 edgeLight(float2 p, float2 extent, float inside, float at, float4 depth,
                float4 reach, float sharpness) {
            float away = abs(fract(wayRound(p, extent) - at + 0.5) - 0.5);
            float2 along = float2(
                fadeOut(away, reach.x, reach.y), fadeOut(0.5 - away, reach.z, reach.w));
            along = 0.5 - 0.5 * cos(along * 3.14159265);
            float2 inwards = float2(
                fadeOut(inside, depth.x, depth.y), fadeOut(inside, depth.z, depth.w));
            return along * pow(inwards, float2(sharpness));
        }
        """
}
