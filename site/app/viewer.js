// Visor del plano, como ViewerScreen de la app: pines, lista de observaciones, anotaciones y mediciones.
import { commit, get, refreshBeforeNumbering, rowFor, rows, store, uuid } from "./core.js";
import * as A from "./annot.js";
import * as M from "./measure.js";
import { buildTree, newPin, pinCode, softDelete, restore } from "./model.js";
import { loadPdf, renderPage } from "./pdf.js";
import { MEASURE, STATUS, btn, chip, dialog, dot, el, icon, iconBtn, inputDialog, marker, plural, snack, statusCounts, statusLabel } from "./ui.js";
import { $, go, setTop } from "./shell.js";
import { closeFicha, refreshFicha, renderFicha } from "./ficha.js";

const SVG_NS = "http://www.w3.org/2000/svg";
const ZMIN = 0.15, ZMAX = 16, FOCUS_ZOOM = 2.5, LOUPE = 132, LOUPE_MAG = 3;

let doc = null; // plano abierto
let selected = null; // id del pin abierto
let job = 0; // para descartar cargas de un plano que ya se cerró
let zoom = 1;
let fitted = 1;
let laidOut = 0; // ancho base con el que se armaron las hojas
let curPage = 0;
let filter = null; // null = todas
let placing = false; // esperando el toque donde va el pin nuevo
let tool = null; // null | { kind: "measure"|"annot", name }
let color = A.ANNOT_COLORS[0];
let draft = null; // { page, points }
let gesture = null; // dibujo o arrastre en curso
let draggingPin = false;
const sheets = new Map(); // hoja → { box, svg, marks, page, w, h, cw, ch, canvas, q, job }

const pageCount = () => doc?.pageCount || 1;
const pinsOfDoc = () => rows("pins").filter((p) => p.documentId === doc.id).sort((a, b) => a.pageIndex - b.pageIndex || (a.isRfi ? 1 : 0) - (b.isRfi ? 1 : 0) || a.number - b.number || (a.rfiNumber || 0) - (b.rfiNumber || 0));
const scaleOf = (i) => get("page_scales", `${doc.id}:${i}`);
const { scaleText } = M;
const measuresOn = (i) => rows("measurements").filter((m) => m.documentId === doc.id && m.pageIndex === i);
const annotsOn = (i) => rows("annotations").filter((a) => a.documentId === doc.id && a.pageIndex === i).sort((a, b) => a.createdAt - b.createdAt);
const save = (list) => commit(list, doc.projectId);
const measuring = () => tool?.kind === "measure";
const annotating = () => tool?.kind === "annot";

// ------------------------------------------------------------------ abrir y cerrar

export async function showDoc(docId, pinId) {
  const next = get("documents", docId);
  if (!next) return go("");
  if (doc?.id === docId) {
    if (pinId !== selected) select(pinId);
    return;
  }
  doc = next;
  filter = null;
  selected = null;
  placing = false;
  tool = draft = gesture = null;
  curPage = 0;
  drawSide();
  drawChrome();
  drawToolbar();
  select(pinId, false);
  if (await load() && pinId) focusPin(get("pins", pinId));
}

export function closeDoc() {
  closeFicha();
  doc = null;
  job++;
  sheets.clear();
  $("pages").replaceChildren();
}

async function load() {
  const mine = ++job;
  const pages = $("pages");
  sheets.clear();
  watcher.disconnect();
  pages.replaceChildren(el("p", { class: "muted loading" }, el("i", { class: "spin" }), "Abriendo plano…"));
  pages.style.transform = "";
  let pdf;
  try {
    pdf = await loadPdf(doc.filePath);
  } catch (e) {
    if (mine === job) pages.replaceChildren(el("p", { class: "error loading" }, e.message === "SESSION" ? "La sesión venció. Vuelve a entrar." : "El plano aún no está en la nube. Abre la app del celular con internet para que se suba."));
    return false;
  }
  const list = [];
  for (let i = 0; i < pageCount(); i++) {
    try { list.push(await pdf.getPage((doc.firstPage || 0) + i + 1)); } catch { break; }
  }
  if (mine !== job) return false;
  pages.replaceChildren();
  laidOut = baseWidth();
  pages.style.width = `${laidOut}px`;
  list.forEach((page, i) => {
    const v = page.getViewport({ scale: 1 });
    const cw = laidOut, ch = (laidOut * v.height) / v.width;
    const box = el("div", { class: "page", "data-i": String(i) }, el("div", { class: "paper" }));
    box.style.width = `${cw}px`;
    box.style.height = `${ch}px`;
    const svg = svgEl("svg", { class: "overlay", viewBox: `0 0 ${cw} ${ch}` });
    const marks = el("div", { class: "marks" });
    box.append(svg, marks);
    pages.append(box);
    sheets.set(i, { box, svg, marks, page, w: v.width, h: v.height, cw, ch, canvas: null, q: 0, job: 0 });
    drawSheet(i);
    watcher.observe(box);
  });
  fit();
  drawChrome();
  return true;
}

const baseWidth = () => Math.max(280, Math.min($("stage").clientWidth - 24, 1400));

/** Los datos cambiaron (aquí o en el celular): se redibuja sin perder el zoom ni la posición. */
export function refreshViewer(remote) {
  if (!doc) return;
  const fresh = get("documents", doc.id);
  if (!fresh) return go(get("projects", doc.projectId) ? `proyecto/${doc.projectId}` : "");
  doc = fresh;
  if (selected && !get("pins", selected)) go(`plano/${doc.id}`);
  if (!draggingPin) sheets.forEach((_, i) => drawSheet(i));
  if (selected) refreshFicha(remote);
  else drawList();
  drawChrome();
  if (!tool && !placing) drawToolbar();
  const now = sideState();
  if (now !== sideShown) drawSide();
}

