package paige.navic.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import paige.navic.playback.exoplayer.impl.listeners.msUntilScrobble

class ScrobbleTimingTest {
	@Test
	fun waitsUntilHalfway() = assertEquals(60_000L, msUntilScrobble(200_000, 40_000, .5f, 30f))

	@Test
	fun dueOncePastTheMark() = assertEquals(0L, msUntilScrobble(200_000, 150_000, .5f, 30f))

	@Test
	fun tooShortNeverScrobbles() = assertNull(msUntilScrobble(20_000, 0, .5f, 30f))

	@Test
	fun unknownDurationChecksAgainSoon() = assertEquals(2_000L, msUntilScrobble(-1, 0, .5f, 30f))
}
