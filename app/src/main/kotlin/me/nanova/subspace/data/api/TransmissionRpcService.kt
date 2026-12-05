package me.nanova.subspace.data.api

import javax.inject.Inject
import me.nanova.subspace.domain.model.Account
import me.nanova.subspace.domain.repo.TransmissionServerCheck
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import retrofit2.HttpException
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Url

private const val SESSION_HEADER = "X-Transmission-Session-Id"
private const val MINIMUM_SERVER_MINOR = 1
private const val MINIMUM_RPC_MAJOR = 6

interface TransmissionRpcService {
    @POST
    suspend fun call(
        @Url url: HttpUrl,
        @Header("Authorization") authorization: String?,
        @Header(SESSION_HEADER) sessionId: String?,
        @Body request: Map<String, @JvmSuppressWildcards Any>,
    ): Response<Map<String, Any>>
}

class TransmissionRpcServerCheck @Inject constructor(
    private val service: TransmissionRpcService,
) : TransmissionServerCheck {
    override suspend fun verify(account: Account) {
        val url = rpcUrl(account.url)
        val authorization = if (account.user.isNotEmpty() || account.pass.isNotEmpty()) {
            Credentials.basic(account.user, account.pass)
        } else {
            null
        }
        val request = mapOf(
            "jsonrpc" to "2.0",
            "id" to 1,
            "method" to "session_get",
            "params" to mapOf("fields" to listOf("version", "rpc_version_semver")),
        )
        var response = service.call(url, authorization, null, request)
        if (response.code() == 409) {
            response.errorBody()?.close()
            val session = response.headers()[SESSION_HEADER]?.takeIf { it.isNotBlank() }
                ?: throw TransmissionServerCheck.InvalidResponse()
            response = service.call(url, authorization, session, request)
        }
        if (!response.isSuccessful) {
            response.errorBody()?.close()
            throw HttpException(response)
        }

        val body = response.body() ?: throw TransmissionServerCheck.InvalidResponse()
        // Earlier daemons answer with a string result in the legacy RPC envelope.
        if (body["jsonrpc"] == null && body["result"] is String) {
            throw TransmissionServerCheck.UnsupportedVersion()
        }
        if (body["jsonrpc"] != "2.0" || (body["id"] as? Number)?.toDouble() != 1.0 || "error" in body) {
            throw TransmissionServerCheck.InvalidResponse()
        }
        val result = body["result"] as? Map<*, *> ?: throw TransmissionServerCheck.InvalidResponse()
        val serverVersion = readVersion(result["version"], releaseVersionPattern)
        val rpcVersion = readVersion(result["rpc_version_semver"], rpcVersionPattern)
        if (serverVersion.first < 4 ||
            (serverVersion.first == 4 && serverVersion.second < MINIMUM_SERVER_MINOR) ||
            rpcVersion.first < MINIMUM_RPC_MAJOR
        ) {
            throw TransmissionServerCheck.UnsupportedVersion()
        }
    }

    private fun readVersion(value: Any?, pattern: Regex): Pair<Int, Int> {
        val match = (value as? String)?.trim()?.let(pattern::matchEntire)
            ?: throw TransmissionServerCheck.InvalidResponse()
        val major = match.groupValues[1].toIntOrNull() ?: throw TransmissionServerCheck.InvalidResponse()
        val minor = match.groupValues[2].toIntOrNull() ?: throw TransmissionServerCheck.InvalidResponse()
        return major to minor
    }

    private fun rpcUrl(value: String): HttpUrl {
        val base = value.trim().toHttpUrl()
        val path = base.encodedPath.trimEnd('/')
        val rpcPath = when {
            path.endsWith("/rpc") -> path
            path.endsWith("/transmission") -> "$path/rpc"
            else -> "$path/transmission/rpc"
        }
        return base.newBuilder().encodedPath(rpcPath).build()
    }

    private companion object {
        val releaseVersionPattern = Regex("""v?(\d+)\.(\d+)\.\d+(?:[-+][\w.-]+)?(?:\s+\(.*\))?""")
        val rpcVersionPattern = Regex("""(\d+)\.(\d+)\.\d+""")
    }
}
