/*
 * Copyright (C) 2025 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.server.wm;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.mock;

import android.content.Context;
import android.content.res.Resources;
import android.hardware.display.DisplayManagerInternal;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.SetFlagsRule;
import android.view.Display;
import android.view.DisplayInfo;

import androidx.test.filters.SmallTest;
import androidx.test.platform.app.InstrumentationRegistry;

import com.android.internal.R;
import com.android.server.LocalServices;
import com.android.window.flags.Flags;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;

import java.lang.reflect.Field;

/**
 * Test class for {@link DesktopModeHelper}.
 */
@SmallTest
@Presubmit
public class DesktopModeHelperTest {
    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private Context mContext;
    private Context mMockContext;
    private Resources mMockResources;

    @Before
    public void setUp() throws Exception {
        mContext = InstrumentationRegistry.getInstrumentation().getTargetContext();

        mMockContext = mock(Context.class);
        mMockResources = mock(Resources.class);

        doReturn(mMockResources).when(mMockContext).getResources();
        doReturn(false).when(mMockResources).getBoolean(eq(R.bool.config_isDesktopModeSupported));
        doReturn(false).when(mMockResources).getBoolean(
                eq(R.bool.config_isDesktopModeDevOptionSupported));
        doReturn(mContext.getContentResolver()).when(mMockContext).getContentResolver();
        resetEnforceDeviceRestriction();
    }

    @After
    public void tearDown() throws Exception {
        resetEnforceDeviceRestriction();
        LocalServices.removeServiceForTest(DisplayManagerInternal.class);
    }

    @DisableFlags({Flags.FLAG_ENABLE_DESKTOP_WINDOWING_MODE,
            Flags.FLAG_ENABLE_DESKTOP_MODE_THROUGH_DEV_OPTION})
    @Test
    public void canEnterDesktopMode_DWFlagDisabled_configsOff_returnsFalse() {
        assertThat(DesktopModeHelper.canEnterDesktopMode(mMockContext)).isFalse();
    }

    @DisableFlags({Flags.FLAG_ENABLE_DESKTOP_WINDOWING_MODE,
            Flags.FLAG_ENABLE_DESKTOP_MODE_THROUGH_DEV_OPTION})
    @Test
    public void canEnterDesktopMode_DWFlagDisabled_configsOn_disableDeviceCheck_returnsFalse()
            throws Exception {
        doReturn(true).when(mMockResources).getBoolean(eq(R.bool.config_isDesktopModeSupported));
        doReturn(true).when(mMockResources).getBoolean(eq(R.bool.config_canInternalDisplayHostDesktops));
        doReturn(true).when(mMockResources).getBoolean(
                eq(R.bool.config_isDesktopModeDevOptionSupported));
        disableEnforceDeviceRestriction();

        assertThat(DesktopModeHelper.canEnterDesktopMode(mMockContext)).isFalse();
    }

    @DisableFlags({Flags.FLAG_ENABLE_DESKTOP_WINDOWING_MODE,
            Flags.FLAG_ENABLE_DESKTOP_MODE_THROUGH_DEV_OPTION})
    @Test
    public void canEnterDesktopMode_DWFlagDisabled_configDevOptionOn_returnsFalse() {
        doReturn(true).when(mMockResources).getBoolean(
                eq(R.bool.config_isDesktopModeDevOptionSupported));

        assertThat(DesktopModeHelper.canEnterDesktopMode(mMockContext)).isFalse();
    }

    @DisableFlags({Flags.FLAG_ENABLE_DESKTOP_WINDOWING_MODE,
            Flags.FLAG_ENABLE_DESKTOP_MODE_THROUGH_DEV_OPTION})
    @Test
    public void canEnterDesktopMode_DWFlagDisabled_configDevOptionOn_returnFalse()
            throws Exception {
        doReturn(true).when(mMockResources).getBoolean(
                eq(R.bool.config_isDesktopModeDevOptionSupported));

        assertThat(DesktopModeHelper.canEnterDesktopMode(mMockContext)).isFalse();
    }

    @DisableFlags(Flags.FLAG_ENABLE_DESKTOP_MODE_THROUGH_DEV_OPTION)
    @EnableFlags(Flags.FLAG_ENABLE_DESKTOP_WINDOWING_MODE)
    @Test
    public void canEnterDesktopMode_DWFlagEnabled_configsOff_returnsFalse() {
        assertThat(DesktopModeHelper.canEnterDesktopMode(mMockContext)).isFalse();
    }

    @DisableFlags(Flags.FLAG_ENABLE_DESKTOP_MODE_THROUGH_DEV_OPTION)
    @EnableFlags(Flags.FLAG_ENABLE_DESKTOP_WINDOWING_MODE)
    @Test
    public void canEnterDesktopMode_DWFlagEnabled_configDesktopModeOff_returnsFalse() {
        doReturn(true).when(mMockResources).getBoolean(
                eq(R.bool.config_isDesktopModeDevOptionSupported));

        assertThat(DesktopModeHelper.canEnterDesktopMode(mMockContext)).isFalse();
    }

