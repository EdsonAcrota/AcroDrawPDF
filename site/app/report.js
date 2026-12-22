// Informes del proyecto con el mismo contenido que los de la app (ProjectExporter): PDF, registro de RFI,
// HTML, Excel y ZIP; y los correos con lo pendiente de un responsable o de una especialidad.
import { fileBlob, get, rows } from "./core.js";
import * as A from "./annot.js";
import * as M from "./measure.js";
import { inFolder, isPending, pinCode, shownNumber } from "./model.js";
import { docPage, renderPage } from "./pdf.js";
import { HTML_CSS, HTML_JS } from "./report-assets.js";
import { EVENT, MEASURE, PRIORITY, STATUS, btn, chip, dialog, el, fmtDate, fmtDateTime, icon, isoDay, fromIsoDay, progressDialog, snack, statusLabel } from "./ui.js";

const CDN = "https://cdn.jsdelivr.net/npm/";
export const STATUS_COLOR = { OPEN: "#D93F3F", IN_PROGRESS: "#E59A1A", RESOLVED: "#2E9D5B", DISMISSED: "#7A808C" };

const scripts = new Map();
/** Carga una librería solo cuando hace falta. */
export function lib(path, name) {
  if (window[name]) return Promise.resolve(window[name]);
  if (!scripts.has(path)) {
    const p = new Promise((ok, fail) => {
      const s = el("script", { src: CDN + path });
      s.onload = () => ok(window[name]);
      s.onerror = () => fail(new Error("no se pudo cargar el generador (revisa tu conexión)"));
      document.head.append(s);
    });
    p.catch(() => scripts.delete(path));
    scripts.set(path, p);
  }
  return scripts.get(path);
}

