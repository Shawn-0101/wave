/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.manager.session

import io.ktor.client.HttpClient
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.Authenticator
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.Route
import paige.navic.util.network.AppHttp
import paige.navic.util.network.ServerAccount
import paige.navic.util.network.buildKtorEngine
import paige.navic.util.network.isLocalOrPrivate
import java.io.IOException
import java.net.Proxy

/**
 * Access to Navidrome's own API, for features the Subsonic client does not cover. Callers never
 * see the login token: it is added per request, reused while the server accepts it, and renewed
 * once for a request the server rejects with 401.
 */
class NavidromeSession(private val appHttp: AppHttp) {
	private class Token(val account: Triple<HttpUrl, String, String>, val jwt: String)

	private val lock = Any()
	@Volatile
	private var token: Token? = null

	private class Clients(val base: OkHttpClient, val login: OkHttpClient, val api: HttpClient)

	private var clients: Clients? = null

	/** Runs [block] with the client and the server's base URL. */
	suspend fun <T> use(block: suspend (HttpClient, String) -> T): T {
		val account = appHttp.account ?: throw IOException("Signed out")
		return block(clients().api, account.server.toString().trimEnd('/'))
	}

	// shortcut: replaced clients are left to the GC, not closed, as requests may still use them
	@Synchronized
	private fun clients(): Clients {
		val base = appHttp.serverClient()
		clients?.takeIf { it.base === base }?.let { return it }
		// no redirects: a redirect to another host would carry the token, or the password
		val login = base.newBuilder()
			.followRedirects(false)
			.followSslRedirects(false)
			.addNetworkInterceptor(::requireSafeTransport)
			.build()
		val api = login.newBuilder().addInterceptor(auth).authenticator(auth).build()
		return Clients(base, login, HttpClient(buildKtorEngine(api)) { followRedirects = false })
			.also { clients = it }
	}

	private val auth = object : Interceptor, Authenticator {
		override fun intercept(chain: Interceptor.Chain): Response {
			val account = appHttp.account ?: throw IOException("Signed out")
			val request = chain.request()
			if (!account.owns(request.url.host)) throw IOException("Not the signed-in server")
			val used = valid(account, rejected = null)
			val response = chain.proceed(request.withToken(used))
			// Navidrome renews the token on use; keep the newest one
			response.header(AUTH_HEADER)?.removePrefix("Bearer ")?.takeIf { it.isNotBlank() }?.let { fresh ->
				synchronized(lock) { if (token === used) token = Token(used.account, fresh) }
			}
			return response
		}

		override fun authenticate(route: Route?, response: Response): Request? {
			if (response.priorResponse != null) return null
			val used = response.request.tag(Token::class.java) ?: return null
			val account = appHttp.account?.takeIf { it.identity() == used.account } ?: return null
			return response.request.withToken(valid(account, rejected = used))
		}
	}

	/** The cached token for [account], or a new login when there is none or it is [rejected]. */
	private fun valid(account: ServerAccount, rejected: Token?): Token = synchronized(lock) {
		token?.takeIf { it.account == account.identity() && it !== rejected }
			?: Token(account.identity(), login(account)).also { token = it }
	}

	private fun login(account: ServerAccount): String {
		val body = buildJsonObject {
			put("username", account.username)
			put("password", account.password)
		}.toString().toRequestBody(JSON)
		val url = account.server.newBuilder().addPathSegments("auth/login").build()
		clients().login.newCall(Request.Builder().url(url).post(body).build()).execute().use { response ->
			if (!response.isSuccessful) throw IOException("Server login returned ${response.code}")
			return Json.parseToJsonElement(response.body.string()).jsonObject["token"]
				?.jsonPrimitive?.contentOrNull
				?: throw IOException("Server login returned no token")
		}
	}

	private fun Request.withToken(token: Token) = newBuilder()
		.header(AUTH_HEADER, "Bearer ${token.jwt}")
		.tag(Token::class.java, token)
		.build()

	private fun ServerAccount.identity() = Triple(server, username, password)

	private companion object {
		const val AUTH_HEADER = "X-ND-Authorization"
		val JSON = "application/json".toMediaType()

		/**
		 * The password and token must never cross the internet unencrypted: plain http is
		 * allowed only on a direct connection to a local or private address.
		 */
		fun requireSafeTransport(chain: Interceptor.Chain): Response {
			val request = chain.request()
			if (!request.isHttps) {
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
