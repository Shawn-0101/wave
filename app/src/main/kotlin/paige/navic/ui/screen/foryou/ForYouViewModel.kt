/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.foryou

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import paige.navic.domain.repository.ListenBrainzException
import paige.navic.domain.repository.ListenBrainzRepository
import paige.navic.domain.repository.Recommendations
import paige.navic.util.Logger

sealed interface ForYouState {
	data object Loading : ForYouState
	data object NotLinked : ForYouState
	data object Empty : ForYouState
	data class Failed(val reason: ForYouError) : ForYouState
	data class Ready(val recommendations: Recommendations) : ForYouState
}

enum class ForYouError { TokenInvalid, RateLimited, Connection }

internal fun forYouError(e: Throwable): ForYouError = when ((e as? ListenBrainzException)?.status) {
	401, 403 -> ForYouError.TokenInvalid
	429 -> ForYouError.RateLimited
	else -> ForYouError.Connection
}

class ForYouViewModel(
	private val repository: ListenBrainzRepository
) : ViewModel() {
	private val _state = MutableStateFlow<ForYouState>(ForYouState.Loading)
	val state: StateFlow<ForYouState> = _state.asStateFlow()

	private var loadJob: Job? = null

	init {
		load()
	}

	/** Reloads unless recommendations are showing or loading. */
	fun reloadIfStale() {
		if (_state.value == ForYouState.NotLinked || _state.value is ForYouState.Failed) load()
	}

	/** [refresh] skips the cached result, for an explicit retry. */
	fun load(refresh: Boolean = false) {
		// an older load could finish last and overwrite the newer state
		loadJob?.cancel()
		if (repository.user.isEmpty()) {
			_state.value = ForYouState.NotLinked
			return
		}
		_state.value = ForYouState.Loading
		loadJob = viewModelScope.launch {
			_state.value = try {
				val result = repository.recommendations(refresh) { partial ->
					if (partial.library.isNotEmpty() || partial.discover.isNotEmpty()) {
						_state.value = ForYouState.Ready(partial)
					}
				}
				if (result.library.isEmpty() && result.discover.isEmpty()) {
					ForYouState.Empty
				} else {
					ForYouState.Ready(result)
				}
			} catch (e: Exception) {
				if (e is CancellationException) throw e
				Logger.e("ForYouViewModel", "Failed to load recommendations", e)
				ForYouState.Failed(forYouError(e))
			}
		}
	}
}