// ------------------------------------------------------------------ zoom y nitidez

function applyZoom() {
  const pages = $("pages"), sizer = $("sizer");
  pages.style.setProperty("--z", zoom);
  pages.style.transform = `scale(${zoom})`;
  sizer.style.width = `${pages.offsetWidth * zoom}px`;
  sizer.style.height = `${pages.offsetHeight * zoom}px`;
  $("zoom-label").textContent = `${Math.round((zoom / fitted) * 100)}%`;
  clearTimeout(applyZoom.timer);
  applyZoom.timer = setTimeout(sharpen, 200);
}

/** Cambia el zoom dejando quieto el punto (cx, cy) de la pantalla. */
function zoomAt(next, cx, cy) {
  next = Math.min(ZMAX, Math.max(ZMIN, next));
  if (next === zoom) return;
  const stage = $("stage"), sizer = $("sizer");
  const r = stage.getBoundingClientRect();
  const x = cx ?? r.left + r.width / 2, y = cy ?? r.top + r.height / 2;
  const before = sizer.getBoundingClientRect();
  const fx = (x - before.left) / zoom, fy = (y - before.top) / zoom;
  zoom = next;
  applyZoom();
  const after = sizer.getBoundingClientRect();
  stage.scrollLeft += after.left + fx * zoom - x;
  stage.scrollTop += after.top + fy * zoom - y;
}

/** La hoja completa a la vista, como al abrir un plano en la app. */
function fit() {
  const s = sheets.get(curPage);
  if (!s) return;
  zoom = fitted = Math.max(ZMIN, Math.min(1, ($("stage").clientHeight - 32) / s.ch));
  applyZoom();
  scrollToPage(curPage);
}

function scrollToPage(i) {
  const s = sheets.get(i), stage = $("stage");
  if (!s) return;
  stage.scrollTop += s.box.getBoundingClientRect().top - stage.getBoundingClientRect().top - 16;
  stage.scrollLeft = ($("sizer").offsetWidth - stage.clientWidth) / 2;
}

const visible = new Set();
const watcher = new IntersectionObserver((entries) => {
  for (const e of entries) e.isIntersecting ? visible.add(+e.target.dataset.i) : visible.delete(+e.target.dataset.i);
  clearTimeout(watcher.timer);
  watcher.timer = setTimeout(sharpen, 60);
}, { root: document.getElementById("stage"), rootMargin: "50%" });

/** Dibuja las hojas a la vista con la resolución que pide el zoom, para que no se vean borrosas. */
async function sharpen() {
  const dpr = devicePixelRatio || 1;
  for (const i of [...visible]) {
    const s = sheets.get(i);
    if (!s) continue;
    // Tope de ~36 millones de píxeles por hoja: más que eso algunos navegadores no lo dibujan.
    const limit = Math.min(8000 / Math.max(s.cw, s.ch), Math.sqrt(36e6 / (s.cw * s.ch))) / dpr;
    const q = Math.min(Math.max(1, zoom), Math.max(0.5, limit));
    if (Math.abs(q - s.q) < 0.08) continue;
    const mine = ++s.job;
    try {
      const canvas = await renderPage(s.page, s.cw * dpr * q);
      if (mine !== s.job || !s.box.isConnected) continue;
      s.box.querySelector(".paper").replaceChildren(canvas);
      s.canvas = canvas;
      s.q = q;
    } catch {}
  }
}

// ------------------------------------------------------------------ barras

function drawChrome() {
  const pins = pinsOfDoc();
  const scale = scaleText(scaleOf(curPage));
  setTop({
    back: `proyecto/${doc.projectId}`, title: doc.name,
    sub: [`Página ${curPage + 1} de ${pageCount()}`, plural(pins.length, "observación", "observaciones"), scale && `Escala ${scale}`].filter(Boolean).join(" · "),
    actions: [
      iconBtn("list", "Lista de observaciones", () => (selected ? go(`plano/${doc.id}`) : $("panel").classList.toggle("open")), "only-phone"),
      iconBtn("menu", "Otros planos", () => $("workspace").classList.toggle("nav-open"), "only-small"),
      iconBtn("share", "Exportar informe", async () => (await import("./report.js")).exportDialog(doc.projectId, doc.id)),
    ],
  });
  $("b-annot").classList.toggle("on", annotating());
  $("b-measure").classList.toggle("on", measuring());
  $("b-pin").classList.toggle("on", placing);
  $("strip").replaceChildren(...(pageCount() > 1 ? Array.from({ length: pageCount() }, (_, i) => el("button", { type: "button", class: i === curPage ? "on" : "", "aria-label": `Página ${i + 1}`, onclick: () => { curPage = i; scrollToPage(i); drawChrome(); } }, String(i + 1))) : []));
}

let sideShown = "";
/** Lo que se ve en el árbol lateral, para rehacerlo solo si algo de eso cambió. */
const sideState = () => JSON.stringify([
  rows("documents").filter((d) => d.projectId === doc.projectId).map((d) => [d.id, d.name, d.specialtyId]),
  rows("specialties").filter((s) => s.projectId === doc.projectId).map((s) => [s.id, s.name, s.parentId, s.colorArgb]),
  rows("pins").map((p) => [p.documentId, p.status]),
]);

