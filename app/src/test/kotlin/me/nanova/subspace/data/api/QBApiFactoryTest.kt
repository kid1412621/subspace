package me.nanova.subspace.data.api

import com.squareup.moshi.Moshi
import kotlinx.coroutines.runBlocking
import me.nanova.subspace.domain.model.Account
import me.nanova.subspace.domain.model.AccountType
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Test

class QBApiFactoryTest {
    @Test
    fun accountClientsKeepTheirServerAndUseTheVersionedCommandPaths() = runBlocking {
        val requests = mutableListOf<String>()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val body = request.body as FormBody
            assertEquals("hashes", body.name(0))
            assertEquals("first|second", body.value(0))
            requests.add(request.url.toString())
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body("".toResponseBody())
                .build()
        }.build()
        val factory = QBApiFactory(Moshi.Builder().build(), http)
        val legacy = factory.create(Account(id = 1, url = "https://legacy.example/webui", type = AccountType.QBITTORENT))
        val modern = factory.create(Account(id = 2, url = "https://modern.example/", type = AccountType.QBITTORENT))

        legacy.setRunningState(QBTorrentProtocol.V4.startAction, "first|second").close()
        modern.setRunningState(QBTorrentProtocol.V5.stopAction, "first|second").close()
        legacy.setRunningState(QBTorrentProtocol.V4.stopAction, "first|second").close()
        modern.setRunningState(QBTorrentProtocol.V5.startAction, "first|second").close()

        assertEquals(
            listOf(
                "https://legacy.example/webui/api/v2/torrents/resume",
                "https://modern.example/api/v2/torrents/stop",
                "https://legacy.example/webui/api/v2/torrents/pause",
                "https://modern.example/api/v2/torrents/start",
            ),
            requests,
        )
    }
}
