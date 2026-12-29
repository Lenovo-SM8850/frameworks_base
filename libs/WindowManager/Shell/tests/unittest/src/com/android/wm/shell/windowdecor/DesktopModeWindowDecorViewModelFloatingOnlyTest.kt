// SPDX-License-Identifier: Apache-2.0
package com.android.wm.shell.windowdecor

import android.platform.test.annotations.EnableFlags
import android.testing.AndroidTestingRunner
import android.testing.TestableLooper.RunWithLooper
import androidx.test.filters.SmallTest
import com.android.dx.mockito.inline.extended.ExtendedMockito.mockitoSession
import com.android.window.flags.Flags
import com.android.wm.shell.windowdecor.dragresize.DragPositioningCallbackUtility
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.quality.Strictness

/**
 * Tests of [DesktopModeWindowDecorViewModel] on a device with floating windows only.
 *
 * Usage: atest WMShellUnitTests:DesktopModeWindowDecorViewModelFloatingOnlyTest
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@SmallTest
@RunWith(AndroidTestingRunner::class)
@RunWithLooper
class DesktopModeWindowDecorViewModelFloatingOnlyTest : DesktopModeWindowDecorViewModelTestsBase() {
    @Before
    fun setUp() {
        mockitoSession =
            mockitoSession()
                .strictness(Strictness.LENIENT)
                .spyStatic(DragPositioningCallbackUtility::class.java)
                .startMocking()
        desktopState.canEnterDesktopMode = false
        desktopState.floatingWindowSupported = true
        setUpCommon()
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DESKTOP_WINDOWING_APP_HANDLE_EDUCATION)
    fun init_registersNothingForTheAppHandle() {
        verify(mockAppHandleEducationController, never())
            .setAppHandleEducationTooltipCallbacks(any(), any())
        // Only the app handle mode observer follows the user.
        verify(mockShellController, never()).addUserChangeListener(any())
    }
}
