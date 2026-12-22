// Piezas de pantalla compartidas: etiquetas, iconos, diálogos, menús, avisos y campos.
import { commit, get, rowFor, rows, uuid } from "./core.js";
import { argbToCss } from "./annot.js";
import { shownNumber, topSpecialty } from "./model.js";

// ------------------------------------------------------------------ etiquetas (iguales a la app)

export const STATUS = { OPEN: "Abierto", IN_PROGRESS: "En proceso", RESOLVED: "Resuelto", DISMISSED: "Descartado" };
const RFI_STATUS = { OPEN: "Sin respuesta", IN_PROGRESS: "En revisión", RESOLVED: "Respondida", DISMISSED: "Anulada" };
export const statusLabel = (s, rfi) => (rfi ? RFI_STATUS : STATUS)[s] ?? s ?? "";
export const PRIORITY = { LOW: "Baja", MEDIUM: "Media", HIGH: "Alta", CRITICAL: "Crítica" };
export const EVENT = { STATUS: "Cambio de estado", ASSIGNED: "Asignada a", FIX: "Subsanación", ANSWER: "Respuesta", COMMENT: "Comentario" };
export const MEASURE = { DISTANCE: "Distancia", POLYLINE: "Polilínea", AREA: "Área" };

const two = (n) => String(n).padStart(2, "0");
export const fmtDate = (t) => { const d = new Date(t); return `${two(d.getDate())}/${two(d.getMonth() + 1)}/${d.getFullYear()}`; };
export const fmtDateTime = (t) => { const d = new Date(t); return `${fmtDate(t)} ${two(d.getHours())}:${two(d.getMinutes())}`; };
/** AAAA-MM-DD en hora local, para <input type="date">. */
export const isoDay = (t) => { const d = new Date(t); return `${d.getFullYear()}-${two(d.getMonth() + 1)}-${two(d.getDate())}`; };
export const fromIsoDay = (s) => { const [y, m, d] = s.split("-").map(Number); return new Date(y, m - 1, d).getTime(); };
export const plural = (n, one, many) => `${n} ${n === 1 ? one : many}`;

// ------------------------------------------------------------------ elementos

export function el(tag, attrs = {}, ...children) {
  const e = document.createElement(tag);
  for (const [k, v] of Object.entries(attrs)) {
    if (v == null || v === false) continue;
    if (k === "class") e.className = v;
    else if (k === "value") e.value = v;
    else if (k.startsWith("on")) e.addEventListener(k.slice(2), v);
    else e.setAttribute(k, v === true ? "" : v);
  }
  e.append(...children.flat(Infinity).filter((c) => c != null && c !== false));
  return e;
}

