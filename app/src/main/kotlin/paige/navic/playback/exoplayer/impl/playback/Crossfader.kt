/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.playback.exoplayer.impl.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** The longest crossfade the settings offer. */
const val MAX_CROSSFADE_SECONDS = 12

/**
 * How long two songs overlap, in milliseconds of the old song, or 0 for a normal change. A fade never
 * takes more than a third of either song, and one under a second is not worth hearing.
 */
internal fun crossfadeMs(seconds: Int, speed: Float, durationMs: Long, nextDurationMs: Long): Long {
	if (seconds <= 0 || durationMs <= 0 || nextDurationMs <= 0) return 0
	val length = minOf((seconds * 1000 * speed).toLong(), durationMs / 3, nextDurationMs / 3)
	return if (length < 1000) 0 else length
}

/** What the [Crossfader] needs from the owner of the players and the media session. */
@OptIn(UnstableApi::class)
interface CrossfadeDecks {
	/** The deck that belongs to the media session. */
	val deck: Deck

	/** A silent, paused deck with the same queue, ready to play the item at [index]. */
	fun prepareDeck(index: Int): Deck

	/** Moves the media session, the audio focus and all listeners to [next]. The old deck plays on. */
	fun switchTo(next: Deck)
}

/**
 * Overlaps the end of a song with the start of the next one.
 *
 * A player can only play one song at a time, so a second one gets ready with the same queue. When the
 * fade starts, it plays the next song and takes over the media session, while the old player plays its
 * song to the end and is then released. Neither song is interrupted.
 *
 * Anything the user does to the new song meanwhile (seek, skip, scratch) ends the fade. If the second
 * player is not ready in time, the songs change the normal way. Runs on the main thread.
 */
@OptIn(UnstableApi::class)
class Crossfader(
	private val decks: CrossfadeDecks,
	private val seconds: () -> Int,
	private val mustPlayToEnd: () -> Boolean
) : Player.Listener {
	private val scope = MainScope()
	private val shouldPlay = MutableStateFlow(false)
	private var job: Job? = null

	/** The deck that waits to come in, or during a fade the one that goes out. */
	private var other: Deck? = null
	private var isFading = false

	/** The last volume set here; any other value comes from the vinyl deck. */
	private var ownVolume = 1f

	private val player: ExoPlayer
		get() = decks.deck.player

	override fun onIsPlayingChanged(isPlaying: Boolean) {
		if (!isFading) restart()
	}

	override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) = followPause()

	override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int) = followPause()

	override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
		if (isFading) other?.player?.playbackParameters = playbackParameters else restart()
	}

	override fun onTimelineChanged(timeline: Timeline, reason: Int) {
		if (!isFading) restart()
	}

	override fun onRepeatModeChanged(repeatMode: Int) {
		if (!isFading) restart()
	}

	override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
		if (!isFading) restart()
	}

	override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = restart()

	override fun onPositionDiscontinuity(
		oldPosition: Player.PositionInfo,
		newPosition: Player.PositionInfo,
		reason: Int
	) {
		if (reason == Player.DISCONTINUITY_REASON_SEEK) restart()
	}

	override fun onVolumeChanged(volume: Float) {
		if (!isFading || volume == ownVolume) return
		// The vinyl deck owns the volume now, so ending the fade must not touch it.
		isFading = false
		restart()
	}

	fun release() {
		drop()
		scope.cancel()
	}

	private fun followPause() {
		shouldPlay.value = player.playWhenReady &&
			player.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE
		if (isFading) other?.player?.playWhenReady = shouldPlay.value
	}

	private fun restart() {
		drop()
		if (player.isPlaying) job = scope.launch { waitAndFade() }
	}

	private fun drop() {
		job?.cancel()
		end()
	}

	private fun end() {
		other?.player?.release()
		other = null
		if (isFading) setVolume(1f)
		isFading = false
	}

	private fun setVolume(volume: Float) {
		ownVolume = volume
		player.volume = volume
	}

	private suspend fun waitAndFade() {
		// The setting is read only near the end of the song, so a change counts for the playing song.
		waitUntilRemaining((MAX_CROSSFADE_SECONDS * 1000 * player.playbackParameters.speed).toLong() + PREPARE_MS)
		val fadeMs = fadeLength()
		if (fadeMs == 0L || player.duration - player.currentPosition < fadeMs) return
		waitUntilRemaining(fadeMs + PREPARE_MS)

		val next = decks.prepareDeck(nextIndex()).also { other = it }
		waitUntilRemaining(fadeMs)
		// Asked again: the sleep timer can have changed. A volume of 0 is a scratch.
		val isReady = next.player.playbackState == Player.STATE_READY
		if (!isReady || player.volume != 1f || fadeLength() == 0L) return end()
		fade(next)
	}

	private suspend fun fade(next: Deck) {
		val old = decks.deck
		isFading = true
		other = old
		ownVolume = 0f
		old.player.pauseAtEndOfMediaItems = true
		next.player.play()
		decks.switchTo(next)
		followPause()

		val total = (old.player.duration - old.player.currentPosition).coerceAtLeast(1)
		while (true) {
			shouldPlay.first { it }
			val remaining = old.player.duration - old.player.currentPosition
			// It pauses itself at the end of the song.
			if (remaining <= STEP_MS || !old.player.playWhenReady || old.player.playbackState == Player.STATE_IDLE) break
			val angle = (1f - remaining.toFloat() / total).coerceIn(0f, 1f) * PI.toFloat() / 2
			old.player.volume = cos(angle)
			setVolume(sin(angle))
			delay(STEP_MS)
		}
		end()
		job = scope.launch { waitAndFade() }
	}

	private suspend fun waitUntilRemaining(ms: Long) {
		while (true) {
			val wait = ((player.duration - player.currentPosition - ms) / player.playbackParameters.speed).toLong()
			if (wait <= 0) return
			delay(wait)
		}
	}

	/** Without repeat, so the change from the last song back to the first stays a normal one. */
	private fun nextIndex(): Int = player.currentTimeline.getNextWindowIndex(
		player.currentMediaItemIndex, Player.REPEAT_MODE_OFF, player.shuffleModeEnabled
	)

	private fun fadeLength(): Long {
		if (player.duration == C.TIME_UNSET || player.repeatMode == Player.REPEAT_MODE_ONE || mustPlayToEnd()) return 0
		val next = nextIndex()
		if (next == C.INDEX_UNSET) return 0
		val nextDuration = player.getMediaItemAt(next).mediaMetadata.durationMs ?: 0
		return crossfadeMs(seconds(), player.playbackParameters.speed, player.duration, nextDuration)
	}

	private companion object {
		const val PREPARE_MS = 10_000L
		const val STEP_MS = 20L
	}
}
