/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.database.queue

import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.PrimaryKey
import kotlin.time.Instant

enum class ActionType {
	STAR, UNSTAR, RATE, SCROBBLE, DELETE_PLAYLIST;

	/** Actions on one item in the same slot replace each other: only the last one counts. */
	val slot: String?
		get() = when (this) {
			STAR, UNSTAR -> "star"
			RATE -> "rating"
			DELETE_PLAYLIST -> "delete"
			SCROBBLE -> null
		}
}

/**
 * A change made in the app that the server has not confirmed yet. A sent action that has a slot
 * stays as acknowledged ([ackedAt]) until a library pull that started later has been stored,
 * so an older server read cannot undo it.
 */
@Entity(
	indices = [
		Index(value = ["account", "itemId", "slot"], unique = true),
		Index(value = ["legacyId"], unique = true)
	]
)
data class QueuedAction(
	@PrimaryKey(autoGenerate = true) val id: Long = 0,
	val account: String,
	val type: ActionType,
	val itemId: String,
	/** The rating, for [ActionType.RATE]. */
	val value: Int? = null,
	val time: Instant,
	val slot: String? = type.slot,
	/** Failed sends while the server was reachable. */
	val attempts: Int = 0,
	val ackedAt: Instant? = null,
	/** The id in the old queue table it was imported from. */
	val legacyId: Int? = null
)
