/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import paige.navic.playback.exoplayer.impl.playback.ExoAudioGainProcessor
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class GainProcessorTest {
	private fun processor(encoding: Int) = ExoAudioGainProcessor().apply {
		configure(AudioProcessor.AudioFormat(48_000, 2, encoding))
		flush(AudioProcessor.StreamMetadata.DEFAULT)
	}

	private fun shorts(vararg values: Short): ByteBuffer =
		ByteBuffer.allocateDirect(values.size * 2).order(ByteOrder.nativeOrder()).apply {
			values.forEach { putShort(it) }
			flip()
		}

	private fun ByteBuffer.toShorts() = ShortArray(remaining() / 2) { getShort() }

	@Test
	fun acceptsAnEmptyBuffer() {
		val processor = processor(C.ENCODING_PCM_16BIT)
		processor.queueInput(AudioProcessor.EMPTY_BUFFER)
		assertEquals(0, processor.output.remaining())
	}

	@Test
	fun copiesTheAudioUnchangedWithoutGain() {
		val processor = processor(C.ENCODING_PCM_16BIT)
		processor.queueInput(shorts(1, -1, Short.MAX_VALUE, Short.MIN_VALUE))
		assertContentEquals(shortArrayOf(1, -1, Short.MAX_VALUE, Short.MIN_VALUE), processor.output.toShorts())
	}

	@Test
	fun boostWorksWithoutAFlush() {
		val processor = processor(C.ENCODING_PCM_16BIT)
		processor.boostValue = 6.0206f
		val input = ShortArray(48_000) { 1_000 }
		processor.queueInput(shorts(*input))
		val output = processor.output.toShorts()
		assertEquals(input.size, output.size)
		assertEquals(2_000f, output.last().toFloat(), 2f)
	}

	@Test
	fun aLoudBoostNeverWrapsAround() {
		for (sign in listOf(1, -1)) {
			val processor = processor(C.ENCODING_PCM_32BIT)
			processor.boostValue = 12f
			val input = ByteBuffer.allocateDirect(48_000 * 4).order(ByteOrder.nativeOrder())
			repeat(48_000) { input.putInt(sign * 2_000_000_000) }
			input.flip()
			processor.queueInput(input)
			val output = processor.output
			while (output.hasRemaining()) assertEquals(sign, Integer.signum(output.getInt()))
		}
	}
}
