/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.playback.exoplayer.impl.playback

import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer

/** A player with the audio processors of its own pipeline, like one of the two decks of a DJ. */
@UnstableApi
class Deck(
	val player: ExoPlayer,
	val gain: ExoAudioGainProcessor,
	val level: ExoAudioLevelProcessor
)
