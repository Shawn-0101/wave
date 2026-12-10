/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.util.network

import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.ProxyBuilder
import io.ktor.client.engine.ProxyConfig
import io.ktor.client.engine.http
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.header
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import javax.net.ssl.HttpsURLConnection
import paige.navic.domain.manager.runtime.PreferenceManager
import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManager

val PROXY_URL_REGEX = Regex("(socks[4-5]?|https?)?://(.+):?(\\d+)")

fun String.getProxyUrlOrNull(): String? {
	return this.trim().takeIf { PROXY_URL_REGEX.matches(it) }
}

fun createSSLSocketFactory(trustManagers: Array<TrustManager>): SSLSocketFactory? {
	return SSLContext.getInstance("SSL").also {
		it.init(null, trustManagers, SecureRandom())
	}.socketFactory
}

fun buildKtorEngine(
	okHttpClient: OkHttpClient
): HttpClientEngine {
	return OkHttp.create {
		config {
			preconfigured = okHttpClient
		}
	}
}

fun buildOkHttpConfig(
	proxyUrl: String? = null,
	trustAllCerts: Boolean = false,
	dnsResolver: Dns? = null,
	customHeaders: Map<String, String>? = null,
	/** A server not saved yet (a login in progress) that "Ignore SSL certificates" also covers. */
	pendingServerUrl: String? = null
): OkHttpClient.Builder {
	return OkHttpClient.Builder().apply {
		proxyUrl?.let {
			proxy(extractProxyConfigFromUrl(it))
		}

		connectTimeout(3, TimeUnit.SECONDS)

		// only the user's own server hosts are known through the resolver; without it, stay strict
		if (trustAllCerts && dnsResolver is NavicDnsResolver) {
			val pendingHost = pendingServerUrl?.toHttpUrlOrNull()?.host
			val isServerHost = { host: String? ->
				dnsResolver.isServerHost(host) || (host != null && host.equals(pendingHost, ignoreCase = true))
			}
			val noopTrustManager = NoopTrustManager(isServerHost)
			createSSLSocketFactory(
				arrayOf(noopTrustManager)
			)?.let {
				sslSocketFactory(it, noopTrustManager)
			}
			val defaultVerifier = HttpsURLConnection.getDefaultHostnameVerifier()
			hostnameVerifier { host, session ->
				isServerHost(host) || defaultVerifier.verify(host, session)
			}
		}

		dnsResolver?.let {
			dns(it)
			if (it is NavicDnsResolver) {
				this.addInterceptor(it.requestInterceptor)
			}
		}

		if (!customHeaders.isNullOrEmpty()) {
			addInterceptor {
				val request = it.request()
					.newBuilder()
					.apply {
						customHeaders.forEach(::header)
					}.build()

				it.proceed(request)
			}
		}
	}
}

// media3's ktor data source is bugged
fun createOkHttpClient(
	proxyUrl: String?,
	trustAllCerts: Boolean,
	dnsResolver: Dns? = null,
	customHeaders: Map<String, String>? = null,
	pendingServerUrl: String? = null
): OkHttpClient {
	return buildOkHttpConfig(
		proxyUrl,
		trustAllCerts,
		dnsResolver,
		customHeaders,
		pendingServerUrl
	).build()
}

fun createHttpClient(
	trustAllCerts: Boolean = false,
	customHeaders: Map<String, String>? = null,
	proxyUrl: String? = null,
	dnsResolver: Dns? = null
): HttpClient {
	val engine = buildKtorEngine(
		createOkHttpClient(
			proxyUrl,
			trustAllCerts,
			dnsResolver
		)
	)
	val block: HttpClientConfig<*>.() -> Unit = {
		if (customHeaders?.isNotEmpty() == true) {
			defaultRequest {
				customHeaders.forEach { (key, value) -> header(key, value) }
			}
		}
	}

	return HttpClient(engine, block)
}

fun extractProxyConfigFromUrl(url: String): ProxyConfig? {
	if (url.startsWith("http")) {
		return ProxyBuilder.http(url)
	} else if (url.startsWith("socks")) {
		val (host, port) = parseSocksProxy(url) ?: return null
		return ProxyBuilder.socks(host, port)
	}
	return null
}

/** Host and port of a socks4/5 proxy URL; the port defaults to 1080. */
fun parseSocksProxy(url: String): Pair<String, Int>? {
	val match = Regex("^socks[45]?://([^:/]+)(?::(\\d{1,5}))?/?$").matchEntire(url.trim()) ?: return null
	val port = match.groupValues[2].toIntOrNull() ?: 1080
	return (match.groupValues[1] to port).takeIf { port in 1..65535 }
}

fun createHttpClientWithPreferences(
	preferenceManager: PreferenceManager,
	dnsResolver: NavicDnsResolver
): HttpClient {
	return createHttpClient(
		preferenceManager.dangerousSslNoopEnabled,
		preferenceManager.customHeadersMap(),
		preferenceManager.proxyUrl,
		dnsResolver
	)
}
