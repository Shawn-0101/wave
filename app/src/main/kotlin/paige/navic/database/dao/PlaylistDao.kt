/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.database.dao

import androidx.paging.PagingSource
import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import androidx.room3.RawQuery
import androidx.room3.RoomRawQuery
import androidx.room3.Transaction
import paige.navic.database.entity.PlaylistEntity
import paige.navic.database.entity.PlaylistSongCrossRef
import paige.navic.database.relation.PlaylistWithSongs
import paige.navic.util.Logger

@Dao
interface PlaylistDao {
	@Transaction
	@RawQuery
	fun getPlaylistsByQuery(query: RoomRawQuery): PagingSource<Int, PlaylistWithSongs>

	@RawQuery
	suspend fun getPlaylistIdsByQuery(query: RoomRawQuery): List<String>

	@Transaction
	@Query("SELECT * FROM PlaylistEntity WHERE playlistId IN (:ids)")
	suspend fun getPlaylistsByIds(ids: List<String>): List<PlaylistWithSongs>

	@Insert(onConflict = OnConflictStrategy.REPLACE)
	suspend fun insertPlaylist(playlist: PlaylistEntity)

	@Insert(onConflict = OnConflictStrategy.REPLACE)
	suspend fun insertPlaylists(playlists: List<PlaylistEntity>)

	@Insert(onConflict = OnConflictStrategy.REPLACE)
	suspend fun insertPlaylistSongCrossRefs(crossRefs: List<PlaylistSongCrossRef>)

	@Transaction
	@Query("SELECT * FROM PlaylistEntity WHERE playlistId = :playlistId LIMIT 1")
	suspend fun getPlaylistById(playlistId: String): PlaylistWithSongs?

	@Query("DELETE FROM PlaylistEntity WHERE playlistId = :playlistId")
	suspend fun deletePlaylist(playlistId: String)

	@Query("DELETE FROM PlaylistSongCrossRef WHERE playlistId = :playlistId")
	suspend fun deletePlaylistSongCrossRefs(playlistId: String)

	@Transaction
	suspend fun replacePlaylistSongs(playlistId: String, crossRefs: List<PlaylistSongCrossRef>) {
		deletePlaylistSongCrossRefs(playlistId)
		insertPlaylistSongCrossRefs(crossRefs)
	}

	@Query("DELETE FROM PlaylistEntity")
	suspend fun clearAllPlaylists()

	@Query("SELECT playlistId FROM PlaylistEntity")
	suspend fun getAllPlaylistIds(): List<String>

	@Transaction
	@Query("SELECT * FROM PlaylistEntity WHERE name LIKE '%' || replace(replace(replace(:query, '!', '!!'), '%', '!%'), '_', '!_') || '%' ESCAPE '!' COLLATE NOCASE")
	suspend fun searchPlaylistsList(query: String): List<PlaylistWithSongs>

	@Transaction
	suspend fun deleteObsoletePlaylists(remoteIds: Set<String>) {
		getAllPlaylistIds().forEach { localId ->
			if (localId !in remoteIds) {
				Logger.w("PlaylistDao", "playlist $localId no longer exists remotely")
				deletePlaylist(localId)
			}
		}
	}

	/** The cross-ref shown at [index] in the playlist screen (same join and order as the paged list). */
	@Query("""
		SELECT ps.* FROM PlaylistSongCrossRef ps
		INNER JOIN SongEntity s ON s.songId = ps.songId
		WHERE ps.playlistId = :playlistId
		ORDER BY ps.position ASC
		LIMIT 1 OFFSET :index
	""")
	suspend fun getVisibleCrossRefAt(playlistId: String, index: Int): PlaylistSongCrossRef?

	@Query("SELECT position FROM PlaylistSongCrossRef WHERE playlistId = :playlistId AND songId = :songId ORDER BY position ASC")
	suspend fun getSongPositions(playlistId: String, songId: String): List<Int>

	@Query("DELETE FROM PlaylistSongCrossRef WHERE playlistId = :playlistId AND position = :position")
	suspend fun deleteCrossRefAt(playlistId: String, position: Int)

	// two steps through negative values so duplicate songs never collide on the (playlist, song, position) key
	@Query("UPDATE PlaylistSongCrossRef SET position = -position - 1 WHERE playlistId = :playlistId AND position > :position")
	suspend fun flipPositionsAfter(playlistId: String, position: Int)

	@Query("UPDATE PlaylistSongCrossRef SET position = -position - 2 WHERE playlistId = :playlistId AND position < 0")
	suspend fun unflipPositions(playlistId: String)

	@Query("UPDATE PlaylistEntity SET songCount = MAX(songCount - 1, 0) WHERE playlistId = :playlistId")
	suspend fun decrementSongCount(playlistId: String)

	/** Mirrors the server's removal by index: drop [position] and shift later songs up by one. */
	@Transaction
	suspend fun removeSongAt(playlistId: String, position: Int) {
		deleteCrossRefAt(playlistId, position)
		flipPositionsAfter(playlistId, position)
		unflipPositions(playlistId)
		decrementSongCount(playlistId)
	}
}
