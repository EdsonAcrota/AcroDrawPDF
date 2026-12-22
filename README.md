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

## Web (GitHub Pages)

La carpeta `site/` se publica con el workflow `.github/workflows/pages.yml` en cada push a `main` que la cambie (o a mano desde **Actions → Publicar web → Run workflow**). En **Settings → Pages**, la fuente debe ser **GitHub Actions**.

La web (`site/app/`) son módulos de JavaScript sin compilación: `model.js` (reglas de datos compartidas con la app), `core.js` (sesión, sincronización y archivos), `project.js`, `viewer.js`, `ficha.js` (pantallas) y `report.js`/`reportpdf.js` (informes). Al cambiar algo hay que subir el número `?v=` en `site/app/index.html`. Pruebas: `node --test web-tests/*.test.mjs`.
