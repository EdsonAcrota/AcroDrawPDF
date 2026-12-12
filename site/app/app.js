// AcroDrawPDF web: consulta (solo lectura) de los mismos proyectos que la app del celular.
// Login con Managed Better Auth de Neon; datos y archivos desde la API (cloud/).
import * as pdfjs from "https://cdn.jsdelivr.net/npm/pdfjs-dist@4.10.38/build/pdf.min.mjs";
import * as M from "./measure.js";
import * as R from "./report.js";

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

// ------------------------------------------------------------------ escritura

const uuid = () =>
  crypto.randomUUID?.() ??
  "10000000-1000-4000-8000-100000000000".replace(/[018]/g, (c) => (c ^ (crypto.getRandomValues(new Uint8Array(1))[0] & (15 >> (c / 4)))).toString(16));

/** Fila lista para subir: sello de tiempo nuevo (siempre mayor al anterior) y sin la marca local. */
function rowFor(tbl, data) {
  const d = { ...data, updatedAt: Math.max(Date.now(), (data.updatedAt || 0) + 1) };
  delete d.dirty;
  if (d.deletedAt === undefined) d.deletedAt = null;
  // Las escalas por página usan clave compuesta (documentId:pageIndex), como en la app.
  return { tbl, id: d.id ?? `${d.documentId}:${d.pageIndex}`, data: d, updatedAt: d.updatedAt, deletedAt: d.deletedAt };
}

function setLocal(r) {
  (db[r.tbl] ??= new Map());
  if (r.deletedAt == null) db[r.tbl].set(r.id, r.data);
  else db[r.tbl].delete(r.id);
}

/** Sube los cambios con la misma sincronización que usa el celular. Devuelve cuántos rechazó el servidor. */
async function pushRows(list) {
  const res = await api("/sync/push", { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ rows: list }) });
  const out = await res.json();
  list.forEach(setLocal);
  // El servidor tenía una versión más nueva (por ejemplo, del celular): esa gana.
  (out.rejected || []).forEach(setLocal);
  return (out.rejected || []).length;
}

/** El proyecto sube en la lista de la app cuando algo suyo cambia. */
function touchProject(projectId) {
  const p = db.projects?.get(projectId);
  return p ? [rowFor("projects", p)] : [];
}

const EXT_TYPES = { pdf: "application/pdf", jpg: "image/jpeg", jpeg: "image/jpeg", png: "image/png", webp: "image/webp", heic: "image/heic" };

async function uploadFile(file, folder) {
  const id = uuid();
  const ext = (file.name.split(".").pop() || "bin").toLowerCase().replace(/[^a-z0-9]/g, "") || "bin";
  const path = `/files/${folder}/${id}.${ext}`;
  const type = file.type || EXT_TYPES[ext] || "application/octet-stream";
  await api(`/files/raw?key=${encodeURIComponent(storageKey(path))}`, { method: "PUT", headers: { "Content-Type": type }, body: file });
  let width = 0, height = 0;
  if (type.startsWith("image/")) {
    try {
      const bmp = await createImageBitmap(file);
      [width, height] = [bmp.width, bmp.height];
      bmp.close();
    } catch {}
  }
  blobCache.set(storageKey(path), Promise.resolve(URL.createObjectURL(file)));
  return { id, path, type, width, height, isPhoto: type.startsWith("image/") };
}

const EVENT_LABEL = { STATUS: "Cambio de estado", ASSIGNED: "Asignada", FIX: "Subsanación", ANSWER: "Respuesta", COMMENT: "Comentario" };

function eventText(e) {
  if (e.type === "STATUS") return `Estado: ${STATUS[e.status] || e.status || ""}`;
  if (e.type === "ASSIGNED") return `Asignada a ${e.text}`;
  return [e.text, e.status ? `→ ${STATUS[e.status] || e.status}` : ""].filter(Boolean).join(" ");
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
  $("report-btn").hidden = !inside;
  const mail = localStorage.getItem("acrodraw.email") || "";
  $("who").textContent = inside ? mail : "";
  $("avatar").hidden = !inside;
  $("avatar").textContent = (mail[0] || "?").toUpperCase();
  $("menu-btn").hidden = !inside;
  $("zoombar").hidden = !inside;
  if (!inside) $("workspace").classList.remove("nav-open");
}

function wireChrome() {
  const [out, inn, fit] = $("zoombar").querySelectorAll("button");
  out.onclick = () => zoomBy(1 / 1.25);
  inn.onclick = () => zoomBy(1.25);
  fit.onclick = () => fitZoom();
  $("menu-btn").onclick = () => $("workspace").classList.toggle("nav-open");
  $("doc-search").oninput = filterDocs;
}

function filterDocs() {
  const q = $("doc-search").value.trim().toLowerCase();
  const nav = $("projects");
  nav.querySelectorAll(".doc").forEach((b) => (b.hidden = !!q && !b.firstChild.textContent.toLowerCase().includes(q)));
  const vis = (n) => [...n.querySelectorAll(".doc")].some((b) => !b.hidden);
  nav.querySelectorAll("details").forEach((d) => {
    d.hidden = !!q && !vis(d);
    if (q && vis(d)) d.open = true;
  });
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
  filterDocs();
}

function docButton(d) {
  const pins = rows("pins").filter((p) => p.documentId === d.id);
  const open = pins.filter((p) => p.status === "OPEN" || p.status === "IN_PROGRESS").length;
  return el("button", { class: "doc", "data-id": d.id, onclick: () => { $("workspace").classList.remove("nav-open"); openDocument(d); } }, d.name, el("span", { class: "counts" }, `${open}/${pins.length}`));
}

let filter = new Set(["OPEN", "IN_PROGRESS", "RESOLVED", "DISMISSED"]);
let current = null;

