package paige.navic.ui.screen.playlist.dialog

import kotlin.test.Test
import kotlin.test.assertEquals

class PlaylistImageTest {
	@Test
	fun smallImagesAreNotDownsampled() {
		assertEquals(1, sampleSizeFor(800, 600, 1500))
		assertEquals(1, sampleSizeFor(1500, 1500, 1500))
	}

	@Test
	fun largePhotosFitTheLimit() {
		assertEquals(4, sampleSizeFor(4000, 3000, 1500))
		assertEquals(8, sampleSizeFor(3000, 8000, 1500))
	}
}
