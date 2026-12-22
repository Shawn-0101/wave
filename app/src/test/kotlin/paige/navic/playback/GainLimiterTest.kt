/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.playback

import paige.navic.playback.exoplayer.impl.playback.GainLimiter
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GainLimiterTest {
	private fun sine(amplitude: Float, index: Int) = amplitude * sin(2f * PI.toFloat() * 440f * index / RATE)

	private fun peak(limiter: GainLimiter, amplitude: Float, gain: Float): Float {
		var peak = 0f
		repeat(RATE) { i ->
			val frame = FloatArray(2) { sine(amplitude, i) }
			limiter.process(frame, gain)
			peak = maxOf(peak, abs(frame[0]), abs(frame[1]))
		}
		return peak
	}

	@Test
	fun quietMusicGetsTheFullBoost() = assertEquals(.4f, peak(GainLimiter(RATE, 4f), .1f, 4f), .001f)

	@Test
	fun loudMusicStaysUnderFullScale() {
		val peak = peak(GainLimiter(RATE, 4f), 1f, 4f)
		assertTrue(peak <= 1f && peak > .9f, "peak $peak")
	}

	@Test
	fun aGainChangeGlides() {
		val limiter = GainLimiter(RATE, 1f)
		var previous = .1f
		repeat(RATE / 2) {
			val frame = floatArrayOf(.1f)
			limiter.process(frame, 4f)
			assertTrue(abs(frame[0] - previous) < .001f)
			previous = frame[0]
		}
		assertEquals(.4f, previous, .001f)
	}

	@Test
	fun changesNothingAtNormalVolume() {
		val limiter = GainLimiter(RATE, 1f)
		assertTrue(limiter.isIdle(1f))
		peak(limiter, 1f, 4f)
		assertTrue(!limiter.isIdle(1f))
		peak(limiter, .1f, 1f)
		peak(limiter, .1f, 1f)
		assertTrue(limiter.isIdle(1f))
	}

	private companion object {
		const val RATE = 48_000
	}
}
