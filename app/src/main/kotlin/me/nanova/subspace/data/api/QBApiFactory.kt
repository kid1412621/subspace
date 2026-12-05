package me.nanova.subspace.data.api

import com.squareup.moshi.Moshi
import me.nanova.subspace.domain.model.Account
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.converter.scalars.ScalarsConverterFactory
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class QBApiFactory @Inject constructor(
    private val moshi: Moshi,
    private val httpClient: OkHttpClient,
) {
    fun create(account: Account): QBApiService {
        val accountClient = httpClient.newBuilder().addInterceptor { chain ->
            val request = chain.request().newBuilder()
                .tag(Account::class.java, account)
                .build()
            chain.proceed(request)
        }.build()
        return Retrofit.Builder()
            .client(accountClient)
            .addConverterFactory(ScalarsConverterFactory.create())
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .baseUrl(account.url.trimEnd('/') + "/")
            .build()
            .create(QBApiService::class.java)
    }
}
