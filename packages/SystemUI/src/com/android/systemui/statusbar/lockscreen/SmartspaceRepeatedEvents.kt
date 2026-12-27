/*
 * SPDX-FileCopyrightText: Evolution X
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.lockscreen

import android.app.smartspace.SmartspaceTarget

/** The date in the ID of one occurrence of an event, before the mark of a card for the AOD. */
private val OCCURRENCE = Regex("""_\d{8}(T\d{6}Z?)?(?=(_aod)?$)""")

/** The screens that a card is for: the lock screen, the AOD or, without it, both. */
private const val SCREEN_EXTRA = "SCREEN_EXTRA"

/**
 * Keeps the occurrence that ends next after [now] of an event that repeats. The provider sends a
 * card for each of its next dates, and they all look the same. The lock screen and the AOD can have
 * their own cards.
 */
internal fun List<SmartspaceTarget>.withoutRepeatedEvents(now: Long): List<SmartspaceTarget> =
    groupBy { target ->
            val id = target.smartspaceTargetId
            val event =
                if (target.featureType == SmartspaceTarget.FEATURE_CALENDAR) {
                    id.replace(OCCURRENCE, "")
                } else {
                    id
                }
            Triple(target.userHandle, event, target.baseAction?.extras?.getInt(SCREEN_EXTRA) ?: 0)
        }
        .values
        .map { occurrences ->
            // An occurrence that is over, or has no end, comes last.
            occurrences.minBy { if (it.expiryTimeMillis > now) it.expiryTimeMillis else Long.MAX_VALUE }
        }
