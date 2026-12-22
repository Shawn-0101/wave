/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.repository

import androidx.room3.concurrent.AtomicInt
import androidx.room3.withWriteTransaction
import dev.zt64.subsonic.api.model.SubsonicException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import paige.navic.R
import paige.navic.database.CacheDatabase
import paige.navic.database.dao.AlbumDao
import paige.navic.database.dao.ArtistDao
import paige.navic.database.dao.GenreDao
import paige.navic.database.dao.LyricDao
import paige.navic.database.dao.PlaylistDao
import paige.navic.database.dao.RadioDao
import paige.navic.database.dao.SongDao
import paige.navic.database.entity.AlbumEntity
import paige.navic.database.entity.ArtistEntity
import paige.navic.database.entity.PlaylistEntity
import paige.navic.database.entity.PlaylistSongCrossRef
import paige.navic.database.entity.SongEntity
import paige.navic.database.mapper.toDomainModel
import paige.navic.database.mapper.toEntity
import paige.navic.database.queue.ActionType
import paige.navic.database.queue.QueueDao
import paige.navic.domain.manager.runtime.PreferenceManager
import paige.navic.domain.manager.session.DownloadManager
import paige.navic.domain.manager.session.SessionManager
import paige.navic.domain.model.DomainArtist
import paige.navic.util.Logger
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Clock
import kotlin.time.Instant
import dev.zt64.subsonic.api.model.Album as ApiAlbum
import dev.zt64.subsonic.api.model.AlbumListType as ApiAlbumListType
import dev.zt64.subsonic.api.model.Playlist as ApiPlaylist

