/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.manager.session

import io.ktor.client.HttpClient
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.Interceptor
import okhttp3.Response
import paige.navic.domain.manager.runtime.PreferenceManager
import paige.navic.util.network.AlternateProbe
import paige.navic.util.network.NavicDnsResolver
import paige.navic.util.network.buildKtorEngine
import paige.navic.util.network.buildOkHttpConfig
import paige.navic.util.network.isLocalOrPrivate
import java.io.IOException
import java.net.Proxy

/** Access to Navidrome's own API, for features the Subsonic client does not cover. */
class NavidromeSession(
	private val sessionManager: SessionManager,
	private val preferenceManager: PreferenceManager,
	private val dnsResolver: NavicDnsResolver
) {
	private val loginLock = Mutex()
	@Volatile
	private var token: String? = null
	private var tokenAccount = ""
	private var tokenTime = 0L

	/**
	 * Runs [block] with the client, the server's base URL and the auth header value. The login
	 * token is reused for [TOKEN_MILLIS], so the password is sent once, not on every call.
	 */
	suspend fun <T> use(block: suspend (HttpClient, String, String) -> T): T {
		val base = sessionManager.instanceUrl.trimEnd('/')
		var rejected = false
		val client = HttpClient(
			buildKtorEngine(
				buildOkHttpConfig(
					preferenceManager.proxyUrl,
					preferenceManager.dangerousSslNoopEnabled,
					dnsResolver,
					preferenceManager.customHeadersMap()
				)
					.addInterceptor { chain ->
						chain.proceed(chain.request()).also { if (it.code == 401) rejected = true }
					}
					.addNetworkInterceptor(::requireSafeTransport)
					.build()
			)
		)
		return try {
			val (used, wasCached) = token(client, base)
			rejected = false
			val result = block(client, base, "Bearer $used")
			if (!rejected) return result
			// an expired or revoked token: drop it, and repeat once with a new login if it was a cached one
			loginLock.withLock { if (token == used) token = null }
			if (wasCached) block(client, base, "Bearer ${token(client, base).first}") else result
		} finally {
			client.close()
		}
	}

	/** The login token, and whether it came from the cache. */
	private suspend fun token(client: HttpClient, base: String): Pair<String, Boolean> = loginLock.withLock {
		val account = "$base\n${sessionManager.username}\n${sessionManager.password}"
		token?.let {
			if (account == tokenAccount && System.currentTimeMillis() - tokenTime < TOKEN_MILLIS) return it to true
		}
		val response = client.post("$base/auth/login") {
			contentType(ContentType.Application.Json)
			setBody(
				buildJsonObject {
					put("username", sessionManager.username)
					put("password", sessionManager.password)
				}.toString()
			)
		}
		check(response.status.isSuccess()) { "Server login returned ${response.status.value}" }
		val newToken = Json.parseToJsonElement(response.bodyAsText()).jsonObject["token"]
			?.jsonPrimitive?.contentOrNull
			?: error("Server login returned no token")
		token = newToken
		tokenAccount = account
		tokenTime = System.currentTimeMillis()
		newToken to false
	}

	companion object {
		const val AUTH_HEADER = "X-ND-Authorization"
		private const val TOKEN_MILLIS = 30 * 60 * 1000L

		/**
		 * The password and token must never cross the internet unencrypted: plain http is
		 * allowed only on a direct connection to a local or private address.
		 */
		private fun requireSafeTransport(chain: Interceptor.Chain): Response {
			val request = chain.request()
			if (!request.isHttps && request.tag(AlternateProbe::class.java) == null) {
				val route = chain.connection()?.route()
				val address = route?.socketAddress?.address
				val direct = route?.proxy?.type() == Proxy.Type.DIRECT
				if (!direct || address == null || !address.isLocalOrPrivate()) {
					throw IOException("Navidrome features need https outside the local network")
				}
			}
			return chain.proceed(request)
		}
	}
}
