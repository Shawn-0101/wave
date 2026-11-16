/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.radio.viewmodel

/** A stream address the player can open: trimmed, http(s) and with a host. */
fun isValidStreamUrl(text: CharSequence): Boolean {
	val url = text.trim().toString()
	val rest = when {
		url.startsWith("http://", ignoreCase = true) -> url.substring(7)
		url.startsWith("https://", ignoreCase = true) -> url.substring(8)
		else -> return false
	}
	return rest.isNotEmpty() && !rest.startsWith("/") && url.none { it.isWhitespace() }
}
