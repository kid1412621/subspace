package me.nanova.subspace.data.api

import me.nanova.subspace.domain.model.QBListParams
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class QBTorrentListQueryTest {
    @Test
    fun pausedUsesTheFilterNameSupportedByTheServer() {
        val query = QBTorrentListQuery(QBListParams(filter = "paused"))
        assertEquals("paused", query.filterName(QBTorrentProtocol.V4))
        assertEquals("stopped", query.filterName(QBTorrentProtocol.V5))

        val completed = QBTorrentListQuery(QBListParams(filter = "completed"))
        assertEquals("completed", completed.filterName(QBTorrentProtocol.V4))
        assertEquals("completed", completed.filterName(QBTorrentProtocol.V5))
    }

    @Test
    fun supportedServerVersionsSelectTheirOwnCommands() {
        val legacy = QBTorrentProtocol.fromServerVersion(" v4.4.0 ")
        assertEquals("resume", legacy.startAction)
        assertEquals("pause", legacy.stopAction)
        assertEquals(QBTorrentProtocol.V4, QBTorrentProtocol.fromServerVersion("4.6.7-1ubuntu2"))

        val modern = QBTorrentProtocol.fromServerVersion("v5.0.0")
        assertEquals("start", modern.startAction)
        assertEquals("stop", modern.stopAction)
        assertEquals(QBTorrentProtocol.V5, QBTorrentProtocol.fromServerVersion("v5.2.2"))
    }

    @Test
    fun versionsBeforeTheMinimumAndMalformedResponsesAreRejected() {
        listOf("v3.2.0", "v4.3.9", "v4.4.0rc1", "v4.4.0-rc.1", "5.0", "<html>", "").forEach { version ->
            val error = assertThrows(IllegalArgumentException::class.java) {
                QBTorrentProtocol.fromServerVersion(version)
            }
            assertTrue(error.message.orEmpty().contains("4.4.0"))
        }
    }

    @Test
    fun requestPreservesEmptyCategoryAndPagination() {
        val query = QBTorrentListQuery(QBListParams(filter = "paused", category = "", sort = "name", reverse = true))
        assertEquals(
            mapOf(
                "filter" to "stopped",
                "category" to "",
                "sort" to "name",
                "reverse" to "true",
                "offset" to "20",
                "limit" to "21",
            ),
            query.requestParams(query.filterName(QBTorrentProtocol.V5), offset = 20, limit = 21),
        )
    }

    @Test
    fun cacheKeyDistinguishesFiltersAndSortOrder() {
        val default = QBListParams()
        assertEquals("", QBTorrentListQuery(default).cacheKey)
        val variants = listOf(
            default,
            default.copy(filter = "paused"),
            default.copy(category = ""),
            default.copy(tag = ""),
            default.copy(hashes = "hash"),
            default.copy(sort = "name"),
            default.copy(sort = "name", reverse = true),
            default.copy(category = "x:y", tag = "z"),
            default.copy(category = "x", tag = "y:z"),
        )
        assertEquals(variants.size, variants.map { QBTorrentListQuery(it).cacheKey }.toSet().size)
        assertNotEquals(
            QBTorrentListQuery(default.copy(category = "")).cacheKey,
            QBTorrentListQuery(default.copy(category = "-1:")).cacheKey,
        )
    }
}
