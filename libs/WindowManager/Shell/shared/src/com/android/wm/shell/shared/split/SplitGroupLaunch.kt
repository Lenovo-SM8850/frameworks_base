// SPDX-FileCopyrightText: Evolution X
// SPDX-License-Identifier: Apache-2.0

package com.android.wm.shell.shared.split

import android.app.ActivityTaskManager.INVALID_TASK_ID
import android.app.PendingIntent
import android.content.Intent
import android.os.Parcelable
import kotlinx.parcelize.Parcelize

@Parcelize
data class SplitGroupLaunch(val shape: Int, val members: List<Member>) : Parcelable {
    @Parcelize
    data class Member @JvmOverloads constructor(
        val pendingIntent: PendingIntent,
        val fillInIntent: Intent?,
        val userId: Int,
        val taskId: Int = INVALID_TASK_ID,
    ) : Parcelable

    val secondIndex: Int get() = if (shape == FIRST_HALF_SPLIT || shape == FOUR) 2 else 1

    fun isValid(): Boolean = when (shape) {
        FIRST_HALF_SPLIT, SECOND_HALF_SPLIT, THREE_COLUMNS -> members.size == 3
        FOUR -> members.size == 4
        else -> false
    }

    companion object {
        const val FIRST_HALF_SPLIT = 0
        const val SECOND_HALF_SPLIT = 1
        const val THREE_COLUMNS = 2
        const val FOUR = 3
    }
}
