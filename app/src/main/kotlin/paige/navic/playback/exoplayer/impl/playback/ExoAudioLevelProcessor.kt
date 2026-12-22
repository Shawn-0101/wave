/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.playback.exoplayer.impl.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * How loud, how energetic and what frequencies the playing music has, for visuals. No microphone.
 * Audio is measured as it enters the output buffer, about [HEARD_DELAY_NANOS] before it reaches
 * the speaker, so readings are kept with timestamps and replayed at the moment they are heard.
 */
object AudioLevelMeter {
	/** The usual output delay of the phone speaker and wired headphones. */
	const val HEARD_DELAY_NANOS = 300_000_000L
	const val BANDS = Spectrum.BANDS
	private const val HISTORY = 96

	private val times = LongArray(HISTORY)
	private val levels = FloatArray(HISTORY)
	private val intensities = FloatArray(HISTORY)
	private val spectra = FloatArray(HISTORY * BANDS)
	private var next = 0
	private var count = 0

	@Synchronized
	internal fun record(level: Float, intensity: Float, bands: FloatArray?, nowNanos: Long = System.nanoTime()) {
		times[next] = nowNanos
		levels[next] = level
		intensities[next] = intensity
		val previous = (next - 1 + HISTORY) % HISTORY
		if (bands != null) {
			bands.copyInto(spectra, next * BANDS)
		} else if (count > 0) {
			spectra.copyInto(spectra, next * BANDS, previous * BANDS, previous * BANDS + BANDS)
		} else {
			spectra.fill(0f, next * BANDS, next * BANDS + BANDS)
		}
		next = (next + 1) % HISTORY
		count = minOf(count + 1, HISTORY)
	}

	@Synchronized
	internal fun clear() {
		count = 0
	}

	/**
	 * Writes the level and intensity being heard at [nowNanos] into [out], and the spectrum into
	 * [bands]; zeros if nothing has reached the speaker yet.
	 */
	@Synchronized
	fun heardAt(nowNanos: Long, out: FloatArray, bands: FloatArray? = null) {
		val target = nowNanos - HEARD_DELAY_NANOS
		out[0] = 0f
		out[1] = 0f
		bands?.fill(0f)
		for (i in 1..count) {
			val index = (next - i + HISTORY) % HISTORY
			if (times[index] <= target) {
				out[0] = levels[index]
				out[1] = intensities[index]
				bands?.let { spectra.copyInto(it, 0, index * BANDS, index * BANDS + BANDS) }
				return
			}
		}
	}
}

/**
 * Turns blocks of samples into a smooth 0..1 level. A low-pass filter favours the beat, and an
 * adaptive peak keeps quiet and loud songs reacting about the same.
 */
internal class LevelFollower(sampleRate: Int) {
	private val lowPass = 1f - exp(-2f * PI.toFloat() * 150f / sampleRate)
	private var filtered = 0f
	private var peak = .05f
	private var previousTarget = 0f
	private var swing = 0f
	var level = 0f
		private set

	/** Average size of level jumps over roughly a second, scaled to 0..1. */
	val intensity: Float
		get() = (swing * 9f).coerceIn(0f, 1f)

	fun process(samples: FloatArray, count: Int): Float {
		if (count == 0) return level
		var sum = 0f
		for (i in 0 until count) {
			filtered += lowPass * (samples[i] - filtered)
			sum += filtered * filtered
		}
		val rms = sqrt(sum / count)
		peak = maxOf(rms, peak * .998f, .02f)
		val target = (rms / peak).coerceIn(0f, 1f)
		swing += (kotlin.math.abs(target - previousTarget) - swing) * .03f
		previousTarget = target
		level += (target - level) * if (target > level) .45f else .1f
		return level
	}

	fun reset() {
		filtered = 0f
		level = 0f
		previousTarget = 0f
		swing = 0f
	}
}

/**
 * A rolling FFT split into [BANDS] log-spaced bands from deep bass to treble. Each band keeps its
 * own adaptive peak, so quiet details like hi-hats move as visibly as the kick drum.
 */
internal class Spectrum(sampleRate: Int) {
	companion object {
		const val SIZE = 2048
		const val HOP = 1024
		const val BANDS = 24
		private const val LOW_HZ = 45f
		private const val HIGH_HZ = 14000f
	}

	private val ring = FloatArray(SIZE)
	private var written = 0
	private var sinceLast = 0
	private val window = FloatArray(SIZE) { .5f - .5f * cos(2f * PI.toFloat() * it / (SIZE - 1)) }
	private val re = FloatArray(SIZE)
	private val im = FloatArray(SIZE)
	private val peaks = FloatArray(BANDS) { .05f }
	val bands = FloatArray(BANDS)

	// FFT bins that start each band, spaced evenly on a log scale.
	private val edges = IntArray(BANDS + 1) { band ->
		val high = minOf(HIGH_HZ, sampleRate / 2f)
		val hz = LOW_HZ * (high / LOW_HZ).pow(band / BANDS.toFloat())
		(hz * SIZE / sampleRate).toInt().coerceIn(1, SIZE / 2 - 1)
	}

