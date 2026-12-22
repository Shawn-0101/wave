/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.manager.session

import com.russhwolf.settings.Settings
import com.russhwolf.settings.set
import dev.zt64.subsonic.api.model.Role
import dev.zt64.subsonic.api.model.SubsonicErrorCode
import dev.zt64.subsonic.api.model.SubsonicException
import dev.zt64.subsonic.api.model.User
import dev.zt64.subsonic.client.SubsonicAuth
import dev.zt64.subsonic.client.SubsonicClient
import io.ktor.client.plugins.UserAgent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import paige.navic.domain.manager.runtime.PreferenceManager
import paige.navic.domain.manager.session.connectivity.ConnectivityManager
import paige.navic.domain.manager.session.connectivity.NetworkStatus
import paige.navic.ui.util.AddressUtil
import paige.navic.util.Logger
import paige.navic.util.TTLLruCache
import paige.navic.util.getEncryptedString
import paige.navic.util.insertEncryptedString
import paige.navic.util.network.AppHttp
import paige.navic.util.network.ServerAccount
import paige.navic.util.network.buildKtorEngine
import java.util.UUID
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.DurationUnit

sealed interface SessionState {
	data object Unauthenticated : SessionState
	data object Restoring : SessionState
	data class Authenticated(
		val currentUser: User?,
		/* use this to check the music server being used */
		val serverInfo: Any? = null
	) : SessionState
}

