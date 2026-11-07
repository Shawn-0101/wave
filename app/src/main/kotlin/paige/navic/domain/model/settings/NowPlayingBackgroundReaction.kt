/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.model.settings

import paige.navic.R

enum class NowPlayingBackgroundReaction(val displayName: Int) {
	Off(R.string.option_background_reaction_off),
	Pulse(R.string.option_background_reaction_pulse),
	Waves(R.string.option_background_reaction_waves)
}
