/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.nowPlaying

import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.runtime.mutableStateOf
import paige.navic.ui.screen.nowPlaying.component.rows.NowPlayingInfoRow
import paige.navic.ui.screen.nowPlaying.component.ArcadeControls
import paige.navic.ui.screen.nowPlaying.component.ArcadeBlocksHeight
import paige.navic.ui.component.common.rememberArcadeBlocks
import paige.navic.ui.component.common.ArcadeStars
import paige.navic.ui.component.common.ArcadeBlocks
import androidx.compose.foundation.layout.height
import paige.navic.domain.model.settings.NowPlayingLook
import paige.navic.ui.component.common.BackgroundWaves
import paige.navic.domain.model.settings.NowPlayingBackgroundReaction
import paige.navic.ui.component.common.rememberAudioMotion
import paige.navic.ui.screen.nowPlaying.component.StandbyEffects
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.plus
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.dropUnlessResumed
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import paige.navic.R
import paige.navic.di.LocalNavStack
import paige.navic.di.LocalSheetState
import paige.navic.domain.manager.runtime.PreferenceManager
import paige.navic.domain.model.settings.NowPlayingBackgroundStyle
import paige.navic.domain.model.settings.ToolbarPosition
import paige.navic.playback.MediaPlayer
import paige.navic.ui.component.common.BlendBackground
import paige.navic.ui.component.layout.SheetScaffold
import paige.navic.ui.component.layout.TopBarButton
import paige.navic.ui.component.toolbar.SheetActionButton
import paige.navic.ui.component.toolbar.SheetToolbar
import paige.navic.ui.icons.Icons
import paige.navic.ui.icons.outlined.KeyboardArrowDown
import paige.navic.ui.icons.outlined.List
import paige.navic.ui.icons.outlined.Lyrics
import paige.navic.ui.navigation.Screen
import paige.navic.ui.screen.nowPlaying.component.controls.NowPlayingArtworkPager
import paige.navic.ui.screen.nowPlaying.component.rows.NowPlayingControlsRow
import paige.navic.ui.screen.nowPlaying.viewmodel.NowPlayingViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NowPlayingScreen() {
	val preferenceManager = koinInject<PreferenceManager>()
	val player = koinInject<MediaPlayer>()
	val backStack = LocalNavStack.current

	val currentScreen = backStack.lastOrNull()
	val isPlayerCurrent = currentScreen is Screen.NowPlaying
		|| currentScreen is Screen.Queue
		|| currentScreen is Screen.PlaybackSpeed
		|| currentScreen is Screen.SongDetailSheet

	val playerState by player.uiState.collectAsStateWithLifecycle()
	val song = playerState.currentSong

	val viewModel = koinViewModel<NowPlayingViewModel> { parametersOf(player) }
	val songIsStarred by viewModel.songIsStarred.collectAsStateWithLifecycle()
	val songRating by viewModel.songRating.collectAsStateWithLifecycle()

	val reaction = preferenceManager.nowPlayingBackgroundReaction
	val isArcade = preferenceManager.nowPlayingLook == NowPlayingLook.Arcade
	val audioMotion = rememberAudioMotion(
		// Pulse is only drawn by the Dynamic background; don't run the frame loop for nothing.
		// Audio offload skips the level processor, so there is nothing to react to.
		active = !playerState.isPaused && !preferenceManager.audioOffload && (isArcade || reaction == NowPlayingBackgroundReaction.Waves ||
			(reaction == NowPlayingBackgroundReaction.Pulse &&
				preferenceManager.nowPlayingBackgroundStyle == NowPlayingBackgroundStyle.Dynamic))
	)
	val arcadeBlocks = if (isArcade) rememberArcadeBlocks(
		audioMotion, active = !playerState.isPaused && currentScreen !is Screen.Queue
	) else null
	// Uptime of the last touch; a plain array so finger moves don't recompose the player.
	val lastTouch = remember { longArrayOf(SystemClock.uptimeMillis()) }

	val sheetState = LocalSheetState.current
	val closeScope = rememberCoroutineScope()
	val animateToDismiss = dropUnlessResumed {
		closeScope.launch {
			sheetState.hide()
		}.invokeOnCompletion {
			if (!sheetState.isVisible) {
				backStack.remove(Screen.NowPlaying)
			}
		}
	}

	SheetScaffold(
		toolbar = { windowInsets ->
			SheetToolbar(
				modifier = Modifier.alpha(if (isPlayerCurrent) 1f else 0f),
				windowInsets = windowInsets,
				title = {
					if (!isArcade) Text(stringResource(R.string.title_now_playing))
				},
				navigationIcon = {
					TopBarButton(
						onClick = animateToDismiss,
						content = {
							Icon(
								imageVector = Icons.Outlined.KeyboardArrowDown,
								contentDescription = stringResource(R.string.action_navigate_back)
							)
						}
					)
				},
				actions = {
					SheetActionButton(
						icon = Icons.Outlined.Lyrics,
						contentDescription = stringResource(R.string.action_lyrics),
						onClick = dropUnlessResumed { backStack.add(Screen.Lyrics) },
						isStartRounded = true
					)
					SheetActionButton(
						icon = Icons.Outlined.List,
						contentDescription = stringResource(R.string.action_queue),
						onClick = dropUnlessResumed { backStack.add(Screen.Queue) },
						isEndRounded = true
					)
				}
			)
		}
	) { contentPadding ->
		var screen by remember { mutableStateOf<LayoutCoordinates?>(null) }
		var controlsEnd by remember { mutableStateOf(Dp.Unspecified) }
		val density = LocalDensity.current
		Box(Modifier.fillMaxSize().onPlaced { screen = it }) {
			if (arcadeBlocks != null) {
				ArcadeStars(arcadeBlocks)
			} else if (preferenceManager.nowPlayingBackgroundStyle
				== NowPlayingBackgroundStyle.Dynamic
			) {
				BlendBackground(
					coverArtId = song?.coverArtId,
					isPaused = playerState.isPaused || currentScreen is Screen.Queue,
					reactiveLevel = if (
						preferenceManager.nowPlayingBackgroundReaction == NowPlayingBackgroundReaction.Pulse
					) {
						{ audioMotion.level.floatValue }
					} else null
				)
			}
			if (!isArcade && preferenceManager.nowPlayingBackgroundReaction == NowPlayingBackgroundReaction.Waves) {
				BackgroundWaves(
					level = { audioMotion.level.floatValue },
					intensity = { audioMotion.intensity.floatValue },
					bands = { audioMotion.bands },
					active = !playerState.isPaused && currentScreen !is Screen.Queue
				)
			}
			// The highest block is just below the controls, or below the panel with the lyrics.
			val blocksHeight = if (isPlayerCurrent) controlsEnd else ArcadeBlocksHeight
			if (arcadeBlocks != null && blocksHeight.isSpecified) ArcadeBlocks(
				arcadeBlocks,
				Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(blocksHeight)
			)
			if (!isPlayerCurrent) return@Box
			BoxWithConstraints(
				modifier = Modifier
					.padding(horizontal = if (isArcade) 0.dp else 8.dp)
					.fillMaxSize()
			) {
				val isLandscape = maxWidth > maxHeight
				val toolbarPosition = preferenceManager.nowPlayingToolbarPosition
				val padding = when {
					isLandscape -> contentPadding
					toolbarPosition == ToolbarPosition.Top -> contentPadding.plus(
						PaddingValues(
							bottom = 40.dp
						)
					)

					toolbarPosition == ToolbarPosition.Bottom -> contentPadding.plus(
						PaddingValues(
							top = 40.dp
						)
					)

					else -> contentPadding
				}
				val controls: @Composable (Modifier) -> Unit = { controlsModifier ->
					if (isArcade) ArcadeControls(
						isLandscape,
						onPlaced = { controls ->
							screen?.takeIf { it.isAttached }?.let {
								controlsEnd = with(density) { (it.size.height - it.localBoundingBoxOf(controls).bottom).toDp() }.coerceAtLeast(0.dp)
							}
						},
						modifier = controlsModifier
					) {
						NowPlayingInfoRow(
							songIsStarred = songIsStarred,
							onSetSongIsStarred = { viewModel.starSong(it) },
							songRating = songRating,
							onSetSongRating = { viewModel.rateSong(it) }
						)
					} else NowPlayingControlsRow(
						modifier = controlsModifier,
						isLandscape = isLandscape,
						songIsStarred = songIsStarred,
						onSetSongIsStarred = { viewModel.starSong(it) },
						songRating = songRating,
						onSetSongRating = { viewModel.rateSong(it) }
					)
				}
				// TODO: figure out why artwork pager unnecessarily resizes when you drag the sheet
				if (isLandscape) {
					if (preferenceManager.landscapeStandby && !playerState.isPaused) {
						// Sheets over the player (queue, speed, menus) take touches we can't see; don't dim under them.
						StandbyEffects(lastTouch, dimAllowed = currentScreen is Screen.NowPlaying)
					}
					Row(
						modifier = Modifier
							.fillMaxSize()
							.pointerInput(Unit) {
								awaitPointerEventScope {
									while (true) {
										awaitPointerEvent(PointerEventPass.Initial)
										lastTouch[0] = SystemClock.uptimeMillis()
									}
								}
							}
							.padding(padding),
						horizontalArrangement = Arrangement.SpaceEvenly,
						verticalAlignment = Alignment.CenterVertically
					) {
						NowPlayingArtworkPager(
							modifier = Modifier
								.weight(1f)
								.fillMaxHeight(),
							isLandscape = true
						)
						controls(Modifier.weight(1f).fillMaxHeight())
					}
				} else {
					Column(
						modifier = Modifier
							.fillMaxSize()
							.padding(padding),
						horizontalAlignment = Alignment.CenterHorizontally,
						verticalArrangement = Arrangement.Center
					) {
						NowPlayingArtworkPager(
							modifier = Modifier
								.weight(1f)
								.fillMaxWidth(),
							isLandscape = false
						)
						controls(Modifier.weight(1f))
					}
				}
			}
		}
	}
}
