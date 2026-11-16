/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.song.viewmodel

import androidx.lifecycle.viewModelScope
import androidx.paging.cachedIn
import kotlinx.coroutines.flow.MutableStateFlow
import paige.navic.domain.manager.runtime.PreferenceManager
import paige.navic.domain.manager.session.connectivity.ReachabilityFlow
import paige.navic.domain.manager.session.SessionManager
import paige.navic.domain.manager.session.SessionState
import paige.navic.domain.model.DomainFilter
import paige.navic.domain.model.DomainSong
import paige.navic.domain.model.DomainSongListType
import paige.navic.domain.model.toBitmask
import paige.navic.domain.model.toDomainFilters
import paige.navic.domain.repository.SongRepository
import paige.navic.playback.MediaPlayer
import paige.navic.ui.viewmodel.SelectableViewModel


class SongListViewModel(
	initialListType: DomainSongListType? = null,
	initialFilters: Set<DomainFilter>? = null,
	private val repository: SongRepository,
	private val sessionManager: SessionManager,
	private val preferenceManager: PreferenceManager,
	reachability: ReachabilityFlow
) : SelectableViewModel<DomainSong>() {

	// built-in lists (Most played, Recently added) keep their own fixed sort and never touch the Songs tab's
	private val persist = initialListType == null && initialFilters == null

	val selectedSorting = MutableStateFlow(initialListType ?: preferenceManager.songSortType)

	val selectedReversed = MutableStateFlow(persist && preferenceManager.songSortReversed)

	val selectedFilters = MutableStateFlow(
		initialFilters ?: preferenceManager.songFilters.toDomainFilters()
	)

	val isReachable = reachability.isReachable

	init {
		launch {
			sessionManager.sessionState.collect { if (it is SessionState.Authenticated) refreshSongs(false) }
		}
	}

	fun refreshSongs(fullRefresh: Boolean) = launch {
		items = repository.getSongs(
			fullRefresh,
			selectedSorting.value,
			selectedReversed.value,
			selectedFilters.value
		).cachedIn(viewModelScope)
	}

	fun playAll(player: MediaPlayer, shuffle: Boolean) = launch {
		val songs = repository.getAllSongs(selectedSorting.value, selectedReversed.value, selectedFilters.value)
		if (songs.isNotEmpty()) player.playNow(if (shuffle) songs.shuffled() else songs)
	}

	fun starSong(isStarred: Boolean) {
		launch {
			val selection = selected ?: return@launch
			if (isStarred) {
				repository.starSong(selection.id)
			} else {
				repository.unstarSong(selection.id)
			}
		}
	}

	fun starSongs(songIds: Collection<String>) {
		launch {
			// no refreshSongs: Room paging updates the rows itself, a new Pager would jump to the top
			songIds.forEach { repository.starSong(it) }
		}
	}

	fun rateSelectedSong(rating: Int) {
		launch {
			val selection = selected ?: return@launch
			repository.rateSong(selection.id, rating)
		}
	}

	fun setSorting(sorting: DomainSongListType) {
		selectedSorting.value = sorting
		if (persist) preferenceManager.songSortType = sorting
		refreshSongs(false)
	}

	fun setReversed(reversed: Boolean) {
		selectedReversed.value = reversed
		if (persist) preferenceManager.songSortReversed = reversed
		refreshSongs(false)
	}

	fun toggleFilter(filter: DomainFilter) {
		val current = selectedFilters.value
		val newFilters = if (current.contains(filter)) {
			current - filter
		} else {
			current + filter
		}
		selectedFilters.value = newFilters
		if (persist) preferenceManager.songFilters = newFilters.toBitmask()
		refreshSongs(false)
	}
}
