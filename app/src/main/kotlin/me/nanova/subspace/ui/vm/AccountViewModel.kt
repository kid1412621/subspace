package me.nanova.subspace.ui.vm

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import me.nanova.subspace.R
import me.nanova.subspace.domain.model.Account
import me.nanova.subspace.domain.model.AccountType
import me.nanova.subspace.domain.repo.AccountRepo
import me.nanova.subspace.domain.repo.TransmissionServerCheck
import me.nanova.subspace.domain.usecase.SaveAccountUseCase
import javax.inject.Inject

@HiltViewModel
class AccountViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val accountRepo: AccountRepo,
    private val saveAccountUseCase: SaveAccountUseCase,
) : ViewModel() {

    val account = MutableStateFlow(Account(type = AccountType.QBITTORENT))
    val snackBarMessage = MutableStateFlow<String?>(null)
    val loading = MutableStateFlow(false)
    val submitted = MutableStateFlow(false)

    fun initData(accountId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            Log.d("AccountViewModel", "initData: $accountId")
            loading.update { true }
            try {
                val acc = accountRepo.get(accountId)
                account.update { acc ?: it }
            } catch (e: Exception) {
                Log.e("AccountViewModel", "Failed to load account $accountId", e)
                snackBarMessage.update { e.localizedMessage ?: "Failed to load account" }
            } finally {
                loading.update { false }
            }
        }
    }

    fun updateAccount(account: Account) {
        this.account.update { account }
    }

    fun saveAccount(account: Account, isCreate: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            loading.update { true }
            try {
                saveAccountUseCase(account, isCreate)
                    .onSuccess {
                        submitted.update { true }
                    }
                    .onFailure { ex ->
                        Log.e("[Account]", ex.message ?: "")
                        val message = when (ex) {
                            is TransmissionServerCheck.UnsupportedVersion ->
                                context.getString(R.string.transmission_server_unsupported)
                            is TransmissionServerCheck.InvalidResponse ->
                                context.getString(R.string.transmission_rpc_invalid_response)
                            is SaveAccountUseCase.TransmissionManagementUnavailable ->
                                context.getString(R.string.transmission_management_unavailable)
                            is UnsupportedOperationException, is IllegalStateException -> ex.message
                            else -> "Cannot connect to ${account.type} service due to: ${ex.message}"
                        }
                        snackBarMessage.update { message }
                    }
            } finally {
                loading.update { false }
            }
        }
    }

}