async function openDocument(d) {
  current = d;
  tool = null;
  draft = null;
  overlays.clear();
  pageRenders.clear();
  zoom = 1;
  document.querySelectorAll(".doc").forEach((b) => b.classList.toggle("active", b.dataset.id === d.id));
  $("ficha").hidden = true;
  const head = $("viewer-head");
  head.replaceChildren(
    el("h2", {}, d.name),
    ...Object.entries(STATUS).map(([k, label]) =>
      el("button", { class: `chip ${filter.has(k) ? "on" : ""}`, "data-s": k, onclick: () => { filter.has(k) ? filter.delete(k) : filter.add(k); openDocument(d); } }, label),
    ),
  );
  const pages = $("pages");
  pages.classList.remove("tool-on");
  renderBar();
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
  const width = baseWidth();
  pages.style.width = `${width}px`;
  $("stage").scrollTo(0, 0);
  applyZoom();
  for (let i = 0; i < (d.pageCount || 1); i++) {
    const page = await pdf.getPage((d.firstPage || 0) + i + 1);
    const base = page.getViewport({ scale: 1 });
    const viewport = page.getViewport({ scale: (width / base.width) * devicePixelRatio });
    const canvas = el("canvas", { width: Math.floor(viewport.width), height: Math.floor(viewport.height) });
    canvas.style.width = `${Math.floor(viewport.width / devicePixelRatio)}px`;
    const box = el("div", { class: "page" }, canvas);
    pages.append(box);
    const cw = Math.floor(viewport.width / devicePixelRatio);
    const ch = Math.floor(viewport.height / devicePixelRatio);
    const svg = document.createElementNS(SVG_NS, "svg");
    svg.setAttribute("class", "overlay");
    svg.setAttribute("viewBox", `0 0 ${cw} ${ch}`);
    svg.style.width = `${cw}px`;
    svg.style.height = `${ch}px`;
    svg.addEventListener("click", (ev) => onPageClick(i, ev));
    svg.addEventListener("dblclick", (ev) => { ev.preventDefault(); if (tool === "POLYLINE" || tool === "AREA") { draft?.points.pop(); finishDraft(); } });
    box.append(svg);
    overlays.set(i, { svg, cw, ch, w: base.width, h: base.height });
    pageRenders.set(i, { page, base, canvas, cw, q: 1, job: 0 });
    drawOverlay(i);
    await page.render({ canvasContext: canvas.getContext("2d"), viewport }).promise;
    for (const p of rows("pins").filter((p) => p.documentId === d.id && p.pageIndex === i && filter.has(p.status))) {
      const pin = el("div", { class: `pin s-${p.status}`, "data-id": p.id, title: p.title || code(p), onclick: () => openPin(p) }, code(p).replace(/^(OBS|RFI)-0*/, (m, t) => (t === "RFI" ? "R" : "")));
      pin.style.left = `${p.x * 100}%`;
      pin.style.top = `${p.y * 100}%`;
      box.append(pin);
    }
    applyZoom();
    if (current !== d) return;
  }
  renderBar();
}

