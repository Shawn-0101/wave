/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.util.network

import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.okhttp.OkHttp
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import java.net.InetSocketAddress
import java.net.Proxy

fun buildKtorEngine(okHttpClient: OkHttpClient): HttpClientEngine =
	// must be set on the engine config itself: Ktor reads it before running a config { } block
	OkHttp.create { preconfigured = okHttpClient }

/**
 * The proxy a proxy URL names, or null if it names none: socks4/5 (port 1080 by default) or
 * http(s) host and port. The host is left unresolved, so a SOCKS proxy also resolves names.
 */
fun proxyOf(url: String): Proxy? {
	val trimmed = url.trim()
	parseSocksProxy(trimmed)?.let { (host, port) ->
		return Proxy(Proxy.Type.SOCKS, InetSocketAddress.createUnresolved(host, port))
	}
	val http = trimmed.toHttpUrlOrNull()
		?.takeIf { it.encodedPath == "/" && it.querySize == 0 && it.username.isEmpty() }
		?: return null
	return Proxy(Proxy.Type.HTTP, InetSocketAddress.createUnresolved(http.host, http.port))
}

/** Host and port of a socks4/5 proxy URL; the port defaults to 1080. */
fun parseSocksProxy(url: String): Pair<String, Int>? {
	val match = Regex("^socks[45]?://([^:/]+)(?::(\\d{1,5}))?/?$").matchEntire(url.trim()) ?: return null
	val port = match.groupValues[2].toIntOrNull() ?: 1080
	return (match.groupValues[1] to port).takeIf { port in 1..65535 }
}
