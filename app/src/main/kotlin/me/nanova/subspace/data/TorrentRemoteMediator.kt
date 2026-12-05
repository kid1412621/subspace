package me.nanova.subspace.data

import androidx.paging.ExperimentalPagingApi
import androidx.paging.LoadType
import androidx.paging.PagingState
import androidx.paging.RemoteMediator
import androidx.room3.withWriteTransaction
import kotlinx.coroutines.CancellationException
import me.nanova.subspace.data.api.QBApiService
import me.nanova.subspace.data.api.QBTorrentListQuery
import me.nanova.subspace.data.api.QBTorrentProtocol
import me.nanova.subspace.data.api.dto.toEntity
import me.nanova.subspace.data.db.AppDatabase
import me.nanova.subspace.data.db.entity.RemoteKeys
import me.nanova.subspace.data.db.entity.TorrentEntity

@OptIn(ExperimentalPagingApi::class)
internal class TorrentRemoteMediator(
    private val currentAccountId: Long,
    private val query: QBTorrentListQuery,
    private val database: AppDatabase,
    private val api: QBApiService,
) : RemoteMediator<Int, TorrentEntity>() {

    private val torrentDao = database.torrentDao()
    private val remoteKeyDao = database.remoteKeyDao()
    private var protocol: QBTorrentProtocol? = null

    override suspend fun initialize(): InitializeAction {
        return InitializeAction.LAUNCH_INITIAL_REFRESH
    }

    private suspend fun getRemoteKeyClosestToCurrentPosition(
        state: PagingState<Int, TorrentEntity>
    ): RemoteKeys? {
        return state.anchorPosition?.let { position ->
            state.closestItemToPosition(position)?.id?.let { id ->
                remoteKeyDao.remoteKeysItemId(id, currentAccountId, query.cacheKey)
            }
        }
    }

    override suspend fun load(
        loadType: LoadType,
        state: PagingState<Int, TorrentEntity>
    ): MediatorResult {
        if (loadType == LoadType.PREPEND) {
            // The cache always starts at the beginning of the server list.
            return MediatorResult.Success(endOfPaginationReached = true)
        }

        try {
            val refresh = loadType == LoadType.REFRESH
            val pageSize = state.config.pageSize
            val anchor = if (refresh) null else state.lastItemOrNull()
            val anchorKey = anchor?.let {
                remoteKeyDao.remoteKeysItemId(it.id, currentAccountId, query.cacheKey)
            }
            val offset = if (refresh) 0 else anchorKey?.nextOffset
                ?: return MediatorResult.Success(endOfPaginationReached = true)

            val currentProtocol = protocol.takeUnless { refresh && query.usesStoppedFilter }
                ?: QBTorrentProtocol.fromServerVersion(api.appVersion())
            val filter = query.filterName(currentProtocol)
            val limit = if (refresh) {
                val position = getRemoteKeyClosestToCurrentPosition(state)?.listPosition ?: 0
                (position / pageSize + 1) * pageSize
            } else {
                pageSize
            }

            // Include the previous row so a wrapped or shifted offset cannot be appended as-is.
            val response = if (refresh) {
                api.list(query.requestParams(filter, offset = 0, limit = limit + 1))
            } else {
                api.list(query.requestParams(filter, offset - 1, limit + 2))
            }
            val rebase = when {
                refresh -> false
                response.size <= 1 || response.first().hash != anchor?.hash -> true
                offset == 1 -> false
                else -> {
                    // A wrapped page can still start with the anchor if preceding rows vanished.
                    val head = api.list(query.requestParams(filter, offset = 0, limit = 1)).firstOrNull()
                    head == null || head.hash == response.first().hash
                }
            }
            val replaceCache = refresh || rebase
            val pageOffset = if (replaceCache) 0 else offset
            val pageLimit = if (rebase) offset + pageSize else limit
            val page = when {
                rebase -> api.list(query.requestParams(filter, offset = 0, limit = pageLimit + 1))
                refresh -> response
                else -> response.drop(1)
            }
            val torrents = page.take(pageLimit).map { it.toEntity(currentAccountId) }
            val endOfPaginationReached = page.size <= pageLimit
            val now = System.currentTimeMillis()

            val saved = database.withWriteTransaction {
                if (anchorKey != null &&
                    remoteKeyDao.remoteKeysItemId(anchorKey.torrentId, currentAccountId, query.cacheKey) != anchorKey
                ) {
                    // Another refresh replaced the cache while the append was in flight.
                    return@withWriteTransaction false
                }
                if (replaceCache) {
                    remoteKeyDao.clearRemoteKeys(currentAccountId)
                    torrentDao.clearAll(currentAccountId)
                }

                val lastPage = torrents.lastIndex / pageSize
                val keys = torrents.mapIndexed { index, torrent ->
                    val pageIndex = index / pageSize
                    val itemPageOffset = pageOffset + pageIndex * pageSize
                    val prevOffset = if (itemPageOffset == 0) null else itemPageOffset - pageSize
                    val nextOffset =
                        if (endOfPaginationReached && pageIndex == lastPage) null else itemPageOffset + pageSize
                    RemoteKeys(
                        torrentId = torrent.id,
                        prevOffset = prevOffset,
                        nextOffset = nextOffset,
                        accountId = currentAccountId,
                        lastUpdated = now,
                        listKey = query.cacheKey,
                        listPosition = pageOffset + index,
                    )
                }
                remoteKeyDao.insertAll(keys)
                torrentDao.insertAll(torrents)
                true
            }

            if (saved) protocol = currentProtocol
            return MediatorResult.Success(endOfPaginationReached = !saved || endOfPaginationReached)
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            return MediatorResult.Error(exception)
        }
    }

}
