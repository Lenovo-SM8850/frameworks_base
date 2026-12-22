// SPDX-License-Identifier: Apache-2.0

package com.android.wm.shell.shared.sidebar

/** Signature-protected, ordered query; an unavailable Shell preserves floating-tap behavior. */
object SidebarLaunchPolicy {
    const val EXTRA_DISPLAY_ID = "com.android.wm.shell.extra.DISPLAY_ID"
    const val ACTION_QUERY_HOME = "com.android.wm.shell.action.QUERY_HOME_FOR_SIDEBAR"

    const val SIDEBAR_PACKAGE = "com.libremobileos.sidebar"
    /** Sent to Shell whenever the edge bar moves, or without [EXTRA_EDGE_BOUNDS] once it hides. */
    const val ACTION_EDGE_CHANGED = "com.android.wm.shell.action.SIDEBAR_EDGE_CHANGED"
    /** Sent by Shell when it starts, to have the current edge bar reported again. */
    const val ACTION_REQUEST_EDGE = "com.android.wm.shell.action.REQUEST_SIDEBAR_EDGE"
    /** Bounds of the edge bar as a Rect in display coordinates. */
    const val EXTRA_EDGE_BOUNDS = "com.android.wm.shell.extra.SIDEBAR_EDGE_BOUNDS"
    /** Binder that lives as long as the reporting process. */
    const val EXTRA_EDGE_OWNER = "com.android.wm.shell.extra.SIDEBAR_EDGE_OWNER"
}
