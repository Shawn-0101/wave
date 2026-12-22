/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.playback.exoplayer

import paige.navic.MainActivity
import paige.navic.playback.exoplayer.impl.playback.ExoAudioLevelProcessor
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Process
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.AudioProcessorChain
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.ffmpeg.FfmpegAudioRenderer
import androidx.media3.exoplayer.BaseRenderer
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.RenderersFactory
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.MediaCodecAudioRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.ShuffleOrder
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.flac.FlacExtractor
import androidx.media3.extractor.mkv.MatroskaExtractor
import androidx.media3.extractor.mp3.Mp3Extractor
import androidx.media3.extractor.mp4.FragmentedMp4Extractor
import androidx.media3.extractor.mp4.Mp4Extractor
import androidx.media3.extractor.ogg.OggExtractor
import androidx.media3.extractor.text.DefaultSubtitleParserFactory
import androidx.media3.extractor.ts.AdtsExtractor
import androidx.media3.extractor.wav.WavExtractor
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import androidx.media3.session.SessionToken
import coil3.ImageLoader
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import org.koin.java.KoinJavaComponent
import paige.navic.playback.MediaPlayer
import paige.navic.domain.manager.runtime.PreferenceManager
import paige.navic.domain.manager.runtime.StorageManager
import paige.navic.domain.manager.session.SessionManager
import paige.navic.playback.exoplayer.impl.cache.NavicDataSource
import paige.navic.playback.exoplayer.impl.listeners.DeckListener
import paige.navic.playback.exoplayer.impl.listeners.ExoDiscordIntegrationImpl
import paige.navic.playback.exoplayer.impl.playback.CrossfadeDecks
import paige.navic.playback.exoplayer.impl.playback.Deck
import paige.navic.playback.exoplayer.impl.playback.ExoAudioGainProcessor
import paige.navic.playback.exoplayer.impl.util.ExoArtworkLoader
import kotlin.time.Duration.Companion.seconds
import kotlin.time.DurationUnit

@OptIn(UnstableApi::class)
class ExoStateHolder : KoinComponent, CrossfadeDecks {
	private val context: Context by inject()
	private val preferenceManager: PreferenceManager by inject()
	private val dataSource: NavicDataSource.NavicDataSourceFactory by inject()
	private val sessionManager: SessionManager by inject()
	private val imageLoader: ImageLoader by inject()
	private val storageManager: StorageManager by inject()
	private val mutex = Mutex()

	private var isInitialized = false

	override lateinit var deck: Deck
		private set

	// ExoPlaybackService and AudioGainManager depends on these fields below
	val playerInstance: ExoPlayer
		get() = deck.player
	lateinit var mediaSession: MediaSession

	/** The gain of the playing deck; it exists before the first deck does. */
	var gainProcessor = ExoAudioGainProcessor()
		private set

	private val listeners = mutableListOf<Player.Listener>()

