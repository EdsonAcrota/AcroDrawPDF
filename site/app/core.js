// Sesión, sincronización y archivos. Es la capa que en la app Android hacen AuthRepository, SyncEngine y FileSync.
// Login con Managed Better Auth de Neon; datos y archivos desde la API (cloud/).
import { ORDER, Store, rowFor, rowId } from "./model.js";

const cfg = window.ACRODRAW_CONFIG;

// ------------------------------------------------------------------ configuración de la API

const params = new URLSearchParams(location.search);
if (params.get("api")) localStorage.setItem("acrodraw.api", params.get("api").replace(/\/+$/, ""));
export const apiUrl = () => localStorage.getItem("acrodraw.api") || cfg.apiUrl;

// ------------------------------------------------------------------ sesión

// Token de sesión de Better Auth (solo mientras la pestaña está abierta) y JWT de 15 minutos.
let session = sessionStorage.getItem("acrodraw.session") || "";
let jwt = null;
let jwtExp = 0;

export async function signIn(email, password, name = null) {
  const signUp = name != null;
  const res = await fetch(`${cfg.authUrl}/${signUp ? "sign-up" : "sign-in"}/email`, {
    method: "POST",
    credentials: "include",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(signUp ? { name: name || email.split("@")[0], email, password } : { email, password }),
  });
  const body = await res.json().catch(() => ({}));
  if (!res.ok && (body.code || "").includes("EMAIL_NOT_VERIFIED")) throw new NeedsCode(email, password, false);
  if (!res.ok) throw new Error(authError(res.status, body, signUp));
  const token = body.token || res.headers.get("set-auth-token") || "";
  if (signUp && (!token || body.user?.emailVerified === false)) throw new NeedsCode(email, password, true);
  keepSession(token, body.user?.email || email);
}

function keepSession(token, email) {
  session = token || "";
  if (session) sessionStorage.setItem("acrodraw.session", session);
  localStorage.setItem("acrodraw.email", email);
  jwt = null;
}

/** Neon Auth pide confirmar el correo con el código que envía antes de dejar entrar. */
export class NeedsCode extends Error {
  constructor(email, password, sent) {
    super("NEEDS_CODE");
    Object.assign(this, { email, password, sent });
  }
}

export let pending = null; // { email, password } mientras se espera el código
export const setPending = (p) => (pending = p);

async function authPost(path, payload) {
  const res = await fetch(`${cfg.authUrl}${path}`, {
    method: "POST",
    credentials: "include",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(payload),
  });
  const body = await res.json().catch(() => ({}));
  return { res, body };
}

export async function sendCode(email) {
  const { res, body } = await authPost("/email-otp/send-verification-otp", { email, type: "email-verification" });
  if (!res.ok) throw new Error(body.message || `No se pudo enviar el código (${res.status}).`);
}

export async function verifyCode(code) {
  const { res, body } = await authPost("/email-otp/verify-email", { email: pending.email, otp: code });
  if (!res.ok) {
    const c = body.code || "";
    if (c.includes("INVALID_OTP") || c.includes("OTP_EXPIRED") || c.includes("TOO_MANY")) throw new Error(c.includes("EXPIRED") ? "El código venció. Pide uno nuevo." : c.includes("TOO_MANY") ? "Demasiados intentos. Pide un código nuevo." : "El código no es correcto.");
    throw new Error(body.message || `No se pudo verificar (${res.status}).`);
  }
  const token = body.token || res.headers.get("set-auth-token") || "";
  if (token) keepSession(token, pending.email);
  else await signIn(pending.email, pending.password);
  pending = null;
}

function authError(status, body, signUp) {
  const code = body.code || "";
  if (code === "USER_ALREADY_EXISTS" || code.includes("ALREADY_EXISTS")) return "Ya existe una cuenta con ese correo. Inicia sesión.";
  if (code.includes("PASSWORD_TOO_SHORT")) return "La contraseña es muy corta (mínimo 8 caracteres).";
  if (code.includes("INVALID_EMAIL")) return "El correo no es válido.";
  if (!signUp && status === 401) return "Correo o contraseña incorrectos.";
  return body.message || `No se pudo ${signUp ? "crear la cuenta" : "entrar"} (${status}).`;
}

export async function signOut() {
  await fetch(`${cfg.authUrl}/sign-out`, { method: "POST", credentials: "include", headers: authHeaders(), body: "{}" }).catch(() => {});
  sessionStorage.removeItem("acrodraw.session");
  localStorage.removeItem("acrodraw.email");
  session = "";
  jwt = null;
}

const authHeaders = () => (session ? { Authorization: `Bearer ${session}` } : {});

/** JWT vigente; usa la cookie de sesión y, si el navegador la bloquea, el token de sesión. */
export async function token() {
  if (jwt && jwtExp - Date.now() / 1000 > 60) return jwt;
  for (const headers of [{}, authHeaders()]) {
    const res = await fetch(`${cfg.authUrl}/token`, { credentials: "include", headers }).catch(() => null);
    if (res?.ok) {
      const body = await res.json().catch(() => ({}));
      if (body.token) return remember(body.token);
    }
    const s = await fetch(`${cfg.authUrl}/get-session`, { credentials: "include", headers }).catch(() => null);
    const header = s?.headers.get("set-auth-jwt");
    if (header) return remember(header);
    if (!session) break;
  }
  throw new Error("SESSION");
}

