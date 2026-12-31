/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.component.sheet

import paige.navic.ui.navigation.Screen
import paige.navic.di.LocalNavStack
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.core.net.toUri
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material3.LinearProgressIndicator
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import android.provider.Settings
import android.os.Build
import android.content.Intent
import paige.navic.domain.manager.update.UpdateManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.koin.compose.koinInject
import paige.navic.R
import paige.navic.domain.manager.runtime.PreferenceManager
import paige.navic.ui.component.common.Markdown
import paige.navic.ui.theme.defaultFont

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChangelogSheet() {
	val preferenceManager = koinInject<PreferenceManager>()
	val updates = koinInject<UpdateManager>()
	val state by updates.state.collectAsStateWithLifecycle()
	// The version that the user closed the sheet for. Settings > About still offers it.
	var dismissed by rememberSaveable { mutableStateOf<String?>(null) }
	LifecycleStartEffect(updates) {
		if (state is UpdateManager.State.Unknown || state is UpdateManager.State.CheckFailed) updates.check()
		onStopOrDispose {}
	}

	val update = when (val state = state) {
		is UpdateManager.State.Available -> state.update.takeIf { it.version != dismissed }
		is UpdateManager.State.Installing -> state.update.takeIf { it.version != dismissed }
		else -> null
	}

	update?.let { update ->
		ModalBottomSheet(
			onDismissRequest = { dismissed = update.version },
			sheetState = rememberBottomSheetState(
				initialValue = SheetValue.Hidden,
				enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)
			)
		) {
			Column(
				modifier = Modifier
					.fillMaxWidth()
					.verticalScroll(rememberScrollState())
					.padding(horizontal = 16.dp)
			) {
				Column(
					modifier = Modifier.fillMaxWidth(),
					horizontalAlignment = Alignment.CenterHorizontally
				) {
					Text(
						text = stringResource(R.string.title_update),
						style = MaterialTheme.typography.titleLarge,
						fontFamily = defaultFont(round = 100f)
					)
					Text(
						stringResource(R.string.info_update, update.version),
						style = MaterialTheme.typography.bodyMedium
					)
				}

				Spacer(Modifier.height(8.dp))

				Markdown(
					text = update.notes,
					modifier = Modifier
						.heightIn(max = 400.dp)
						.fillMaxWidth()
						.clip(MaterialTheme.shapes.large)
						.background(MaterialTheme.colorScheme.surfaceContainerHigh)
						.verticalScroll(rememberScrollState())
						.padding(10.dp)
				)

				Spacer(Modifier.height(8.dp))
				Spacer(Modifier.weight(1f))

				UpdateButton(Modifier.fillMaxWidth())

				OutlinedButton(
					onClick = {
						dismissed = update.version
						preferenceManager.checkForUpdates = false
					},
					modifier = Modifier.fillMaxWidth(),
					shape = CircleShape
				) {
					Text(
						text = stringResource(R.string.action_dont_show_again),
						fontFamily = defaultFont(100)
					)
				}
			}
		}
	}
}

/** Installs the new version with one tap. The first time, Android asks to allow Wave to install apps. */
@Composable
fun UpdateButton(modifier: Modifier = Modifier) {
	val updates = koinInject<UpdateManager>()
	val state by updates.state.collectAsStateWithLifecycle()
	val backStack = LocalNavStack.current
	val context = LocalContext.current
	val install = { updates.install(backStack.filterIsInstance<Screen>()) }
	val permission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
		if (context.canInstallApps()) install()
	}

	Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
		val installing = state as? UpdateManager.State.Installing
		if (installing != null) LinearProgressIndicator(progress = { installing.progress }, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp))
		if ((state as? UpdateManager.State.Available)?.hasFailed == true) Text(
			stringResource(R.string.info_update_failed),
			color = MaterialTheme.colorScheme.error,
			style = MaterialTheme.typography.bodyMedium
		)
		Button(
			onClick = {
				if (context.canInstallApps()) install()
				else permission.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${context.packageName}".toUri()))
			},
			enabled = state is UpdateManager.State.Available,
			modifier = Modifier.fillMaxWidth(),
			shape = CircleShape
		) {
			Text(
				text = stringResource(if (installing != null) R.string.info_updating else R.string.action_update_app),
				fontFamily = defaultFont(100)
			)
		}
	}
}

private fun Context.canInstallApps() = Build.VERSION.SDK_INT < Build.VERSION_CODES.O || packageManager.canRequestPackageInstalls()
