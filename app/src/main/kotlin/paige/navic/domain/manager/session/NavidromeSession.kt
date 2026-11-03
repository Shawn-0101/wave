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
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import paige.navic.domain.manager.runtime.PreferenceManager
import paige.navic.util.network.NavicDnsResolver
import paige.navic.util.network.createHttpClientWithPreferences

/** Access to Navidrome's own API, for features the Subsonic client does not cover. */
class NavidromeSession(
	private val sessionManager: SessionManager,
	private val preferenceManager: PreferenceManager,
	private val dnsResolver: NavicDnsResolver
) {
	/** Logs in and runs [block] with the client, the server's base URL and the auth header value. */
	suspend fun <T> use(block: suspend (HttpClient, String, String) -> T): T {
		val base = sessionManager.instanceUrl.trimEnd('/')
		val client = createHttpClientWithPreferences(preferenceManager, dnsResolver)
		return try {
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
			val token = Json.parseToJsonElement(response.bodyAsText()).jsonObject["token"]
				?.jsonPrimitive?.contentOrNull
				?: error("Server login returned no token")
			block(client, base, "Bearer $token")
		} finally {
			client.close()
		}
	}

	companion object {
		const val AUTH_HEADER = "X-ND-Authorization"
	}
}
