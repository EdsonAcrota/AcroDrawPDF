import { GetObjectCommand, PutObjectCommand, S3Client } from "@aws-sdk/client-s3";
import { getSignedUrl } from "@aws-sdk/s3-request-presigner";

/** URLs firmadas para subir y bajar archivos directo al almacenamiento, sin pasar por la API. */
export interface FileSigner {
  upload(key: string, contentType: string): Promise<string>;
  download(key: string): Promise<string>;
  /** Lee el archivo para entregarlo a la web (el navegador no puede leer el bucket directo por CORS). */
  read(key: string): Promise<{ body: ReadableStream | null; contentType: string; size?: number } | null>;
  /** Guarda un archivo que sube la web (por el mismo motivo de CORS). */
  write(key: string, body: Uint8Array, contentType: string): Promise<void>;
}

/** Tamaño máximo de un archivo subido desde la web. */
export const MAX_WEB_UPLOAD = 25 * 1024 * 1024;

export const URL_TTL_SECONDS = 15 * 60;

/** Claves permitidas: letras, números, punto, guion, guion bajo y barras; sin "..". */
const KEY_RE = /^[A-Za-z0-9._\-/]{1,300}$/;

/** Cada usuario solo ve su propia carpeta: la clave real siempre empieza con su id. */
export function userKey(userId: string, key: string): string {
  if (!KEY_RE.test(key) || key.includes("..") || key.startsWith("/")) throw new Error("Clave de archivo inválida");
  return `${encodeURIComponent(userId)}/${key}`;
}

export function s3Signer(env: NodeJS.ProcessEnv = process.env): FileSigner {
  const bucket = env.FILES_BUCKET;
  if (!bucket) throw new Error("Falta FILES_BUCKET");
  const client = new S3Client({
    region: env.AWS_REGION,
    endpoint: env.AWS_ENDPOINT_URL_S3,
    credentials: { accessKeyId: env.AWS_ACCESS_KEY_ID!, secretAccessKey: env.AWS_SECRET_ACCESS_KEY! },
    forcePathStyle: true,
  });
  return {
    upload: (key, contentType) =>
      getSignedUrl(client, new PutObjectCommand({ Bucket: bucket, Key: key, ContentType: contentType }), { expiresIn: URL_TTL_SECONDS }),
    download: (key) => getSignedUrl(client, new GetObjectCommand({ Bucket: bucket, Key: key }), { expiresIn: URL_TTL_SECONDS }),
    write: async (key, body, contentType) => {
      await client.send(new PutObjectCommand({ Bucket: bucket, Key: key, Body: body, ContentType: contentType }));
    },
    read: async (key) => {
      try {
        const out = await client.send(new GetObjectCommand({ Bucket: bucket, Key: key }));
        return {
          body: (out.Body?.transformToWebStream() as ReadableStream | undefined) ?? null,
          contentType: out.ContentType ?? "application/octet-stream",
          size: out.ContentLength,
        };
      } catch (e) {
        const name = (e as { name?: string }).name;
        if (name === "NoSuchKey" || name === "NotFound") return null;
        throw e;
      }
    },
  };
}
