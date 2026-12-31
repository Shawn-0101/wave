/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.nowPlaying.component.rows

import androidx.compose.material3.Text
import paige.navic.ui.screen.nowPlaying.component.arcadePlate
import paige.navic.ui.theme.ArcadeColors
import paige.navic.ui.component.common.DotText
import paige.navic.domain.manager.runtime.PreferenceManager
import paige.navic.domain.model.settings.NowPlayingLook
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.dropUnlessResumed
import org.koin.compose.koinInject
import paige.navic.R
import paige.navic.di.LocalNavStack
import paige.navic.domain.model.DomainExplicitStatus
import paige.navic.playback.MediaPlayer
import paige.navic.ui.component.common.MarqueeText
import paige.navic.ui.component.common.SmallRatingRow
import paige.navic.ui.navigation.Screen
import paige.navic.ui.screen.nowPlaying.component.controls.NowPlayingMoreButton
import paige.navic.ui.screen.nowPlaying.component.controls.NowPlayingStarButton
import paige.navic.ui.util.InlineExplicitIconLarge
import paige.navic.ui.util.appendArtists

@Composable
fun NowPlayingInfoRow(
	songIsStarred: Boolean,
	onSetSongIsStarred: (Boolean) -> Unit,
	songRating: Int,
	onSetSongRating: (Int) -> Unit
) {
	val backStack = LocalNavStack.current
	val player = koinInject<MediaPlayer>()
	val playerState by player.uiState.collectAsStateWithLifecycle()
	val preferenceManager = koinInject<PreferenceManager>()
	val isArcade = preferenceManager.nowPlayingLook == NowPlayingLook.Arcade
	Row(
		modifier = if (isArcade) Modifier.arcadePlate().padding(14.dp) else Modifier
			.padding(horizontal = 16.dp)
			.padding(bottom = 6.dp),
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(8.dp)
	) {
		// The name fades into the next song's rather than jumping.
		AnimatedContent(
			targetState = playerState.currentSong,
			contentKey = { it?.id },
			transitionSpec = {
				fadeIn(tween(350, delayMillis = 150)) togetherWith fadeOut(tween(200))
			},
			modifier = Modifier.weight(1f),
			label = "songInfo"
		) { song ->
		Column {
			song?.let { song ->
				val openAlbum = dropUnlessResumed {
					// Always the song's own album, like Spotify; radio streams have none to open.
					song.albumId?.takeUnless { song.id.startsWith("radio_") }?.let { albumId ->
						backStack.removeLastOrNull()

						val lastScreen = backStack.lastOrNull()

						val isSameAlbum = if (lastScreen is Screen.CollectionDetail) {
							lastScreen.collectionId == song.albumId
						} else {
							false
						}

						if (!isSameAlbum)
							backStack.add(
								Screen.CollectionDetail(albumId, "")
							)
					}
				}
				if (isArcade) DotText(song.title, ArcadeColors.text, Modifier.padding(bottom = 8.dp).clickable(onClick = openAlbum))
				else MarqueeText(
					text = buildAnnotatedString {
						append(song.title)
						if (song.explicitStatus == DomainExplicitStatus.Explicit) {
							append(" ")
							appendInlineContent("InlineExplicitIcon")
						}
					},
					inlineContent = InlineExplicitIconLarge,
					modifier = Modifier.clickable(onClick = openAlbum),
					style = MaterialTheme.typography.bodyLarge
						.copy(
							fontSize = MaterialTheme.typography.bodyLarge.fontSize * 1.1
						),
				)
			}
			val notPlayingString = stringResource(R.string.info_not_playing)
			MarqueeText(
				modifier = Modifier.clickable(
					song != null,
					onClick = dropUnlessResumed {
						song?.artistId?.let { id ->
							backStack.remove(Screen.NowPlaying)
							backStack.add(Screen.ArtistDetail(id))
						}
					}
				),
				style = MaterialTheme.typography.bodyMedium
					.copy(
						color = MaterialTheme.colorScheme.onSurfaceVariant,
						fontSize = MaterialTheme.typography.bodyMedium.fontSize * 1.1
					),
				text = buildAnnotatedString {
					if (song != null) {
						appendArtists(
							artists = song.artists,
							onClick = {
								backStack.remove(Screen.NowPlaying)
								backStack.add(Screen.ArtistDetail(it))
							}
						)
					} else {
						append(notPlayingString)
					}
				}
			)
			if (isArcade && song != null && preferenceManager.nowPlayingSongInfo) Text(
				text = playerState.shortQuality(),
				style = MaterialTheme.typography.bodyMedium,
				color = MaterialTheme.colorScheme.onSurfaceVariant,
				maxLines = 1
			)
			if (songRating != 0) {
				SmallRatingRow(
					rating = songRating,
					color = MaterialTheme.colorScheme.onSurfaceVariant
				)
			}
		}
		}
		Row(
			horizontalArrangement = Arrangement.spacedBy(10.dp)
		) {
			NowPlayingStarButton(
				songIsStarred = songIsStarred,
				onSetSongIsStarred = onSetSongIsStarred
			)
			NowPlayingMoreButton(
				songRating = songRating,
				onSetSongRating = onSetSongRating
			)
		}
	}
}
