/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.manager.session

import android.content.Context
import androidx.annotation.StringRes
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.await
import androidx.work.workDataOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import paige.navic.R
import paige.navic.database.dao.AlbumDao
import paige.navic.database.queue.ActionType
import paige.navic.database.queue.QueueDao
import paige.navic.database.queue.QueuedAction
import paige.navic.domain.manager.runtime.PreferenceManager
import paige.navic.domain.manager.session.connectivity.ConnectivityState
import paige.navic.domain.manager.session.connectivity.ReachabilityFlow
import paige.navic.util.Logger
import paige.navic.work.LibrarySyncWorker
import paige.navic.work.SyncActionWorker
import paige.navic.work.WorkKeys
import paige.navic.work.WorkNames
import java.util.concurrent.TimeUnit
import kotlin.time.Clock
import kotlin.time.Instant

data class SyncState(
	val isSyncing: Boolean = false,
	val progress: Float = 0f,
	@StringRes val message: Int = R.string.info_status_idle
)

class SyncManager(
	context: Context,
	private val queueDao: QueueDao,
	private val albumDao: AlbumDao,
	private val sessionManager: SessionManager,
	private val preferenceManager: PreferenceManager,
	reachability: ReachabilityFlow
) {
	private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
	private val workManager = WorkManager.getInstance(context)

	init {
		scope.launch {
			sessionManager.sessionState
				.filterIsInstance<SessionState.Authenticated>()
				.collect {
					startPeriodicSync()
					// always: it also moves rows from the queue table of older versions
					scheduleActionWorker()
				}
		}
		scope.launch {
			reachability.state
				.filter { it !is ConnectivityState.Checking }
				.map { it is ConnectivityState.Online }
				.distinctUntilChanged()
				.collect { online -> if (online) sendWaitingActions() }
		}
	}

	/** Sends waiting changes now that the server answers, instead of after the worker's backoff. */
	private suspend fun sendWaitingActions() {
		val account = sessionManager.accountId ?: return
		if (queueDao.pendingCount(account).first() == 0) return
		// a running worker is left alone: stopping it mid-request could send a scrobble twice
		val running = workManager.getWorkInfosForUniqueWorkFlow(WorkNames.SYNC_ACTIONS).first()
			.any { it.state == WorkInfo.State.RUNNING }
		if (!running) scheduleActionWorker(ExistingWorkPolicy.REPLACE)
	}

	val syncState: StateFlow<SyncState> = combine(
		workManager.getWorkInfosForUniqueWorkFlow(WorkNames.LIBRARY_SYNC_MANUAL),
		workManager.getWorkInfosForUniqueWorkFlow(WorkNames.LIBRARY_SYNC_PERIODIC)
	) { manual, periodic ->
		val running = (manual + periodic)
			.firstOrNull { it.state == WorkInfo.State.RUNNING }

		if (running == null) {
			SyncState()
		} else {
			SyncState(
				isSyncing = true,
				progress = running.progress.getFloat(WorkKeys.PROGRESS, 0f),
				message = running.progress.getInt(
					WorkKeys.MESSAGE,
					R.string.info_status_idle
				)
			)
		}
	}.stateIn(
		scope = scope,
		started = SharingStarted.WhileSubscribed(5000),
		initialValue = SyncState()
	)

	fun startPeriodicSync(syncImmediately: Boolean = true) {
		if (sessionManager.sessionState.value !is SessionState.Authenticated) return

		schedulePeriodicWork()

		if (!syncImmediately) return

		scope.launch {
			if (albumDao.getAlbumCount() == 0 || preferenceManager.lastFullSyncTime <= 0L) {
				Logger.i("SyncManager", "Syncing now because we haven't synced before")
				enqueueManualSync(
					force = false,
					policy = ExistingWorkPolicy.KEEP
				)
			}
		}
	}

	private fun schedulePeriodicWork() {
		Logger.i("SyncManager", "Scheduling periodic sync.")

		val request =
			// Hourly and never on a low battery: library changes rarely, and pull-to-refresh syncs at once.
			PeriodicWorkRequestBuilder<LibrarySyncWorker>(1, TimeUnit.HOURS)
				.setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).setRequiresBatteryNotLow(true).build())
				.setInputData(
					workDataOf(
						WorkKeys.FORCE to false,
						WorkKeys.PERIODIC to true
					)
				)
				.setBackoffCriteria(
					BackoffPolicy.EXPONENTIAL,
					30,
					TimeUnit.SECONDS
				)
				.addTag(WorkNames.SYNC_TAG)
				.build()

		workManager.enqueueUniquePeriodicWork(
			WorkNames.LIBRARY_SYNC_PERIODIC,
			// UPDATE so installs that already scheduled the old 15-minute sync pick up the new interval.
			ExistingPeriodicWorkPolicy.UPDATE,
			request
		)
	}

	fun triggerManualSync() {
		if (sessionManager.sessionState.value !is SessionState.Authenticated) return

		schedulePeriodicWork()
		preferenceManager.lastFullSyncTime = 0
		enqueueManualSync(force = true)
	}

	private fun enqueueManualSync(
		force: Boolean,
		policy: ExistingWorkPolicy = ExistingWorkPolicy.REPLACE
	) {
		val request = OneTimeWorkRequestBuilder<LibrarySyncWorker>()
			.setConstraints(networkConstraints())
			.setInputData(workDataOf(WorkKeys.FORCE to force))
			.setBackoffCriteria(
				BackoffPolicy.EXPONENTIAL,
				30,
				TimeUnit.SECONDS
			)
			.addTag(WorkNames.SYNC_TAG)
			.build()

		workManager.enqueueUniqueWork(
			WorkNames.LIBRARY_SYNC_MANUAL,
			policy,
			request
		)
	}

	fun stopPeriodicSync() {
		workManager.cancelUniqueWork(WorkNames.LIBRARY_SYNC_PERIODIC)
		workManager.cancelUniqueWork(WorkNames.LIBRARY_SYNC_MANUAL)
		workManager.cancelUniqueWork(WorkNames.SYNC_ACTIONS)
	}

	suspend fun stopPeriodicSyncAndWait() {
		workManager.cancelUniqueWork(WorkNames.LIBRARY_SYNC_PERIODIC).await()
		workManager.cancelUniqueWork(WorkNames.LIBRARY_SYNC_MANUAL).await()
		workManager.cancelUniqueWork(WorkNames.SYNC_ACTIONS).await()
	}

	/**
	 * Queues a change for the server. Call it before the local write, so a library pull
	 * that runs meanwhile lays the change over its rows. A later change to the same item
	 * replaces this one, so quick star/unstar taps end on the server as shown.
	 */
	suspend fun enqueueAction(
		actionType: ActionType,
		itemId: String,
		value: Int? = null,
		time: Instant = Clock.System.now()
	) {
		val account = sessionManager.accountId ?: return
		queueDao.enqueue(QueuedAction(account = account, type = actionType, itemId = itemId, value = value, time = time))
		scheduleActionWorker()
	}

	private fun scheduleActionWorker(policy: ExistingWorkPolicy = ExistingWorkPolicy.APPEND_OR_REPLACE) {
		val request = OneTimeWorkRequestBuilder<SyncActionWorker>()
			.setConstraints(networkConstraints())
			.setBackoffCriteria(
				BackoffPolicy.EXPONENTIAL,
				30,
				TimeUnit.SECONDS
			)
			.addTag(WorkNames.SYNC_ACTION_TAG)
			.build()

		workManager.enqueueUniqueWork(
			WorkNames.SYNC_ACTIONS,
			policy,
			request
		)
	}

	private fun networkConstraints() = Constraints.Builder()
		.setRequiredNetworkType(NetworkType.CONNECTED)
		.build()
}
