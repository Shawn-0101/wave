package paige.navic.domain.sync

import dev.zt64.subsonic.api.model.SubsonicErrorCode
import dev.zt64.subsonic.api.model.SubsonicException
import paige.navic.database.entity.SyncActionType
import paige.navic.database.entity.supersededTypes
import java.io.IOException
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant
import kotlin.test.assertEquals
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

	@Test
	fun keepsGenericErrorsUntilTheyAreAWeekOld() {
		val now = Instant.fromEpochMilliseconds(1_800_000_000_000)
		val generic = SubsonicException(code = SubsonicErrorCode.GENERIC)
		assertTrue(isSkippableSyncError(generic, now - 1.days, now))
		assertFalse(isSkippableSyncError(generic, now - 8.days, now))
		assertTrue(isPermanentSyncError(generic))
		assertFalse(isSkippableSyncError(IOException("offline"), now, now))
	}

	@Test
	fun latestStarOrRatingReplacesEarlierOnes() {
		assertEquals(listOf(SyncActionType.STAR, SyncActionType.UNSTAR), SyncActionType.UNSTAR.supersededTypes())
		assertTrue(SyncActionType.STAR_0 in SyncActionType.STAR_4.supersededTypes())
		assertFalse(SyncActionType.STAR in SyncActionType.STAR_4.supersededTypes())
		assertEquals(emptyList(), SyncActionType.SCROBBLE.supersededTypes())
	}
}
