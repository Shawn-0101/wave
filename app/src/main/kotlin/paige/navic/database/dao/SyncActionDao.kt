/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.database.dao

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.Query
import androidx.room3.Transaction
import paige.navic.database.entity.SyncActionEntity
import paige.navic.database.entity.SyncActionType
import kotlin.time.Instant

@Dao
interface SyncActionDao {
	@Insert
	suspend fun enqueue(action: SyncActionEntity)

	@Transaction
	@Query("SELECT * FROM SyncActionEntity ORDER BY id ASC")
	suspend fun getPendingActions(): List<SyncActionEntity>

	@Query("DELETE FROM SyncActionEntity WHERE id = :id")
	suspend fun removeAction(id: Int)

	@Query("UPDATE SyncActionEntity SET firstFailedAt = :at WHERE id = :id AND firstFailedAt IS NULL")
	suspend fun markFailing(id: Int, at: Instant)

	@Query("DELETE FROM SyncActionEntity")
	suspend fun clearAllActions()

	@Query("DELETE FROM SyncActionEntity WHERE itemId = :itemId AND actionType IN (:types)")
	suspend fun removeActions(itemId: String, types: List<SyncActionType>)

	/** Queues [action] after dropping older pending actions it makes pointless. */
	@Transaction
	suspend fun enqueueReplacing(action: SyncActionEntity, superseded: List<SyncActionType>) {
		if (superseded.isNotEmpty()) removeActions(action.itemId, superseded)
		enqueue(action)
	}
}
