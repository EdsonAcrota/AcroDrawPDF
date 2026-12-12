package com.acrodraw.pdf.data.cloud

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

/** Cuenta conectada en este teléfono. */
data class CloudAccount(val email: String, val name: String)

/**
 * Inicio de sesión con Managed Better Auth (Neon Auth).
 *
 * Better Auth guarda la sesión en la cookie `__Secure-neon-auth.session_token` (dura 7 días y se renueva con el uso).
 * La app la guarda en su almacenamiento privado y la usa para pedir un JWT de 15 minutos,
 * que es lo que acepta la API. Ninguna contraseña se guarda en el teléfono.
 */
@Singleton
class AuthRepository @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val mutex = Mutex()
    private var jwt: String? = null
    private var jwtExp: Long = 0

    private val _account = MutableStateFlow(loadAccount())
    val account: StateFlow<CloudAccount?> = _account.asStateFlow()

    /** URL de la API; la de CloudConfig salvo que se haya escrito otra. */
    var apiUrl: String
        get() = prefs.getString(KEY_API, null)?.takeIf { it.isNotBlank() } ?: CloudConfig.DEFAULT_API_URL
        set(value) = prefs.edit().putString(KEY_API, value.trim().trimEnd('/')).apply()

    suspend fun signIn(email: String, password: String) = authenticate(
        "/sign-in/email",
        JSONObject().put("email", email.trim()).put("password", password),
    )

    suspend fun signUp(name: String, email: String, password: String) = authenticate(
        "/sign-up/email",
        JSONObject().put("name", name.trim().ifBlank { email.substringBefore('@') }).put("email", email.trim()).put("password", password),
    )

    private suspend fun authenticate(path: String, body: JSONObject) = withContext(Dispatchers.IO) {
        val email = body.optString("email")
        val res = Http.request("POST", CloudConfig.AUTH_URL + path, body.toString(), mapOf("Origin" to CloudConfig.NATIVE_ORIGIN))
        if (!res.ok && isNotVerified(res)) throw EmailNotVerifiedException(email, codeSent = false)
        if (!res.ok) throw CloudException(authError(res), res.code)
        val cookie = cookieOf(res)
        val user = runCatching { res.json().optJSONObject("user") }.getOrNull()
        if (path.startsWith("/sign-up") && (cookie == null || user?.optBoolean("emailVerified", true) == false)) {
            throw EmailNotVerifiedException(email, codeSent = true)
        }
        saveSession(cookie ?: throw CloudException("La nube no devolvió una sesión. Intenta otra vez."), user, email)
    }

    /** Pide otro código de verificación al correo. */
    suspend fun sendVerificationCode(email: String) = withContext(Dispatchers.IO) {
        val body = JSONObject().put("email", email.trim()).put("type", "email-verification")
        val res = Http.request("POST", CloudConfig.AUTH_URL + "/email-otp/send-verification-otp", body.toString(), mapOf("Origin" to CloudConfig.NATIVE_ORIGIN))
        if (!res.ok) throw CloudException(authError(res), res.code)
    }

    /** Confirma el correo con el código. Devuelve true si además quedó la sesión iniciada. */
    suspend fun verifyEmail(email: String, code: String): Boolean = withContext(Dispatchers.IO) {
        val body = JSONObject().put("email", email.trim()).put("otp", code.trim())
        val res = Http.request("POST", CloudConfig.AUTH_URL + "/email-otp/verify-email", body.toString(), mapOf("Origin" to CloudConfig.NATIVE_ORIGIN))
        if (!res.ok) {
            val msg = runCatching { res.json().optString("code") + " " + res.json().optString("message") }.getOrNull().orEmpty()
            throw CloudException(
                when {
                    msg.contains("EXPIRED", true) -> "El código venció. Pide uno nuevo."
                    msg.contains("TOO_MANY", true) -> "Demasiados intentos. Pide un código nuevo."
                    msg.contains("OTP", true) || res.code == 400 -> "El código no es correcto."
                    else -> authError(res)
                },
                res.code,
            )
        }
        val cookie = cookieOf(res) ?: return@withContext false
        saveSession(cookie, runCatching { res.json().optJSONObject("user") }.getOrNull(), email.trim())
        true
    }

    private fun cookieOf(res: HttpResponse): String? =
        sessionCookie(res) ?: runCatching { res.json().optString("token") }.getOrNull()?.takeIf { it.isNotBlank() && it != "null" }?.let { "$COOKIE_NAME=$it" }

    private fun isNotVerified(res: HttpResponse): Boolean =
        runCatching { res.json().optString("code") }.getOrNull().orEmpty().contains("EMAIL_NOT_VERIFIED", true)

    private suspend fun saveSession(cookie: String, user: JSONObject?, email: String) {
        val account = CloudAccount(user?.optString("email").orEmpty().ifBlank { email }, user?.optString("name").orEmpty())
        prefs.edit()
            .putString(KEY_COOKIE, cookie)
            .putString(KEY_EMAIL, account.email)
            .putString(KEY_NAME, account.name)
            .apply()
        mutex.withLock { jwt = null; jwtExp = 0 }
        _account.value = account
    }

    suspend fun signOut() = withContext(Dispatchers.IO) {
        val cookie = prefs.getString(KEY_COOKIE, null)
        if (cookie != null) {
            runCatching {
                Http.request("POST", CloudConfig.AUTH_URL + "/sign-out", "{}", mapOf("Origin" to CloudConfig.NATIVE_ORIGIN, "Cookie" to cookie))
            }
        }
        prefs.edit().remove(KEY_COOKIE).remove(KEY_EMAIL).remove(KEY_NAME).apply()
        mutex.withLock { jwt = null; jwtExp = 0 }
        _account.value = null
    }

    /** JWT vigente para la API; lo renueva si le queda menos de un minuto. */
    suspend fun token(): String = mutex.withLock {
        val now = System.currentTimeMillis() / 1000
        jwt?.takeIf { jwtExp - now > 60 }?.let { return it }
        val cookie = prefs.getString(KEY_COOKIE, null) ?: throw CloudException("Inicia sesión para sincronizar", 401)
        val fresh = withContext(Dispatchers.IO) { fetchJwt(cookie) }
        jwt = fresh
        jwtExp = expiry(fresh)
        fresh
    }

    private fun fetchJwt(cookie: String): String {
        val headers = mapOf("Origin" to CloudConfig.NATIVE_ORIGIN, "Cookie" to cookie)
        // Plugin JWT de Better Auth: GET /token → {"token": "..."}.
        val res = Http.request("GET", CloudConfig.AUTH_URL + "/token", headers = headers)
        rememberRenewedCookie(res)
        if (res.ok) res.json().optString("token").takeIf { it.isNotBlank() }?.let { return it }
        // Alternativa: GET /get-session devuelve el JWT en la cabecera set-auth-jwt.
        val session = Http.request("GET", CloudConfig.AUTH_URL + "/get-session", headers = headers)
        rememberRenewedCookie(session)
        session.header("set-auth-jwt")?.takeIf { it.isNotBlank() }?.let { return it }
        if (res.code == 401 || session.code == 401 || (session.ok && session.body.trim() == "null")) {
            prefs.edit().remove(KEY_COOKIE).apply()
            _account.value = null
            throw CloudException("La sesión venció. Vuelve a iniciar sesión.", 401)
        }
        throw CloudException("No se pudo obtener el permiso de la nube (código ${res.code}).", res.code)
    }

    /** Better Auth renueva la cookie de sesión cuando se usa; se guarda la nueva. */
    private fun rememberRenewedCookie(res: HttpResponse) {
        sessionCookie(res)?.let { prefs.edit().putString(KEY_COOKIE, it).apply() }
    }

    private fun loadAccount(): CloudAccount? {
        if (prefs.getString(KEY_COOKIE, null) == null) return null
        return CloudAccount(prefs.getString(KEY_EMAIL, "").orEmpty(), prefs.getString(KEY_NAME, "").orEmpty())
    }

    companion object {
        private const val PREFS = "cloud_session"
        private const val KEY_COOKIE = "cookie"
        private const val KEY_EMAIL = "email"
        private const val KEY_NAME = "name"
        private const val KEY_API = "api_url"
        const val COOKIE_NAME = "__Secure-neon-auth.session_token"

        /** Extrae "nombre=valor" de la cookie de sesión de las cabeceras Set-Cookie. */
        fun sessionCookie(res: HttpResponse): String? = res.headerValues("Set-Cookie")
            .map { it.substringBefore(';').trim() }
            .firstOrNull { it.substringBefore('=').endsWith("session_token") && it.substringAfter('=').isNotBlank() }

        /** Fecha de vencimiento (segundos) leída del JWT sin verificarlo: solo para saber cuándo renovarlo. */
        fun expiry(jwt: String): Long = runCatching {
            val payload = jwt.split('.')[1]
            val json = String(java.util.Base64.getUrlDecoder().decode(payload.trimEnd('=')))
            JSONObject(json).optLong("exp", 0)
        }.getOrDefault(0)

        private fun authError(res: HttpResponse): String {
            val msg = runCatching { res.json().optString("message").ifBlank { res.json().optString("code") } }.getOrNull().orEmpty()
            return when {
                res.code == 401 || msg.contains("Invalid email or password", true) -> "Correo o contraseña incorrectos."
                msg.contains("already exists", true) || msg.contains("USER_ALREADY_EXISTS", true) -> "Ya existe una cuenta con ese correo. Inicia sesión."
                msg.contains("Password too short", true) || msg.contains("PASSWORD_TOO_SHORT", true) -> "La contraseña debe tener al menos 8 caracteres."
                msg.contains("verif", true) -> "Revisa tu correo para verificar la cuenta y vuelve a intentar."
                msg.isNotBlank() -> "No se pudo entrar: $msg"
                else -> "No se pudo entrar (código ${res.code})."
            }
        }
    }
}