    @DisableFlags(Flags.FLAG_ENABLE_DESKTOP_MODE_THROUGH_DEV_OPTION)
    @EnableFlags(Flags.FLAG_ENABLE_DESKTOP_WINDOWING_MODE)
    @Test
    public void canEnterDesktopMode_DWFlagEnabled_configDesktopModeOn_returnsTrue() {
        doReturn(true).when(mMockResources).getBoolean(eq(R.bool.config_isDesktopModeSupported));
        doReturn(true).when(mMockResources).getBoolean(eq(R.bool.config_canInternalDisplayHostDesktops));

        assertThat(DesktopModeHelper.canEnterDesktopMode(mMockContext)).isTrue();
    }

    @DisableFlags(Flags.FLAG_ENABLE_DESKTOP_MODE_THROUGH_DEV_OPTION)
    @EnableFlags(Flags.FLAG_ENABLE_DESKTOP_WINDOWING_MODE)
    @Test
    public void canEnterDesktopMode_DWFlagEnabled_configsOff_disableDeviceRestrictions_returnsTrue()
            throws Exception {
        disableEnforceDeviceRestriction();

        assertThat(DesktopModeHelper.canEnterDesktopMode(mMockContext)).isTrue();
    }

    @DisableFlags(Flags.FLAG_ENABLE_DESKTOP_MODE_THROUGH_DEV_OPTION)
    @EnableFlags(Flags.FLAG_ENABLE_DESKTOP_WINDOWING_MODE)
    @Test
    public void canEnterDesktopMode_DWFlagEnabled_configDevOptionOn_returnsFalse()
            throws Exception {
        doReturn(true).when(mMockResources).getBoolean(
                eq(R.bool.config_isDesktopModeDevOptionSupported)
        );

        assertThat(DesktopModeHelper.canEnterDesktopMode(mMockContext)).isFalse();
    }

    @Test
    public void isDeviceEligibleForDesktopMode_configDEModeOnAndIntDispHostsDesktop_returnsTrue() {
        doReturn(true).when(mMockResources).getBoolean(eq(R.bool.config_isDesktopModeSupported));
        doReturn(true).when(mMockResources)
                .getBoolean(eq(R.bool.config_canInternalDisplayHostDesktops));

        assertThat(DesktopModeHelper.isDeviceEligibleForDesktopMode(mMockContext)).isTrue();
    }

    @DisableFlags(Flags.FLAG_ENABLE_PROJECTED_DISPLAY_DESKTOP_MODE)
    @Test
    public void isDeviceEligibleForDesktopMode_configDEModeOffAndIntDispHostsDesktop_returnsTrue() {
        doReturn(true).when(mMockResources).getBoolean(eq(R.bool.config_isDesktopModeSupported));
        doReturn(false).when(mMockResources)
                .getBoolean(eq(R.bool.config_canInternalDisplayHostDesktops));

        assertThat(DesktopModeHelper.isDeviceEligibleForDesktopMode(mMockContext)).isTrue();
    }

    @Test
    public void isDeviceEligibleForDesktopMode_configDEModeOnAndIntDispHostsDesktopOff_returnsFalse() {
        doReturn(false).when(mMockResources).getBoolean(eq(R.bool.config_isDesktopModeSupported));
        doReturn(true).when(mMockResources).getBoolean(eq(R.bool.config_canInternalDisplayHostDesktops));

        assertThat(DesktopModeHelper.isDeviceEligibleForDesktopMode(mMockContext)).isFalse();
    }

    @DisableFlags(Flags.FLAG_ENABLE_DESKTOP_MODE_THROUGH_DEV_OPTION)
    @Test
    public void isDeviceEligibleForDesktopMode_supportFlagOff_returnsFalse() {
        assertThat(DesktopModeHelper.isDeviceEligibleForDesktopMode(mMockContext)).isFalse();
    }

    @EnableFlags(Flags.FLAG_ENABLE_DESKTOP_MODE_THROUGH_DEV_OPTION)
    @Test
    public void isDeviceEligibleForDesktopMode_supportFlagOn_returnsFalse() {
        assertThat(DesktopModeHelper.isDeviceEligibleForDesktopMode(mMockContext)).isFalse();
    }

    @EnableFlags(Flags.FLAG_ENABLE_DESKTOP_MODE_THROUGH_DEV_OPTION)
    @Test
    public void isDeviceEligibleForDesktopMode_supportFlagOn_configDevOptModeOn_returnsTrue() {
        doReturn(true).when(mMockResources).getBoolean(
                eq(R.bool.config_isDesktopModeDevOptionSupported)
        );

        assertThat(DesktopModeHelper.isDeviceEligibleForDesktopMode(mMockContext)).isTrue();
    }

