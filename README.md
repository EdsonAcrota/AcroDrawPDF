# AcroDrawPDF

App Android para anotar planos en PDF: pines numerados en cualquier página, con fotos, observaciones, estado, campos personalizados y mediciones. Exporta informe PDF y Excel.

- Plan de implementación: https://claude.ai/artifact/VvEYFqfHBnVAawtsBeWGqp
- Stack: Kotlin, Jetpack Compose (Material 3), Hilt, Room, PdfRenderer.
- `applicationId`: `com.acrodraw.pdf` · `minSdk` 26 · `targetSdk` 35

## Compilar

```bash
./gradlew assembleDebug
```

Cada push y pull request compila un APK de depuración en GitHub Actions (pestaña **Actions**, artefacto `app-debug`).
