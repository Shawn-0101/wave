/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.sync

import dev.zt64.subsonic.api.model.SubsonicErrorCode
import dev.zt64.subsonic.api.model.SubsonicException
import kotlinx.coroutines.CancellationException
import paige.navic.R
import paige.navic.database.dao.SyncActionDao
import paige.navic.database.entity.SyncActionType
import paige.navic.domain.manager.session.SessionManager
import paige.navic.domain.manager.ui.SnackBarManager
import paige.navic.util.Logger
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

/**
 * True when the server rejected this one action for good (gone, not allowed, bad request),
 * so retrying can never succeed. Auth/version/licence errors affect every action, so those
 * keep the queue and are retried once the account is fixed. GENERIC (code 0) can also be a
 * passing failure, so [isSkippableSyncError] is checked first.
 */
/**
 * A generic server error on one action: keep it queued for the next run and send the rest now.
 * An action still failing [GENERIC_ERROR_GIVE_UP] after its first failure is dropped like a rejected one.
 */
internal fun isSkippableSyncError(e: Throwable, failingSince: Instant, now: Instant): Boolean =
	e is SubsonicException && e.code == SubsonicErrorCode.GENERIC && now - failingSince < GENERIC_ERROR_GIVE_UP

internal val GENERIC_ERROR_GIVE_UP = 7.days

internal fun isPermanentSyncError(e: Throwable): Boolean =
	e is SubsonicException && e.code in setOf(
		SubsonicErrorCode.GENERIC,
		SubsonicErrorCode.REQUIRED_PARAMETER_MISSING,
		SubsonicErrorCode.UNAUTHORIZED,
		SubsonicErrorCode.DATA_NOT_FOUND
	)

class SyncActionProcessor(
	private val syncDao: SyncActionDao,
	private val sessionManager: SessionManager,
	private val snackBarManager: SnackBarManager
) {
	suspend fun processPending(): Result<Unit> {
		val skipped = mutableSetOf<Int>()
		try {
			while (true) {
				val actions = syncDao.getPendingActions().filter { it.id !in skipped }
				if (actions.isEmpty()) return Result.success(Unit)

				for ((id, actionType, itemId, time, firstFailedAt) in actions) {
					try {
						when (actionType) {
							SyncActionType.STAR -> sessionManager.api.star(itemId)
							SyncActionType.UNSTAR -> sessionManager.api.unstar(itemId)
							SyncActionType.DELETE_PLAYLIST ->
								sessionManager.api.deletePlaylist(itemId)

							SyncActionType.SCROBBLE -> sessionManager.api.scrobble(
								itemId,
								submission = true,
								time = time
							)

							SyncActionType.STAR_0 -> sessionManager.api.setRating(itemId, 0)
							SyncActionType.STAR_1 -> sessionManager.api.setRating(itemId, 1)
							SyncActionType.STAR_2 -> sessionManager.api.setRating(itemId, 2)
							SyncActionType.STAR_3 -> sessionManager.api.setRating(itemId, 3)
							SyncActionType.STAR_4 -> sessionManager.api.setRating(itemId, 4)
							SyncActionType.STAR_5 -> sessionManager.api.setRating(itemId, 5)
						}
					} catch (e: CancellationException) {
						throw e
					} catch (e: Exception) {
						val now = Clock.System.now()
						if (firstFailedAt == null && isSkippableSyncError(e, now, now)) syncDao.markFailing(id, now)
						if (isSkippableSyncError(e, firstFailedAt ?: now, now)) {
							skipped += id
							Logger.w("SyncActionProcessor", "Server error on $actionType for $itemId, kept for the next sync", e)
							continue
						}
						if (!isPermanentSyncError(e)) throw e
						// drop it so it can't block every later action in the queue
						syncDao.removeAction(id)
						Logger.e("SyncActionProcessor", "Server rejected $actionType for $itemId, dropped", e)
						snackBarManager.notify(R.string.notice_sync_action_rejected)
						continue
					}

					syncDao.removeAction(id)
					Logger.i(
						"SyncActionProcessor",
						"Successfully synced $actionType for $itemId"
					)
				}
			}
		} catch (e: CancellationException) {
			throw e
		} catch (e: Exception) {
			Logger.e("SyncActionProcessor", "Network failed. Action left in queue.", e)
			return Result.failure(e)
		}
	}
}
