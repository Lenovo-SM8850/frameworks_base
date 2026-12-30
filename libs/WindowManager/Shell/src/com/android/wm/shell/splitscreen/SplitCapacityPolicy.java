// SPDX-License-Identifier: Apache-2.0

package com.android.wm.shell.splitscreen;

import android.app.ActivityTaskManager;
import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.os.Build;
import android.os.SystemProperties;
import android.view.Display;

import com.android.wm.shell.R;
import com.android.wm.shell.common.DisplayController;
import com.android.wm.shell.common.split.SplitScreenUtils;

/** Display-scoped eligibility for multi-app split, independent of active split-cell bounds. */
public final class SplitCapacityPolicy {
    private SplitCapacityPolicy() {}

    /** Reads the unsplit display context on every query, including after configuration changes. */
    public static int getSplitCapacity(DisplayController displays, int displayId) {
        // Multi-app split stays on the default display.
        if (displayId != Display.DEFAULT_DISPLAY) {
            return 2;
        }
        final Context displayContext = displays.getDisplayContext(displayId);
        if (displayContext == null) {
            return 2;
        }
        final Resources resources = displayContext.getResources();
        return getSplitCapacity(resources.getConfiguration(),
                resources.getBoolean(R.bool.config_enableMultiAppSplitOnSmallScreens),
                resources.getBoolean(R.bool.config_enableMultiAppSplit)
                        || (Build.IS_DEBUGGABLE && SystemProperties.getBoolean(
                                "persist.wm.debug.multi_split", false)),
                ActivityTaskManager.supportsSplitScreenMultiWindow(displayContext));
    }

    /** A large screen follows the capability. A smaller one also needs its own config. */
    public static int getSplitCapacity(Configuration unsplitConfiguration,
            boolean smallScreensAllowed, boolean multiAppSplitEnabled, boolean splitSupported) {
        return multiAppSplitEnabled && splitSupported && (smallScreensAllowed
                || SplitScreenUtils.isLargeScreen(unsplitConfiguration)) ? 4 : 2;
    }

    /** Whether a display below the large screen size may show more than two apps too. */
    public static boolean isAllowedOnSmallScreens(DisplayController displays, int displayId) {
        final Context displayContext = displays.getDisplayContext(displayId);
        return displayContext != null && displayContext.getResources().getBoolean(
                R.bool.config_enableMultiAppSplitOnSmallScreens);
    }
}
