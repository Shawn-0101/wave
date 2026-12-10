/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.work

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.SystemClock
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import paige.navic.R
import paige.navic.domain.manager.runtime.NotificationIds
import paige.navic.domain.manager.runtime.NotificationManager
import paige.navic.domain.sync.SyncCoordinator
import paige.navic.util.Logger

private const val PROGRESS_INTERVAL_MS = 500L

class LibrarySyncWorker(
	context: Context,
	params: WorkerParameters,
	private val syncCoordinator: SyncCoordinator,
	private val notificationManager: NotificationManager
) : CoroutineWorker(context, params) {
	override suspend fun doWork(): Result {
		if (!syncCoordinator.isLoggedIn) return Result.success()

		val force = inputData.getBoolean(WorkKeys.FORCE, false)
		val isPeriodic = inputData.getBoolean(WorkKeys.PERIODIC, false)
		val showForeground = syncCoordinator.isFullSyncDue(force)

		// Android 12+ refuses foreground starts from the background (periodic runs);
		// then sync without the notification instead of failing the whole run
		var canShowForeground = showForeground
		suspend fun showProgress(progress: Float, message: Int) {
			if (!canShowForeground) return
			try {
				setForeground(createForegroundInfo(progress, message))
			} catch (e: CancellationException) {
				throw e
			} catch (e: Exception) {
				Logger.w("LibrarySyncWorker", "can't run in the foreground, syncing in the background", e)
				canShowForeground = false
			}
		}

		showProgress(0f, R.string.info_syncing)

		return try {
			// the sync reports once per album from many coroutines; pass on at most a few per second
			val progressLock = Mutex()
			var lastMessage = 0
			var lastUpdate = 0L
			val result = syncCoordinator.run(force) { progress, message ->
				progressLock.withLock {
					val now = SystemClock.elapsedRealtime()
					if (message == lastMessage && progress < 1f && now - lastUpdate < PROGRESS_INTERVAL_MS) {
						return@withLock
					}
					lastMessage = message
					lastUpdate = now
					setProgress(
						workDataOf(
							WorkKeys.PROGRESS to progress,
							WorkKeys.MESSAGE to message
						)
					)
					showProgress(progress, message)
				}
			}

			if (result.isSuccess) {
				Result.success()
			} else {
				Logger.e("LibrarySyncWorker", "library sync failed", result.exceptionOrNull())
				retryOrFinish(isPeriodic)
			}
		} catch (e: CancellationException) {
			throw e
		} catch (e: Exception) {
			Logger.e("LibrarySyncWorker", "library sync failed", e)
			retryOrFinish(isPeriodic)
		}
	}

	private fun retryOrFinish(isPeriodic: Boolean): Result {
		return when {
			runAttemptCount < 3 -> Result.retry()
			isPeriodic -> Result.success()
			else -> Result.failure()
		}
	}

	override suspend fun getForegroundInfo(): ForegroundInfo {
		return createForegroundInfo(0f, R.string.info_syncing)
	}

	private fun createForegroundInfo(progress: Float, message: Int): ForegroundInfo {
		val title = applicationContext.getString(R.string.title_sync_control)
		val notification = notificationManager.createProgressNotification(
			id = NotificationIds.SYNC_LIBRARY,
			title = "$title (${(progress * 100).toInt()}%)",
			message = applicationContext.getString(message),
			progress = progress,
			indeterminate = progress <= 0f
		)

		return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
			ForegroundInfo(
				NotificationIds.SYNC_LIBRARY,
				notification,
				ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
			)
		} else {
			ForegroundInfo(NotificationIds.SYNC_LIBRARY, notification)
		}
	}
}
