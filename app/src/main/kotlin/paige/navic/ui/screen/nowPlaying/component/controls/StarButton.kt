/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.nowPlaying.component.controls

import androidx.compose.foundation.layout.width
import paige.navic.ui.screen.nowPlaying.component.ArcadeKey
import paige.navic.domain.manager.runtime.PreferenceManager
import paige.navic.domain.model.settings.NowPlayingLook
import androidx.compose.animation.AnimatedContent
import paige.navic.ui.util.iconSwap
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.koin.compose.koinInject
import paige.navic.R
import paige.navic.ui.icons.Icons
import paige.navic.ui.icons.filled.Star
import paige.navic.ui.icons.outlined.Star
import paige.navic.playback.MediaPlayer

@Composable
fun NowPlayingStarButton(
	songIsStarred: Boolean,
	onSetSongIsStarred: (Boolean) -> Unit
) {
	val player = koinInject<MediaPlayer>()
	val playerState by player.uiState.collectAsStateWithLifecycle()
	if (koinInject<PreferenceManager>().nowPlayingLook == NowPlayingLook.Arcade) {
		ArcadeKey(
			label = stringResource(if (songIsStarred) R.string.action_remove_star else R.string.action_star),
			onClick = { onSetSongIsStarred(!songIsStarred) },
			modifier = Modifier.width(48.dp),
			isOn = songIsStarred,
			enabled = playerState.currentSong != null
		) { Icon(if (songIsStarred) Icons.Filled.Star else Icons.Outlined.Star, null) }
		return
	}
	IconButton(
		onClick = {
			onSetSongIsStarred(!songIsStarred)
		},
		colors = IconButtonDefaults.filledTonalIconButtonColors(),
		modifier = Modifier.size(32.dp),
		enabled = playerState.currentSong != null
	) {
		AnimatedContent(songIsStarred, transitionSpec = { iconSwap() }, label = "star") { starred ->
			Icon(
				if (starred) Icons.Filled.Star else Icons.Outlined.Star,
				// Say what a tap does, so TalkBack users can tell a starred song apart.
				contentDescription = stringResource(if (starred) R.string.action_remove_star else R.string.action_star)
			)
		}
	}
}
