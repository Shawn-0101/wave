package paige.navic.ui.component.common

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WaveSliderTest {
	@Test
	fun waveStaysInsideThePlayedSection() {
		WaveLayers.forEach { layer ->
			assertEquals(0f, waveFraction(layer, 0f, 200f, 3f))
			assertEquals(0f, waveFraction(layer, 200f, 200f, 3f))
			assertEquals(0f, waveFraction(layer, 250f, 200f, 3f))
			assertEquals(0f, waveFraction(layer, 10f, 0f, 3f))
		}
	}

	@Test
	fun waveHeightStaysInRangeAndMoves() {
		val layer = WaveLayers.first()
		val heights = (0..300).map { waveFraction(layer, 150f, 300f, it / 10f) }
		assertTrue(heights.all { it in 0f..1f })
		assertTrue(heights.max() - heights.min() > .1f)
	}

	@Test
	fun shortPlayedSectionsHaveSmallerWaves() {
		val layer = WaveLayers[1]
		val short = (0..300).maxOf { waveFraction(layer, 15f, 30f, it / 10f) }
		val long = (0..300).maxOf { waveFraction(layer, 150f, 300f, it / 10f) }
		assertTrue(short < long)
	}
}
