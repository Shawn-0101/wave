package paige.navic.domain.repository

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PlaylistRemovalTest {
	@Test
	fun usesStoredPositionOfTappedRow() {
		// a hidden row before it means screen index 4 is server position 5
		assertEquals(5, pickRemovalPosition("b" to 5, "b", listOf(5)))
	}

	@Test
	fun fallsBackToSongPositionWhenRowShifted() {
		assertEquals(2, pickRemovalPosition("x" to 4, "b", listOf(2, 7)))
	}

	@Test
	fun skipsWhenSongIsGone() {
		assertNull(pickRemovalPosition(null, "b", emptyList()))
	}
}
