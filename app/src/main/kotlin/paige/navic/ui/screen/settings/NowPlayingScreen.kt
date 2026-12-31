/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.settings

import paige.navic.domain.model.settings.NowPlayingLook
import paige.navic.domain.model.settings.NowPlayingBackgroundReaction
import paige.navic.domain.model.settings.NowPlayingArtworkStyle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.toImmutableList
import org.koin.compose.koinInject
import paige.navic.R
import paige.navic.di.LocalSizeClass
import paige.navic.domain.manager.runtime.PreferenceManager
import paige.navic.domain.model.settings.CoverArtTapAction
import paige.navic.domain.model.settings.NowPlayingBackgroundStyle
import paige.navic.domain.model.settings.ToolbarPosition
import paige.navic.ui.component.common.SegmentedListItem
import paige.navic.ui.component.common.SegmentedListItemDefaults
import paige.navic.ui.component.layout.NestedTopBar
import paige.navic.ui.component.layout.NestedTopBarDefaults
import paige.navic.ui.screen.settings.component.SettingsChoiceItem
import paige.navic.ui.screen.settings.component.SettingsGroup
import paige.navic.ui.screen.settings.component.SettingsGroupDefaults
import paige.navic.ui.screen.settings.component.SettingsNavItem
import paige.navic.ui.screen.settings.component.SettingsToggleItem
import paige.navic.ui.screen.settings.dialog.LyricsPrioritySheet
import paige.navic.ui.screen.settings.dialog.NowPlayingSliderStyleDialog