	private inner class MediaSessionCallback : MediaSession.Callback {
		private val player: ExoPlayer
			get() = playerInstance

		override fun onConnect(
			session: MediaSession,
			controller: MediaSession.ControllerInfo
		): MediaSession.ConnectionResult {
			// only the app may edit the playlist or push a shuffle order, otherwise
			// external controllers desync the app queue from the player timeline
			val isOwnApp = controller.uid == Process.myUid()

			val sessionCommands = MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS
				.buildUpon()
				.add(SessionCommand(COMMAND_SHUFFLE, Bundle.EMPTY))
				.add(SessionCommand(COMMAND_REPEAT, Bundle.EMPTY))
				.apply {
					if (isOwnApp) add(SessionCommand(COMMAND_SET_SHUFFLE_ORDER, Bundle.EMPTY))
				}
				.build()

			val playerCommands =
				if (isOwnApp) {
					MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS
				} else {
					MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS
						.buildUpon()
						.remove(Player.COMMAND_CHANGE_MEDIA_ITEMS)
						.remove(Player.COMMAND_SET_MEDIA_ITEM)
						.build()
				}

			return MediaSession.ConnectionResult.accept(sessionCommands, playerCommands)
		}

		override fun onCustomCommand(
			session: MediaSession,
			controller: MediaSession.ControllerInfo,
			customCommand: SessionCommand,
			args: Bundle
		): ListenableFuture<SessionResult> {
			when (customCommand.customAction) {
				COMMAND_SHUFFLE -> {
					player.shuffleModeEnabled = !player.shuffleModeEnabled
				}

				COMMAND_REPEAT -> {
					player.repeatMode = when (player.repeatMode) {
						Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
						Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
						else -> Player.REPEAT_MODE_OFF
					}
				}

				COMMAND_SET_SHUFFLE_ORDER -> {
					val order = args.getIntArray(KEY_SHUFFLE_ORDER)
					if (order != null && order.size == player.mediaItemCount) {
						player.setShuffleOrder(
							ShuffleOrder.DefaultShuffleOrder(order, System.nanoTime())
						)
					}
				}
			}

			return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
		}

		// Without this, a widget or headset play while the app is closed starts the service with nothing
		// to play, it never goes foreground, and Android kills the app.
		override fun onPlaybackResumption(
			mediaSession: MediaSession,
			controller: MediaSession.ControllerInfo,
			isForPlayback: Boolean
		): ListenableFuture<MediaSession.MediaItemsWithStartPosition> =
			KoinJavaComponent.get<MediaPlayer>(MediaPlayer::class.java).playbackResumption()
	}

	private val extractorsFactory = ExtractorsFactory {
		arrayOf(
			FlacExtractor(),
			WavExtractor(),
			FragmentedMp4Extractor(DefaultSubtitleParserFactory.UNSUPPORTED),
			Mp4Extractor(DefaultSubtitleParserFactory.UNSUPPORTED),
			OggExtractor(),
			MatroskaExtractor(DefaultSubtitleParserFactory.UNSUPPORTED),
			AdtsExtractor(AdtsExtractor.FLAG_ENABLE_CONSTANT_BITRATE_SEEKING),
			Mp3Extractor(Mp3Extractor.FLAG_ENABLE_CONSTANT_BITRATE_SEEKING)
		)
	}

	private fun createRenderers(context: Context, vararg audioProcessors: AudioProcessor): RenderersFactory {
		val audioSinkBuilder = DefaultAudioSink.Builder(context)

		if (preferenceManager.floatOutputEnabled) {
			// using setAudioProcessors will indirectly use the default audio processor chain
			// which by default uses the silence skipper and playback speed audio processors,
			// they both don't work with anything that isn't 16 bit pcm,
			// so exoplayer (our fork) will just happily ignore the replaygain processor
			// that's why this below is being done
			audioSinkBuilder
				.setEnableFloatOutput(true)
				.setAudioProcessorChain(object : AudioProcessorChain {
					override fun getAudioProcessors(inputFormat: Format): Array<out AudioProcessor> {
						return audioProcessors
					}

					override fun applyPlaybackParameters(playbackParameters: PlaybackParameters): PlaybackParameters {
						return PlaybackParameters.DEFAULT
					}

					override fun applySkipSilenceEnabled(skipSilenceEnabled: Boolean): Boolean {
						return false
					}

					override fun getMediaDuration(playoutDuration: Long): Long {
						return playoutDuration
					}

					override fun getSkippedOutputFrameCount(): Long {
						return 0
					}
				})
		} else {
			audioSinkBuilder.setAudioProcessors(audioProcessors)
		}

		val audioSink = audioSinkBuilder.build()

		return RenderersFactory { eventHandler, _, eventListener, _, _ ->
			arrayOf<BaseRenderer>(
				FfmpegAudioRenderer(
					eventHandler,
					eventListener,
					audioSink
				),
				MediaCodecAudioRenderer(
					context,
					MediaCodecSelector.DEFAULT,
					eventHandler,
					eventListener,
					audioSink
				)
			)
		}
	}

