package paige.navic.playback.exoplayer.impl.listeners

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import paige.navic.database.queue.ActionType
import paige.navic.domain.manager.runtime.PreferenceManager
import paige.navic.domain.manager.session.SessionManager
import paige.navic.domain.manager.session.SyncManager
import paige.navic.domain.manager.session.connectivity.ReachabilityFlow
import kotlin.time.Clock

class ScrobbleExoListener(
    private var player: Player,
    val reachability: ReachabilityFlow,
    val syncManager: SyncManager,
    val sessionManager: SessionManager,
    val preferenceManager: PreferenceManager
) : DeckListener {
	private var currentMediaId: String? = null
	private var hasScrobbledCurrent = false
	private var hasSentNowPlaying = false
	private var progressJob: Job? = null
	private var accumulatedPlayTime: Long = 0
	private var playingSince: Long? = null
	private val scope = CoroutineScope(Dispatchers.IO)

	/** Called while the old song still fades out: it counts as heard, and the new one starts to count. */
	override fun onPlayerChanged(player: Player) {
		checkProgress()
		this.player = player
		hasTransitioned(player.currentMediaItem)
	}

	/** Internet radio has a made-up id the server doesn't know; never scrobble it. */
	private fun isRadio(songId: String) = songId.startsWith("radio_")

	private fun scrobbleNowPlaying(songId: String?) {
		if (!preferenceManager.enableScrobbling || songId == null || isRadio(songId)) return

		if (!reachability.isReachable.value) return

		scope.launch(Dispatchers.IO) {
			try {
				sessionManager.api.scrobble(songId, submission = false)
			} catch (_: Exception) {
			}
		}
	}

	private fun scrobbleSubmission(songId: String?) {
		if (!preferenceManager.enableScrobbling || songId == null || isRadio(songId)) return

		// always through the queue: a send whose answer was lost would otherwise be sent twice
		scope.launch(Dispatchers.IO) {
			syncManager.enqueueAction(ActionType.SCROBBLE, songId, time = Clock.System.now())
		}
	}

	fun hasTransitioned(mediaItem: MediaItem?) {
		stopProgressTracker()
		currentMediaId = mediaItem?.mediaId
		hasScrobbledCurrent = false
		hasSentNowPlaying = false
		accumulatedPlayTime = 0
		if (player.isPlaying) {
			startProgressTracker()
			scrobbleNowPlaying(mediaItem?.mediaId)
			hasSentNowPlaying = true
		}
	}

	override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) =
		hasTransitioned(mediaItem)

	private fun now() = Clock.System.now().toEpochMilliseconds()

	/** Listening time so far for this song, counting the stretch playing right now. */
	private fun playedMs() = accumulatedPlayTime + (playingSince?.let { now() - it } ?: 0)

	private fun startProgressTracker() {
		stopProgressTracker()
		playingSince = now()
		progressJob = scope.launch(Dispatchers.Main) {
			// Sleep straight to the scrobble point instead of waking every 2 s to check.
			while (!hasScrobbledCurrent) {
				val wait = msUntilScrobble(
					player.duration,
					playedMs(),
					preferenceManager.scrobblePercentage,
					preferenceManager.minDurationToScrobble,
					preferenceManager.activeCrossfadeSeconds
				) ?: break
				delay(wait.coerceAtLeast(250))
				checkProgress()
			}
		}
	}

	/** Banks the time played so far; callbacks and the tracker all run on the main thread. */
	private fun stopProgressTracker() {
		accumulatedPlayTime = playedMs()
		playingSince = null
		progressJob?.cancel()
	}

	private fun checkProgress() {
		if (hasScrobbledCurrent) return
		if (msUntilScrobble(player.duration, playedMs(), preferenceManager.scrobblePercentage, preferenceManager.minDurationToScrobble, preferenceManager.activeCrossfadeSeconds) == 0L) {
			scrobbleSubmission(currentMediaId)
			hasScrobbledCurrent = true
		}
	}

	override fun onPositionDiscontinuity(
        oldPosition: Player.PositionInfo,
        newPosition: Player.PositionInfo,
        reason: Int
	) {
		// Only a repeat-one restart is a new listen; dragging or scratching back to the start is not.
		val isSeekOrRepeat = reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION

		val jumpedToStart = newPosition.positionMs < 5000L
		val wasFurtherAlong = oldPosition.positionMs > 10000L

		if (isSeekOrRepeat && jumpedToStart && wasFurtherAlong) {
			hasTransitioned(player.currentMediaItem)
		}
	}

	/** Playing a song again after it ended is a new listen. */
	override fun onPlaybackStateChanged(playbackState: Int) {
		if (playbackState != Player.STATE_ENDED) return
		checkProgress()
		hasTransitioned(player.currentMediaItem)
	}

	override fun onIsPlayingChanged(isPlaying: Boolean) {
		if (isPlaying) {
			startProgressTracker()
			if (!hasSentNowPlaying) {
				scrobbleNowPlaying(currentMediaId)
				hasSentNowPlaying = true
			}
		} else {
			stopProgressTracker()
		}
	}

	fun release() {
		// Only the tracker; scrobbles already in flight still finish (or get queued offline).
		progressJob?.cancel()
	}
}

/**
 * How long until a song has been listened to enough to scrobble: 0 when it has, null when it never
 * will (too short), and a short re-check while the duration is still unknown. A crossfade moves on
 * before the end, so the song counts at the latest when that starts.
 */
internal fun msUntilScrobble(
	durationMs: Long,
	playedMs: Long,
	percent: Float,
	minSeconds: Float,
	crossfadeSeconds: Int = 0
): Long? = when {
	durationMs <= 0 -> 2_000
	durationMs < minSeconds * 1000 -> null
	else -> {
		val latest = if (crossfadeSeconds > 0) durationMs - (crossfadeSeconds + 1) * 1000L else durationMs
		(minOf((durationMs * percent).toLong(), latest) - playedMs).coerceAtLeast(0)
	}
}
