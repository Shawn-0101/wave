/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.manager.update

import android.app.NotificationChannel
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.IntentCompat
import androidx.core.content.edit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import okhttp3.Request
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import paige.navic.BuildConfig
import paige.navic.MainActivity
import paige.navic.R
import paige.navic.domain.repository.PlayerStateRepository
import paige.navic.playback.MediaPlayer
import paige.navic.ui.navigation.Screen
import paige.navic.util.Logger
import paige.navic.util.network.AppHttp
import java.io.IOException
import java.security.MessageDigest

private const val TAG = "UpdateManager"

@Serializable
data class GitHubRelease(
	@SerialName("tag_name") val tag: String,
	@SerialName("body") val body: String? = null,
	val draft: Boolean = false,
	val assets: List<Asset> = emptyList()
) {
	@Serializable
	data class Asset(
		val name: String,
		val size: Long,
		/** "sha256:" and the hash, made by GitHub. */
		val digest: String? = null,
		@SerialName("browser_download_url") val url: String
	)
}

data class Update(val version: String, val notes: String, val apk: GitHubRelease.Asset)

/** The place in the app before an update, to go back to it after the update. */
@Serializable
data class SavedPlace(val screens: List<Screen>, val wasPlaying: Boolean)

/** Compares versions such as v1.0.0-beta03. A version with fewer parts is the later one: beta04 comes after beta04-test2. */
internal fun isNewer(version: String, than: String): Boolean {
	fun parts(text: String) = Regex("\\d+").findAll(text).map { it.value.toIntOrNull() ?: 0 }.toList()
	val new = parts(version)
	val old = parts(than)
	if (new.isEmpty() || old.isEmpty()) return false
	for (i in 0 until maxOf(new.size, old.size)) {
		val a = new.getOrElse(i) { Int.MAX_VALUE }
		val b = old.getOrElse(i) { Int.MAX_VALUE }
		if (a != b) return a > b
	}
	return false
}

/** The newest release that has a file for this kind of app. */
internal fun findUpdate(releases: List<GitHubRelease>, installed: String, fileName: String): Update? = releases
	.filter { !it.draft && isNewer(it.tag, installed) }
	.mapNotNull { release -> release.assets.find { it.name == fileName }?.let { Update(release.tag, release.body.orEmpty(), it) } }
	.reduceOrNull { best, next -> if (isNewer(next.version, best.version)) next else best }

