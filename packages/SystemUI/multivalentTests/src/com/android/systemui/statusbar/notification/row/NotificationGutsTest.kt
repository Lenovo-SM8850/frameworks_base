/*
 * Copyright (C) 2022 The Android Open Source Project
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

package com.android.systemui.statusbar.notification.row

import android.animation.AnimatorTestRule
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.testing.TestableLooper
import android.testing.TestableLooper.RunWithLooper
import android.testing.ViewUtils
import android.view.LayoutInflater
import android.view.View
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.res.R
import com.android.systemui.SysuiTestCase
import com.android.systemui.statusbar.notification.stack.StackStateAnimator
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when` as whenever
import org.mockito.MockitoAnnotations

@SmallTest
@RunWith(AndroidJUnit4::class)
@RunWithLooper
class NotificationGutsTest : SysuiTestCase() {

    @get:Rule val animatorTestRule = AnimatorTestRule(this)

    private lateinit var guts: NotificationGuts
    private lateinit var gutsContentView: View

    @Mock
    private lateinit var gutsContent: NotificationGuts.GutsContent

    @Mock
    private lateinit var gutsClosedListener: NotificationGuts.OnGutsClosedListener

    @Before
    fun setUp() {
        MockitoAnnotations.initMocks(this)

        val layoutInflater = LayoutInflater.from(mContext)
        guts = layoutInflater.inflate(R.layout.notification_guts, null) as NotificationGuts
        gutsContentView = View(mContext)

        whenever(gutsContent.contentView).thenReturn(gutsContentView)

        ViewUtils.attachView(guts)
    }

    @After
    fun tearDown() {
        ViewUtils.detachView(guts)
    }

    @Test
    fun setGutsContent() {
        guts.gutsContent = gutsContent

        verify(gutsContent).setGutsParent(guts)
    }

    @Test
    fun openControls() {
        guts.gutsContent = gutsContent

        guts.openControls(0, 0, false, null)
    }

    @Test
    fun closeControlsWithSave() {
        guts.gutsContent = gutsContent
        guts.setClosedListener(gutsClosedListener)

        guts.closeControls(gutsContentView, true)

        verify(gutsContent).handleCloseControls(true, false)
        verify(gutsClosedListener).onGutsClosed(guts)
    }

    @Test
    fun closeControlsWithoutSave() {
        guts.gutsContent = gutsContent
        guts.setClosedListener(gutsClosedListener)

        guts.closeControls(gutsContentView, false)

        verify(gutsContent).handleCloseControls(false, false)
        verify(gutsClosedListener).onGutsClosed(guts)
    }

    @Test
    fun onGlass_noBackgroundDrawn() {
        guts.actualHeight = SIZE
        guts.layout(0, 0, SIZE, SIZE)
        assertThat(Color.alpha(drawnCenterPixel())).isEqualTo(255)

        guts.setOnGlass(true)

        assertThat(Color.alpha(drawnCenterPixel())).isEqualTo(0)
    }

    @Test
    fun contentHidden_followsOpenAndClose() {
        guts.gutsContent = gutsContent
        guts.visibility = View.VISIBLE
        TestableLooper.get(this).processAllMessages()

        guts.openControls(0, 0, false, null)
        assertThat(guts.contentHidden).isEqualTo(0f)
        finishAnimations()
        assertThat(guts.contentHidden).isEqualTo(1f)

        guts.closeControls(gutsContentView, false)
        assertThat(guts.contentHidden).isEqualTo(1f)
        finishAnimations()
        assertThat(guts.contentHidden).isEqualTo(0f)
    }

    @Test
    fun contentHidden_restoredWhenCloseIsInterruptedOrGutsRemoved() {
        guts.gutsContent = gutsContent
        guts.visibility = View.VISIBLE
        TestableLooper.get(this).processAllMessages()
        guts.openControls(0, 0, false, null)
        finishAnimations()

        guts.closeControls(gutsContentView, false)
        guts.openControls(0, 0, false, null)
        finishAnimations()
        assertThat(guts.contentHidden).isEqualTo(1f)

        guts.visibility = View.GONE
        assertThat(guts.contentHidden).isEqualTo(0f)
    }

    private fun drawnCenterPixel(): Int {
        val bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        guts.draw(Canvas(bitmap))
        return bitmap.getPixel(SIZE / 2, SIZE / 2)
    }

    private fun finishAnimations() {
        animatorTestRule.advanceTimeBy(StackStateAnimator.ANIMATION_DURATION_STANDARD.toLong())
    }

    private companion object {
        const val SIZE = 100
    }
}
