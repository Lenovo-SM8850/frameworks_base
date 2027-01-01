/*
 * SPDX-FileCopyrightText: Synkaeon
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.internal.util.synkaeon;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.SystemProperties;
import android.text.TextUtils;

/**
 * Resolves the active recents (Quickstep) provider, allowing Synkaeon's launcher picker
 * to override {@code config_recentsComponentName} with a user-selected Launcher3/Quickstep
 * package via {@link #PROP_RECENTS_COMPONENT}.
 */
public final class RecentsProviderUtils {

    /**
     * Persistent property holding the flattened {@link ComponentName} of a user-selected
     * recents/Quickstep provider, or empty to use the ROM default.
     */
    public static final String PROP_RECENTS_COMPONENT = "persist.sys.synkaeon.recents_component";

    public static final String ACTION_QUICKSTEP = "android.intent.action.QUICKSTEP_SERVICE";

    public static final String DEFAULT_RECENTS_ACTIVITY = "com.android.quickstep.RecentsActivity";

    /** Known recents activity class names exposed by supported Launcher3/Quickstep forks. */
    private static final String[] KNOWN_RECENTS_ACTIVITIES = {
        DEFAULT_RECENTS_ACTIVITY,
        "com.miui.home.recents.RecentsActivity",
    };

    private RecentsProviderUtils() {}

    /** Returns the configured override component, or {@code null} when unset or invalid. */
    @Nullable
    public static ComponentName getOverrideComponent() {
        final String raw = SystemProperties.get(PROP_RECENTS_COMPONENT, "");
        if (TextUtils.isEmpty(raw)) {
            return null;
        }
        return ComponentName.unflattenFromString(raw);
    }

    /** Returns the package name of the override component, or {@code null} when unset. */
    @Nullable
    public static String getOverridePackageName() {
        final ComponentName cn = getOverrideComponent();
        return cn != null ? cn.getPackageName() : null;
    }

    /** Returns {@code true} if {@code packageName} matches the configured override. */
    public static boolean isOverridePackage(@Nullable String packageName) {
        final String overridePkg = getOverridePackageName();
        return !TextUtils.isEmpty(overridePkg) && overridePkg.equals(packageName);
    }

    /** Returns the ROM default recents component from {@code config_recentsComponentName}. */
    @Nullable
    public static ComponentName getDefaultRecentsComponent(@NonNull Context context) {
        final String raw = context.getString(
                com.android.internal.R.string.config_recentsComponentName);
        if (TextUtils.isEmpty(raw)) {
            return null;
        }
        return ComponentName.unflattenFromString(raw);
    }

    /**
     * Returns the effective recents component, falling back to {@code config_recentsComponentName}
     * if no override is set or if the override component is missing / lacks a Quickstep service.
     */
    @Nullable
    public static ComponentName getEffectiveRecentsComponent(@NonNull Context context) {
        final ComponentName override = getOverrideComponent();
        if (override != null && isValidQuickstepComponent(context, override)) {
            return override;
        }
        return getDefaultRecentsComponent(context);
    }

    /** Returns {@code true} when an installed override component is actively replacing stock. */
    public static boolean isOverrideActive(@NonNull Context context) {
        final ComponentName override = getOverrideComponent();
        return override != null && isValidQuickstepComponent(context, override);
    }

    /**
     * Resolves a supported Quickstep recents activity component for {@code packageName}, or
     * returns {@code null} if the package lacks both a known recents activity and
     * {@link #ACTION_QUICKSTEP}.
     */
    @Nullable
    public static ComponentName resolveRecentsComponent(@NonNull Context context,
            @NonNull String packageName) {
        if (TextUtils.isEmpty(packageName)) {
            return null;
        }
        for (String activityClass : KNOWN_RECENTS_ACTIVITIES) {
            final ComponentName candidate = new ComponentName(packageName, activityClass);
            if (isValidQuickstepComponent(context, candidate)) {
                return candidate;
            }
        }
        return null;
    }

    /**
     * Returns whether {@code component} exists and its package exposes {@link #ACTION_QUICKSTEP}.
     */
    public static boolean isValidQuickstepComponent(@NonNull Context context,
            @NonNull ComponentName component) {
        final PackageManager pm = context.getPackageManager();
        final int flags = PackageManager.MATCH_DISABLED_COMPONENTS
                | PackageManager.MATCH_DIRECT_BOOT_AWARE
                | PackageManager.MATCH_DIRECT_BOOT_UNAWARE;
        try {
            pm.getActivityInfo(component, flags);
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
        final Intent intent = new Intent(ACTION_QUICKSTEP).setPackage(component.getPackageName());
        final ResolveInfo ri = pm.resolveService(intent, flags);
        return ri != null;
    }

    /**
     * Returns the Quickstep service resolve flags for {@code packageName}. Non-system override
     * packages are resolved without {@link PackageManager#MATCH_SYSTEM_ONLY}.
     */
    public static int getQuickstepResolveFlags(@Nullable String packageName) {
        return isOverridePackage(packageName) ? 0 : PackageManager.MATCH_SYSTEM_ONLY;
    }
}
