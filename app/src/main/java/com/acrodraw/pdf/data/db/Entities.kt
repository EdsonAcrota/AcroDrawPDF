package com.acrodraw.pdf.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

/** Identificadores UUID para poder sincronizar o combinar proyectos más adelante sin choques. */
fun newId(): String = UUID.randomUUID().toString()

@Entity(tableName = "projects")
data class ProjectEntity(
    @PrimaryKey val id: String = newId(),
    val name: String,
    val client: String = "",
    val description: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = createdAt,
    val archived: Boolean = false,
    /** Borrado lógico: la fila se oculta pero se conserva para sincronizar y restaurar. */
    val deletedAt: Long? = null,
    /** Tiene cambios locales que aún no se suben a la nube. */
    @ColumnInfo(defaultValue = "1") val dirty: Boolean = true,
)

/**
 * Carpeta de planos. En el primer nivel son las especialidades (Arquitectura, Estructuras…);
 * dentro pueden tener subcarpetas a cualquier profundidad (Bloque A, Bloque B…).
 */
@Entity(
    tableName = "specialties",
    foreignKeys = [ForeignKey(ProjectEntity::class, ["id"], ["projectId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("projectId"), Index("parentId")],
)
data class SpecialtyEntity(
    @PrimaryKey val id: String = newId(),
    val projectId: String,
    val name: String,
    val colorArgb: Long,
    val sortOrder: Int = 0,
    /** Carpeta madre; null = especialidad de primer nivel. */
    val parentId: String? = null,
    /** Último cambio local o remoto; sirve para resolver conflictos al sincronizar. */
    @ColumnInfo(defaultValue = "0") val updatedAt: Long = System.currentTimeMillis(),
    /** Borrado lógico: la fila se oculta pero se conserva para sincronizar y restaurar. */
    val deletedAt: Long? = null,
    /** Tiene cambios locales que aún no se suben a la nube. */
    @ColumnInfo(defaultValue = "1") val dirty: Boolean = true,
)

/** Especialidades que se crean con cada proyecto nuevo (nombre y color). */
val DEFAULT_SPECIALTIES = listOf(
    "Arquitectura" to 0xFF1F4E8CL,
    "Estructuras" to 0xFF8C3B1F,
    "Instalaciones sanitarias" to 0xFF1F7A8C,
    "Instalaciones eléctricas" to 0xFFC08A00,
    "Instalaciones mecánicas" to 0xFF5B4A8C,
)

/**
 * Un plano. Varios planos pueden compartir el mismo archivo PDF cuando se separan
 * sus hojas al importar: cada uno muestra [pageCount] páginas desde [firstPage].
 */
@Entity(
    tableName = "documents",
    foreignKeys = [ForeignKey(ProjectEntity::class, ["id"], ["projectId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("projectId"), Index("specialtyId")],
)
data class DocumentEntity(
    @PrimaryKey val id: String = newId(),
    val projectId: String,
    val name: String,
    /** Ruta del PDF copiado al almacenamiento privado de la app. */
    val filePath: String,
    val sha256: String,
    val pageCount: Int,
    val revision: String = "",
    val importedAt: Long = System.currentTimeMillis(),
    /** Primera página del archivo que pertenece a este plano (0 si es el PDF completo). */
    @ColumnInfo(defaultValue = "0") val firstPage: Int = 0,
    /** Especialidad; null = "Sin especialidad". Sin clave foránea para poder migrar sin recrear la tabla. */
    val specialtyId: String? = null,
    /** Último cambio local o remoto; sirve para resolver conflictos al sincronizar. */
    @ColumnInfo(defaultValue = "0") val updatedAt: Long = System.currentTimeMillis(),
    /** Borrado lógico: la fila se oculta pero se conserva para sincronizar y restaurar. */
    val deletedAt: Long? = null,
    /** Tiene cambios locales que aún no se suben a la nube. */
    @ColumnInfo(defaultValue = "1") val dirty: Boolean = true,
)

@Entity(
    tableName = "pages",
    primaryKeys = ["documentId", "pageIndex"],
    foreignKeys = [ForeignKey(DocumentEntity::class, ["id"], ["documentId"], onDelete = ForeignKey.CASCADE)],
)
data class PageEntity(
    val documentId: String,
    val pageIndex: Int,
    /** Tamaño de la página en puntos PDF (1/72 de pulgada). */
    val widthPt: Float,
    val heightPt: Float,
    val rotation: Int = 0,
    val label: String = "",
    /** Último cambio local o remoto; sirve para resolver conflictos al sincronizar. */
    @ColumnInfo(defaultValue = "0") val updatedAt: Long = System.currentTimeMillis(),
    /** Borrado lógico: la fila se oculta pero se conserva para sincronizar y restaurar. */
    val deletedAt: Long? = null,
    /** Tiene cambios locales que aún no se suben a la nube. */
    @ColumnInfo(defaultValue = "1") val dirty: Boolean = true,
)

@Entity(
    tableName = "categories",
    foreignKeys = [ForeignKey(ProjectEntity::class, ["id"], ["projectId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("projectId")],
)
data class CategoryEntity(
    @PrimaryKey val id: String = newId(),
    val projectId: String,
    val name: String,
    val colorArgb: Long,
    val icon: String = "",
    /** Último cambio local o remoto; sirve para resolver conflictos al sincronizar. */
    @ColumnInfo(defaultValue = "0") val updatedAt: Long = System.currentTimeMillis(),
    /** Borrado lógico: la fila se oculta pero se conserva para sincronizar y restaurar. */
    val deletedAt: Long? = null,
    /** Tiene cambios locales que aún no se suben a la nube. */
    @ColumnInfo(defaultValue = "1") val dirty: Boolean = true,
)

enum class PinStatus { OPEN, IN_PROGRESS, RESOLVED, DISMISSED }
enum class PinPriority { LOW, MEDIUM, HIGH, CRITICAL }

@Entity(
    tableName = "pins",
    foreignKeys = [
        ForeignKey(DocumentEntity::class, ["id"], ["documentId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(CategoryEntity::class, ["id"], ["categoryId"], onDelete = ForeignKey.SET_NULL),
    ],
    indices = [Index("documentId", "pageIndex"), Index("categoryId")],
)
data class PinEntity(
    @PrimaryKey val id: String = newId(),
    val documentId: String,
    val pageIndex: Int,
    /** Posición normalizada 0..1 respecto a la página sin rotar. */
    val x: Float,
    val y: Float,
    val number: Int,
    val title: String = "",
    val note: String = "",
    val categoryId: String? = null,
    val status: PinStatus = PinStatus.OPEN,
    val priority: PinPriority = PinPriority.MEDIUM,
    val assignee: String = "",
    val dueDate: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = createdAt,
    /** RFI (solicitud de información): la nota es la pregunta y se espera una respuesta. */
    @ColumnInfo(defaultValue = "0") val isRfi: Boolean = false,
    /** Correlativo de RFI en todo el proyecto (RFI-001…); se conserva aunque deje de ser RFI. */
    val rfiNumber: Int? = null,
    val answer: String? = null,
    val answeredBy: String? = null,
    val answeredAt: Long? = null,
    /** Borrado lógico: la fila se oculta pero se conserva para sincronizar y restaurar. */
    val deletedAt: Long? = null,
    /** Tiene cambios locales que aún no se suben a la nube. */
    @ColumnInfo(defaultValue = "1") val dirty: Boolean = true,
)

/** Código visible: "RFI-007" si es RFI, si no null. */
val PinEntity.rfiCode: String?
    get() = if (isRfi && rfiNumber != null) "RFI-" + rfiNumber.toString().padStart(3, '0') else null

/** Código visible de cualquier pin: "RFI-007" o "OBS-012" (correlativo automático del proyecto). */
val PinEntity.code: String
    get() = rfiCode ?: ("OBS-" + number.toString().padStart(3, '0'))

@Entity(
    tableName = "photos",
    foreignKeys = [ForeignKey(PinEntity::class, ["id"], ["pinId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("pinId")],
)
data class PhotoEntity(
    @PrimaryKey val id: String = newId(),
    val pinId: String,
    val filePath: String,
    val thumbnailPath: String,
    val caption: String = "",
    val takenAt: Long = System.currentTimeMillis(),
    val width: Int,
    val height: Int,
    val sortOrder: Int = 0,
    /** Último cambio local o remoto; sirve para resolver conflictos al sincronizar. */
    @ColumnInfo(defaultValue = "0") val updatedAt: Long = System.currentTimeMillis(),
    /** Borrado lógico: la fila se oculta pero se conserva para sincronizar y restaurar. */
    val deletedAt: Long? = null,
    /** Tiene cambios locales que aún no se suben a la nube. */
    @ColumnInfo(defaultValue = "1") val dirty: Boolean = true,
)

enum class FieldType { TEXT, NUMBER, DATE, CHOICE, BOOLEAN }

/** Campo adicional definido por el usuario para los pines de un proyecto. */
@Entity(
    tableName = "custom_fields",
    foreignKeys = [ForeignKey(ProjectEntity::class, ["id"], ["projectId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("projectId")],
)
data class CustomFieldEntity(
    @PrimaryKey val id: String = newId(),
    val projectId: String,
    val name: String,
    val type: FieldType,
    /** Opciones separadas por "\n" cuando el tipo es CHOICE. */
    val options: String = "",
    val sortOrder: Int = 0,
    /** Último cambio local o remoto; sirve para resolver conflictos al sincronizar. */
    @ColumnInfo(defaultValue = "0") val updatedAt: Long = System.currentTimeMillis(),
    /** Borrado lógico: la fila se oculta pero se conserva para sincronizar y restaurar. */
    val deletedAt: Long? = null,
    /** Tiene cambios locales que aún no se suben a la nube. */
    @ColumnInfo(defaultValue = "1") val dirty: Boolean = true,
)

@Entity(
    tableName = "custom_field_values",
    primaryKeys = ["pinId", "fieldId"],
    foreignKeys = [
        ForeignKey(PinEntity::class, ["id"], ["pinId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(CustomFieldEntity::class, ["id"], ["fieldId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("fieldId")],
)
data class CustomFieldValueEntity(
    val pinId: String,
    val fieldId: String,
    val value: String,
    /** Último cambio local o remoto; sirve para resolver conflictos al sincronizar. */
    @ColumnInfo(defaultValue = "0") val updatedAt: Long = System.currentTimeMillis(),
    /** Borrado lógico: la fila se oculta pero se conserva para sincronizar y restaurar. */
    val deletedAt: Long? = null,
    /** Tiene cambios locales que aún no se suben a la nube. */
    @ColumnInfo(defaultValue = "1") val dirty: Boolean = true,
)

enum class ScaleMethod { TWO_POINTS, RATIO }
enum class LengthUnit { MM, CM, M, IN, FT }

/** Escala calibrada de una página (idea tomada de la app n°2, reescrita). */
@Entity(
    tableName = "page_scales",
    primaryKeys = ["documentId", "pageIndex"],
    foreignKeys = [ForeignKey(DocumentEntity::class, ["id"], ["documentId"], onDelete = ForeignKey.CASCADE)],
)
data class PageScaleEntity(
    val documentId: String,
    val pageIndex: Int,
    val method: ScaleMethod,
    /** Metros reales por punto PDF. */
    val metersPerPoint: Double,
    val displayUnit: LengthUnit = LengthUnit.M,
    val ratioLabel: String = "",
    /** Último cambio local o remoto; sirve para resolver conflictos al sincronizar. */
    @ColumnInfo(defaultValue = "0") val updatedAt: Long = System.currentTimeMillis(),
    /** Borrado lógico: la fila se oculta pero se conserva para sincronizar y restaurar. */
    val deletedAt: Long? = null,
    /** Tiene cambios locales que aún no se suben a la nube. */
    @ColumnInfo(defaultValue = "1") val dirty: Boolean = true,
)

enum class MeasurementType { DISTANCE, POLYLINE, AREA }

@Entity(
    tableName = "measurements",
    foreignKeys = [
        ForeignKey(DocumentEntity::class, ["id"], ["documentId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(PinEntity::class, ["id"], ["pinId"], onDelete = ForeignKey.SET_NULL),
    ],
    indices = [Index("documentId", "pageIndex"), Index("pinId")],
)
data class MeasurementEntity(
    @PrimaryKey val id: String = newId(),
    val documentId: String,
    val pageIndex: Int,
    val type: MeasurementType,
    /** Puntos normalizados "x,y;x,y;..." */
    val points: String,
    val value: Double,
    val unit: LengthUnit,
    val label: String = "",
    val pinId: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    /** Último cambio local o remoto; sirve para resolver conflictos al sincronizar. */
    @ColumnInfo(defaultValue = "0") val updatedAt: Long = System.currentTimeMillis(),
    /** Borrado lógico: la fila se oculta pero se conserva para sincronizar y restaurar. */
    val deletedAt: Long? = null,
    /** Tiene cambios locales que aún no se suben a la nube. */
    @ColumnInfo(defaultValue = "1") val dirty: Boolean = true,
)

// ---------------------------------------------------------------- Catálogo de responsables

/**
 * Persona del proyecto: a quien se asigna una observación o quien responde una consulta.
 * [specialtyId] apunta a una especialidad de primer nivel (Arquitectura, Estructuras…).
 */
@Entity(
    tableName = "people",
    foreignKeys = [ForeignKey(ProjectEntity::class, ["id"], ["projectId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("projectId")],
)
data class PersonEntity(
    @PrimaryKey val id: String = newId(),
    val projectId: String,
    val name: String,
    val company: String = "",
    /** Cargo o rol: proyectista, supervisor, residente, contratista… */
    val role: String = "",
    val specialtyId: String? = null,
    val email: String = "",
    val phone: String = "",
    /** Último cambio local o remoto; sirve para resolver conflictos al sincronizar. */
    @ColumnInfo(defaultValue = "0") val updatedAt: Long = System.currentTimeMillis(),
    /** Borrado lógico: la fila se oculta pero se conserva para sincronizar y restaurar. */
    val deletedAt: Long? = null,
    /** Tiene cambios locales que aún no se suben a la nube. */
    @ColumnInfo(defaultValue = "1") val dirty: Boolean = true,
)

// ---------------------------------------------------------------- Historial de cada pin

enum class PinEventType {
    /** Cambio de estado. */
    STATUS,
    /** Cambio de responsable. */
    ASSIGNED,
    /** Subsanación: quien la realiza cuenta lo que hizo. */
    FIX,
    /** Respuesta a una consulta (RFI). */
    ANSWER,
    /** Comentario o seguimiento. */
    COMMENT,
}

@Entity(
    tableName = "pin_events",
    foreignKeys = [ForeignKey(PinEntity::class, ["id"], ["pinId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("pinId")],
)
data class PinEventEntity(
    @PrimaryKey val id: String = newId(),
    val pinId: String,
    val type: PinEventType,
    val text: String = "",
    /** Quién lo hizo (subsanación, respuesta, comentario). */
    val author: String = "",
    /** Estado en que quedó la observación con este evento, si cambió. */
    val status: PinStatus? = null,
    val createdAt: Long = System.currentTimeMillis(),
    /** Último cambio local o remoto; sirve para resolver conflictos al sincronizar. */
    @ColumnInfo(defaultValue = "0") val updatedAt: Long = System.currentTimeMillis(),
    /** Borrado lógico: la fila se oculta pero se conserva para sincronizar y restaurar. */
    val deletedAt: Long? = null,
    /** Tiene cambios locales que aún no se suben a la nube. */
    @ColumnInfo(defaultValue = "1") val dirty: Boolean = true,
)

// ---------------------------------------------------------------- Anotaciones sobre el plano

enum class AnnotationType { CLOUD, ARROW, RECT, TEXT, PEN }

/**
 * Dibujo libre sobre una página. Los puntos van normalizados 0..1 como en las mediciones:
 * nube, flecha y rectángulo usan dos (inicio y fin), el texto uno y el trazo los que haga falta.
 */
@Entity(
    tableName = "annotations",
    foreignKeys = [ForeignKey(DocumentEntity::class, ["id"], ["documentId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("documentId", "pageIndex")],
)
data class AnnotationEntity(
    @PrimaryKey val id: String = newId(),
    val documentId: String,
    val pageIndex: Int,
    val type: AnnotationType,
    val points: String,
    val text: String = "",
    val colorArgb: Long = 0xFFD93F3FL,
    /** Grosor relativo: 1 normal, 2 grueso. */
    val weight: Float = 1f,
    val createdAt: Long = System.currentTimeMillis(),
    /** Último cambio local o remoto; sirve para resolver conflictos al sincronizar. */
    @ColumnInfo(defaultValue = "0") val updatedAt: Long = System.currentTimeMillis(),
    /** Borrado lógico: la fila se oculta pero se conserva para sincronizar y restaurar. */
    val deletedAt: Long? = null,
    /** Tiene cambios locales que aún no se suben a la nube. */
    @ColumnInfo(defaultValue = "1") val dirty: Boolean = true,
)

/** Foto o archivo adjunto a un evento del historial (subsanación o comentario). */
@Entity(
    tableName = "attachments",
    foreignKeys = [ForeignKey(PinEventEntity::class, ["id"], ["eventId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("eventId"), Index("pinId")],
)
data class AttachmentEntity(
    @PrimaryKey val id: String = newId(),
    val eventId: String,
    /** Pin del evento, para leer los adjuntos de un pin de una sola vez. */
    val pinId: String,
    val isPhoto: Boolean,
    /** Nombre original del archivo, como lo verá quien lo reciba. */
    val name: String,
    val mime: String,
    val filePath: String,
    val thumbnailPath: String? = null,
    val width: Int = 0,
    val height: Int = 0,
    val sizeBytes: Long = 0,
    val createdAt: Long = System.currentTimeMillis(),
    /** Último cambio local o remoto; sirve para resolver conflictos al sincronizar. */
    @ColumnInfo(defaultValue = "0") val updatedAt: Long = System.currentTimeMillis(),
    /** Borrado lógico: la fila se oculta pero se conserva para sincronizar y restaurar. */
    val deletedAt: Long? = null,
    /** Tiene cambios locales que aún no se suben a la nube. */
    @ColumnInfo(defaultValue = "1") val dirty: Boolean = true,
)
