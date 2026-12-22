/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.playback.exoplayer.impl.playback

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/**
 * Multiplies audio by a gain and turns it down again for the moments that would go over full scale,
 * so a boost gets louder without crackling. Gain changes glide, so moving a slider makes no clicks.
 */
internal class GainLimiter(sampleRate: Int, private var gain: Float) {
	private val glide = 1f - exp(-1f / (GLIDE_SECONDS * sampleRate))
	private val release = 1f - exp(-1f / (RELEASE_SECONDS * sampleRate))
	private var reduction = 1f

	/** True when [process] with this gain would change nothing. */
	fun isIdle(target: Float): Boolean = target == 1f && gain == 1f && reduction == 1f

	/** Processes one sample of every channel, in the range -1..1, in place. */
	fun process(frame: FloatArray, target: Float) {
		gain += (target - gain) * glide
		if (abs(target - gain) < SETTLED) gain = target

		var peak = 0f
		for (sample in frame) peak = max(peak, abs(sample * gain))
		val allowed = if (peak > CEILING) CEILING / peak else 1f
		reduction = min(allowed, reduction + (1f - reduction) * release)
		if (1f - reduction < SETTLED) reduction = 1f

		for (channel in frame.indices) frame[channel] *= gain * reduction
	}

	private companion object {
		const val CEILING = .99f
		const val GLIDE_SECONDS = .02f
		const val RELEASE_SECONDS = .15f

		// Smaller steps get lost in float rounding and the value would never arrive.
		const val SETTLED = .0005f
	}
}
