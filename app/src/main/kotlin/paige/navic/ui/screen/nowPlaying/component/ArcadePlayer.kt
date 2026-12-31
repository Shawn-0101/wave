/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.nowPlaying.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.koin.compose.koinInject
import paige.navic.R
import paige.navic.playback.MediaPlayer
import paige.navic.ui.component.common.ArcadeBlocks
import paige.navic.ui.component.common.ArcadeBlocksState
import paige.navic.ui.icons.Icons
import paige.navic.ui.icons.filled.RepeatOneOn
import paige.navic.ui.icons.filled.SkipNext
import paige.navic.ui.icons.filled.SkipPrevious
import paige.navic.ui.icons.outlined.Repeat
import paige.navic.ui.icons.outlined.Shuffle
import paige.navic.ui.screen.nowPlaying.component.controls.NowPlayingProgressBar
import paige.navic.ui.screen.nowPlaying.component.rows.NowPlayingDurationsRow
import paige.navic.ui.theme.ArcadeColors
import paige.navic.ui.util.playPauseIconPainter

/** Room for the blocks under the player, and under the lyrics. */
val ArcadeBlocksHeight = 150.dp

fun Modifier.arcadePlate() = background(ArcadeColors.panel).border(3.dp, ArcadeColors.line)

/**
 * The lower part of the Arcade player. Upright, the blocks stand on the controls and [info] covers their highest rows;
 * on its side, the blocks are behind everything, so the controls get a plate.
 */
@Composable
fun ArcadeControls(blocks: ArcadeBlocksState, isLandscape: Boolean, modifier: Modifier = Modifier, info: @Composable () -> Unit) {
	if (isLandscape) Column(modifier.padding(end = 16.dp), Arrangement.spacedBy(12.dp, Alignment.CenterVertically)) {
		info()
		Column(Modifier.arcadePlate().padding(vertical = 12.dp)) { Transport() }
	} else Column(modifier) {
		Box(Modifier.fillMaxWidth()) {
			ArcadeBlocks(blocks, Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(ArcadeBlocksHeight))
			Box(Modifier.padding(start = 16.dp, end = 16.dp, bottom = ArcadeBlocksHeight - 24.dp)) { info() }
		}
		Transport()
	}
}

@Composable
private fun Transport() {
	NowPlayingProgressBar()
	NowPlayingDurationsRow()
	ButtonsRow()
}

@Composable
private fun ButtonsRow() {
	val player = koinInject<MediaPlayer>()
	val state by player.uiState.collectAsStateWithLifecycle()
	val haptic = LocalHapticFeedback.current
	val enabled = state.currentSong != null
	Row(
		Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 12.dp, bottom = 6.dp),
		Arrangement.spacedBy(8.dp)
	) {
		ArcadeKey(
			stringResource(R.string.action_shuffle), player::toggleShuffle,
			Modifier.weight(1f).semantics { toggleableState = ToggleableState(state.isShuffleEnabled) },
			isOn = state.isShuffleEnabled, enabled = enabled
		) { Icon(Icons.Outlined.Shuffle, null) }
		ArcadeKey(stringResource(R.string.action_previous_song), player::previous, Modifier.weight(1f), enabled = enabled) {
			Icon(Icons.Filled.SkipPrevious, null)
		}
		// While scrubbing, seeks would flicker the icon and spinner; show a steady paused button.
		val showPaused = state.isPaused || state.isScrubbing
		ArcadeKey(
			stringResource(if (showPaused) R.string.action_play else R.string.action_pause),
			{
				haptic.performHapticFeedback(if (state.isPaused) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
				player.togglePlay()
			},
			Modifier.weight(1.5f), isMain = true, enabled = enabled
		) {
			if (state.isLoading && !state.isScrubbing) CircularProgressIndicator(Modifier.size(24.dp), LocalContentColor.current)
			else Icon(playPauseIconPainter(showPaused), null, Modifier.size(28.dp))
		}
		ArcadeKey(stringResource(R.string.action_next_song), player::next, Modifier.weight(1f), enabled = enabled) {
			Icon(Icons.Filled.SkipNext, null)
		}
		val repeatState = stringResource(when (state.repeatMode) {
			1 -> R.string.info_repeat_one
			2 -> R.string.info_repeat_all
			else -> R.string.info_repeat_off
		})
		ArcadeKey(
			stringResource(R.string.action_repeat), player::toggleRepeat,
			Modifier.weight(1f).semantics { stateDescription = repeatState }, isOn = state.repeatMode != 0, enabled = enabled
		) { Icon(if (state.repeatMode == 1) Icons.Filled.RepeatOneOn else Icons.Outlined.Repeat, null) }
	}
}

/** A square key that goes down when it is pressed. Give it a width. */
@Composable
fun ArcadeKey(
	label: String, onClick: () -> Unit, modifier: Modifier = Modifier,
	isMain: Boolean = false, isOn: Boolean = false, enabled: Boolean = true, icon: @Composable () -> Unit
) {
	val source = remember { MutableInteractionSource() }
	val isPressed by source.collectIsPressedAsState()
	val edge = if (isOn) ArcadeColors.cyan else if (isMain) Color.Transparent else ArcadeColors.line
	val tint = if (isMain) ArcadeColors.background else if (isOn) ArcadeColors.cyan else ArcadeColors.text
	Box(
		modifier
			.clickable(source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
			.semantics { contentDescription = label }
			.height(48.dp)
			.padding(bottom = 4.dp)
			.alpha(if (enabled) 1f else .4f)
			.offset(y = if (isPressed) 4.dp else 0.dp)
			.drawBehind {
				if (!isPressed) drawRect(if (isMain) lerp(ArcadeColors.cyan, Color.Black, .45f) else ArcadeColors.line, Offset(0f, 4.dp.toPx()), size)
			}
			.background(if (isMain) ArcadeColors.cyan else ArcadeColors.panel)
			.border(3.dp, edge),
		Alignment.Center
	) { CompositionLocalProvider(LocalContentColor provides tint, content = icon) }
}
