/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.util.network

import com.russhwolf.settings.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Request
import paige.navic.domain.manager.runtime.PreferenceManager
import paige.navic.domain.manager.session.connectivity.ConnectivityManager
import paige.navic.domain.manager.session.connectivity.NetworkStatus
import paige.navic.ui.util.AddressUtil
import paige.navic.util.TTLLruCache
import java.net.InetAddress
import java.util.concurrent.TimeUnit

/**
 * Caches DNS lookups and, for the configured server only, switches requests to the first
 * alternate address that answers as a Subsonic server. The alternate's own scheme and port are
 * used; the configured server address is never rewritten to another scheme.
 */
class NavicDnsResolver(
	val preferenceManager: PreferenceManager,
	val settings: Settings,
	val connectivityManager: ConnectivityManager
) : Dns {
	private companion object {
		val lookupCache = TTLLruCache<String, List<InetAddress>>(
			maxSize = 50,
			defaultTtlMillis = TimeUnit.MINUTES.toMillis(5)
		)
		val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
		val PROBE_TTL_MS = TimeUnit.MINUTES.toMillis(5)
	}

	private val lock = Any()
	private var chosenKey: List<String>? = null
	private var chosenAlternate: HttpUrl? = null
	private var chosenAt = 0L
	private var probing = false

	init {
		scope.launch {
			connectivityManager.status
				.filter { it is NetworkStatus.NetworkAvailable || it is NetworkStatus.NetworkLost }
				.collect {
					invalidate()
				}
		}
	}

	/* clears cached lookups and re-probes the alternates, e.g. after a network or settings change */
	fun invalidate() {
		lookupCache.clear()
		// mark stale but keep the old choice, so requests don't wait while one of them re-probes
		synchronized(lock) { chosenAt = 0L }
	}

	/** The configured server and its alternates, the only hosts "Ignore SSL certificates" covers. */
	fun isServerHost(host: String?): Boolean {
		if (host == null) return false
		val server = settings.getStringOrNull("instanceUrl")?.toHttpUrlOrNull() ?: return false
		return host.equals(server.host, ignoreCase = true) ||
			preferenceManager.alternateServerAddresses.any {
				parseAlternate(it, server)?.host.equals(host, ignoreCase = true)
			}
	}

	override fun lookup(hostname: String): List<InetAddress> {
		lookupCache.get(hostname)?.let { return it }
		return Dns.SYSTEM.lookup(hostname).also { lookupCache.put(hostname, it) }
	}

	val requestInterceptor: Interceptor
		get() = Interceptor { chain ->
			val request = chain.request()
			val server = settings.getStringOrNull("instanceUrl")?.toHttpUrlOrNull()
			val alternates = preferenceManager.alternateServerAddresses
			if (server == null || alternates.isEmpty() ||
				request.url.host != server.host || request.url.port != server.port
			) {
				return@Interceptor chain.proceed(request)
			}

			val key = alternates + server.toString()
			// probe outside the lock: only the request that claims the probe waits for it,
			// the others keep using the last choice (or the server itself) meanwhile
			val (current, mustProbe) = synchronized(lock) {
				val stale = key != chosenKey || System.currentTimeMillis() - chosenAt > PROBE_TTL_MS
				val claim = stale && !probing
				if (claim) probing = true
				(if (key == chosenKey) chosenAlternate else null) to claim
			}
			val alternate = if (!mustProbe) current else try {
				// probe without credentials, so a stranger's device on the same IP learns nothing
				val found = alternates.asSequence()
					.mapNotNull { parseAlternate(it, server) }
					.firstOrNull { alt ->
						runCatching {
							chain.withConnectTimeout(1, TimeUnit.SECONDS)
								.withReadTimeout(2, TimeUnit.SECONDS)
								.proceed(Request.Builder().url(pingUrl(alt)).build())
								.use { it.body.string().contains("subsonic-response") }
						}.getOrDefault(false)
					}
				synchronized(lock) {
					chosenAlternate = found
					chosenKey = key
					chosenAt = System.currentTimeMillis()
				}
				found
			} finally {
				synchronized(lock) { probing = false }
			}

			if (alternate == null) {
				chain.proceed(request)
			} else {
				chain.proceed(request.newBuilder().url(rewriteToAlternate(request.url, server, alternate)).build())
			}
		}
}

/** Bare private IPs default to http (LAN servers); other bare entries keep the server's scheme. */
fun parseAlternate(entry: String, server: HttpUrl): HttpUrl? {
	val trimmed = entry.trim().trimEnd('/')
	if (trimmed.isEmpty()) return null
	val withScheme = if (trimmed.contains("://")) trimmed else {
		val host = "http://$trimmed".toHttpUrlOrNull()?.host ?: return null
		val scheme = if (AddressUtil.isPrivateIpLiteral(host)) "http" else server.scheme
		"$scheme://$trimmed"
	}
	return withScheme.toHttpUrlOrNull()
}

fun pingUrl(alternate: HttpUrl): HttpUrl = alternate.newBuilder()
	.addPathSegments("rest/ping.view")
	.addQueryParameter("f", "json")
	.build()

/** Moves [request] from the configured server to [alternate], swapping the server's base path for the alternate's. */
fun rewriteToAlternate(request: HttpUrl, server: HttpUrl, alternate: HttpUrl): HttpUrl {
	val serverPath = server.encodedPath.trimEnd('/')
	val rest = request.encodedPath.let {
		if (serverPath.isNotEmpty() && it.startsWith(serverPath)) it.removePrefix(serverPath) else it
	}
	val path = (alternate.encodedPath.trimEnd('/') + rest).ifEmpty { "/" }
	return request.newBuilder()
		.scheme(alternate.scheme)
		.host(alternate.host)
		.port(alternate.port)
		.encodedPath(path)
		.build()
}

fun InetAddress.isLocalOrPrivate(): Boolean {
	return this.isLoopbackAddress || this.isSiteLocalAddress || this.isLinkLocalAddress
}
