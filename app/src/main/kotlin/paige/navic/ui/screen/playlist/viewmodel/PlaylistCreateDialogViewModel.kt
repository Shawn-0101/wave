/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.playlist.viewmodel

import androidx.compose.foundation.text.input.TextFieldState
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import paige.navic.R
import androidx.compose.foundation.text.input.clearText
import paige.navic.database.mapper.toDomainModel
import paige.navic.domain.repository.DbRepository
import paige.navic.domain.manager.session.SessionManager
import paige.navic.domain.manager.ui.SnackBarManager
import paige.navic.domain.model.DomainPlaylist
import paige.navic.ui.core.UiState
import paige.navic.ui.viewmodel.AsyncViewModel

class PlaylistCreateDialogViewModel(
	private val songIds: List<String>,
	private val dbRepository: DbRepository,
	private val sessionManager: SessionManager,
	private val snackBarManager: SnackBarManager
) : AsyncViewModel<Nothing?>(UiState.Success(null)) {
	private val _events = Channel<Event>()
	val events = _events.receiveAsFlow()

	val name = TextFieldState()

	fun create() {
		launch {
			setLoading()
			val playlist = sessionManager.api.createPlaylist(
				name = name.text.toString(),
				songIds = songIds
			)
			// store it with its songs so it opens filled; the dialog result comes from the
			// server reply, not a DB re-read, because a running sync may race the insert
			dbRepository.syncPlaylist(playlist.id)
				.onFailure { runCatching { dbRepository.storePlaylist(playlist) } }
			snackBarManager.notify(R.string.notice_created_playlist, playlist.name)
			name.clearText()
			setSuccess(null)
			_events.send(Event.Dismiss(playlist.toDomainModel()))
		}
	}

	sealed class Event {
		data class Dismiss(val playlist: DomainPlaylist) : Event()
	}
}