const ICONS = {
  back: "M19 12H5M12 19l-7-7 7-7", menu: "M4 7h16M4 12h16M4 17h16", close: "M6 6l12 12M18 6 6 18", more: "M12 5h.01M12 12h.01M12 19h.01",
  grid: "M4 4h7v7H4zM13 4h7v7h-7zM4 13h7v7H4zM13 13h7v7h-7z", list: "M9 6h11M9 12h11M9 18h11M4 6h1M4 12h1M4 18h1",
  fold: "M7 4l5 5 5-5M7 20l5-5 5 5", unfold: "M7 9l5-5 5 5M7 15l5 5 5-5", chevron: "M6 9l6 6 6-6",
  folder: "M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z",
  folderAdd: "M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2zM12 10v6M9 13h6",
  share: "M12 15V3M8 7l4-4 4 4M6 11H5v10h14V11h-1", people: "M9 11a4 4 0 1 0 0-8 4 4 0 0 0 0 8zM2 21v-2a5 5 0 0 1 5-5h4a5 5 0 0 1 5 5v2M16 3.2a4 4 0 0 1 0 7.6M22 21v-2a5 5 0 0 0-4-4.9",
  person: "M12 11a4 4 0 1 0 0-8 4 4 0 0 0 0 8zM4 21v-1a6 6 0 0 1 6-6h4a6 6 0 0 1 6 6v1", personAdd: "M9 11a4 4 0 1 0 0-8 4 4 0 0 0 0 8zM2 21v-2a5 5 0 0 1 5-5h4a5 5 0 0 1 5 5v2M19 8v6M16 11h6",
  mail: "M3 5h18v14H3zM3 6l9 7 9-7", tune: "M4 7h9M17 7h3M15 5v4M4 17h3M11 17h9M9 15v4", trash: "M4 7h16M9 7V4h6v3M6 7l1 13h10l1-13M10 11v5M14 11v5",
  pdf: "M14 3H6v18h12V7zM14 3v4h4M9 13h6M9 17h4", doc: "M14 3H6v18h12V7zM14 3v4h4", edit: "M4 20h4L19 9l-4-4L4 16zM13 7l4 4",
  move: "M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2zM9 13h6M13 10l3 3-3 3",
  pin: "M12 21s7-6.2 7-11.5A7 7 0 0 0 5 9.5C5 14.8 12 21 12 21zM12 7v5M9.500 9.500h5", brush: "M14 4l6 6-8 8H6v-6zM4 21h16", ruler: "M3 17 17 3l4 4L7 21zM8 12l2 2M11 9l2 2M14 6l2 2",
  fit: "M4 9V4h5M20 9V4h-5M4 15v5h5M20 15v5h-5", plus: "M12 5v14M5 12h14", minus: "M5 12h14", check: "M5 12l5 5L20 7",
  camera: "M4 8h3l2-3h6l2 3h3v11H4zM12 16.500a3.500 3.500 0 1 0 0-7 3.500 3.500 0 0 0 0 7z", image: "M4 5h16v14H4zM4 16l5-5 4 4 2-2 5 5M15 9h.01", clip: "M20 11l-8.500 8.500a5 5 0 0 1-7-7L13 4a3.500 3.500 0 0 1 5 5l-8.500 8.500a2 2 0 0 1-3-3L14 7",
  mic: "M12 15a3 3 0 0 0 3-3V6a3 3 0 0 0-6 0v6a3 3 0 0 0 3 3zM6 11v1a6 6 0 0 0 12 0v-1M12 18v3", undo: "M9 14 4 9l5-5M4 9h10a6 6 0 0 1 0 12h-3",
  cloud: "M7 18a4 4 0 0 1-.5-8A6 6 0 0 1 18 9a4.500 4.500 0 0 1-.5 9z", arrow: "M5 19 19 5M9 5h10v10", rect: "M5 5h14v14H5z", text: "M5 6V4h14v2M12 4v16M9 20h6", pen: "M3 17c4-9 7-9 7-4s3 5 5 1 4-3 6-1",
  flag: "M5 21V4h13l-3 4 3 4H5", build: "M14 7a4 4 0 0 1 5-4l-3 3 2 2 3-3a4 4 0 0 1-5 5l-9 9-3-3 9-9", chat: "M4 4h16v12H9l-5 4z", answer: "M4 4h12v9H8l-4 3zM19 8h1v13l-4-3H9v-2",
  table: "M4 4h16v16H4zM4 10h16M4 15h16M10 4v16", zip: "M4 4h16v5H4zM5 9v11h14V9M10 13h4", globe: "M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18zM3 12h18M12 3c3 3 3 15 0 18M12 3c-3 3-3 15 0 18",
  help: "M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18zM9.500 9.500a2.500 2.500 0 1 1 3.500 2.300c-.8.4-1 .9-1 1.700M12 17h.01", warn: "M12 3 2 20h20zM12 10v4M12 17h.01", calendar: "M4 6h16v14H4zM4 10h16M8 3v4M16 3v4", prev: "M15 5l-7 7 7 7", next: "M9 5l7 7-7 7", save: "M12 3v12M8 11l4 4 4-4M5 21h14",
};

export function icon(name, size = 20) {
  const s = document.createElementNS("http://www.w3.org/2000/svg", "svg");
  for (const [k, v] of Object.entries({ viewBox: "0 0 24 24", width: size, height: size, fill: "none", stroke: "currentColor", "stroke-width": name === "more" ? 3 : 1.8, "stroke-linecap": "round", "stroke-linejoin": "round", "aria-hidden": "true" })) s.setAttribute(k, v);
  const p = document.createElementNS("http://www.w3.org/2000/svg", "path");
  p.setAttribute("d", ICONS[name]);
  s.append(p);
  return s;
}

export const iconBtn = (name, label, onclick, cls = "") => el("button", { type: "button", class: `icon-btn ${cls}`, title: label, "aria-label": label, onclick }, icon(name));
export const btn = (label, onclick, { ic, kind = "", ...attrs } = {}) => el("button", { type: "button", class: kind, onclick, ...attrs }, ic && icon(ic, 18), label);
export const dot = (argb) => { const d = el("i", { class: "cdot" }); d.style.background = argb == null ? "var(--outline-strong)" : argbToCss(argb); return d; };
export const chip = (label, on, onclick, extra = {}) => el("button", { type: "button", class: `chip ${on ? "on" : ""}`, "aria-pressed": String(!!on), onclick, ...extra }, label);

/** Marcador numerado con el color del estado; los RFI se distinguen con una marca cuadrada. */
export const marker = (p, cls = "") => el("span", { class: `marker s-${p.status} ${p.isRfi ? "rfi" : ""} ${cls}` }, String(shownNumber(p)));

