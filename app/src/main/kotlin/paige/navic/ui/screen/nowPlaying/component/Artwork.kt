/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.nowPlaying.component

import paige.navic.domain.model.settings.NowPlayingLook
import paige.navic.ui.component.common.VinylDisc
import paige.navic.ui.component.common.VinylState
import androidx.compose.runtime.remember
import androidx.compose.runtime.DisposableEffect
import paige.navic.playback.exoplayer.impl.playback.Scratcher
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import paige.navic.domain.model.settings.NowPlayingArtworkStyle
import paige.navic.domain.manager.runtime.PreferenceManager
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import paige.navic.R
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.koin.compose.koinInject
import paige.navic.domain.model.DomainSong
import paige.navic.playback.MediaPlayer
import paige.navic.ui.component.common.CoverArt
import paige.navic.ui.icons.Icons
import paige.navic.ui.icons.filled.Note

@Composable
fun NowPlayingArtwork(
	modifier: Modifier = Modifier,
	onClick: (() -> Unit)?,
	isLandscape: Boolean,
	song: DomainSong,
	swapping: Boolean = false,
	recordMotion: GraphicsLayerScope.() -> Unit = {}
) {
	val player = koinInject<MediaPlayer>()
	val preferenceManager = koinInject<PreferenceManager>()
	val playerState by player.uiState.collectAsStateWithLifecycle()

	val vinylState = remember { VinylState() }
	val padding by animateDpAsState(
		// A record held for a brake pauses the music but shouldn't shrink under the finger.
		targetValue = if (playerState.isPaused && !vinylState.held)
			48.dp
		else 16.dp
	)
	Box(
		modifier = modifier,
		contentAlignment = Alignment.Center
	) {
		val artworkModifier = Modifier
			.aspectRatio(1f)
			.then(if (isLandscape) Modifier.fillMaxHeight() else Modifier.fillMaxSize())
			.padding(padding)
		val isArcade = preferenceManager.nowPlayingLook == NowPlayingLook.Arcade
		if (isArcade || preferenceManager.nowPlayingArtworkStyle == NowPlayingArtworkStyle.Vinyl) {
			// While records are being swapped, neither the old nor the new one is on the platter yet.
			val isCurrent = playerState.currentSong?.id == song.id && !swapping
			val context = LocalContext.current
			val scope = rememberCoroutineScope()
			val scratcher = remember { Scratcher() }
			val recordLabel = stringResource(if (playerState.isPaused) R.string.action_play else R.string.action_pause)
			DisposableEffect(scratcher) {
				onDispose {
					// Leaving mid-scratch must not leave the player muted or stuck scrubbing.
					scratcher.stop()
					if (vinylState.held) {
						player.setMuted(false)
						player.setScrubbing(false)
						vinylState.held = false
					}
				}
			}
			VinylDisc(
				coverArtId = song.coverArtId,
				spinning = !playerState.isPaused && isCurrent,
				state = vinylState,
				armDown = isCurrent && (!playerState.isPaused || vinylState.held),
				progress = if (isCurrent) playerState.progress else 0f,
				recordModifier = Modifier.graphicsLayer(recordMotion),
				isPixelated = isArcade,
				// The record you can play with is the one on the platter; tap and drag act on it.
				modifier = if (isCurrent) artworkModifier
						.semantics {
							role = Role.Button
							contentDescription = recordLabel
							onClick(label = recordLabel) { player.togglePlay(); true }
						}
						.vinylDeck(vinylState, player, scope, context, scratcher, scratchSound = !preferenceManager.audioOffload) else artworkModifier
			)
			return@Box
		}
		CoverArt(
			coverArtId = song.coverArtId,
			modifier = artworkModifier.graphicsLayer(recordMotion),
			shadowElevation = 8.dp,
			contentDescription = if (onClick != null) stringResource(R.string.action_lyrics) else null,
			onClick = onClick
		)
		if (song.coverArtId == null) {
			Icon(
				imageVector = Icons.Filled.Note,
				contentDescription = null,
				tint = MaterialTheme.colorScheme.onSurface.copy(alpha = .38f),
				modifier = Modifier.size(96.dp)
			)
		}
	}
}
