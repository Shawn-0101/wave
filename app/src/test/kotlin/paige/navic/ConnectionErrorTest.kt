package paige.navic

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import paige.navic.ui.component.snackbar.isConnectionError
import java.net.ConnectException

class ConnectionErrorTest {
	@Test
	fun wrappedConnectFailureIsAConnectionError() {
		// AsyncViewModel wraps failures as Exception(error); the screens may wrap again.
		assertTrue(Error(Exception(ConnectException("Network is unreachable"))).isConnectionError())
	}

	@Test
	fun ordinaryBugIsNot() {
		assertFalse(Exception(IllegalStateException("bug")).isConnectionError())
	}
}
