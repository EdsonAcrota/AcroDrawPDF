import { attachDatabasePool } from "@neon/functions";
import { Pool } from "pg";
import { createApp } from "../src/app.js";
import { neonVerifier } from "../src/auth.js";
import { s3Signer } from "../src/files.js";

// Un solo pool por instancia de la función, como recomienda Neon.
const pool = new Pool({ connectionString: process.env.DATABASE_URL, max: 5 });
attachDatabasePool(pool);

export default createApp({
  pool,
  verify: neonVerifier(),
  files: s3Signer(),
  allowedOrigins: (process.env.ALLOWED_ORIGINS ?? "").split(",").map((s) => s.trim()).filter(Boolean),
});