/** Otros planos del proyecto, por carpeta. */
function drawSide() {
  sideShown = sideState();
  const mine = rows("documents").filter((d) => d.projectId === doc.projectId).sort((a, b) => a.importedAt - b.importedAt);
  const tree = buildTree(rows("specialties").filter((s) => s.projectId === doc.projectId).sort((a, b) => a.sortOrder - b.sortOrder), mine);
  const q = $("doc-search").value.trim().toLowerCase();
  const node = (n) => {
    const docs = n.documents.filter((d) => d.name.toLowerCase().includes(q));
    const kids = n.children.map(node).filter(Boolean);
    if (!docs.length && !kids.length) return null;
    return el("details", { open: true }, el("summary", {}, dot(n.folder?.colorArgb), n.folder?.name ?? "Sin especialidad"),
      docs.map((d) => el("button", { type: "button", class: `doc ${d.id === doc.id ? "active" : ""}`, onclick: () => { $("workspace").classList.remove("nav-open"); go(`plano/${d.id}`); } }, el("span", {}, d.name), statusCounts(rows("pins").filter((p) => p.documentId === d.id)))), kids);
  };
  $("side-tree").replaceChildren(...tree.map(node).filter(Boolean));
}

function setTool(next) {
  tool = next;
  draft = gesture = null;
  if (next) {
    placing = false;
    if (selected) go(`plano/${doc.id}`);
  }
  sheets.forEach((_, i) => drawSheet(i));
  drawChrome();
  drawToolbar();
}

function drawToolbar() {
  const bar = $("toolbar");
  const stage = $("stage");
  stage.classList.toggle("drawing", !!tool || placing);
  bar.hidden = false;
  if (placing) {
    return bar.replaceChildren(el("div", { class: "row between" }, el("span", {}, "Toca en el plano dónde va la observación o el RFI."), btn("Cancelar", () => { placing = false; drawChrome(); drawToolbar(); }, { kind: "text" })));
  }
  if (measuring()) {
    const n = draft?.points.length ?? 0;
    const s = draft && sheets.get(draft.page);
    const sc = scaleOf(draft?.page ?? curPage);
    const live = n > 1 && sc && tool.name !== "SCALE" ? M.formatValue(tool.name, M.measureValue(tool.name, draft.points, s.w, s.h, sc.metersPerPoint)) : "";
    const help = { SCALE: "Marca dos puntos cuya distancia real conozcas", DISTANCE: "Marca dos puntos", POLYLINE: "Marca los puntos y termina", AREA: "Marca los vértices y termina" }[tool.name];
    return bar.replaceChildren(
      el("div", { class: "row between" },
        el("span", {}, el("strong", {}, sc ? `Escala ${scaleText(sc)}` : "Sin escala"), ` · ${help}. Arrastra un punto para corregirlo.`),
        el("span", { class: "row" }, live && el("strong", { class: "live" }, live), iconBtn("close", "Salir de mediciones", () => setTool(null)))),
      el("div", { class: "chips" },
        chip("Calibrar", tool.name === "SCALE", () => setTool({ kind: "measure", name: "SCALE" })),
        chip("Escala 1:N", false, ratioDialog),
        Object.entries(MEASURE).map(([k, l]) => chip(l, tool.name === k, () => needScale() || setTool({ kind: "measure", name: k }))),
        n > 0 && btn("Quitar punto", () => { draft.points.pop(); drawSheet(draft.page); drawToolbar(); }, { ic: "undo", kind: "text" }),
        (tool.name === "POLYLINE" && n > 1 || tool.name === "AREA" && n > 2) && btn("Terminar", finishDraft, { ic: "check" })),
    );
  }
  if (annotating()) {
    const last = annotsOn(curPage).at(-1);
    const names = { CLOUD: "cloud", ARROW: "arrow", RECT: "rect", TEXT: "text", PEN: "pen" };
    return bar.replaceChildren(
      el("div", { class: "row between" },
        el("span", {}, `${{ TEXT: "Toca donde va el texto", PEN: "Dibuja sobre el plano" }[tool.name] ?? "Arrastra para dibujar"} · toca una anotación para editarla`),
        el("span", { class: "row" }, last && iconBtn("undo", "Deshacer última anotación", () => save(softDelete(store, "annotations", last.id))), iconBtn("close", "Salir de anotaciones", () => setTool(null)))),
      el("div", { class: "row" },
        Object.entries(names).map(([k, ic]) => iconBtn(ic, A.ANNOT_LABEL[k], () => setTool({ kind: "annot", name: k }), tool.name === k ? "on" : "")),
        colorDots(color, (c) => { color = c; drawToolbar(); })),
    );
  }
  if (doc && !rows("pins").some((p) => p.documentId === doc.id)) return bar.replaceChildren("Mantén pulsado en el plano para añadir una observación.");
  bar.hidden = true;
}

const colorDots = (value, run) => el("span", { class: "colors small" }, A.ANNOT_COLORS.map((c) => {
  const b = el("button", { type: "button", class: c === value ? "on" : "", "aria-label": "Color", "aria-pressed": String(c === value), onclick: () => run(c) });
  b.style.background = A.argbToCss(c);
  return b;
}));

// ------------------------------------------------------------------ dibujo de cada hoja

function svgEl(name, attrs = {}, text) {
  const e = document.createElementNS(SVG_NS, name);
  for (const [k, v] of Object.entries(attrs)) if (v != null) e.setAttribute(k, v);
  if (text != null) e.textContent = text;
  return e;
}

