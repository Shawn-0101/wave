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

	// this is dumb but it works so whatever
	STAR_0, STAR_1, STAR_2, STAR_3, STAR_4, STAR_5
}

private val starTypes = listOf(SyncActionType.STAR, SyncActionType.UNSTAR)
private val ratingTypes = SyncActionType.entries.filter { it.name.startsWith("STAR_") }

/** Older pending actions on the same item that a new [type] makes pointless (only the last one counts). */
fun SyncActionType.supersededTypes(): List<SyncActionType> = when (this) {
	in starTypes -> starTypes
	in ratingTypes -> ratingTypes
	SyncActionType.DELETE_PLAYLIST -> listOf(SyncActionType.DELETE_PLAYLIST)
	else -> emptyList()
}

@Entity
data class SyncActionEntity(
	@PrimaryKey(autoGenerate = true) val id: Int = 0,
	val actionType: SyncActionType,
	val itemId: String,
	@ColumnInfo(defaultValue = "CURRENT_TIMESTAMP")
	val time: Instant = Clock.System.now(),
	/** When the server first answered this action with a generic error; null while none has. */
	val firstFailedAt: Instant? = null
)
