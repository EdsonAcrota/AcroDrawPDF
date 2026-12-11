import type { Pool } from "pg";

/** Tablas de la app que se pueden sincronizar (las mismas de Room). */
export const TABLES = new Set([
  "projects", "specialties", "documents", "pages", "categories", "pins", "photos",
  "custom_fields", "custom_field_values", "page_scales", "measurements",
  "people", "pin_events", "annotations", "attachments",
]);

export const MAX_PUSH = 500;
export const PULL_PAGE = 500;

export interface SyncRow {
  tbl: string;
  id: string;
  data: Record<string, unknown>;
  updatedAt: number;
  deletedAt: number | null;
}

export interface ServerRow extends SyncRow {
  rev: number;
}

export class BadRequest extends Error {}

/** Valida lo que manda la app; lanza BadRequest con un mensaje claro si algo no cuadra. */
export function parseRows(body: unknown): SyncRow[] {
  const rows = (body as { rows?: unknown })?.rows;
  if (!Array.isArray(rows)) throw new BadRequest("Falta la lista rows");
  if (rows.length > MAX_PUSH) throw new BadRequest(`Máximo ${MAX_PUSH} filas por envío`);
  return rows.map((r, i) => {
    const o = r as Partial<SyncRow>;
    if (typeof o?.tbl !== "string" || !TABLES.has(o.tbl)) throw new BadRequest(`Fila ${i}: tabla desconocida`);
    if (typeof o.id !== "string" || o.id.length === 0 || o.id.length > 200) throw new BadRequest(`Fila ${i}: id inválido`);
    if (o.data === null || typeof o.data !== "object" || Array.isArray(o.data)) throw new BadRequest(`Fila ${i}: data debe ser un objeto`);
    if (!Number.isSafeInteger(o.updatedAt)) throw new BadRequest(`Fila ${i}: updatedAt inválido`);
    if (o.deletedAt != null && !Number.isSafeInteger(o.deletedAt)) throw new BadRequest(`Fila ${i}: deletedAt inválido`);
    return { tbl: o.tbl, id: o.id, data: o.data, updatedAt: o.updatedAt as number, deletedAt: o.deletedAt ?? null };
  });
}

interface DbRow {
  tbl: string;
  id: string;
  data: Record<string, unknown>;
  updated_at: string;
  deleted_at: string | null;
  rev: string;
}

const toServerRow = (r: DbRow): ServerRow => ({
  tbl: r.tbl,
  id: r.id,
  data: r.data,
  updatedAt: Number(r.updated_at),
  deletedAt: r.deleted_at == null ? null : Number(r.deleted_at),
  rev: Number(r.rev),
});

/**
 * Sube cambios. Gana la versión con updatedAt más reciente (empate: se queda la del servidor).
 * Devuelve las filas que el servidor rechazó por ser más antiguas, con la versión que vale,
 * para que la app la guarde en lugar de la suya.
 */
export async function push(pool: Pool, userId: string, rows: SyncRow[]): Promise<{ accepted: number; rejected: ServerRow[] }> {
  const client = await pool.connect();
  try {
    await client.query("BEGIN");
    // Escrituras del mismo usuario en fila: los rev se confirman en orden y pull no se salta ninguno.
    await client.query("SELECT pg_advisory_xact_lock(hashtext($1))", [userId]);
    let accepted = 0;
    const rejected: ServerRow[] = [];
    for (const r of rows) {
      const res = await client.query(
        `INSERT INTO records (user_id, tbl, id, data, updated_at, deleted_at, rev)
         VALUES ($1, $2, $3, $4, $5, $6, nextval('records_rev_seq'))
         ON CONFLICT (user_id, tbl, id) DO UPDATE
           SET data = EXCLUDED.data, updated_at = EXCLUDED.updated_at,
               deleted_at = EXCLUDED.deleted_at, rev = nextval('records_rev_seq')
           WHERE records.updated_at < EXCLUDED.updated_at
         RETURNING rev`,
        [userId, r.tbl, r.id, JSON.stringify(r.data), r.updatedAt, r.deletedAt],
      );
      if (res.rowCount === 1) {
        accepted++;
      } else {
        const cur = await client.query<DbRow>(
          "SELECT tbl, id, data, updated_at, deleted_at, rev FROM records WHERE user_id = $1 AND tbl = $2 AND id = $3",
          [userId, r.tbl, r.id],
        );
        if (cur.rows[0]) rejected.push(toServerRow(cur.rows[0]));
      }
    }
    await client.query("COMMIT");
    return { accepted, rejected };
  } catch (e) {
    await client.query("ROLLBACK").catch(() => {});
    throw e;
  } finally {
    client.release();
  }
}

/** Baja lo que cambió después de [since], en orden de rev, de a [PULL_PAGE] filas. */
export async function pull(pool: Pool, userId: string, since: number, limit = PULL_PAGE): Promise<{ rows: ServerRow[]; next: number; more: boolean }> {
  const res = await pool.query<DbRow>(
    `SELECT tbl, id, data, updated_at, deleted_at, rev FROM records
     WHERE user_id = $1 AND rev > $2 ORDER BY rev LIMIT $3`,
    [userId, since, limit + 1],
  );
  const more = res.rows.length > limit;
  const rows = res.rows.slice(0, limit).map(toServerRow);
  return { rows, next: rows.length ? rows[rows.length - 1].rev : since, more };
}
