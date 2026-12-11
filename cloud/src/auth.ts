import { createRemoteJWKSet, jwtVerify, type JWTVerifyGetKey } from "jose";

/** Verifica el JWT de Managed Better Auth (EdDSA, 15 minutos) y devuelve el id del usuario. */
export type Verifier = (token: string) => Promise<string>;

export function jwtVerifier(keys: JWTVerifyGetKey, authBaseUrl: string): Verifier {
  // iss y aud son el origen de la URL de Auth, no la URL completa.
  const origin = new URL(authBaseUrl).origin;
  return async (token) => {
    const { payload } = await jwtVerify(token, keys, { issuer: origin, audience: origin });
    if (!payload.sub) throw new Error("Token sin usuario");
    return payload.sub;
  };
}

export function neonVerifier(env: NodeJS.ProcessEnv = process.env): Verifier {
  const jwks = env.NEON_AUTH_JWKS_URL;
  const base = env.NEON_AUTH_BASE_URL;
  if (!jwks || !base) throw new Error("Faltan NEON_AUTH_JWKS_URL o NEON_AUTH_BASE_URL");
  return jwtVerifier(createRemoteJWKSet(new URL(jwks)), base);
}
