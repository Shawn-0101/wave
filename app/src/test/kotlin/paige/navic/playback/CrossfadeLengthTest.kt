/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.playback

import paige.navic.playback.exoplayer.impl.playback.crossfadeMs
import kotlin.test.Test
import kotlin.test.assertEquals

class CrossfadeLengthTest {
	@Test
	fun usesTheSetting() = assertEquals(6_000L, crossfadeMs(6, 1f, 200_000, 180_000))

	@Test
	fun offMeansNoFade() = assertEquals(0L, crossfadeMs(0, 1f, 200_000, 180_000))

	@Test
	fun fastPlaybackTakesMoreOfTheSong() = assertEquals(12_000L, crossfadeMs(6, 2f, 200_000, 180_000))

	@Test
	fun aShortSongShortensTheFade() = assertEquals(5_000L, crossfadeMs(12, 1f, 200_000, 15_000))

	@Test
	fun aVeryShortOrUnknownSongHasNoFade() {
		assertEquals(0L, crossfadeMs(12, 1f, 200_000, 2_000))
		assertEquals(0L, crossfadeMs(12, 1f, 200_000, 0))
		assertEquals(0L, crossfadeMs(12, 1f, -1, 180_000))
	}
}
