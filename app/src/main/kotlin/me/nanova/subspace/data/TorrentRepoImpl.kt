package me.nanova.subspace.data

import android.content.Context
import android.net.Uri
import androidx.paging.ExperimentalPagingApi
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.map
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import me.nanova.subspace.data.api.QBApiFactory
import me.nanova.subspace.data.api.QBApiService
import me.nanova.subspace.data.api.QBAuthService
import me.nanova.subspace.data.api.QBTorrentListQuery
import me.nanova.subspace.data.api.QBTorrentProtocol
import me.nanova.subspace.data.api.dto.toDomain
import me.nanova.subspace.data.db.AppDatabase
import me.nanova.subspace.data.db.TorrentDao
import me.nanova.subspace.data.db.entity.toDomain
import me.nanova.subspace.domain.model.Account
import me.nanova.subspace.domain.model.AddTorrentParams
import me.nanova.subspace.domain.model.FilePriority
import me.nanova.subspace.domain.model.QBCategories
import me.nanova.subspace.domain.model.QBListParams
import me.nanova.subspace.domain.model.QBServerVersion
import me.nanova.subspace.domain.model.ServerTransferInfo
import me.nanova.subspace.domain.model.Torrent
import me.nanova.subspace.domain.model.TorrentFile
import me.nanova.subspace.domain.model.TorrentPeer
import me.nanova.subspace.domain.model.TorrentProperties
import me.nanova.subspace.domain.model.TorrentTracker
import me.nanova.subspace.domain.repo.AccountRepo
import me.nanova.subspace.domain.repo.TorrentRepo
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okio.BufferedSink
import okio.source
import java.io.File
import java.io.IOException
import javax.inject.Inject

class TorrentRepoImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: AppDatabase,
    private val torrentDao: TorrentDao,
    private val apiFactory: QBApiFactory,
    private val accountRepo: AccountRepo,
    private val authService: QBAuthService,
) : TorrentRepo {

    override suspend fun login(url: String, username: String, password: String): String {
        val res = authService.login(url, username, password)
        res.body()?.close()
        res.errorBody()?.close()
        if (!res.isSuccessful) {
            if (res.code() == 401 || res.code() == 403) {
                throw RuntimeException("Wrong username or password.")
            }
            if (res.code() == 404) {
                throw IOException(
                    "qBittorrent Web API not found at this URL. Check the URL and use qBittorrent ${QBServerVersion.MINIMUM} or later."
                )
            }
            throw IOException("Cannot connect to qBittorrent service (HTTP ${res.code()}).")
        }
        val cookie = res.headers()["Set-Cookie"]
        if (cookie.isNullOrBlank()) {
            throw RuntimeException("Failed to retrieve cookie.")
        }
        return cookie
    }

    override suspend fun appVersion(url: String, cookie: String) =
        authService.appVersion(url, cookie).trim().removePrefix("v")

    private suspend fun activeApi(): QBApiService =
        apiFactory.create(checkNotNull(accountRepo.currentAccount.first()) { "No account found" })

    override suspend fun apiVersion() = activeApi().apiVersion()

    companion object {
        const val PAGE_SIZE = 20
    }

    @OptIn(ExperimentalPagingApi::class)
    override fun torrents(account: Account, filter: QBListParams): Flow<PagingData<Torrent>> {
        val listQuery = QBTorrentListQuery(filter)
        return Pager(
            config = PagingConfig(
                pageSize = PAGE_SIZE,
                prefetchDistance = 1,
                enablePlaceholders = true,
            ),
            remoteMediator = TorrentRemoteMediator(
                account.id,
                listQuery,
                database,
                apiFactory.create(account),
            ),
            pagingSourceFactory = {
                torrentDao.pagingSource(account.id, listQuery.cacheKey)
            }
        ).flow.map { pagingData ->
            pagingData.map { entity -> entity.toDomain(account.type) }
        }
    }

    override fun categories(): Flow<QBCategories> {
        return flow {
            emit(activeApi().categories() ?: emptyMap())
        }
    }

    override fun tags(): Flow<List<String>> {
        return flow {
            emit(activeApi().tags())
        }
    }

    override suspend fun stop(torrents: List<String>) {
        setRunning(torrents, running = false)
    }

    override suspend fun start(torrents: List<String>) {
        setRunning(torrents, running = true)
    }

    private suspend fun setRunning(torrents: List<String>, running: Boolean) {
        val api = activeApi()
        val protocol = QBTorrentProtocol.fromServerVersion(api.appVersion())
        val action = if (running) protocol.startAction else protocol.stopAction
        api.setRunningState(action, torrents.joinToString("|")).close()
    }

    override suspend fun addTorrent(params: AddTorrentParams) {
        val uri = params.fileUri?.let(Uri::parse)
        if (uri == null) {
            submitTorrent(params)
            return
        }
        require(uri.scheme == "content")
        withContext(Dispatchers.IO) {
            val file = File.createTempFile("import-", ".torrent", context.cacheDir)
            try {
                val input = try {
                    context.contentResolver.openInputStream(uri)
                } catch (e: SecurityException) {
                    throw IOException("Unable to read the torrent file.", e)
                } ?: throw IOException("Unable to open the torrent file.")
                input.use { source -> file.outputStream().use { source.copyTo(it) } }
                val upload = object : RequestBody() {
                    override fun contentType() = "application/x-bittorrent".toMediaType()
                    override fun contentLength() = file.length()
                    override fun isOneShot() = true

                    override fun writeTo(sink: BufferedSink) {
                        file.source().use { sink.writeAll(it) }
                    }
                }
                submitTorrent(params, upload)
            } finally {
                file.delete()
            }
        }
    }

    private suspend fun submitTorrent(params: AddTorrentParams, upload: RequestBody? = null) {
        val body = MultipartBody.Builder().setType(MultipartBody.FORM).apply {
            if (upload == null) {
                addFormDataPart("urls", params.urls)
            } else {
                addFormDataPart("torrents", "import.torrent", upload)
            }
            params.savepath?.let { addFormDataPart("savepath", it) }
            params.category?.let { addFormDataPart("category", it) }
            params.tags?.let { addFormDataPart("tags", it) }
            addFormDataPart("stopped", params.paused.toString())
            addFormDataPart("paused", params.paused.toString())
            addFormDataPart("sequentialDownload", params.sequentialDownload.toString())
            addFormDataPart("firstLastPiecePrio", params.firstLastPiecePriority.toString())
        }.build()
        val response = activeApi().addTorrent(body).use { it.string() }
        if (response.trim().startsWith("Fails", ignoreCase = true)) {
            throw IOException("Server rejected the torrent.")
        }
    }

    override suspend fun delete(torrents: List<String>, deleteFiles: Boolean) {
        activeApi().delete(torrents.joinToString("|"), deleteFiles)
    }

    override suspend fun recheck(torrents: List<String>) {
        activeApi().recheck(torrents.joinToString("|"))
    }

    override suspend fun getTorrentProperties(hash: String): TorrentProperties {
        val service = activeApi()
        val properties = service.properties(hash).toDomain()
        val torrent = service.list(mapOf("hashes" to hash)).firstOrNull()
            ?: throw IOException("Torrent not found")
        return properties.copy(progress = torrent.progress)
    }

    override suspend fun getTorrentFiles(hash: String): List<TorrentFile> {
        return activeApi().files(hash).mapIndexed { index, file -> file.toDomain(index) }
    }

    override suspend fun setFilePriority(hash: String, fileIds: List<Int>, priority: FilePriority) {
        activeApi().setFilePriority(hash, fileIds.joinToString("|"), priority.value)
    }

    override suspend fun getTorrentTrackers(hash: String): List<TorrentTracker> {
        return activeApi().trackers(hash).map { it.toDomain() }
    }

    override suspend fun getTorrentPeers(hash: String): List<TorrentPeer> {
        val response = activeApi().peers(hash)
        return response.peers?.map { (key, dto) ->
            val fallbackIp = key.substringBeforeLast(":", key).removeSurrounding("[", "]")
            val fallbackPort = key.substringAfterLast(":", "").toIntOrNull() ?: 0
            dto.toDomain(fallbackIp, fallbackPort)
        } ?: emptyList()
    }

    override suspend fun reannounce(torrents: List<String>) {
        activeApi().reannounce(torrents.joinToString("|"))
    }

    override suspend fun getTransferInfo(): ServerTransferInfo {
        val service = activeApi()
        val info = service.transferInfo()
        val altMode = try {
            service.speedLimitsMode() == 1
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
        return info.toDomain(altMode)
    }

    override suspend fun toggleSpeedLimitsMode() {
        activeApi().toggleSpeedLimitsMode()
    }
}
