/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.manager.playback

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import paige.navic.playback.MediaPlayer
import paige.navic.playback.SongChange
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Instant

sealed interface SleepTimerMode {
	data object Disabled : SleepTimerMode
	data class Time(val endTime: Instant) : SleepTimerMode
	data class Songs(val remaining: Int) : SleepTimerMode
	data object EndOfQueue : SleepTimerMode
}

/**
 * Songs the timer still waits for after [change], or null once it is done. "End of queue" ends when
 * the queue finishes or repeat-all wraps; "N songs" counts each song played through or skipped.
 */
internal fun sleepCountdown(endOfQueue: Boolean, remaining: Int, change: SongChange): Int? = when {
	change == SongChange.Ended -> null
	endOfQueue -> if (change == SongChange.Wrapped) null else remaining
	else -> (remaining - 1).takeIf { it > 0 }
}

class SleepTimerManager(
	private val player: MediaPlayer
) {
	private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
	private var job: Job? = null
	private var observerJob: Job? = null
	private var remainingSongs = 0

	private val _mode = MutableStateFlow<SleepTimerMode>(SleepTimerMode.Disabled)
	val mode = _mode.asStateFlow()

	val endTimeStamp: Instant?
		get() = (mode.value as? SleepTimerMode.Time)?.endTime

	val timeLeft: Duration?
		get() = endTimeStamp?.let { it - Clock.System.now() }

	fun startTimer(duration: Duration) {
		stopTimer()
		val endTime = Clock.System.now() + duration
		_mode.value = SleepTimerMode.Time(endTime)

		job = scope.launch {
			delay(duration)
			player.pause()
			stopTimer()
		}
	}

	fun startSongsTimer(count: Int) {
		stopTimer()
		remainingSongs = count
		_mode.value = SleepTimerMode.Songs(count)
		observeSongs()
	}

	fun startEndOfQueueTimer() {
		stopTimer()
		if (player.uiState.value.activeIndex == -1) return
		_mode.value = SleepTimerMode.EndOfQueue
		observeSongs()
	}

	private fun observeSongs() {
		observerJob?.cancel()
		observerJob = scope.launch {
			// Only real song changes count: queue edits move the index but nothing was played.
			player.songChanges.collect { change ->
				val left = sleepCountdown(_mode.value is SleepTimerMode.EndOfQueue, remainingSongs, change)
				if (left == null) {
					player.pause()
					stopTimer()
				} else {
					remainingSongs = left
					if (_mode.value is SleepTimerMode.Songs) _mode.value = SleepTimerMode.Songs(left)
				}
			}
		}
	}

	fun stopTimer() {
		job?.cancel()
		job = null
		observerJob?.cancel()
		observerJob = null
		remainingSongs = 0
		_mode.value = SleepTimerMode.Disabled
	}
}
