package com.acrodraw.pdf.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape
import com.acrodraw.pdf.data.db.PinPriority
import com.acrodraw.pdf.data.db.PinStatus

private val Blueprint = Color(0xFF1F4E8C)
private val BlueprintLight = Color(0xFFA9C7FF)
private val Safety = Color(0xFFF2994A)

private val LightColors = lightColorScheme(
    primary = Blueprint,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD6E3FF),
    onPrimaryContainer = Color(0xFF001B3E),
    secondary = Color(0xFF555F71),
    tertiary = Safety,
    onTertiary = Color.White,
    background = Color(0xFFF8F9FC),
    surface = Color(0xFFF8F9FC),
    surfaceContainerLow = Color(0xFFF1F3F8),
    surfaceContainer = Color(0xFFEBEEF4),
)

private val DarkColors = darkColorScheme(
    primary = BlueprintLight,
    onPrimary = Color(0xFF002F65),
    primaryContainer = Color(0xFF00458E),
    onPrimaryContainer = Color(0xFFD6E3FF),
    tertiary = Color(0xFFFFB77C),
    background = Color(0xFF111318),
    surface = Color(0xFF111318),
)

/** Colores de estado fijos (no dinámicos) para que un pin signifique lo mismo en cualquier tema. */
object StatusColors {
    fun of(status: PinStatus): Color = when (status) {
        PinStatus.OPEN -> Color(0xFFD93F3F)
        PinStatus.IN_PROGRESS -> Color(0xFFE59A1A)
        PinStatus.RESOLVED -> Color(0xFF2E9D5B)
        PinStatus.DISMISSED -> Color(0xFF7A808C)
    }
}

fun PinPriority.label(): String = when (this) {
    PinPriority.LOW -> "Baja"
    PinPriority.MEDIUM -> "Media"
    PinPriority.HIGH -> "Alta"
    PinPriority.CRITICAL -> "Crítica"
}

/** Para un RFI los estados se leen como el ciclo de una consulta. */
fun PinStatus.label(rfi: Boolean): String = if (!rfi) label() else when (this) {
    PinStatus.OPEN -> "Sin respuesta"
    PinStatus.IN_PROGRESS -> "En revisión"
    PinStatus.RESOLVED -> "Respondida"
    PinStatus.DISMISSED -> "Anulada"
}

fun com.acrodraw.pdf.data.db.PinEventType.label(rfi: Boolean = false): String = when (this) {
    com.acrodraw.pdf.data.db.PinEventType.STATUS -> "Cambio de estado"
    com.acrodraw.pdf.data.db.PinEventType.ASSIGNED -> if (rfi) "Asignada a" else "Asignada a"
    com.acrodraw.pdf.data.db.PinEventType.FIX -> "Subsanación"
    com.acrodraw.pdf.data.db.PinEventType.ANSWER -> "Respuesta"
    com.acrodraw.pdf.data.db.PinEventType.COMMENT -> "Comentario"
}

fun PinStatus.label(): String = when (this) {
    PinStatus.OPEN -> "Abierto"
    PinStatus.IN_PROGRESS -> "En proceso"
    PinStatus.RESOLVED -> "Resuelto"
    PinStatus.DISMISSED -> "Descartado"
}

private val AppTypography = Typography().let { base ->
    base.copy(
        headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.SemiBold),
        titleLarge = base.titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        labelLarge = base.labelLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.2.sp),
    )
}

private val AppShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
)

@Composable
fun AcroDrawTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val colors = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val ctx = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        }
        darkTheme -> DarkColors
        else -> LightColors
    }
    MaterialTheme(colorScheme = colors, typography = AppTypography, shapes = AppShapes, content = content)
}
