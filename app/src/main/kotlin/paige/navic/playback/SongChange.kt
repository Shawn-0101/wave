/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.playback

import androidx.media3.common.Player

/** How the playing song moved on. Queue edits (remove, move, new list) are not song changes. */
enum class SongChange {
	/** On to another song, or a repeat-one loop. */
	Next,

	/** Repeat-all wrapped from the last song back to the start. */
	Wrapped,

	/** The queue finished and the player stopped. */
	Ended
}

/** Classifies a Media3 item transition; null for transitions that aren't a song being played through. */
fun songChangeOf(reason: Int, fromIndex: Int, lastIndex: Int, repeatMode: Int): SongChange? = when (reason) {
	Player.MEDIA_ITEM_TRANSITION_REASON_SEEK -> SongChange.Next
	Player.MEDIA_ITEM_TRANSITION_REASON_AUTO,
	Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT ->
		if (repeatMode != Player.REPEAT_MODE_ONE && fromIndex == lastIndex) SongChange.Wrapped else SongChange.Next
	else -> null
}
