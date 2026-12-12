package com.acrodraw.pdf.ui.account

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.acrodraw.pdf.data.cloud.AuthRepository
import com.acrodraw.pdf.data.cloud.SyncEngine
import com.acrodraw.pdf.data.cloud.SyncWorker
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class AccountViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val auth: AuthRepository,
    private val sync: SyncEngine,
) : ViewModel() {
    val account = auth.account
    val status = sync.status

    private val _busy = MutableStateFlow(false)
    val busy = _busy.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error = _error.asStateFlow()

    private val _apiUrl = MutableStateFlow(auth.apiUrl)
    val apiUrl = _apiUrl.asStateFlow()

    init {
        viewModelScope.launch { sync.refreshPending() }
    }

    fun signIn(email: String, password: String) = authenticate { auth.signIn(email, password) }

    fun signUp(name: String, email: String, password: String) = authenticate { auth.signUp(name, email, password) }

    private fun authenticate(action: suspend () -> Unit) {
        if (_busy.value) return
        viewModelScope.launch {
            _busy.value = true
            _error.value = null
            try {
                action()
                // Cuenta nueva o distinta en este teléfono: se baja todo desde el principio.
                sync.forgetCursor()
                SyncWorker.schedule(context)
                sync.syncNow()
            } catch (e: Exception) {
                _error.value = e.message
            } finally {
                _busy.value = false
            }
        }
    }

    fun syncNow() {
        viewModelScope.launch { sync.syncNow() }
    }

    fun setApiUrl(url: String) {
        auth.apiUrl = url
        _apiUrl.value = auth.apiUrl
    }

    fun signOut() {
        viewModelScope.launch {
            SyncWorker.cancel(context)
            auth.signOut()
            sync.forgetCursor()
        }
    }

    fun clearError() {
        _error.value = null
    }
}
