/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.playback.exoplayer

import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import paige.navic.R
import paige.navic.domain.manager.playback.EqualizerManager
import paige.navic.domain.manager.playback.SleepTimerManager
import paige.navic.domain.manager.playback.SleepTimerMode
import paige.navic.playback.exoplayer.impl.listeners.DeckListener
import paige.navic.playback.exoplayer.impl.listeners.ScrobbleExoListener
import paige.navic.domain.manager.runtime.NotificationIds
import paige.navic.domain.manager.runtime.NotificationStringIds
import paige.navic.domain.manager.runtime.PreferenceManager
import paige.navic.domain.manager.session.connectivity.ReachabilityFlow
import paige.navic.domain.manager.session.SessionManager
import paige.navic.domain.manager.session.SyncManager
import paige.navic.domain.manager.session.DownloadManager
import androidx.core.net.toUri
import paige.navic.playback.exoplayer.impl.playback.Crossfader
import paige.navic.playback.exoplayer.impl.playback.ExoEqualizerManager

@OptIn(UnstableApi::class)
class ExoPlaybackService : MediaSessionService(), KoinComponent {
	private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())

	private val serviceScope = MainScope()

	private val stateHolder: ExoStateHolder by inject()

	private val reachability: ReachabilityFlow by inject()

	private val syncManager: SyncManager by inject()
	private val sessionManager: SessionManager by inject()
	private val preferenceManager: PreferenceManager by inject()
	private val equalizerManager: EqualizerManager by inject()
	private val downloadManager: DownloadManager by inject()
	private val sleepTimerManager: SleepTimerManager by inject()

	// The service lives whenever music plays, even with the app closed, so it is what tells the widgets.
	private val widgetUpdater = object : DeckListener {
		override fun onPlayerChanged(player: Player) = broadcastNowPlaying(player)

		override fun onEvents(player: Player, events: Player.Events) {
			if (events.containsAny(Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_IS_PLAYING_CHANGED, Player.EVENT_MEDIA_METADATA_CHANGED)) {
				broadcastNowPlaying(player)
			}
		}
	}

	private lateinit var exoEqualizerManager: ExoEqualizerManager

	private lateinit var scrobbleListener: ScrobbleExoListener

	private lateinit var crossfader: Crossfader

	override fun onCreate() {
		super.onCreate()
		exoEqualizerManager = ExoEqualizerManager(
			equalizerManager,
			this
		)
		stateHolder.initState()

		val notificationProvider = DefaultMediaNotificationProvider.Builder(this)
			.apply {
				setChannelId(NotificationStringIds.CHANNEL_MEDIA_SESSION_ID)
				setNotificationId(NotificationIds.MEDIA_SESSION)
				setChannelName(R.string.media_session_channel_name)
			}.build()
			.apply {
				setSmallIcon(R.drawable.ic_notification)
			}

		setMediaNotificationProvider(notificationProvider)

		stateHolder.apply {
			scrobbleListener = ScrobbleExoListener(
				playerInstance,
				reachability,
				syncManager,
				sessionManager,
				preferenceManager
			)

			crossfader = Crossfader(
				decks = this,
				seconds = { preferenceManager.activeCrossfadeSeconds },
				// The timer pauses at the song change, which a crossfade would make too early.
				mustPlayToEnd = { (sleepTimerManager.mode.value as? SleepTimerMode.Songs)?.remaining == 1 }
			)

			addPlayerListener(scrobbleListener)
			addPlayerListener(crossfader)
			addPlayerListener(exoEqualizerManager)
			addPlayerListener(widgetUpdater)

			exoEqualizerManager.apply {
				applyEqualizerMode(equalizerManager.config.value.mode)
				scope.launch(Dispatchers.Main) {
					equalizerManager.config.collect { updateConfig() }
				}
			}
		}
	}

	private fun broadcastNowPlaying(player: Player) {
		val metadata = player.mediaMetadata
		// The item's artwork is a navic:// link the widget can't load; its last segment is the cover id.
		val coverId = metadata.artworkUri?.lastPathSegment
		val intent = Intent("$packageName.NOW_PLAYING_UPDATED").apply {
			setPackage(packageName)
			putExtra("isPlaying", player.isPlaying)
			putExtra("title", metadata.title?.toString() ?: "Unknown song")
			putExtra("artist", metadata.artist?.toString() ?: "Unknown artist")
			putExtra("artUrl", coverId?.let { id ->
				downloadManager.getCoverArtFile(id)?.toUri()?.toString() ?: sessionManager.getCoverArtUrl(id)
			})
		}
		sendBroadcast(intent)
	}

	override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession {
		return stateHolder.mediaSession
	}

	override fun onTaskRemoved(rootIntent: Intent?) {
		pauseAllPlayersAndStopSelf()
	}

	override fun onDestroy() {
		exoEqualizerManager.releaseEqualizer()
		scrobbleListener.release()
		crossfader.release()
		serviceScope.cancel()
		// The equalizer config collector would otherwise outlive the service and pile up on restarts.
		scope.cancel()
		stopForeground(STOP_FOREGROUND_REMOVE)
		stateHolder.destroySession()
		super.onDestroy()
		stopSelf()
	}
}
