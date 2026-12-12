import { afterAll, beforeAll, beforeEach, describe, expect, it } from "vitest";
import { createLocalJWKSet, exportJWK, generateKeyPair, SignJWT } from "jose";
import { Pool } from "pg";
import { createApp } from "../src/app.js";
import { jwtVerifier } from "../src/auth.js";
import type { FileSigner } from "../src/files.js";
import { resetSchemaCache } from "../src/schema.js";

/**
 * Pruebas contra un Postgres real. En CI lo levanta GitHub Actions; en local:
 * TEST_DATABASE_URL=postgres://postgres@localhost:5433/test npm test
 */
const url = process.env.TEST_DATABASE_URL ?? "postgres://postgres@localhost:5432/test";
const AUTH = "https://ep-test.neonauth.us-east-1.aws.neon.tech/neondb/auth";
const ORIGIN = new URL(AUTH).origin;

let pool: Pool;
let app: ReturnType<typeof createApp>;
let sign: (sub: string, opts?: { iss?: string; exp?: string }) => Promise<string>;

const written: Record<string, { size: number; type: string }> = {};

beforeAll(async () => {
  pool = new Pool({ connectionString: url });
  const { publicKey, privateKey } = await generateKeyPair("EdDSA", { crv: "Ed25519" });
  const jwk = { ...(await exportJWK(publicKey)), kid: "k1", alg: "EdDSA" };
  sign = (sub, opts = {}) =>
    new SignJWT({})
      .setProtectedHeader({ alg: "EdDSA", kid: "k1" })
      .setSubject(sub)
      .setIssuer(opts.iss ?? ORIGIN)
      .setAudience(ORIGIN)
      .setIssuedAt()
      .setExpirationTime(opts.exp ?? "15m")
      .sign(privateKey);
  const files: FileSigner = {
    write: async (key, body, type) => {
      written[key] = { size: body.byteLength, type };
    },
    upload: async (key) => `https://files.test/put/${key}`,
    download: async (key) => `https://files.test/get/${key}`,
    read: async (key) =>
      key.endsWith("missing.jpg")
        ? null
        : { body: new Response(`contenido de ${key}`).body, contentType: "image/jpeg", size: undefined },
  };
  app = createApp({ pool, verify: jwtVerifier(createLocalJWKSet({ keys: [jwk] }), AUTH), files, allowedOrigins: ["https://edsonacrota.github.io"] });
});

beforeEach(async () => {
  await pool.query("DROP TABLE IF EXISTS records, schema_migrations; DROP SEQUENCE IF EXISTS records_rev_seq");
  resetSchemaCache();
});

afterAll(() => pool.end());

async function call(method: string, path: string, user: string | null, body?: unknown) {
  const headers: Record<string, string> = { "Content-Type": "application/json" };
  if (user) headers.Authorization = `Bearer ${await sign(user)}`;
  const res = await app.request(path, { method, headers, body: body === undefined ? undefined : JSON.stringify(body) });
  return { status: res.status, json: (await res.json()) as any };
}

const pin = (id: string, updatedAt: number, title = "t", deletedAt: number | null = null) => ({
  tbl: "pins", id, data: { id, title, documentId: "d1" }, updatedAt, deletedAt,
});

describe("auth", () => {
  it("health no pide login", async () => {
    expect((await call("GET", "/health", null)).status).toBe(200);
  });

  it("sin token responde 401", async () => {
    expect((await call("GET", "/sync/pull", null)).status).toBe(401);
  });

  it("rechaza un token de otro emisor", async () => {
    const token = await sign("u1", { iss: "https://otro.example" });
    const res = await app.request("/sync/pull", { headers: { Authorization: `Bearer ${token}` } });
    expect(res.status).toBe(401);
  });

  it("rechaza un token vencido", async () => {
    const token = await sign("u1", { exp: "-1m" });
    const res = await app.request("/sync/pull", { headers: { Authorization: `Bearer ${token}` } });
    expect(res.status).toBe(401);
  });
});