/** Fila con un punto de color y el conteo de pines por estado (sin los descartados). */
export const statusCounts = (pins) =>
  el("span", { class: "scounts" }, ["OPEN", "IN_PROGRESS", "RESOLVED"].map((s) => el("span", { title: STATUS[s] }, el("i", { class: `cdot s-${s}` }), String(pins.filter((p) => p.status === s).length))));

export const emptyState = (ic, title, text) => el("div", { class: "empty" }, el("div", { class: "empty-ic" }, icon(ic, 44)), el("h2", {}, title), el("p", { class: "muted" }, text));

// ------------------------------------------------------------------ diálogos, menús y avisos

/**
 * Diálogo. [actions]: { label, kind, run }; si run devuelve false (o una promesa de false) no se cierra.
 * Devuelve { root, close, actions } con los botones creados.
 */
export function dialog({ title, body, actions = [], cls = "", onclose }) {
  const root = el("dialog", { class: `dlg ${cls}` });
  const close = () => root.close();
  const buttons = actions.map((a) =>
    el("button", {
      type: a.submit ? "submit" : "button",
      class: a.kind ?? "text",
      onclick: async (ev) => {
        ev.preventDefault();
        if (ev.currentTarget.disabled) return;
        if ((await a.run?.()) !== false) close();
      },
    }, a.label));
  root.append(el("form", { method: "dialog", onsubmit: (ev) => { ev.preventDefault(); buttons.find((b) => b.type === "submit")?.click(); } },
    title && el("h3", {}, title), el("div", { class: "dlg-body" }, body), buttons.length > 0 && el("div", { class: "dlg-actions" }, buttons)));
  root.addEventListener("click", (ev) => { if (ev.target === root) close(); });
  root.addEventListener("close", () => { root.remove(); onclose?.(); });
  document.body.append(root);
  root.showModal();
  return { root, close, buttons };
}

export const confirmDialog = (title, message, label, run) =>
  dialog({ title, body: el("p", { class: "muted" }, message), actions: [{ label: "Cancelar" }, { label, kind: "text danger", run }] });

export function inputDialog({ title, label, value = "", placeholder = "", confirm = "Guardar", multiline = false, run }) {
  const input = el(multiline ? "textarea" : "input", { value, placeholder, rows: multiline ? 3 : null });
  const d = dialog({ title, body: el("label", {}, label, input), actions: [{ label: "Cancelar" }, { label: confirm, submit: true, run: () => run(input.value.trim()) }] });
  const check = () => (d.buttons[1].disabled = !input.value.trim());
  input.addEventListener("input", check);
  check();
  input.focus();
  return d;
}

/** Avance de una tarea larga; devuelve { text, close }. */
export function progressDialog(title, message) {
  const p = el("p", {}, message);
  const d = dialog({ title, body: el("div", { class: "progress" }, el("i", { class: "spin" }), p) });
  d.root.addEventListener("cancel", (ev) => ev.preventDefault());
  d.root.addEventListener("click", (ev) => ev.stopImmediatePropagation(), true);
  return { text: (t) => (p.textContent = t), close: d.close };
}

/** Menú de opciones junto a [anchor]: [{ label, ic, danger, run }]. */
export function menu(anchor, items) {
  document.querySelector(".menu")?.remove();
  const box = el("div", { class: "menu", role: "menu" }, items.filter(Boolean).map((i) =>
    el("button", { type: "button", role: "menuitem", class: i.danger ? "danger" : "", onclick: () => { close(); i.run(); } }, i.ic && icon(i.ic, 18), i.node ?? i.label)));
  (anchor.closest("dialog") ?? document.body).append(box);
  const r = anchor.getBoundingClientRect();
  box.style.left = `${Math.max(8, Math.min(innerWidth - box.offsetWidth - 8, r.right - box.offsetWidth))}px`;
  box.style.top = `${r.bottom + box.offsetHeight + 8 > innerHeight ? Math.max(8, r.top - box.offsetHeight) : r.bottom + 4}px`;
  const away = (ev) => { if (!box.contains(ev.target)) close(); };
  const key = (ev) => { if (ev.key === "Escape") { ev.preventDefault(); close(); } };
  const close = () => { box.remove(); removeEventListener("pointerdown", away, true); removeEventListener("keydown", key, true); };
  setTimeout(() => { addEventListener("pointerdown", away, true); addEventListener("keydown", key, true); });
  box.querySelector("button")?.focus();
}

let snackTimer = null;
export function snack(text, action) {
  document.querySelector(".snack")?.remove();
  const s = el("div", { class: "snack", role: "status" }, el("span", {}, text), action && el("button", { type: "button", onclick: () => { s.remove(); action.run(); } }, action.label));
  // Un <dialog> abierto tapa todo lo demás: el aviso va dentro del último que esté abierto.
  ([...document.querySelectorAll("dialog[open]")].at(-1) ?? document.body).append(s);
  clearTimeout(snackTimer);
  snackTimer = setTimeout(() => s.remove(), action ? 8000 : 4500);
}

