import { Hono } from "hono";
import { cors } from "hono/cors";
import { createMiddleware } from "hono/factory";
import type { Pool } from "pg";
import type { Verifier } from "./auth.js";
import { MAX_WEB_UPLOAD, userKey, type FileSigner } from "./files.js";
import { ensureSchema } from "./schema.js";
import { BadRequest, parseRows, pull, push } from "./sync.js";

export interface Deps {
  pool: Pool;
  verify: Verifier;
  files: FileSigner;
  allowedOrigins: string[];
}

type Env = { Variables: { userId: string } };

/**
 * API de AcroDrawPDF.
 *  GET  /health                 → sin login, para comprobar que está arriba
 *  POST /sync/push   {rows}     → sube cambios
 *  GET  /sync/pull?since=rev    → baja cambios
 *  POST /files/upload {key, contentType} → URL firmada para subir (PUT)
 *  POST /files/download {key}   → URL firmada para bajar (GET)
 *  GET  /files/raw?key=...      → el archivo mismo, para la web
 */
export function createApp(deps: Deps) {
  const app = new Hono<Env>();

  app.use(
    "*",
    cors({
      origin: (origin) => (deps.allowedOrigins.includes(origin) || /^http:\/\/localhost(:\d+)?$/.test(origin) ? origin : null),
      allowHeaders: ["Authorization", "Content-Type"],
      allowMethods: ["GET", "POST", "PUT", "OPTIONS"],
      maxAge: 86400,
    }),
  );

  app.get("/health", (c) => c.json({ ok: true }));

  const auth = createMiddleware<Env>(async (c, next) => {
    const header = c.req.header("Authorization") ?? "";
    const token = header.startsWith("Bearer ") ? header.slice(7) : "";
    if (!token) return c.json({ error: "Falta iniciar sesión" }, 401);
    try {
      c.set("userId", await deps.verify(token));
    } catch {
      return c.json({ error: "Sesión vencida o inválida" }, 401);
    }
    await ensureSchema(deps.pool);
    await next();
  });

  app.use("/sync/*", auth);
  app.use("/files/*", auth);

  app.post("/sync/push", async (c) => {
    const rows = parseRows(await c.req.json().catch(() => null));
    return c.json(await push(deps.pool, c.get("userId"), rows));
  });

  app.get("/sync/pull", async (c) => {
    const since = Number(c.req.query("since") ?? "0");
    if (!Number.isSafeInteger(since) || since < 0) throw new BadRequest("since inválido");
    return c.json(await pull(deps.pool, c.get("userId"), since));
  });

  app.post("/files/upload", async (c) => {
    const body = (await c.req.json().catch(() => null)) as { key?: string; contentType?: string } | null;
    if (!body?.key) throw new BadRequest("Falta key");
    const key = safeKey(c.get("userId"), body.key);
    return c.json({ url: await deps.files.upload(key, body.contentType || "application/octet-stream"), method: "PUT" });
  });

  app.post("/files/download", async (c) => {
    const body = (await c.req.json().catch(() => null)) as { key?: string } | null;
    if (!body?.key) throw new BadRequest("Falta key");
    return c.json({ url: await deps.files.download(safeKey(c.get("userId"), body.key)) });
  });

  app.get("/files/raw", async (c) => {
    const key = c.req.query("key");
    if (!key) throw new BadRequest("Falta key");
    const file = await deps.files.read(safeKey(c.get("userId"), key));
    if (!file?.body) return c.json({ error: "Archivo no encontrado" }, 404);
    const headers: Record<string, string> = { "Content-Type": file.contentType, "Cache-Control": "private, max-age=3600" };
    if (file.size != null) headers["Content-Length"] = String(file.size);
    return new Response(file.body, { headers });
  });

  app.put("/files/raw", async (c) => {
    const key = c.req.query("key");
    if (!key) throw new BadRequest("Falta key");
    const target = safeKey(c.get("userId"), key);
    const declared = Number(c.req.header("content-length") ?? "0");
    if (declared > MAX_WEB_UPLOAD) return c.json({ error: "Archivo demasiado grande (máximo 25 MB)" }, 413);
    const body = new Uint8Array(await c.req.arrayBuffer());
    if (body.byteLength === 0) throw new BadRequest("Archivo vacío");
    if (body.byteLength > MAX_WEB_UPLOAD) return c.json({ error: "Archivo demasiado grande (máximo 25 MB)" }, 413);
    await deps.files.write(target, body, c.req.header("content-type") || "application/octet-stream");
    return c.json({ ok: true, key });
  });

  app.onError((err, c) => {
    if (err instanceof BadRequest) return c.json({ error: err.message }, 400);
    console.error(err);
    return c.json({ error: "Error interno" }, 500);
  });

  return app;
}

function safeKey(userId: string, key: string): string {
  try {
    return userKey(userId, key);
  } catch (e) {
    throw new BadRequest((e as Error).message);
  }
}
