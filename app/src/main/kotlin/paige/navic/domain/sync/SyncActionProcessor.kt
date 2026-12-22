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
import paige.navic.database.entity.SyncActionEntity
import paige.navic.database.entity.SyncActionType
import paige.navic.database.queue.ActionType
import paige.navic.database.queue.QueueDao
import paige.navic.database.queue.QueuedAction
import paige.navic.domain.manager.session.SessionManager
import paige.navic.domain.manager.ui.SnackBarManager
import paige.navic.util.Logger
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

/** The server refused this one action (gone, not allowed, bad request): sending it again cannot help. */
internal fun isRejectedForGood(e: Throwable): Boolean =
	e is SubsonicException && e.code in setOf(
		SubsonicErrorCode.REQUIRED_PARAMETER_MISSING,
		SubsonicErrorCode.UNAUTHORIZED,
		SubsonicErrorCode.DATA_NOT_FOUND
	)

/**
 * A change that keeps failing while the server answers is given up only when it is both often
 * tried and old, so a server that cannot write for a while (full disk, locked database) loses nothing.
 */
internal fun isGivenUp(attempts: Int, queuedAt: Instant, now: Instant): Boolean =
	attempts >= 10 && now - queuedAt >= 7.days

/** The old queue table's rows in the new queue's form. */
internal fun SyncActionEntity.toQueued(account: String): QueuedAction {
	val rating = actionType.name.removePrefix("STAR_").toIntOrNull()
	val type = when {
		rating != null -> ActionType.RATE
		actionType == SyncActionType.STAR -> ActionType.STAR
		actionType == SyncActionType.UNSTAR -> ActionType.UNSTAR
		actionType == SyncActionType.SCROBBLE -> ActionType.SCROBBLE
		else -> ActionType.DELETE_PLAYLIST
	}
	return QueuedAction(account = account, type = type, itemId = itemId, value = rating, time = time, legacyId = id)
}

class SyncActionProcessor(
	private val queueDao: QueueDao,
	private val legacyDao: SyncActionDao,
	private val sessionManager: SessionManager,
	private val snackBarManager: SnackBarManager
) {
	enum class Outcome { DONE, OFFLINE }

	/**
	 * Sends the queue in order. Offline (the server does not answer a ping), nothing changes.
	 * Otherwise every action is sent once: a failed one counts an attempt, waits for the next
	 * drain (a new change, or the hourly sync), and the rest still go.
	 */
	suspend fun drain(): Outcome {
		val account = sessionManager.accountId ?: return Outcome.DONE
		importLegacy(account)
		if (queueDao.nextPending(account, 0) == null) return Outcome.DONE
		if (!serverReachable()) return Outcome.OFFLINE

		var after = 0L
		while (true) {
			val action = queueDao.nextPending(account, after) ?: return Outcome.DONE
			after = action.id
			try {
				send(action)
			} catch (e: CancellationException) {
				throw e
			} catch (e: Exception) {
				when {
					isRejectedForGood(e) -> reject(action, e)
					!serverReachable() -> {
						Logger.w(TAG, "Server stopped answering; ${action.type} for ${action.itemId} kept", e)
						return Outcome.OFFLINE
					}
					isGivenUp(action.attempts + 1, action.time, Clock.System.now()) -> reject(action, e)
					else -> {
						queueDao.countAttempt(action.id)
						Logger.w(TAG, "${action.type} for ${action.itemId} failed, kept for a later run", e)
					}
				}
				continue
			}
			if (action.slot == null) queueDao.remove(action.id) else queueDao.ack(action.id, Clock.System.now())
			Logger.i(TAG, "Sent ${action.type} for ${action.itemId}")
		}
	}

	/** Drops acknowledged changes once a library pull that started after them is stored. */
	suspend fun forgetAcked(pullStart: Instant) {
		sessionManager.accountId?.let { queueDao.forgetAcked(it, pullStart) }
	}

	private suspend fun send(action: QueuedAction) {
		val api = sessionManager.api
		when (action.type) {
			ActionType.STAR -> api.star(action.itemId)
			ActionType.UNSTAR -> api.unstar(action.itemId)
			ActionType.RATE -> api.setRating(action.itemId, action.value ?: 0)
			ActionType.SCROBBLE -> api.scrobble(action.itemId, submission = true, time = action.time)
			ActionType.DELETE_PLAYLIST -> api.deletePlaylist(action.itemId)
		}
	}

	private suspend fun reject(action: QueuedAction, e: Exception) {
		queueDao.remove(action.id)
		Logger.e(TAG, "Server rejected ${action.type} for ${action.itemId}, dropped", e)
		snackBarManager.notify(R.string.notice_sync_action_rejected)
	}

	private suspend fun serverReachable(): Boolean = try {
		sessionManager.api.ping()
		true
	} catch (e: CancellationException) {
		throw e
	} catch (_: Exception) {
		false
	}

	/** Moves rows from the queue table of older versions; safe to repeat after a crash. */
	private suspend fun importLegacy(account: String) {
		val legacy = legacyDao.getPendingActions()
		if (legacy.isEmpty()) return
		queueDao.importAll(legacy.map { it.toQueued(account) })
		legacyDao.clearAllActions()
	}

	private companion object {
		const val TAG = "SyncActionProcessor"
	}
}
