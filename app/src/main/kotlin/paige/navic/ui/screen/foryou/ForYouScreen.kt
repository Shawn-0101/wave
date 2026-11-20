/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.foryou

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import paige.navic.R
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import coil3.ImageLoader
import coil3.compose.AsyncImage
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material3.Icon
import androidx.compose.ui.text.style.TextOverflow
import paige.navic.ui.component.common.Monogram
import paige.navic.ui.component.common.SegmentedListItem
import paige.navic.ui.component.common.SegmentedListItemDefaults
import paige.navic.ui.component.layout.ArtGridItem
import paige.navic.ui.icons.Icons
import paige.navic.ui.icons.outlined.ChevronForward
import paige.navic.ui.util.entrance
import paige.navic.ui.util.rememberEntrance
import paige.navic.di.LocalNavStack
import paige.navic.domain.manager.ui.LinkManager
import paige.navic.domain.repository.Recommendations
import paige.navic.playback.MediaPlayer
import paige.navic.ui.component.layout.NestedTopBar
import paige.navic.ui.component.layout.NestedTopBarDefaults
import paige.navic.ui.navigation.Screen

@Composable
fun ForYouScreen() {
	val viewModel = koinViewModel<ForYouViewModel>()
	val state by viewModel.state.collectAsStateWithLifecycle()
	val backStack = LocalNavStack.current

	// Runs again when coming back from ListenBrainz settings, which may have linked the account.
	LaunchedEffect(Unit) { viewModel.reloadIfStale() }

	Scaffold(
		topBar = {
			NestedTopBar(
				title = { Text(stringResource(R.string.title_for_you)) },
				navigationAction = { NestedTopBarDefaults.NavigationAction() }
			)
		}
	) { innerPadding ->
		Box(
			modifier = Modifier
				.padding(innerPadding)
				.fillMaxSize()
		) {
			when (val current = state) {
				ForYouState.Loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
				ForYouState.NotLinked -> Message(
					text = stringResource(R.string.for_you_not_linked),
					action = stringResource(R.string.title_listenbrainz),
					onAction = { backStack.add(Screen.Settings.ListenBrainz) }
				)
				ForYouState.Empty -> Message(
					text = stringResource(R.string.for_you_empty),
					action = stringResource(R.string.action_retry),
					onAction = { viewModel.load(refresh = true) }
				)
				is ForYouState.Failed -> Message(
					text = stringResource(
						when (current.reason) {
							ForYouError.TokenInvalid -> R.string.for_you_token_invalid
							ForYouError.RateLimited -> R.string.for_you_rate_limited
							ForYouError.Connection -> R.string.for_you_failed
						}
					),
					action = stringResource(R.string.action_retry),
					onAction = { viewModel.load(refresh = true) }
				)
				is ForYouState.Ready -> Content(current.recommendations)
			}
		}
	}
}

@Composable
private fun Content(recommendations: Recommendations) {
	val player = koinInject<MediaPlayer>()
	val linkManager = koinInject<LinkManager>()
	val imageLoader = koinInject<ImageLoader>()
	val entrance = rememberEntrance()
	val discover = recommendations.discover

	LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
		if (recommendations.fromRadio) {
			item {
				Text(
					text = stringResource(R.string.for_you_from_radio),
					style = MaterialTheme.typography.bodyMedium,
					color = MaterialTheme.colorScheme.onSurfaceVariant,
					modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
				)
			}
		}
		if (recommendations.library.isNotEmpty()) {
			item { SectionTitle(stringResource(R.string.for_you_in_library)) }
			item {
				LazyRow(
					contentPadding = PaddingValues(horizontal = 16.dp),
					horizontalArrangement = Arrangement.spacedBy(12.dp)
				) {
					itemsIndexed(recommendations.library, key = { _, song -> song.id }) { index, song ->
						ArtGridItem(
							modifier = Modifier
								.width(140.dp)
								.entrance(entrance, index),
							onClick = { player.playNow(recommendations.library, index) },
							coverArtId = song.coverArtId,
							title = song.title,
							subtitle = song.artistName,
							id = song.id,
							tab = "foryou"
						)
					}
				}
			}
		}
		if (discover.isNotEmpty()) {
			item { SectionTitle(stringResource(R.string.for_you_discover)) }
			itemsIndexed(discover) { index, track ->
				val url = track.musicBrainzUrl
				SegmentedListItem(
					modifier = Modifier
						.padding(horizontal = 16.dp)
						.entrance(entrance, index + 2),
					onClick = { url?.let(linkManager::openLink) },
					enabled = url != null,
					shapes = SegmentedListItemDefaults.segmentedShapes(index, discover.size),
					verticalAlignment = Alignment.CenterVertically,
					leadingContent = {
						// The badge stays visible when a track has no cover or it fails to load.
						Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
							Monogram(Modifier.size(40.dp), track.artist)
							track.coverUrl?.let { cover ->
								AsyncImage(
									model = cover,
									imageLoader = imageLoader,
									contentDescription = null,
									contentScale = ContentScale.Crop,
									modifier = Modifier
										.matchParentSize()
										.clip(MaterialTheme.shapes.small)
								)
							}
						}
					},
					supportingContent = {
						Text(track.artist, maxLines = 1, overflow = TextOverflow.Ellipsis)
					},
					trailingContent = if (url != null) {
						{ Icon(Icons.Outlined.ChevronForward, contentDescription = null) }
					} else null
				) {
					Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
				}
			}
		}
	}
}

@Composable
private fun SectionTitle(text: String) {
	Text(
		text = text,
		style = MaterialTheme.typography.titleMediumEmphasized,
		modifier = Modifier
			.padding(start = 16.dp, top = 20.dp, bottom = 10.dp)
			.semantics { heading() }
	)
}

@Composable
private fun Message(text: String, action: String, onAction: () -> Unit) {
	Column(
		modifier = Modifier
			.fillMaxSize()
			.padding(32.dp),
		horizontalAlignment = Alignment.CenterHorizontally,
		verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically)
	) {
		Text(text, textAlign = TextAlign.Center)
		Button(onClick = onAction) { Text(action) }
	}
}
