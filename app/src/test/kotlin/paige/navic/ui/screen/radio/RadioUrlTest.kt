package paige.navic.ui.screen.radio

import paige.navic.ui.screen.radio.viewmodel.isValidStreamUrl
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RadioUrlTest {
	@Test
	fun acceptsHttpStreamsEvenWithStraySpacesAround() {
		assertTrue(isValidStreamUrl("http://radio.example/stream"))
		assertTrue(isValidStreamUrl("  HTTPS://radio.example:8000/live.mp3 \n"))
	}

	@Test
	fun rejectsTyposAndEmptyHosts() {
		assertFalse(isValidStreamUrl("htp://foo"))
		assertFalse(isValidStreamUrl("radio.example/stream"))
		assertFalse(isValidStreamUrl("http://"))
		assertFalse(isValidStreamUrl("https:///path"))
		assertFalse(isValidStreamUrl("http://radio example/stream"))
		assertFalse(isValidStreamUrl(""))
	}
}