class SessionManager(
	private val settings: Settings,
	private val preferenceManager: PreferenceManager,
	private val appHttp: AppHttp,
	private val connectivityManager: ConnectivityManager
) {
	val ttlLruCache = TTLLruCache<String, String>(
		maxSize = 500,
		defaultTtlMillis = 30.minutes.toLong(DurationUnit.MILLISECONDS)
	)

	private companion object {
		const val TAG = "SessionManager"
		const val USER_AGENT = "Navic"
		const val ACCOUNT_ID = "queueAccountId"
		const val SIGNED_OUT_USER = "signedOutUser"
	}

	private val hasStoredCredentials: Boolean
		get() = username.isNotBlank() && password.isNotBlank() && instanceUrl.isNotBlank()

	private val _state = MutableStateFlow(
		if (hasStoredCredentials) SessionState.Restoring else SessionState.Unauthenticated
	)
	val sessionState: StateFlow<SessionState> = _state.asStateFlow()

	private val _supportsTranscoding = MutableStateFlow(
		settings.getBoolean("supportsTranscoding", false)
	)
	val supportsTranscoding: StateFlow<Boolean> = _supportsTranscoding.asStateFlow()

	private val mutex = Mutex()
	private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

	var username: String
		get() = settings.getString("username", "")
		private set(value) {
			settings["username"] = value
		}

	var password: String
		get() = settings.getEncryptedString("password", "")
		private set(value) {
			settings.insertEncryptedString("password", value)
		}

	/**
	 * Ties queued offline changes to this sign-in. It survives restarts, address changes and a
	 * sign-out forced by a changed password; a logout or another account ends it, so the next
	 * account never sends the last one's changes.
	 */
	val accountId: String?
		@Synchronized get() {
			if (!hasStoredCredentials) return null
			return settings.getStringOrNull(ACCOUNT_ID) ?: UUID.randomUUID().toString().also { settings[ACCOUNT_ID] = it }
		}

	var instanceUrl: String
		get() = settings.getString("instanceUrl", "")
		private set(value) {
			settings["instanceUrl"] = value
		}

	var api: SubsonicClient = createClient(
		instanceUrl = instanceUrl,
		username = username,
		password = password
	)
		private set

	init {
		publishAccount()
		if (hasStoredCredentials) {
			scope.launch {
				try {
					login(instanceUrl, username, password)
				} catch (e: SubsonicException) {
					if (e.code == SubsonicErrorCode.WRONG_USERNAME_OR_PASSWORD) {
						Logger.e(TAG, "Credentials invalid, logging out", e)
						settings[SIGNED_OUT_USER] = username
						signOut()
					} else {
						Logger.w(TAG, "SubsonicException during restoration: $e")
						_state.value = SessionState.Authenticated(currentUser = null, serverInfo = null)
					}
				} catch (e: Exception) {
					Logger.w(TAG, "Failed to reach server during restoration, treating as offline authenticated", e)
					_state.value = SessionState.Authenticated(
						currentUser = null,
						serverInfo = null
					)
				}
			}
		}
		signInOnReconnect()
	}

	@OptIn(FlowPreview::class)
	private fun signInOnReconnect() {
		// an offline start leaves currentUser null (no sharing, no server info) until we sign in again
		scope.launch {
			connectivityManager.status
				// with a VPN the network stays the same and only its capabilities change
				.filter { it is NetworkStatus.NetworkAvailable || it is NetworkStatus.NetworkCapsChanged }
				.debounce(300.milliseconds)
				.collect {
					val state = _state.value
					if (state !is SessionState.Authenticated || state.currentUser != null || !hasStoredCredentials) {
						return@collect
					}
					try {
						login(instanceUrl, username, password)
					} catch (e: CancellationException) {
						throw e
					} catch (e: Exception) {
						Logger.w(TAG, "Re-authentication after reconnect failed", e)
					}
				}
		}
	}

	private fun createClient(
		instanceUrl: String,
		username: String,
		password: String
	) = SubsonicClient.Companion(
		baseUrl = instanceUrl,
		auth = SubsonicAuth.Token(
			username = username,
			password = password,
		),
		client = USER_AGENT,
		clientConfig = {
			install(UserAgent) {
				agent = USER_AGENT
			}
		},
		engine = buildKtorEngine(
			// an address that is not saved yet must answer itself, not through an alternate
			ServerAccount.of(
				instanceUrl, username, password,
				if (instanceUrl == this.instanceUrl) preferenceManager.alternateServerAddresses else emptyList()
			)
				?.let(appHttp::serverClient)
				?: appHttp.publicClient()
		)
	)

	/** Tells the HTTP clients which server the server-only settings apply to, in one step. */
	private fun publishAccount() {
		appHttp.account = if (hasStoredCredentials) {
			ServerAccount.of(instanceUrl, username, password, preferenceManager.alternateServerAddresses)
		} else {
			null
		}
	}

	@Throws(SubsonicException::class)
	suspend fun login(
		instanceUrl: String,
		username: String,
		password: String
	) {
		val client = createClient(instanceUrl, username, password)

		val pingResult = client.ping()
		Logger.i(TAG, "Ping result: $pingResult")

		val user = fetchCurrentUser(username, client)

		val extensions = runCatching {
			client.getOpenSubsonicExtensions()
		}.getOrDefault(emptyList())
		_supportsTranscoding.value = extensions.any { it.name == "transcoding" }
		settings["supportsTranscoding"] = _supportsTranscoding.value

		settings.getStringOrNull(SIGNED_OUT_USER)?.let { previous ->
			val sameHost = instanceUrl.toHttpUrlOrNull()?.host == this.instanceUrl.toHttpUrlOrNull()?.host
			if (!sameHost || !username.equals(previous, ignoreCase = true)) endAccount()
			settings.remove(SIGNED_OUT_USER)
		}
		this.instanceUrl = instanceUrl
		this.username = username
		this.password = password
		refreshClient()
		_state.value = SessionState.Authenticated(
			currentUser = user,
			serverInfo = pingResult
		)
	}

	fun logout() {
		endAccount()
		settings.remove(SIGNED_OUT_USER)
		signOut()
	}

	/** Drops what belongs to one account: its queue id, and alternates no other account may be sent to. */
	private fun endAccount() {
		settings.remove(ACCOUNT_ID)
		preferenceManager.alternateServerAddresses = emptyList()
	}

	private fun signOut() {
		settings["username"] = null
		settings.remove("password")
		_supportsTranscoding.value = false
		settings["supportsTranscoding"] = false
		ttlLruCache.clear()
		publishAccount()
		_state.value = SessionState.Unauthenticated
	}

	fun refreshClient() {
		publishAccount()
		api = createClient(
			instanceUrl = instanceUrl,
			username = username,
			password = password,
		)
	}

	/** Moves the current account to another address of the same server; false if it doesn't answer. */
	suspend fun updateInstanceUrl(url: String): Boolean {
		val formattedUrl = AddressUtil.normalizeServerUrl(url) ?: return false
		if (formattedUrl == instanceUrl) return true
		return try {
			login(formattedUrl, username, password)
			true
		} catch (e: CancellationException) {
			throw e
		} catch (e: Exception) {
			Logger.w(TAG, "New instance URL did not answer", e)
			false
		}
	}

	fun getCoverArtUrl(coverArtId: String) = api.getCoverArtUrl(
		coverArtId,
		auth = true,
		size = "${preferenceManager.coverArtQuality.value}"
	)

	// TODO: use getTokenInfo instead to retrieve the username, will be required when implementing API key support
	private suspend fun fetchCurrentUser(
		username: String = this.username,
		client: SubsonicClient = api
	): User = mutex.withLock {
		// TODO: custom exception instead of the generic "Exception"
		if (username.isBlank()) {
			throw Exception("Failed to get current user because the username is blank")
		}

		client.getUser(username)
	}
}

fun User.hasRole(role: Role): Boolean {
	return this.roles.contains(role)
}

fun User.canShare(): Boolean {
	return this.hasRole(Role.SHARE)
}

fun SessionManager.canUserShare(): Boolean {
	return (sessionState.value as? SessionState.Authenticated)?.currentUser?.canShare() == true
}