async function openPin(p) {
  p = db.pins?.get(p.id) || p;
  const f = $("ficha");
  f.hidden = false;
  const doc = db.documents?.get(p.documentId);
  const projectId = doc?.projectId ?? current?.projectId;
  const people = rows("people").filter((x) => x.projectId === projectId).sort((a, b) => a.name.localeCompare(b.name));
  const photos = rows("photos").filter((x) => x.pinId === p.id).sort((a, b) => a.sortOrder - b.sortOrder || a.takenAt - b.takenAt);
  const events = rows("pin_events").filter((x) => x.pinId === p.id).sort((a, b) => a.createdAt - b.createdAt);
  const atts = rows("attachments").filter((x) => x.pinId === p.id);
  const fields = rows("custom_fields").filter((x) => x.projectId === projectId);
  const values = new Map(rows("custom_field_values").filter((x) => x.pinId === p.id).map((x) => [x.fieldId, x.value]));
  const date = (t) => (t ? new Date(t).toLocaleString() : "");
  const dayInput = (t) => (t ? new Date(t).toISOString().slice(0, 10) : "");
  const options = (map, selected) => Object.entries(map).map(([k, label]) => el("option", { value: k, selected: k === selected ? "" : null }, label));

  // ---- datos de la observación (editables)
  const fTitle = el("input", { value: p.title || "", placeholder: "Título" });
  const fNote = el("textarea", { rows: 3, placeholder: "Descripción" });
  fNote.value = p.note || "";
  const fStatus = el("select", {}, options(STATUS, p.status));
  const fPriority = el("select", {}, options(PRIORITY, p.priority));
  const fAssignee = el("input", { value: p.assignee || "", list: "people-list", placeholder: "Nombre" });
  const fDue = el("input", { type: "date", value: dayInput(p.dueDate) });
  const fAnswer = el("textarea", { rows: 3, placeholder: "Respuesta" });
  fAnswer.value = p.answer || "";
  const fAnsweredBy = el("input", { value: p.answeredBy || "", list: "people-list", placeholder: "Quién responde" });
  const saveMsg = el("p", { class: "small muted", role: "status" });

  async function save(ev) {
    ev.preventDefault();
    const after = {
      ...p,
      title: fTitle.value.trim(),
      note: fNote.value.trim(),
      status: fStatus.value,
      priority: fPriority.value,
      assignee: fAssignee.value.trim(),
      dueDate: fDue.value ? new Date(`${fDue.value}T12:00:00`).getTime() : null,
    };
    if (p.isRfi) {
      after.answer = fAnswer.value.trim() || null;
      after.answeredBy = fAnsweredBy.value.trim() || null;
      if (after.answer && after.answer !== (p.answer || "")) after.answeredAt = Date.now();
    }
    const now = Date.now();
    const event = (type, text, author, status) => rowFor("pin_events", { id: uuid(), pinId: p.id, type, text, author, status, createdAt: now });
    const out = [rowFor("pins", after)];
    if (after.status !== p.status) out.push(event("STATUS", "", "", after.status));
    if (after.assignee && after.assignee !== (p.assignee || "").trim()) out.push(event("ASSIGNED", after.assignee, "", null));
    if (p.isRfi && after.answer && (after.answer !== (p.answer || "").trim() || after.answeredBy !== (p.answeredBy || null))) {
      out.push(event("ANSWER", after.answer, after.answeredBy || "", null));
    }
    out.push(...touchProject(projectId));
    saveMsg.textContent = "Guardando…";
    try {
      const rejected = await pushRows(out);
      afterSave(p, rejected ? "Había una versión más nueva en el celular; se muestra esa." : "Guardado. Llegará al celular en la próxima sincronización.");
    } catch (e) {
      saveMsg.textContent = e.message === "SESSION" ? "La sesión venció. Vuelve a entrar." : `No se pudo guardar: ${e.message}`;
    }
  }

  // ---- agregar al historial (subsanación o comentario, con fotos y archivos)
  const hType = el("select", {}, el("option", { value: "FIX" }, "Subsanación"), el("option", { value: "COMMENT" }, "Comentario"));
  const hText = el("textarea", { rows: 2, placeholder: "¿Qué se hizo?", required: "" });
  const hAuthor = el("input", { value: p.assignee || localStorage.getItem("acrodraw.author") || "", list: "people-list", placeholder: "Quién" });
  const hClose = el("input", { type: "checkbox", checked: p.status === "RESOLVED" ? null : "" });
  const hCloseRow = el("label", { class: "inline" }, hClose, " Marcar como resuelta");
  const hFiles = el("input", { type: "file", multiple: "", accept: "image/*,application/pdf,.doc,.docx,.xls,.xlsx,.dwg" });
  const hMsg = el("p", { class: "small muted", role: "status" });
  hType.addEventListener("change", () => {
    hCloseRow.hidden = hType.value !== "FIX" || p.status === "RESOLVED";
    hText.placeholder = hType.value === "FIX" ? "¿Qué se hizo?" : "Comentario";
  });
  hCloseRow.hidden = p.status === "RESOLVED";

  async function addEvent(ev) {
    ev.preventDefault();
    const files = [...hFiles.files];
    const newStatus = hType.value === "FIX" && hClose.checked && p.status !== "RESOLVED" ? "RESOLVED" : null;
    const author = hAuthor.value.trim();
    if (author) localStorage.setItem("acrodraw.author", author);
    const eventRow = rowFor("pin_events", { id: uuid(), pinId: p.id, type: hType.value, text: hText.value.trim(), author, status: newStatus, createdAt: Date.now() });
    const out = [eventRow];
    hMsg.textContent = files.length ? `Subiendo ${files.length} archivo(s)…` : "Guardando…";
    try {
      for (const file of files) {
        if (file.size > 25 * 1024 * 1024) throw new Error(`${file.name} pesa más de 25 MB`);
        const up = await uploadFile(file, "attachments");
        out.push(rowFor("attachments", {
          id: up.id, eventId: eventRow.id, pinId: p.id, isPhoto: up.isPhoto ? 1 : 0, name: file.name, mime: up.type,
          filePath: up.path, thumbnailPath: up.isPhoto ? up.path : null, width: up.width, height: up.height, sizeBytes: file.size, createdAt: Date.now(),
        }));
      }
      if (newStatus) out.push(rowFor("pins", { ...p, status: newStatus }));
      out.push(...touchProject(projectId));
      await pushRows(out);
      afterSave(p, "Agregado al historial.");
    } catch (e) {
      hMsg.textContent = e.message === "SESSION" ? "La sesión venció. Vuelve a entrar." : `No se pudo guardar: ${e.message}`;
    }
  }

  const grid = el("div", { class: "photos" });
  const attsOf = (eventId) => atts.filter((a) => a.eventId === eventId);
  const attLink = (a) => el("a", { href: "#", class: "att", onclick: async (ev) => { ev.preventDefault(); window.open(await fileUrl(a.filePath), "_blank"); } }, (a.isPhoto ? "🖼 " : "📎 ") + a.name);
  f.replaceChildren(...[
    el("datalist", { id: "people-list" }, people.map((x) => el("option", { value: x.name }))),
    el("button", { class: "ghost close", onclick: () => (f.hidden = true) }, "Cerrar"),
    el("p", {}, el("span", { class: `badge s-${p.status}` }, STATUS[p.status] || p.status), " ", code(p), p.isRfi ? " · Consulta (RFI)" : ""),
    el("form", { class: "edit", onsubmit: save },
      el("label", {}, "Título", fTitle),
      el("label", {}, "Descripción", fNote),
      el("div", { class: "row2" }, el("label", {}, "Estado", fStatus), el("label", {}, "Prioridad", fPriority)),
      el("div", { class: "row2" }, el("label", {}, "Responsable", fAssignee), el("label", {}, "Fecha límite", fDue)),
      p.isRfi ? el("label", {}, "Respuesta", fAnswer) : null,
      p.isRfi ? el("label", {}, "Respondido por", fAnsweredBy) : null,
      el("button", { type: "submit" }, "Guardar cambios"),
      saveMsg,
    ),
    el("p", { class: "muted small" }, `Creada ${date(p.createdAt)} · modificada ${date(p.updatedAt)}`),
    ...fields.filter((x) => values.has(x.id)).map((x) => el("p", { class: "small" }, el("strong", {}, `${x.name}: `), values.get(x.id))),
    photos.length ? grid : null,
    el("h4", {}, "Historial"),
    events.length ? null : el("p", { class: "muted small" }, "Sin movimientos todavía."),
    ...events.map((e) =>
      el("div", { class: `event e-${e.type}` },
        el("strong", {}, EVENT_LABEL[e.type] || e.type), e.author ? ` · ${e.author}` : "", " · ", el("span", { class: "muted" }, date(e.createdAt)),
        el("div", {}, eventText(e)),
        ...attsOf(e.id).map(attLink),
      ),
    ),
    el("form", { class: "edit add-event", onsubmit: addEvent },
      el("h4", {}, "Agregar al historial"),
      el("div", { class: "row2" }, el("label", {}, "Tipo", hType), el("label", {}, "Quién", hAuthor)),
      el("label", {}, "Detalle", hText),
      el("label", {}, "Fotos y archivos", hFiles),
      hCloseRow,
      el("button", { type: "submit" }, "Agregar"),
      hMsg,
    ),
  ].filter((x) => x != null));
  for (const ph of photos) {
    const img = el("img", { alt: ph.caption || "Foto", title: ph.caption || "" });
    img.addEventListener("click", async () => window.open(await fileUrl(ph.filePath), "_blank"));
    grid.append(img);
    fileUrl(ph.thumbnailPath || ph.filePath).then((u) => (img.src = u)).catch(() => (img.alt = "Foto aún no subida"));
  }
}