function annotNodes(a, cw, ch) {
  const points = Array.isArray(a.points) ? a.points : M.decode(a.points);
  const c = A.argbToCss(a.colorArgb), weight = a.weight || 1;
  if (a.type === "TEXT") {
    if (!points.length) return [];
    const size = A.textSize(cw, ch, weight);
    const b = A.textBox({ x: points[0].x * cw, y: points[0].y * ch }, a.text, size);
    return [
      svgEl("rect", { x: b.x, y: b.y, width: b.w, height: b.h, fill: "#fffffff0", stroke: c, "stroke-width": A.strokeWidth(cw, ch, 0.6) }),
      ...b.lines.map((l, i) => svgEl("text", { x: b.x + size * 0.3, y: b.y + (i + 1) * size * 1.25 - size * 0.1, "font-size": size, "font-weight": 700, fill: c, textLength: l.length > 3 ? b.w - size * 0.6 : undefined, lengthAdjust: "spacingAndGlyphs" }, l)),
    ];
  }
  const s = A.shape(a.type, points, cw, ch, weight);
  if (!s) return [];
  const str = (pts) => pts.map((p) => `${p.x.toFixed(2)},${p.y.toFixed(2)}`).join(" ");
  return [
    svgEl(s.closed ? "polygon" : "polyline", { points: str(s.line), fill: "none", stroke: c, "stroke-width": s.sw, "stroke-linecap": "round", "stroke-linejoin": "round" }),
    s.head && svgEl("polygon", { points: str(s.head), fill: c }),
  ].filter(Boolean);
}

function drawSheet(i) {
  const s = sheets.get(i);
  if (!s || !doc) return;
  const { svg, marks, cw, ch } = s;
  const str = (pts) => pts.map((p) => `${(p.x * cw).toFixed(2)},${(p.y * ch).toFixed(2)}`).join(" ");
  const cross = (p, cls) => svgEl("circle", { cx: p.x * cw, cy: p.y * ch, class: cls });
  const nodes = annotsOn(i).flatMap((a) => annotNodes(a, cw, ch));
  if (gesture?.kind === "annot" && gesture.page === i && gesture.moved) nodes.push(...annotNodes({ type: tool.name, points: gesture.points, colorArgb: color }, cw, ch));

  const labels = [];
  for (let m of measuresOn(i)) {
    if (gesture?.kind === "saved" && gesture.m.id === m.id) {
      m = { ...m, points: M.encode(gesture.points), value: M.measureValue(m.type, gesture.points, s.w, s.h, scaleOf(i)?.metersPerPoint ?? 0) };
    }
    const pts = M.decode(m.points);
    if (!pts.length) continue;
    nodes.push(svgEl(m.type === "AREA" ? "polygon" : "polyline", { points: str(pts), class: m.type === "AREA" ? "m-area" : "m-line" }), ...pts.map((p) => cross(p, "m-dot")));
    const at = M.measureAnchor(m.type, pts);
    const l = el("button", { type: "button", class: "mlabel", onclick: (ev) => { ev.stopPropagation(); measureDialog(m); } }, `${m.label ? `${m.label}: ` : ""}${M.formatValue(m.type, m.value)}`);
    l.style.left = `${at.x * 100}%`;
    l.style.top = `${at.y * 100}%`;
    labels.push(l);
  }
  if (draft?.page === i && draft.points.length) {
    const area = tool?.name === "AREA" && draft.points.length > 2;
    nodes.push(svgEl(area ? "polygon" : "polyline", { points: str(draft.points), class: area ? "d-area" : "d-line" }), ...draft.points.map((p) => cross(p, "d-dot")));
  }
  svg.replaceChildren(...nodes);

  const pins = pinsOfDoc().filter((p) => p.pageIndex === i && (!filter || p.status === filter));
  marks.replaceChildren(...labels, ...pins.map((p) => {
    const e = marker(p, `pin ${p.id === selected ? "sel" : ""}`);
    e.dataset.id = p.id;
    e.tabIndex = 0;
    e.setAttribute("role", "button");
    e.title = `${pinCode(p)} · ${p.title || "Sin título"} (mantén pulsado para moverlo)`;
    e.setAttribute("aria-label", `${pinCode(p)} ${p.title}`);
    e.style.left = `${p.x * 100}%`;
    e.style.top = `${p.y * 100}%`;
    e.addEventListener("keydown", (ev) => ev.key === "Enter" && openPin(p.id));
    return e;
  }));
}

// ------------------------------------------------------------------ pines

const openPin = (id) => go(`plano/${doc.id}/${id}`);

function select(id, focus = false) {
  selected = id && get("pins", id) ? id : null;
  const panel = $("panel");
  panel.classList.toggle("ficha-open", !!selected);
  if (selected) {
    panel.classList.remove("open");
    renderFicha(panel, selected, { onclose: () => go(`plano/${doc.id}`), ondelete: removePin });
  } else {
    closeFicha();
    drawList();
  }
  sheets.forEach((_, i) => drawSheet(i));
  if (focus && selected) focusPin(get("pins", selected));
}

/** Centra la vista en un pin con zoom de detalle. */
function focusPin(p) {
  const s = p && sheets.get(p.pageIndex);
  if (!s) return;
  curPage = p.pageIndex;
  zoom = Math.min(ZMAX, Math.max(zoom, fitted * FOCUS_ZOOM));
  applyZoom();
  const stage = $("stage"), r = s.box.getBoundingClientRect(), v = stage.getBoundingClientRect();
  stage.scrollLeft += r.left + p.x * r.width - (v.left + v.width / 2);
  stage.scrollTop += r.top + p.y * r.height - (v.top + v.height / 2);
  drawChrome();
}

