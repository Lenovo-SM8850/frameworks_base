// SPDX-License-Identifier: Apache-2.0
package com.android.wm.shell.desktopmode

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.wm.shell.desktopmode.HandleDropZones.FloatingZone
import com.android.wm.shell.desktopmode.HandleDropZones.Target
import com.android.wm.shell.desktopmode.HandleDropZones.Zone
import com.android.wm.shell.pinnedlayer.phone.FloatingMiniState.Corner
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class HandleDropZonesTest {
    private val sizes = HandleDropZones.Sizes(corner = 176, splitEdge = 128)

    private fun pick(x: Float, y: Float, allowSplit: Boolean = true, allowMini: Boolean = true) =
        HandleDropZones.pick(x, y, WIDTH, HEIGHT, TOP, sizes, allowSplit, allowMini)

    @Test
    fun corners_pickMini() {
        assertEquals(Target(Zone.MINI, Corner.TOP_LEFT), pick(10f, 10f))
        assertEquals(Target(Zone.MINI, Corner.TOP_RIGHT), pick(2550f, 175f))
        assertEquals(Target(Zone.MINI, Corner.BOTTOM_LEFT), pick(175f, 1590f))
        assertEquals(Target(Zone.MINI, Corner.BOTTOM_RIGHT), pick(2384f, 1424f))
    }

    @Test
    fun cornerSquares_endAtCornerSize() {
        assertEquals(Zone.FULLSCREEN, pick(176f, 10f).zone)
        assertEquals(Zone.FULLSCREEN, pick(2383f, 10f).zone)
        assertEquals(Zone.SPLIT_LEFT, pick(10f, 176f).zone)
        assertEquals(Zone.SPLIT_RIGHT, pick(2550f, 1423f).zone)
    }

    @Test
    fun cornerSquares_winOverSplitAndTopBands() {
        assertEquals(Zone.MINI, pick(10f, 50f).zone)
        assertEquals(Zone.MINI, pick(2550f, 50f).zone)
        assertEquals(Zone.MINI, pick(-20f, 1500f).zone)
    }

    @Test
    fun sideBands_pickSplitBetweenCorners() {
        assertEquals(Zone.SPLIT_LEFT, pick(127f, 800f).zone)
        assertEquals(Zone.SPLIT_RIGHT, pick(2432f, 800f).zone)
        assertEquals(Zone.FLOATING, pick(128f, 800f).zone)
        assertEquals(Zone.FLOATING, pick(2431f, 800f).zone)
    }

    @Test
    fun offscreenPointer_picksSplit() {
        assertEquals(Zone.SPLIT_LEFT, pick(-20f, 800f).zone)
        assertEquals(Zone.SPLIT_RIGHT, pick(2600f, 800f).zone)
    }

    @Test
    fun topBand_picksFullscreenBetweenCorners() {
        assertEquals(Zone.FULLSCREEN, pick(1280f, 0f).zone)
        assertEquals(Zone.FULLSCREEN, pick(1280f, 99f).zone)
        assertEquals(Zone.FLOATING, pick(1280f, 100f).zone)
    }

    @Test
    fun betweenSplitBandAndCorner_belowCorner_picksFloating() {
        assertEquals(Zone.FLOATING, pick(150f, 800f).zone)
        assertEquals(Zone.FLOATING, pick(150f, 1300f).zone)
    }

    @Test
    fun center_picksFloating() {
        assertEquals(Target(Zone.FLOATING), pick(1280f, 800f))
    }

    @Test
    fun withoutSplit_sideBandsFallThrough() {
        assertEquals(Zone.FLOATING, pick(10f, 800f, allowSplit = false).zone)
        assertEquals(Zone.FLOATING, pick(-20f, 800f, allowSplit = false).zone)
        assertEquals(Zone.MINI, pick(10f, 10f, allowSplit = false).zone)
    }

    @Test
    fun withoutMini_bandsSpanDisplay() {
        assertEquals(Zone.SPLIT_LEFT, pick(10f, 10f, allowMini = false).zone)
        assertEquals(Zone.SPLIT_RIGHT, pick(2550f, 1590f, allowMini = false).zone)
        assertEquals(Zone.FULLSCREEN, pick(150f, 10f, allowMini = false).zone)
        assertEquals(Zone.FLOATING, pick(150f, 1590f, allowMini = false).zone)
    }

    @Test
    fun withoutSplitOrMini_topBandSpansDisplay() {
        assertEquals(Zone.FULLSCREEN, pick(10f, 10f, allowSplit = false, allowMini = false).zone)
        assertEquals(Zone.FLOATING, pick(10f, 800f, allowSplit = false, allowMini = false).zone)
    }

    @Test
    fun sizes_phoneDisplays_keepEveryZoneReachable() {
        // 1 px is 1 dp here, with the default 88 dp corner and 64 dp side band.
        for ((width, height) in listOf(320 to 640, 640 to 320, 360 to 800, 800 to 360)) {
            val sizes = HandleDropZones.sizes(width, height, corner = 88, splitEdge = 64)
            fun zone(x: Int, y: Int) = HandleDropZones.pick(x.toFloat(), y.toFloat(), width,
                height, PHONE_TOP, sizes, true, true).zone

            assertEquals(Zone.MINI, zone(1, 1))
            assertEquals(Zone.MINI, zone(width - 2, height - 2))
            assertEquals(Zone.SPLIT_LEFT, zone(1, height / 2))
            assertEquals(Zone.SPLIT_RIGHT, zone(width - 2, height / 2))
            assertEquals(Zone.FULLSCREEN, zone(width / 2, 1))
            assertEquals(Zone.FLOATING, zone(width / 2, height / 2))
        }
    }

    @Test
    fun sizes_smallDisplays_shrinkWithShortEdge() {
        assertEquals(HandleDropZones.Sizes(64, 45), HandleDropZones.sizes(320, 640, 88, 64))
        assertEquals(HandleDropZones.Sizes(64, 45), HandleDropZones.sizes(640, 320, 88, 64))
        assertEquals(HandleDropZones.Sizes(72, 51), HandleDropZones.sizes(360, 800, 88, 64))
        assertEquals(HandleDropZones.Sizes(72, 51), HandleDropZones.sizes(800, 360, 88, 64))
    }

    @Test
    fun sizes_largeDisplays_unchanged() {
        assertEquals(HandleDropZones.Sizes(88, 64), HandleDropZones.sizes(600, 960, 88, 64))
        assertEquals(HandleDropZones.Sizes(88, 64), HandleDropZones.sizes(711, 1138, 88, 64))
        assertEquals(HandleDropZones.Sizes(88, 64), HandleDropZones.sizes(1138, 711, 88, 64))
    }

    private fun pickFloating(handleX: Float, handleY: Float) =
        HandleDropZones.pickFloating(handleX, handleY, WIDTH, TOP, FLOATING_ZONE_WIDTH)

    @Test
    fun floating_handleInsideCentreZone_picksFullscreen() {
        assertEquals(FloatingZone.FULLSCREEN, pickFloating(1280f, 0f))
        assertEquals(FloatingZone.FULLSCREEN, pickFloating(1280f, 99f))
        assertEquals(FloatingZone.FULLSCREEN, pickFloating(1180f, 50f))
        assertEquals(FloatingZone.FULLSCREEN, pickFloating(1380f, 50f))
    }

    @Test
    fun floating_handleJustOutsideZoneWidth_staysFloating() {
        assertEquals(FloatingZone.NONE, pickFloating(1179f, 50f))
        assertEquals(FloatingZone.NONE, pickFloating(1381f, 50f))
    }

    @Test
    fun floating_handleAtTopEdge_staysFloating() {
        assertEquals(FloatingZone.NONE, pickFloating(1280f, TOP.toFloat()))
        assertEquals(FloatingZone.NONE, pickFloating(1280f, 800f))
    }

    @Test
    fun floating_wideOffCentreWindow_handleOutsideZone_staysFloating() {
        // A 1200 px wide window dragged so the pointer is at the display centre while its top
        // centre, the held handle, is 400 px to the right.
        val windowCentre = 1680f
        assertEquals(FloatingZone.NONE, pickFloating(windowCentre, 10f))
    }

    private companion object {
        const val WIDTH = 2560
        const val HEIGHT = 1600
        const val TOP = 100
        const val PHONE_TOP = 48
        const val FLOATING_ZONE_WIDTH = 200
    }
}
