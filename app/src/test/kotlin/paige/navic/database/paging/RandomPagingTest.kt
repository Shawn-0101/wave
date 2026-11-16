package paige.navic.database.paging

import kotlin.test.Test
import kotlin.test.assertEquals

class RandomPagingTest {
	@Test
	fun prependAfterRefreshLoadsTheItemsJustBefore() {
		// refresh at 100 loads [100, 160); the prepend keyed 100 must load [80, 100), not [40, 60)
		assertEquals(100 to 160, randomPageRange(100, 60, isPrepend = false, total = 500))
		assertEquals(80 to 100, randomPageRange(100, 20, isPrepend = true, total = 500))
	}

	@Test
	fun clampsAtBothEnds() {
		assertEquals(0 to 10, randomPageRange(10, 20, isPrepend = true, total = 500))
		assertEquals(490 to 500, randomPageRange(490, 20, isPrepend = false, total = 500))
		assertEquals(0 to 20, randomPageRange(null, 20, isPrepend = false, total = 500))
	}
}