function drawList() {
  if (!doc || selected) return;
  const pins = pinsOfDoc();
  const shown = pins.filter((p) => !filter || p.status === filter);
  const photos = new Map();
  for (const f of rows("photos")) photos.set(f.pinId, (photos.get(f.pinId) ?? 0) + 1);
  const setFilter = (f) => { filter = f; drawList(); sheets.forEach((_, i) => drawSheet(i)); };
  const panel = $("panel");
  const top = panel.querySelector(".plan-list")?.scrollTop ?? 0;
  const list = el("div", { class: "plan-list" }, shown.length ? shown.map((p) =>
    el("button", { type: "button", class: "pitem", onclick: () => { focusPin(p); openPin(p.id); } },
      marker(p),
      el("span", { class: "grow" }, el("strong", {}, `${pinCode(p)} · ${p.title || "Sin título"}`), el("small", { class: "muted" }, [`Pág. ${p.pageIndex + 1}`, statusLabel(p.status, p.isRfi), p.note].filter(Boolean).join(" · "))),
      photos.has(p.id) && el("span", { class: "row small muted" }, icon("camera", 16), String(photos.get(p.id)))))
    : el("p", { class: "muted pad" }, pins.length ? "Ninguna observación con ese estado." : "Todavía no hay observaciones en este plano."));
  panel.replaceChildren(
    el("div", { class: "panel-head" },
      el("div", { class: "row between" }, el("h3", {}, `Observaciones (${pins.length})`), iconBtn("close", "Cerrar", () => panel.classList.remove("open"), "only-phone")),
      el("div", { class: "chips" }, chip("Todas", !filter, () => setFilter(null)), Object.entries(STATUS).map(([k, l]) => chip(l, filter === k, () => setFilter(filter === k ? null : k), { "data-s": k })))),
    list,
  );
  list.scrollTop = top;
}

/** Al crear un pin se elige primero qué es: observación (se subsana) o RFI (se responde). */
function askNewPin({ page, x, y }) {
  placing = false;
  drawChrome();
  drawToolbar();
  const at = doc;
  const create = (rfi) => async () => {
    await refreshBeforeNumbering();
    const p = newPin(store, at.projectId, { id: uuid(), documentId: at.id, pageIndex: page, x, y, rfi });
    commit([rowFor("pins", p)], at.projectId);
    filter = null;
    go(`plano/${at.id}/${p.id}`);
  };
  const option = (ic, cls, title, text, run) => el("button", { type: "button", class: "choice", onclick: () => { d.close(); run(); } }, el("span", { class: cls }, icon(ic, 26)), el("span", {}, el("strong", {}, title), el("small", { class: "muted" }, text)));
  const d = dialog({
    title: "¿Qué vas a registrar?",
    body: [
      option("warn", "ask", "Observación", "Algo que el responsable debe corregir o subsanar", create(false)),
      option("help", "", "RFI (consulta)", "Una pregunta al proyectista que espera respuesta", create(true)),
    ],
    actions: [{ label: "Cancelar" }],
  });
}

function removePin(p) {
  const projectId = doc.projectId;
  go(`plano/${doc.id}`);
  commit(softDelete(store, "pins", p.id), projectId);
  snack(`${pinCode(p)} eliminada`, { label: "Deshacer", run: () => commit(restore(store, "pins", p.id), projectId) });
}

// ------------------------------------------------------------------ mediciones

const needScale = () => {
  if (scaleOf(curPage)) return false;
  snack("Primero calibra la escala de esta hoja.");
  return true;
};

/** Guarda la escala de la hoja y recalcula las mediciones que ya tenía. */
function saveScale(i, method, metersPerPoint, ratioLabel) {
  const s = sheets.get(i);
  setTool({ kind: "measure", name: "DISTANCE" });
  save([
    rowFor("page_scales", { ...get("page_scales", `${doc.id}:${i}`), documentId: doc.id, pageIndex: i, method, metersPerPoint, displayUnit: "M", ratioLabel }),
    ...measuresOn(i).map((m) => rowFor("measurements", { ...m, value: M.measureValue(m.type, M.decode(m.points), s.w, s.h, metersPerPoint) })),
  ]);
  drawToolbar();
  snack(`Escala ${ratioLabel} guardada para la página ${i + 1}.`);
}

function ratioDialog() {
  const i = curPage;
  const n = el("input", { type: "number", min: "1", step: "any", value: "50" });
  dialog({
    title: "Escala 1:N", body: [el("label", {}, "Escala del plano, 1:", n), el("p", { class: "muted small" }, "Solo es correcta si el PDF está a tamaño real de papel.")],
    actions: [{ label: "Cancelar" }, { label: "Aplicar", submit: true, run: () => { if (!(+n.value > 0)) return false; saveScale(i, "RATIO", M.metersPerPointFromRatio(+n.value), `1:${Math.round(+n.value)}`); } }],
  });
  n.select();
}

function finishDraft() {
  const { page, points } = draft;
  const s = sheets.get(page);
  if (tool.name === "SCALE") {
    const real = el("input", { type: "number", min: "0", step: "any", placeholder: "Ej. 5.40" });
    dialog({
      title: "Distancia real", body: el("label", {}, "Distancia entre los dos puntos, en metros", real),
      actions: [{ label: "Cancelar" }, { label: "Guardar", submit: true, run: () => {
        if (!(+real.value > 0)) return false;
        const mpp = M.metersPerPointFromTwoPoints(points[0], points[1], s.w, s.h, +real.value);
        if (!mpp) return void snack("Los dos puntos están demasiado juntos. Vuelve a intentarlo.");
        saveScale(page, "TWO_POINTS", mpp, `1:${Math.round(M.ratioOf(mpp))}`);
      } }],
      onclose: () => { if (tool?.name === "SCALE") { draft = null; drawSheet(page); drawToolbar(); } },
    });
    return real.focus();
  }
  const sc = scaleOf(page);
  draft = null;
  save([rowFor("measurements", { id: uuid(), documentId: doc.id, pageIndex: page, type: tool.name, points: M.encode(points), value: M.measureValue(tool.name, points, s.w, s.h, sc.metersPerPoint), unit: "M", label: "", pinId: null, createdAt: Date.now() })]);
  drawToolbar();
}

