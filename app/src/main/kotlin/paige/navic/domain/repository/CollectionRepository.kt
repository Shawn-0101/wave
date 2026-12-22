/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.repository

import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.map
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.encodeURLPathPart
import io.ktor.http.isSuccess
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.Buffer
import paige.navic.database.dao.AlbumDao
import paige.navic.database.dao.PlaylistDao
import paige.navic.database.dao.SongDao
import paige.navic.database.mapper.toDomainModel
import paige.navic.database.mapper.toEntity
import paige.navic.domain.manager.session.NavidromeSession
import paige.navic.domain.manager.session.SessionManager
import paige.navic.domain.model.DomainAlbum
import paige.navic.domain.model.DomainPlaylist
import paige.navic.domain.model.DomainSong
import paige.navic.domain.model.DomainSongCollection
import kotlin.time.Clock
import dev.zt64.subsonic.api.model.AlbumInfo as ApiAlbumInfo

/** The album or playlist is not in the library any more (deleted here, elsewhere, or by sync). */
class CollectionNotFoundException(id: String) :
	IllegalStateException("Collection ID $id is neither a known album or playlist")

/** Position of the row at the tapped index if it still holds [songId], else the song's first position. */
internal fun pickRemovalPosition(
	rowAtIndex: Pair<String, Int>?,
	songId: String,
	songPositions: List<Int>
): Int? = rowAtIndex?.takeIf { it.first == songId }?.second ?: songPositions.firstOrNull()

class CollectionRepository(
	private val albumDao: AlbumDao,
	private val playlistDao: PlaylistDao,
	private val songDao: SongDao,
	private val dbRepository: DbRepository,
	private val sessionManager: SessionManager,
	private val navidrome: NavidromeSession
) {
	suspend fun getLocalData(collectionId: String): DomainSongCollection {
		return albumDao.getAlbumById(collectionId)?.toDomainModel()
			?: playlistDao.getPlaylistById(collectionId)?.toDomainModel()
			?: throw CollectionNotFoundException(collectionId)
	}

	private suspend fun refreshLocalData(collectionId: String): DomainSongCollection {
		when (val collection = getLocalData(collectionId)) {
			is DomainAlbum -> {
				val readStart = Clock.System.now()
				val album = sessionManager.api.getAlbum(collection.id)
				dbRepository.writeServerRows(readStart) {
					songDao.updateSongsByAlbumId(album.id, album.songs.map { it.toEntity() })
					albumDao.insertAlbum(album.toEntity())
				}
			}

			is DomainPlaylist -> {
				dbRepository.syncPlaylist(collection.id).getOrThrow()
			}
		}
		return getLocalData(collectionId)
	}

	suspend fun getCollection(
		fullRefresh: Boolean,
		collectionId: String
	): DomainSongCollection {
		val localData = getLocalData(collectionId)
		return if (fullRefresh) {
			refreshLocalData(collectionId)
		} else {
			localData
		}
	}

	fun getOtherAlbums(artistId: String, albumId: String) = albumDao
		.getAlbumsByArtistExcluding(artistId, albumId)
		.map { it.map { album -> album.toDomainModel() } }

	suspend fun getSongById(songId: String) = songDao
		.getSongById(songId)
		?.toDomainModel()

	suspend fun getAlbumInfo(albumId: String): ApiAlbumInfo {
		return sessionManager.api.getAlbumInfoID3(albumId)
	}

	private val removeMutex = Mutex()

	/**
	 * Removes the row shown at [index] (holding [songId]). Sends the stored server position,
	 * not the screen index, and updates the local copy first so a quick second removal
	 * sees already-shifted positions. Serialised so server and local indices stay in step.
	 */
	suspend fun removeSongFromPlaylist(playlistId: String, index: Int, songId: String): Unit =
		removeMutex.withLock {
			val position = pickRemovalPosition(
				playlistDao.getVisibleCrossRefAt(playlistId, index)?.let { it.songId to it.position },
				songId,
				playlistDao.getSongPositions(playlistId, songId)
			) ?: return@withLock
			playlistDao.removeSongAt(playlistId, position)
			try {
				sessionManager.api.updatePlaylist(
					id = playlistId,
					songIndicesToRemove = listOf(position)
				)
			} finally {
				// on failure this restores the server's copy; on success it confirms it
				dbRepository.syncPlaylistSongs(playlistId)
			}
			Unit
		}

	suspend fun renamePlaylist(playlistId: String, name: String) {
		sessionManager.api.updatePlaylist(id = playlistId, name = name)
		// so the list and an open playlist page show the new name without a pull-to-refresh
		dbRepository.syncPlaylist(playlistId)
	}

	suspend fun setPlaylistImage(playlistId: String, jpeg: ByteArray) {
		// a byte body, not a stream: a request renewed after a 401 must be able to send it again
		val form = MultipartBody.Builder()
			.setType(MultipartBody.FORM)
			.addFormDataPart("image", "cover.jpg", jpeg.toRequestBody("image/jpeg".toMediaType()))
			.build()
		val body = Buffer().also(form::writeTo).readByteArray()
		navidrome.use { client, base ->
			val response = client.post("$base/api/playlist/${playlistId.encodeURLPathPart()}/image") {
				setBody(ByteArrayContent(body, ContentType.parse(form.contentType().toString())))
			}
			check(response.status.isSuccess()) { "Image upload returned ${response.status.value}" }
		}
		dbRepository.syncPlaylist(playlistId)
	}

	fun getPagedPlaylistSongs(playlistId: String): Flow<PagingData<DomainSong>> {
		return Pager(
			config = PagingConfig(
				pageSize = 20,
				prefetchDistance = 10
			),
			pagingSourceFactory = {
				songDao.getPagedSongsByPlaylistId(playlistId)
			}
		).flow.map { pagingData -> pagingData.map { it.toDomainModel() } }
	}
}
