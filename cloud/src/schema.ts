import type { Pool, PoolClient } from "pg";

/**
 * Esquema del servidor. Una sola tabla genérica guarda las filas de todas las tablas de Room
 * como JSON: así una columna nueva en la app no obliga a migrar el servidor.
 *  - (user_id, tbl, id) identifica la fila; las tablas de clave compuesta usan "a:b" como id.
 *  - rev crece con cada escritura y permite pedir solo lo que cambió desde la última vez.
 */
export const MIGRATIONS: string[] = [
  `CREATE TABLE IF NOT EXISTS records (
     user_id    text   NOT NULL,
     tbl        text   NOT NULL,
     id         text   NOT NULL,
     data       jsonb  NOT NULL,
     updated_at bigint NOT NULL,
     deleted_at bigint,
     rev        bigint NOT NULL,
     PRIMARY KEY (user_id, tbl, id)
   )`,
  `CREATE SEQUENCE IF NOT EXISTS records_rev_seq`,
  `CREATE INDEX IF NOT EXISTS records_user_rev ON records (user_id, rev)`,
  `CREATE INDEX IF NOT EXISTS records_user_project ON records (user_id, tbl, (data->>'projectId'))`,
];

let ready: Promise<void> | null = null;

/** Aplica las migraciones pendientes una vez por arranque de la función. */
export function ensureSchema(pool: Pool): Promise<void> {
  ready ??= migrate(pool).catch((e) => {
    ready = null;
    throw e;
  });
  return ready;
}

async function migrate(pool: Pool): Promise<void> {
  const client: PoolClient = await pool.connect();
  try {
    await client.query("BEGIN");
    // Evita que dos arranques simultáneos migren a la vez.
    await client.query("SELECT pg_advisory_xact_lock(784512)");
    await client.query("CREATE TABLE IF NOT EXISTS schema_migrations (version int PRIMARY KEY, applied_at timestamptz NOT NULL DEFAULT now())");
    const { rows } = await client.query<{ v: number | null }>("SELECT max(version) AS v FROM schema_migrations");
    const current = rows[0]?.v ?? 0;
    for (let i = current; i < MIGRATIONS.length; i++) {
      await client.query(MIGRATIONS[i]);
      await client.query("INSERT INTO schema_migrations (version) VALUES ($1)", [i + 1]);
    }
    await client.query("COMMIT");
  } catch (e) {
    await client.query("ROLLBACK").catch(() => {});
    throw e;
  } finally {
    client.release();
  }
}

/** Solo para pruebas: olvida que el esquema ya se aplicó. */
export function resetSchemaCache(): void {
  ready = null;
}