function measureDialog(m) {
  const label = el("input", { value: m.label || "", placeholder: "Ej. Ancho de pasadizo" });
  dialog({
    title: `${MEASURE[m.type]}: ${M.formatValue(m.type, m.value)}`, body: el("label", {}, "Etiqueta", label),
    actions: [
      { label: "Borrar", kind: "text danger", run: () => { save(softDelete(store, "measurements", m.id)); snack("Medición borrada", { label: "Deshacer", run: () => save(restore(store, "measurements", m.id)) }); } },
      { label: "Cancelar" }, { label: "Guardar", submit: true, run: () => save([rowFor("measurements", { ...get("measurements", m.id), label: label.value.trim() })]) },
    ],
  });
  label.focus();
}

// ------------------------------------------------------------------ anotaciones

const addAnnotation = (page, type, points, text = "") =>
  save([rowFor("annotations", { id: uuid(), documentId: doc.id, pageIndex: page, type, points: M.encode(points), text, colorArgb: color, weight: 1, createdAt: Date.now() })]);

function editAnnotation(a) {
  let c = a.colorArgb, weight = a.weight || 1;
  const text = el("textarea", { rows: 2, value: a.text || "" });
  const opts = el("div", {});
  const draw = () => opts.replaceChildren(
    el("div", { class: "label" }, "Color"), colorDots(c, (v) => { c = v; draw(); }),
    el("div", { class: "label" }, a.type === "TEXT" ? "Tamaño" : "Grosor"),
    el("div", { class: "chips" }, [[0.6, "Fino"], [1, "Normal"], [1.8, "Grueso"]].map(([w, l]) => chip(l, Math.abs(w - weight) < 0.01, () => { weight = w; draw(); }))),
  );
  draw();
  dialog({
    title: A.ANNOT_LABEL[a.type], body: [a.type === "TEXT" && text, opts],
    actions: [
      { label: "Borrar", kind: "text danger", run: () => { save(softDelete(store, "annotations", a.id)); snack(`${A.ANNOT_LABEL[a.type]} borrada`, { label: "Deshacer", run: () => save(restore(store, "annotations", a.id)) }); } },
      { label: "Cancelar" },
      { label: "Guardar", submit: true, run: () => { if (a.type === "TEXT" && !text.value.trim()) return false; save([rowFor("annotations", { ...get("annotations", a.id), colorArgb: c, weight, text: a.type === "TEXT" ? text.value.trim() : a.text })]); } },
    ],
  });
}

// ------------------------------------------------------------------ gestos

/** Hoja y posición 0..1 bajo un punto de la pantalla (o de [only], recortada a sus bordes). */
function locate(cx, cy, only = null) {
  for (const [i, s] of sheets) {
    if (only != null && i !== only) continue;
    const r = s.box.getBoundingClientRect();
    if (only == null && (cx < r.left || cx > r.right || cy < r.top || cy > r.bottom)) continue;
    return { page: i, x: Math.min(1, Math.max(0, (cx - r.left) / r.width)), y: Math.min(1, Math.max(0, (cy - r.top) / r.height)), r };
  }
  return null;
}

/** Lupa sobre el punto que se está fijando, con una cruz en el lugar exacto. */
function drawLoupe(cx, cy) {
  const c = $("loupe");
  const p = gesture?.at;
  const s = p && sheets.get(gesture.page);
  c.hidden = !s?.canvas;
  if (c.hidden) return;
  const dpr = devicePixelRatio || 1;
  c.width = c.height = LOUPE * dpr;
  const g = c.getContext("2d");
  g.scale(dpr, dpr);
  g.fillStyle = "#fff";
  g.fillRect(0, 0, LOUPE, LOUPE);
  const k = s.cw * zoom * LOUPE_MAG, kh = s.ch * zoom * LOUPE_MAG; // tamaño de la hoja dentro de la lupa
  g.drawImage(s.canvas, LOUPE / 2 - p.x * k, LOUPE / 2 - p.y * kh, k, kh);
  g.strokeStyle = "#1f6fd9";
  g.lineWidth = 1.5;
  g.beginPath();
  for (const [x, y] of [[0, 1], [1, 0]]) {
    g.moveTo(LOUPE / 2 - 18 * x, LOUPE / 2 - 18 * y);
    g.lineTo(LOUPE / 2 + 18 * x, LOUPE / 2 + 18 * y);
  }
  g.stroke();
  const host = c.parentElement.getBoundingClientRect();
  const above = cy - host.top - 56 - LOUPE;
  c.style.left = `${Math.min(host.width - LOUPE, Math.max(0, cx - host.left - LOUPE / 2))}px`;
  c.style.top = `${above >= 0 ? above : cy - host.top + 56}px`;
}

function toolDown(ev) {
  const at = locate(ev.clientX, ev.clientY);
  if (!at) return;
  const p = { x: at.x, y: at.y };
  const base = { page: at.page, r: at.r, x0: ev.clientX, y0: ev.clientY, moved: false };
  if (annotating()) {
    gesture = { ...base, kind: "annot", start: p, points: [p] };
    return;
  }
  // Si se toca cerca de un punto ya marcado, se arrastra ese punto.
  const reach = ev.pointerType === "mouse" ? 9 : 22;
  const near = (q) => Math.hypot((q.x - p.x) * at.r.width, (q.y - p.y) * at.r.height) < reach;
  const di = draft?.page === at.page ? draft.points.findIndex(near) : -1;
  if (di >= 0) gesture = { ...base, kind: "draft", index: di, from: draft.points[di], at: draft.points[di] };
  else {
    const m = scaleOf(at.page) && measuresOn(at.page).find((x) => M.decode(x.points).some(near));
    if (m) {
      const points = M.decode(m.points), index = points.findIndex(near);
      gesture = { ...base, kind: "saved", m, points, index, from: points[index], at: points[index] };
    } else gesture = { ...base, kind: "point", from: p, at: p };
  }
  drawLoupe(ev.clientX, ev.clientY);
}

