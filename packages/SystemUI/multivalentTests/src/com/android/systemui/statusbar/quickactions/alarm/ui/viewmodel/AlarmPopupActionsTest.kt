// SPDX-License-Identifier: Apache-2.0

package com.android.systemui.statusbar.quickactions.alarm.ui.viewmodel

import android.app.Notification
import android.app.PendingIntent
import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class AlarmPopupActionsTest : SysuiTestCase() {
    private fun pending(id: Int) =
        PendingIntent.getBroadcast(
            context,
            id,
            Intent("alarm.test").setPackage(context.packageName),
            PendingIntent.FLAG_IMMUTABLE,
        )

    @Test
    fun dismissBeforeUnrecognizedAction_doesNotBecomeSnooze() {
        val dismiss =
            Notification.Action.Builder(null, "A", pending(1))
                .setSemanticAction(Notification.Action.SEMANTIC_ACTION_DELETE)
                .build()
        val notification = Notification().apply {
            category = Notification.CATEGORY_ALARM
            actions = arrayOf(dismiss, Notification.Action.Builder(null, "B", pending(2)).build())
        }

        val result = notification.alarmPopupActions { null }
        assertThat(result.snooze).isNull()
        assertThat(result.dismiss).isSameInstanceAs(dismiss)
    }

    @Test
    fun deskClockCategories_identifyBothActionsRegardlessOfLabelOrOrder() {
        val dismiss = Notification.Action.Builder(null, "A", pending(1)).build()
        val snooze = Notification.Action.Builder(null, "B", pending(2)).build()
        val notification = Notification().apply { actions = arrayOf(dismiss, snooze) }

        val result = notification.alarmPopupActions {
            Intent("change_state").addCategory(
                if (it == dismiss.actionIntent) "DISMISS_TAG" else "SNOOZE_TAG"
            )
        }
        assertThat(result.snooze).isEqualTo(snooze.actionIntent)
        assertThat(result.dismiss).isSameInstanceAs(dismiss)
    }

    @Test
    fun deskClockStateChanges_identifyBothActionsOfARingingAlarm() {
        val snooze = Notification.Action.Builder(null, "A", pending(1)).build()
        val dismiss = Notification.Action.Builder(null, "B", pending(2)).build()
        val notification = Notification().apply { actions = arrayOf(snooze, dismiss) }

        val result = notification.alarmPopupActions {
            val state = if (it == snooze.actionIntent) "SNOOZED" else "DISMISSED"
            Intent("com.android.deskclock.action.SET_INSTANCE_STATE")
                .addCategory("com.android.deskclock.category.from.FIRING.to.$state")
        }
        assertThat(result.snooze).isEqualTo(snooze.actionIntent)
        assertThat(result.dismiss).isSameInstanceAs(dismiss)
    }

    @Test
    fun comingUpAlarm_hasNoDismissAction() {
        val notification = Notification().apply {
            actions = arrayOf(Notification.Action.Builder(null, "Dismiss", pending(1)).build())
        }

        val result = notification.alarmPopupActions {
            Intent("com.android.deskclock.action.SET_INSTANCE_STATE")
                .addCategory("com.android.deskclock.category.from.HIGH_NOTIFICATION.to.PREDISMISSED")
        }
        assertThat(result.snooze).isNull()
        assertThat(result.dismiss).isNull()
    }

    @Test
    fun unrelatedAction_doesNotBecomeDismiss() {
        val notification = Notification().apply {
            actions = arrayOf(Notification.Action.Builder(null, "A", pending(1)).build())
        }

        val result = notification.alarmPopupActions { Intent("sample.stopwatch.OPEN") }
        assertThat(result.snooze).isNull()
        assertThat(result.dismiss).isNull()
    }

    @Test
    fun sameIntentForBothRoles_isIgnored() {
        val pi = pending(1)
        val notification = Notification().apply {
            actions = arrayOf(
                Notification.Action.Builder(null, "Snooze", pi).build(),
                Notification.Action.Builder(null, "Dismiss", pi).build(),
            )
        }

        val result = notification.alarmPopupActions { null }
        assertThat(result.snooze).isNull()
        assertThat(result.dismiss).isNull()
    }
}
