/*
 * SPDX-FileCopyrightText: Evolution X
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.lockscreen

import android.app.smartspace.SmartspaceAction
import android.app.smartspace.SmartspaceTarget
import android.content.ComponentName
import android.os.Bundle
import android.os.UserHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class SmartspaceRepeatedEventsTest : SysuiTestCase() {
    @Test
    fun repeatedEvent_keepsTheNextOccurrenceForEachScreen() {
        val targets =
            listOf(
                target("event_20270218T070000Z", expiry = NOW + 30),
                target("event_20270218T070000Z_aod", expiry = NOW + 30),
                target("event_20270126T070000Z", expiry = NOW + 10),
                target("event_20270126T070000Z_aod", expiry = NOW + 10),
            )

        assertThat(targets.withoutRepeatedEvents(NOW))
            .containsExactly(targets[2], targets[3])
            .inOrder()
    }

    @Test
    fun repeatedEvent_skipsAnOccurrenceThatIsOver() {
        val targets =
            listOf(
                target("event_20270126T070000Z", expiry = NOW - 10),
                target("event_20270218T070000Z", expiry = NOW + 30),
            )

        assertThat(targets.withoutRepeatedEvents(NOW)).containsExactly(targets[1])
    }

    @Test
    fun repeatedEvent_keepsACardForEachScreen() {
        val targets =
            listOf(
                target("event_20270126T070000Z", expiry = NOW + 10, screen = 1),
                target("event_20270218T070000Z", expiry = NOW + 30, screen = 2),
            )

        assertThat(targets.withoutRepeatedEvents(NOW)).isEqualTo(targets)
    }

    @Test
    fun otherEvents_areKept() {
        val targets =
            listOf(
                target("event_20270218T070000Z"),
                target("other_20270218T070000Z"),
                target("single"),
                target("event_20270126T070000Z", type = SmartspaceTarget.FEATURE_REMINDER),
            )

        assertThat(targets.withoutRepeatedEvents(NOW)).isEqualTo(targets)
    }

    private fun target(
        id: String,
        expiry: Long = 0,
        type: Int = SmartspaceTarget.FEATURE_CALENDAR,
        screen: Int? = null,
    ): SmartspaceTarget =
        SmartspaceTarget.Builder(id, ComponentName("package", "class"), UserHandle.of(0))
            .setFeatureType(type)
            .setExpiryTimeMillis(expiry)
            .apply {
                if (screen != null) {
                    val extras = Bundle().apply { putInt("SCREEN_EXTRA", screen) }
                    setBaseAction(SmartspaceAction.Builder("", "").setExtras(extras).build())
                }
            }
            .build()

    private companion object {
        const val NOW = 1000L
    }
}
