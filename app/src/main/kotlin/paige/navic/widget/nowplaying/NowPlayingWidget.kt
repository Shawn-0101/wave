/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.widget.nowplaying

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.view.KeyEvent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.datastore.preferences.core.Preferences
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.action.ActionCallback
import androidx.media3.session.MediaController
import com.google.common.util.concurrent.MoreExecutors
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import paige.navic.playback.exoplayer.ExoStateHolder
import androidx.glance.GlanceTheme
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.provideContent
import androidx.glance.currentState
import androidx.glance.state.PreferencesGlanceStateDefinition
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import paige.navic.MainActivity

/**
 * Base widgets class which widgets will inherit from. Used with `NowPlayingReceiver`
 */
abstract class NowPlayingWidget : GlanceAppWidget() {
	override val stateDefinition = PreferencesGlanceStateDefinition

	override suspend fun provideGlance(context: Context, id: GlanceId) {
		provideContent {
			val prefs = currentState<Preferences>()

			val isPlaying = prefs[NowPlayingKeys.isPlaying] ?: false
			val title = prefs[NowPlayingKeys.titleKey]?.takeIf { it.isNotBlank() } ?: "Not Playing"
			val artist = prefs[NowPlayingKeys.artistKey]?.takeIf { it.isNotBlank() } ?: "No Artist"
			val artUrl = prefs[NowPlayingKeys.artUrlKey]

			val bitmap by produceState<Bitmap?>(initialValue = null, artUrl) {
				value = fetchBitmap(context, artUrl)
			}

			GlanceTheme {
				Content(
					context = context,
					isPlaying = isPlaying,
					title = title,
					artist = artist,
					bitmap = bitmap
				)
			}
		}
	}

	@Composable
	abstract fun Content(
		context: Context,
		isPlaying: Boolean,
		title: String,
		artist: String,
		bitmap: Bitmap?
	)

	/**
	 * Used to send play/pause events (and to resume playback while the app is closed).
	 *
	 * e.g. `.clickable(actionSendBroadcast(createMediaIntent(context, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)))`
	 */
	protected fun createMediaIntent(context: Context, keyCode: Int) =
		Intent(Intent.ACTION_MEDIA_BUTTON).apply {
			putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
			component = ComponentName(context, "androidx.media3.session.MediaButtonReceiver")
		}

	protected fun launchIntent(context: Context) = Intent(context, MainActivity::class.java).apply {
		action = Intent.ACTION_MAIN
		addCategory(Intent.CATEGORY_LAUNCHER)
		addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
	}

	private suspend fun fetchBitmap(context: Context, url: String?): Bitmap? {
		if (url == null) return null
		val request = ImageRequest.Builder(context)
			.data(url)
			.size(700)
			.allowHardware(false)
			.build()
		return (context.imageLoader.execute(request) as? SuccessResult)?.image?.toBitmap()
	}
}

/**
 * Skips through the media session itself: Media3's MediaButtonReceiver drops every key except play on
 * Android 8+, so a NEXT or PREVIOUS media button from a widget never reached the player.
 */
class SkipAction : ActionCallback {
	override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
		// A MediaController lives on the main thread.
		withContext(Dispatchers.Main) {
			// The callback's context is a broadcast receiver's, which may not bind to the service.
			val app = context.applicationContext
			val future = MediaController.Builder(app, ExoStateHolder.newSessionToken(app)).buildAsync()
			val controller = suspendCancellableCoroutine { continuation ->
				future.addListener({ continuation.resumeWith(runCatching { future.get() }) }, MoreExecutors.directExecutor())
				// cancelled before the connection finished: release the controller once it is built
				continuation.invokeOnCancellation { MediaController.releaseFuture(future) }
			}
			try {
				if (parameters[forward] == true) controller.seekToNext() else controller.seekToPrevious()
			} finally {
				controller.release()
			}
		}
	}

	companion object {
		val forward = ActionParameters.Key<Boolean>("forward")
	}
}
