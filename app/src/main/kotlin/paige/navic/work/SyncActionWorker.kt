/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import paige.navic.domain.sync.SyncActionProcessor
import paige.navic.domain.sync.SyncCoordinator
import paige.navic.util.Logger

class SyncActionWorker(
	context: Context,
	params: WorkerParameters,
	private val syncCoordinator: SyncCoordinator
) : CoroutineWorker(context, params) {
	override suspend fun doWork(): Result {
		return try {
			when (syncCoordinator.processActions()) {
				SyncActionProcessor.Outcome.DONE -> Result.success()
				SyncActionProcessor.Outcome.OFFLINE -> retryOrStop()
			}
		} catch (e: CancellationException) {
			throw e
		} catch (e: Exception) {
			Logger.e("SyncActionWorker", "sync actions failed", e)
			retryOrStop()
		}
	}

	// never failure: that would also fail the work appended behind this one
	private fun retryOrStop() = if (runAttemptCount < 5) Result.retry() else Result.success()
}
