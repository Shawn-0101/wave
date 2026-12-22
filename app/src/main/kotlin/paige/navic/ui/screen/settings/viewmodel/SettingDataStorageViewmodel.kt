/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.settings.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import paige.navic.database.queue.QueueDao
import paige.navic.domain.manager.session.DownloadManager
import paige.navic.domain.manager.session.SessionManager
import paige.navic.domain.manager.session.SyncManager
import paige.navic.domain.manager.session.connectivity.ReachabilityFlow
import paige.navic.domain.repository.DbRepository
import paige.navic.domain.sync.SyncCoordinator

class SettingsDataStorageViewModel(
	private val syncManager: SyncManager,
	private val syncCoordinator: SyncCoordinator,
	private val dbRepository: DbRepository,
	private val queueDao: QueueDao,
	private val sessionManager: SessionManager,
	private val downloadManager: DownloadManager,
	reachability: ReachabilityFlow
) : ViewModel() {

	val syncState = syncManager.syncState
		.stateIn(
			scope = viewModelScope,
			started = SharingStarted.WhileSubscribed(5000),
			initialValue = syncManager.syncState.value
		)

	val pendingActionCount: StateFlow<Int> = (sessionManager.accountId?.let(queueDao::pendingCount) ?: flowOf(0))
		.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

	val downloadCount = downloadManager.downloadCount.stateIn(
		viewModelScope, SharingStarted.WhileSubscribed(5000), 0
	)
	val downloadSize = downloadManager.downloadSize.stateIn(
		viewModelScope, SharingStarted.WhileSubscribed(5000), 0L
	)

	val isDownloadingLibrary = downloadManager.isDownloadingLibrary
	val libraryDownloadProgress = downloadManager.libraryDownloadProgress
	val isReachable = reachability.isReachable

	fun triggerManualSync() {
		syncManager.triggerManualSync()
	}

	fun rebuildDatabase() {
		viewModelScope.launch(Dispatchers.IO) {
			syncManager.stopPeriodicSyncAndWait()
			syncCoordinator.awaitIdle()
			dbRepository.removeEverything()
			syncManager.triggerManualSync()
		}
	}

	fun removeAllActions() {
		viewModelScope.launch(Dispatchers.IO) {
			sessionManager.accountId?.let { queueDao.clearPending(it) }
		}
	}

	fun clearAllDownloads() {
		downloadManager.clearAllDownloads()
	}

	fun cancelLibraryDownload() {
		downloadManager.cancelAllActiveDownloads()
	}
}
