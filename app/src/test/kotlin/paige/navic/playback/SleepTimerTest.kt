package paige.navic.playback

import androidx.media3.common.Player
import paige.navic.domain.manager.playback.sleepCountdown
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SleepTimerTest {
	@Test
	fun endOfQueueWaitsForTheQueueToFinishOrWrap() {
		assertEquals(0, sleepCountdown(true, 0, SongChange.Next))
		assertNull(sleepCountdown(true, 0, SongChange.Ended))
		assertNull(sleepCountdown(true, 0, SongChange.Wrapped))
	}

	@Test
	fun songCountStopsAfterThatManySongs() {
		assertEquals(1, sleepCountdown(false, 2, SongChange.Next))
		assertNull(sleepCountdown(false, 1, SongChange.Next))
		assertNull(sleepCountdown(false, 1, SongChange.Wrapped))
		assertNull(sleepCountdown(false, 5, SongChange.Ended), "nothing left playing")
	}

	@Test
	fun onlyPlayedThroughOrSkippedSongsCount() {
		val off = Player.REPEAT_MODE_OFF
		assertEquals(SongChange.Next, songChangeOf(Player.MEDIA_ITEM_TRANSITION_REASON_AUTO, 0, 3, off))
		assertEquals(SongChange.Next, songChangeOf(Player.MEDIA_ITEM_TRANSITION_REASON_SEEK, 3, 3, off))
		assertNull(songChangeOf(Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED, 1, 3, off))
		assertEquals(
			SongChange.Wrapped,
			songChangeOf(Player.MEDIA_ITEM_TRANSITION_REASON_AUTO, 3, 3, Player.REPEAT_MODE_ALL)
		)
		assertEquals(
			SongChange.Next,
			songChangeOf(Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT, 3, 3, Player.REPEAT_MODE_ONE),
			"repeat-one loops count as songs"
		)
	}
}
