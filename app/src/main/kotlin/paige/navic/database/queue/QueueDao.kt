/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.database.queue

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import kotlinx.coroutines.flow.Flow
import kotlin.time.Instant

@Dao
interface QueueDao {
	/** Replaces the item's earlier action in the same slot; the new row goes to the end of the queue. */
	@Insert(onConflict = OnConflictStrategy.REPLACE)
	suspend fun enqueue(action: QueuedAction)

	@Insert(onConflict = OnConflictStrategy.IGNORE)
	suspend fun importAll(actions: List<QueuedAction>)

	@Query("SELECT * FROM QueuedAction WHERE account = :account AND ackedAt IS NULL AND id > :after ORDER BY id LIMIT 1")
	suspend fun nextPending(account: String, after: Long): QueuedAction?

	/** The changes that server data read from [readStart] on may not include yet. */
	@Query("SELECT * FROM QueuedAction WHERE account = :account AND slot IS NOT NULL AND (ackedAt IS NULL OR ackedAt >= :readStart) ORDER BY id")
	suspend fun overlay(account: String, readStart: Instant): List<QueuedAction>

	@Query("SELECT COUNT(*) FROM QueuedAction WHERE account = :account AND ackedAt IS NULL")
	fun pendingCount(account: String): Flow<Int>

	@Query("UPDATE QueuedAction SET ackedAt = :at WHERE id = :id")
	suspend fun ack(id: Long, at: Instant)

	@Query("UPDATE QueuedAction SET attempts = attempts + 1 WHERE id = :id")
	suspend fun countAttempt(id: Long)

	@Query("DELETE FROM QueuedAction WHERE id = :id")
	suspend fun remove(id: Long)

	@Query("DELETE FROM QueuedAction WHERE account = :account AND ackedAt IS NOT NULL AND ackedAt < :pullStart")
	suspend fun forgetAcked(account: String, pullStart: Instant)

	@Query("DELETE FROM QueuedAction WHERE account = :account AND ackedAt IS NULL")
	suspend fun clearPending(account: String)

	@Query("DELETE FROM QueuedAction")
	suspend fun clearAll()
}