/** Finds a newer version on GitHub, downloads it, and gives it to Android to install. */
class UpdateManager(
	private val context: Context,
	private val http: AppHttp,
	private val playerState: PlayerStateRepository,
	private val player: MediaPlayer
) {
	sealed interface State {
		data object Unknown : State
		data object Checking : State
		data object UpToDate : State
		data class Available(val update: Update, val hasFailed: Boolean = false) : State
		data class Installing(val update: Update, val progress: Float) : State
		data object CheckFailed : State
	}

	val state: StateFlow<State>
		field = MutableStateFlow<State>(State.Unknown)

	private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
	private val json = Json { ignoreUnknownKeys = true }
	private val places = context.getSharedPreferences(PLACE_FILE, Context.MODE_PRIVATE)

	fun check() {
		if (state.value is State.Checking || state.value is State.Installing) return
		state.value = State.Checking
		scope.launch {
			state.value = try {
				findUpdate(releases(), BuildConfig.VERSION_NAME, BuildConfig.UPDATE_FILE)?.let { State.Available(it) } ?: State.UpToDate
			} catch (e: IOException) {
				Logger.w(TAG, "couldn't check for updates", e)
				State.CheckFailed
			} catch (e: SerializationException) {
				Logger.w(TAG, "the list of releases is not readable", e)
				State.CheckFailed
			}
		}
	}

	private suspend fun releases(): List<GitHubRelease> = withContext(Dispatchers.IO) {
		val request = Request.Builder().url(BuildConfig.UPDATE_URL).header("Accept", "application/vnd.github+json").build()
		http.publicClient().newCall(request).execute().use { response ->
			if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
			json.decodeFromString(response.body.string())
		}
	}

	/** Android closes the app when the new version is in place, so [screens] is saved before that. */
	fun install(screens: List<Screen>) {
		val update = (state.value as? State.Available)?.update ?: return
		state.value = State.Installing(update, 0f)
		scope.launch {
			val installer = context.packageManager.packageInstaller
			var sessionId: Int? = null
			try {
				sessionId = withContext(Dispatchers.IO) { download(installer, update) }
				val wasPlaying = !player.uiState.value.isPaused
				if (wasPlaying) player.pause()
				playerState.setState(player.uiState.value)
				withContext(Dispatchers.IO) {
					places.edit(commit = true) { putString(PLACE, json.encodeToString(SavedPlace(screens, wasPlaying))) }
					installer.openSession(sessionId).use { it.commit(resultIntent(sessionId)) }
				}
			} catch (e: IOException) {
				Logger.e(TAG, "couldn't download the update", e)
				sessionId?.let { runCatching { installer.abandonSession(it) } }
				onFailed()
			} catch (e: SecurityException) {
				Logger.e(TAG, "Android refused the update", e)
				onFailed()
			}
		}
	}

	/** Writes the file straight into an install session. The session is removed when the file is not complete and correct. */
	private suspend fun download(installer: PackageInstaller, update: Update): Int {
		val expected = update.apk.digest?.removePrefix("sha256:") ?: throw IOException("the release has no checksum")
		val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
			setAppPackageName(context.packageName)
			setSize(update.apk.size)
			if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
				setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
			}
		}
		val id = installer.createSession(params)
		try {
			val hash = MessageDigest.getInstance("SHA-256")
			http.publicClient().newCall(Request.Builder().url(update.apk.url).build()).execute().use { response ->
				if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
				installer.openSession(id).use { session ->
					session.openWrite("wave", 0, update.apk.size).use { out ->
						val input = response.body.byteStream()
						val buffer = ByteArray(64 * 1024)
						var done = 0L
						while (true) {
							val count = input.read(buffer)
							if (count < 0) break
							scope.ensureActive()
							out.write(buffer, 0, count)
							hash.update(buffer, 0, count)
							done += count
							state.value = State.Installing(update, (done.toFloat() / update.apk.size).coerceAtMost(1f))
						}
						session.fsync(out)
					}
				}
			}
			val actual = hash.digest().joinToString("") { "%02x".format(it) }
			if (!actual.equals(expected, ignoreCase = true)) throw IOException("the file is damaged")
			return id
		} catch (e: Exception) {
			runCatching { installer.abandonSession(id) }
			throw e
		}
	}

	private fun resultIntent(sessionId: Int) = PendingIntent.getBroadcast(
		context, sessionId, Intent(context, UpdateReceiver::class.java).setAction(ACTION_RESULT),
		// Android adds the result to it
		PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
	).intentSender

	/** The app stays open: the download, the check or the installation did not work, or the user said no. */
	internal fun onFailed() {
		if (takeSavedPlace()?.wasPlaying == true) player.resume()
		state.update { if (it is State.Installing) State.Available(it.update, hasFailed = true) else it }
	}

	/** The place from before the update. It is given once. */
	fun takeSavedPlace(): SavedPlace? {
		val text = places.getString(PLACE, null) ?: return null
		places.edit { remove(PLACE) }
		return runCatching { json.decodeFromString<SavedPlace>(text) }
			.onFailure { Logger.w(TAG, "the saved place is not readable", it) }.getOrNull()
	}

	internal companion object {
		const val ACTION_RESULT = "paige.navic.UPDATE_RESULT"
		const val PLACE_FILE = "update"
		const val PLACE = "place"
	}
}

/** Gets the result of an installation, and opens the app again after an update. */
class UpdateReceiver : BroadcastReceiver(), KoinComponent {
	private val updates: UpdateManager by inject()

	override fun onReceive(context: Context, intent: Intent) {
		when (intent.action) {
			Intent.ACTION_MY_PACKAGE_REPLACED -> {
				val place = context.getSharedPreferences(UpdateManager.PLACE_FILE, Context.MODE_PRIVATE)
				if (place.contains(UpdateManager.PLACE)) reopen(context)
			}

			UpdateManager.ACTION_RESULT -> when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
				PackageInstaller.STATUS_PENDING_USER_ACTION -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
					?.let { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }

				PackageInstaller.STATUS_SUCCESS -> Unit
				else -> {
					Logger.w(TAG, "installation ended with $status: ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}")
					updates.onFailed()
				}
			}
		}
	}

	private fun reopen(context: Context) {
		val open = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
		// Android 10 and later usually do not let a closed app open itself, so there is a notification to tap too.
		runCatching { context.startActivity(open) }
		val manager = NotificationManagerCompat.from(context)
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) manager.createNotificationChannel(
			NotificationChannel(CHANNEL, context.getString(R.string.title_updates), android.app.NotificationManager.IMPORTANCE_HIGH)
		)
		if (!manager.areNotificationsEnabled()) return
		val notification = NotificationCompat.Builder(context, CHANNEL)
			.setSmallIcon(R.drawable.ic_notification)
			.setContentTitle(context.getString(R.string.info_updated, BuildConfig.VERSION_NAME))
			.setContentText(context.getString(R.string.info_updated_continue))
			.setContentIntent(PendingIntent.getActivity(context, 0, open, PendingIntent.FLAG_IMMUTABLE))
			.setPriority(NotificationCompat.PRIORITY_HIGH)
			.setAutoCancel(true)
			.build()
		try {
			manager.notify(NOTIFICATION, notification)
		} catch (e: SecurityException) {
			Logger.w(TAG, "notifications are not allowed", e)
		}
	}

	companion object {
		const val CHANNEL = "app_updates"
		const val NOTIFICATION = 7301
	}
}
