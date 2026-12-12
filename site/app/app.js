// AcroDrawPDF web: consulta (solo lectura) de los mismos proyectos que la app del celular.
// Login con Managed Better Auth de Neon; datos y archivos desde la API (cloud/).
import * as pdfjs from "https://cdn.jsdelivr.net/npm/pdfjs-dist@4.10.38/build/pdf.min.mjs";

pdfjs.GlobalWorkerOptions.workerSrc = "https://cdn.jsdelivr.net/npm/pdfjs-dist@4.10.38/build/pdf.worker.min.mjs";

const cfg = window.ACRODRAW_CONFIG;
const $ = (id) => document.getElementById(id);
const STATUS = { OPEN: "Abierta", IN_PROGRESS: "En proceso", RESOLVED: "Resuelta", DISMISSED: "Descartada" };
const PRIORITY = { LOW: "baja", MEDIUM: "media", HIGH: "alta", CRITICAL: "crítica" };

// ------------------------------------------------------------------ configuración de la API

const params = new URLSearchParams(location.search);
if (params.get("api")) localStorage.setItem("acrodraw.api", params.get("api").replace(/\/+$/, ""));
const apiUrl = () => localStorage.getItem("acrodraw.api") || cfg.apiUrl;

// ------------------------------------------------------------------ sesión

// Token de sesión de Better Auth (solo mientras la pestaña está abierta) y JWT de 15 minutos.
let session = sessionStorage.getItem("acrodraw.session") || "";
let jwt = null;
let jwtExp = 0;

