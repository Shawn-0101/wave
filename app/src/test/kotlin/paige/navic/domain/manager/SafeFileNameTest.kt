package paige.navic.domain.manager

import paige.navic.domain.manager.ui.safeFileName
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SafeFileNameTest {
	@Test
	fun replacesPathCharacters() {
		assertEquals("AC_DC.png", safeFileName("AC/DC.png"))
		assertEquals("a_b_c.png", safeFileName("a\\b:c.png"))
	}

	@Test
	fun shortensLongNamesKeepingExtension() {
		val name = safeFileName("x".repeat(300) + ".png")
		assertTrue(name.endsWith(".png"))
		assertEquals(104, name.length)
	}
}
