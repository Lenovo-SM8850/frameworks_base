// SPDX-License-Identifier: Apache-2.0
package com.android.wm.shell.pinnedlayer.phone

import android.graphics.Rect
import android.os.IBinder
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.wm.shell.ShellTestCase
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify

@SmallTest
@RunWith(AndroidJUnit4::class)
class SidebarEdgeObserverTest : ShellTestCase() {
    private var edge: Rect? = null
    private val observer by lazy { SidebarEdgeObserver(mContext, { it.run() }) { edge = it } }
    private val bar = Rect(1100, 600, 1200, 800)

    @Test fun hiddenBarAndDeadOwnerClearTheEdge() {
        val owner = mock<IBinder>()
        observer.update(owner, bar)
        assertThat(edge).isEqualTo(bar)
        observer.update(owner, null)
        assertThat(edge).isNull()

        observer.update(owner, bar)
        val death = argumentCaptor<IBinder.DeathRecipient>()
        verify(owner, org.mockito.kotlin.times(2)).linkToDeath(death.capture(), any())
        death.lastValue.binderDied()
        assertThat(edge).isNull()
    }

    @Test fun replacedOwnerCannotClearItsSuccessor() {
        val first = mock<IBinder>()
        val second = mock<IBinder>()
        observer.update(first, Rect(0, 600, 100, 800))
        observer.update(second, bar)
        verify(first).unlinkToDeath(any(), eq(0))
        observer.update(first, null)
        assertThat(edge).isEqualTo(bar)
    }
}
