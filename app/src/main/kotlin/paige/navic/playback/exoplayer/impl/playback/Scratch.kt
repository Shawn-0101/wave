/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.playback.exoplayer.impl.playback

import java.util.concurrent.atomic.AtomicBoolean
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Process
import kotlin.math.abs
import kotlin.math.exp

/**
 * The last [SECONDS] of what the player sent to the speaker, as 16-bit stereo, so the vinyl deck
 * can scratch through it. Written on the playback thread by [ExoAudioLevelProcessor].
 */
object ScratchTape {
	const val SECONDS = 30

	@Volatile
	var sampleRate = 0
		private set

	/** Frames recorded since the last seek; the newest frame is `written - 1`. */
	@Volatile
	var written = 0L
		private set

	/** Samples and their size swap together, so the scratch thread never pairs a new size with an old buffer. */
	private class Tape(val samples: ShortArray, val capacity: Int)

	@Volatile
	private var tape = Tape(ShortArray(0), 0)

	fun configure(rate: Int) {
		if (rate != sampleRate) {
			tape = Tape(ShortArray(rate * SECONDS * 2), rate * SECONDS)
			sampleRate = rate
		}
		written = 0
	}

	fun clear() {
		written = 0
	}

	fun write(left: Float, right: Float) {
		val tape = tape
		val capacity = tape.capacity
		if (capacity == 0) return
		val samples = tape.samples
		val index = ((written % capacity) * 2).toInt()
		samples[index] = (left.coerceIn(-1f, 1f) * 32767).toInt().toShort()
		samples[index + 1] = (right.coerceIn(-1f, 1f) * 32767).toInt().toShort()
		written++
	}

	/** Oldest frame still on the tape. */
	val firstFrame: Long get() = (written - tape.capacity).coerceAtLeast(0L)

	/** The frame the listener is hearing now: the tape runs ahead of the speaker by the output latency. */
	fun heardFrame(): Long = (written - sampleRate * AudioLevelMeter.HEARD_DELAY_NANOS / 1_000_000_000L)
		.coerceAtLeast(firstFrame)

	/** Reads a stereo frame at a fractional [position]; returns false when it isn't on the tape. */
	fun read(position: Double, out: FloatArray): Boolean {
		val tape = tape
		val capacity = tape.capacity
		val samples = tape.samples
		val frame = position.toLong()
		if (frame < (written - capacity).coerceAtLeast(0L) || frame + 1 >= written || capacity == 0) return false
		val t = (position - frame).toFloat()
		val a = ((frame % capacity) * 2).toInt()
		val b = (((frame + 1) % capacity) * 2).toInt()
		out[0] = (samples[a] * (1 - t) + samples[b] * t) / 32768f
		out[1] = (samples[a + 1] * (1 - t) + samples[b + 1] * t) / 32768f
		return true
	}
}

/** Seconds of music one full turn of the record moves through: double a real 33⅓ record, for bigger scratches. */
const val SECONDS_PER_TURN = 3.6f

/** Tape frames carried by [degrees] of platter movement. */
fun degreesToFrames(degrees: Float, sampleRate: Int): Double = degrees / 360.0 * SECONDS_PER_TURN * sampleRate

/**
 * Plays the [ScratchTape] at the speed of the record under the finger: forwards, backwards,
 * slowed or sped up, with the pitch following, the way a vinyl scratch sounds. Uses its own
 * low-latency output so the sound keeps up with the finger.
 */
class Scratcher {
	@Volatile
	private var target = 0.0

	// one flag per render thread: an old thread still stuck in a blocking write
	// sees its own flag and exits, even after a new scratch has started
	private var alive: AtomicBoolean? = null
	private var thread: Thread? = null

	fun start(fromFrame: Long) {
		stop()
		val rate = ScratchTape.sampleRate.takeIf { it > 0 } ?: return
		target = fromFrame.toDouble()
		val flag = AtomicBoolean(true)
		alive = flag
		val previous = thread
		thread = Thread({
			// the old thread ends after its current block; two tracks must never play at once
			previous?.join()
			render(rate, fromFrame.toDouble(), flag)
		}, "vinyl-scratch").apply { start() }
	}

	/** Moves the record to [frame] on the tape; the sound glides there at the finger's speed. */
	fun moveTo(frame: Double) {
		target = frame
	}

	/** Stops the sound and returns where the record ended up on the tape. */
	fun stop(): Double {
		alive?.set(false)
		alive = null
		return target
	}

	private fun render(rate: Int, from: Double, alive: AtomicBoolean) {
		// A scratch glitch must never take the whole app down.
		try {
			renderUnsafe(rate, from, alive)
		} catch (e: Throwable) {
			alive.set(false)
		}
	}

	private fun renderUnsafe(rate: Int, from: Double, alive: AtomicBoolean) {
		Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
		val minBytes = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_FLOAT)
		val track = AudioTrack.Builder()
			.setAudioAttributes(
				AudioAttributes.Builder()
					.setUsage(AudioAttributes.USAGE_MEDIA)
					.setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
					.build()
			)
			.setAudioFormat(
				AudioFormat.Builder()
					.setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
					.setSampleRate(rate)
					.setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
					.build()
			)
			.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
			.setBufferSizeInBytes(minBytes)
			.build()
		val block = FloatArray(BLOCK_FRAMES * 2)
		val frame = FloatArray(2)
		val follow = 1f - exp(-1f / (rate * FOLLOW_SECONDS)).toFloat()
		var position = from
		var speed = 0f
		var gain = 0f
		try {
			track.play()
			while (alive.get()) {
				for (i in 0 until BLOCK_FRAMES) {
					// Head for the finger's spot over a few milliseconds: that glide is the scratch.
					val wanted = ((target - position) / (rate * CATCH_UP_SECONDS)).toFloat()
						.coerceIn(-MAX_SPEED, MAX_SPEED)
					speed += (wanted - speed) * follow
					position += speed
					// A record that barely moves is silent; fading on speed also avoids clicks.
					gain += ((abs(speed) * 4f).coerceAtMost(1f) - gain) * follow
					if (ScratchTape.read(position, frame)) {
						block[i * 2] = frame[0] * gain
						block[i * 2 + 1] = frame[1] * gain
					} else {
						block[i * 2] = 0f
						block[i * 2 + 1] = 0f
					}
				}
				track.write(block, 0, block.size, AudioTrack.WRITE_BLOCKING)
			}
		} finally {
			track.stop()
			track.release()
		}
	}

	private companion object {
		const val BLOCK_FRAMES = 128
		const val CATCH_UP_SECONDS = .03f
		const val FOLLOW_SECONDS = .004f
		const val MAX_SPEED = 6f
	}
}