function remember(t) {
  jwt = t;
  try {
    jwtExp = JSON.parse(atob(t.split(".")[1].replace(/-/g, "+").replace(/_/g, "/"))).exp || 0;
  } catch {
    jwtExp = 0;
  }
  return t;
}

export async function api(path, init = {}) {
  const res = await fetch(`${apiUrl()}${path}`, { ...init, headers: { ...(init.headers || {}), Authorization: `Bearer ${await token()}` } });
  if (res.status === 401) throw new Error("SESSION");
  if (!res.ok) throw new Error((await res.json().catch(() => ({}))).error || `Error ${res.status}`);
  return res;
}

// ------------------------------------------------------------------ datos

export const store = new Store();
export const rows = (t) => store.rows(t);
export const get = (t, id) => store.get(t, id);
export const uuid = () =>
  crypto.randomUUID?.() ??
  "10000000-1000-4000-8000-100000000000".replace(/[018]/g, (c) => (c ^ (crypto.getRandomValues(new Uint8Array(1))[0] & (15 >> (c / 4)))).toString(16));

/** Avisos: "data" cuando cambian los datos, "sync" cuando cambia el estado de la nube, "session" si venció. */
export const bus = new EventTarget();
const emit = (name, detail) => bus.dispatchEvent(new CustomEvent(name, { detail }));

export const sync = { running: false, error: "", last: 0, get pending() { return queue.size; } };
let since = 0;
let pulling = null;

/** Baja lo que cambió en la nube desde la última vez. Lo que aún no se sube de aquí no se pisa. */
export function pull() {
  pulling ??= (async () => {
    let changed = false;
    try {
      for (;;) {
        const page = await (await api(`/sync/pull?since=${since}`)).json();
        for (const r of page.rows) {
          const mine = queue.get(`${r.tbl}|${r.id}`);
          if (mine ? mine.updatedAt >= r.updatedAt : store.updatedAt(r.tbl, r.id) >= r.updatedAt) continue;
          store.set(r);
          changed = true;
        }
        since = page.next;
        if (!page.more) break;
      }
      sync.last = Date.now();
      sync.error = "";
    } finally {
      pulling = null;
    }
    if (changed) emit("data", { remote: true });
    emit("sync");
    return changed;
  })();
  return pulling;
}

export function resetData() {
  store.clear();
  queue.clear();
  since = 0;
  sync.last = 0;
  sync.error = "";
}

// Cola de cambios por subir: se guarda solo, como en la app. Si la red falla, se reintenta.
const queue = new Map(); // "tabla|id" → fila
const touched = new Set(); // proyectos que cambiaron
let timer = null;
let flushing = null;
let failures = 0;

/** Aplica los cambios al instante en pantalla y los deja en cola para subirlos. */
export function commit(list, projectId = null) {
  for (const r of list) {
    store.set(r);
    queue.set(`${r.tbl}|${r.id}`, r);
  }
  // El proyecto sube en la lista de la app cuando algo suyo cambia.
  if (projectId) touched.add(projectId);
  if (list.length) emit("data", { remote: false });
  schedule(700);
}

function schedule(ms) {
  clearTimeout(timer);
  timer = setTimeout(() => flush().catch(() => {}), ms);
  emit("sync");
}

export function flush() {
  clearTimeout(timer);
  flushing ??= (async () => {
    for (const id of touched) {
      const p = get("projects", id);
      if (p && !queue.has(`projects|${id}`)) {
        const r = rowFor("projects", p);
        store.set(r);
        queue.set(`projects|${id}`, r);
      }
    }
    touched.clear();
    const all = [...queue.values()].sort((a, b) => ORDER.indexOf(a.tbl) - ORDER.indexOf(b.tbl));
    if (!all.length) return;
    sync.running = true;
    emit("sync");
    let replaced = false;
    try {
      for (let i = 0; i < all.length; i += 200) {
        const batch = all.slice(i, i + 200);
        const res = await api("/sync/push", { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ rows: batch }) });
        const { rejected = [] } = await res.json();
        // Sale de la cola solo si no cambió mientras se subía.
        for (const r of batch) if (queue.get(`${r.tbl}|${r.id}`) === r) queue.delete(`${r.tbl}|${r.id}`);
        // El servidor tenía una versión más nueva (por ejemplo, del celular): esa gana.
        for (const r of rejected) {
          if (queue.has(`${r.tbl}|${r.id}`)) continue;
          store.set(r);
          replaced = true;
        }
      }
      failures = 0;
      sync.error = "";
      sync.last = Date.now();
    } catch (e) {
      failures++;
      sync.error = e.message === "SESSION" ? "La sesión venció. Vuelve a entrar." : `No se pudo guardar en la nube: ${e.message}`;
      if (e.message === "SESSION") emit("session");
      throw e;
    } finally {
      sync.running = false;
      flushing = null;
      if (queue.size) schedule(failures ? Math.min(60_000, 3000 * 2 ** (failures - 1)) : 300);
      emit("sync");
      if (replaced) emit("data", { remote: true });
    }
  })();
  return flushing;
}

