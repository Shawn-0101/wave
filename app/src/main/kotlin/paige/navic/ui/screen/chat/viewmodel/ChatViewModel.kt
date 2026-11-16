/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.chat.viewmodel

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.zt64.subsonic.api.model.ChatMessage
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import paige.navic.R
import paige.navic.domain.manager.session.SessionManager
import paige.navic.domain.manager.ui.SnackBarManager
import paige.navic.ui.core.UiState
import paige.navic.util.Logger
import kotlin.time.Duration.Companion.seconds

class ChatViewModel(
	private val sessionManager: SessionManager,
	private val snackBarManager: SnackBarManager
) : ViewModel() {
	val state: StateFlow<UiState<ImmutableList<ChatMessage>>>
		field = MutableStateFlow<UiState<ImmutableList<ChatMessage>>>(UiState.Loading<ImmutableList<ChatMessage>>())

	val isSendingMessage: StateFlow<Boolean>
		field = MutableStateFlow(false)

	val events: SharedFlow<Event>
		field = MutableSharedFlow<Event>()

	val inputState = TextFieldState()

	/** Refreshes every 10 s for as long as the caller (the visible Chat screen) keeps it running. */
	suspend fun pollMessages() {
		while (currentCoroutineContext().isActive) {
			refreshMessages()
			delay(10.seconds)
		}
	}

	fun refreshMessages() {
		viewModelScope.launch {
			// Background refreshes keep the messages on screen; only the first load shows a spinner.
			if (state.value.data == null) state.value = UiState.Loading()
			try {
				state.value =
					UiState.Success(sessionManager.api.getChatMessages().toPersistentList())
			} catch (ex: Exception) {
				state.value = UiState.Error(ex, state.value.data)
				Logger.e("ChatViewModel", "could not refresh messages", ex)
			}
		}
	}

	fun sendMessage() {
		val text = inputState.text.toString()
		if (text.isBlank() || isSendingMessage.value) return
		viewModelScope.launch {
			isSendingMessage.value = true
			try {
				sessionManager.api.addChatMessage(text)
				// Only a posted message leaves the box; a failed one stays so it can be resent.
				inputState.clearText()
				refreshMessages()
				events.emit(Event.ScrollDown)
			} catch (ex: Exception) {
				Logger.e("ChatViewModel", "could not send message", ex)
				snackBarManager.notify(R.string.notice_chat_send_failed)
			}
			isSendingMessage.value = false
		}
	}

	sealed class Event {
		object ScrollDown : Event()
	}
}
