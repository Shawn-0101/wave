package paige.navic.ui.screen.nowPlaying

import paige.navic.ui.screen.nowPlaying.component.shouldDim
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StandbyTest {
	@Test
	fun dimsOnlyAfterThirtyQuietSecondsOnThePlayerItself() {
		assertFalse(shouldDim(29_999, 0, dimAllowed = true))
		assertTrue(shouldDim(30_000, 0, dimAllowed = true))
		assertFalse(shouldDim(90_000, 0, dimAllowed = false), "a sheet is open over the player")
	}
}
