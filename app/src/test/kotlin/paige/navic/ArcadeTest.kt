/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import paige.navic.ui.component.common.ArcadeBlocksState
import paige.navic.ui.component.common.dotLetters
import paige.navic.ui.core.PlayerUiState
import paige.navic.ui.screen.nowPlaying.component.rows.shortQuality

class ArcadeTest {
	@Test
	fun capsWaitAndThenFallToTheBlocks() {
		val blocks = ArcadeBlocksState(16)
		blocks.follow(FloatArray(8) { 1f }, .016f)
		val top = blocks.caps[0]
		assertTrue(top > .5f)
		blocks.follow(FloatArray(8), .1f)
		assertEquals(0f, blocks.levels[0], 0f)
		assertEquals(top, blocks.caps[0], 0f)
		repeat(100) { blocks.follow(FloatArray(8), .1f) }
		assertFalse(blocks.isMoving)
	}

	@Test
	fun titlesLoseTheirAccentsAndUnknownLettersAreLeftToTheNormalFont() {
		assertEquals("BEYONCE - DON'T", dotLetters("Beyoncé – Don’t"))
		assertNull(dotLetters("高中正義"))
		assertNull(dotLetters(""))
	}

	@Test
	fun formatsWithoutABitDepthShowTheirBitrate() {
		val mp3 = PlayerUiState(playbackMimeType = "audio/mpeg", playbackSampleRate = 48000, playbackBitDepth = -1, playbackBitrate = 320000)
		assertTrue(mp3.shortQuality().endsWith(" 320 kbps"))
		assertTrue(mp3.copy(playbackBitDepth = 24, playbackSampleRate = 44100).shortQuality().endsWith(" 24/44.1"))
	}
}