/** Tras guardar: refresca la ficha, el plano y los contadores. */
async function afterSave(p, message) {
  const doc = db.documents?.get(p.documentId);
  renderProjects();
  const fresh = db.pins.get(p.id) || p;
  if (doc) document.querySelectorAll(".doc").forEach((b) => b.classList.toggle("active", b.dataset.id === doc.id));
  const marker = document.querySelector(`.pin[data-id="${p.id}"]`);
  if (marker) {
    marker.className = `pin s-${fresh.status}`;
    marker.title = fresh.title || code(fresh);
    marker.hidden = !filter.has(fresh.status);
  }
  await openPin(db.pins.get(p.id) || p);
  const msg = $("ficha").querySelector("form.edit p[role=status]");
  if (msg) msg.textContent = message;
}

// ------------------------------------------------------------------ zoom y desplazamiento

const ZMIN = 0.25;
const ZMAX = 10;
let zoom = 1;
const pageRenders = new Map(); // pageIndex → { page, base, canvas, cw, q, job }
const clampZoom = (z) => Math.min(ZMAX, Math.max(ZMIN, z));
const baseWidth = () => Math.max(300, Math.min($("stage").clientWidth - 24, 1400));

/** Aplica el zoom con una transformación (pines, mediciones y anotaciones van dentro, así que siguen alineados). */
function applyZoom() {
  const pages = $("pages");
  pages.style.setProperty("--z", zoom);
  pages.style.transform = `scale(${zoom})`;
  const sizer = $("sizer");
  sizer.style.width = `${pages.offsetWidth * zoom}px`;
  sizer.style.height = `${pages.offsetHeight * zoom}px`;
  const label = $("zoom-label");
  if (label) label.textContent = `${Math.round(zoom * 100)}%`;
}

/** Cambia el zoom dejando quieto el punto (cx, cy) de la pantalla. */
function zoomAt(next, cx, cy) {
  next = clampZoom(next);
  if (next === zoom) return;
  const stage = $("stage"), sizer = $("sizer");
  const r = stage.getBoundingClientRect();
  const x = (cx ?? r.left + r.width / 2) - r.left;
  const y = (cy ?? r.top + r.height / 2) - r.top;
  const px = stage.scrollLeft + x - sizer.offsetLeft;
  const py = stage.scrollTop + y - sizer.offsetTop;
  const k = next / zoom;
  zoom = next;
  applyZoom();
  stage.scrollLeft = sizer.offsetLeft + px * k - x;
  stage.scrollTop = sizer.offsetTop + py * k - y;
  sharpenSoon();
}

const zoomBy = (k) => zoomAt(zoom * k);

function fitZoom() {
  zoom = 1;
  applyZoom();
  $("stage").scrollTo(0, 0);
  sharpenSoon();
}

let sharpenTimer = null;
const sharpenSoon = () => {
  clearTimeout(sharpenTimer);
  sharpenTimer = setTimeout(sharpen, 220);
};

/** Vuelve a dibujar el plano con más resolución cuando se acerca, para que no se vea borroso. */
async function sharpen() {
  const dpr = window.devicePixelRatio || 1;
  for (const [i, e] of pageRenders) {
    const maxQ = Math.max(1, 7000 / (e.cw * dpr));
    const q = Math.min(Math.max(1, zoom), 4, maxQ);
    if (Math.abs(q - e.q) < 0.08) continue;
    const job = ++e.job;
    try {
      const vp = e.page.getViewport({ scale: (e.cw / e.base.width) * dpr * q });
      const fresh = document.createElement("canvas");
      fresh.width = Math.floor(vp.width);
      fresh.height = Math.floor(vp.height);
      fresh.style.width = e.canvas.style.width;
      await e.page.render({ canvasContext: fresh.getContext("2d"), viewport: vp }).promise;
      if (job !== e.job || !e.canvas.isConnected) continue;
      e.canvas.replaceWith(fresh);
      e.canvas = fresh;
      e.q = q;
    } catch {}
  }
}

