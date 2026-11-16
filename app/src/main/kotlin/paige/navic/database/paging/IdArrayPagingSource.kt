/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.database.paging

import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.PagingSource
import androidx.paging.PagingState
import androidx.paging.map
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlin.coroutines.cancellation.CancellationException

suspend fun <Entity : Any, Domain : Any> createPagedFlow(
	isRandom: Boolean,
	getRandomIds: suspend () -> List<String>,
	getEntityId: (Entity) -> String,
	fetchByIds: suspend (List<String>) -> List<Entity>,
	getStandardQuery: () -> PagingSource<Int, Entity>,
	toDomain: (Entity) -> Domain
): Flow<PagingData<Domain>> {
	val pagingSourceFactory: () -> PagingSource<Int, Entity> = if (isRandom) {
		createRandomPagingSourceFactory(
			getIds = getRandomIds,
			getId = getEntityId,
			fetchByIds = fetchByIds
		)
	} else {
		getStandardQuery
	}

	return Pager(
		config = PagingConfig(pageSize = 20, maxSize = 100),
		pagingSourceFactory = pagingSourceFactory
	).flow.map { pagingData -> pagingData.map { toDomain(it) } }
}

fun <Value : Any> createRandomPagingSourceFactory(
	getIds: suspend () -> List<String>,
	getId: (Value) -> String,
	fetchByIds: suspend (List<String>) -> List<Value>
): () -> PagingSource<Int, Value> = {
	// ids are loaded (and shuffled) inside load(), off the main thread
	IdArrayPagingSource(
		getIds = { getIds().shuffled() },
		getId = getId,
		fetchByIds = fetchByIds
	)
}

/**
 * Index range [start, end) to load. Refresh/append keys mark the first item; prepend keys mark
 * the item just after the page, so a prepend after a refresh at k loads exactly the items before k.
 */
internal fun randomPageRange(key: Int?, loadSize: Int, isPrepend: Boolean, total: Int): Pair<Int, Int> {
	val start = if (isPrepend) maxOf(0, (key ?: 0) - loadSize) else (key ?: 0).coerceIn(0, total)
	val end = if (isPrepend) minOf(key ?: 0, total) else minOf(start + loadSize, total)
	return start to end
}

class IdArrayPagingSource<Value : Any>(
	private val getIds: suspend () -> List<String>,
	private val getId: (Value) -> String,
	private val fetchByIds: suspend (List<String>) -> List<Value>
) : PagingSource<Int, Value>() {
	private var ids: List<String>? = null

	// prevKey holds each page's start index (null for 0), so reload from the anchored page's start
	override fun getRefreshKey(state: PagingState<Int, Value>): Int? =
		state.anchorPosition?.let { state.closestPageToPosition(it)?.prevKey ?: 0 }

	override suspend fun load(params: LoadParams<Int>): LoadResult<Int, Value> {
		return try {
			val ids = ids ?: getIds().also { ids = it }
			val (start, end) = randomPageRange(
				params.key, params.loadSize, params is LoadParams.Prepend, ids.size
			)
			val pageIds = ids.subList(start, end)
			val order = pageIds.withIndex().associate { (i, id) -> id to i }
			val items = fetchByIds(pageIds).sortedBy { order[getId(it)] ?: Int.MAX_VALUE }

			LoadResult.Page(
				data = items,
				prevKey = if (start > 0) start else null,
				nextKey = if (end < ids.size) end else null
			)
		} catch (e: CancellationException) {
			throw e
		} catch (e: Exception) {
			LoadResult.Error(e)
		}
	}
}
