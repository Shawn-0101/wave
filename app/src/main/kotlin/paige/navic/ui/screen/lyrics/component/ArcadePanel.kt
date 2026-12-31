/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.lyrics.component

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import paige.navic.R
import paige.navic.ui.screen.nowPlaying.component.ArcadeBlocksHeight
import paige.navic.ui.screen.nowPlaying.component.arcadePlate
import paige.navic.ui.theme.ArcadeColors

/** The bordered panel of the Arcade player, with the lyrics or the queue. The blocks show under it. */
@Composable
fun ArcadePanel(showQueue: Boolean, onShowQueue: (Boolean) -> Unit, tabsEnabled: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
	// On its side the screen is too low for both, so there the panel covers the blocks.
	val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
	Column(modifier.padding(start = 12.dp, end = 12.dp, bottom = if (isLandscape) 12.dp else ArcadeBlocksHeight - 24.dp).fillMaxSize().arcadePlate().padding(3.dp)) {
		Row(Modifier.padding(12.dp).background(ArcadeColors.background).selectableGroup()) {
			for (isQueue in listOf(false, true)) {
				val isChosen = isQueue == showQueue
				Text(
					text = stringResource(if (isQueue) R.string.title_up_next else R.string.action_lyrics),
					style = MaterialTheme.typography.labelLarge,
					color = if (isChosen) ArcadeColors.text else ArcadeColors.quiet,
					modifier = Modifier
						.selectable(isChosen, enabled = tabsEnabled, role = Role.Tab) { onShowQueue(isQueue) }
						.background(if (isChosen) ArcadeColors.line else Color.Transparent)
						.padding(horizontal = 16.dp, vertical = 14.dp)
				)
			}
		}
		Box(Modifier.weight(1f).clipToBounds()) { content() }
	}
}
