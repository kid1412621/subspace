package me.nanova.subspace.domain.repo

import me.nanova.subspace.domain.model.Account

interface TransmissionServerCheck {
    suspend fun verify(account: Account)

    class UnsupportedVersion : IllegalStateException()
    class InvalidResponse : IllegalStateException()
}
