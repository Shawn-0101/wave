/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.util

private val credentialParameter =
	Regex("""([?&](?:u|p|t|s|apiKey|jwt|token|password)=)[^&\s\],)"']*""", RegexOption.IGNORE_CASE)

/**
 * Hides the login data of a Subsonic URL. The API sends it as query parameters, and network
 * exceptions repeat the full URL, so use this for every text that a user can read, copy or share.
 */
fun String.withoutCredentials(): String = replace(credentialParameter, "$1***")
