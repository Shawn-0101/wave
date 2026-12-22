/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.util.network

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import paige.navic.ui.util.AddressUtil
import java.io.IOException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.util.concurrent.atomic.AtomicReference

/** The signed-in server, and the hosts the server-only settings (headers, ignored certificates) cover. */
data class ServerAccount(
	val server: HttpUrl,
	val username: String,
	val password: String,
	val alternates: List<HttpUrl>
) {
	val hosts: Set<String> = (alternates + server).mapTo(HashSet()) { it.host.lowercase() }

	fun owns(host: String?) = host != null && host.lowercase() in hosts

	override fun toString() = "ServerAccount($server, $username)"

	companion object {
		fun of(server: String, username: String, password: String, alternates: List<String>): ServerAccount? {
			val url = server.toHttpUrlOrNull() ?: return null
			return ServerAccount(url, username, password, alternates.mapNotNull { parseAlternate(it, url) })
		}
	}
}

/**
 * Sends requests for the server to the first of its alternate addresses that answers as the
 * user's own server. The choice is kept per network ([N]), so a network change can never reuse
 * it; one probe runs at a time and every request waits at most [budgetMillis] for it.
 */
class ServerRoute<N : Any>(
	private val currentNetwork: () -> N?,
	private val scope: CoroutineScope,
	private val probe: suspend (N, ServerAccount) -> HttpUrl?,
	private val clock: () -> Long,
	private val budgetMillis: Long = 5_000
) {
	private class Entry<N>(val network: N, val account: ServerAccount, val answer: Deferred<HttpUrl?>, val born: Long)

	private val entry = AtomicReference<Entry<N>?>()

	fun interceptor(account: () -> ServerAccount?) = Interceptor { chain ->
		val request = chain.request()
		val acc = account()
		val url = request.url
		if (acc == null || acc.alternates.isEmpty() ||
			url.scheme != acc.server.scheme || url.host != acc.server.host || url.port != acc.server.port
		) {
			return@Interceptor chain.proceed(request)
		}
		val (used, alternate) = choose(acc) ?: return@Interceptor chain.proceed(request)
		if (alternate == null) return@Interceptor chain.proceed(request)
		try {
			chain.proceed(request.newBuilder().url(rewriteToAlternate(url, acc.server, alternate)).build())
		} catch (e: IOException) {
			// the alternate stopped answering: the next request probes again
			if (!chain.call().isCanceled()) entry.compareAndSet(used, null)
			throw e
		}
	}

	/** The probe this request used and the alternate it chose (null: the main address); null when there is no network. */
	private fun choose(account: ServerAccount): Pair<Entry<N>, HttpUrl?>? {
		val network = currentNetwork() ?: return null
		val current = entryFor(network, account)
		val alternate = runBlocking { withTimeoutOrNull(budgetMillis) { current.answer.await() } }
		return current to alternate
	}

	private fun entryFor(network: N, account: ServerAccount): Entry<N> {
		while (true) {
			val old = entry.get()
			if (old != null && old.network == network && old.account == account && !old.expired()) return old
			val new = Entry(
				network, account,
				scope.async(start = CoroutineStart.LAZY) {
					runCatching { withTimeoutOrNull(budgetMillis) { probe(network, account) } }.getOrNull()
				},
				clock()
			)
			if (entry.compareAndSet(old, new)) return new.also { it.answer.start() }
		}
	}

	@OptIn(ExperimentalCoroutinesApi::class)
	private fun Entry<N>.expired(): Boolean {
		val age = clock() - born
		if (!answer.isCompleted) return false
		// a failed probe may only have run before the network was ready; retry it sooner
		val found = runCatching { answer.getCompleted() }.getOrNull() != null
		return age > if (found) FOUND_MILLIS else NOT_FOUND_MILLIS
	}

	private companion object {
		const val FOUND_MILLIS = 5 * 60_000L
		const val NOT_FOUND_MILLIS = 30_000L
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
	val bytes = address
	return isLoopbackAddress || isSiteLocalAddress || isLinkLocalAddress ||
		// IPv6 unique local addresses (fc00::/7), the IPv6 form of a private LAN address
		(this is Inet6Address && (bytes[0].toInt() and 0xfe) == 0xfc) ||
		// shared address space 100.64.0.0/10 (carrier NAT, and Tailscale's VPN addresses)
		(this is Inet4Address && (bytes[0].toInt() and 0xff) == 100 && (bytes[1].toInt() and 0xc0) == 64)
}