function toolMove(ev) {
  const g = gesture;
  if (!g.moved && Math.hypot(ev.clientX - g.x0, ev.clientY - g.y0) > 4) g.moved = true;
  if (!g.moved) return;
  if (g.kind === "annot") {
    if (tool.name === "TEXT") return;
    const { x, y } = locate(ev.clientX, ev.clientY, g.page);
    if (tool.name === "PEN") g.points.push({ x, y });
    else g.points = [g.start, { x, y }];
    return drawSheet(g.page);
  }
  // El punto sigue al dedo sin saltar a la posición del toque.
  const clamp = (v) => Math.min(1, Math.max(0, v));
  g.at = { x: clamp(g.from.x + (ev.clientX - g.x0) / g.r.width), y: clamp(g.from.y + (ev.clientY - g.y0) / g.r.height) };
  if (g.kind === "draft") draft.points[g.index] = g.at;
  if (g.kind === "saved") g.points[g.index] = g.at;
  if (g.kind !== "point") drawSheet(g.page);
  drawLoupe(ev.clientX, ev.clientY);
}

function toolUp() {
  const g = gesture;
  gesture = null;
  $("loupe").hidden = true;
  const s = sheets.get(g.page);
  if (g.kind === "annot") {
    const px = { x: g.start.x * s.cw, y: g.start.y * s.ch };
    if (!g.moved || tool.name === "TEXT") {
      const found = annotsOn(g.page).reverse().find((a) => A.hit(a, s.cw, s.ch, px, 10 / zoom));
      if (found) editAnnotation(found);
      else if (tool.name === "TEXT") inputDialog({ title: "Texto en el plano", label: "Texto", placeholder: "Ej.: Verificar nivel de piso terminado", confirm: "Aceptar", multiline: true, run: (t) => addAnnotation(g.page, "TEXT", [g.start], t) });
      return;
    }
    const end = g.points.at(-1);
    const big = tool.name === "PEN" ? g.points.length > 2 : Math.hypot((end.x - g.start.x) * s.cw, (end.y - g.start.y) * s.ch) * zoom > 10;
    if (big) addAnnotation(g.page, tool.name, tool.name === "PEN" ? A.simplify(g.points, 0.0015 / zoom) : g.points);
    else drawSheet(g.page);
    return drawToolbar();
  }
  if (g.kind === "saved") {
    if (g.moved) save([rowFor("measurements", { ...get("measurements", g.m.id), points: M.encode(g.points), value: M.measureValue(g.m.type, g.points, s.w, s.h, scaleOf(g.page).metersPerPoint) })]);
    return;
  }
  if (g.kind === "point") {
    curPage = g.page;
    if (tool.name !== "SCALE" && needScale()) return;
    if (draft?.page !== g.page) draft = { page: g.page, points: [] };
    if (tool.name === "SCALE" && draft.points.length >= 2) return;
    draft.points.push(g.at);
  }
  drawSheet(g.page);
  if (draft.points.length === 2 && (tool.name === "SCALE" || tool.name === "DISTANCE")) finishDraft();
  drawToolbar();
}

function toolCancel() {
  const g = gesture;
  gesture = null;
  $("loupe").hidden = true;
  if (g?.kind === "draft") draft.points[g.index] = g.from;
  if (g) drawSheet(g.page);
}

