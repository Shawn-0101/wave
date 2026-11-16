package paige.navic.playback

import paige.navic.playback.exoplayer.impl.playback.ScratchTape
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertNull

class ScratchTapeRaceTest {
	@Test
	fun readingWhileTheSampleRateChangesNeverThrows() {
		var failure: Throwable? = null
		val stop = java.util.concurrent.atomic.AtomicBoolean(false)
		val reader = thread {
			val out = FloatArray(2)
			try {
				while (!stop.get()) ScratchTape.read((ScratchTape.written - 2).toDouble(), out)
			} catch (e: Throwable) {
				failure = e
			}
		}
		repeat(40) { i ->
			ScratchTape.configure(if (i % 2 == 0) 441 else 4800)
			repeat(20_000) { ScratchTape.write(.1f, -.1f) }
		}
		stop.set(true)
		reader.join()
		assertNull(failure)
	}
}
