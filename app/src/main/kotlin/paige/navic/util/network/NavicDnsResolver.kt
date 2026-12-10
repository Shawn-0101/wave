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
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.net.Inet4Address
import java.net.Inet6Address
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
		const val PROBE_WAIT_SECONDS = 15L
	}

	private val lock = Any()
	private var chosenKey: List<String>? = null
	private var chosenAlternate: HttpUrl? = null
	private var chosenAt = 0L
	private var generation = 0
	private var probeInFlight: CountDownLatch? = null

	private sealed interface Step {
		class Use(val alternate: HttpUrl?) : Step
		class Wait(val probe: CountDownLatch) : Step
		class Probe(val done: CountDownLatch, val generation: Int) : Step
	}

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
		synchronized(lock) {
			chosenKey = null
			generation++
		}
	}

	/** The first alternate that answers as a Subsonic server, probed without credentials. */
	private fun probe(chain: Interceptor.Chain, alternates: List<String>, server: HttpUrl): HttpUrl? =
		alternates.asSequence()
			.mapNotNull { parseAlternate(it, server) }
			.firstOrNull { alt ->
				runCatching {
					chain.withConnectTimeout(1, TimeUnit.SECONDS)
						.withReadTimeout(2, TimeUnit.SECONDS)
						.proceed(Request.Builder().url(pingUrl(alt)).tag(AlternateProbe::class.java, AlternateProbe).build())
						.use { it.body.string().contains("subsonic-response") }
				}.getOrDefault(false)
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
			var alternate: HttpUrl? = null
			while (true) {
				val step = synchronized(lock) {
					val known = key == chosenKey
					val inFlight = probeInFlight
					when {
						known && System.currentTimeMillis() - chosenAt <= PROBE_TTL_MS -> Step.Use(chosenAlternate)
						inFlight == null -> CountDownLatch(1).let {
							probeInFlight = it
							Step.Probe(it, generation)
						}
						// a periodic re-check on the same network: the last choice is still right
						known -> Step.Use(chosenAlternate)
						// new network or settings: wait for the probe instead of guessing
						else -> Step.Wait(inFlight)
					}
				}
				when (step) {
					is Step.Use -> {
						alternate = step.alternate
						break
					}

					is Step.Wait -> {
						step.probe.await(PROBE_WAIT_SECONDS, TimeUnit.SECONDS)
						if (chain.call().isCanceled()) throw IOException("Canceled")
					}

					is Step.Probe -> {
						try {
							alternate = probe(chain, alternates, server)
							synchronized(lock) {
								// a cancelled call fails every probe, and a network change makes
								// the result stale: neither may become the cached choice
								if (!chain.call().isCanceled() && step.generation == generation) {
									chosenAlternate = alternate
									chosenKey = key
									chosenAt = System.currentTimeMillis()
								}
							}
						} finally {
							synchronized(lock) { probeInFlight = null }
							step.done.countDown()
						}
						break
					}
				}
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

/** Tags the alternate probe: a ping without credentials, so transport rules for logins don't apply. */
object AlternateProbe

fun InetAddress.isLocalOrPrivate(): Boolean {
	val bytes = address
	return isLoopbackAddress || isSiteLocalAddress || isLinkLocalAddress ||
		// IPv6 unique local addresses (fc00::/7), the IPv6 form of a private LAN address
		(this is Inet6Address && (bytes[0].toInt() and 0xfe) == 0xfc) ||
		// shared address space 100.64.0.0/10 (carrier NAT, and Tailscale's VPN addresses)
		(this is Inet4Address && (bytes[0].toInt() and 0xff) == 100 && (bytes[1].toInt() and 0xc0) == 64)
}