	/** Adds samples; returns true when a fresh spectrum is ready in [bands]. */
	fun push(samples: FloatArray, count: Int): Boolean {
		var fresh = false
		for (i in 0 until count) {
			ring[written % SIZE] = samples[i]
			written++
			sinceLast++
			if (written >= SIZE && sinceLast >= HOP) {
				analyse()
				sinceLast = 0
				fresh = true
			}
		}
		return fresh
	}

	fun reset() {
		ring.fill(0f)
		bands.fill(0f)
		written = 0
		sinceLast = 0
	}

	private fun analyse() {
		val start = written % SIZE
		for (i in 0 until SIZE) {
			re[i] = ring[(start + i) % SIZE] * window[i]
			im[i] = 0f
		}
		fft(re, im)
		for (band in 0 until BANDS) {
			val from = edges[band]
			val to = maxOf(edges[band + 1], from + 1)
			var energy = 0f
			for (bin in from until to) energy += re[bin] * re[bin] + im[bin] * im[bin]
			val value = ln(1f + sqrt(energy / (to - from)))
			peaks[band] = maxOf(value, peaks[band] * .996f, .05f)
			bands[band] = (value / peaks[band]).coerceIn(0f, 1f).pow(1.6f)
		}
	}
}

/** In-place radix-2 FFT; [re] and [im] must have a power-of-two length. */
internal fun fft(re: FloatArray, im: FloatArray) {
	val n = re.size
	var j = 0
	for (i in 1 until n) {
		var bit = n shr 1
		while (j and bit != 0) {
			j = j xor bit
			bit = bit shr 1
		}
		j = j xor bit
		if (i < j) {
			re[i] = re[j].also { re[j] = re[i] }
			im[i] = im[j].also { im[j] = im[i] }
		}
	}
	var length = 2
	while (length <= n) {
		val angle = -2.0 * PI / length
		val stepRe = cos(angle).toFloat()
		val stepIm = sin(angle).toFloat()
		var start = 0
		while (start < n) {
			var wRe = 1f
			var wIm = 0f
			for (k in 0 until length / 2) {
				val a = start + k
				val b = a + length / 2
				val tRe = re[b] * wRe - im[b] * wIm
				val tIm = re[b] * wIm + im[b] * wRe
				re[b] = re[a] - tRe
				im[b] = im[a] - tIm
				re[a] += tRe
				im[a] += tIm
				val nextRe = wRe * stepRe - wIm * stepIm
				wIm = wRe * stepIm + wIm * stepRe
				wRe = nextRe
			}
			start += length
		}
		length = length shl 1
	}
}

/** Passes audio through untouched while measuring it. */
@UnstableApi
class ExoAudioLevelProcessor : BaseAudioProcessor() {
	private var follower: LevelFollower? = null
	private var spectrum: Spectrum? = null
	private var mono = FloatArray(0)
	private var measuring = false

	/** Only the deck that is on screen may write to the shared meter and scratch tape. */
	@Volatile
	var isLeading = false

	override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
		// Other encodings are rare here; skipping them keeps playback safe.
		if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT &&
			inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT
		) return AudioFormat.NOT_SET
		follower = LevelFollower(inputAudioFormat.sampleRate)
		spectrum = Spectrum(inputAudioFormat.sampleRate)
		if (isLeading) ScratchTape.configure(inputAudioFormat.sampleRate)
		return inputAudioFormat
	}

	override fun queueInput(inputBuffer: ByteBuffer) {
		val remaining = inputBuffer.remaining()
		if (remaining == 0) return
		// Levels, spectrum and the scratch tape only feed on-screen visuals; skip that work while the app is hidden.
		val visible = isLeading && ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
		if (visible) {
			if (!measuring) {
				// start fresh rather than splice across the gap
				ScratchTape.configure(inputAudioFormat.sampleRate)
				onFlush()
			}
			measure(inputBuffer.duplicate().order(ByteOrder.nativeOrder()))
		}
		measuring = visible
		replaceOutputBuffer(remaining).put(inputBuffer).flip()
	}

	private fun measure(buffer: ByteBuffer) {
		val follower = follower ?: return
		val channels = inputAudioFormat.channelCount.coerceAtLeast(1)
		val isFloat = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
		val frames = buffer.remaining() / ((if (isFloat) 4 else 2) * channels)
		if (mono.size < frames) mono = FloatArray(frames)
		for (frame in 0 until frames) {
			var sum = 0f
			var left = 0f
			var right = 0f
			repeat(channels) { channel ->
				val sample = if (isFloat) buffer.float else buffer.short / 32768f
				if (channel == 0) left = sample
				if (channel == 1) right = sample
				sum += sample
			}
			mono[frame] = sum / channels
			ScratchTape.write(left, if (channels > 1) right else left)
		}
		val level = follower.process(mono, frames)
		val fresh = spectrum?.push(mono, frames) == true
		AudioLevelMeter.record(level, follower.intensity, if (fresh) spectrum?.bands else null)
	}

	override fun onFlush() {
		follower?.reset()
		spectrum?.reset()
		if (!isLeading) return
		AudioLevelMeter.clear()
		ScratchTape.clear()
	}

	override fun onReset() {
		follower = null
		spectrum = null
		if (isLeading) AudioLevelMeter.clear()
	}
}
