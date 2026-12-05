package me.nanova.subspace.domain.usecase

import me.nanova.subspace.domain.model.Account
import me.nanova.subspace.domain.model.AccountType
import me.nanova.subspace.domain.model.QBServerVersion
import me.nanova.subspace.domain.repo.AccountRepo
import me.nanova.subspace.domain.repo.TorrentRepo
import me.nanova.subspace.domain.repo.TransmissionServerCheck
import javax.inject.Inject

class SaveAccountUseCase @Inject constructor(
    private val accountRepo: AccountRepo,
    private val torrentRepo: TorrentRepo,
    private val transmissionServerCheck: TransmissionServerCheck,
) {
    class TransmissionManagementUnavailable : IllegalStateException()

    suspend operator fun invoke(account: Account, isCreate: Boolean): Result<Long> {
        return runCatching {
            if (account.type == AccountType.TRANSMISSION) {
                transmissionServerCheck.verify(account)
                throw TransmissionManagementUnavailable()
            }

            val baseUrl = account.url.trimEnd('/')
            val cookie = torrentRepo.login(
                "$baseUrl/api/v2/auth/login",
                account.user,
                account.pass
            )

            val version = torrentRepo.appVersion("$baseUrl/api/v2/app/version", cookie)
            QBServerVersion.requireSupported(version)

            val acc4db = account.copy(version = version)

            if (isCreate) {
                accountRepo.save(acc4db)
            } else {
                accountRepo.update(acc4db)
            }
        }
    }
}