(() => {
  const stage = $("stage");
  stage.addEventListener("wheel", (ev) => {
    if (!current) return;
    ev.preventDefault();
    if (ev.shiftKey) return void (stage.scrollLeft += ev.deltaY || ev.deltaX);
    zoomAt(zoom * Math.exp(-ev.deltaY * (ev.ctrlKey ? 0.01 : 0.0016)), ev.clientX, ev.clientY);
  }, { passive: false });

  const pointers = new Map();
  let pan = null;
  let pinch = null;
  let suppressClick = false;
  const dist = () => { const [a, b] = [...pointers.values()]; return Math.hypot(a.x - b.x, a.y - b.y); };
  const mid = () => { const [a, b] = [...pointers.values()]; return { x: (a.x + b.x) / 2, y: (a.y + b.y) / 2 }; };

  stage.addEventListener("pointerdown", (ev) => {
    if (!current || ev.target.closest(".pin") || ev.button > 0) return;
    pointers.set(ev.pointerId, { x: ev.clientX, y: ev.clientY });
    if (pointers.size === 2) {
      pan = null;
      pinch = { d: dist(), z: zoom };
    } else if (pointers.size === 1 && !(tool && ev.pointerType === "mouse")) {
      pan = { id: ev.pointerId, x: ev.clientX, y: ev.clientY, sl: stage.scrollLeft, st: stage.scrollTop, moved: false };
    }
  });
  stage.addEventListener("pointermove", (ev) => {
    if (!pointers.has(ev.pointerId)) return;
    pointers.set(ev.pointerId, { x: ev.clientX, y: ev.clientY });
    if (pinch && pointers.size === 2) {
      const m = mid();
      zoomAt(pinch.z * (dist() / pinch.d), m.x, m.y);
      suppressClick = true;
    } else if (pan && ev.pointerId === pan.id) {
      const dx = ev.clientX - pan.x, dy = ev.clientY - pan.y;
      if (!pan.moved && Math.hypot(dx, dy) > 5) {
        pan.moved = true;
        stage.setPointerCapture(ev.pointerId);
        stage.classList.add("panning");
      }
      if (pan.moved) {
        stage.scrollLeft = pan.sl - dx;
        stage.scrollTop = pan.st - dy;
      }
    }
  });
  const end = (ev) => {
    if (!pointers.delete(ev.pointerId)) return;
    if (pan?.moved) suppressClick = true;
    if (pointers.size < 2) pinch = null;
    if (pointers.size === 0) {
      pan = null;
      stage.classList.remove("panning");
      setTimeout(() => (suppressClick = false), 0);
    }
  };
  stage.addEventListener("pointerup", end);
  stage.addEventListener("pointercancel", end);
  // Un arrastre no debe contar como clic (ni poner puntos de medición).
  stage.addEventListener("click", (ev) => { if (suppressClick) { ev.stopPropagation(); ev.preventDefault(); } }, true);
  window.addEventListener("resize", () => { if (current && zoom === 1) { $("pages").style.width = `${baseWidth()}px`; applyZoom(); } });
})();

// ------------------------------------------------------------------ mediciones y anotaciones

const SVG_NS = "http://www.w3.org/2000/svg";
const TOOLS = { DISTANCE: "Distancia", POLYLINE: "Polilínea", AREA: "Área" };
const overlays = new Map(); // pageIndex → { svg, cw, ch, w, h } (w, h en puntos PDF)
let tool = null; // null | SCALE2 | RATIO | DISTANCE | POLYLINE | AREA
let draft = null; // { pageIndex, points }
let barMsg = "";
let listOpen = false;

const scaleOf = (docId, i) => db.page_scales?.get(`${docId}:${i}`);
const measurementsOf = (docId, i = null) => rows("measurements").filter((m) => m.documentId === docId && (i == null || m.pageIndex === i)).sort((a, b) => a.createdAt - b.createdAt);
const scaleText = (sc) => (sc ? sc.ratioLabel || `1:${Math.round(M.ratioOf(sc.metersPerPoint))}` : "sin escala");

function svgEl(name, attrs = {}, text) {
  const e = document.createElementNS(SVG_NS, name);
  for (const [k, v] of Object.entries(attrs)) e.setAttribute(k, v);
  if (text != null) e.textContent = text;
  return e;
}

const argbToCss = (c) => `#${(Number(c) % 0x1000000).toString(16).padStart(6, "0")}`;

