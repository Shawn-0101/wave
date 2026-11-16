/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.util

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import paige.navic.util.network.isLocalOrPrivate
import java.net.InetAddress

object AddressUtil {
	private val SCHEME = Regex("^([a-zA-Z][a-zA-Z0-9+.-]*)://")
	private val IPV4 = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")

	fun isAddressLocal(address: String): Boolean {
		return runCatching { InetAddress.getByName(address).isLocalOrPrivate() }.getOrDefault(false)
	}

	/** True for localhost and private/loopback IP literals; never does a DNS lookup. */
	fun isPrivateIpLiteral(host: String): Boolean {
		if (host.equals("localhost", ignoreCase = true)) return true
		if (!IPV4.matches(host) && !host.contains(':')) return false
		return isAddressLocal(host)
	}

	/**
	 * Normalises a typed server address: trims, lowercases the scheme, strips trailing slashes,
	 * and adds http:// for bare private IPs (home servers rarely have TLS) or https:// otherwise.
	 * Returns null when it is not a usable http(s) address.
	 */
	fun normalizeServerUrl(input: String): String? {
		val input = input.trim()
		if (input.any { it.isWhitespace() }) return null
		val match = SCHEME.find(input)
		val trimmed = input.substring(match?.value?.length ?: 0).trimEnd('/')
		if (trimmed.isEmpty()) return null
		val withScheme = if (match != null) {
			val scheme = match.groupValues[1].lowercase()
			if (scheme != "http" && scheme != "https") return null
			"$scheme://$trimmed"
		} else {
			val host = "http://$trimmed".toHttpUrlOrNull()?.host ?: return null
			(if (isPrivateIpLiteral(host)) "http://" else "https://") + trimmed
		}
		val url = withScheme.toHttpUrlOrNull() ?: return null
		return withScheme.takeIf { url.host.isNotBlank() }
	}

	fun extractHostFromUri(uri: String): String? {
		return normalizeServerUrl(uri)?.toHttpUrlOrNull()?.host
	}
}
