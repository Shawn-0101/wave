/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.playlist

import paige.navic.ui.util.rememberEntrance
import paige.navic.ui.util.entrance
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.animateFloatingActionButton
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import paige.navic.R
import paige.navic.di.LocalNavStack
import paige.navic.R.string.info_no_playlists_short
import paige.navic.di.LocalBottomBarScrollManager
import paige.navic.di.LocalSizeClass
import paige.navic.domain.manager.runtime.PreferenceManager
import paige.navic.domain.model.DomainPlaylist
import paige.navic.domain.model.DomainSongCollection
import paige.navic.domain.model.DomainSongListType
import paige.navic.domain.model.settings.BottomBarCollapseMode
import paige.navic.domain.model.settings.BottomBarVisibilityMode
import paige.navic.domain.model.settings.ListViewMode
import paige.navic.playback.MediaPlayer
import paige.navic.ui.component.common.ContentUnavailable
import paige.navic.ui.component.dialog.DeletionDialog
import paige.navic.ui.component.dialog.DeletionTarget
import paige.navic.ui.component.dialog.ShareDialog
import paige.navic.ui.component.layout.ArtGrid
import paige.navic.ui.component.layout.NestedTopBar
import paige.navic.ui.component.layout.PullToRefreshBox
import paige.navic.ui.component.layout.RootBottomBar
import paige.navic.ui.component.layout.RootTopBar
import paige.navic.ui.component.layout.artGridPlaceholder
import paige.navic.ui.component.snackbar.ErrorSnackBar
import paige.navic.ui.core.UiState
import paige.navic.ui.icons.Icons
import paige.navic.ui.icons.outlined.Add
import paige.navic.ui.navigation.PersistentViewModelStoreOwner
import paige.navic.ui.navigation.Screen
import paige.navic.ui.screen.playlist.component.PlaylistListScreenGridItem
import paige.navic.ui.screen.playlist.component.PlaylistListScreenListItem
import paige.navic.ui.screen.playlist.component.PlaylistListScreenSortButton
import paige.navic.ui.screen.playlist.dialog.PlaylistCreateDialog
import paige.navic.ui.screen.playlist.dialog.PlaylistEditDialog
import paige.navic.ui.screen.playlist.viewmodel.PlaylistListViewModel
import paige.navic.ui.util.withoutTop
import paige.navic.ui.viewmodel.RootViewModel

