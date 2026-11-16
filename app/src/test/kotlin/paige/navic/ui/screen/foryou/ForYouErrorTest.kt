package paige.navic.ui.screen.foryou

import paige.navic.domain.repository.ListenBrainzException
import java.net.SocketTimeoutException
import kotlin.test.Test
import kotlin.test.assertEquals

class ForYouErrorTest {
	@Test
	fun classifiesListenBrainzFailures() {
		assertEquals(ForYouError.TokenInvalid, forYouError(ListenBrainzException(401)))
		assertEquals(ForYouError.RateLimited, forYouError(ListenBrainzException(429)))
		assertEquals(ForYouError.Connection, forYouError(ListenBrainzException(500)))
		assertEquals(ForYouError.Connection, forYouError(SocketTimeoutException()))
	}
}
