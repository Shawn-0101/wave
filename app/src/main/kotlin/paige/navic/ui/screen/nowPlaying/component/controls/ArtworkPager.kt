/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.nowPlaying.component.controls

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.dropUnlessResumed
import org.koin.compose.koinInject
import paige.navic.di.LocalNavStack
import paige.navic.domain.manager.runtime.PreferenceManager
import paige.navic.domain.model.settings.CoverArtTapAction
import paige.navic.playback.MediaPlayer
import paige.navic.ui.navigation.Screen
import paige.navic.ui.screen.nowPlaying.component.NowPlayingArtwork

/** Picking the record up: it rises a little before leaving. */
private const val LIFT_MS = 140
private const val CARRY_OFF_MS = 220
private const val SET_DOWN_MS = 300
private const val SETTLE_MS = 140
private const val LIFT_SCALE = .06f
private const val SWIPE_TO_SKIP_DP = 72

/**
 * Shows the playing song's record. Changing songs swaps the record in place: it's lifted, carried
 * off, and the next one is set down, instead of the pages sliding sideways. Swiping beside the
 * record still skips.
 */
@Composable
fun NowPlayingArtworkPager(
	modifier: Modifier = Modifier,
	isLandscape: Boolean
) {
	val backStack = LocalNavStack.current
	val preferenceManager = koinInject<PreferenceManager>()
	val player = koinInject<MediaPlayer>()
	val playerState by player.uiState.collectAsStateWithLifecycle()
	val current = playerState.currentSong ?: return

	var shown by remember { mutableStateOf(current) }
	// 0 resting, 1 fully raised off the platter.
	val lift = remember { Animatable(0f) }
	// 0 on the platter, 1 carried away out of sight.
	val away = remember { Animatable(0f) }
	var nudge by remember { mutableFloatStateOf(0f) }

	LaunchedEffect(current.id) {
		if (current.id == shown.id) {
			// Same record, perhaps after an interrupted swap: just set it back down.
			away.animateTo(0f, tween(SET_DOWN_MS, easing = LinearOutSlowInEasing))
			lift.animateTo(0f, tween(SETTLE_MS))
			return@LaunchedEffect
		}
		lift.animateTo(1f, tween(LIFT_MS))
		away.animateTo(1f, tween(CARRY_OFF_MS, easing = FastOutLinearInEasing))
		shown = current
		away.animateTo(0f, tween(SET_DOWN_MS, easing = LinearOutSlowInEasing))
		lift.animateTo(0f, tween(SETTLE_MS))
	}

	// derived, so the pager doesn't recompose on every frame of the swap animation
	val swapping by remember(current.id) { derivedStateOf { shown.id != current.id || lift.value > 0f } }
	val recordMotion: GraphicsLayerScope.() -> Unit = {
		val scale = 1f + LIFT_SCALE * lift.value
		scaleX = scale
		scaleY = scale
		translationY = -size.height * .55f * away.value
		translationX = nudge
		alpha = 1f - away.value
	}

	Box(
		modifier = modifier
			.padding(horizontal = if (isLandscape) 0.dp else 8.dp)
			.pointerInput(preferenceManager.swipeToSkip) {
				if (!preferenceManager.swipeToSkip) return@pointerInput
				var dragged = 0f
				detectHorizontalDragGestures(
					onDragStart = { dragged = 0f },
					onDragCancel = { nudge = 0f },
					onDragEnd = {
						nudge = 0f
						val state = player.uiState.value
						val step = when {
							dragged < -SWIPE_TO_SKIP_DP.dp.toPx() -> 1
							dragged > SWIPE_TO_SKIP_DP.dp.toPx() -> -1
							else -> 0
						}
						val target = state.activeIndex + step
						if (step != 0 && target in state.activeQueue.indices) {
							// Skipping while paused stays paused, like Spotify and Apple Music.
							player.playAt(target, play = !state.isPaused)
						}
					}
				) { change, amount ->
					change.consume()
					dragged += amount
					// The record leans a little with the swipe so it feels caught.
					nudge = dragged * .15f
				}
			},
		contentAlignment = Alignment.Center
	) {
		val tapAction = preferenceManager.nowPlayingCoverArtAction
		key(shown.id) {
			NowPlayingArtwork(
				modifier = Modifier.fillMaxSize(),
				song = shown,
				isLandscape = isLandscape,
				swapping = swapping,
				recordMotion = recordMotion,
				onClick = if (!swapping && tapAction != CoverArtTapAction.Disabled) dropUnlessResumed {
					when (tapAction) {
						CoverArtTapAction.ShowLyrics -> backStack.add(Screen.Lyrics)
					}
				} else null
			)
		}
	}
}
