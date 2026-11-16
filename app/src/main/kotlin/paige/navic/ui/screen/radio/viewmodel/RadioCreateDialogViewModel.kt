/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.radio.viewmodel

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import paige.navic.R
import paige.navic.domain.manager.session.SessionManager
import paige.navic.domain.manager.ui.SnackBarManager
import paige.navic.ui.core.UiState
import paige.navic.ui.viewmodel.AsyncViewModel

class RadioCreateDialogViewModel(
	private val sessionManager: SessionManager,
	private val snackBarManager: SnackBarManager
) : AsyncViewModel<Nothing?>(UiState.Success(null)) {
	private val _events = Channel<Event>()
	val events = _events.receiveAsFlow()

	val name = TextFieldState()
	val streamUrl = TextFieldState()
	val homepageUrl = TextFieldState()

	fun create() {
		launch {
			setLoading()
			sessionManager.api.createInternetRadioStation(
				name = name.text.toString().trim(),
				streamUrl = streamUrl.text.toString().trim(),
				homepageUrl = homepageUrl.text.toString().trim().takeIf { it.isNotBlank() }
			)
			snackBarManager.notify(R.string.notice_created_radio, name.text.toString())
			// The next + starts from an empty form instead of creating a duplicate.
			name.clearText()
			streamUrl.clearText()
			homepageUrl.clearText()
			setSuccess(null)
			_events.send(Event.Dismiss)
		}
	}

	fun resetError() {
		if (uiState.value is UiState.Error) setSuccess(null)
	}

	sealed class Event {
		object Dismiss : Event()
	}
}
