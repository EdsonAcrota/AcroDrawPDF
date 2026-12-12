package com.acrodraw.pdf.data.cloud

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Respuesta HTTP mínima: código, cabeceras y cuerpo como texto. */
class HttpResponse(val code: Int, val headers: Map<String, List<String>>, val body: String) {
    val ok get() = code in 200..299
    fun json(): JSONObject = if (body.isBlank()) JSONObject() else JSONObject(body)
    fun header(name: String): String? = headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value?.firstOrNull()
    fun headerValues(name: String): List<String> = headers.entries.filter { it.key.equals(name, ignoreCase = true) }.flatMap { it.value }
}

/** Error de red o del servidor con un mensaje para mostrar. */
open class CloudException(message: String, val code: Int = 0) : IOException(message)

/** Neon Auth pide confirmar el correo con el código que envía por email antes de dejar entrar. */
class EmailNotVerifiedException(val email: String, val codeSent: Boolean) :
    CloudException("Confirma tu correo con el código que te enviamos.", 403)

/** Cliente HTTP sin dependencias extra (HttpURLConnection). Llamar solo fuera del hilo principal. */
object Http {
    fun request(
        method: String,
        url: String,
        body: String? = null,
        headers: Map<String, String> = emptyMap(),
        timeoutMs: Int = 30_000,
    ): HttpResponse {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = method
            conn.connectTimeout = timeoutMs
            conn.readTimeout = timeoutMs
            conn.instanceFollowRedirects = false
            conn.useCaches = false
            headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
            if (body != null) {
                conn.doOutput = true
                if (headers.keys.none { it.equals("Content-Type", true) }) conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.use { it.write(body.toByteArray()) }
            }
            val code = conn.responseCode
            val stream = if (code >= 400) conn.errorStream else conn.inputStream
            val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
            return HttpResponse(code, conn.headerFields.filterKeys { it != null }, text)
        } catch (e: IOException) {
            throw if (e is CloudException) e else CloudException("Sin conexión con la nube: ${e.message ?: e.javaClass.simpleName}")
        } finally {
            conn.disconnect()
        }
    }

    /** Sube bytes con PUT a una URL firmada. */
    fun putFile(url: String, file: java.io.File, contentType: String): Int {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "PUT"
            conn.doOutput = true
            conn.connectTimeout = 30_000
            conn.readTimeout = 120_000
            conn.setRequestProperty("Content-Type", contentType)
            conn.setFixedLengthStreamingMode(file.length())
            file.inputStream().use { input -> conn.outputStream.use { input.copyTo(it) } }
            return conn.responseCode
        } finally {
            conn.disconnect()
        }
    }

    /** Baja una URL firmada a un archivo. */
    fun download(url: String, target: java.io.File): Int {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 30_000
            conn.readTimeout = 120_000
            val code = conn.responseCode
            if (code in 200..299) {
                target.parentFile?.mkdirs()
                val tmp = java.io.File(target.path + ".part")
                conn.inputStream.use { input -> tmp.outputStream().use { input.copyTo(it) } }
                if (!tmp.renameTo(target)) { tmp.copyTo(target, overwrite = true); tmp.delete() }
            }
            return code
        } finally {
            conn.disconnect()
        }
    }
}
