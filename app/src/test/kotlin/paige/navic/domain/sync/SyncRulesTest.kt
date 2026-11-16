package paige.navic.domain.sync

import dev.zt64.subsonic.api.model.SubsonicErrorCode
import dev.zt64.subsonic.api.model.SubsonicException
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SyncRulesTest {
	@Test
	fun dropsActionsTheServerRejectsForGood() {
		assertTrue(isPermanentSyncError(SubsonicException(code = SubsonicErrorCode.DATA_NOT_FOUND)))
		assertTrue(isPermanentSyncError(SubsonicException(code = SubsonicErrorCode.UNAUTHORIZED)))
		assertTrue(isPermanentSyncError(SubsonicException(code = SubsonicErrorCode.REQUIRED_PARAMETER_MISSING)))
	}

	@Test
	fun retriesNetworkAndAccountErrors() {
		assertFalse(isPermanentSyncError(IOException("offline")))
		assertFalse(isPermanentSyncError(SubsonicException(code = SubsonicErrorCode.WRONG_USERNAME_OR_PASSWORD)))
		assertFalse(isPermanentSyncError(SubsonicException(code = SubsonicErrorCode.INCOMPATIBLE_SERVER_VERSION)))
	}
}
