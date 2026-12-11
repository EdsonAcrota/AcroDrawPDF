package com.acrodraw.pdf.data.cloud

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import com.acrodraw.pdf.data.db.AcroDrawDatabase
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

/** Estado visible de la sincronización. */
data class SyncStatus(
    val running: Boolean = false,
    val lastSuccess: Long = 0,
    val lastError: String? = null,
    val pending: Int = 0,
)

/**
 * Sincroniza la base local (Room) con la API en Neon.
 *
 * Es genérica: lee las filas como columnas → JSON, sin conocer cada entidad, así que una
 * columna nueva en Room viaja sola. Primero sube lo pendiente (dirty = 1) y luego baja lo
 * que cambió en el servidor desde el último `rev`. Gana el `updatedAt` más reciente.
 */
@Singleton
class SyncEngine @Inject constructor(
    @ApplicationContext context: Context,
    private val room: AcroDrawDatabase,
    private val auth: AuthRepository,
    private val files: FileSync,
) {
    private val filesDir = context.filesDir
    private val prefs = context.getSharedPreferences("cloud_sync", Context.MODE_PRIVATE)
    private val mutex = Mutex()
    private val _status = MutableStateFlow(SyncStatus(lastSuccess = prefs.getLong(KEY_LAST, 0)))
    val status: StateFlow<SyncStatus> = _status.asStateFlow()

    /** Una pasada completa (subir y bajar). Devuelve false si falló; el error queda en [status]. */
    suspend fun syncNow(): Boolean = mutex.withLock {
        if (auth.account.value == null) return false
        val api = auth.apiUrl
        if (api.isBlank()) {
            _status.value = _status.value.copy(lastError = "Falta la dirección de la API")
            return false
        }
        _status.value = _status.value.copy(running = true, lastError = null)
        try {
            val fileResult = withContext(Dispatchers.IO) {
                pushAll(api)
                pullAll(api)
                files.run(api) { authHeaders() }
            }
            val now = System.currentTimeMillis()
            prefs.edit().putLong(KEY_LAST, now).apply()
            val warning = if (fileResult.failed > 0) "${fileResult.failed} archivos no se pudieron sincronizar; se reintentará." else null
            _status.value = SyncStatus(lastSuccess = now, pending = countPending(), lastError = warning)
            true
        } catch (e: Exception) {
            _status.value = _status.value.copy(running = false, lastError = e.message ?: e.javaClass.simpleName, pending = countPending())
            false
        }
    }

    /** Al cerrar sesión se olvida el marcador: otra cuenta empezará desde cero. */
    suspend fun forgetCursor() {
        prefs.edit().remove(KEY_CURSOR).apply()
        withContext(Dispatchers.IO) { files.forget() }
    }

    suspend fun refreshPending() {
        val n = withContext(Dispatchers.IO) { countPending() }
        _status.value = _status.value.copy(pending = n)
    }

    private val db: SupportSQLiteDatabase get() = room.openHelper.writableDatabase

    private fun countPending(): Int = SyncTables.ORDER.sumOf { t ->
        db.query("SELECT COUNT(*) FROM `$t` WHERE dirty = 1").use { if (it.moveToFirst()) it.getInt(0) else 0 }
    }

    // ------------------------------------------------------------------ subir

    private suspend fun pushAll(api: String) {
        val batch = mutableListOf<PendingRow>()
        for (table in SyncTables.ORDER) {
            val rows = db.query("SELECT * FROM `$table` WHERE dirty = 1").use { c ->
                buildList { while (c.moveToNext()) add(readRow(table, c)) }
            }
            for (r in rows) {
                batch += r
                if (batch.size == BATCH) { pushBatch(api, batch); batch.clear() }
            }
        }
        if (batch.isNotEmpty()) pushBatch(api, batch)
    }

    private suspend fun pushBatch(api: String, rows: List<PendingRow>) {
        val body = JSONObject().put("rows", JSONArray().apply { rows.forEach { put(it.toJson()) } })
        val res = Http.request("POST", "$api/sync/push", body.toString(), authHeaders())
        if (!res.ok) throw CloudException(apiError(res), res.code)
        val rejected = res.json().optJSONArray("rejected") ?: JSONArray()
        applyAsServer {
            // Limpia la marca solo si la fila no cambió mientras se subía.
            rows.forEach { r ->
                val (where, args) = SyncTables.where(r.table, r.data)
                db.execSQL("UPDATE `${r.table}` SET dirty = 0 WHERE $where AND updatedAt = ?", args + r.updatedAt)
            }
            // El servidor tenía una versión más nueva: esa reemplaza a la local.
            for (i in 0 until rejected.length()) applyServerRow(rejected.getJSONObject(i), force = true)
        }
    }

    private fun readRow(table: String, c: Cursor): PendingRow {
        val data = JSONObject()
        for (i in 0 until c.columnCount) {
            val name = c.getColumnName(i)
            if (name == "dirty") continue
            when (c.getType(i)) {
                Cursor.FIELD_TYPE_NULL -> data.put(name, JSONObject.NULL)
                Cursor.FIELD_TYPE_INTEGER -> data.put(name, c.getLong(i))
                Cursor.FIELD_TYPE_FLOAT -> data.put(name, c.getDouble(i))
                Cursor.FIELD_TYPE_STRING -> data.put(name, c.getString(i))
                else -> Unit // no hay BLOBs en el esquema
            }
        }
        return PendingRow(
            table = table,
            data = data,
            updatedAt = data.optLong("updatedAt", 0),
            deletedAt = if (data.isNull("deletedAt")) null else data.optLong("deletedAt"),
        )
    }

    // ------------------------------------------------------------------ bajar

    private suspend fun pullAll(api: String) {
        var since = prefs.getLong(KEY_CURSOR, 0)
        val rows = mutableListOf<JSONObject>()
        do {
            val res = Http.request("GET", "$api/sync/pull?since=$since", headers = authHeaders())
            if (!res.ok) throw CloudException(apiError(res), res.code)
            val json = res.json()
            val page = json.optJSONArray("rows") ?: JSONArray()
            for (i in 0 until page.length()) rows += page.getJSONObject(i)
            since = json.optLong("next", since)
            val more = json.optBoolean("more", false)
        } while (more)
        if (rows.isEmpty()) return
        // Padres antes que hijos; las claves foráneas se revisan al confirmar.
        rows.sortBy { SyncTables.ORDER.indexOf(it.optString("tbl")).let { i -> if (i < 0) Int.MAX_VALUE else i } }
        applyAsServer { rows.forEach { applyServerRow(it, force = false) } }
        prefs.edit().putLong(KEY_CURSOR, since).apply()
    }

    /** Escribe datos del servidor sin que los triggers los marquen como cambios locales. */
    private fun applyAsServer(block: () -> Unit) {
        room.runInTransaction(
            Runnable {
                db.execSQL("PRAGMA defer_foreign_keys = ON")
                db.execSQL("UPDATE sync_ctl SET applying = 1")
                try {
                    block()
                } finally {
                    db.execSQL("UPDATE sync_ctl SET applying = 0")
                }
            },
        )
    }

    private fun applyServerRow(row: JSONObject, force: Boolean) {
        val table = row.optString("tbl")
        if (table !in SyncTables.ORDER) return
        val data = row.optJSONObject("data") ?: return
        val updatedAt = row.optLong("updatedAt")
        val (where, args) = SyncTables.where(table, data)
        if (!force) {
            // Si aquí hay un cambio local más nuevo sin subir, se queda el local (se subirá después).
            db.query("SELECT dirty, updatedAt FROM `$table` WHERE $where", args).use { c ->
                if (c.moveToFirst() && c.getInt(0) == 1 && c.getLong(1) >= updatedAt) return
            }
        }
        val values = ContentValues()
        val columns = columnsOf(table)
        for (key in data.keys()) {
            if (key !in columns || key == "dirty") continue
            val raw = data.get(key)
            // Las rutas de archivos vienen del otro teléfono: se llevan a la carpeta de este.
            val v = if (raw is String && (key == "filePath" || key == "thumbnailPath")) FileSync.localize(filesDir, raw) else raw
            when (v) {
                JSONObject.NULL -> values.putNull(key)
                is Int -> values.put(key, v.toLong())
                is Long -> values.put(key, v)
                is Double -> values.put(key, v)
                is Boolean -> values.put(key, if (v) 1L else 0L)
                is String -> values.put(key, v)
                else -> values.put(key, v.toString())
            }
        }
        values.put("updatedAt", updatedAt)
        if (row.isNull("deletedAt")) values.putNull("deletedAt") else values.put("deletedAt", row.optLong("deletedAt"))
        values.put("dirty", 0)
        // UPDATE y si no existe INSERT: REPLACE borraría la fila y con ella a sus hijas en cascada.
        val changed = db.update(table, SQLiteDatabase.CONFLICT_NONE, values, where, args)
        if (changed == 0) db.insert(table, SQLiteDatabase.CONFLICT_IGNORE, values)
    }

    private val columnCache = mutableMapOf<String, Set<String>>()

    private fun columnsOf(table: String): Set<String> = columnCache.getOrPut(table) {
        db.query("PRAGMA table_info(`$table`)").use { c ->
            buildSet { while (c.moveToNext()) add(c.getString(c.getColumnIndexOrThrow("name"))) }
        }
    }

    private suspend fun authHeaders() = mapOf("Authorization" to "Bearer ${auth.token()}")

    private fun apiError(res: HttpResponse): String {
        val msg = runCatching { res.json().optString("error") }.getOrNull().orEmpty()
        return when (res.code) {
            401 -> "La sesión venció. Vuelve a iniciar sesión."
            404 -> "No se encontró la API. Revisa su dirección."
            else -> msg.ifBlank { "La nube respondió con el código ${res.code}." }
        }
    }

    private class PendingRow(val table: String, val data: JSONObject, val updatedAt: Long, val deletedAt: Long?) {
        fun toJson(): JSONObject = JSONObject()
            .put("tbl", table)
            .put("id", SyncTables.id(table, data))
            .put("data", data)
            .put("updatedAt", updatedAt)
            .put("deletedAt", deletedAt ?: JSONObject.NULL)
    }

    companion object {
        private const val BATCH = 200
        private const val KEY_CURSOR = "cursor"
        private const val KEY_LAST = "last_success"
    }
}

/** Tablas que se sincronizan, en orden padre → hijo, y sus claves primarias. */
object SyncTables {
    val ORDER = listOf(
        "projects", "specialties", "categories", "custom_fields", "people",
        "documents", "pages", "page_scales", "pins", "measurements", "annotations",
        "photos", "custom_field_values", "pin_events", "attachments",
    )

    private val KEYS = mapOf(
        "pages" to listOf("documentId", "pageIndex"),
        "page_scales" to listOf("documentId", "pageIndex"),
        "custom_field_values" to listOf("pinId", "fieldId"),
    )

    fun keys(table: String): List<String> = KEYS[table] ?: listOf("id")

    /** Id para el servidor: la clave primaria; si es compuesta, sus partes unidas con ":". */
    fun id(table: String, data: JSONObject): String = keys(table).joinToString(":") { data.opt(it)?.toString().orEmpty() }

    /** WHERE por clave primaria con sus argumentos. */
    fun where(table: String, data: JSONObject): Pair<String, Array<Any?>> {
        val keys = keys(table)
        return keys.joinToString(" AND ") { "`$it` = ?" } to keys.map { data.opt(it) }.toTypedArray()
    }
}