	private fun makeButtons(player: Player) = buildList {
		add(
			CommandButton.Builder(
				if (player.shuffleModeEnabled) {
					CommandButton.ICON_SHUFFLE_ON
				} else {
					CommandButton.ICON_SHUFFLE_OFF
				}
			)
				.setDisplayName("Shuffle")
				.setSessionCommand(SessionCommand(COMMAND_SHUFFLE, Bundle.EMPTY))
				.build()
		)

		add(
			CommandButton.Builder(
				when (player.repeatMode) {
					Player.REPEAT_MODE_OFF -> CommandButton.ICON_REPEAT_OFF
					Player.REPEAT_MODE_ALL -> CommandButton.ICON_REPEAT_ALL
					else -> CommandButton.ICON_REPEAT_ONE
				}
			)
				.setDisplayName("Repeat")
				.setSessionCommand(SessionCommand(COMMAND_REPEAT, Bundle.EMPTY))
				.build()
		)
	}

	private fun createLoadControl(): LoadControl = DefaultLoadControl.Builder().apply {
		setBufferDurationsMs(
			/* minBufferMs = */ 32_000,
			/* maxBufferMs = */ 64_000,
			/* bufferForPlaybackMs = */ 2_500,
			/* bufferForPlaybackAfterRebufferMs = */ 5_000
		)
		setBackBuffer(10_000, true)
	}.build()

	private val audioAttributes = AudioAttributes.Builder()
		.setUsage(C.USAGE_MEDIA)
		.setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
		.build()

	private fun createDeck(gain: ExoAudioGainProcessor, handleAudioFocus: Boolean): Deck {
		val level = ExoAudioLevelProcessor()
		val player = ExoPlayer.Builder(
			context,
			createRenderers(context, gain, level)
		).apply {
			setLoadControl(createLoadControl())
			setMediaSourceFactory(DefaultMediaSourceFactory(dataSource, extractorsFactory))
			setHandleAudioBecomingNoisy(true)
			setWakeMode(C.WAKE_MODE_NETWORK)
		}.build()

		player.setAudioAttributes(audioAttributes, handleAudioFocus)
		player.trackSelectionParameters =
			player.trackSelectionParameters.buildUpon().setAudioOffloadPreferences(
				TrackSelectionParameters.AudioOffloadPreferences
					.Builder()
					.setIsGaplessSupportRequired(preferenceManager.gaplessPlayback)
					.setAudioOffloadMode(
						if (preferenceManager.audioOffload) {
							TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_ENABLED
						} else {
							TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_DISABLED
						}
					)
					.build()
			).build()
		player.preloadConfiguration = ExoPlayer.PreloadConfiguration(
			10.seconds.toLong(DurationUnit.MICROSECONDS)
		)
		return Deck(player, gain, level)
	}

