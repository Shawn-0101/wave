/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.database.dao

import androidx.room3.Dao
import androidx.room3.Query
import paige.navic.database.entity.SyncActionEntity

/** The queue table of older versions, read once to move its rows to the queue database. */
@Dao
interface SyncActionDao {
	@Query("SELECT * FROM SyncActionEntity ORDER BY id ASC")
	suspend fun getPendingActions(): List<SyncActionEntity>

	@Query("DELETE FROM SyncActionEntity")
	suspend fun clearAllActions()
}
