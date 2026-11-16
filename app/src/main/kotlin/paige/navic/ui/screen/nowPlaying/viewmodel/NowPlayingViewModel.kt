/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.nowPlaying.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.koin.core.component.KoinComponent
import paige.navic.domain.repository.SongRepository
import paige.navic.playback.MediaPlayer

class NowPlayingViewModel(
    private val player: MediaPlayer,
    private val songRepository: SongRepository
) : ViewModel(), KoinComponent {
	val songIsStarred: StateFlow<Boolean>
		field = MutableStateFlow(false)

	val songRating: StateFlow<Int>
		field = MutableStateFlow(0)

	init {
		viewModelScope.launch {
			// Reload only on a new song: the 200 ms progress ticks would undo a fresh tap.
			player.uiState.map { it.currentSong?.id }.distinctUntilChanged().collect { id ->
				id?.let {
					songIsStarred.value = songRepository.isSongStarred(it)
					songRating.value = songRepository.getSongRating(it)
				}
			}
		}
	}

	fun starSong(starred: Boolean) {
		viewModelScope.launch {
			runCatching {
				player.uiState.value.currentSong?.let { song ->
					songIsStarred.value = starred
					if (starred) {
						songRepository.starSong(song.id)
					} else {
						songRepository.unstarSong(song.id)
					}
				}
			}
		}
	}

	fun rateSong(rating: Int) {
		viewModelScope.launch {
			runCatching {
				player.uiState.value.currentSong?.let { song ->
					songRating.value = rating
					songRepository.rateSong(song.id, rating)
				}
			}
		}
	}
}
