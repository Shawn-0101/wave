/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.lyrics

import paige.navic.ui.screen.queue.QueueScreen
import paige.navic.ui.screen.lyrics.component.ArcadePanel
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import paige.navic.domain.model.settings.NowPlayingLook
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import paige.navic.di.LocalNavStack
import paige.navic.di.LocalSheetState
import paige.navic.domain.manager.runtime.PreferenceManager
import paige.navic.domain.model.DomainSong
import paige.navic.domain.model.settings.ToolbarPosition
import paige.navic.playback.MediaPlayer
import paige.navic.ui.component.common.ErrorBox
import paige.navic.ui.component.layout.SheetScaffold
import paige.navic.ui.core.UiState
import paige.navic.ui.navigation.PersistentViewModelStoreOwner
import paige.navic.ui.navigation.Screen
import paige.navic.ui.screen.lyrics.component.LyricsScreenContent
import paige.navic.ui.screen.lyrics.component.LyricsScreenLoadingView
import paige.navic.ui.screen.lyrics.component.LyricsScreenPlaceholder
import paige.navic.ui.screen.lyrics.component.LyricsScreenToolbar
import paige.navic.ui.screen.lyrics.dialog.LyricsShareSheet
import paige.navic.ui.screen.lyrics.viewmodel.LyricsScreenViewModel
import paige.navic.ui.util.KeepScreenOn

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LyricsScreen(
	song: DomainSong?
) {
	val backStack = LocalNavStack.current

	val player = koinInject<MediaPlayer>()
	val playerState by player.uiState.collectAsStateWithLifecycle()

	val viewModel = koinViewModel<LyricsScreenViewModel>(
		key = song?.id,
		parameters = { parametersOf(song?.id) },
		viewModelStoreOwner = koinInject<PersistentViewModelStoreOwner>()
	)
	val lyricsState by viewModel.lyricsState.collectAsStateWithLifecycle()

	var isSelecting by rememberSaveable { mutableStateOf(false) }
	val selectedIndices = rememberSaveable { mutableStateListOf<Int>() }
	var wasPlayingBeforeSelection by rememberSaveable { mutableStateOf(false) }
	var shareSheetOpen by rememberSaveable { mutableStateOf(false) }

	val song = song ?: return LyricsScreenPlaceholder(
		onRefresh = { viewModel.refreshResults() }
	)
	val duration = song.duration
	val progressState = playerState.progress
	val currentDuration = duration * progressState.toDouble()

	val spatialSpec = MaterialTheme.motionScheme.slowSpatialSpec<Float>()
	val effectSpec = MaterialTheme.motionScheme.slowEffectsSpec<Float>()

	val toggleIsSelecting = {
		if (isSelecting) {
			isSelecting = false
			selectedIndices.clear()
			if (wasPlayingBeforeSelection) {
				player.resume()
			}
		} else {
			wasPlayingBeforeSelection = !playerState.isPaused
			player.pause()
			isSelecting = true
		}
	}

	// Closing lyrics mid-selection must not leave the music paused (rotation keeps the selection).
	val activity = LocalActivity.current
	val currentIsSelecting by rememberUpdatedState(isSelecting)
	val currentWasPlaying by rememberUpdatedState(wasPlayingBeforeSelection)
	DisposableEffect(player) {
		onDispose {
			if (currentIsSelecting && currentWasPlaying && activity?.isChangingConfigurations != true) player.resume()
		}
	}

	val sheetState = LocalSheetState.current
	val closeScope = rememberCoroutineScope()
	val animateToDismiss = {
		closeScope.launch {
			sheetState.hide()
		}.invokeOnCompletion {
			if (!sheetState.isVisible) {
				backStack.remove(Screen.Lyrics)
			}
		}
	}

	val preferenceManager = koinInject<PreferenceManager>()
	val isArcade = preferenceManager.nowPlayingLook == NowPlayingLook.Arcade
	var showQueue by rememberSaveable { mutableStateOf(false) }
	if (preferenceManager.lyricsKeepAlive) {
		KeepScreenOn()
	}

	SheetScaffold(
		toolbar = { windowInsets ->
			LyricsScreenToolbar(
				onDismissRequest = { animateToDismiss() },
				onShare = { shareSheetOpen = true },
				canShare = !showQueue && !(lyricsState as? UiState.Success)?.data?.lines.isNullOrEmpty(),
				isSelecting = isSelecting,
				toggleIsSelecting = toggleIsSelecting,
				windowInsets = windowInsets,
				selectedIndices = selectedIndices.toImmutableList()
			)
		},
		toolbarPosition = ToolbarPosition.Top
	) { contentPadding ->
		val lyrics: @Composable (PaddingValues) -> Unit = { padding ->
			AnimatedContent(
				targetState = lyricsState,
				modifier = Modifier.fillMaxSize(),
				transitionSpec = {
					ContentTransform(
						targetContentEnter = fadeIn(effectSpec) + scaleIn(spatialSpec, 0.8f),
						initialContentExit = fadeOut(effectSpec) + scaleOut(spatialSpec)
					)
				},
			) { lyricsState ->
				when (lyricsState) {
					is UiState.Error -> ErrorBox(
						error = lyricsState,
						modifier = Modifier.wrapContentSize(),
						onRetry = { viewModel.refreshResults() }
					)

					is UiState.Loading -> LyricsScreenLoadingView()
					is UiState.Success -> {
						LyricsScreenContent(
							data = lyricsState.data,
							onRefresh = { viewModel.refreshResults() },
							isSelecting = isSelecting,
							selectedIndices = selectedIndices.toImmutableList(),
							onAddSelectedIndex = { idx -> selectedIndices.add(idx) },
							onRemoveSelectedIndex = { idx -> selectedIndices.remove(idx) },
							onRestartAtIndex = { idx ->
								selectedIndices.clear()
								selectedIndices.add(idx)
							},
							duration = duration,
							currentDuration = currentDuration,
							contentPadding = padding
						)
					}
				}
			}
		}
		if (isArcade) ArcadePanel(
			showQueue = showQueue,
			onShowQueue = { showQueue = it },
			tabsEnabled = !isSelecting,
			modifier = Modifier.padding(contentPadding)
		) {
			if (showQueue) QueueScreen() else lyrics(PaddingValues())
		} else lyrics(contentPadding)

		if (shareSheetOpen) {
			val lyricsList = lyricsState.data?.lines?.map { line ->
				(line.time?.inWholeMilliseconds ?: 0L) to line.text
			}

			if (lyricsList != null) {
				val sortedIndices = selectedIndices.sorted()
				val stringsToShare = sortedIndices.mapNotNull { index ->
					lyricsList.getOrNull(index)?.second
				}.toImmutableList()

				LyricsShareSheet(
					song = song,
					selectedLyrics = stringsToShare,
					onDismiss = { shareSheetOpen = false },
					onShare = {
						shareSheetOpen = false
						// Leaving selection resumes the music that selecting paused.
						toggleIsSelecting()
					}
				)
			}
		}
	}
}