describe("sync", () => {
  it("sube y baja filas con rev creciente", async () => {
    const up = await call("POST", "/sync/push", "u1", { rows: [pin("a", 100), pin("b", 100)] });
    expect(up.json).toEqual({ accepted: 2, rejected: [] });
    const down = await call("GET", "/sync/pull?since=0", "u1");
    expect(down.json.rows.map((r: any) => r.id)).toEqual(["a", "b"]);
    expect(down.json.more).toBe(false);
    const again = await call("GET", `/sync/pull?since=${down.json.next}`, "u1");
    expect(again.json.rows).toEqual([]);
  });

  it("gana el cambio más reciente y devuelve la versión del servidor al perdedor", async () => {
    await call("POST", "/sync/push", "u1", { rows: [pin("a", 200, "nuevo")] });
    const old = await call("POST", "/sync/push", "u1", { rows: [pin("a", 150, "viejo")] });
    expect(old.json.accepted).toBe(0);
    expect(old.json.rejected[0].data.title).toBe("nuevo");
    const newer = await call("POST", "/sync/push", "u1", { rows: [pin("a", 300, "más nuevo")] });
    expect(newer.json.accepted).toBe(1);
  });

  it("el borrado lógico viaja como una fila más", async () => {
    await call("POST", "/sync/push", "u1", { rows: [pin("a", 100)] });
    const first = await call("GET", "/sync/pull?since=0", "u1");
    await call("POST", "/sync/push", "u1", { rows: [pin("a", 200, "t", 200)] });
    const down = await call("GET", `/sync/pull?since=${first.json.next}`, "u1");
    expect(down.json.rows).toHaveLength(1);
    expect(down.json.rows[0].deletedAt).toBe(200);
  });

  it("cada usuario ve solo sus datos", async () => {
    await call("POST", "/sync/push", "u1", { rows: [pin("a", 100)] });
    expect((await call("GET", "/sync/pull?since=0", "u2")).json.rows).toEqual([]);
  });

  it("valida lo que llega", async () => {
    expect((await call("POST", "/sync/push", "u1", { rows: [{ ...pin("a", 1), tbl: "usuarios" }] })).status).toBe(400);
    expect((await call("POST", "/sync/push", "u1", { rows: [{ ...pin("a", 1), updatedAt: "x" }] })).status).toBe(400);
    expect((await call("POST", "/sync/push", "u1", {})).status).toBe(400);
    expect((await call("GET", "/sync/pull?since=-1", "u1")).status).toBe(400);
  });

  it("pagina de a 500", async () => {
    const rows = Array.from({ length: 500 }, (_, i) => pin(`p${i}`, 1));
    await call("POST", "/sync/push", "u1", { rows });
    await call("POST", "/sync/push", "u1", { rows: [pin("extra", 1)] });
    const page = await call("GET", "/sync/pull?since=0", "u1");
    expect(page.json.rows).toHaveLength(500);
    expect(page.json.more).toBe(true);
    const rest = await call("GET", `/sync/pull?since=${page.json.next}`, "u1");
    expect(rest.json.rows.map((r: any) => r.id)).toEqual(["extra"]);
  });
});

describe("files", () => {
  it("firma claves dentro de la carpeta del usuario", async () => {
    const up = await call("POST", "/files/upload", "u1", { key: "photos/abc.jpg", contentType: "image/jpeg" });
    expect(up.json.url).toBe("https://files.test/put/u1/photos/abc.jpg");
    const down = await call("POST", "/files/download", "u1", { key: "photos/abc.jpg" });
    expect(down.json.url).toBe("https://files.test/get/u1/photos/abc.jpg");
  });

  it("entrega el archivo a la web con su tipo", async () => {
    const res = await app.request("/files/raw?key=photos/abc.jpg", { headers: { Authorization: `Bearer ${await sign("u1")}` } });
    expect(res.status).toBe(200);
    expect(res.headers.get("content-type")).toBe("image/jpeg");
    expect(await res.text()).toBe("contenido de u1/photos/abc.jpg");
    const missing = await app.request("/files/raw?key=photos/missing.jpg", { headers: { Authorization: `Bearer ${await sign("u1")}` } });
    expect(missing.status).toBe(404);
  });

  it("guarda archivos que sube la web", async () => {
    const res = await app.request("/files/raw?key=attachments/x.png", {
      method: "PUT",
      headers: { Authorization: `Bearer ${await sign("u1")}`, "Content-Type": "image/png" },
      body: new Uint8Array([1, 2, 3]),
    });
    expect(res.status).toBe(200);
    expect(written["u1/attachments/x.png"]).toEqual({ size: 3, type: "image/png" });
    const bad = await app.request("/files/raw?key=../u2/x.png", {
      method: "PUT",
      headers: { Authorization: `Bearer ${await sign("u1")}` },
      body: new Uint8Array([1]),
    });
    expect(bad.status).toBe(400);
  });

  it("no deja salir de la carpeta", async () => {
    expect((await call("POST", "/files/download", "u1", { key: "../u2/x.jpg" })).status).toBe(400);
    expect((await call("POST", "/files/download", "u1", { key: "/u2/x.jpg" })).status).toBe(400);
  });
});

describe("cors", () => {
  it("permite la web de GitHub Pages", async () => {
    const res = await app.request("/health", { headers: { Origin: "https://edsonacrota.github.io" } });
    expect(res.headers.get("access-control-allow-origin")).toBe("https://edsonacrota.github.io");
  });

  it("no permite otros sitios", async () => {
    const res = await app.request("/health", { headers: { Origin: "https://malo.example" } });
    expect(res.headers.get("access-control-allow-origin")).toBeNull();
  });
});
