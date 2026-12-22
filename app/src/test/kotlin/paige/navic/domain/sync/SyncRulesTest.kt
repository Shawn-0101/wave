package paige.navic.domain.sync

import dev.zt64.subsonic.api.model.SubsonicErrorCode
import dev.zt64.subsonic.api.model.SubsonicException
import paige.navic.database.entity.SyncActionEntity
import paige.navic.database.entity.SyncActionType
import paige.navic.database.queue.ActionType
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

class SyncRulesTest {
	@Test
	fun dropsActionsTheServerRejectsForGood() {
		assertTrue(isRejectedForGood(SubsonicException(code = SubsonicErrorCode.DATA_NOT_FOUND)))
		assertTrue(isRejectedForGood(SubsonicException(code = SubsonicErrorCode.UNAUTHORIZED)))
		assertTrue(isRejectedForGood(SubsonicException(code = SubsonicErrorCode.REQUIRED_PARAMETER_MISSING)))
	}

	@Test
	fun keepsNetworkAccountAndGenericErrorsForRetry() {
		assertFalse(isRejectedForGood(IOException("offline")))
		assertFalse(isRejectedForGood(SubsonicException(code = SubsonicErrorCode.WRONG_USERNAME_OR_PASSWORD)))
		assertFalse(isRejectedForGood(SubsonicException(code = SubsonicErrorCode.GENERIC)))
	}

	@Test
	fun givesUpOnlyWhenBothOldAndOftenTried() {
		val now = Instant.fromEpochMilliseconds(1_800_000_000_000)
		assertFalse(isGivenUp(50, now - 6.days, now))
		assertFalse(isGivenUp(9, now - 30.days, now))
		assertTrue(isGivenUp(10, now - 7.days, now))
	}

	@Test
	fun starAndUnstarShareASlotScrobblesHaveNone() {
		assertEquals(ActionType.STAR.slot, ActionType.UNSTAR.slot)
		assertTrue(ActionType.RATE.slot != ActionType.STAR.slot)
		assertNull(ActionType.SCROBBLE.slot)
	}

	@Test
	fun oldQueueRowsAreImportedWithTheirMeaning() {
		val at = Instant.fromEpochMilliseconds(1_800_000_000_000)
		fun import(type: SyncActionType) = SyncActionEntity(id = 7, actionType = type, itemId = "x", time = at).toQueued("acc")
		val rate = import(SyncActionType.STAR_4)
		assertEquals(ActionType.RATE, rate.type)
		assertEquals(4, rate.value)
		assertEquals("rating", rate.slot)
		assertEquals(7, rate.legacyId)
		assertEquals(0, import(SyncActionType.STAR_0).value)
		assertEquals(ActionType.STAR, import(SyncActionType.STAR).type)
		assertEquals(ActionType.UNSTAR, import(SyncActionType.UNSTAR).type)
		assertEquals(ActionType.DELETE_PLAYLIST, import(SyncActionType.DELETE_PLAYLIST).type)
		val scrobble = import(SyncActionType.SCROBBLE)
		assertEquals(at, scrobble.time)
		assertNull(scrobble.slot)
	}
}
