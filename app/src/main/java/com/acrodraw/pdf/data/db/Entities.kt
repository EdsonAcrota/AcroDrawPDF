package com.acrodraw.pdf.data.db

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
)

@Entity(
    tableName = "documents",
    foreignKeys = [ForeignKey(ProjectEntity::class, ["id"], ["projectId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("projectId")],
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
)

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
)
