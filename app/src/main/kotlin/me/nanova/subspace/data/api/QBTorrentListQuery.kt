package me.nanova.subspace.data.api

import me.nanova.subspace.domain.model.FilterState
import me.nanova.subspace.domain.model.QBListParams

internal class QBTorrentListQuery(private val params: QBListParams) {
    // Legacy cached pages have an empty key and are available in the default list.
    val cacheKey: String = if (params == QBListParams()) {
        ""
    } else {
        listOf(params.filter, params.category, params.tag, params.hashes, params.sort, params.reverse.toString())
            .joinToString(separator = "") { value ->
                if (value == null) "-1:" else "${value.length}:$value"
            }
    }

    val usesStoppedFilter: Boolean
        get() = params.filter == FilterState.paused.name

    fun filterName(protocol: QBTorrentProtocol): String =
        if (usesStoppedFilter) protocol.stoppedFilter else params.filter

    fun requestParams(filterName: String, offset: Int, limit: Int): Map<String, String> = buildMap {
        put("filter", filterName)
        params.category?.let { put("category", it) }
        params.tag?.let { put("tag", it) }
        params.hashes?.let { put("hashes", it) }
        params.sort?.let { put("sort", it) }
        put("reverse", params.reverse.toString())
        put("offset", offset.toString())
        put("limit", limit.toString())
    }
}
