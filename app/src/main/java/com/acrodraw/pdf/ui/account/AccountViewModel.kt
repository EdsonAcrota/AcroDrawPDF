package com.acrodraw.pdf.ui.account

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.acrodraw.pdf.data.cloud.AuthRepository
import com.acrodraw.pdf.data.cloud.EmailNotVerifiedException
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

    /** Correo que espera el código de verificación (null si no hay ninguno pendiente). */
    private val _verifying = MutableStateFlow<String?>(null)
    val verifying = _verifying.asStateFlow()

    private val _info = MutableStateFlow<String?>(null)
    val info = _info.asStateFlow()

    /** Se guarda solo en memoria para entrar justo después de confirmar el correo. */
    private var pendingPassword: String? = null

    init {
        viewModelScope.launch { sync.refreshPending() }
    }

    fun signIn(email: String, password: String) = authenticate(password) { auth.signIn(email, password) }

    fun signUp(name: String, email: String, password: String) = authenticate(password) { auth.signUp(name, email, password) }

    fun verify(code: String) {
        val email = _verifying.value ?: return
        authenticate(pendingPassword) {
            val signedIn = auth.verifyEmail(email, code)
            if (!signedIn) {
                val password = pendingPassword ?: throw IllegalStateException("Correo confirmado. Ahora inicia sesión.")
                auth.signIn(email, password)
            }
        }
    }

    fun resendCode() {
        val email = _verifying.value ?: return
        viewModelScope.launch {
            _error.value = null
            _info.value = null
            try {
                auth.sendVerificationCode(email)
                _info.value = "Te enviamos un código nuevo."
            } catch (e: Exception) {
                _error.value = e.message
            }
        }
    }

    fun cancelVerification() {
        _verifying.value = null
        pendingPassword = null
        _error.value = null
        _info.value = null
    }

    private fun authenticate(password: String?, action: suspend () -> Unit) {
        if (_busy.value) return
        viewModelScope.launch {
            _busy.value = true
            _error.value = null
            _info.value = null
            try {
                try {
                    action()
                } catch (e: EmailNotVerifiedException) {
                    pendingPassword = password
                    _verifying.value = e.email
                    if (!e.codeSent) {
                        auth.sendVerificationCode(e.email)
                        _info.value = "Te enviamos un código nuevo."
                    }
                    return@launch
                }
                _verifying.value = null
                pendingPassword = null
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
