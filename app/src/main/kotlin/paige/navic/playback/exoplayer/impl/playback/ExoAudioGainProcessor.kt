/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.playback.exoplayer.impl.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.AudioProcessor.StreamMetadata
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import paige.navic.domain.model.DomainReplayGain
import paige.navic.domain.model.settings.ReplayGainMode
import paige.navic.util.decibelsToLinear
import paige.navic.util.effectiveGain
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Applies ReplayGain, the preamp and the volume boost. The gains are set on the main thread and read
 * on the playback thread for every buffer, so a change is heard at once, without a flush.
 */
@UnstableApi
class ExoAudioGainProcessor : BaseAudioProcessor() {
	private var replayGainMetadata: DomainReplayGain? = null

	/** Null while the playing song has no ReplayGain to apply. */
	@Volatile
	private var replayGain: Float? = null

	@Volatile
	var rgAmpValue = 0f

	@Volatile
	var ampValue = 0f

	@Volatile
	var boostValue = 0f

	private val targetGain: Float
		get() = ((replayGain?.plus(rgAmpValue) ?: ampValue) + boostValue).decibelsToLinear()

	private var limiter = GainLimiter(sampleRate = 48_000, gain = 1f)
	private var frame = FloatArray(0)

	fun applyGainMode(mode: ReplayGainMode) {
		if (mode == ReplayGainMode.Off) resetGain() else replayGain = replayGainMetadata?.effectiveGain(mode)
	}

	fun setReplayGainMetadata(metadata: DomainReplayGain?) {
		replayGainMetadata = metadata
		if (metadata == null) replayGain = null
	}

	fun resetGain() = setReplayGainMetadata(null)

	/** A processor for a second player that keeps the gain this one has now. */
	fun copyWithCurrentGain() = ExoAudioGainProcessor().also {
		it.replayGain = replayGain
		it.rgAmpValue = rgAmpValue
		it.ampValue = ampValue
		it.boostValue = boostValue
	}

	override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
		if (inputAudioFormat.encoding == C.ENCODING_PCM_16BIT ||
			inputAudioFormat.encoding == C.ENCODING_PCM_32BIT ||
			inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT) {
			return inputAudioFormat
		}
		throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
	}

	override fun onFlush(streamMetadata: StreamMetadata) {
		if (inputAudioFormat == AudioProcessor.AudioFormat.NOT_SET) return
		limiter = GainLimiter(inputAudioFormat.sampleRate, targetGain)
		frame = FloatArray(inputAudioFormat.channelCount)
	}

	override fun queueInput(inputBuffer: ByteBuffer) {
		// The sink sends its shared empty buffer too, which can be this processor's own output buffer.
		if (!inputBuffer.hasRemaining()) return

		val output = replaceOutputBuffer(inputBuffer.remaining())
		val target = targetGain
		if (limiter.isIdle(target)) {
			output.put(inputBuffer)
			output.flip()
			return
		}

		inputBuffer.order(ByteOrder.LITTLE_ENDIAN)
		output.order(ByteOrder.LITTLE_ENDIAN)
		when (inputAudioFormat.encoding) {
			C.ENCODING_PCM_16BIT -> process(
				inputBuffer, target,
				read = { inputBuffer.getShort() / SHORT_SCALE },
				write = { output.putShort((it * SHORT_SCALE).toInt().coerceIn(-32768, 32767).toShort()) }
			)
			C.ENCODING_PCM_32BIT -> process(
				inputBuffer, target,
				read = { inputBuffer.getInt() / INT_SCALE },
				write = { output.putInt((it * INT_SCALE).toInt()) }
			)
			C.ENCODING_PCM_FLOAT -> process(
				inputBuffer, target,
				read = { inputBuffer.getFloat() },
				write = { output.putFloat(it) }
			)
			else -> throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
		}
		output.flip()
	}

	private inline fun process(input: ByteBuffer, target: Float, read: () -> Float, write: (Float) -> Unit) {
		while (input.hasRemaining()) {
			for (channel in frame.indices) frame[channel] = read()
			limiter.process(frame, target)
			for (sample in frame) write(sample)
		}
	}

	private companion object {
		const val SHORT_SCALE = 32768f
		const val INT_SCALE = 2147483648f
	}
}
