package paige.navic

import paige.navic.playback.exoplayer.impl.playback.AudioLevelMeter
import paige.navic.playback.exoplayer.impl.playback.LevelFollower
import paige.navic.playback.exoplayer.impl.playback.Spectrum
import paige.navic.playback.exoplayer.impl.playback.fft
import paige.navic.ui.component.common.spectrumAt
import paige.navic.ui.component.common.followSeconds
import paige.navic.ui.component.common.vinylVelocity
import paige.navic.ui.component.common.waveShape
import paige.navic.ui.util.letterboxInsets
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PlayerVisualsTest {
	private val black = 0xFF000000.toInt()
	private val art = 0xFFC04030.toInt()

	private fun image(width: Int, height: Int, isBar: (Int, Int) -> Boolean) =
		IntArray(width * height) { i -> if (isBar(i % width, i / width)) black else art }

	@Test
	fun trimsMatchingLetterboxBars() {
		val pixels = image(100, 100) { _, y -> y < 12 || y >= 88 }
		assertContentEquals(intArrayOf(0, 12, 0, 12), letterboxInsets(pixels, 100, 100))
	}

	@Test
	fun leavesOneSidedDarkEdgesAlone() {
		val pixels = image(100, 100) { _, y -> y < 20 }
		assertContentEquals(intArrayOf(0, 0, 0, 0), letterboxInsets(pixels, 100, 100))
	}

	@Test
	fun leavesNormalCoversAlone() {
		assertContentEquals(intArrayOf(0, 0, 0, 0), letterboxInsets(image(50, 50) { _, _ -> false }, 50, 50))
	}

	@Test
	fun vinylSpinsUpAndCoastsToAStop() {
		var v = 0f
		repeat(120) { v = vinylVelocity(v, 200f, 1 / 60f) }
		assertTrue(v > 190f)
		var frames = 0
		while (v > 0f && frames < 1000) {
			v = vinylVelocity(v, 0f, 1 / 60f)
			frames++
		}
		assertEquals(0f, v)
		assertTrue(frames in 120..600, "coasted for $frames frames")
	}

	@Test
	fun punchyMusicIsMoreIntenseThanSmoothMusic() {
		val rate = 44100
		val tone = FloatArray(1024) { .6f * sin(2 * PI * 60 * it / rate).toFloat() }
		val silence = FloatArray(1024)
		val smooth = LevelFollower(rate)
		repeat(200) { smooth.process(tone, tone.size) }
		val punchy = LevelFollower(rate)
		repeat(200) { i -> if (i % 10 < 3) punchy.process(tone, tone.size) else punchy.process(silence, silence.size) }
		assertTrue(smooth.intensity < .2f, "smooth ${smooth.intensity}")
		assertTrue(punchy.intensity > .6f, "punchy ${punchy.intensity}")
	}

	@Test
	fun levelsAreReplayedWhenTheyAreHeard() {
		val out = FloatArray(2)
		AudioLevelMeter.clear()
		AudioLevelMeter.record(.8f, .5f, null, nowNanos = 1_000_000_000L)
		AudioLevelMeter.heardAt(1_100_000_000L, out)
		assertEquals(0f, out[0], "not reached the speaker yet")
		AudioLevelMeter.heardAt(1_000_000_000L + AudioLevelMeter.HEARD_DELAY_NANOS, out)
		assertEquals(.8f, out[0])
		assertEquals(.5f, out[1])
		AudioLevelMeter.clear()
	}

	@Test
	fun spectrumFindsTheRightFrequencyBand() {
		val rate = 44100
		fun loudestBand(hz: Float): Int {
			val spectrum = Spectrum(rate)
			val tone = FloatArray(4096) { .5f * sin(2 * PI * hz * it / rate).toFloat() }
			spectrum.push(tone, tone.size)
			return spectrum.bands.indices.maxBy { spectrum.bands[it] }
		}
		val bass = loudestBand(60f)
		val mid = loudestBand(1000f)
		val treble = loudestBand(8000f)
		assertTrue(bass < mid && mid < treble, "bands $bass $mid $treble")
		assertTrue(bass <= 3, "bass band $bass")
	}

	@Test
	fun fftFindsASinglePeak() {
		val re = FloatArray(64) { cos(2 * PI * 5 * it / 64).toFloat() }
		val im = FloatArray(64)
		fft(re, im)
		val magnitudes = (0 until 32).map { re[it] * re[it] + im[it] * im[it] }
		assertEquals(5, magnitudes.indices.maxBy { magnitudes[it] })
	}

	@Test
	fun spectrumIsMirroredWithBassInTheMiddle() {
		val bands = FloatArray(24) { if (it == 0) 1f else 0f }
		assertEquals(1f, spectrumAt(bands, .5f))
		assertEquals(0f, spectrumAt(bands, 0f))
		assertEquals(spectrumAt(bands, .3f), spectrumAt(bands, .7f), 1e-4f)
	}

	@Test
	fun intenseMusicFollowsFaster() {
		assertTrue(followSeconds(1f) < followSeconds(0f))
		assertTrue(followSeconds(1f) > 0f)
	}

	@Test
	fun backgroundWavesStayInRangeAndMove() {
		for (layer in 0..2) {
			val samples = (0..200).map { waveShape(layer, it / 200f, 3f) }
			assertTrue(samples.all { it in -1f..1f })
			assertTrue(waveShape(layer, .3f, 0f) != waveShape(layer, .3f, 2f))
		}
	}

	@Test
	fun levelRisesWithBassAndFallsInSilence() {
		val follower = LevelFollower(44100)
		val bass = FloatArray(1024) { .8f * sin(2 * PI * 60 * it / 44100).toFloat() }
		repeat(20) { follower.process(bass, bass.size) }
		assertTrue(follower.level > .5f, "level ${follower.level}")
		val silence = FloatArray(1024)
		repeat(60) { follower.process(silence, silence.size) }
		assertTrue(follower.level < .05f, "level ${follower.level}")
	}
}
