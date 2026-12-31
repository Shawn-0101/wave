/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.nowPlaying.component.controls

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.Canvas
import paige.navic.ui.theme.ArcadeColors
import paige.navic.domain.model.settings.NowPlayingLook
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.koin.compose.koinInject
import paige.navic.domain.manager.runtime.PreferenceManager
import paige.navic.domain.model.settings.NowPlayingSliderStyle
import paige.navic.playback.MediaPlayer
import paige.navic.ui.component.common.SlimSlider
import paige.navic.ui.component.common.SpermSlider
import paige.navic.ui.component.common.SpermSliderDefaults
import paige.navic.ui.component.common.WaveSlider
import paige.navic.ui.util.rememberAlbumAccentForCurrentSong
import paige.navic.ui.util.rememberColorSchemeForCurrentSong

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NowPlayingProgressBar() {
	val preferenceManager = koinInject<PreferenceManager>()
	val player = koinInject<MediaPlayer>()
	val playerState by player.uiState.collectAsStateWithLifecycle()
	val enabled = playerState.currentSong != null
	val sliderState = rememberSliderState(value = playerState.progress)
	val fingerDown = remember { booleanArrayOf(false) }
	// Only move the thumb while dragging; one seek on release keeps the music from stuttering.
	val onValueChange: (Float) -> Unit = { value ->
		sliderState.value = value
		// Some styles report taps after the finger has already lifted: seek those at once.
		if (fingerDown[0]) player.setScrubbing(true) else player.seek(value)
	}
	// Watches the finger lift off any slider style, without taking its touches.
	val seekOnRelease = Modifier.pointerInput(player) {
		awaitEachGesture {
			awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
			fingerDown[0] = true
			// The slider claims the drag, so wait for the lift ourselves rather than give up on it.
			var lifted = false
			try {
				do {
					val event = awaitPointerEvent(PointerEventPass.Initial)
				} while (event.changes.any { it.pressed })
				lifted = true
			} finally {
				fingerDown[0] = false
				if (player.uiState.value.isScrubbing) {
					// A drag cut short (rotation, back) keeps the old position but must stop scrubbing.
					if (lifted) player.seek(sliderState.value)
					player.setScrubbing(false)
				}
			}
		}
	}
	DisposableEffect(player) {
		onDispose {
			if (fingerDown[0]) {
				fingerDown[0] = false
				player.setScrubbing(false)
			}
		}
	}

	LaunchedEffect(playerState.progress, playerState.isPaused) {
		if (!playerState.isScrubbing) sliderState.value = playerState.progress
	}

	if (preferenceManager.nowPlayingLook == NowPlayingLook.Arcade) {
		Slider(
			state = sliderState,
			onValueChange = onValueChange,
			modifier = seekOnRelease.padding(horizontal = 16.dp),
			enabled = enabled,
			thumb = { Spacer(Modifier.size(1.dp, 32.dp)) },
			track = { state ->
				Canvas(Modifier.fillMaxWidth().height(14.dp)) {
					val count = (size.width / 9.dp.toPx()).toInt()
					val wide = size.width / count
					val lit = state.value * count
					for (i in 0 until count) {
						val color = if (i + 1 <= lit) ArcadeColors.cyan else if (i < lit) ArcadeColors.yellow else ArcadeColors.line
						drawRect(color, Offset(i * wide, 0f), Size(wide - 2.dp.toPx(), size.height))
					}
				}
			}
		)
		return
	}

	when (preferenceManager.nowPlayingSliderStyle) {
		NowPlayingSliderStyle.Wave -> {
			val colorScheme = rememberColorSchemeForCurrentSong(forceDark = false)
			val albumAccent = rememberAlbumAccentForCurrentSong()
			WaveSlider(
				state = sliderState,
				onValueChange = onValueChange,
				modifier = seekOnRelease.padding(horizontal = 16.dp),
				enabled = enabled,
				playing = !playerState.isPaused,
				color = albumAccent?.color ?: colorScheme.primary,
				accentColor = albumAccent?.accent ?: colorScheme.tertiary
			)
		}

		NowPlayingSliderStyle.Flat -> {
			Slider(
				state = sliderState,
				onValueChange = onValueChange,
				modifier = seekOnRelease.padding(horizontal = 16.dp),
				enabled = enabled
			)
		}

		NowPlayingSliderStyle.Squiggly, NowPlayingSliderStyle.Yoyo -> {
			val isYoyo = preferenceManager.nowPlayingSliderStyle == NowPlayingSliderStyle.Yoyo
			SpermSlider(
				state = sliderState,
				onValueChange = onValueChange,
				modifier = seekOnRelease.padding(horizontal = if (isYoyo) 7.dp else 14.dp),
				thumb = {
					SliderDefaults.Thumb(
						enabled = playerState.currentSong != null,
						thumbSize = if (isYoyo) DpSize(20.dp, 20.dp) else DpSize(4.dp, 32.dp),
						interactionSource = remember { MutableInteractionSource() }
					)
				},
				track = { sliderState ->
					SpermSliderDefaults.Track(
						sliderState = sliderState,
						gapSize = if (isYoyo) 0.dp else 6.dp,
						wavelength = if (isYoyo) 32.dp else 26.dp,
						amplitude = { if (!playerState.isPaused) 1f else 0f }
					)
				},
				enabled = enabled
			)
		}

		NowPlayingSliderStyle.Slim -> {
			SlimSlider(
				state = sliderState,
				onValueChange = onValueChange,
				modifier = seekOnRelease.padding(horizontal = 16.dp),
				enabled = enabled
			)
		}
	}
}