    @Test
    public void internalDisplay360dp_cannotHostDesktops() {
        setUpInternalDisplay(/* widthPx= */ 1080, /* heightPx= */ 2400, /* densityDpi= */ 480);

        assertThat(DesktopModeHelper.isDesktopModeSupportedOnInternalDisplay(mMockContext))
                .isFalse();
    }

    @Test
    public void internalDisplay599dp_cannotHostDesktops() {
        setUpInternalDisplay(/* widthPx= */ 2000, /* heightPx= */ 1198, /* densityDpi= */ 320);

        assertThat(DesktopModeHelper.isDesktopModeSupportedOnInternalDisplay(mMockContext))
                .isFalse();
    }

    @Test
    public void internalDisplay600dp_canHostDesktops() {
        setUpInternalDisplay(/* widthPx= */ 2000, /* heightPx= */ 1200, /* densityDpi= */ 320);

        assertThat(DesktopModeHelper.isDesktopModeSupportedOnInternalDisplay(mMockContext))
                .isTrue();
    }

    @Test
    public void internalDisplay711dp_canHostDesktops() {
        setUpInternalDisplay(/* widthPx= */ 1600, /* heightPx= */ 2560, /* densityDpi= */ 360);

        assertThat(DesktopModeHelper.isDesktopModeSupportedOnInternalDisplay(mMockContext))
                .isTrue();
    }

    @DisableFlags(Flags.FLAG_ENABLE_DESKTOP_MODE_THROUGH_DEV_OPTION)
    @EnableFlags(Flags.FLAG_ENABLE_DESKTOP_WINDOWING_MODE)
    @Test
    public void phone_keepsDeviceWideDesktopSupport() {
        setUpInternalDisplay(/* widthPx= */ 1080, /* heightPx= */ 2400, /* densityDpi= */ 480);
        doReturn(true).when(mMockResources).getBoolean(eq(R.bool.config_isDesktopModeSupported));

        assertThat(DesktopModeHelper.canEnterDesktopMode(mMockContext)).isTrue();
        assertThat(DesktopModeHelper.canInternalDisplayHostDesktops(mMockContext)).isFalse();
    }

    @Test
    public void secondaryInternalDisplay_isJudgedByItsOwnSize() {
        setUpInternalDisplay(/* widthPx= */ 1600, /* heightPx= */ 2560, /* densityDpi= */ 360);
        setUpDisplayInfo(LocalServices.getService(DisplayManagerInternal.class),
                /* displayId= */ 1, /* widthPx= */ 1080, /* heightPx= */ 2400,
                /* densityDpi= */ 480);

        assertThat(DesktopModeHelper.canInternalDisplayHostDesktops(mMockContext, 1)).isFalse();
        assertThat(DesktopModeHelper.canInternalDisplayHostDesktops(mMockContext,
                Display.DEFAULT_DISPLAY)).isTrue();
    }

    private void setUpInternalDisplay(int widthPx, int heightPx, int densityDpi) {
        doReturn(true).when(mMockResources)
                .getBoolean(eq(R.bool.config_canInternalDisplayHostDesktops));
        final DisplayManagerInternal displayManagerInternal = mock(DisplayManagerInternal.class);
        setUpDisplayInfo(displayManagerInternal, Display.DEFAULT_DISPLAY, widthPx, heightPx,
                densityDpi);
        LocalServices.removeServiceForTest(DisplayManagerInternal.class);
        LocalServices.addService(DisplayManagerInternal.class, displayManagerInternal);
    }

    private void setUpDisplayInfo(DisplayManagerInternal displayManagerInternal, int displayId,
            int widthPx, int heightPx, int densityDpi) {
        doAnswer(invocation -> {
            final DisplayInfo info = invocation.getArgument(1);
            info.logicalWidth = widthPx;
            info.logicalHeight = heightPx;
            info.logicalDensityDpi = densityDpi;
            return null;
        }).when(displayManagerInternal)
                .getNonOverrideDisplayInfo(eq(displayId), any(DisplayInfo.class));
    }

    private void resetEnforceDeviceRestriction() throws Exception {
        setEnforceDeviceRestriction(true);
    }

    private void disableEnforceDeviceRestriction() throws Exception {
        setEnforceDeviceRestriction(false);
    }

    private void setEnforceDeviceRestriction(boolean value) throws Exception {
        Field deviceRestriction = DesktopModeHelper.class.getDeclaredField(
                "ENFORCE_DEVICE_RESTRICTIONS");
        deviceRestriction.setAccessible(true);
        deviceRestriction.setBoolean(/* obj= */ null, /* z= */ value);
    }
}