export function pickFiles({ accept, multiple = false, capture }) {
  return new Promise((ok) => {
    const input = el("input", { type: "file", accept, multiple, capture });
    input.addEventListener("change", () => ok([...input.files]));
    input.addEventListener("cancel", () => ok([]));
    input.click();
  });
}

// ------------------------------------------------------------------ dictado y campo de persona

const Speech = window.SpeechRecognition || window.webkitSpeechRecognition;

/** Micrófono para dictar en un campo de texto (solo si el navegador lo permite). */
export function dictation(field) {
  if (!Speech) return null;
  let rec = null;
  const b = iconBtn("mic", "Dictar", () => {
    if (rec) return void rec.stop();
    rec = new Speech();
    rec.lang = "es-PE";
    rec.onresult = (ev) => {
      const said = [...ev.results].map((r) => r[0].transcript).join(" ").trim();
      if (!said) return;
      field.value = field.value.trim() ? `${field.value.trimEnd()} ${said}` : said[0].toUpperCase() + said.slice(1);
      field.dispatchEvent(new Event("input"));
    };
    rec.onerror = (ev) => ev.error === "not-allowed" && snack("Permite el micrófono en el navegador para dictar.");
    rec.onend = () => { rec = null; b.classList.remove("rec"); };
    b.classList.add("rec");
    rec.start();
  });
  return b;
}

export const withMic = (field) => el("div", { class: "with-mic" }, field, dictation(field));

/** "Especialidad: Estructuras · Supervisor · Empresa" */
export const personDetail = (p) => [p.specialtyId && get("specialties", p.specialtyId) && `Especialidad: ${get("specialties", p.specialtyId).name}`, p.role, p.company].filter(Boolean).join(" · ");
export const peopleOf = (projectId) => rows("people").filter((p) => p.projectId === projectId);
export const newPerson = (projectId, name = "", specialtyId = null) =>
  rowFor("people", { id: uuid(), projectId, name, company: "", role: "", specialtyId, email: "", phone: "" });

/** Especialidad de primer nivel de un plano. */
export function docSpecialty(doc) {
  return topSpecialty(new Map(rows("specialties").map((s) => [s.id, s])), doc?.specialtyId);
}

/**
 * Campo de persona: se escribe libre o se elige del catálogo del proyecto. Las personas de la
 * especialidad del plano salen primero. Si lo escrito no está en el catálogo, ofrece agregarlo.
 */
export function personField({ value = "", projectId, preferred = null, placeholder = "", oninput }) {
  const input = el("input", { value, placeholder, autocomplete: "off", role: "combobox", "aria-expanded": "false" });
  const list = el("div", { class: "combo-list", hidden: true });
  let typing = false;
  const set = (v) => { input.value = v; oninput?.(v); };
  const hide = () => { list.hidden = true; input.setAttribute("aria-expanded", "false"); };
  function show() {
    const q = input.value.trim().toLowerCase();
    const all = peopleOf(projectId).filter((p) => p.name.trim());
    const found = all
      .filter((p) => !typing || !q || [p.name, p.company, p.role].some((s) => (s || "").toLowerCase().includes(q)))
      .sort((a, b) => (a.specialtyId !== preferred) - (b.specialtyId !== preferred) || a.name.localeCompare(b.name))
      .slice(0, 30);
    const options = found.map((p) => el("button", { type: "button", onclick: () => { set(p.name); hide(); } }, el("span", {}, p.name), el("small", {}, personDetail(p))));
    if (q && !all.some((p) => p.name.trim().toLowerCase() === q)) {
      const name = input.value.trim();
      options.push(el("button", { type: "button", class: "add", onclick: () => { commit([newPerson(projectId, name, preferred)], projectId); hide(); snack(`${name} se agregó al catálogo de responsables.`); } }, icon("personAdd", 18), `Agregar «${name}» al catálogo`));
    }
    list.replaceChildren(...options);
    list.hidden = !options.length;
    input.setAttribute("aria-expanded", String(!list.hidden));
  }
  input.addEventListener("focus", () => { typing = false; show(); });
  input.addEventListener("input", () => { typing = true; oninput?.(input.value); show(); });
  input.addEventListener("keydown", (ev) => { if (ev.key === "Escape" && !list.hidden) { ev.stopPropagation(); ev.preventDefault(); hide(); } });
  const box = el("div", { class: "combo" }, input, list);
  box.addEventListener("focusout", (ev) => { if (!box.contains(ev.relatedTarget)) hide(); });
  // Que tocar una opción no le quite el foco al campo antes del clic.
  list.addEventListener("pointerdown", (ev) => ev.preventDefault());
  return { root: box, input };
}
