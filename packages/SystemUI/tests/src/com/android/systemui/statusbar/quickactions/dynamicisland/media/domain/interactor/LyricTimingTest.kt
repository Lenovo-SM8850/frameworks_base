// SPDX-License-Identifier: Apache-2.0

package com.android.systemui.statusbar.quickactions.dynamicisland.media.domain.interactor

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class LyricTimingTest {
    private val lines = listOf(LyricLine(1000, "one"), LyricLine(2500, "two"), LyricLine(4000, ""))

    @Test
    fun parseOffsetsFractionsMultipleTagsAndStableOrdering() {
        val result =
            LyricTiming.parse(
                "[offset:+250]\n[00:00.0]\n[00:02.3456] two\n[00:01.2][00:03:45]one\n[00:04]\n[ar:artist]\n[00:99]bad"
            )
        assertEquals(250L, result.lrcOffsetMs)
        assertEquals(listOf(1200L, 2345L, 3450L, 4000L), result.lines.map { it.timestampMs })
        assertEquals(listOf("one", "two", "one", ""), result.lines.map { it.text })
        assertEquals(
            listOf(LyricLine(1200, "leading whitespace")),
            LyricTiming.parse("  [00:01.2]leading whitespace  ").lines,
        )
        assertEquals(
            "keep [00:42] in text",
            LyricTiming.parse("[00:01]keep [00:42] in text").lines.single().text,
        )
        assertEquals(-800L, LyricTiming.parse("[offset:-800]").lrcOffsetMs)
        assertEquals(0L, LyricTiming.parse("[offset:bad]").lrcOffsetMs)
    }

    @Test
    fun selectionAppliesOffsetExactlyOnceAndIncludesBoundary() {
        assertEquals(-1, LyricTiming.activeIndex(lines, 2199, 1200))
        assertEquals(0, LyricTiming.activeIndex(lines, 2200, 1200))
        assertEquals(1, LyricTiming.activeIndex(lines, 3700, 1200))
        assertEquals(0, LyricTiming.activeIndex(lines, 200, -800))
        assertEquals(0, LyricTiming.activeIndex(lines, 750, -250))
        assertEquals(-1, LyricTiming.activeIndex(emptyList(), 100_000, 0))
        assertEquals(2, LyricTiming.activeIndex(lines, 100_000, 0))
    }

    @Test
    fun positionGuardsZeroTimePauseSpeedAndDuration() {
        assertEquals(500L, LyricTiming.position(500, 0, 100_000, 1f, true, 4000))
        assertEquals(2500L, LyricTiming.position(500, 1000, 2000, 2f, true, 4000))
        assertEquals(500L, LyricTiming.position(500, 1000, 2000, 1f, false, 4000))
        assertEquals(4000L, LyricTiming.position(3500, 1000, 2000, 1f, true, 4000))
        assertEquals(0L, LyricTiming.position(500, 1000, 2000, -1f, true, 4000))
        assertEquals(500L, LyricTiming.position(500, 2000, 1000, 1f, true, 4000))
        assertEquals(500L, LyricTiming.position(500, 1000, 2000, Float.NaN, true, 4000))
    }

    @Test
    fun boundarySchedulingAccountsForOffsetSpeedPauseAndEnd() {
        assertEquals(2200L, LyricTiming.nextDelayMs(lines, 0, 1200, 1f, true, 10_000))
        assertEquals(750L, LyricTiming.nextDelayMs(lines, 2200, 1200, 2f, true, 10_000))
        assertEquals(200L, LyricTiming.nextDelayMs(lines, 0, -800, 1f, true, 10_000))
        assertEquals(1L, LyricTiming.nextDelayMs(lines, 2500, 0, -1f, true, 10_000))
        assertNull(LyricTiming.nextDelayMs(lines, 0, 0, 1f, false, 10_000))
        assertNull(LyricTiming.nextDelayMs(lines, 0, 0, 0f, true, 10_000))
        assertNull(LyricTiming.nextDelayMs(lines, 4000, 0, 1f, true, 10_000))
        assertNull(LyricTiming.nextDelayMs(lines, 0, 0, 1f, true, 500))
    }

    @Test
    fun keySeparatesUsersPlayersTracksDurationAndLyricsAndCacheIsLru() {
        val key = LyricTrackKey(0, "player", "id", 200_000, LyricTrackKey.contentHash("lyrics"))
        val cache = LyricOffsetCache(2)
        cache.put(key, 1200)
        assertEquals(1200L, cache[key])
        assertNull(cache[key.copy(userId = 10)])
        assertNull(cache[key.copy(playerPackage = "other")])
        assertNull(cache[key.copy(mediaId = "other")])
        assertNull(cache[key.copy(durationMs = 201_000)])
        assertNull(cache[key.copy(lyricIdentity = LyricTrackKey.contentHash("new lyrics"))])
        val second = key.copy(mediaId = "second")
        cache.put(second, -800)
        assertEquals(1200L, cache[key])
        cache.put(key.copy(mediaId = "third"), 20)
        assertNull(cache[second])
        assertEquals(1200L, cache[key])
    }

    @Test
    fun calibrationStaysIdleForIntroAndRequiresCoveredStarts() {
        val useful = listOf(30_000L, 30_700L, 31_800L, 32_700L).map { LyricLine(it, "line") }
        assertEquals(26_000L, LyricCalibrationRules.windowStart(useful, 0))
        assertEquals(25_750L, LyricCalibrationRules.windowStart(useful, 250))
        assertNull(LyricCalibrationRules.windowStart(useful.take(3), 0))
        assertNull(
            LyricCalibrationRules.windowStart(
                useful.map { it.copy(timestampMs = it.timestampMs + 100_000) },
                0,
            )
        )
        assertNull(LyricCalibrationRules.windowStart(listOf(LyricLine(1000, "")), 0))
    }

    @Test
    fun cancellationRulesDiscardDiscontinuities() {
        val anchor = LyricPlaybackSnapshot(4000, 100_000, true, 1f)
        val next = anchor.copy(positionMs = 5000, clockMs = 101_000)
        assertFalse(LyricCalibrationRules.cancels(anchor, next))
        assertTrue(LyricCalibrationRules.cancels(anchor, next.copy(playing = false)))
        assertTrue(LyricCalibrationRules.cancels(anchor, next.copy(speed = 1.1f)))
        assertTrue(LyricCalibrationRules.cancels(anchor, next.copy(positionMs = 9000)))
        assertTrue(LyricCalibrationRules.cancels(anchor, next.copy(positionMs = 5100)))
        assertTrue(LyricCalibrationRules.cancels(anchor, next.copy(positionMs = 1000)))
        assertTrue(LyricCalibrationRules.cancels(anchor, null))
    }

    @Test
    fun captureClockMapsBoottimeFramesToPlaybackAndRejectsInsufficientData() {
        val clock = LyricCaptureClock()
        val anchor = LyricPlaybackSnapshot(4000, 100_000, true, 1f)
        assertNull(clock.startPositionMs(anchor, 100_030_000_000L))
        assertTrue(clock.observe(160, 100_010_000_000L, 100_010_000_000L))
        assertNull(clock.startPositionMs(anchor, 100_030_000_000L))
        assertTrue(clock.observe(320, 100_020_000_000L, 100_020_000_000L))
        assertTrue(clock.observe(480, 100_030_000_000L, 100_030_000_000L))
        assertEquals(4000.0, clock.startPositionMs(anchor, 100_030_000_000L)!!, 0.001)
        assertNull(clock.startPositionMs(anchor, 101_000_000_000L))
    }

    @Test
    fun captureClockRejectsDriftStaleAndNonMonotonicTimestamps() {
        val clock = LyricCaptureClock()
        assertTrue(clock.observe(160, 100_010_000_000L, 100_010_000_000L))
        assertTrue(clock.observe(160, 100_010_000_000L, 100_010_000_000L))
        assertFalse(clock.observe(160, 100_010_000_000L, 101_010_000_000L))
        assertFalse(clock.observe(159, 100_020_000_000L, 100_020_000_000L))
        assertFalse(clock.observe(320, 100_010_000_000L, 100_010_000_000L))
        assertFalse(clock.observe(320, 100_050_000_000L, 100_050_000_000L))
        assertFalse(clock.observe(320, 100_020_000_000L, 101_020_000_000L))
    }

    @Test
    fun defaultOffsetCacheIsBoundedAt200Entries() {
        val cache = LyricOffsetCache()
        val key = LyricTrackKey(0, "player", "0", 200_000, "lyrics")
        repeat(201) { cache.put(key.copy(mediaId = it.toString()), it.toLong()) }
        assertNull(cache[key])
        assertEquals(1L, cache[key.copy(mediaId = "1")])
        assertEquals(200L, cache[key.copy(mediaId = "200")])
    }

    @Test
    fun attemptedTracksSurviveFailureCancellationAndReplayWithLruBound() {
        val attempts = LyricAttemptCache(2)
        val key = LyricTrackKey(0, "player", "track", 200_000, "lyrics")
        assertTrue(attempts.begin(key))
        assertFalse(attempts.begin(key))
        assertFalse(attempts.begin(key.copy()))
        assertTrue(attempts.begin(key.copy(userId = 10)))
        assertTrue(key in attempts)
        assertTrue(attempts.begin(key.copy(mediaId = "new")))
        assertFalse(key.copy(userId = 10) in attempts)
        assertFalse(attempts.begin(key))
    }

    @Test
    fun offsetsAndAttemptsAreIndependentPerRoute() {
        val key = LyricTrackKey(0, "player", "track", 200_000, "lyrics")
        val offsets = LyricOffsetCache()
        val attempts = LyricAttemptCache()
        val speaker = "1"
        val headset = "2"

        offsets.put(key, speaker, 1200)
        assertEquals(1200L, offsets[key, speaker])
        assertNull(offsets[key, headset])
        offsets.put(key, headset, -800)
        assertEquals(-800L, offsets[key, headset])
        assertEquals(1200L, offsets[key, speaker])

        assertFalse(attempts.hasAttempt(key, speaker))
        assertTrue(attempts.begin(key, speaker))
        assertTrue(attempts.hasAttempt(key, speaker))
        assertFalse(attempts.begin(key, speaker))
        assertFalse(attempts.hasAttempt(key, headset))
        assertTrue(attempts.begin(key, headset))
        assertTrue(attempts.hasAttempt(key, headset))
        assertFalse(attempts.begin(key, headset))

        attempts.allowRetry(key, speaker)
        assertTrue(attempts.hasAttempt(key, speaker))
        assertTrue(attempts.canAttempt(key, speaker))
        assertFalse(attempts.canAttempt(key, headset))
        assertTrue(attempts.begin(key, speaker))
        attempts.allowRetry(key, speaker)
        assertFalse(attempts.canAttempt(key, speaker))
        assertFalse(attempts.begin(key, speaker))
    }

    @Test
    fun reverseBoundaryAtClampedZeroCannotBeCrossed() {
        val lines = listOf(LyricLine(0, "first"), LyricLine(1000, "next"))
        assertNull(LyricTiming.nextDelayMs(lines, 0, 0, -1f, true, 10_000))
        assertEquals(501L, LyricTiming.nextDelayMs(lines, 500, 0, -1f, true, 10_000))
        assertNull(LyricTiming.nextDelayMs(lines, 0, -100, -1f, true, 10_000))
    }

    @Test
    fun lateLookupChoosesNextCoverableWindowWithoutConsumingAttempt() {
        val lines =
            listOf(3200L, 3700L, 5800L, 6700L, 13_200L, 13_700L, 15_800L, 16_700L).map {
                LyricLine(it, "line")
            }
        assertEquals(0L, LyricCalibrationRules.windowStart(lines, 0))
        assertEquals(50L, LyricCalibrationRules.windowStart(lines, 0, 50))
        assertEquals(9800L, LyricCalibrationRules.windowStart(lines, 0, 300))
        assertNull(LyricCalibrationRules.windowStart(lines, 0, 14_000))
        assertNull(LyricCalibrationRules.windowStart(lines, 0, 0, 9000))
    }

    @Test
    fun lookupKeyTellsSessionsWithSameTrackApart() {
        val first = Any()
        val second = Any()
        fun key(session: Any?) = LyricLookupKey(session, "artist", "song", 200L, "en")
        assertEquals(key(first), key(first))
        assertEquals(key(first).hashCode(), key(first).hashCode())
        assertNotEquals(key(first), key(second))
        assertNotEquals(key(first), key(null))
        assertNotEquals(key(first), LyricLookupKey(first, "artist", "song", 200L, "ko"))
    }
}
