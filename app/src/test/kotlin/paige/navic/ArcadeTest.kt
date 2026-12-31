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
}