@Composable
fun SettingsNowPlayingScreen() {
	val sizeClass = LocalSizeClass.current
	val hideBack = sizeClass.widthSizeClass >= WindowWidthSizeClass.Medium
	val preferenceManager = koinInject<PreferenceManager>()
	val showsRecord = preferenceManager.nowPlayingLook == NowPlayingLook.Arcade ||
		preferenceManager.nowPlayingArtworkStyle == NowPlayingArtworkStyle.Vinyl
	var lyricProvidersSheetOpen by rememberSaveable { mutableStateOf(false) }
	var sliderStyleDialogOpen by rememberSaveable { mutableStateOf(false) }

	Scaffold(
		topBar = {
			NestedTopBar(
				title = { Text(stringResource(R.string.title_now_playing)) },
				navigationAction = {
					if (!hideBack) {
						NestedTopBarDefaults.NavigationAction()
					}
				}
			)
		}
	) { innerPadding ->
		CompositionLocalProvider(
			LocalMinimumInteractiveComponentSize provides 0.dp
		) {
			Column(
				modifier = Modifier
					.padding(innerPadding)
					.verticalScroll(rememberScrollState())
					.padding(horizontal = 16.dp),
				verticalArrangement = Arrangement.spacedBy(SettingsGroupDefaults.GapBetweenGroups)
			) {
				SettingsGroup {
					SettingsChoiceItem(
						content = { Text(stringResource(R.string.option_now_playing_look)) },
						description = stringResource(R.string.subtitle_now_playing_look),
						choices = NowPlayingLook.entries.toImmutableList(),
						selectedChoice = preferenceManager.nowPlayingLook,
						onChoiceSelected = { preferenceManager.nowPlayingLook = it },
						label = { stringResource(it.displayName) },
						shapes = SegmentedListItemDefaults.segmentedShapes(index = 0, count = 7)
					)
					SettingsToggleItem(
						checked = preferenceManager.swipeToSkip,
						onCheckedChange = { preferenceManager.swipeToSkip = it },
						content = { Text(stringResource(R.string.option_swipe_to_skip)) },
						supportingContent = {
							Text(stringResource(
								if (showsRecord) R.string.subtitle_swipe_to_skip_vinyl
								else R.string.subtitle_swipe_to_skip
							))
						},
						shapes = SegmentedListItemDefaults.segmentedShapes(index = 1, count = 7)
					)
					SettingsChoiceItem(
						content = { Text(stringResource(R.string.option_cover_art_action)) },
						// The record's tap is play/pause, so the cover action doesn't apply to Vinyl.
						description = if (showsRecord)
							stringResource(R.string.subtitle_cover_art_action_vinyl) else null,
						choices = CoverArtTapAction.entries.toImmutableList(),
						selectedChoice = preferenceManager.nowPlayingCoverArtAction,
						onChoiceSelected = { preferenceManager.nowPlayingCoverArtAction = it },
						label = { stringResource(it.displayName) },
						shapes = SegmentedListItemDefaults.segmentedShapes(index = 2, count = 7)
					)
					SettingsChoiceItem(
						content = { Text(stringResource(R.string.option_now_playing_background_style)) },
						description = stringResource(R.string.subtitle_now_playing_background_style),
						choices = NowPlayingBackgroundStyle.entries.toImmutableList(),
						selectedChoice = preferenceManager.nowPlayingBackgroundStyle,
						onChoiceSelected = { preferenceManager.nowPlayingBackgroundStyle = it },
						label = { stringResource(it.displayName) },
						shapes = SegmentedListItemDefaults.segmentedShapes(index = 3, count = 7)
					)
					SettingsChoiceItem(
						content = { Text(stringResource(R.string.option_now_playing_artwork_style)) },
						choices = NowPlayingArtworkStyle.entries.toImmutableList(),
						selectedChoice = preferenceManager.nowPlayingArtworkStyle,
						onChoiceSelected = { preferenceManager.nowPlayingArtworkStyle = it },
						label = { stringResource(it.displayName) },
						shapes = SegmentedListItemDefaults.segmentedShapes(index = 4, count = 7)
					)
					SettingsChoiceItem(
						content = { Text(stringResource(R.string.option_background_reaction)) },
						description = stringResource(R.string.subtitle_background_reaction),
						choices = NowPlayingBackgroundReaction.entries.toImmutableList(),
						selectedChoice = preferenceManager.nowPlayingBackgroundReaction,
						onChoiceSelected = { preferenceManager.nowPlayingBackgroundReaction = it },
						label = { stringResource(it.displayName) },
						shapes = SegmentedListItemDefaults.segmentedShapes(index = 5, count = 7)
					)
					SegmentedListItem(
						onClick = { sliderStyleDialogOpen = true },
						content = { Text(stringResource(R.string.option_now_playing_slider_style)) },
						supportingContent = { Text(stringResource(preferenceManager.nowPlayingSliderStyle.displayName)) },
						shapes = SegmentedListItemDefaults.segmentedShapes(index = 6, count = 7)
					)
				}

				SettingsGroup(title = { Text(stringResource(R.string.action_lyrics)) }) {
					SettingsNavItem(
						onClick = { lyricProvidersSheetOpen = true },
						content = { Text(stringResource(R.string.action_configure_lyric_providers)) },
						supportingContent = { Text(stringResource(R.string.subtitle_configure_lyric_providers)) },
						shapes = SegmentedListItemDefaults.segmentedShapes(index = 0, count = 7)
					)
					SettingsToggleItem(
						checked = preferenceManager.lyricsAutoscroll,
						onCheckedChange = { preferenceManager.lyricsAutoscroll = it },
						content = { Text(stringResource(R.string.option_lyrics_autoscroll)) },
						shapes = SegmentedListItemDefaults.segmentedShapes(index = 1, count = 7)
					)
					SettingsToggleItem(
						checked = preferenceManager.lyricsBeatByBeat,
						onCheckedChange = { preferenceManager.lyricsBeatByBeat = it },
						content = { Text(stringResource(R.string.option_lyrics_beat_by_beat)) },
						shapes = SegmentedListItemDefaults.segmentedShapes(index = 2, count = 7)
					)
					SettingsToggleItem(
						checked = preferenceManager.lyricsFakeBeatByBeat,
						onCheckedChange = { preferenceManager.lyricsFakeBeatByBeat = it },
						content = { Text(stringResource(R.string.option_lyrics_fake_beat_by_beat)) },
						supportingContent = { Text(stringResource(R.string.subtitle_lyrics_fake_beat_by_beat)) },
						shapes = SegmentedListItemDefaults.segmentedShapes(index = 3, count = 7)
					)
					SettingsToggleItem(
						checked = preferenceManager.lyricsKeepAlive,
						onCheckedChange = { preferenceManager.lyricsKeepAlive = it },
						content = { Text(stringResource(R.string.option_lyrics_keep_alive)) },
						shapes = SegmentedListItemDefaults.segmentedShapes(index = 4, count = 7)
					)
					SettingsToggleItem(
						checked = preferenceManager.lyricsBlur,
						onCheckedChange = { preferenceManager.lyricsBlur = it },
						content = { Text(stringResource(R.string.option_lyrics_blur)) },
						shapes = SegmentedListItemDefaults.segmentedShapes(index = 5, count = 7)
					)
					SettingsToggleItem(
						checked = preferenceManager.lyricsBrightInactive,
						onCheckedChange = { preferenceManager.lyricsBrightInactive = it },
						content = { Text(stringResource(R.string.option_lyrics_bright_inactive)) },
						shapes = SegmentedListItemDefaults.segmentedShapes(index = 6, count = 7)
					)
				}

				SettingsGroup(title = { Text(stringResource(R.string.title_layout)) }) {
					SettingsToggleItem(
						checked = preferenceManager.nowPlayingSongInfo,
						onCheckedChange = { preferenceManager.nowPlayingSongInfo = it },
						content = { Text(stringResource(R.string.option_now_playing_song_info)) },
						shapes = SegmentedListItemDefaults.segmentedShapes(index = 0, count = 3)
					)
					SettingsToggleItem(
						checked = preferenceManager.landscapeStandby,
						onCheckedChange = { preferenceManager.landscapeStandby = it },
						content = { Text(stringResource(R.string.option_landscape_standby)) },
						supportingContent = { Text(stringResource(R.string.subtitle_landscape_standby)) },
						shapes = SegmentedListItemDefaults.segmentedShapes(index = 1, count = 3)
					)
					SettingsChoiceItem(
						content = { Text(stringResource(R.string.option_now_playing_toolbar_position)) },
						choices = ToolbarPosition.entries.toImmutableList(),
						selectedChoice = preferenceManager.nowPlayingToolbarPosition,
						onChoiceSelected = { preferenceManager.nowPlayingToolbarPosition = it },
						label = { stringResource(it.displayName) },
						shapes = SegmentedListItemDefaults.segmentedShapes(index = 2, count = 3)
					)
				}
			}
		}
	}

	LyricsPrioritySheet(
		presented = lyricProvidersSheetOpen,
		onDismissRequest = { lyricProvidersSheetOpen = false }
	)
	NowPlayingSliderStyleDialog(
		presented = sliderStyleDialogOpen,
		onDismissRequest = { sliderStyleDialogOpen = false }
	)
}
