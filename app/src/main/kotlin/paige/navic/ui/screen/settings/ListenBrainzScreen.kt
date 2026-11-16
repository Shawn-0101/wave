/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import paige.navic.R
import paige.navic.domain.repository.ListenBrainzRepository
import paige.navic.ui.component.layout.NestedTopBar
import paige.navic.ui.component.layout.NestedTopBarDefaults
import paige.navic.util.Logger

/** Runs link and unlink in viewModelScope so rotating mid-request doesn't cancel them. */
class ListenBrainzViewModel(private val repository: ListenBrainzRepository) : ViewModel() {
	var user by mutableStateOf(repository.user)
		private set
	var serverLinked by mutableStateOf<Boolean?>(null)
		private set
	var busy by mutableStateOf(false)
		private set
	var error by mutableStateOf<Int?>(null)
		private set

	init {
		if (user.isNotEmpty()) viewModelScope.launch { serverLinked = repository.isServerLinked() }
	}

	fun link(token: String) {
		busy = true
		error = null
		viewModelScope.launch {
			try {
				val link = repository.link(token)
				if (link == null) {
					error = R.string.listenbrainz_invalid_token
				} else {
					serverLinked = link.scrobbling
					user = link.user
				}
			} catch (e: Exception) {
				if (e is CancellationException) throw e
				Logger.e("ListenBrainz", "Failed to link account", e)
				error = R.string.listenbrainz_network_error
			} finally {
				busy = false
			}
		}
	}

	fun unlink(serverToo: Boolean) {
		busy = true
		error = null
		viewModelScope.launch {
			if (repository.unlink(serverToo)) {
				user = ""
				serverLinked = null
			} else {
				error = R.string.listenbrainz_unlink_failed
			}
			busy = false
		}
	}
}

@Composable
fun SettingsListenBrainzScreen() {
	val repository = koinInject<ListenBrainzRepository>()
	val viewModel = viewModel { ListenBrainzViewModel(repository) }
	val user = viewModel.user
	val busy = viewModel.busy
	val error = viewModel.error
	var token by rememberSaveable { mutableStateOf("") }
	// Don't keep the token around once it is stored.
	LaunchedEffect(user) { if (user.isNotEmpty()) token = "" }

	Scaffold(
		topBar = {
			NestedTopBar(
				title = { Text(stringResource(R.string.title_listenbrainz)) },
				navigationAction = { NestedTopBarDefaults.NavigationAction() }
			)
		}
	) { innerPadding ->
		Column(
			modifier = Modifier
				.padding(innerPadding)
				.verticalScroll(rememberScrollState())
				.padding(16.dp),
			verticalArrangement = Arrangement.spacedBy(16.dp)
		) {
			if (user.isEmpty()) {
				Text(stringResource(R.string.listenbrainz_intro))
				OutlinedTextField(
					value = token,
					onValueChange = { token = it.trim() },
					modifier = Modifier.fillMaxWidth(),
					label = { Text(stringResource(R.string.listenbrainz_token)) },
					singleLine = true,
					visualTransformation = PasswordVisualTransformation(),
					keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
				)
				Button(
					enabled = token.isNotEmpty() && !busy,
					onClick = { viewModel.link(token) }
				) {
					Text(stringResource(R.string.action_link_account))
				}
			} else {
				Text(stringResource(R.string.listenbrainz_linked_as, user))
				when (viewModel.serverLinked) {
					true -> Text(stringResource(R.string.listenbrainz_scrobbling_on))
					false -> Text(stringResource(R.string.listenbrainz_scrobbling_off))
					null -> Text(stringResource(R.string.listenbrainz_scrobbling_unknown))
				}
				OutlinedButton(enabled = !busy, onClick = { viewModel.unlink(serverToo = true) }) {
					Text(stringResource(R.string.action_unlink_account))
				}
				if (error == R.string.listenbrainz_unlink_failed) {
					OutlinedButton(enabled = !busy, onClick = { viewModel.unlink(serverToo = false) }) {
						Text(stringResource(R.string.action_unlink_app_only))
					}
				}
			}
			error?.let { Text(stringResource(it)) }
		}
	}
}
