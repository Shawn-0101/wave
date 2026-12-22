/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.util

import android.util.Log

// logcat cuts a longer entry
private const val MAX_ENTRY_LENGTH = 4000

/** Writes to logcat without login data; the user can copy these logs from the app. */
object Logger {
	fun e(tag: String, msg: String, tr: Throwable? = null) = write(Log.ERROR, tag, msg, tr)

	fun i(tag: String, msg: String, tr: Throwable? = null) = write(Log.INFO, tag, msg, tr)

	fun w(tag: String, msg: String, tr: Throwable? = null) = write(Log.WARN, tag, msg, tr)

	private fun write(priority: Int, tag: String, msg: String, tr: Throwable?) {
		listOfNotNull(msg, tr?.stackTraceToString())
			.joinToString("\n")
			.withoutCredentials()
			.chunked(MAX_ENTRY_LENGTH)
			.forEach { Log.println(priority, tag, it) }
	}
}
