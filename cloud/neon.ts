import { defineConfig } from "@neon/config/v1";

/**
 * Infraestructura de la fase 5 en Neon (proyecto misty-field-97983273, rama production).
 * `neon deploy` crea o actualiza todo lo declarado aquí. No hay secretos en este archivo:
 * Neon inyecta DATABASE_URL, NEON_AUTH_* y las credenciales AWS_* del almacenamiento.
 */
export default defineConfig({
  auth: true,
  buckets: {
    acrodrawfiles: { access: "private" },
  },
  functions: {
    api: {
      name: "AcroDrawPDF API",
      source: "./functions/api.ts",
      env: {
        FILES_BUCKET: "acrodrawfiles",
        ALLOWED_ORIGINS: "https://edsonacrota.github.io",
      },
    },
  },
});
