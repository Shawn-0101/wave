/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.nowPlaying.component

import android.os.Build
import android.os.SystemClock
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalView
import kotlinx.coroutines.delay

private const val DIM_BRIGHTNESS = .05f

private const val DIM_AFTER_MS = 30_000L
private const val CHECK_EVERY_MS = 250L

/** Whether the standby screen should be dimmed now. */
internal fun shouldDim(nowMs: Long, lastTouchMs: Long, dimAllowed: Boolean): Boolean =
	dimAllowed && nowMs - lastTouchMs >= DIM_AFTER_MS

/**
 * Standby for the landscape player: keeps the screen on, hides the system bars, and dims after
 * a while without touches. [lastTouch] holds the uptime of the latest touch; one loop checks it,
 * so touches don't recompose anything. The player sheet has its own window, so everything targets it.
 */
@Composable
fun StandbyEffects(lastTouch: LongArray, dimAllowed: Boolean) {
	val view = LocalView.current

	DisposableEffect(view) {
		view.keepScreenOn = true
		// shortcut: system bars stay visible below Android 11; fine for this personal build.
		val controller = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) view.windowInsetsController else null
		controller?.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
		controller?.hide(WindowInsets.Type.systemBars())
		onDispose {
			view.keepScreenOn = false
			controller?.show(WindowInsets.Type.systemBars())
			view.setWindowBrightness(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE)
		}
	}

	LaunchedEffect(dimAllowed) {
		while (true) {
			val now = SystemClock.uptimeMillis()
			// Time spent in another sheet counts as activity, so returning doesn't dim at once.
			if (!dimAllowed) lastTouch[0] = now
			view.setWindowBrightness(
				if (shouldDim(now, lastTouch[0], dimAllowed)) DIM_BRIGHTNESS
				else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
			)
			delay(CHECK_EVERY_MS)
		}
	}
}

private fun View.setWindowBrightness(value: Float) {
	val root = rootView
	val params = root.layoutParams as? WindowManager.LayoutParams ?: return
	if (params.screenBrightness == value || !root.isAttachedToWindow) return
	params.screenBrightness = value
	context.getSystemService(WindowManager::class.java).updateViewLayout(root, params)
}