function drawOverlay(i) {
  const o = overlays.get(i);
  if (!o || !current) return;
  const { svg, cw, ch } = o;
  svg.replaceChildren();
  const px = (p) => `${(p.x * cw).toFixed(1)},${(p.y * ch).toFixed(1)}`;
  const label = (x, y, text, cls = "m-label") => {
    svg.append(svgEl("text", { x: x.toFixed(1), y: y.toFixed(1), class: cls, "text-anchor": "middle" }, text));
  };
  const dot = (p, cls = "m-dot") => svg.append(svgEl("circle", { cx: p.x * cw, cy: p.y * ch, r: 3.5, class: cls }));

  // Anotaciones hechas en el celular (solo se ven).
  for (const a of rows("annotations").filter((a) => a.documentId === current.id && a.pageIndex === i)) {
    const pts = M.decode(a.points);
    if (!pts.length) continue;
    const color = argbToCss(a.colorArgb);
    const sw = 2 * (a.weight || 1);
    const [p, q] = pts;
    if (a.type === "TEXT") svg.append(svgEl("text", { x: p.x * cw, y: p.y * ch, fill: color, class: "a-text" }, a.text));
    else if (a.type === "PEN" || (pts.length > 2 && a.type !== "RECT" && a.type !== "CLOUD")) svg.append(svgEl("polyline", { points: pts.map(px).join(" "), fill: "none", stroke: color, "stroke-width": sw, "stroke-linecap": "round", "stroke-linejoin": "round" }));
    else if (q && (a.type === "RECT" || a.type === "CLOUD")) {
      svg.append(svgEl("rect", { x: Math.min(p.x, q.x) * cw, y: Math.min(p.y, q.y) * ch, width: Math.abs(q.x - p.x) * cw, height: Math.abs(q.y - p.y) * ch, fill: "none", stroke: color, "stroke-width": sw, "stroke-dasharray": a.type === "CLOUD" ? "7 4" : "none", rx: a.type === "CLOUD" ? 8 : 0 }));
    } else if (q && a.type === "ARROW") {
      const [x1, y1, x2, y2] = [p.x * cw, p.y * ch, q.x * cw, q.y * ch];
      const ang = Math.atan2(y2 - y1, x2 - x1);
      const head = [-0.45, 0.45].map((d) => `${(x2 - 12 * Math.cos(ang + d)).toFixed(1)},${(y2 - 12 * Math.sin(ang + d)).toFixed(1)}`);
      svg.append(svgEl("line", { x1, y1, x2, y2, stroke: color, "stroke-width": sw, "stroke-linecap": "round" }));
      svg.append(svgEl("polyline", { points: `${head[0]} ${x2.toFixed(1)},${y2.toFixed(1)} ${head[1]}`, fill: "none", stroke: color, "stroke-width": sw, "stroke-linecap": "round" }));
    }
  }

  // Mediciones guardadas.
  for (const m of measurementsOf(current.id, i)) {
    const pts = M.decode(m.points);
    if (pts.length < 2) continue;
    const text = [m.label, M.formatValue(m.type, m.value)].filter(Boolean).join(" · ");
    if (m.type === "AREA") svg.append(svgEl("polygon", { points: pts.map(px).join(" "), class: "m-area" }));
    else svg.append(svgEl("polyline", { points: pts.map(px).join(" "), class: "m-line" }));
    pts.forEach((p) => dot(p));
    const mid = m.type === "AREA" ? { x: pts.reduce((s, p) => s + p.x, 0) / pts.length, y: pts.reduce((s, p) => s + p.y, 0) / pts.length } : pts[Math.floor((pts.length - 1) / 2)];
    const next = m.type === "AREA" ? mid : pts[Math.floor((pts.length - 1) / 2) + 1] ?? mid;
    label(((mid.x + next.x) / 2) * cw, ((mid.y + next.y) / 2) * ch - 6, text);
  }

  // Lo que se está dibujando ahora.
  if (draft && draft.pageIndex === i && draft.points.length) {
    const pts = draft.points;
    const cls = tool === "SCALE2" ? "d-scale" : "d-line";
    if (tool === "AREA" && pts.length > 2) svg.append(svgEl("polygon", { points: pts.map(px).join(" "), class: "d-area" }));
    else if (pts.length > 1) svg.append(svgEl("polyline", { points: pts.map(px).join(" "), class: cls }));
    pts.forEach((p) => dot(p, "d-dot"));
    const sc = scaleOf(current.id, i);
    if (tool !== "SCALE2" && sc && pts.length > 1) {
      const v = M.measureValue(tool === "AREA" ? "AREA" : "LENGTH", pts, o.w, o.h, sc.metersPerPoint);
      const last = pts.at(-1);
      label(last.x * cw, last.y * ch - 10, M.formatValue(tool === "AREA" ? "AREA" : "LENGTH", v));
    }
  }

  // Escala de la hoja.
  svg.append(svgEl("text", { x: 8, y: 16, class: "m-scale" }, `Escala: ${scaleText(scaleOf(current.id, i))}`));
}

const redrawAll = () => overlays.forEach((_, i) => drawOverlay(i));

function setTool(next) {
  tool = tool === next ? null : next;
  draft = null;
  barMsg = "";
  $("pages").classList.toggle("tool-on", !!tool);
  document.querySelectorAll(".overlay").forEach((s) => (s.style.pointerEvents = tool ? "all" : "none"));
  redrawAll();
  renderBar();
}

function onPageClick(i, ev) {
  if (!tool || tool === "RATIO" || !current) return;
  const o = overlays.get(i);
  const r = o.svg.getBoundingClientRect();
  const pt = { x: Math.min(1, Math.max(0, (ev.clientX - r.left) / r.width)), y: Math.min(1, Math.max(0, (ev.clientY - r.top) / r.height)) };
  if (tool !== "SCALE2" && !scaleOf(current.id, i)) {
    barMsg = "Primero define la escala de esta hoja (botón «Escala»).";
    return renderBar();
  }
  if (!draft || draft.pageIndex !== i) draft = { pageIndex: i, points: [] };
  if (tool === "SCALE2" && draft.points.length >= 2) draft.points = [];
  draft.points.push(pt);
  barMsg = "";
  drawOverlay(i);
  if (tool === "DISTANCE" && draft.points.length === 2) finishDraft();
  else renderBar();
}

async function saveRows(list, okMsg) {
  barMsg = "Guardando…";
  renderBar();
  try {
    const rejected = await pushRows([...list, ...touchProject(current.projectId)]);
    barMsg = rejected ? "Había una versión más nueva en el celular; se muestra esa." : okMsg;
  } catch (e) {
    barMsg = e.message === "SESSION" ? "La sesión venció. Vuelve a entrar." : `No se pudo guardar: ${e.message}`;
  }
  redrawAll();
  renderBar();
}

function finishDraft() {
  if (!draft || tool === "SCALE2") return renderBar();
  const { pageIndex, points } = draft;
  const need = tool === "AREA" ? 3 : 2;
  if (points.length < need) {
    barMsg = tool === "AREA" ? "El área necesita al menos 3 puntos." : "Marca al menos 2 puntos.";
    return renderBar();
  }
  const o = overlays.get(pageIndex);
  const sc = scaleOf(current.id, pageIndex);
  const type = tool;
  const row = rowFor("measurements", {
    id: uuid(), documentId: current.id, pageIndex, type, points: M.encode(points),
    value: M.measureValue(type, points, o.w, o.h, sc.metersPerPoint), unit: "M", label: "", pinId: null, createdAt: Date.now(),
  });
  draft = null;
  saveRows([row], "Medición guardada. Llegará al celular en la próxima sincronización.");
}

