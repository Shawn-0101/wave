/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.database.queue

import androidx.room3.ColumnTypeConverters
import androidx.room3.Database
import androidx.room3.RoomDatabase
import paige.navic.database.Converters

/**
 * The user's unsent changes. Kept apart from the cache database, which may be rebuilt or wiped
 * at any time: this one changes only through migrations.
 */
@Database(version = 1, entities = [QueuedAction::class])
@ColumnTypeConverters(Converters::class)
abstract class QueueDatabase : RoomDatabase() {
	abstract fun queueDao(): QueueDao
}
