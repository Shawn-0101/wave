/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.nowPlaying.component

import android.os.Build
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalView
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.seconds

private const val DIM_BRIGHTNESS = .05f

/**
 * Standby for the landscape player: keeps the screen on, hides the system bars, and dims after
 * a while without touches. [touches] changes on every touch, which restores full brightness.
 * The player sheet has its own window above the activity, so everything targets that window.
 */
@Composable
fun StandbyEffects(touches: Int) {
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

	LaunchedEffect(touches) {
		view.setWindowBrightness(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE)
		delay(30.seconds)
		view.setWindowBrightness(DIM_BRIGHTNESS)
	}
}

private fun View.setWindowBrightness(value: Float) {
	val root = rootView
	val params = root.layoutParams as? WindowManager.LayoutParams ?: return
	if (params.screenBrightness == value || !root.isAttachedToWindow) return
	params.screenBrightness = value
	context.getSystemService(WindowManager::class.java).updateViewLayout(root, params)
}