/** Guarda la escala de una hoja y recalcula las mediciones que ya tenía. */
function saveScale(pageIndex, method, metersPerPoint, ratioLabel) {
  const o = overlays.get(pageIndex);
  const list = [rowFor("page_scales", { documentId: current.id, pageIndex, method, metersPerPoint, displayUnit: "M", ratioLabel })];
  for (const m of measurementsOf(current.id, pageIndex)) {
    list.push(rowFor("measurements", { ...m, value: M.measureValue(m.type, M.decode(m.points), o.w, o.h, metersPerPoint) }));
  }
  draft = null;
  tool = null;
  $("pages").classList.remove("tool-on");
  document.querySelectorAll(".overlay").forEach((s) => (s.style.pointerEvents = "none"));
  saveRows(list, "Escala guardada.");
}

function renderBar() {
  const bar = $("measure-bar");
  if (!current) return void bar.replaceChildren();
  const pageCount = d_pageCount();
  const btn = (key, label) => el("button", { class: `chip ${tool === key ? "on" : ""}`, onclick: () => setTool(key) }, label);
  const parts = [
    el("span", { class: "muted small" }, "· Medir:"),
    btn("SCALE2", "Escala con 2 puntos"),
    btn("RATIO", "Escala 1:N"),
    ...Object.entries(TOOLS).map(([k, label]) => btn(k, label)),
    el("button", { class: `chip ${listOpen ? "on" : ""}`, onclick: () => { listOpen = !listOpen; renderBar(); } }, `Mediciones (${measurementsOf(current.id).length})`),
  ];
  const panel = [];
  if (tool === "RATIO") {
    const ratio = el("input", { type: "number", min: "1", step: "any", placeholder: "50", value: "50", class: "narrow-input" });
    const pageSel = el("select", {}, [...Array(pageCount).keys()].map((i) => el("option", { value: i }, `Hoja ${i + 1}`)));
    panel.push(el("form", { class: "tool-panel", onsubmit: (ev) => {
      ev.preventDefault();
      const n = Number(ratio.value);
      if (!(n > 0)) return;
      saveScale(Number(pageSel.value), "RATIO", M.metersPerPointFromRatio(n), `1:${Math.round(n)}`);
    } }, "Escala 1:", ratio, pageCount > 1 ? pageSel : null, el("button", { type: "submit" }, "Aplicar"), el("span", { class: "muted small" }, "Solo es correcta si el PDF está a tamaño real de papel.")));
  } else if (tool === "SCALE2") {
    if (draft?.points.length === 2) {
      const real = el("input", { type: "number", min: "0", step: "any", placeholder: "metros", class: "narrow-input", required: "" });
      panel.push(el("form", { class: "tool-panel", onsubmit: (ev) => {
        ev.preventDefault();
        const o = overlays.get(draft.pageIndex);
        const [a, b] = draft.points;
        const mpp = M.metersPerPointFromTwoPoints(a, b, o.w, o.h, Number(real.value));
        if (!mpp) { barMsg = "Los dos puntos están en el mismo lugar o la distancia no es válida."; return renderBar(); }
        saveScale(draft.pageIndex, "TWO_POINTS", mpp, `1:${Math.round(M.ratioOf(mpp))}`);
      } }, "Distancia real entre los 2 puntos (m):", real, el("button", { type: "submit" }, "Guardar escala"), el("button", { type: "button", class: "ghost", onclick: () => { draft = null; redrawAll(); renderBar(); } }, "Repetir")));
    } else panel.push(el("p", { class: "tool-panel muted small" }, "Marca en el plano dos puntos cuya distancia real conozcas."));
  } else if (tool) {
    const n = draft?.points.length ?? 0;
    const help = tool === "DISTANCE" ? "Marca 2 puntos." : "Marca los puntos; doble clic o «Terminar» para cerrar.";
    panel.push(el("div", { class: "tool-panel" },
      el("span", { class: "muted small" }, `${help} Puntos: ${n}`),
      tool !== "DISTANCE" ? el("button", { onclick: finishDraft }, "Terminar") : null,
      n ? el("button", { class: "ghost", onclick: () => { draft.points.pop(); drawOverlay(draft.pageIndex); renderBar(); } }, "Quitar último") : null,
      n ? el("button", { class: "ghost", onclick: () => { const i = draft.pageIndex; draft = null; drawOverlay(i); renderBar(); } }, "Cancelar") : null,
    ));
  }
  if (barMsg) panel.push(el("p", { class: "small tool-msg", role: "status" }, barMsg));
  if (listOpen) panel.push(measureList());
  bar.replaceChildren(el("div", { class: "viewer-head" }, parts), ...panel);
}

const d_pageCount = () => current?.pageCount || 1;

function measureList() {
  const list = measurementsOf(current.id);
  if (!list.length) return el("p", { class: "muted small tool-panel" }, "Aún no hay mediciones en este plano.");
  return el("div", { class: "mlist" }, list.map((m) => {
    const name = el("input", { value: m.label || "", placeholder: "Etiqueta", class: "m-name" });
    name.addEventListener("change", () => saveRows([rowFor("measurements", { ...m, label: name.value.trim() })], "Etiqueta guardada."));
    return el("div", { class: "mrow" },
      el("span", { class: "small" }, `${TOOLS[m.type] || m.type} · hoja ${m.pageIndex + 1}`),
      el("strong", {}, M.formatValue(m.type, m.value)),
      name,
      el("button", { class: "ghost", title: "Borrar", onclick: () => { if (confirm("¿Borrar esta medición?")) saveRows([rowFor("measurements", { ...m, deletedAt: Date.now() })], "Medición borrada (queda en la papelera del celular)."); } }, "✕"),
    );
  }));
}

