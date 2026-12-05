package me.nanova.subspace.data.api

import kotlinx.coroutines.runBlocking
import me.nanova.subspace.domain.model.Account
import me.nanova.subspace.domain.model.AccountType
import me.nanova.subspace.domain.repo.TransmissionServerCheck
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory

class TransmissionRpcServerCheckTest {
    @Test
    fun retriesTheSessionChallengeAndAcceptsTheMinimumServer() = runBlocking {
        val sessions = mutableListOf<String?>()
        val checker = checker { chain ->
            val request = chain.request()
            assertEquals("/proxy/transmission/rpc", request.url.encodedPath)
            assertEquals(Credentials.basic("tester", "example"), request.header("Authorization"))
            val payload = Buffer().also { request.body!!.writeTo(it) }.readUtf8()
            assertTrue(payload.contains("session_get"))
            assertTrue(payload.contains("rpc_version_semver"))
            val session = request.header("X-Transmission-Session-Id")
            sessions += session
            if (session == null) {
                reply(chain, 409, "").newBuilder()
                    .header("X-Transmission-Session-Id", "test-session")
                    .build()
            } else {
                reply(chain, 200, sessionResult("4.1.0 (test)", "6.0.0"))
            }
        }

        checker.verify(account.copy(url = "https://transmission.example/proxy", user = "tester", pass = "example"))
        assertEquals(listOf(null, "test-session"), sessions)
    }

    @Test
    fun rejectsLegacyRepliesAndEitherVersionBelowTheMinimum() {
        val responses = listOf(
            """{"result":"method name not recognized","arguments":{}}""",
            sessionResult("4.0.6", "6.0.0"),
            sessionResult("4.1.0", "5.3.0"),
        )
        for (body in responses) {
            val checker = checker { chain ->
                assertEquals("/custom/rpc", chain.request().url.encodedPath)
                assertNull(chain.request().header("Authorization"))
                reply(chain, 200, body)
            }
            assertThrows(TransmissionServerCheck.UnsupportedVersion::class.java) {
                runBlocking { checker.verify(account.copy(url = "https://transmission.example/custom/rpc")) }
            }
        }
    }

    @Test
    fun rejectsAChallengeWithNoSessionId() {
        val checker = checker { chain -> reply(chain, 409, "") }
        assertThrows(TransmissionServerCheck.InvalidResponse::class.java) {
            runBlocking { checker.verify(account) }
        }
    }

    private val account = Account(type = AccountType.TRANSMISSION, url = "https://transmission.example")

    private fun checker(interceptor: okhttp3.Interceptor): TransmissionRpcServerCheck {
        val retrofit = Retrofit.Builder()
            .baseUrl("https://transmission.example/")
            .client(OkHttpClient.Builder().addInterceptor(interceptor).build())
            .addConverterFactory(MoshiConverterFactory.create())
            .build()
        return TransmissionRpcServerCheck(retrofit.create(TransmissionRpcService::class.java))
    }

    private fun reply(chain: okhttp3.Interceptor.Chain, status: Int, body: String): Response =
        Response.Builder()
            .request(chain.request())
            .protocol(Protocol.HTTP_1_1)
            .code(status)
            .message("Test response")
            .body(body.toResponseBody("application/json".toMediaType()))
            .build()

    private fun sessionResult(version: String, rpc: String): String =
        """{"jsonrpc":"2.0","id":1,"result":{"version":"$version","rpc_version_semver":"$rpc"}}"""
}