async function signIn(email, password, name = null) {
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
class NeedsCode extends Error {
  constructor(email, password, sent) {
    super("NEEDS_CODE");
    Object.assign(this, { email, password, sent });
  }
}

let pending = null; // { email, password } mientras se espera el código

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

async function sendCode(email) {
  const { res, body } = await authPost("/email-otp/send-verification-otp", { email, type: "email-verification" });
  if (!res.ok) throw new Error(body.message || `No se pudo enviar el código (${res.status}).`);
}

async function verifyCode(code) {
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

function askCode(e) {
  pending = { email: e.email, password: e.password };
  $("verify-email").textContent = e.email;
  $("verify-error").textContent = "";
  $("verify-info").textContent = "";
  $("code").value = "";
  show("verify");
  if (!e.sent) sendCode(e.email).then(() => ($("verify-info").textContent = "Te enviamos un código nuevo.")).catch((err) => ($("verify-error").textContent = err.message));
  $("code").focus();
}

function authError(status, body, signUp) {
  const code = body.code || "";
  if (code === "USER_ALREADY_EXISTS" || code.includes("ALREADY_EXISTS")) return "Ya existe una cuenta con ese correo. Inicia sesión.";
  if (code.includes("PASSWORD_TOO_SHORT")) return "La contraseña es muy corta (mínimo 8 caracteres).";
  if (code.includes("INVALID_EMAIL")) return "El correo no es válido.";
  if (!signUp && status === 401) return "Correo o contraseña incorrectos.";
  return body.message || `No se pudo ${signUp ? "crear la cuenta" : "entrar"} (${status}).`;
}

let signUpMode = false;
function setMode(signUp) {
  signUpMode = signUp;
  $("login-title").textContent = signUp ? "Crear cuenta" : "Entrar";
  $("login-hint").textContent = signUp ? "Después podrás entrar con esta cuenta también en la app del celular." : "Usa la misma cuenta que en la app del celular.";
  $("name-row").hidden = !signUp;
  $("password").autocomplete = signUp ? "new-password" : "current-password";
  $("password").minLength = signUp ? 8 : 0;
  $("login-submit").textContent = signUp ? "Crear cuenta" : "Iniciar sesión";
  $("mode-text").textContent = signUp ? "¿Ya tienes cuenta?" : "¿No tienes cuenta?";
  $("mode-toggle").textContent = signUp ? "Iniciar sesión" : "Crear cuenta";
  $("login-error").textContent = "";
}

async function signOut() {
  await fetch(`${cfg.authUrl}/sign-out`, { method: "POST", credentials: "include", headers: authHeaders(), body: "{}" }).catch(() => {});
  sessionStorage.removeItem("acrodraw.session");
  localStorage.removeItem("acrodraw.email");
  session = "";
  jwt = null;
}

const authHeaders = () => (session ? { Authorization: `Bearer ${session}` } : {});

/** JWT vigente; usa la cookie de sesión y, si el navegador la bloquea, el token de sesión. */
async function token() {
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

async function api(path, init = {}) {
  const res = await fetch(`${apiUrl()}${path}`, { ...init, headers: { ...(init.headers || {}), Authorization: `Bearer ${await token()}` } });
  if (res.status === 401) throw new Error("SESSION");
  if (!res.ok) throw new Error((await res.json().catch(() => ({}))).error || `Error ${res.status}`);
  return res;
}

// ------------------------------------------------------------------ datos

/** Tablas en memoria: nombre → Map(id → fila). Solo filas sin borrar. */
let db = {};

async function loadAll() {
  $("status").textContent = "Cargando…";
  const tables = {};
  let since = 0;
  for (;;) {
    const page = await (await api(`/sync/pull?since=${since}`)).json();
    for (const r of page.rows) {
      (tables[r.tbl] ??= new Map());
      if (r.deletedAt == null) tables[r.tbl].set(r.id, r.data);
      else tables[r.tbl].delete(r.id);
    }
    since = page.next;
    if (!page.more) break;
  }
  db = tables;
  const n = (t) => db[t]?.size ?? 0;
  $("status").textContent = `${n("projects")} proyectos · ${n("documents")} planos · ${n("pins")} observaciones · actualizado ${new Date().toLocaleTimeString()}`;
}

const rows = (t) => [...(db[t]?.values() ?? [])];
const code = (p) => (p.isRfi && p.rfiNumber ? `RFI-${String(p.rfiNumber).padStart(3, "0")}` : `OBS-${String(p.number).padStart(3, "0")}`);

/** Misma clave que usa la app: ruta dentro de la carpeta privada, con caracteres seguros. */
function storageKey(path) {
  const i = path.indexOf("/files/");
  const rel = i < 0 ? path : path.slice(i + "/files/".length);
  return [...rel].map((ch) => (/[A-Za-z0-9._\-/]/.test(ch) ? ch : "_")).join("");
}

const blobCache = new Map();
async function fileUrl(path) {
  const key = storageKey(path);
  if (!blobCache.has(key)) {
    blobCache.set(key, api(`/files/raw?key=${encodeURIComponent(key)}`).then((r) => r.blob()).then((b) => URL.createObjectURL(b)));
  }
  return blobCache.get(key);
}

// ------------------------------------------------------------------ vistas

function el(tag, attrs = {}, ...children) {
  const e = document.createElement(tag);
  for (const [k, v] of Object.entries(attrs)) {
    if (k === "class") e.className = v;
    else if (k.startsWith("on")) e.addEventListener(k.slice(2), v);
    else if (v != null) e.setAttribute(k, v);
  }
  for (const c of children.flat()) if (c != null) e.append(c instanceof Node ? c : document.createTextNode(String(c)));
  return e;
}

function show(id) {
  for (const s of ["login", "verify", "setup", "workspace"]) $(s).hidden = s !== id;
  const inside = id === "workspace";
  $("logout").hidden = !inside;
  $("refresh").hidden = !inside;
  $("who").textContent = inside ? localStorage.getItem("acrodraw.email") || "" : "";
}

function renderProjects() {
  const nav = $("projects");
  nav.replaceChildren();
  const projects = rows("projects").filter((p) => !p.archived).sort((a, b) => b.updatedAt - a.updatedAt);
  if (!projects.length) nav.append(el("p", { class: "muted" }, "Aún no hay proyectos sincronizados. Inicia sesión en la app del celular con esta cuenta."));
  for (const p of projects) {
    const docs = rows("documents").filter((d) => d.projectId === p.id);
    const folders = rows("specialties").filter((s) => s.projectId === p.id).sort((a, b) => a.sortOrder - b.sortOrder);
    const box = el("details", { open: projects.length === 1 ? "" : null }, el("summary", {}, p.name));
    const folderIds = new Set(folders.map((f) => f.id));
    const tree = (parentId) =>
      folders
        .filter((f) => (f.parentId ?? null) === parentId)
        .map((f) => {
          const inside = docs.filter((d) => d.specialtyId === f.id);
          const sub = tree(f.id);
          if (!inside.length && !sub.length) return null;
          return el("details", { class: "folder", open: "" }, el("summary", {}, f.name), ...inside.map(docButton), ...sub);
        });
    box.append(...tree(null), ...docs.filter((d) => !d.specialtyId || !folderIds.has(d.specialtyId)).map(docButton));
    nav.append(box);
  }
}

function docButton(d) {
  const pins = rows("pins").filter((p) => p.documentId === d.id);
  const open = pins.filter((p) => p.status === "OPEN" || p.status === "IN_PROGRESS").length;
  return el("button", { class: "doc", "data-id": d.id, onclick: () => openDocument(d) }, d.name, el("span", { class: "counts" }, `${open}/${pins.length}`));
}

let filter = new Set(["OPEN", "IN_PROGRESS", "RESOLVED", "DISMISSED"]);
let current = null;

async function openDocument(d) {
  current = d;
  document.querySelectorAll(".doc").forEach((b) => b.classList.toggle("active", b.dataset.id === d.id));
  $("ficha").hidden = true;
  const head = $("viewer-head");
  head.replaceChildren(
    el("h2", {}, d.name),
    ...Object.entries(STATUS).map(([k, label]) =>
      el("button", { class: `chip ${filter.has(k) ? "on" : ""}`, onclick: () => { filter.has(k) ? filter.delete(k) : filter.add(k); openDocument(d); } }, label),
    ),
  );
  const pages = $("pages");
  pages.replaceChildren(el("p", { class: "muted center" }, "Descargando plano…"));
  let pdf;
  try {
    pdf = await pdfjs.getDocument(await fileUrl(d.filePath)).promise;
  } catch (e) {
    pages.replaceChildren(el("p", { class: "error center" }, "El plano aún no está en la nube. Abre la app del celular con internet para que se suba."));
    return;
  }
  if (current !== d) return;
  pages.replaceChildren();
  const width = Math.min(pages.clientWidth - 8, 1400);
  for (let i = 0; i < (d.pageCount || 1); i++) {
    const page = await pdf.getPage((d.firstPage || 0) + i + 1);
    const base = page.getViewport({ scale: 1 });
    const viewport = page.getViewport({ scale: (width / base.width) * devicePixelRatio });
    const canvas = el("canvas", { width: Math.floor(viewport.width), height: Math.floor(viewport.height) });
    canvas.style.width = `${Math.floor(viewport.width / devicePixelRatio)}px`;
    const box = el("div", { class: "page" }, canvas);
    pages.append(box);
    await page.render({ canvasContext: canvas.getContext("2d"), viewport }).promise;
    for (const p of rows("pins").filter((p) => p.documentId === d.id && p.pageIndex === i && filter.has(p.status))) {
      const pin = el("div", { class: `pin s-${p.status}`, title: p.title || code(p), onclick: () => openPin(p) }, code(p).replace(/^(OBS|RFI)-0*/, (m, t) => (t === "RFI" ? "R" : "")));
      pin.style.left = `${p.x * 100}%`;
      pin.style.top = `${p.y * 100}%`;
      box.append(pin);
    }
    if (current !== d) return;
  }
}

async function openPin(p) {
  const f = $("ficha");
  f.hidden = false;
  const people = new Map(rows("people").map((x) => [x.id, x.name]));
  const photos = rows("photos").filter((x) => x.pinId === p.id).sort((a, b) => a.sortOrder - b.sortOrder || a.takenAt - b.takenAt);
  const events = rows("pin_events").filter((x) => x.pinId === p.id).sort((a, b) => a.createdAt - b.createdAt);
  const atts = rows("attachments").filter((x) => x.pinId === p.id);
  const fields = rows("custom_fields").filter((x) => x.projectId === current?.projectId);
  const values = new Map(rows("custom_field_values").filter((x) => x.pinId === p.id).map((x) => [x.fieldId, x.value]));
  const date = (t) => (t ? new Date(t).toLocaleString() : "");

  const grid = el("div", { class: "photos" });
  f.replaceChildren(...[
    el("button", { class: "ghost close", onclick: () => (f.hidden = true) }, "Cerrar"),
    el("p", {}, el("span", { class: `badge s-${p.status}` }, STATUS[p.status] || p.status), " ", code(p)),
    el("h3", {}, p.title || "(sin título)"),
    p.note ? el("p", {}, p.note) : null,
    p.isRfi && p.answer ? el("p", {}, el("strong", {}, "Respuesta: "), p.answer, p.answeredBy ? ` — ${p.answeredBy}` : "") : null,
    el("p", { class: "muted small" }, [
      p.assignee ? `Responsable: ${people.get(p.assignee) || p.assignee}. ` : "",
      `Prioridad: ${PRIORITY[p.priority] || p.priority}. Creada ${date(p.createdAt)}.`,
    ].join("")),
    ...fields.filter((x) => values.has(x.id)).map((x) => el("p", { class: "small" }, el("strong", {}, `${x.name}: `), values.get(x.id))),
    photos.length ? grid : null,
    events.length ? el("h4", {}, "Historial") : null,
    ...events.map((e) =>
      el("div", { class: "event" }, el("strong", {}, e.author || e.type), " · ", el("span", { class: "muted" }, date(e.createdAt)), el("div", {}, e.text || (e.status ? STATUS[e.status] : ""))),
    ),
    atts.length ? el("h4", {}, "Adjuntos") : null,
    ...atts.map((a) => el("p", {}, el("a", { href: "#", onclick: async (ev) => { ev.preventDefault(); window.open(await fileUrl(a.filePath), "_blank"); } }, a.name))),
  ].filter((x) => x != null));
  for (const ph of photos) {
    const img = el("img", { alt: ph.caption || "Foto", title: ph.caption || "" });
    img.addEventListener("click", async () => window.open(await fileUrl(ph.filePath), "_blank"));
    grid.append(img);
    fileUrl(ph.thumbnailPath || ph.filePath).then((u) => (img.src = u)).catch(() => (img.alt = "Foto aún no subida"));
  }
}

// ------------------------------------------------------------------ arranque

async function start() {
  if (!apiUrl()) return show("setup");
  try {
    await token();
  } catch {
    return show("login");
  }
  show("workspace");
  try {
    await loadAll();
    renderProjects();
  } catch (e) {
    if (e.message === "SESSION") return show("login");
    $("status").textContent = `No se pudo cargar: ${e.message}`;
  }
}

$("login-form").addEventListener("submit", async (ev) => {
  ev.preventDefault();
  $("login-error").textContent = "";
  try {
    await signIn($("email").value.trim(), $("password").value, signUpMode ? $("name").value.trim() : null);
    setMode(false);
    await start();
  } catch (e) {
    if (e instanceof NeedsCode) return askCode(e);
    $("login-error").textContent = e.message === "SESSION" ? "El navegador bloqueó la sesión. Permite cookies de terceros para este sitio o usa otro navegador." : e.message;
  }
});

$("verify-form").addEventListener("submit", async (ev) => {
  ev.preventDefault();
  $("verify-error").textContent = "";
  try {
    await verifyCode($("code").value.trim());
    setMode(false);
    await start();
  } catch (e) {
    $("verify-error").textContent = e.message === "SESSION" ? "El navegador bloqueó la sesión. Permite cookies de terceros para este sitio o usa otro navegador." : e.message;
  }
});

$("resend").addEventListener("click", async (ev) => {
  ev.preventDefault();
  $("verify-error").textContent = "";
  try {
    await sendCode(pending.email);
    $("verify-info").textContent = "Te enviamos un código nuevo.";
  } catch (e) {
    $("verify-error").textContent = e.message;
  }
});

$("verify-back").addEventListener("click", (ev) => {
  ev.preventDefault();
  pending = null;
  show("login");
});

$("mode-toggle").addEventListener("click", (ev) => {
  ev.preventDefault();
  setMode(!signUpMode);
});

$("setup-form").addEventListener("submit", (ev) => {
  ev.preventDefault();
  localStorage.setItem("acrodraw.api", $("api-url").value.trim().replace(/\/+$/, ""));
  start();
});

$("logout").addEventListener("click", async () => {
  await signOut();
  show("login");
});

$("refresh").addEventListener("click", async () => {
  await loadAll();
  renderProjects();
  if (current) openDocument(current);
});

start();
