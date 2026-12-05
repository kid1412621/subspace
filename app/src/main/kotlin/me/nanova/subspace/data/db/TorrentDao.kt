package me.nanova.subspace.data.db

import androidx.paging.PagingSource
import androidx.room3.Dao
import androidx.room3.DaoReturnTypeConverters
import androidx.room3.Query
import androidx.room3.Upsert
import androidx.room3.paging.PagingSourceDaoReturnTypeConverter
import kotlinx.coroutines.flow.Flow
import me.nanova.subspace.data.db.entity.TorrentEntity

@Dao
@DaoReturnTypeConverters(PagingSourceDaoReturnTypeConverter::class)
interface TorrentDao {
    @Query("SELECT * FROM torrent WHERE account_id = :accountId")
    fun getAll(accountId: Long): Flow<List<TorrentEntity>>

    @Query(
        """
        SELECT torrent.*
        FROM torrent
        LEFT JOIN remote_keys ON remote_keys.torrent_id = torrent.id
            AND remote_keys.account_id = torrent.account_id
        WHERE torrent.account_id = :accountId AND COALESCE(remote_keys.list_key, '') = :listKey
        ORDER BY COALESCE(remote_keys.list_position, torrent.rowid), torrent.rowid
        """
    )
    fun pagingSource(accountId: Long, listKey: String): PagingSource<Int, TorrentEntity>

    @Upsert
    suspend fun insertAll(torrents: List<TorrentEntity>)

    @Query("DELETE FROM torrent WHERE account_id = :accountId")
    suspend fun clearAll(accountId: Long)
}