class DbRepository(
	private val albumDao: AlbumDao,
	private val playlistDao: PlaylistDao,
	private val songDao: SongDao,
	private val genreDao: GenreDao,
	private val artistDao: ArtistDao,
	private val radioDao: RadioDao,
	private val lyricDao: LyricDao,
	private val cacheDatabase: CacheDatabase,
	private val queueDao: QueueDao,
	private val sessionManager: SessionManager,
	private val downloadManager: DownloadManager,
	private val preferenceManager: PreferenceManager
) {
	private val concurrentRequestLimit = Semaphore(20)

	private val dbChunkSize = 500 // should be enough

	private suspend fun <T> runDbOp(block: suspend () -> T): Result<T> =
		withContext(Dispatchers.IO) {
			try {
				Result.success(block())
			} catch (e: Exception) {
				if (e is CancellationException) throw e
				Result.failure(e)
			}
		}

	suspend fun removeEverything(): Result<Unit> = runDbOp {
		albumDao.clearAllAlbums()
		playlistDao.clearAllPlaylists()
		songDao.clearAllSongs()
		genreDao.clearAllGenres()
		artistDao.clearAllArtists()
		radioDao.clearAllRadios()
		lyricDao.clearAllLyrics()
		Logger.i("DbRepository", "Database wiped completely.")
	}

	suspend fun syncEverything(
		onProgress: suspend (Float, Int) -> Unit = { _, _ -> }
	): Result<Unit> = runDbOp {
		coroutineScope {
			onProgress(0.0f, R.string.info_syncing)

			onProgress(0.01f, R.string.info_syncing_genres)
			syncGenres().getOrThrow()

			onProgress(0.02f, R.string.info_syncing_radios)
			try {
				syncRadios().getOrThrow()
			} catch (ex: SubsonicException) {
				Logger.e(
					tag = "DbRepository",
					msg = "could not sync radio stations, maybe this server doesn't support it",
					tr = ex
				)
			}

			onProgress(0.04f, R.string.info_syncing_artists)
			syncArtists().getOrThrow()

			onProgress(0.07f, R.string.info_syncing_playlists)
			val playlists = syncPlaylists().getOrThrow()

			val validAlbumIds = mutableSetOf<String>()
			val validSongIds = mutableSetOf<String>()

			val libraryResult = syncLibrarySongs { localProgress, message ->
				val globalProgress = 0.10f + (localProgress * 0.65f)
				onProgress(globalProgress, message)
			}.getOrThrow()

			validAlbumIds.addAll(libraryResult.first)
			validSongIds.addAll(libraryResult.second)

			val totalPlaylists = playlists.size
			if (totalPlaylists > 0) {
				val completedPlaylists = AtomicInt(0)

				// each task returns its ids; merged here on one thread (the set isn't thread-safe)
				validSongIds += playlists.map { playlist ->
					async {
						concurrentRequestLimit.withPermit {
							val playlistSongIds =
								syncPlaylistSongs(playlist.playlistId).getOrThrow()

							val done = completedPlaylists.incrementAndGet()
							val globalProgress = 0.75f + (0.25f * (done.toFloat() / totalPlaylists))
							onProgress(globalProgress, R.string.info_syncing_playlists)
							playlistSongIds
						}
					}
				}.awaitAll().flatten()
			}

			// songs gone from the server: drop their downloaded files too (no FK on downloads),
			// but only when two full syncs in a row miss them, so a rescan or an unmounted music
			// folder cannot wipe the downloads. Until then the song and its album stay, so it still plays.
			val missing = songDao.getAllSongIds().filter { it !in validSongIds }
			val missingDownloaded = downloadManager.downloadedSongIds(missing).toSet()
			val missingBefore = preferenceManager.missingDownloadedSongIds.toSet()
			val confirmed = missingDownloaded.filter { it in missingBefore }
			confirmed.forEach { downloadManager.deleteDownloadNow(it) }
			val waiting = missingDownloaded - confirmed.toSet()
			preferenceManager.missingDownloadedSongIds = waiting.toList()
			val waitingAlbums = waiting.mapNotNull { songDao.getSongById(it)?.belongsToAlbumId }
			albumDao.deleteObsoleteAlbums(validAlbumIds + waitingAlbums)
			songDao.deleteObsoleteSongs(validSongIds + waiting)

			onProgress(1.0f, R.string.info_syncing_finished)
		}
	}

	suspend fun syncLibrarySongs(
		onProgress: suspend (Float, Int) -> Unit = { _, _ -> }
	): Result<Pair<Set<String>, Set<String>>> = runDbOp {
		val pageSize = 500
		var offset = 0
		val allAlbumSummaries = mutableListOf<ApiAlbum>()

		val readStart = Clock.System.now()
		onProgress(0.0f, R.string.info_syncing_albums)
		while (true) {
			val batch =
				sessionManager.api.getAlbumsID3(
					ApiAlbumListType.AlphabeticalByName,
					pageSize,
					offset
				)
			if (batch.isEmpty()) break
			allAlbumSummaries.addAll(batch)
			if (batch.size < pageSize) break
			offset += pageSize
		}

		if (allAlbumSummaries.isEmpty()) return@runDbOp emptySet<String>() to emptySet()

		val totalAlbums = allAlbumSummaries.size
		val completedAlbums = AtomicInt(0)
		var finalSongsSynced = 0

		val allValidAlbumIds = mutableSetOf<String>()
		val allValidSongIds = mutableSetOf<String>()

		onProgress(0.1f, R.string.info_syncing_albums)

		val albumChannel = Channel<ApiAlbum>(capacity = 100)

		coroutineScope {
			launch(Dispatchers.IO) {
				allAlbumSummaries.map { summary ->
					launch {
						concurrentRequestLimit.withPermit {
							try {
								val album = sessionManager.api.getAlbum(summary.id)

								val done = completedAlbums.incrementAndGet()
								val fetchProgress = 0.1f + (0.8f * (done.toFloat() / totalAlbums))
								onProgress(fetchProgress, R.string.info_syncing_albums)

								albumChannel.send(album)
							} catch (e: Exception) {
								if (e is SerializationException) {
									Logger.e(
										"DbRepository",
										"could not deserialize album ${summary.id} (${summary.name}); skipping it",
										e
									)
								} else if (e.message != null && e.message!!.contains("DATA_NOT_FOUND")) {
									Logger.e(
										"DbRepository",
										"album with id ${summary.id} (${summary.name}) not found; skipping it",
										e
									)
								} else {
									throw e
								}
							}
						}
					}
				}.joinAll()
				albumChannel.close()
			}

			launch(Dispatchers.IO) {
				val albumBatch = mutableListOf<AlbumEntity>()
				val songBatch = mutableListOf<SongEntity>()
				val summariesMap = allAlbumSummaries.associateBy { it.id }

				for (album in albumChannel) {
					val summary = summariesMap[album.id]
					val albumEntity = album.toEntity(
						artistIdOverride = summary?.artistId,
						artistNameOverride = summary?.artistName
					)
					albumBatch.add(albumEntity)
					allValidAlbumIds.add(albumEntity.albumId)

					album.songs.forEach { song ->
						val songEntity = song.toEntity(
							artistIdOverride = albumEntity.artistId.takeIf { song.artistId.isNullOrBlank() },
							artistNameOverride = albumEntity.artistName.takeIf { song.artistName.isNullOrBlank() }
						)
						songBatch.add(songEntity)
						allValidSongIds.add(songEntity.songId)
					}

					if (albumBatch.size >= dbChunkSize || songBatch.size >= 1500) {
						writeServerRows(readStart) {
							albumDao.insertAlbums(albumBatch)
							songDao.insertSongs(songBatch)
						}

						finalSongsSynced += songBatch.size
						albumBatch.clear()
						songBatch.clear()
					}
				}

				if (albumBatch.isNotEmpty() || songBatch.isNotEmpty()) {
					writeServerRows(readStart) {
						if (albumBatch.isNotEmpty()) albumDao.insertAlbums(albumBatch)
						if (songBatch.isNotEmpty()) songDao.insertSongs(songBatch)
					}
					finalSongsSynced += songBatch.size
				}
			}
		}

		Logger.i(
			"DbRepository",
			"- Songs Synced: $totalAlbums albums, $finalSongsSynced songs"
		)

		onProgress(1.0f, R.string.info_syncing_saved)
		allValidAlbumIds to allValidSongIds
	}

	suspend fun syncPlaylists(): Result<List<PlaylistEntity>> = runDbOp {
		val readStart = Clock.System.now()
		val deleted = queuedChanges(readStart)
			.filter { it.type == ActionType.DELETE_PLAYLIST }
			.mapTo(HashSet()) { it.itemId }
		// a playlist deleted here, until the server's list no longer has it, must not come back
		val remotePlaylists = sessionManager.api.getPlaylists().filter { it.id !in deleted }
		val playlistEntities = remotePlaylists.map { it.toEntity() }
		val validPlaylistIds = playlistEntities.map { it.playlistId }.toSet()

		writeServerRows(readStart) {
			playlistEntities.chunked(dbChunkSize).forEach { chunk ->
				playlistDao.insertPlaylists(chunk)
			}
			playlistDao.deleteObsoletePlaylists(validPlaylistIds)
		}

		Logger.i("DbRepository", "- Playlists Synced: ${playlistEntities.size} playlists found")

		playlistEntities
	}

	suspend fun syncPlaylistSongs(playlistId: String): Result<Set<String>> = runDbOp {
		val readStart = Clock.System.now()
		val playlist = try {
			sessionManager.api.getPlaylist(playlistId)
		} catch (e: Exception) {
			if (e is SerializationException) {
				Logger.e(
					"DbRepository",
					"could not deserialize playlist $playlistId; skipping it",
					e
				)
				return@runDbOp emptySet<String>()
			} else {
				throw e
			}
		}
		writeServerRows(readStart) { writePlaylistSongs(playlist) }
	}

	/** Fetches one playlist and stores it with its songs, e.g. right after the user changed it. */
	suspend fun syncPlaylist(playlistId: String): Result<Unit> = runDbOp {
		val readStart = Clock.System.now()
		storePlaylist(sessionManager.api.getPlaylist(playlistId), readStart)
	}

	/** Stores a playlist the server just returned (row first: its REPLACE cascades the old songs). */
	suspend fun storePlaylist(playlist: ApiPlaylist, readStart: Instant = Instant.DISTANT_PAST) {
		writeServerRows(readStart) {
			playlistDao.insertPlaylist(playlist.toEntity())
			writePlaylistSongs(playlist)
		}
	}

	private suspend fun writePlaylistSongs(playlist: ApiPlaylist): Set<String> {
		val playlistId = playlist.id
		val songEntities = playlist.songs.map { it.toEntity() }
		val songIds = songEntities.map { it.songId }.toSet()

		if (songEntities.isNotEmpty()) {
			songEntities.chunked(dbChunkSize).forEach { chunk ->
				songDao.insertSongs(chunk)
			}

			val crossRefs = songEntities.mapIndexed { index, it ->
				PlaylistSongCrossRef(playlistId = playlistId, songId = it.songId, position = index)
			}

			playlistDao.replacePlaylistSongs(playlistId, crossRefs)
		} else {
			playlistDao.deletePlaylistSongCrossRefs(playlistId)
		}

		Logger.i("DbRepository", "- Playlist [$playlistId] synced: ${songEntities.size} songs")
		return songIds
	}

	/**
	 * Runs [write], which stores rows requested from the server at [readStart], and lays the user's queued changes over
	 * them in the same transaction, so the library never shows the server's older state. A
	 * change queued during [write] is either read here or written locally after this commits.
	 */
	suspend fun <T> writeServerRows(readStart: Instant, write: suspend () -> T): T = cacheDatabase.withWriteTransaction {
		write().also {
			for (action in queuedChanges(readStart)) {
				val id = action.itemId
				when (action.type) {
					ActionType.STAR, ActionType.UNSTAR -> {
						val at = action.time.takeIf { action.type == ActionType.STAR }
						songDao.updateSongStarredAt(id, at)
						albumDao.updateAlbumStarredAt(id, at)
						artistDao.updateArtistStarredAt(id, at)
					}
					ActionType.RATE -> {
						val rating = action.value?.takeIf { it > 0 }
						songDao.updateSongRating(id, rating)
						albumDao.updateAlbumRating(id, rating)
					}
					ActionType.DELETE_PLAYLIST -> playlistDao.deletePlaylist(id)
					ActionType.SCROBBLE -> Unit
				}
			}
		}
	}

	private suspend fun queuedChanges(readStart: Instant) =
		sessionManager.accountId?.let { queueDao.overlay(it, readStart) }.orEmpty()

	suspend fun syncGenres(): Result<Unit> = runDbOp {
		val remoteGenres = sessionManager.api.getGenres()
		val entities = remoteGenres.map { it.toEntity() }

		entities.chunked(dbChunkSize).forEach { chunk ->
			genreDao.insertGenres(chunk)
		}
		genreDao.deleteObsoleteGenres(entities.map { it.genreName }.toSet())

		Logger.i("DbRepository", "- Genres Synced: ${entities.size} genres found")
	}

	suspend fun syncArtists(): Result<Unit> = runDbOp {
		val readStart = Clock.System.now()
		//val pageSize = 500
		//var offset = 0
		val artists = mutableListOf<ArtistEntity>()

		// reverting this for now
		// see https://github.com/ssalggnikool/Navic/issues/521

		//try {
		//	while (true) {
		//		val batch = sessionManager.api.searchID3(
		//			query = "", artistCount = pageSize, artistOffset = offset
		//		).artists.map { it.toEntity() }
		//		if (batch.isEmpty()) break
		//		artists.addAll(batch)
		//		if (batch.size < pageSize) break
		//		offset += pageSize
		//	}
		//	// because some servers like to not give an error...?
		//	require(artists.isNotEmpty())
		//} catch (ex: Exception) {
		//	Logger.w(
		//		"DbRepository",
		//		"could not sync artists from search3 endpoint, trying getArtists",
		//		ex
		//	)
		//	artists.clear()

		val batch = sessionManager.api.getArtists().index
			.flatMap { index -> index.artists.map { artist -> artist.toEntity() } }
		artists.addAll(batch)
		//}

		writeServerRows(readStart) {
			artists.chunked(dbChunkSize).forEach { chunk ->
				artistDao.insertArtists(chunk)
			}
			artistDao.deleteObsoleteArtists(artists.map { it.artistId }.toSet())
		}

		Logger.i("DbRepository", "- Artists Synced: ${artists.size} artists found")
	}

	suspend fun syncRadios(): Result<Unit> = runDbOp {
		val remoteRadios = sessionManager.api.getInternetRadioStations()
		val entities = remoteRadios.map { it.toEntity() }

		entities.chunked(dbChunkSize).forEach { chunk ->
			radioDao.insertRadios(chunk)
		}
		radioDao.deleteObsoleteRadios(entities.map { it.radioId }.toSet())

		Logger.i("DbRepository", "- Radios Synced: ${entities.size} stations found")
	}

	suspend fun fetchArtistMetadata(artistId: String): Result<DomainArtist> = runDbOp {
		val artistInfo = sessionManager.api.getArtistInfo(artistId)
		val simIds = artistInfo.similarArtists.map { it.id }

		val currentEntity = artistDao.getArtistById(artistId)
			?: throw Exception("Artist not found in local DB")

		val updatedEntity = currentEntity.copy(
			biography = artistInfo.biography,
			similarArtistIds = simIds,
			lastFmUrl = artistInfo.lastFmUrl
		)

		artistDao.insertArtist(updatedEntity)

		updatedEntity.toDomainModel()
	}
}