export function wireViewer() {
  const stage = $("stage");
  const pointers = new Map();
  let pan = null, pinch = null, pinDrag = null, hold = null, suppressClick = false;
  const pair = () => { const [a, b] = [...pointers.values()]; return { d: Math.hypot(a.x - b.x, a.y - b.y), x: (a.x + b.x) / 2, y: (a.y + b.y) / 2 }; };

  stage.addEventListener("wheel", (ev) => {
    if (!sheets.size) return;
    ev.preventDefault();
    if (ev.shiftKey) return void (stage.scrollLeft += ev.deltaY || ev.deltaX);
    zoomAt(zoom * Math.exp(-ev.deltaY * (ev.ctrlKey ? 0.01 : 0.0016)), ev.clientX, ev.clientY);
  }, { passive: false });

  stage.addEventListener("pointerdown", (ev) => {
    if (!sheets.size || ev.button > 1 || ev.target.closest(".mlabel")) return;
    suppressClick = false;
    pointers.set(ev.pointerId, { x: ev.clientX, y: ev.clientY });
    clearTimeout(hold);
    if (pointers.size === 2) {
      if (gesture) toolCancel();
      pan = pinDrag = null;
      pinch = { ...pair(), z: zoom };
      suppressClick = true;
      return;
    }
    const mark = !tool && !placing && ev.target.closest(".pin");
    if (mark && ev.button === 0) {
      // Tocar abre la ficha; mantener pulsado y arrastrar mueve el pin.
      stage.setPointerCapture(ev.pointerId);
      pinDrag = { id: mark.dataset.id, e: mark, x: ev.clientX, y: ev.clientY, on: false, moved: false };
      hold = setTimeout(() => { if (pinDrag) { pinDrag.on = draggingPin = true; mark.classList.add("sel", "lift"); navigator.vibrate?.(20); } }, 350);
      return;
    }
    if (tool && ev.button === 0) {
      ev.preventDefault();
      stage.setPointerCapture(ev.pointerId);
      return toolDown(ev);
    }
    pan = { x: ev.clientX, y: ev.clientY, sl: stage.scrollLeft, st: stage.scrollTop, moved: false };
    if (ev.button === 0 && !tool && !placing) {
      hold = setTimeout(() => {
        const at = pan && !pan.moved && locate(pan.x, pan.y);
        if (!at) return;
        pan = null;
        pointers.clear();
        suppressClick = true;
        navigator.vibrate?.(20);
        askNewPin(at);
      }, 550);
    }
  });

  stage.addEventListener("pointermove", (ev) => {
    if (!pointers.has(ev.pointerId)) return;
    pointers.set(ev.pointerId, { x: ev.clientX, y: ev.clientY });
    if (pinch && pointers.size === 2) {
      const now = pair();
      zoomAt(pinch.z * (now.d / pinch.d), now.x, now.y);
      stage.scrollLeft -= now.x - pinch.x;
      stage.scrollTop -= now.y - pinch.y;
      Object.assign(pinch, { x: now.x, y: now.y });
    } else if (pinDrag) {
      if (Math.hypot(ev.clientX - pinDrag.x, ev.clientY - pinDrag.y) > 6) pinDrag.moved = true;
      if (!pinDrag.on) return void (pinDrag.moved && clearTimeout(hold));
      const at = locate(ev.clientX, ev.clientY, get("pins", pinDrag.id)?.pageIndex);
      if (!at) return;
      pinDrag.at = at;
      pinDrag.e.style.left = `${at.x * 100}%`;
      pinDrag.e.style.top = `${at.y * 100}%`;
    } else if (gesture) toolMove(ev);
    else if (pan) {
      const dx = ev.clientX - pan.x, dy = ev.clientY - pan.y;
      if (!pan.moved && Math.hypot(dx, dy) > 5) {
        pan.moved = true;
        clearTimeout(hold);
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
    clearTimeout(hold);
    const cancelled = ev.type === "pointercancel";
    if (pinDrag) {
      const d = pinDrag;
      pinDrag = null;
      draggingPin = false;
      suppressClick = true;
      const p = get("pins", d.id);
      if (d.on && d.at && p && !cancelled) commit([rowFor("pins", { ...p, x: d.at.x, y: d.at.y })], doc.projectId);
      else {
        if (d.on) drawSheet(p?.pageIndex);
        if (!d.moved && !cancelled) openPin(d.id);
      }
    } else if (gesture) {
      cancelled ? toolCancel() : toolUp();
      suppressClick = true;
    }
    if (pan?.moved) suppressClick = true;
    if (pointers.size < 2) pinch = null;
    if (!pointers.size) {
      pan = null;
      stage.classList.remove("panning");
    }
  };
  stage.addEventListener("pointerup", end);
  stage.addEventListener("pointercancel", end);
  // Con algunos navegadores el toque largo abre el menú del sistema encima del diálogo.
  stage.addEventListener("contextmenu", (ev) => ev.preventDefault());

  stage.addEventListener("click", (ev) => {
    if (suppressClick || !doc) return void (suppressClick = false);
    if (ev.target.closest(".mlabel, .pin") || tool) return;
    if (placing) {
      const at = locate(ev.clientX, ev.clientY);
      if (at) askNewPin(at);
    } else if (selected) go(`plano/${doc.id}`);
  });
  stage.addEventListener("dblclick", (ev) => {
    if (tool || placing || ev.target.closest(".pin, .mlabel")) return;
    if (zoom < fitted * 2) zoomAt(fitted * 3, ev.clientX, ev.clientY);
    else fit();
  });

  stage.addEventListener("scroll", () => {
    const mid = stage.getBoundingClientRect().top + stage.clientHeight / 2;
    for (const [i, s] of sheets) {
      const r = s.box.getBoundingClientRect();
      if (r.top <= mid && r.bottom >= mid && i !== curPage) {
        curPage = i;
        drawChrome();
        if (tool) drawToolbar();
        break;
      }
    }
  }, { passive: true });

  addEventListener("keydown", (ev) => {
    if (ev.key !== "Escape" || !doc || document.querySelector("dialog[open]")) return;
    if (draft) { const { page } = draft; draft = null; drawSheet(page); drawToolbar(); }
    else if (tool) setTool(null);
    else if (placing) { placing = false; drawChrome(); drawToolbar(); }
    else if (selected) go(`plano/${doc.id}`);
  });

  let resizing = null;
  addEventListener("resize", () => {
    clearTimeout(resizing);
    resizing = setTimeout(() => {
      if (!doc || !sheets.size || Math.abs(baseWidth() - laidOut) < 8) return;
      const keep = curPage;
      load().then((ok) => { if (ok) { curPage = keep; fit(); } });
    }, 250);
  });

  $("b-fit").onclick = fit;
  $("b-annot").onclick = () => setTool(annotating() ? null : { kind: "annot", name: "CLOUD" });
  $("b-measure").onclick = () => setTool(measuring() ? null : { kind: "measure", name: scaleOf(curPage) ? "DISTANCE" : "SCALE" });
  $("b-pin").onclick = () => { if (tool) setTool(null); placing = !placing; drawChrome(); drawToolbar(); };
  $("b-out").onclick = () => zoomAt(zoom / 1.3);
  $("b-in").onclick = () => zoomAt(zoom * 1.3);
  $("doc-search").oninput = drawSide;
  $("side-shade").onclick = () => $("workspace").classList.remove("nav-open");
}
