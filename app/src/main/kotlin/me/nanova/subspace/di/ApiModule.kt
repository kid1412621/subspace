package me.nanova.subspace.di

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import me.nanova.subspace.data.api.QBAuthService
import me.nanova.subspace.data.api.TransmissionRpcServerCheck
import me.nanova.subspace.data.api.TransmissionRpcService
import me.nanova.subspace.domain.repo.TransmissionServerCheck
import retrofit2.Retrofit
import javax.inject.Named

@Module
@InstallIn(SingletonComponent::class)
object ApiModule {

    @Provides
    fun provideQBAuthService(@Named("defaultRetrofit") retrofit: Retrofit): QBAuthService =
        retrofit.create(QBAuthService::class.java)

    @Provides
    fun provideTransmissionRpcService(@Named("defaultRetrofit") retrofit: Retrofit): TransmissionRpcService =
        retrofit.create(TransmissionRpcService::class.java)

    @Provides
    fun provideTransmissionServerCheck(check: TransmissionRpcServerCheck): TransmissionServerCheck = check
}