	private suspend fun createFirstDeck() = mutex.withLock {
		listeners.clear()
		deck = createDeck(gainProcessor, handleAudioFocus = true)
		deck.level.isLeading = true

		addPlayerListener(object : Player.Listener {
			override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
				mediaSession.setCustomLayout(makeButtons(playerInstance))
			}

			override fun onRepeatModeChanged(repeatMode: Int) {
				mediaSession.setCustomLayout(makeButtons(playerInstance))
			}
		})
		addPlayerListener(ExoDiscordIntegrationImpl(playerInstance))
	}

	/** Listens to whichever player the music is on; a listener added to a player itself stays behind there. */
	fun addPlayerListener(listener: Player.Listener) {
		listeners += listener
		playerInstance.addListener(listener)
	}

	override fun prepareDeck(index: Int): Deck {
		val current = playerInstance
		val next = createDeck(gainProcessor.copyWithCurrentGain(), handleAudioFocus = false)
		next.player.apply {
			// The equalizer is attached to the audio session, so both decks get it.
			audioSessionId = current.audioSessionId
			volume = 0f
			setMediaItems(List(current.mediaItemCount, current::getMediaItemAt), index, 0L)
			if (current.shuffleModeEnabled) {
				setShuffleOrder(ShuffleOrder.DefaultShuffleOrder(current.shuffledIndices(), System.nanoTime()))
			}
			shuffleModeEnabled = current.shuffleModeEnabled
			repeatMode = current.repeatMode
			playbackParameters = current.playbackParameters
			prepare()
		}
		return next
	}

	private fun Player.shuffledIndices(): IntArray {
		val timeline = currentTimeline
		return generateSequence(timeline.getFirstWindowIndex(true)) { index ->
			timeline.getNextWindowIndex(index, Player.REPEAT_MODE_OFF, true)
		}.takeWhile { it != C.INDEX_UNSET }.toList().toIntArray()
	}

	override fun switchTo(next: Deck) {
		val old = deck
		listeners.forEach(old.player::removeListener)
		old.level.isLeading = false
		// Two players of one app would take the audio focus from each other.
		old.player.setAudioAttributes(audioAttributes, false)

		deck = next
		gainProcessor = next.gain
		next.level.isLeading = true
		next.player.setAudioAttributes(audioAttributes, true)
		listeners.forEach(next.player::addListener)
		mediaSession.player = next.player
		listeners.filterIsInstance<DeckListener>().forEach { it.onPlayerChanged(next.player) }
	}

	private suspend fun createMediaSession(): MediaSession = mutex.withLock {
		val bitmapLoader = ExoArtworkLoader(
			context,
			dataSourceFactory = dataSource,
			imageLoader,
			sessionManager,
			storageManager
		)
		val sessionIntent = Intent(context, MainActivity::class.java).apply {
			flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or
				Intent.FLAG_ACTIVITY_CLEAR_TOP
		}

		val sessionPendingIntent = PendingIntent.getActivity(
			context,
			0,
			sessionIntent,
			PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
		)

		this.playerInstance.let {
			mediaSession = MediaSession.Builder(context, it)
				.setSessionActivity(sessionPendingIntent)
				.setBitmapLoader(bitmapLoader)
				.setCallback(MediaSessionCallback())
				.setCustomLayout(makeButtons(it))
				.build()
		}

		return mediaSession
	}

	/**
	 * initializes instances for the player and the media session, should be called ASAP on PlaybackService (onCreate)
	 */
	fun initState() = runBlocking {
		if (isInitialized) return@runBlocking

		createFirstDeck()
		createMediaSession()
		isInitialized = !isInitialized
	}

	fun destroySession() {
		if (!isInitialized) return

		mediaSession.let {
			it.player.stop()
			it.player.release()
			it.release()
		}
		isInitialized = !isInitialized
	}

	fun reloadNetworkDataSource() {
		if (!isInitialized) return

		val player = playerInstance
		val mediaItemIndex = player.currentMediaItemIndex
		val mediaItem = player.currentMediaItem ?: return
		if (mediaItemIndex == C.INDEX_UNSET) return

		val position = player.currentPosition.coerceAtLeast(0L)
		val playWhenReady = player.playWhenReady
		player.replaceMediaItem(mediaItemIndex, mediaItem)
		player.seekTo(mediaItemIndex, position)
		player.playWhenReady = playWhenReady
	}

	companion object {
		const val COMMAND_SHUFFLE = "COMMAND_SHUFFLE"
		const val COMMAND_REPEAT = "COMMAND_REPEAT"
		const val COMMAND_SET_SHUFFLE_ORDER = "COMMAND_SET_SHUFFLE_ORDER"
		const val KEY_SHUFFLE_ORDER = "KEY_SHUFFLE_ORDER"

		fun newSessionToken(context: Context): SessionToken {
			return SessionToken(context, ComponentName(context, ExoPlaybackService::class.java))
		}
	}
}
