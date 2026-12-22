/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.database.entity

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.PrimaryKey
import kotlin.time.Clock
import kotlin.time.Instant

enum class SyncActionType {
	STAR, UNSTAR, DELETE_PLAYLIST, SCROBBLE,

	// a rating of 0 to 5; the old table has no value column
	STAR_0, STAR_1, STAR_2, STAR_3, STAR_4, STAR_5
}

/** A row of the queue table of older versions; see SyncActionDao. */
@Entity
data class SyncActionEntity(
	@PrimaryKey(autoGenerate = true) val id: Int = 0,
	val actionType: SyncActionType,
	val itemId: String,
	@ColumnInfo(defaultValue = "CURRENT_TIMESTAMP")
	val time: Instant = Clock.System.now(),
	/** Written only by schema version 28; not read. */
	val firstFailedAt: Instant? = null
)
