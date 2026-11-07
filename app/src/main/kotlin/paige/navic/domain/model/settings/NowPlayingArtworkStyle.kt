/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.model.settings

import paige.navic.R

enum class NowPlayingArtworkStyle(val displayName: Int) {
	Cover(R.string.option_artwork_style_cover),
	Vinyl(R.string.option_artwork_style_vinyl)
}
