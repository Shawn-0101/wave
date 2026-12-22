/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.playback.exoplayer.impl.listeners

import androidx.media3.common.Player

/** A listener that follows the music when a crossfade moves it to another player. */
interface DeckListener : Player.Listener {
	/** The music plays on [player] now; this listener is already registered there. */
	fun onPlayerChanged(player: Player)
}