/** Antes de dar un correlativo se mira si el celular ya usó ese número (sin esperar más de 3 s). */
export const refreshBeforeNumbering = () => Promise.race([pull().catch(() => {}), new Promise((ok) => setTimeout(ok, 3000))]);

addEventListener("beforeunload", (ev) => {
  if (!queue.size) return;
  flush().catch(() => {});
  ev.preventDefault();
});
document.addEventListener("visibilitychange", () => {
  if (document.hidden) return void (queue.size && flush().catch(() => {}));
  // Al volver a la pestaña se traen los cambios del celular (sin consultar a cada rato, para no gastar el plan gratis).
  if (sync.last && Date.now() - sync.last > 60_000) pull().catch(() => {});
});

// ------------------------------------------------------------------ archivos

export const MAX_UPLOAD = 25 * 1024 * 1024;

/** Misma clave que usa la app: ruta dentro de la carpeta privada, con caracteres seguros. */
export function storageKey(path) {
  const i = path.indexOf("/files/");
  const rel = i < 0 ? path : path.slice(i + "/files/".length);
  return [...rel].map((ch) => (/[A-Za-z0-9._\-/]/.test(ch) ? ch : "_")).join("");
}

// Los archivos nunca cambian de contenido: lo bajado se guarda en el navegador y no se vuelve a pedir.
const CACHE = "acrodraw-archivos";
const cacheUrl = (key) => `${location.origin}/__archivos/${key}`;
const openCache = () => (window.caches ? caches.open(CACHE).catch(() => null) : Promise.resolve(null));
export const clearFiles = () => {
  blobs.clear();
  return window.caches ? caches.delete(CACHE).catch(() => {}) : Promise.resolve();
};

export async function cached(key, make) {
  const c = await openCache();
  const hit = await c?.match(cacheUrl(key));
  if (hit) return hit.blob();
  const blob = await make();
  await c?.put(cacheUrl(key), new Response(blob)).catch(() => {});
  return blob;
}

const blobs = new Map(); // clave → Promise<Blob>
export function fileBlob(path) {
  const key = storageKey(path);
  if (!blobs.has(key)) {
    const p = cached(key, async () => (await api(`/files/raw?key=${encodeURIComponent(key)}`)).blob());
    p.catch(() => blobs.delete(key)); // puede que el celular aún no lo suba: se vuelve a intentar
    blobs.set(key, p);
  }
  return blobs.get(key);
}

const urls = new Map();
export async function fileUrl(path) {
  const key = storageKey(path);
  const blob = await fileBlob(path);
  if (!urls.has(key)) urls.set(key, URL.createObjectURL(blob));
  return urls.get(key);
}

export async function upload(path, blob, type) {
  if (blob.size > MAX_UPLOAD) throw new Error("pesa más de 25 MB; súbelo desde la app del celular");
  await api(`/files/raw?key=${encodeURIComponent(storageKey(path))}`, { method: "PUT", headers: { "Content-Type": type }, body: blob });
  blobs.set(storageKey(path), Promise.resolve(blob));
}

const toJpeg = (source, w, h, side, quality) => {
  const k = Math.min(1, side / Math.max(w, h));
  const c = document.createElement("canvas");
  c.width = Math.max(1, Math.round(w * k));
  c.height = Math.max(1, Math.round(h * k));
  c.getContext("2d").drawImage(source, 0, 0, c.width, c.height);
  return new Promise((ok, fail) => c.toBlob((b) => (b ? ok({ blob: b, width: c.width, height: c.height }) : fail(new Error("no se pudo convertir"))), "image/jpeg", quality));
};

/** Reduce la foto a 2560 px con su miniatura de 320 px (como la app) y la sube dentro de [folder]. */
export async function uploadImage(file, folder) {
  let bmp;
  try {
    bmp = await createImageBitmap(file); // ya viene enderezada según EXIF
  } catch {
    throw new Error("el navegador no puede leer este formato de foto");
  }
  const full = await toJpeg(bmp, bmp.width, bmp.height, 2560, 0.85);
  const thumb = await toJpeg(bmp, bmp.width, bmp.height, 320, 0.8);
  bmp.close();
  const id = uuid();
  const filePath = `/files/${folder}/${id}.jpg`;
  const thumbnailPath = `/files/${folder}/thumbs/${id}.jpg`;
  await Promise.all([upload(filePath, full.blob, "image/jpeg"), upload(thumbnailPath, thumb.blob, "image/jpeg")]);
  return { id, filePath, thumbnailPath, width: full.width, height: full.height, sizeBytes: full.blob.size };
}

export { rowFor, rowId };
