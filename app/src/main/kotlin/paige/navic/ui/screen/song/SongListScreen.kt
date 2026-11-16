/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.song

import paige.navic.ui.screen.playlist.dialog.PlaylistUpdateDialog
import paige.navic.ui.icons.outlined.Star
import paige.navic.ui.icons.outlined.PlaylistAdd
import paige.navic.ui.icons.outlined.MoreVert
import paige.navic.ui.icons.outlined.Close
import paige.navic.ui.icons.Icons
import paige.navic.ui.icons.filled.Play
import paige.navic.ui.icons.outlined.Shuffle
import kotlinx.collections.immutable.toPersistentList
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import paige.navic.R
import paige.navic.R.string.info_no_songs
import paige.navic.di.LocalBottomBarScrollManager
import paige.navic.di.LocalSizeClass
import paige.navic.domain.manager.runtime.PreferenceManager
import paige.navic.domain.manager.session.DownloadManager
import paige.navic.domain.model.DomainSong
import paige.navic.domain.model.DomainSongListType
import paige.navic.domain.model.settings.BottomBarVisibilityMode
import paige.navic.domain.model.settings.ListViewMode
import paige.navic.playback.MediaPlayer
import paige.navic.ui.component.common.ContentUnavailable
import paige.navic.ui.component.dialog.DeleteDownloadTarget
import paige.navic.ui.component.dialog.QueueDuplicateDialog
import paige.navic.ui.component.dialog.ShareDialog
import paige.navic.ui.component.dialog.rememberDownloadDeletionHandler
import paige.navic.ui.component.layout.ArtGridPlaceholder
import paige.navic.ui.component.layout.NestedTopBar
import paige.navic.ui.component.layout.PullToRefreshBox
import paige.navic.ui.component.layout.RootBottomBar
import paige.navic.ui.component.layout.RootTopBar
import paige.navic.ui.core.UiState
import paige.navic.ui.navigation.PersistentViewModelStoreOwner
import paige.navic.ui.screen.song.component.SongListScreenItem
import paige.navic.ui.screen.song.component.SongListScreenSortButton
import paige.navic.ui.screen.song.viewmodel.SongListViewModel
import paige.navic.ui.util.withoutTop
import paige.navic.ui.viewmodel.RootViewModel