// ------------------------------------------------------------------ informes

function openReport() {
  const projects = rows("projects").filter((p) => !p.archived).sort((a, b) => b.updatedAt - a.updatedAt);
  if (!projects.length) return;
  const startProject = current?.projectId ?? projects[0].id;
  const dlg = el("dialog", { class: "report" });
  const projSel = el("select", {}, projects.map((p) => el("option", { value: p.id, selected: p.id === startProject ? "" : null }, p.name)));
  const kinds = { OBS: true, RFI: true };
  const statuses = new Set(["OPEN", "IN_PROGRESS"]);
  const check = (label, on, change) => {
    const box = el("input", { type: "checkbox", checked: on ? "" : null });
    box.addEventListener("change", () => change(box.checked));
    return el("label", { class: "inline" }, box, label);
  };
  const who = el("select", {});
  const folder = el("select", {});
  const docSel = el("select", {});
  const info = el("p", { class: "muted small", role: "status" });
  const buttons = [];

  const filters = () => ({
    projectId: projSel.value,
    kinds: new Set(Object.keys(kinds).filter((k) => kinds[k])),
    statuses,
    assignee: who.value,
    folderId: folder.value,
    documentId: docSel.value,
  });
  const matching = () => R.selectPins({ pins: rows("pins"), documents: rows("documents"), specialties: rows("specialties") }, filters());

  function fillChoices() {
    const pid = projSel.value;
    const people = new Set(rows("pins").filter((p) => rows("documents").some((d) => d.id === p.documentId && d.projectId === pid)).map((p) => (p.assignee || "").trim()).filter(Boolean));
    who.replaceChildren(el("option", { value: "" }, "Todos los responsables"), ...[...people].sort().map((n) => el("option", { value: n }, n)));
    folder.replaceChildren(el("option", { value: "" }, "Todas las especialidades"), ...R.folderPaths(rows("specialties"), pid).map((f) => el("option", { value: f.id }, f.label)));
    docSel.replaceChildren(el("option", { value: "" }, "Todos los planos"), ...rows("documents").filter((d) => d.projectId === pid).sort((a, b) => a.name.localeCompare(b.name)).map((d) => el("option", { value: d.id }, d.name)));
    refresh();
  }
  function refresh() {
    const n = matching().length;
    info.textContent = n ? `${n} ${n === 1 ? "ficha entra" : "fichas entran"} en el informe.` : "Ninguna observación cumple estos filtros.";
    buttons.forEach((b) => (b.disabled = !n));
  }
  [projSel].forEach((s) => s.addEventListener("change", fillChoices));
  [who, folder, docSel].forEach((s) => s.addEventListener("change", refresh));

  async function generate(kind) {
    const pins = matching();
    if (!pins.length) return;
    buttons.forEach((b) => (b.disabled = true));
    try {
      const ctx = { rows, fileUrl, pdfjs, code };
      const entries = await R.buildEntries(ctx, pins, (n, t) => (info.textContent = `Preparando fichas… ${n}/${t}`));
      const project = db.projects.get(projSel.value);
      const sub = [project.name, who.value && `Responsable: ${who.value}`, folder.value && folder.options[folder.selectedIndex].text, docSel.value && docSel.options[docSel.selectedIndex].text].filter(Boolean).join(" · ");
      const title = `Informe de observaciones`;
      const stamp = new Date().toISOString().slice(0, 10);
      const base = `${project.name.replace(/[^\w\-]+/g, "_")}_${stamp}`;
      if (kind === "xlsx") {
        info.textContent = "Armando el Excel…";
        R.download(`${base}.xlsx`, await R.buildXlsx({ entries, STATUS, PRIORITY, title }));
      } else {
        const html = R.renderHtml({ title, subtitle: sub, entries, STATUS, PRIORITY });
        if (kind === "html") R.download(`${base}.html`, new Blob([html], { type: "text/html" }));
        else R.printHtml(html);
      }
      info.textContent = kind === "pdf" ? "Se abrió el cuadro de imprimir: elige «Guardar como PDF»." : "Listo, el archivo se descargó.";
    } catch (e) {
      info.textContent = e.message === "SESSION" ? "La sesión venció. Vuelve a entrar." : `No se pudo generar: ${e.message}`;
    } finally {
      buttons.forEach((b) => (b.disabled = false));
    }
  }
  for (const [kind, label] of [["pdf", "PDF (imprimir)"], ["xlsx", "Excel"], ["html", "HTML"]]) {
    buttons.push(el("button", { type: "button", "data-kind": kind, onclick: () => generate(kind) }, label));
  }

  dlg.append(
    el("h3", {}, "Informe de observaciones"),
    el("label", {}, "Proyecto", projSel),
    el("div", { class: "checks" }, el("strong", { class: "small" }, "Tipo:"), check("Observaciones", true, (v) => ((kinds.OBS = v), refresh())), check("RFI", true, (v) => ((kinds.RFI = v), refresh()))),
    el("div", { class: "checks" }, el("strong", { class: "small" }, "Estado:"), ...Object.entries(STATUS).map(([k, label]) => check(label, statuses.has(k), (v) => ((v ? statuses.add(k) : statuses.delete(k)), refresh())))),
    el("label", {}, "Responsable", who),
    el("label", {}, "Especialidad", folder),
    el("label", {}, "Plano", docSel),
    info,
    el("div", { class: "dlg-actions" }, ...buttons, el("button", { type: "button", class: "ghost", onclick: () => dlg.close() }, "Cerrar")),
  );
  dlg.addEventListener("close", () => dlg.remove());
  document.body.append(dlg);
  fillChoices();
  dlg.showModal();
}

$("report-btn").addEventListener("click", openReport);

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

wireChrome();
start();
