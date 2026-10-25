// SPDX-License-Identifier: Apache-2.0

package com.android.systemui.qs.tiles

import android.hardware.display.DisplayManager
import android.os.Handler
import android.provider.Settings
import android.testing.TestableLooper
import android.view.Display
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.internal.logging.MetricsLogger
import com.android.systemui.SysuiTestCase
import com.android.systemui.classifier.FalsingManagerFake
import com.android.systemui.plugins.ActivityStarter
import com.android.systemui.plugins.statusbar.StatusBarStateController
import com.android.systemui.qs.QSHost
import com.android.systemui.qs.QsEventLogger
import com.android.systemui.qs.logging.QSLogger
import com.android.wm.shell.desktopmode.api.DesktopMode
import com.google.common.truth.Truth.assertThat
import java.util.Optional
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
@TestableLooper.RunWithLooper(setAsMainLooper = true)
class DesktopModeTileTest : SysuiTestCase() {

    private val qsHost = mock<QSHost>()
    private val desktopMode = mock<DesktopMode>()
    private val displayManager = mock<DisplayManager>()

    private lateinit var testableLooper: TestableLooper
    private lateinit var tile: DesktopModeTile

    @Before
    fun setUp() {
        testableLooper = TestableLooper.get(this)
        whenever(qsHost.context).thenReturn(mContext)

        tile =
            DesktopModeTile(
                qsHost,
                mock<QsEventLogger>(),
                testableLooper.looper,
                Handler(testableLooper.looper),
                FalsingManagerFake(),
                mock<MetricsLogger>(),
                mock<StatusBarStateController>(),
                mock<ActivityStarter>(),
                mock<QSLogger>(),
                Optional.of(desktopMode),
                displayManager,
            )
        tile.initialize()
        testableLooper.processAllMessages()
    }

    @After
    fun tearDown() {
        tile.destroy()
        testableLooper.processAllMessages()
    }

    @Test
    fun longClick_noOtherDisplay_opensDisplaySettings() {
        setDisplays(display(Display.TYPE_INTERNAL))

        assertThat(tile.getLongClickIntent().action).isEqualTo(Settings.ACTION_DISPLAY_SETTINGS)
    }

    @Test
    fun longClick_externalDisplay_opensConnectedDevices() {
        whenever(desktopMode.isDesktopModeSupportedOnDisplay(EXTERNAL_ID)).thenReturn(true)
        setDisplays(
            display(Display.TYPE_INTERNAL),
            display(Display.TYPE_EXTERNAL),
        )

        assertThat(tile.getLongClickIntent().action).isEqualTo(CONNECTED_DEVICES)
    }

    @Test
    fun longClick_mirroredExternalDisplay_opensConnectedDevices() {
        // A mirroring display does not host desktop mode.
        whenever(desktopMode.isDesktopModeSupportedOnDisplay(EXTERNAL_ID)).thenReturn(false)
        setDisplays(
            display(Display.TYPE_INTERNAL),
            display(Display.TYPE_EXTERNAL),
        )

        assertThat(tile.getLongClickIntent().action).isEqualTo(CONNECTED_DEVICES)
    }

    @Test
    fun longClick_virtualDisplay_opensDisplaySettings() {
        setDisplays(
            display(Display.TYPE_INTERNAL),
            display(Display.TYPE_VIRTUAL),
        )

        assertThat(tile.getLongClickIntent().action).isEqualTo(Settings.ACTION_DISPLAY_SETTINGS)
    }

    private fun display(type: Int): Display {
        val display = mock<Display>()
        whenever(display.type).thenReturn(type)
        return display
    }

    private fun setDisplays(vararg displays: Display) {
        whenever(displayManager.displays).thenReturn(arrayOf(*displays))
    }

    private companion object {
        const val EXTERNAL_ID = 2
        const val CONNECTED_DEVICES = "android.settings.CONNECTED_DEVICES"
    }
}