@Composable
fun SongListScreen(
	nested: Boolean,
	listType: DomainSongListType? = null
) {
	val viewModel = koinViewModel<SongListViewModel>(
		key = listType.toString(),
		parameters = { parametersOf(listType) },
		viewModelStoreOwner = if (nested) {
			LocalViewModelStoreOwner.current!!
		} else {
			koinInject<PersistentViewModelStoreOwner>()
		}
	)
	val preferenceManager = koinInject<PreferenceManager>()
	val player = koinInject<MediaPlayer>()
	val state by viewModel.uiState.collectAsStateWithLifecycle()
	val lazyPagingItems = state.data?.items?.collectAsLazyPagingItems()
	val downloadManager = koinInject<DownloadManager>()

	val selectedSorting by viewModel.selectedSorting.collectAsStateWithLifecycle()
	val selectedReversed by viewModel.selectedReversed.collectAsStateWithLifecycle()
	val selectedFilters by viewModel.selectedFilters.collectAsStateWithLifecycle()
	val allDownloads by downloadManager.allDownloads.collectAsStateWithLifecycle(
		initialValue = emptyList()
	)

	var shareId by remember { mutableStateOf<String?>(null) }
	var songToQueue by remember { mutableStateOf<DomainSong?>(null) }
	val downloadDeletionHandler = rememberDownloadDeletionHandler()
	val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

	// ids are saveable, so the selection and an open dialog survive rotation
	var checkedIds by rememberSaveable { mutableStateOf(emptyList<String>()) }
	val songCache = remember { mutableMapOf<String, DomainSong>() }
	var addToPlaylistShown by rememberSaveable { mutableStateOf(false) }
	val selecting = checkedIds.isNotEmpty()
	val toggleChecked: (DomainSong) -> Unit = { song ->
		songCache[song.id] = song
		checkedIds = if (song.id in checkedIds) checkedIds - song.id else checkedIds + song.id
	}
	val checkedTint = MaterialTheme.colorScheme.primary.copy(alpha = .25f)

	BackHandler(enabled = selecting) { checkedIds = emptyList() }

	val selectionActions: @Composable RowScope.() -> Unit = {
		IconButton(
			onClick = {
				viewModel.starSongs(checkedIds)
				checkedIds = emptyList()
			}
		) {
			Icon(Icons.Outlined.Star, stringResource(R.string.action_star_selected))
		}
		IconButton(onClick = { addToPlaylistShown = true }) {
			Icon(Icons.Outlined.PlaylistAdd, stringResource(R.string.action_add_to_playlist))
		}
		checkedIds.singleOrNull()?.let { id ->
			songCache[id] ?: lazyPagingItems?.itemSnapshotList?.items?.find { it.id == id }
		}?.let { song ->
			IconButton(
				onClick = {
					viewModel.selected = song
					checkedIds = emptyList()
				}
			) {
				Icon(Icons.Outlined.MoreVert, stringResource(R.string.action_more_options))
			}
		}
		IconButton(onClick = { checkedIds = emptyList() }) {
			Icon(Icons.Outlined.Close, stringResource(R.string.action_clear_selection))
		}
	}

	val sortActions: @Composable RowScope.() -> Unit = {
		IconButton(onClick = { viewModel.playAll(player, shuffle = false) }) {
			Icon(Icons.Filled.Play, stringResource(R.string.action_play))
		}
		IconButton(onClick = { viewModel.playAll(player, shuffle = true) }) {
			Icon(Icons.Outlined.Shuffle, stringResource(R.string.action_shuffle))
		}
		SongListScreenSortButton(
			nested = nested,
			selectedSorting = selectedSorting,
			onSetSorting = { viewModel.setSorting(it) },
			selectedReversed = selectedReversed,
			onSetReversed = { viewModel.setReversed(it) },
			selectedFilters = selectedFilters,
			onToggleFilter = { viewModel.toggleFilter(it) }
		)
	}

	val actions = if (selecting) selectionActions else sortActions
	val titleText = if (selecting) {
		stringResource(R.string.info_selected_count, checkedIds.size)
	} else {
		stringResource(R.string.title_songs)
	}

	val rootViewModel = koinViewModel<RootViewModel>()
	val listState = rememberLazyListState()
	LaunchedEffect(Unit) {
		rootViewModel.events.collect { event ->
			if (event is RootViewModel.Event.ScrollToTop) {
				listState.animateScrollToItem(0)
			}
		}
	}

	val downloadsMap = remember(allDownloads) { allDownloads.associateBy { it.songId } }

	Scaffold(
		topBar = {
			if (!nested) {
				RootTopBar(
					title = { Text(titleText) },
					scrollBehavior = scrollBehavior,
					actions = actions
				)
			} else {
				NestedTopBar(
					title = { Text(titleText) },
					actions = actions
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
			onRefresh = { viewModel.refreshSongs(true) },
			key = state
		) {
			LazyColumn(
				modifier = if (!nested)
					Modifier
						.fillMaxSize()
						.nestedScroll(scrollBehavior.nestedScrollConnection)
				else Modifier.fillMaxSize(),
				contentPadding = innerPadding.withoutTop(),
				verticalArrangement = if (itemCount == 0 && !isLoading)
					Arrangement.Center
				else Arrangement.spacedBy(12.dp),
				state = listState
			) {
				if (itemCount > 0 && lazyPagingItems != null) {
					items(itemCount) { index ->
						val song = lazyPagingItems[index] ?: return@items

						val download = downloadsMap[song.id]
						val checked = song.id in checkedIds
						SongListScreenItem(
							modifier = Modifier
								.animateItem()
								.semantics { selected = checked }
								.drawWithContent {
									drawContent()
									if (checked) drawRect(checkedTint)
								},
							song = song,
							selected = song == state.data?.selected,
							starred = song.starredAt != null,
							rating = song.userRating ?: 0,
							onSelect = { toggleChecked(song) },
							onDeselect = {
								viewModel.clear()
							},
							onSetStarred = {
								viewModel.starSong(it)
							},
							onSetShareId = {
								shareId = it
							},
							onPlayNext = {
								if (player.checkDuplicate(song.id, preferenceManager)) {
									songToQueue = song
								} else {
									player.playNextSingle(song)
								}
							},
							onAddToQueue = {
								if (player.checkDuplicate(song.id, preferenceManager)) {
									songToQueue = song
								} else {
									player.addToQueueSingle(song)
								}
							},
							onClick = {
								if (selecting) toggleChecked(song) else player.playNow(song)
							},
							onSetRating = { it: Int -> viewModel.rateSelectedSong(it) },
							download = download,
							onDownload = {
								downloadManager.downloadSong(song.id)
							},
							onCancelDownload = {
								downloadManager.cancelDownload(song.id)
							},
							onDeleteDownload = {
								downloadDeletionHandler.requestDelete(DeleteDownloadTarget.Single(song.id, song.title))
							}
						)
					}
				} else if (isLoading) {
					items(10) {
						ArtGridPlaceholder(viewMode = ListViewMode.List)
					}
				} else {
					item {
						ContentUnavailable(
							label = stringResource(info_no_songs)
						)
					}
				}
			}
		}
	}

	if (addToPlaylistShown) {
		PlaylistUpdateDialog(
			songIds = checkedIds.toPersistentList(),
			onConfirmed = { checkedIds = emptyList() },
			onDismissRequest = { addToPlaylistShown = false }
		)
	}

	ShareDialog(
		id = shareId,
		onDismissRequest = { shareId = null }
	)

	QueueDuplicateDialog(
		song = songToQueue,
		onDismissRequest = { songToQueue = null }
	)
}
