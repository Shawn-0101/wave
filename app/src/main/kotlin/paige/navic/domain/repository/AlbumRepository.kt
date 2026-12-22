/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.repository

import androidx.paging.PagingData
import kotlinx.coroutines.flow.Flow
import paige.navic.database.dao.AlbumDao
import paige.navic.database.dao.LetterCount
import paige.navic.database.mapper.toDomainModel
import paige.navic.database.paging.createPagedFlow
import paige.navic.database.query.getAlbumLetterCountsQuery
import paige.navic.database.query.toSqlQuery
import paige.navic.database.queue.ActionType
import paige.navic.domain.manager.session.SyncManager
import paige.navic.domain.model.DomainAlbum
import paige.navic.domain.model.DomainAlbumListType
import paige.navic.domain.model.DomainFilter
import kotlin.time.Clock

class AlbumRepository(
	private val albumDao: AlbumDao,
	private val syncManager: SyncManager,
	private val dbRepository: DbRepository
) {
	suspend fun getAlbumById(id: String) = albumDao.getAlbumById(id)?.toDomainModel()

	private suspend fun getLocalData(
		listType: DomainAlbumListType,
		reversed: Boolean,
		filters: Set<DomainFilter> = emptySet()
	): Flow<PagingData<DomainAlbum>> = createPagedFlow(
		isRandom = (listType == DomainAlbumListType.Random),
		getRandomIds = {
			albumDao.getAlbumIdsByQuery(
				listType.toSqlQuery(
					filters = filters,
					idsOnly = true
				)
			)
		},
		getEntityId = { it.album.albumId },
		fetchByIds = albumDao::getAlbumsByIds,
		getStandardQuery = { albumDao.getAlbumsByQuery(listType.toSqlQuery(reversed, filters)) },
		toDomain = { it.toDomainModel() }
	)

	private suspend fun refreshLocalData(
		listType: DomainAlbumListType,
		reversed: Boolean,
		filters: Set<DomainFilter> = emptySet()
	): Flow<PagingData<DomainAlbum>> {
		dbRepository.syncLibrarySongs().getOrThrow()
		return getLocalData(listType, reversed, filters)
	}

	suspend fun getAlbums(
		fullRefresh: Boolean,
		listType: DomainAlbumListType,
		reversed: Boolean,
		filters: Set<DomainFilter> = emptySet()
	): Flow<PagingData<DomainAlbum>> {
		val localData = getLocalData(listType, reversed, filters)
		return if (fullRefresh) {
			refreshLocalData(listType, reversed, filters)
		} else {
			localData
		}
	}

	suspend fun isAlbumStarred(albumId: String) = albumDao.isAlbumStarred(albumId)
	suspend fun getAlbumRating(albumId: String) = albumDao.getAlbumRating(albumId) ?: 0

	suspend fun starAlbum(albumId: String) {
		val now = Clock.System.now()
		syncManager.enqueueAction(ActionType.STAR, albumId, time = now)
		albumDao.updateAlbumStarredAt(albumId, now)
	}

	suspend fun unstarAlbum(albumId: String) {
		syncManager.enqueueAction(ActionType.UNSTAR, albumId)
		albumDao.updateAlbumStarredAt(albumId, null)
	}

	suspend fun rateAlbum(albumId: String, rating: Int) {
		syncManager.enqueueAction(ActionType.RATE, albumId, value = rating)
		albumDao.updateAlbumRating(albumId, rating.takeIf { it > 0 })
	}

	fun getAlbumLetterCounts(
		reversed: Boolean = false,
		filters: Set<DomainFilter> = emptySet()
	): Flow<List<LetterCount>> {
		return albumDao.getAlbumLetterCounts(getAlbumLetterCountsQuery(reversed, filters))
	}
}