@Composable
fun PlaylistListScreen(
	nested: Boolean = false
) {
	val entrance = rememberEntrance()
	val preferenceManager = koinInject<PreferenceManager>()
	val selectedViewMode = preferenceManager.playlistListViewMode

	val viewModel = koinViewModel<PlaylistListViewModel>(
		viewModelStoreOwner = if (nested) {
			LocalViewModelStoreOwner.current!!
		} else {
			koinInject<PersistentViewModelStoreOwner>()
		}
	)
	val player = koinInject<MediaPlayer>()
	val state by viewModel.uiState.collectAsStateWithLifecycle()
	val lazyPagingItems = state.data?.items?.collectAsLazyPagingItems()
	val selectedSorting by viewModel.selectedSorting.collectAsStateWithLifecycle()
	val selectedReversed by viewModel.selectedReversed.collectAsStateWithLifecycle()
	val selectedFilters by viewModel.selectedFilters.collectAsStateWithLifecycle()

	val scrollManager = LocalBottomBarScrollManager.current

	var shareId by remember { mutableStateOf<String?>(null) }
	var deletionId by remember { mutableStateOf<String?>(null) }
	var playlistToEdit by remember { mutableStateOf<DomainPlaylist?>(null) }
	val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

	var createDialogShown by rememberSaveable { mutableStateOf(false) }

	// the view model's state, so re-tapping the tab (ScrollToTop) scrolls this grid
	val gridState = viewModel.gridState

	val actions: @Composable RowScope.() -> Unit = {
		PlaylistListScreenSortButton(
			nested = nested,
			selectedSorting = selectedSorting,
			onSetSorting = { viewModel.setSorting(it) },
			selectedReversed = selectedReversed,
			onSetReversed = { viewModel.setReversed(it) },
			selectedViewMode = selectedViewMode,
			onSetViewMode = { preferenceManager.playlistListViewMode = it },
			selectedFilters = selectedFilters,
			onToggleFilter = { viewModel.toggleFilter(it) }
		)
	}

	val rootViewModel = koinViewModel<RootViewModel>()
	LaunchedEffect(Unit) {
		rootViewModel.events.collect { event ->
			if (event is RootViewModel.Event.ScrollToTop) {
				viewModel.gridState.animateScrollToItem(0)
			}
		}
	}

	Scaffold(
		topBar = {
			if (!nested) {
				RootTopBar(
					title = { Text(stringResource(R.string.title_playlists)) },
					scrollBehavior = scrollBehavior,
					actions = actions
				)
			} else {
				NestedTopBar(
					title = { Text(stringResource(R.string.title_playlists)) },
					actions = actions
				)
			}
		},
		floatingActionButton = {
			FloatingActionButton(
				modifier = Modifier.animateFloatingActionButton(
					visible = !scrollManager.isTriggered
						|| preferenceManager.bottomBarCollapseMode == BottomBarCollapseMode.Never,
					alignment = Alignment.BottomEnd
				),
				containerColor = MaterialTheme.colorScheme.primary,
				onClick = { createDialogShown = true }
			) {
				Icon(
					imageVector = Icons.Outlined.Add,
					contentDescription = stringResource(R.string.title_create_playlist),
					modifier = Modifier.size(26.dp)
				)
			}
		},
		bottomBar = {
			val sizeClass = LocalSizeClass.current
			val scrollManager = LocalBottomBarScrollManager.current
			val preferVisible =
				preferenceManager.bottomBarVisibilityMode == BottomBarVisibilityMode.AllScreens
			if (!nested
				|| (sizeClass.widthSizeClass < WindowWidthSizeClass.Medium && preferVisible)
			) {
				RootBottomBar(scrolled = scrollManager.isTriggered)
			}
		}
	) { innerPadding ->
		val isLoading = state is UiState.Loading || lazyPagingItems?.loadState?.refresh is LoadState.Loading
		val itemCount = lazyPagingItems?.itemCount ?: 0

		PullToRefreshBox(
			modifier = Modifier
                .padding(top = innerPadding.calculateTopPadding())
                .background(MaterialTheme.colorScheme.surface),
			finished = !isLoading,
			onRefresh = { viewModel.refreshPlaylists(true) },
			key = state
		) {
			ArtGrid(
				modifier = if (!nested)
					Modifier.nestedScroll(scrollBehavior.nestedScrollConnection)
				else Modifier,
				state = gridState,
				contentPadding = innerPadding.withoutTop(),
				// the built-in playlist chips stay pinned at the top, even when the list is empty
				verticalArrangement = if (selectedViewMode == ListViewMode.List) {
					Arrangement.spacedBy(0.dp)
				} else {
					Arrangement.spacedBy(12.dp)
				},
				selectedViewMode = selectedViewMode
			) {
				item(span = { GridItemSpan(maxLineSpan) }) {
					BuiltInPlaylists()
				}
				if (itemCount > 0 && lazyPagingItems != null) {
					items(itemCount) { index ->
						val playlist = lazyPagingItems[index] ?: return@items

						if (selectedViewMode == ListViewMode.Grid) {
							PlaylistListScreenGridItem(
								modifier = Modifier.animateItem().entrance(entrance, index),
								tab = "playlists",
								playlist = playlist,
								selected = playlist == state.data?.selected,
								onSelect = {
									viewModel.selected = playlist
								},
								onDeselect = {
									viewModel.clear()
								},
								onSetShareId = {
									shareId = it
								},
								onSetDeletionId = {
									deletionId = it
								},
								onEdit = { playlistToEdit = playlist },
								onPlayNext = {
									if (state.data?.selected != null) player.playNext(
										state.data?.selected as DomainSongCollection
									)
								},
								onAddToQueue = {
									if (state.data?.selected != null) player.addToQueue(
										state.data?.selected as DomainSongCollection
									)
								},
							)
						} else {
							PlaylistListScreenListItem(
								modifier = Modifier.animateItem().entrance(entrance, index),
								playlist = playlist,
								selected = playlist == state.data?.selected,
								onSelect = {
									viewModel.selected = playlist
								},
								onDeselect = {
									viewModel.clear()
								},
								onSetShareId = {
									shareId = it
								},
								onSetDeletionId = {
									deletionId = it
								},
								onEdit = { playlistToEdit = playlist },
								onPlayNext = {
									if (state.data?.selected != null) player.playNext(
										state.data?.selected as DomainSongCollection
									)
								},
								onAddToQueue = {
									if (state.data?.selected != null) player.addToQueue(
										state.data?.selected as DomainSongCollection
									)
								},
							)
						}
					}
				} else if (isLoading) {
					artGridPlaceholder(viewMode = selectedViewMode)
				} else {
					item(span = { GridItemSpan(maxLineSpan) }) {
						ContentUnavailable(
							modifier = Modifier.padding(top = 96.dp),
							label = stringResource(info_no_playlists_short),
							hint = stringResource(R.string.hint_create_playlist)
						)
					}
				}
			}
		}
	}

	ErrorSnackBar(
		error = (state as? UiState.Error)?.error,
		onClearError = { viewModel.clearError() }
	)

	ShareDialog(
		id = shareId,
		onDismissRequest = { shareId = null }
	)

	DeletionDialog(
		target = deletionId?.let { DeletionTarget.Playlist(it) },
		onDismissRequest = { deletionId = null },
		// local paging already dropped it; a server refresh would race the queued delete
		onRefresh = { viewModel.refreshPlaylists(false) }
	)

	playlistToEdit?.let { playlist ->
		PlaylistEditDialog(
			playlist = playlist,
			onDismissRequest = { playlistToEdit = null },
			onSaved = { viewModel.refreshPlaylists(true) }
		)
	}

	if (createDialogShown) {
		PlaylistCreateDialog(
			onDismissRequest = { createDialogShown = false },
			onRefresh = { viewModel.refreshPlaylists(true) }
		)
	}
}

/** Spotify-style lists built from the library, shown above the server's own playlists. */
@Composable
private fun BuiltInPlaylists() {
	val backStack = LocalNavStack.current
	Row(
		modifier = Modifier
			.horizontalScroll(rememberScrollState())
			.padding(horizontal = 16.dp, vertical = 4.dp),
		horizontalArrangement = Arrangement.spacedBy(8.dp)
	) {
		listOf(
			R.string.option_sort_starred to Screen.Starred(),
			R.string.title_all_songs to Screen.SongList(nested = true),
			R.string.playlist_recently_added to Screen.SongList(true, DomainSongListType.Newest),
			R.string.playlist_most_played to Screen.SongList(true, DomainSongListType.FrequentlyPlayed)
		).forEach { (label, destination) ->
			FilledTonalButton(onClick = dropUnlessResumed { backStack.add(destination) }) {
				Text(stringResource(label))
			}
		}
	}
}
