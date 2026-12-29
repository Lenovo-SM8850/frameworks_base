// SPDX-License-Identifier: Apache-2.0

package com.android.wm.shell.dagger

import android.testing.AndroidTestingRunner
import androidx.test.filters.SmallTest
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.TestShellExecutor
import com.android.wm.shell.common.suppliers.TransactionSupplier
import com.android.wm.shell.desktopmode.DesktopTasksController
import com.android.wm.shell.desktopmode.DesktopUserRepositories
import com.android.wm.shell.freeform.FreeformComponents
import com.android.wm.shell.shared.desktopmode.FakeDesktopConfig
import com.android.wm.shell.shared.desktopmode.FakeDesktopState
import com.android.wm.shell.sysui.ShellInit
import com.android.wm.shell.windowdecor.CaptionWindowDecorViewModel
import com.android.wm.shell.windowdecor.DesktopModeWindowDecorViewModel
import com.android.wm.shell.windowdecor.FloatingRoutingWindowDecorViewModel
import com.android.wm.shell.windowdecor.WindowDecorViewModel
import com.google.common.truth.Truth.assertThat
import dagger.Lazy
import java.util.Optional
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock

/** Tests which components exist for desktop mode, the app handle and floating windows. */
@SmallTest
@RunWith(AndroidTestingRunner::class)
class FloatingWindowComponentsTest : ShellTestCase() {
    private val desktopState = FakeDesktopState()
    private val viewModel = mock<DesktopModeWindowDecorViewModel>()
    private val controller = mock<DesktopTasksController>()
    private val repositories = mock<DesktopUserRepositories>()
    private val freeformComponents =
        FreeformComponents(mock(), Optional.empty(), Optional.empty(), Optional.empty())

    @Test
    fun desktop_everythingIsPublic() {
        desktopState.canEnterDesktopMode = true

        assertDesktopComponentsPresent()
    }

    @Test
    fun appHandleOnly_everythingIsPublic() {
        desktopState.overridesShowAppHandle = true

        assertDesktopComponentsPresent()
    }

    @Test
    fun appHandleWithFloatingWindows_everythingIsPublic() {
        desktopState.overridesShowAppHandle = true
        desktopState.floatingWindowSupported = true

        assertDesktopComponentsPresent()
    }

    @Test
    fun floatingOnly_routesDecorationsAndKeepsDesktopComponentsAbsent() {
        desktopState.floatingWindowSupported = true

        assertThat(WMShellModule.requiresDesktopModeWindowDecorViewModel(desktopState)).isTrue()
        assertThat(publicFreeformComponents().isPresent).isTrue()
        assertDesktopComponentsAbsent()
        assertThat(windowDecorViewModel())
            .isInstanceOf(FloatingRoutingWindowDecorViewModel::class.java)
    }

    @Test
    fun nothingSupported_onlyCaptionViewModel() {
        assertThat(WMShellModule.requiresDesktopModeWindowDecorViewModel(desktopState)).isFalse()
        assertThat(publicFreeformComponents().isPresent).isFalse()
        assertDesktopComponentsAbsent()
        assertThat(windowDecorViewModel()).isInstanceOf(CaptionWindowDecorViewModel::class.java)
    }

    private fun assertDesktopComponentsPresent() {
        assertThat(WMShellModule.requiresDesktopModeWindowDecorViewModel(desktopState)).isTrue()
        assertThat(publicFreeformComponents().isPresent).isTrue()
        assertThat(publicViewModel().isPresent).isTrue()
        assertThat(publicController().isPresent).isTrue()
        assertThat(publicRepositories().isPresent).isTrue()
        assertThat(windowDecorViewModel()).isSameInstanceAs(viewModel)
    }

    private fun assertDesktopComponentsAbsent() {
        assertThat(publicViewModel().isPresent).isFalse()
        assertThat(publicController().isPresent).isFalse()
        assertThat(publicRepositories().isPresent).isFalse()
    }

    private fun publicFreeformComponents(): Optional<FreeformComponents> =
        WMShellBaseModule.provideFreeformComponents(Optional.of(freeformComponents), desktopState)

    private fun publicController(): Optional<DesktopTasksController> =
        WMShellBaseModule.providesDesktopTasksController(
            desktopState,
            Optional.of(Lazy { controller }),
        )

    private fun publicRepositories(): Optional<DesktopUserRepositories> =
        WMShellBaseModule.provideDesktopUserRepositories(
            desktopState,
            Optional.of(Lazy { repositories }),
        )

    private fun privateViewModel(): Optional<DesktopModeWindowDecorViewModel> =
        Optional.of(viewModel).filter {
            WMShellModule.requiresDesktopModeWindowDecorViewModel(desktopState)
        }

    private fun publicViewModel(): Optional<DesktopModeWindowDecorViewModel> =
        WMShellModule.provideDesktopModeWindowDecorViewModel(desktopState, privateViewModel())

    private fun windowDecorViewModel(): WindowDecorViewModel =
        WMShellModule.provideWindowDecorViewModel(
            mContext,
            TestShellExecutor(),
            /* mainHandler= */ mock(),
            /* mainChoreographer= */ mock(),
            /* bgExecutor= */ TestShellExecutor(),
            ShellInit(TestShellExecutor()),
            /* windowManager= */ mock(),
            /* taskOrganizer= */ mock(),
            /* displayController= */ mock(),
            /* syncQueue= */ mock(),
            /* transitions= */ mock(),
            /* rootTaskDisplayAreaOrganizer= */ mock(),
            /* focusTransitionObserver= */ mock(),
            /* windowDecorViewHostSupplier= */ mock(),
            publicViewModel(),
            desktopState,
            FakeDesktopConfig(),
            /* interactionJankMonitor= */ mock(),
            privateViewModel(),
            Lazy { controller },
            TransactionSupplier(),
        )
}
