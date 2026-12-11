# AcroDrawPDF · nube (fase 5)

API que usan la app Android y la web para sincronizar datos y archivos. Corre en **Neon Functions**
(proyecto `misty-field-97983273`, rama `production`, región `aws-us-east-1`) sobre el plan Free.

| Pieza | Qué es |
| --- | --- |
| `neon.ts` | Declara el login (Managed Better Auth), el bucket privado `acrodrawfiles` y la función `api`. |
| `functions/api.ts` | Punto de entrada de la función. |
| `src/app.ts` | Rutas: `/health`, `/sync/push`, `/sync/pull`, `/files/upload`, `/files/download`. |
| `src/sync.ts` | Sincronización: gana el `updatedAt` más reciente; `rev` creciente para bajar solo lo nuevo. |
| `src/schema.ts` | Tabla `records` (una fila por fila de Room, en JSON). Se crea sola en el primer pedido. |

## Despliegue

Automático al mergear a `main` (workflow `.github/workflows/cloud.yml`), o a mano desde la pestaña
**Actions → Nube (API en Neon) → Run workflow**. Usa el secreto `NEON_API_KEY` del repositorio.
No hay claves en este código: Neon inyecta `DATABASE_URL`, `NEON_AUTH_*` y `AWS_*`.

## Pruebas locales

```sh
npm ci
TEST_DATABASE_URL=postgres://postgres@localhost:5432/test npm test
```
