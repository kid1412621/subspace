package me.nanova.subspace.data

import androidx.paging.ExperimentalPagingApi
import androidx.paging.LoadType
import androidx.paging.PagingConfig
import androidx.paging.PagingSource
import androidx.paging.PagingState
import androidx.paging.RemoteMediator.MediatorResult
import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.lang.reflect.Proxy
import kotlinx.coroutines.runBlocking
import me.nanova.subspace.data.api.QBApiService
import me.nanova.subspace.data.api.QBTorrentListQuery
import me.nanova.subspace.data.api.dto.TorrentDto
import me.nanova.subspace.data.db.AppDatabase
import me.nanova.subspace.data.db.entity.TorrentEntity
import me.nanova.subspace.domain.model.QBListParams
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalPagingApi::class)
@RunWith(AndroidJUnit4::class)
class TorrentPagingTest {
    @Test
    fun pagesKeepServerMatchesAndOrderForTheSelectedFilter() = runBlocking {
        withDatabase { database ->
            val query = QBTorrentListQuery(QBListParams(filter = "paused"))
            val config = PagingConfig(pageSize = 2)
            val serverStates = listOf("stoppedUP", "missingFiles", "stoppedDL", "checkingResumeData")
            val mediator = TorrentRemoteMediator(1, query, database, apiReturning { serverStates })

            assertEndOfPagination(false, mediator.load(LoadType.REFRESH, pagingState(config)))
            val firstPage = readPage(database, query.cacheKey)
            assertEquals(serverStates.take(2), firstPage.data.map { it.state })
            assertEquals(emptyList<TorrentEntity>(), readPage(database, "").data)

            assertEndOfPagination(
                true,
                mediator.load(LoadType.APPEND, pagingState(config, listOf(firstPage))),
            )
            assertEquals(serverStates, readPage(database, query.cacheKey).data.map { it.state })
        }
    }

    @Test
    fun wrappedAppendReloadsTheListWhenTheServerShrinks() = runBlocking {
        assertWrappedAppendReloads(
            remaining = listOf("two", "three", "five"),
            expectedOffsets = listOf(0, 1, 0, 3, 0),
        )
    }

    @Test
    fun wrappedAppendReloadsEvenWhenTheAnchorBecameTheFirstRow() = runBlocking {
        assertWrappedAppendReloads(
            remaining = listOf("four", "five", "six"),
            expectedOffsets = listOf(0, 1, 0, 3, 0, 0),
        )
    }

    private suspend fun assertWrappedAppendReloads(remaining: List<String>, expectedOffsets: List<Int>) {
        withDatabase { database ->
            val query = QBTorrentListQuery(QBListParams(filter = "paused"))
            val config = PagingConfig(pageSize = 2)
            var serverStates = listOf("one", "two", "three", "four", "five", "six")
            val offsets = mutableListOf<Int>()
            val api = apiReturning("v4.4.0", "paused", offsets) { serverStates }
            val mediator = TorrentRemoteMediator(1, query, database, api)

            assertEndOfPagination(false, mediator.load(LoadType.REFRESH, pagingState(config)))
            val firstPage = readPage(database, query.cacheKey)
            assertEndOfPagination(false, mediator.load(LoadType.APPEND, pagingState(config, listOf(firstPage))))
            val cachedPages = readPage(database, query.cacheKey)
            assertEquals(serverStates.take(4), cachedPages.data.map { it.state })

            serverStates = remaining
            assertEndOfPagination(true, mediator.load(LoadType.APPEND, pagingState(config, listOf(cachedPages))))
            assertEquals(serverStates, readPage(database, query.cacheKey).data.map { it.state })
            assertEquals(expectedOffsets, offsets)
        }
    }

    @Test
    fun defaultListRejectsUnsupportedServerBeforeFetchingTorrents() = runBlocking {
        withDatabase { database ->
            val query = QBTorrentListQuery(QBListParams())
            val mediator = TorrentRemoteMediator(1, query, database, apiReturning("v4.3.9") {
                error("An unsupported server must be rejected before requesting the list")
            })

            val result = mediator.load(LoadType.REFRESH, pagingState(PagingConfig(pageSize = 2)))
            check(result is MediatorResult.Error)
            assertTrue(result.throwable.message.orEmpty().contains("4.4.0"))
        }
    }

    private suspend fun withDatabase(test: suspend (AppDatabase) -> Unit) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder<AppDatabase>(context)
            .setDriver(AndroidSQLiteDriver())
            .build()
        try {
            test(database)
        } finally {
            database.close()
        }
    }

    private fun assertEndOfPagination(expected: Boolean, result: MediatorResult) {
        when (result) {
            is MediatorResult.Error -> throw result.throwable
            is MediatorResult.Success -> assertEquals(expected, result.endOfPaginationReached)
        }
    }

    private fun pagingState(
        config: PagingConfig,
        pages: List<PagingSource.LoadResult.Page<Int, TorrentEntity>> = emptyList(),
    ): PagingState<Int, TorrentEntity> = PagingState(pages, null, config, 0)

    private suspend fun readPage(
        database: AppDatabase,
        listKey: String,
    ): PagingSource.LoadResult.Page<Int, TorrentEntity> {
        val source = database.torrentDao().pagingSource(1, listKey)
        val result = source.load(PagingSource.LoadParams.Refresh(null, 10, false))
        check(result is PagingSource.LoadResult.Page) { result.toString() }
        return result
    }

    private fun apiReturning(
        version: String = "v5.0.0",
        expectedFilter: String = "stopped",
        offsets: MutableList<Int> = mutableListOf(),
        states: () -> List<String>,
    ): QBApiService {
        val apiClass = QBApiService::class.java
        return Proxy.newProxyInstance(apiClass.classLoader, arrayOf(apiClass)) { _, method, args ->
            when (method.name) {
                "appVersion" -> version
                "list" -> {
                    val params = args[0] as Map<*, *>
                    assertEquals(expectedFilter, params["filter"])
                    val offset = (params["offset"] as String).toInt()
                    val limit = (params["limit"] as String).toInt()
                    offsets.add(offset)
                    val current = states()
                    // Versions such as 4.4.0 and 5.0.0 reset out-of-range offsets to zero.
                    val start = if (offset >= current.size) 0 else offset
                    current.drop(start).take(limit).map(::torrent)
                }
                else -> error("Unexpected API call ${method.name}")
            }
        } as QBApiService
    }

    private fun torrent(state: String) = TorrentDto(
        hash = state,
        name = state,
        addedOn = 0,
        size = 0,
        downloaded = 0,
        uploaded = 0,
        progress = 0f,
        eta = 0,
        state = state,
        category = null,
        tags = null,
        dlspeed = 0,
        upspeed = 0,
        ratio = 0f,
        leechs = 0,
        seeds = 0,
        priority = 0,
    )
}
