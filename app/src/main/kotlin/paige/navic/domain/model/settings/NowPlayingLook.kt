/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.model.settings

import paige.navic.R

/** How the full player looks. All but [Normal] keep their own colours, letters and record, whatever the theme is. */
enum class NowPlayingLook(val displayName: Int) {
	Normal(R.string.option_now_playing_look_normal),
	Arcade(R.string.option_now_playing_look_arcade)
}