const group = (list, key) => list.reduce((m, x) => m.set(x[key], [...(m.get(x[key]) ?? []), x]), new Map());
const safeName = (s) => s.replace(/[\\/:*?"<>|\s]+/g, "_").replace(/^_+|_+$/g, "").slice(0, 60) || "proyecto";
const safeFile = (s) => s.replace(/[\\/:*?"<>|]+/g, "_").trim().slice(-80) || "archivo";
const stamp = () => isoDay(Date.now()).replaceAll("-", "");

// ------------------------------------------------------------------ datos del informe

/** Todo lo de un proyecto, leído de una vez y ordenado como el árbol de carpetas. */
export class ReportData {
  constructor(projectId) {
    this.project = get("projects", projectId);
    this.folders = new Map(rows("specialties").filter((s) => s.projectId === projectId).map((s) => [s.id, s]));
    const key = (d) => {
      const chain = this.chain(d.specialtyId);
      return chain.length ? chain.map((f) => `${String(f.sortOrder).padStart(6, "0")}|${f.name.toLowerCase()}`).join("\u0001") : "~";
    };
    this.documents = rows("documents").filter((d) => d.projectId === projectId)
      .map((d) => [key(d), d]).sort(([a, x], [b, y]) => (a < b ? -1 : a > b ? 1 : 0) || x.name.localeCompare(y.name, "es", { numeric: true })).map(([, d]) => d);
    const ids = new Set(this.documents.map((d) => d.id));
    const own = (t) => group(rows(t).filter((r) => ids.has(r.documentId)), "documentId");
    this.pins = own("pins");
    for (const l of this.pins.values()) l.sort((a, b) => a.pageIndex - b.pageIndex || (a.isRfi ? 1 : 0) - (b.isRfi ? 1 : 0) || shownNumber(a) - shownNumber(b));
    this.measurements = own("measurements");
    this.annotations = own("annotations");
    this.photos = group(rows("photos").sort((a, b) => a.sortOrder - b.sortOrder || a.takenAt - b.takenAt), "pinId");
    this.events = group(rows("pin_events").sort((a, b) => a.createdAt - b.createdAt), "pinId");
    this.attachments = group(rows("attachments").sort((a, b) => a.createdAt - b.createdAt), "eventId");
    this.fields = rows("custom_fields").filter((f) => f.projectId === projectId).sort((a, b) => a.sortOrder - b.sortOrder);
    this.people = rows("people").filter((p) => p.projectId === projectId && p.name.trim());
    this.rfiOnly = false;
    this.footer = "Informe de observaciones";
    this.kicker = "INFORME DE OBSERVACIONES Y RFI";
    this.partial = false;
  }

  /** Copia con solo los pines que cumplen [keep] y sin mediciones; las anotaciones solo en esas hojas. */
  subset(footer, kicker, keep, extra = {}) {
    const d = Object.assign(Object.create(ReportData.prototype), this, { footer, kicker, partial: true, measurements: new Map() }, extra);
    d.pins = new Map([...this.pins].map(([id, l]) => [id, l.filter((p) => keep(p, id))]).filter(([, l]) => l.length));
    d.annotations = new Map([...this.annotations].map(([id, l]) => [id, l.filter((a) => d.pinsOf(id).some((p) => p.pageIndex === a.pageIndex))]));
    return d;
  }
  onlyRfi() {
    return this.subset("Registro de RFI", "REGISTRO DE RFI (SOLICITUDES DE INFORMACIÓN)", (p) => p.isRfi, { rfiOnly: true });
  }
  forAssignee(name, pinId) {
    const who = name.trim() || "Responsable";
    return this.subset(`Pendientes de ${who}`, `PENDIENTES ASIGNADOS A ${who.toUpperCase()}`, (p) =>
      pinId ? p.id === pinId : (p.assignee || "").trim().toLowerCase() === name.trim().toLowerCase() && isPending(p));
  }
  /** Pines de los planos de esa especialidad (y subcarpetas) y los asignados a sus responsables. */
  forSpecialty(id, { observations, rfis, pendingOnly }) {
    const name = this.folders.get(id)?.name ?? "Especialidad";
    const docFolder = new Map(this.documents.map((d) => [d.id, d.specialtyId]));
    const team = new Set(this.people.filter((p) => inFolder(this.folders, p.specialtyId, id)).map((p) => p.name.trim().toLowerCase()));
    const what = (observations && rfis ? "Observaciones y RFI" : rfis ? "RFI" : "Observaciones") + (pendingOnly ? " pendientes" : "");
    return this.subset(`${what} · ${name}`, `${what.toUpperCase()} · ${name.toUpperCase()}`, (p, docId) =>
      (p.isRfi ? rfis : observations) && (!pendingOnly || isPending(p)) && (inFolder(this.folders, docFolder.get(docId), id) || team.has((p.assignee || "").trim().toLowerCase())));
  }

  chain(folderId) {
    const out = [];
    for (let f = this.folders.get(folderId), n = 0; f && n < 50; f = this.folders.get(f.parentId), n++) out.unshift(f);
    return out;
  }
  folderPath(doc) { return this.chain(doc.specialtyId).map((f) => f.name).join(" › ") || "Sin especialidad"; }
  pinsOf(docId) { return this.pins.get(docId) ?? []; }
  measuresOf(docId) { return this.measurements.get(docId) ?? []; }
  annotsOn(docId, i) { return (this.annotations.get(docId) ?? []).filter((a) => a.pageIndex === i); }
  photosOf(pin) { return this.photos.get(pin.id) ?? []; }
  eventsOf(pin) { return this.events.get(pin.id) ?? []; }
  filesOf(event) { return this.attachments.get(event.id) ?? []; }
  fixesOf(pin) { return this.eventsOf(pin).filter((e) => e.type === "FIX"); }
  /** Páginas del plano que salen en el informe: con pines, mediciones o anotaciones. */
  pagesOf(doc) {
    return [...new Set([...this.pinsOf(doc.id), ...this.measuresOf(doc.id), ...(this.annotations.get(doc.id) ?? [])].map((x) => x.pageIndex))].sort((a, b) => a - b);
  }
  get withContent() { return this.documents.filter((d) => this.pagesOf(d).length); }
  get allPins() { return this.documents.flatMap((d) => this.pinsOf(d.id).map((pin) => ({ doc: d, pin }))); }
  get allMeasures() { return this.documents.flatMap((d) => this.measuresOf(d.id).map((m) => ({ doc: d, m }))); }
  get rfis() { return this.allPins.filter((x) => x.pin.isRfi).sort((a, b) => (a.pin.rfiNumber ?? 1e9) - (b.pin.rfiNumber ?? 1e9)); }
  scale(docId, i) { return M.scaleText(get("page_scales", `${docId}:${i}`)); }
  fieldsOf(pin) {
    return this.fields.map((f) => [f, get("custom_field_values", `${pin.id}:${f.id}`)?.value]).filter(([, v]) => v).map(([f, v]) => [f.name, fieldValue(f, v)]);
  }
}

const fieldValue = (f, raw) => (f.type === "BOOLEAN" ? (raw === "true" ? "Sí" : "No") : f.type === "DATE" && /^\d{4}-\d\d-\d\d$/.test(raw) ? fmtDate(fromIsoDay(raw)) : raw);
export const pinTitle = (p) => `${pinCode(p)} · ${p.title || (p.isRfi ? "Consulta" : "Observación")}`;
export const pageTitle = (doc, i) => (doc.pageCount > 1 ? `${doc.name} · Hoja ${i + 1}` : doc.name);
export const pinMeta = (doc, p) => [pageTitle(doc, p.pageIndex), `Prioridad ${(PRIORITY[p.priority] ?? "").toLowerCase()}`, p.assignee && `Responsable: ${p.assignee}`, p.dueDate && `Vence: ${fmtDate(p.dueDate)}`, `Creado: ${fmtDate(p.createdAt)}`].filter(Boolean).join(" · ");
export const answerMeta = (p) => (p.answeredBy || p.answeredAt ? `Respondido${p.answeredBy ? ` por ${p.answeredBy}` : ""}${p.answeredAt ? ` el ${fmtDate(p.answeredAt)}` : ""}` : "");
export const isLate = (p) => isPending(p) && p.dueDate != null && p.dueDate < Date.now();
export const measureText = (m) => (m.label ? `${m.label}: ` : "") + M.formatValue(m.type, m.value);
const daysOpen = (p) => Math.max(0, Math.floor(((p.answeredAt ?? Date.now()) - p.createdAt) / 86_400_000));

/** Historial legible de un pin, del más antiguo al más reciente. */
export function historyOf(data, p) {
  const events = data.eventsOf(p);
  if (!events.length) return [];
  return [`${fmtDateTime(p.createdAt)} · Creada`, ...events.filter((e) => e.type !== "FIX").map((e) => {
    const plain = e.type === "STATUS" || e.type === "ASSIGNED";
    const head = e.type === "STATUS" ? `Estado: ${statusLabel(e.status, p.isRfi)}` : e.type === "ASSIGNED" ? `Asignada a ${e.text}` : (EVENT[e.type] ?? e.type) + (e.author ? ` (${e.author})` : "");
    return `${fmtDateTime(e.createdAt)} · ${head}${!plain && e.text ? `: ${e.text}` : ""}${e.type !== "STATUS" && e.status ? ` (quedó ${statusLabel(e.status, p.isRfi).toLowerCase()})` : ""}`;
  })];
}

// ------------------------------------------------------------------ imágenes

export const jpegUrl = (canvas, quality = 0.82) => canvas.toDataURL("image/jpeg", quality);

/** Imagen de la hoja con sus anotaciones; null si el plano aún no está en la nube. */
export async function planCanvas(data, doc, i, width) {
  try {
    const c = await renderPage(await docPage(doc, i), width);
    A.paint(c.getContext("2d"), c.width, c.height, data.annotsOn(doc.id, i));
    return c;
  } catch {
    return null;
  }
}

/** Recorte del plano alrededor del pin con la marca numerada dibujada. */
export function markedCrop(plan, p) {
  const cw = Math.min(plan.width, Math.max(120, Math.round(plan.width * 0.28)));
  const ch = Math.min(plan.height, Math.round(cw * 0.67));
  const px = p.x * plan.width, py = p.y * plan.height;
  const x = Math.min(plan.width - cw, Math.max(0, px - cw / 2)), y = Math.min(plan.height - ch, Math.max(0, py - ch / 2));
  const c = document.createElement("canvas");
  c.width = cw;
  c.height = ch;
  const g = c.getContext("2d");
  g.drawImage(plan, x, y, cw, ch, 0, 0, cw, ch);
  const r = cw * 0.045, cx = px - x, cy = py - y;
  for (const [k, color] of [[r * 1.18, "#fff"], [r, STATUS_COLOR[p.status]]]) {
    g.fillStyle = color;
    g.beginPath();
    if (p.isRfi) g.rect(cx - k, cy - k, 2 * k, 2 * k);
    else g.arc(cx, cy, k, 0, Math.PI * 2);
    g.fill();
  }
  const n = shownNumber(p), size = r * (n > 99 ? 0.85 : 1.1);
  g.fillStyle = "#fff";
  g.font = `700 ${size}px Roboto, Arial, sans-serif`;
  g.textAlign = "center";
  g.fillText(String(n), cx, cy + size * 0.36);
  return { url: jpegUrl(c, 0.85), w: cw, h: ch };
}

/** Foto (o adjunto) reducida como JPEG: { url, w, h }; null si aún no está en la nube. */
export async function photoJpeg(f, side = 1400) {
  for (const path of [f.filePath, f.thumbnailPath].filter(Boolean)) {
    try {
      const bmp = await createImageBitmap(await fileBlob(path));
      const k = Math.min(1, side / Math.max(bmp.width, bmp.height));
      const c = document.createElement("canvas");
      c.width = Math.max(1, Math.round(bmp.width * k));
      c.height = Math.max(1, Math.round(bmp.height * k));
      c.getContext("2d").drawImage(bmp, 0, 0, c.width, c.height);
      bmp.close();
      return { url: jpegUrl(c, 0.8), w: c.width, h: c.height };
    } catch {}
  }
  return null;
}

// ------------------------------------------------------------------ HTML

const esc = (s) => String(s ?? "").replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[c]);

/** Un solo archivo .html con las imágenes incluidas: se abre en el celular o en la PC. */
export async function buildHtml(data, progress) {
  const w = []; // partes del archivo
  const all = data.allPins.map((x) => x.pin);
  const pct = (v) => `${(v * 100).toFixed(3)}%`;
  w.push(`<!doctype html><html lang="es"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Informe · ${esc(data.project.name)}</title><style>${HTML_CSS}${Object.entries(STATUS_COLOR).map(([k, c]) => `.s-${k}{--c:${c}}`).join("")}</style></head><body>`);
  w.push(`<header class="cover"><p class="kicker">${esc(data.kicker)}</p><h1>${esc(data.project.name)}</h1>${data.project.client ? `<p class="client">${esc(data.project.client)}</p>` : ""}<p class="date">Emitido el ${fmtDate(Date.now())}</p></header><main>`);
  if (data.project.description) w.push(`<p class="desc">${esc(data.project.description)}</p>`);
  const stats = [["Planos", data.documents.length], ["Observaciones", all.filter((p) => !p.isRfi).length], ["RFI", all.filter((p) => p.isRfi).length], ["Mediciones", data.allMeasures.length], ["Fotos", all.reduce((n, p) => n + data.photosOf(p).length, 0)]];
  w.push(`<div class="stats">${stats.map(([k, v]) => `<div><b>${v}</b><span>${k}</span></div>`).join("")}</div>`);
  w.push(`<div class="filters"><span>Mostrar:</span>${Object.entries(STATUS).map(([k, l]) => `<label class="chip s-${k}"><input type="checkbox" checked data-s="${k}"><i></i>${l} (${all.filter((p) => p.status === k).length})</label>`).join("")}</div>`);
  const docs = data.withContent;
  w.push(`<nav><h2>Planos</h2><ul>${docs.map((d) => `<li><a href="#d-${esc(d.id)}">${esc(d.name)}</a> <small>${esc(data.folderPath(d))} · ${data.pinsOf(d.id).length} obs.</small></li>`).join("")}</ul></nav>`);
  if (data.rfis.length) {
    w.push(`<section class="doc"><h2>Registro de RFI</h2><div class="tbl"><table><thead><tr><th>RFI</th><th>Asunto</th><th>Plano</th><th>Responde</th><th>Vence</th><th>Estado</th><th>Días</th></tr></thead><tbody>`);
    for (const { doc, pin: p } of data.rfis) w.push(`<tr class="s-${p.status}" data-s="${p.status}"><td><a href="#o-${esc(p.id)}"><b>${pinCode(p)}</b></a></td><td>${esc((p.title || p.note || "").slice(0, 140))}</td><td>${esc(doc.name)}</td><td>${esc(p.assignee)}</td><td${isLate(p) ? ' class="late"' : ""}>${p.dueDate ? fmtDate(p.dueDate) : "—"}</td><td><span class="badge">${esc(statusLabel(p.status, true))}</span></td><td class="num">${daysOpen(p)}</td></tr>`);
    w.push("</tbody></table></div></section>");
  }

  for (const [n, doc] of docs.entries()) {
    w.push(`<section class="doc" id="d-${esc(doc.id)}">`);
    for (const i of data.pagesOf(doc)) {
      progress(`Armando HTML: plano ${n + 1} de ${docs.length}`);
      const pins = data.pinsOf(doc.id).filter((p) => p.pageIndex === i), measures = data.measuresOf(doc.id).filter((m) => m.pageIndex === i);
      const plan = await planCanvas(data, doc, i, 2400);
      const scale = data.scale(doc.id, i);
      const page = get("pages", `${doc.id}:${i}`);
      const [pw, ph] = plan ? [plan.width, plan.height] : [page?.widthPt || 1414, page?.heightPt || 1000];
      w.push(`<h2>${esc(pageTitle(doc, i))}</h2><p class="sub">${esc(data.folderPath(doc))}${scale ? ` · Escala ${esc(scale)}` : ""} · ${pins.length} observaciones${measures.length ? ` · ${measures.length} mediciones` : ""}</p>`);
      w.push(`<div class="plan" style="aspect-ratio:${pw}/${ph}">${plan ? `<img class="zoom" alt="" src="${jpegUrl(plan, 0.8)}">` : ""}`);
      if (measures.length) {
        const vh = (1000 * ph) / pw;
        w.push(`<svg viewBox="0 0 1000 ${vh.toFixed(1)}" preserveAspectRatio="none">${measures.map((m) => {
          const pts = M.decode(m.points).map((p) => `${(p.x * 1000).toFixed(1)},${(p.y * vh).toFixed(1)}`).join(" ");
          return m.type === "AREA" ? `<polygon class="area" points="${pts}"/>` : `<polyline class="len" points="${pts}"/>`;
        }).join("")}</svg>`);
        for (const m of measures) {
          const pts = M.decode(m.points);
          if (!pts.length) continue;
          const at = M.measureAnchor(m.type, pts);
          w.push(`<span class="mlabel" style="left:${pct(at.x)};top:${pct(at.y)}">${esc(measureText(m))}</span>`);
        }
      }
      for (const p of pins) w.push(`<a class="pin${p.isRfi ? " rfi" : ""} s-${p.status}" data-s="${p.status}" href="#o-${esc(p.id)}" style="left:${pct(p.x)};top:${pct(p.y)}">${shownNumber(p)}</a>`);
      w.push("</div>");
      for (const p of pins) w.push(await htmlPin(data, doc, p, plan && markedCrop(plan, p)));
    }
    w.push("</section>");
  }
  if (data.allMeasures.length) w.push(`<section class="doc"><h2>Mediciones</h2><div class="tbl"><table><thead><tr><th>Plano</th><th>Hoja</th><th>Tipo</th><th>Etiqueta</th><th>Valor</th></tr></thead><tbody>${data.allMeasures.map(({ doc, m }) => `<tr><td>${esc(doc.name)}</td><td>${m.pageIndex + 1}</td><td>${MEASURE[m.type]}</td><td>${esc(m.label)}</td><td class="num">${esc(M.formatValue(m.type, m.value))}</td></tr>`).join("")}</tbody></table></div></section>`);
  w.push(`</main><footer>${esc(data.project.name)} · Generado con AcroDrawPDF</footer><div id="lb" hidden><img alt=""></div><script>${HTML_JS}</script></body></html>`);
  return new Blob(w, { type: "text/html" });
}

async function htmlPin(data, doc, p, crop) {
  const w = [`<article class="obs${p.isRfi ? " rfi" : ""} s-${p.status}" data-s="${p.status}" id="o-${esc(p.id)}"><div class="head"><span class="num">${shownNumber(p)}</span><h3>${esc(pinTitle(p))}</h3><span class="badge">${esc(statusLabel(p.status, p.isRfi))}</span></div>`];
  w.push(`<div class="blk ask"><h4>${p.isRfi ? "Pregunta" : "Observación"}</h4><p class="meta">${esc(pinMeta(doc, p))}</p><p class="note">${esc(p.note || "Sin descripción.")}</p>`);
  const fields = data.fieldsOf(p);
  if (fields.length) w.push(`<dl>${fields.map(([k, v]) => `<dt>${esc(k)}</dt><dd>${esc(v)}</dd>`).join("")}</dl>`);
  const photos = data.photosOf(p);
  if (crop || photos.length) {
    w.push(`<div class="row">${crop ? `<figure class="loc"><img class="zoom" alt="Ubicación" src="${crop.url}"><figcaption>Ubicación en el plano</figcaption></figure>` : ""}<div class="photos">`);
    for (const f of photos) {
      const img = await photoJpeg(f);
      if (img) w.push(`<figure><img class="zoom" loading="lazy" alt="" src="${img.url}">${f.caption ? `<figcaption>${esc(f.caption)}</figcaption>` : ""}</figure>`);
    }
    w.push("</div></div>");
  }
  w.push("</div>");
  if (p.isRfi) {
    w.push((p.answer || "").trim()
      ? `<div class="blk fix"><h4>Respuesta</h4>${answerMeta(p) ? `<p class="meta">${esc(answerMeta(p))}</p>` : ""}<p class="note">${esc(p.answer)}</p></div>`
      : `<div class="blk wait"><h4>Respuesta</h4><p class="pending">Sin respuesta todavía</p></div>`);
  }
  const fixes = data.fixesOf(p);
  for (const [i, e] of fixes.entries()) {
    w.push(`<div class="blk fix"><h4>Subsanación${fixes.length > 1 ? ` ${i + 1}` : ""}</h4><p class="meta">${esc([fmtDateTime(e.createdAt), e.author, e.status && `quedó ${statusLabel(e.status, p.isRfi).toLowerCase()}`].filter(Boolean).join(" · "))}</p>${e.text ? `<p class="note">${esc(e.text)}</p>` : ""}`);
    const files = data.filesOf(e);
    const pics = (await Promise.all(files.filter((a) => a.isPhoto).map((a) => photoJpeg(a)))).filter(Boolean);
    if (pics.length) w.push(`<div class="thumbs">${pics.map((x) => `<img class="zoom" loading="lazy" alt="" src="${x.url}">`).join("")}</div>`);
    const docs = files.filter((a) => !a.isPhoto);
    if (docs.length) w.push(`<p class="files">Archivos: ${docs.map((a) => esc(a.name)).join(", ")} <small>(van en el ZIP, carpeta adjuntos)</small></p>`);
    w.push("</div>");
  }
  if (!p.isRfi && !fixes.length) w.push(`<div class="blk wait"><h4>Subsanación</h4><p class="pending">Pendiente</p></div>`);
  const history = historyOf(data, p);
  if (history.length) w.push(`<details class="hist"><summary>Historial (${history.length})</summary><ul>${history.map((h) => `<li>${esc(h)}</li>`).join("")}</ul></details>`);
  w.push("</article>");
  return w.join("");
}

// ------------------------------------------------------------------ Excel

const photoZipName = (doc, p, k) => `fotos/${safeName(doc.name)}/${pinCode(p)}-${k + 1}.jpg`;

export async function buildExcel(data, progress) {
  const ExcelJS = await lib("exceljs@4.4.0/dist/exceljs.min.js", "ExcelJS");
  const wb = new ExcelJS.Workbook();
  wb.creator = "AcroDrawPDF";
  const sheet = (name, heads, widths, list) => {
    const s = wb.addWorksheet(name, { views: [{ state: "frozen", ySplit: 1 }] });
    s.columns = heads.map((header, i) => ({ header, width: widths[i] }));
    s.addRows(list);
    s.eachRow((r) => r.eachCell({ includeEmpty: true }, (c) => (c.alignment = { vertical: "top", wrapText: true })));
    s.getRow(1).eachCell((c) => {
      c.font = { bold: true, color: { argb: "FFFFFFFF" } };
      c.fill = { type: "pattern", pattern: "solid", fgColor: { argb: "FF1F4E8C" } };
    });
    if (list.length) s.autoFilter = { from: { row: 1, column: 1 }, to: { row: 1, column: heads.length } };
    return s;
  };
  const d = (t) => (t ? fmtDate(t) : "");
  if (data.rfis.length) {
    sheet("RFI", ["RFI", "Plano", "Especialidad", "Hoja", "Asunto", "Pregunta", "Responde", "Emitida", "Fecha límite", "Estado", "Respuesta", "Respondido por", "Fecha respuesta", "Días"], [9, 24, 20, 6, 26, 44, 18, 11, 12, 13, 44, 18, 13, 6],
      data.rfis.map(({ doc, pin: p }) => [pinCode(p), doc.name, data.folderPath(doc), p.pageIndex + 1, p.title, p.note, p.assignee, d(p.createdAt), d(p.dueDate), statusLabel(p.status, true), p.answer, p.answeredBy, d(p.answeredAt), daysOpen(p)]));
  }
  const pins = data.allPins;
  const maxPhotos = Math.min(4, Math.max(0, ...pins.map((x) => data.photosOf(x.pin).length)));
  const photoCols = Array.from({ length: maxPhotos }, (_, i) => `Foto ${i + 1}`);
  const text = 12 + data.fields.length;
  const obs = sheet("Observaciones",
    ["N°", "Tipo", "Plano", "Especialidad", "Hoja", "Título", "Estado", "Prioridad", "Responsable", "Fecha límite", "Nota / pregunta", "Respuesta", ...data.fields.map((f) => f.name), "Ubicación", ...photoCols, "Leyendas", "Creado"],
    [9, 11, 24, 20, 6, 26, 13, 10, 16, 12, 40, 36, ...data.fields.map(() => 16), 30, ...photoCols.map(() => 30), 30, 16],
    pins.map(({ doc, pin: p }) => [
      pinCode(p), p.isRfi ? "RFI" : "Observación", doc.name, data.folderPath(doc), p.pageIndex + 1, p.title, statusLabel(p.status, p.isRfi), PRIORITY[p.priority], p.assignee, d(p.dueDate), p.note, p.answer,
      ...data.fields.map((f) => {
        const raw = get("custom_field_values", `${p.id}:${f.id}`)?.value;
        const num = f.type === "NUMBER" && raw ? Number(raw.replace(",", ".")) : NaN;
        return Number.isFinite(num) ? num : raw ? fieldValue(f, raw) : "";
      }),
      "", ...photoCols.map(() => ""), data.photosOf(p).map((f) => f.caption).filter(Boolean).join("\n"), fmtDateTime(p.createdAt),
    ]));
  const place = (x, col, row) => {
    const k = Math.min(204 / x.w, 136 / x.h);
    obs.addImage(wb.addImage({ base64: x.url, extension: "jpeg" }), { tl: { col: col + 0.03, row: row + 0.04 }, ext: { width: x.w * k, height: x.h * k } });
  };
  let plan = null, planKey = "";
  for (const [n, { doc, pin: p }] of pins.entries()) {
    progress(`Armando Excel: ${n + 1} de ${pins.length}`);
    obs.getRow(n + 2).height = 110;
    if (planKey !== `${doc.id}:${p.pageIndex}`) {
      planKey = `${doc.id}:${p.pageIndex}`;
      plan = await planCanvas(data, doc, p.pageIndex, 1400);
    }
    if (plan) place(markedCrop(plan, p), text, n + 1);
    for (const [k, f] of data.photosOf(p).slice(0, maxPhotos).entries()) {
      const img = await photoJpeg({ filePath: f.thumbnailPath || f.filePath, thumbnailPath: f.filePath });
      if (img) place(img, text + 1 + k, n + 1);
    }
  }
  sheet("Mediciones", ["Plano", "Especialidad", "Hoja", "Tipo", "Etiqueta", "Valor", "Unidad", "Escala"], [28, 24, 7, 12, 28, 12, 8, 10],
    data.allMeasures.map(({ doc, m }) => [doc.name, data.folderPath(doc), m.pageIndex + 1, MEASURE[m.type], m.label, m.value, m.type === "AREA" ? "m²" : "m", data.scale(doc.id, m.pageIndex)]));
  sheet("Planos", ["Plano", "Especialidad", "Hojas", "Revisión", "Importado", "Observaciones", "Pendientes", "Mediciones"], [30, 30, 8, 10, 12, 14, 12, 12],
    data.documents.map((x) => [x.name, data.folderPath(x), x.pageCount, x.revision, d(x.importedAt), data.pinsOf(x.id).length, data.pinsOf(x.id).filter(isPending).length, data.measuresOf(x.id).length]));
  sheet("Fotos (ZIP)", ["Plano", "N°", "Observación", "Archivo en el ZIP", "Leyenda", "Fecha"], [28, 9, 32, 44, 36, 17],
    pins.flatMap(({ doc, pin: p }) => data.photosOf(p).map((f, k) => [doc.name, pinCode(p), p.title, photoZipName(doc, p, k), f.caption, fmtDateTime(f.takenAt)])));
  const history = pins.flatMap(({ doc, pin: p }) => data.eventsOf(p).map((e) => {
    const plain = e.type === "STATUS" || e.type === "ASSIGNED";
    return [pinCode(p), doc.name, p.title, fmtDateTime(e.createdAt), EVENT[e.type] ?? e.type, e.type === "ASSIGNED" ? e.text : e.author, plain ? "" : e.text, e.status ? statusLabel(e.status, p.isRfi) : "", data.filesOf(e).map((a) => a.name).join(", ")];
  }));
  if (history.length) sheet("Historial", ["N°", "Plano", "Título", "Fecha", "Tipo", "Quién", "Detalle", "Estado", "Adjuntos"], [9, 24, 26, 16, 16, 22, 50, 13, 36], history);
  if (data.people.length) {
    sheet("Responsables", ["Nombre", "Especialidad", "Cargo", "Empresa", "Teléfono", "Correo", "Asignadas", "Pendientes"], [26, 22, 20, 22, 14, 28, 11, 11], data.people.map((x) => {
      const mine = pins.filter(({ pin }) => (pin.assignee || "").trim().toLowerCase() === x.name.trim().toLowerCase());
      return [x.name, data.folders.get(x.specialtyId)?.name ?? "", x.role, x.company, x.phone, x.email, mine.length, mine.filter(({ pin }) => isPending(pin)).length];
    }));
  }
  return new Blob([await wb.xlsx.writeBuffer()], { type: "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" });
}

// ------------------------------------------------------------------ ZIP

async function buildZip(data, base, progress) {
  const JSZip = await lib("jszip@3.10.1/dist/jszip.min.js", "JSZip");
  const { buildPdf } = await import("./reportpdf.js");
  const root = new JSZip();
  const zip = root.folder(base);
  zip.file("informe.pdf", await buildPdf(data, progress));
  zip.file("informe.html", await buildHtml(data, progress));
  zip.file("observaciones.xlsx", await buildExcel(data, progress));
  const missing = [];
  const add = async (name, path) => {
    progress(`Copiando ${name.split("/").at(-1)}…`);
    try { zip.file(name, await fileBlob(path)); } catch { missing.push(name); }
  };
  for (const { doc, pin: p } of data.allPins) {
    for (const [k, f] of data.photosOf(p).entries()) await add(photoZipName(doc, p, k), f.filePath);
    const used = new Set();
    for (const e of data.eventsOf(p)) {
      for (const a of data.filesOf(e)) {
        let name = safeFile(a.name || "archivo");
        if (used.has(name)) name = `${a.id.slice(0, 6)}_${name}`;
        used.add(name);
        await add(`adjuntos/${safeName(doc.name)}/${pinCode(p)}/${name}`, a.filePath);
      }
    }
  }
  if (missing.length) zip.file("faltan.txt", `Estos archivos aún no están en la nube. Abre la app del celular con internet y vuelve a exportar:\n\n${missing.join("\n")}\n`);
  progress("Comprimiendo…");
  return root.generateAsync({ type: "blob", compression: "STORE" });
}

// ------------------------------------------------------------------ exportar

const KINDS = {
  pdf: ["pdf", "Informe PDF", "Planos con sus observaciones y mediciones, y una ficha por observación con fotos y campos."],
  rfi: ["help", "Informe de RFI", "Solo las consultas RFI: registro con número, responsable, fecha límite y estado, más la ficha de cada una."],
  html: ["globe", "Informe HTML", "Página para el navegador con planos, pines, fichas y fotos incluidas. Se puede filtrar por estado."],
  xlsx: ["table", "Excel", "Una fila por observación con su ubicación y fotos dentro de las celdas, más mediciones, planos e historial."],
  zip: ["zip", "Paquete ZIP", "Informe PDF y HTML, el Excel, todas las fotos originales y los adjuntos en carpetas."],
};

export function download(name, blob) {
  const a = el("a", { href: URL.createObjectURL(blob), download: name });
  document.body.append(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(a.href), 60_000);
}

async function withProgress(title, first, work) {
  const p = progressDialog(title, first);
  try {
    return await work(p.text);
  } catch (e) {
    console.error(e);
    snack(e.message === "SESSION" ? "La sesión venció. Vuelve a entrar." : `No se pudo exportar: ${e.message}`);
    return null;
  } finally {
    p.close();
  }
}

export function exportDialog(projectId, documentId = "") {
  const full = new ReportData(projectId);
  const f = { statuses: new Set(Object.keys(STATUS)), who: "", folder: "", doc: documentId };
  const filters = el("div", {});
  const select = (label, key, options) => {
    const s = el("select", {}, options.map(([v, t]) => el("option", { value: v, selected: v === f[key] }, t)));
    s.addEventListener("change", () => { f[key] = s.value; draw(); });
    return el("label", {}, label, s);
  };
  const active = () => f.statuses.size < 4 || f.who || f.folder || f.doc;
  const data = () => {
    if (!active()) return full;
    const folderOf = new Map(full.documents.map((d) => [d.id, d.specialtyId]));
    const bits = [
      f.doc && get("documents", f.doc)?.name, f.folder && full.folders.get(f.folder)?.name, f.who && `Responsable: ${f.who}`,
      f.statuses.size < 4 && [...f.statuses].map((s) => STATUS[s].toLowerCase()).join(", "),
    ].filter(Boolean).join(" · ");
    return full.subset(bits, `OBSERVACIONES Y RFI · ${bits.toUpperCase()}`, (p, docId) =>
      f.statuses.has(p.status) && (!f.who || (p.assignee || "").trim() === f.who) && (!f.doc || docId === f.doc) && (!f.folder || inFolder(full.folders, folderOf.get(docId), f.folder)));
  };
  const who = [...new Set(full.allPins.map((x) => (x.pin.assignee || "").trim()).filter(Boolean))].sort();
  const count = el("p", { class: "muted small", role: "status" });
  function draw() {
    const n = data().allPins.length;
    count.textContent = active() ? `Con estos filtros entran ${n} de ${full.allPins.length} fichas; las mediciones no se incluyen.` : `Entra todo el proyecto: ${n} ${n === 1 ? "ficha" : "fichas"}.`;
    filters.replaceChildren(
      el("div", { class: "chips" }, Object.entries(STATUS).map(([k, l]) => chip(l, f.statuses.has(k), () => { f.statuses.has(k) ? f.statuses.delete(k) : f.statuses.add(k); draw(); }, { "data-s": k }))),
      select("Plano", "doc", [["", "Todos"], ...full.documents.map((d) => [d.id, d.name])]),
      select("Especialidad", "folder", [["", "Todas"], ...[...full.folders.values()].map((s) => [s.id, full.chain(s.id).map((x) => x.name).join(" › ")]).sort((a, b) => a[1].localeCompare(b[1]))]),
      select("Responsable", "who", [["", "Todos"], ...who.map((n) => [n, n])]),
    );
  }
  draw();
  const d = dialog({
    title: "Exportar proyecto",
    body: [
      el("details", { class: "filters", open: !!documentId }, el("summary", {}, "Filtrar"), filters), count,
      Object.entries(KINDS).map(([k, [ic, title, text]]) => el("button", { type: "button", class: "choice", "data-kind": k, onclick: () => run(k) }, el("span", {}, icon(ic, 26)), el("span", {}, el("strong", {}, title), el("small", { class: "muted" }, text)))),
    ],
    actions: [{ label: "Cancelar" }],
  });

  async function run(kind) {
    const picked = kind === "rfi" ? data().onlyRfi() : data();
    if (picked.partial && !picked.allPins.length) return snack(kind === "rfi" ? "No hay consultas RFI para exportar." : "Ninguna observación cumple estos filtros.");
    d.close();
    const base = `${safeName(full.project.name)}_${stamp()}`;
    await withProgress("Exportando", "Preparando…", async (progress) => {
      if (kind === "pdf" || kind === "rfi") download(`${base}${kind === "rfi" ? "_RFI" : ""}.pdf`, await (await import("./reportpdf.js")).buildPdf(picked, progress));
      if (kind === "html") download(`${base}.html`, await buildHtml(picked, progress));
      if (kind === "xlsx") download(`${base}.xlsx`, await buildExcel(picked, progress));
      if (kind === "zip") download(`${base}.zip`, await buildZip(picked, base, progress));
      snack("Listo, el archivo se descargó.");
    });
  }
}

// ------------------------------------------------------------------ correo

const bullet = (x, withWho) => `• ${pinTitle(x.pin)} — ${x.doc.name}${withWho && (x.pin.assignee || "").trim() ? ` — ${x.pin.assignee.trim()}` : ""}${x.pin.dueDate && isPending(x.pin) ? ` — vence ${fmtDate(x.pin.dueDate)}` : ""}`;

/** PDF con lo que le toca a un responsable (o una sola observación) y el correo listo para enviarlo. */
export function mailAssignee(projectId, name, pinId = null) {
  const data = new ReportData(projectId).forAssignee(name, pinId);
  const list = data.allPins, project = data.project.name;
  if (!list.length) return snack(`${name} no tiene observaciones pendientes.`);
  const to = data.people.find((p) => p.name.trim().toLowerCase() === name.trim().toLowerCase())?.email.trim();
  const intro = pinId ? `Te envío esta observación del proyecto ${project}:` : `Te envío las observaciones y consultas pendientes del proyecto ${project} que te corresponden (${list.length}):`;
  return prepareMail(data, `${safeName(project)}_${safeName(name)}_${stamp()}.pdf`, to ? [to] : [],
    pinId ? `${project} · ${pinTitle(list[0].pin)}` : `${project} · Pendientes (${list.length})`,
    `Hola ${name.trim()},\n\n${intro}\n\n${list.map((x) => bullet(x)).join("\n")}\n\nEl detalle con la ubicación en el plano y las fotos va en el PDF adjunto.\n\nEnviado con AcroDrawPDF`);
}

/** PDF de una especialidad y el correo para su equipo. */
export function mailSpecialty(projectId, specialtyId, options, to) {
  const data = new ReportData(projectId).forSpecialty(specialtyId, options);
  const list = data.allPins, project = data.project.name;
  if (!list.length) return snack("No hay registros de esa especialidad con el filtro elegido.");
  return prepareMail(data, `${safeName(project)}_${safeName(data.folders.get(specialtyId).name)}_${stamp()}.pdf`, to, `${project} · ${data.footer} (${list.length})`,
    `Hola,\n\nLes envío ${data.footer[0].toLowerCase()}${data.footer.slice(1)} del proyecto ${project} (${list.length}):\n\n${list.map((x) => bullet(x, true)).join("\n")}\n\nEl detalle con la ubicación en el plano y las fotos va en el PDF adjunto.\n\nEnviado con AcroDrawPDF`);
}

/**
 * Una página web no puede adjuntar archivos a un correo por su cuenta. En el celular se usa el menú de
 * compartir (que sí lleva el PDF); en la computadora se descarga el PDF y se abre el correo ya escrito.
 */
async function prepareMail(data, fileName, to, subject, body) {
  const blob = await withProgress("Preparando el correo", "Armando el PDF…", async (p) => (await import("./reportpdf.js")).buildPdf(data, p));
  if (!blob) return;
  const file = new File([blob], fileName, { type: "application/pdf" });
  const canShare = matchMedia("(pointer: coarse)").matches && navigator.canShare?.({ files: [file] });
  // Las direcciones de correo muy largas se cortan: el texto completo va siempre en el PDF.
  const short = body.length > 1500 ? `${body.slice(0, 1400)}…\n\nLa lista completa va en el PDF adjunto.` : body;
  const href = `mailto:${to.map(encodeURIComponent).join(",")}?subject=${encodeURIComponent(subject)}&body=${encodeURIComponent(short)}`;
  dialog({
    title: "Correo listo",
    body: [
      el("p", {}, el("strong", {}, "Para: "), to.join(", ") || "sin correo en el catálogo (escríbelo en tu correo)"),
      el("p", {}, el("strong", {}, "Asunto: "), subject),
      canShare ? btn("Compartir con el PDF adjunto", () => navigator.share({ files: [file], title: subject, text: body }).catch(() => {}), { ic: "share" }) : null,
      el("ol", { class: "steps" },
        el("li", {}, btn("Descargar el PDF", () => download(fileName, blob), { ic: "save", kind: "tonal" })),
        el("li", {}, el("a", { class: "button ghost", href, target: "_blank", rel: "noopener" }, icon("mail", 18), "Abrir mi correo")),
        el("li", { class: "muted small" }, "Adjunta el PDF descargado y envíalo.")),
    ],
    actions: [{ label: "Cerrar" }],
  });
}
