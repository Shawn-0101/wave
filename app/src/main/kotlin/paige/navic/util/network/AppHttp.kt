/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.util.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.SystemClock
import io.ktor.client.HttpClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import paige.navic.domain.manager.runtime.PreferenceManager
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext

/**
 * The app's HTTP clients. All share one connection pool and dispatcher. Third-party hosts get
 * only the proxy; the user's server (see [ServerAccount.hosts]) also gets the custom headers,
 * the alternate addresses and, when enabled, "Ignore SSL certificates".
 */
class AppHttp(context: Context, private val preferenceManager: PreferenceManager) {
	/** The signed-in server; null when signed out. Set by SessionManager. */
	@Volatile
	var account: ServerAccount? = null

	private val connectivity = context.getSystemService(ConnectivityManager::class.java)
	private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
	private val root = OkHttpClient.Builder().connectTimeout(3, TimeUnit.SECONDS).build()
	private val route = ServerRoute(
		currentNetwork = ::currentLink,
		scope = scope,
		probe = ::probe,
		clock = SystemClock::elapsedRealtime
	)

	/** With a VPN the [network] stays the same from Wi-Fi to mobile data; only [onWifi] tells them apart. */
	private data class Link(val network: Network, val onWifi: Boolean)

	private fun currentLink(): Link? = connectivity?.activeNetwork?.let { network ->
		Link(network, connectivity.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true)
	}

	private data class Settings(val proxy: String, val trustAll: Boolean)
	private class Clients(val settings: Settings, val public: OkHttpClient, val server: OkHttpClient) {
		val publicKtor by lazy { HttpClient(buildKtorEngine(public)) }
		val serverKtor by lazy { HttpClient(buildKtorEngine(server)) }
	}

	private var clients: Clients? = null

	// shortcut: replaced clients are left to the GC, not closed, as requests may still use them
	@Synchronized
	private fun clients(): Clients {
		val settings = Settings(preferenceManager.proxyUrl, preferenceManager.dangerousSslNoopEnabled)
		clients?.takeIf { it.settings == settings }?.let { return it }
		val public = root.newBuilder().proxy(proxyOf(settings.proxy)).build()
		return Clients(settings, public, server(public, settings.trustAll, route = true) { account })
			.also { clients = it }
	}

	/** For third-party hosts: proxy only. */
	fun publicClient(): OkHttpClient = clients().public
	fun publicKtor(): HttpClient = clients().publicKtor

	/** For any host, with the server-only settings for the signed-in server. */
	fun serverClient(): OkHttpClient = clients().server
	fun serverKtor(): HttpClient = clients().serverKtor

	/** For [fixed], e.g. a login to a server that is not saved yet. */
	fun serverClient(fixed: ServerAccount): OkHttpClient {
		val current = clients()
		return server(current.public, current.settings.trustAll, route = true) { fixed }
	}

	private fun server(
		public: OkHttpClient,
		trustAll: Boolean,
		route: Boolean,
		account: () -> ServerAccount?
	): OkHttpClient = public.newBuilder().apply {
		if (route) addInterceptor(this@AppHttp.route.interceptor(account))
		// a network interceptor, so a redirect to another host never carries the headers
		addNetworkInterceptor { chain ->
			val request = chain.request()
			val headers = if (account()?.owns(request.url.host) == true) preferenceManager.customHeadersMap() else emptyMap()
			chain.proceed(
				if (headers.isEmpty()) request
				else request.newBuilder().apply { headers.forEach(::header) }.build()
			)
		}
		if (trustAll) {
			val isServerHost = { host: String? -> account()?.owns(host) == true }
			val trustManager = NoopTrustManager(isServerHost)
			val context = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trustManager), SecureRandom()) }
			sslSocketFactory(context.socketFactory, trustManager)
			val defaultVerifier = HttpsURLConnection.getDefaultHostnameVerifier()
			hostnameVerifier { host, session -> isServerHost(host) || defaultVerifier.verify(host, session) }
		}
	}.build()

	/**
	 * The first alternate, in the user's order, that answers on [link] as the user's server
	 * with the user's account, or null if none does.
	 */
	private suspend fun probe(link: Link, account: ServerAccount): HttpUrl? = coroutineScope {
		val current = clients()
		val client = server(current.public, current.settings.trustAll, route = false) { account }.newBuilder()
			.socketFactory(link.network.socketFactory)
			.dns { host -> link.network.getAllByName(host).toList() }
			.connectTimeout(2, TimeUnit.SECONDS)
			.readTimeout(3, TimeUnit.SECONDS)
			.callTimeout(4, TimeUnit.SECONDS)
			.build()
		val pings = account.alternates.map { alternate ->
			async(Dispatchers.IO) { alternate.takeIf { client.answersAs(it, account) } }
		}
		pings.firstNotNullOfOrNull { it.await() }.also { pings.forEach { it.cancel() } }
	}

	private fun OkHttpClient.answersAs(alternate: HttpUrl, account: ServerAccount): Boolean = runCatching {
		// first without credentials, so they never go to a device that is no music server
		if (pingStatus(pingUrl(alternate)) == null) return false
		val salt = ByteArray(8).also(SecureRandom()::nextBytes).toHex()
		val url = pingUrl(alternate).newBuilder()
			.addQueryParameter("u", account.username)
			.addQueryParameter("t", md5Hex(account.password + salt))
			.addQueryParameter("s", salt)
			.addQueryParameter("v", "1.16.1")
			.addQueryParameter("c", "Navic")
			.build()
		pingStatus(url) == "ok"
	}.getOrDefault(false)

	private fun OkHttpClient.pingStatus(url: HttpUrl): String? =
		newCall(Request.Builder().url(url).build()).execute().use { response ->
			Json.parseToJsonElement(response.body.string()).jsonObject["subsonic-response"]
				?.jsonObject?.get("status")?.jsonPrimitive?.content
		}

	private fun md5Hex(text: String) =
		MessageDigest.getInstance("MD5").digest(text.toByteArray()).toHex()

	private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }
}
