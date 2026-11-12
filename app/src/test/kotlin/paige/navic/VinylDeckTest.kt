package paige.navic

import paige.navic.ui.component.common.vinylVelocity
import paige.navic.ui.screen.nowPlaying.component.degreesToMs
import paige.navic.ui.screen.nowPlaying.component.PLAYING_DEGREES_PER_SECOND
import paige.navic.ui.screen.nowPlaying.component.flingSpeed
import paige.navic.ui.component.common.tonearmAngle
import paige.navic.playback.exoplayer.impl.playback.ScratchTape
import paige.navic.playback.exoplayer.impl.playback.degreesToFrames
import paige.navic.ui.screen.nowPlaying.component.turnBetween
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class VinylDeckTest {
	@Test
	fun turningAcrossZeroIsASmallStep() {
		assertEquals(20f, turnBetween(350f, 10f), .001f)
		assertEquals(-20f, turnBetween(10f, 350f), .001f)
		assertEquals(-90f, turnBetween(-170f, 100f), .001f)
	}

	@Test
	fun oneTurnMovesThreePointSixSecondsOfMusic() {
		assertEquals(3600L, degreesToMs(360f))
		assertEquals(-900L, degreesToMs(-90f))
	}

	@Test
	fun flicksSettleBackToNormalSpeedQuickly() {
		var v = 1500f
		var frames = 0
		while (kotlin.math.abs(v - PLAYING_DEGREES_PER_SECOND) > 30f && frames < 600) {
			v = flingSpeed(v, 1 / 60f)
			frames++
		}
		assertTrue(frames in 10..40, "settled in $frames frames")
		v = -1500f
		repeat(60) { v = flingSpeed(v, 1 / 60f) }
		assertEquals(PLAYING_DEGREES_PER_SECOND, v, 5f)
	}

	@Test
	fun oneTurnOfTapeIsThreePointSixSeconds() {
		assertEquals(48000 * 3.6, degreesToFrames(360f, 48000), 1.0)
	}

	@Test
	fun tapeReadsBetweenSamplesAndRefusesTheUnrecorded() {
		ScratchTape.configure(1000)
		repeat(10) { ScratchTape.write(it / 10f, -it / 10f) }
		val out = FloatArray(2)
		assertTrue(ScratchTape.read(2.5, out))
		assertEquals(.25f, out[0], .001f)
		assertEquals(-.25f, out[1], .001f)
		assertTrue(!ScratchTape.read(9.5, out), "past the newest frame")
		assertTrue(!ScratchTape.read(-1.0, out))
		ScratchTape.clear()
		assertTrue(!ScratchTape.read(2.0, out))
	}

	@Test
	fun tonearmRestsOffTheRecordAndCreepsInward() {
		assertTrue(tonearmAngle(false, .5f) < 0f)
		assertTrue(tonearmAngle(true, 0f) < tonearmAngle(true, 1f))
	}

	@Test
	fun backwardFlickCoastsToAStop() {
		var v = -600f
		var frames = 0
		while (v != 0f && frames < 1000) {
			v = vinylVelocity(v, 0f, 1 / 60f)
			frames++
		}
		assertEquals(0f, v)
		assertTrue(frames in 60..600, "coasted for $frames frames")
	}

	@Test
	fun forwardFlickSettlesToTheMotorSpeed() {
		var v = 900f
		repeat(600) { v = vinylVelocity(v, 60f, 1 / 60f) }
		assertEquals(60f, v, 1f)
	}
}
