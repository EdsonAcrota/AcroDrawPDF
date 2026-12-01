package com.acrodraw.pdf.ui.sample

import com.acrodraw.pdf.data.db.PinPriority
import com.acrodraw.pdf.data.db.PinStatus

/** Datos de ejemplo para el prototipo de la fase 0. En la fase 1 se reemplazan por Room. */
data class SampleProject(
    val id: String,
    val name: String,
    val client: String,
    val documents: List<SampleDocument>,
) {
    val pins get() = documents.flatMap { it.pins }
}

data class SampleDocument(
    val id: String,
    val name: String,
    val pageCount: Int,
    val revision: String,
    val pins: List<SamplePin>,
)

data class SamplePin(
    val id: String,
    val number: Int,
    val page: Int,
    val x: Float,
    val y: Float,
    val title: String,
    val note: String,
    val status: PinStatus,
    val priority: PinPriority = PinPriority.MEDIUM,
    val photoCount: Int = 0,
    val customFields: Map<String, String> = emptyMap(),
)

object SampleData {
    private val planPins = listOf(
        SamplePin("p1", 1, 0, 0.22f, 0.28f, "Fisura en muro", "Fisura diagonal de 1,2 m en muro de albañilería, eje B-3.", PinStatus.OPEN, PinPriority.HIGH, 3, mapOf("Partida" to "Albañilería", "Contratista" to "Constructora Andes")),
        SamplePin("p2", 2, 0, 0.61f, 0.24f, "Falta tapa de registro", "Caja de registro sin tapa en pasadizo.", PinStatus.IN_PROGRESS, PinPriority.MEDIUM, 1, mapOf("Partida" to "Instalaciones sanitarias")),
        SamplePin("p3", 3, 0, 0.44f, 0.55f, "Humedad en losa", "Mancha de humedad bajo baño del piso superior.", PinStatus.OPEN, PinPriority.CRITICAL, 2),
        SamplePin("p4", 4, 0, 0.78f, 0.68f, "Tomacorriente suelto", "Tomacorriente doble sin fijar, dormitorio 2.", PinStatus.RESOLVED, PinPriority.LOW, 2, mapOf("Partida" to "Instalaciones eléctricas")),
        SamplePin("p5", 5, 0, 0.30f, 0.80f, "Contrazócalo despegado", "", PinStatus.DISMISSED, PinPriority.LOW, 0),
        SamplePin("p6", 6, 1, 0.50f, 0.40f, "Viga con cangrejera", "Cangrejera en fondo de viga V-102.", PinStatus.OPEN, PinPriority.HIGH, 4),
    )

    val projects = listOf(
        SampleProject(
            "pr1", "Edificio Los Álamos", "Inmobiliaria Sur",
            listOf(
                SampleDocument("d1", "Arquitectura - Planta típica", 2, "Rev. C", planPins),
                SampleDocument("d2", "Estructuras - Losa nivel 2", 1, "Rev. A", emptyList()),
            ),
        ),
        SampleProject(
            "pr2", "Colegio San Martín - Ampliación", "UGEL 03",
            listOf(SampleDocument("d3", "Pabellón B - Planta", 1, "Rev. B", planPins.take(3).map { it.copy(status = PinStatus.RESOLVED) })),
        ),
    )

    fun project(id: String) = projects.first { it.id == id }
    fun document(id: String) = projects.flatMap { it.documents }.first { it.id == id }
}
