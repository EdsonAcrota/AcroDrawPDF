// Informe en PDF con el mismo diseño que el de la app (ProjectExporter.writePdf): portada, hojas de
// planos con pines, una ficha por observación con recuadro rojo y verde, mediciones y registro de RFI.
import * as M from "./measure.js";
import { isPending, pinCode, shownNumber } from "./model.js";
import { get } from "./core.js";
import { STATUS_COLOR, answerMeta, historyOf, isLate, jpegUrl, lib, measureText, pageTitle, photoJpeg, pinMeta, pinTitle, planCanvas } from "./report.js";
import { MEASURE, STATUS, fmtDate, fmtDateTime, statusLabel } from "./ui.js";

const W = 595, H = 842, MARGIN = 36, CONTENT = W - 2 * MARGIN;
const INK = "#1B1F27", MUTED = "#5F6673", BRAND = "#1F4E8C", RULE = "#D5D9E0", ORANGE = "#E07A1F";
const ASK = { color: "#C0392B", tint: "#FDF1F0" }, FIX = { color: "#23824A", tint: "#EFF8F2" }, WAIT = { color: "#7A808C", tint: "#F4F5F7" };

// Las fuentes propias del PDF solo tienen los caracteres de Windows-1252: lo demás se cambia por algo legible.
const SWAP = { "→": "->", "←": "<-", "≥": ">=", "≤": "<=", "≠": "!=", "−": "-", "✓": "OK", "✔": "OK", "›": ">", "Ω": "ohm", "∅": "Ø", "⌀": "Ø", "″": '"', "′": "'", "\t": "    " };
const CP1252 = /[\u0020-\u007e\u00a0-\u00ff€‚ƒ„…†‡ˆ‰Š‹ŒŽ‘’“”•–—˜™šœžŸ]/;
export const clean = (s) => [...String(s ?? "").normalize("NFC").replace(/[\u200b-\u200d\u2060\ufe0f]/g, "").replace(/[\u2000-\u200a\u202f]/g, " ")].map((c) => SWAP[c] ?? (c === "\n" || CP1252.test(c) ? c : "?")).join("");

/** Dibujo con las mismas primitivas que el PdfWriter de la app (origen arriba a la izquierda, en puntos). */
class Pen {
  constructor(jsPDF) {
    this.doc = new jsPDF({ unit: "pt", format: [W, H], compress: true });
    this.started = false;
  }
  newPage(w = W, h = H) {
    if (this.started) this.doc.addPage([w, h], w > h ? "landscape" : "portrait");
    this.started = true;
    Object.assign(this, { w, h });
  }
  font(size, bold) { this.doc.setFont("helvetica", bold ? "bold" : "normal").setFontSize(size); }
  width(s, size, bold) { this.font(size, bold); return this.doc.getTextWidth(clean(s)); }
  text(x, y, size, s, color = INK, bold = false) {
    this.font(size, bold);
    this.doc.setTextColor(color).text(clean(s).replace(/\n/g, " "), x, y);
  }
  right(x, y, size, s, color, bold) { this.text(x - this.width(s, size, bold), y, size, s, color, bold); }
  center(x, y, size, s, color, bold) { this.text(x - this.width(s, size, bold) / 2, y, size, s, color, bold); }
  wrap(s, size, max, bold = false) { this.font(size, bold); return this.doc.splitTextToSize(clean(s), max); }
  fit(s, size, max, bold = false) {
    s = clean(s);
    if (this.width(s, size, bold) <= max) return s;
    while (s && this.width(`${s}…`, size, bold) > max) s = s.slice(0, -1);
    return `${s}…`;
  }
  fill(x, y, w, h, color) { this.doc.setFillColor(color).rect(x, y, w, h, "F"); }
  box(x, y, w, h, color, lw = 0.6) { this.doc.setDrawColor(color).setLineWidth(lw).rect(x, y, w, h, "S"); }
  line(x1, y1, x2, y2, color = RULE) { this.doc.setDrawColor(color).setLineWidth(0.6).line(x1, y1, x2, y2); }
  dot(x, y, r, color) { this.doc.setFillColor(color).circle(x, y, r, "F"); }
  image(url, x, y, w, h) { this.doc.addImage(url, "JPEG", x, y, w, h, undefined, "NONE"); }
  path(pts, color, closed) {
    const d = this.doc;
    d.setDrawColor(color).setLineWidth(1.1).setLineJoin("round").setLineCap("round");
    const steps = pts.slice(1).map((p, i) => [p[0] - pts[i][0], p[1] - pts[i][1]]);
    if (closed) {
      d.saveGraphicsState();
      d.setGState(new d.GState({ opacity: 0.2 }));
      d.setFillColor(color).lines(steps, pts[0][0], pts[0][1], [1, 1], "F", true);
      d.restoreGraphicsState();
      d.setDrawColor(color).setLineWidth(1.1);
    }
    d.lines(steps, pts[0][0], pts[0][1], [1, 1], "S", closed);
  }
  marker(p, x, y, r = 7) {
    if (p.isRfi) {
      this.fill(x - r - 1.2, y - r - 1.2, 2 * r + 2.4, 2 * r + 2.4, "#FFFFFF");
      this.fill(x - r, y - r, 2 * r, 2 * r, STATUS_COLOR[p.status]);
    } else {
      this.dot(x, y, r + 1.2, "#FFFFFF");
      this.dot(x, y, r, STATUS_COLOR[p.status]);
    }
    const n = shownNumber(p), size = r * (n > 99 ? 0.85 : 1.05);
    this.center(x, y + size * 0.36, size, String(n), "#FFFFFF", true);
  }
}

/** Páginas verticales que se llenan de arriba abajo y saltan cuando no cabe un bloque. */
class Flow {
  constructor(pen) { this.pen = pen; this.y = 0; this.page = 0; this.on = false; }
  /** Asegura [h] puntos libres; devuelve true si tuvo que empezar otra página. */
  ensure(h) {
    if (this.on && this.y + h <= H - 40) return false;
    this.pen.newPage();
    this.on = true;
    this.page++;
    this.y = MARGIN;
    return true;
  }
  finish() { this.on = false; }
}

export async function buildPdf(data, progress) {
  progress("Preparando el PDF…");
  const { jsPDF } = await lib("jspdf@2.5.2/dist/jspdf.umd.min.js", "jspdf");
  const pen = new Pen(jsPDF);
  const flow = new Flow(pen);
  cover(pen, data);
  const docs = data.withContent;
  for (const [n, doc] of docs.entries()) {
    progress(`Plano ${n + 1} de ${docs.length}: ${doc.name}`);
    for (const i of data.pagesOf(doc)) {
      const pins = data.pinsOf(doc.id).filter((p) => p.pageIndex === i);
      flow.finish();
      const plan = await planCanvas(data, doc, i, 2000);
      planPage(pen, data, doc, i, plan, pins);
      for (const p of pins) await pinBlock(flow, data, doc, p, plan);
    }
  }
  measureTable(flow, data);
  rfiTable(flow, data);
  footers(pen, `${data.project.name} · ${data.footer}`);
  pen.doc.setProperties({ title: `${data.footer} · ${data.project.name}`, creator: "AcroDrawPDF" });
  return pen.doc.output("blob");
}

function footers(pen, label) {
  const n = pen.doc.getNumberOfPages();
  for (let i = 1; i <= n; i++) {
    pen.doc.setPage(i);
    const w = pen.doc.internal.pageSize.getWidth(), h = pen.doc.internal.pageSize.getHeight();
    pen.line(MARGIN, h - 26, w - MARGIN, h - 26);
    pen.text(MARGIN, h - 14, 7.5, pen.fit(label, 7.5, w - 2 * MARGIN - 90), MUTED);
    pen.right(w - MARGIN, h - 14, 7.5, `Página ${i} de ${n}`, MUTED);
  }
}

function cover(pen, data) {
  pen.newPage();
  pen.fill(0, 0, W, 210, BRAND);
  pen.text(MARGIN, 80, 11, pen.fit(data.kicker, 11, CONTENT, true), "#BFD3F0", true);
  let y = 118;
  for (const l of pen.wrap(data.project.name, 26, CONTENT, true).slice(0, 2)) { pen.text(MARGIN, y, 26, l, "#FFFFFF", true); y += 30; }
  if (data.project.client) pen.text(MARGIN, 190, 11, pen.fit(data.project.client, 11, CONTENT), "#DDE7F5");
  y = 250;
  pen.text(MARGIN, y, 9, `Fecha de emisión: ${fmtDate(Date.now())}`, MUTED);
  y += 14;
  if (data.project.description) for (const l of pen.wrap(data.project.description, 10, CONTENT).slice(0, 6)) { pen.text(MARGIN, y, 10, l); y += 13; }
  y += 18;
  pen.text(MARGIN, y, 12, "Resumen", INK, true);
  y += 12;
  const all = data.allPins.map((x) => x.pin);
  const stats = data.rfiOnly
    ? [["RFI", all.length], ["Sin respuesta", all.filter(isPending).length], ["Respondidas", all.filter((p) => p.status === "RESOLVED").length], ["Vencidas", all.filter(isLate).length]]
    : [["Planos", data.documents.length], ["Observaciones", all.filter((p) => !p.isRfi).length], ["RFI", all.filter((p) => p.isRfi).length], ["Mediciones", data.allMeasures.length]];
  const bw = (CONTENT - 30) / 4;
  stats.forEach(([label, value], i) => {
    const x = MARGIN + i * (bw + 10);
    pen.fill(x, y, bw, 56, "#F1F4F8");
    pen.text(x + 10, y + 28, 20, String(value), BRAND, true);
    pen.text(x + 10, y + 46, 8.5, label, MUTED);
  });
  y += 76;
  for (const s of Object.keys(STATUS)) {
    pen.dot(MARGIN + 5, y - 3, 4, STATUS_COLOR[s]);
    pen.text(MARGIN + 16, y, 10, `${statusLabel(s, data.rfiOnly)}: ${all.filter((p) => p.status === s).length}`);
    y += 16;
  }
  y += 16;
  pen.text(MARGIN, y, 12, "Planos", INK, true);
  y += 8;
  pen.line(MARGIN, y, W - MARGIN, y);
  y += 14;
  const docs = data.documents.filter((d) => !data.partial || data.pinsOf(d.id).length);
  for (const [i, d] of docs.entries()) {
    if (y > H - 60) { pen.text(MARGIN, y, 8.5, `… y ${docs.length - i} planos más`, MUTED); break; }
    const pins = data.pinsOf(d.id);
    pen.text(MARGIN, y, 9.5, pen.fit(d.name, 9.5, 200, true), INK, true);
    pen.text(MARGIN + 210, y, 8.5, pen.fit(data.folderPath(d), 8.5, 150), MUTED);
    pen.right(W - MARGIN, y, 8.5, `${pins.length} obs. · ${pins.filter(isPending).length} pendientes · ${data.measuresOf(d.id).length} med.`, MUTED);
    y += 15;
  }
}

function planPage(pen, data, doc, i, plan, pins) {
  const size = get("pages", `${doc.id}:${i}`);
  const aspect = plan ? plan.width / plan.height : size?.widthPt && size?.heightPt ? size.widthPt / size.heightPt : 1.414;
  const [w, h] = aspect >= 1 ? [H, W] : [W, H];
  const measures = data.measuresOf(doc.id).filter((m) => m.pageIndex === i);
  const scale = data.scale(doc.id, i);
  pen.newPage(w, h);
  pen.text(MARGIN, MARGIN + 6, 13, pen.fit(pageTitle(doc, i), 13, w - 2 * MARGIN, true), INK, true);
  const sub = [data.folderPath(doc), doc.revision && `Rev. ${doc.revision}`, scale && `Escala ${scale}`, `${pins.length} observaciones`, measures.length && `${measures.length} mediciones`].filter(Boolean).join(" · ");
  pen.text(MARGIN, MARGIN + 20, 8.5, pen.fit(sub, 8.5, w - 2 * MARGIN), MUTED);
  const top = MARGIN + 30, bw = w - 2 * MARGIN, bh = h - top - 48;
  const iw = Math.min(bw, bh * aspect), ih = iw / aspect;
  const ix = MARGIN + (bw - iw) / 2, iy = top + (bh - ih) / 2;
  if (plan) pen.image(jpegUrl(plan), ix, iy, iw, ih);
  else {
    pen.fill(ix, iy, iw, ih, "#F4F4F4");
    pen.center(w / 2, iy + ih / 2, 10, "El plano aún no está en la nube", MUTED);
  }
  pen.box(ix, iy, iw, ih, RULE);
  for (const m of measures) {
    const pts = M.decode(m.points);
    if (!pts.length) continue;
    const to = (p) => [ix + p.x * iw, iy + p.y * ih];
    if (pts.length > 1) pen.path(pts.map(to), ORANGE, m.type === "AREA");
    const [ax, ay] = to(M.measureAnchor(m.type, pts));
    const label = measureText(m), tw = pen.width(label, 6.5, true);
    pen.fill(ax - tw / 2 - 3, ay - 6, tw + 6, 10, ORANGE);
    pen.text(ax - tw / 2, ay + 1.5, 6.5, label, "#FFFFFF", true);
  }
  for (const p of pins) pen.marker(p, ix + p.x * iw, iy + p.y * ih);
  let lx = MARGIN;
  const ly = h - 34;
  for (const [s, label] of Object.entries(STATUS)) {
    pen.dot(lx + 4, ly - 3, 3.5, STATUS_COLOR[s]);
    pen.text(lx + 11, ly, 7.5, label, MUTED);
    lx += 20 + pen.width(label, 7.5);
  }
  if (pins.some((p) => p.isRfi)) {
    pen.fill(lx, ly - 7, 8, 8, MUTED);
    pen.text(lx + 11, ly, 7.5, "Marca cuadrada = RFI", MUTED);
  }
}

// ------------------------------------------------------------------ ficha de una observación

const line = (text, size, color, bold) => ({ text, size, color, bold, lead: size * 1.32 });
const sectionHeight = (s) => 24 + s.lines.reduce((n, l) => n + l.lead, 0);
const innerX = MARGIN + 10, innerW = CONTENT - 16;

function drawSection(pen, s, top) {
  pen.text(innerX, top + 14, 8, s.label, s.color, true);
  let y = top + 18;
  for (const l of s.lines) { pen.text(innerX, y + l.size * 0.95, l.size, l.text, l.color, l.bold); y += l.lead; }
}

/** Borde fino y barra gruesa a la izquierda: el recuadro de color de la sección. */
function closeBox(pen, top, bottom, color) {
  if (bottom <= top) return;
  pen.box(MARGIN, top, CONTENT, bottom - top, color, 0.8);
  pen.fill(MARGIN, top, 3.5, bottom - top, color);
}

function askSection(pen, data, doc, p) {
  const lines = [
    ...pen.wrap(pinMeta(doc, p), 8, innerW).map((t) => line(t, 8, MUTED)), line("", 3, MUTED),
    ...pen.wrap(p.note || "Sin descripción.", 9.5, innerW).slice(0, 40).map((t) => line(t, 9.5, p.note ? INK : MUTED)),
  ];
  const fields = data.fieldsOf(p);
  if (fields.length) lines.push(line("", 3, MUTED), ...fields.flatMap(([k, v]) => pen.wrap(`${k}: ${v}`, 9, innerW).map((t) => line(t, 9, MUTED))));
  return { label: p.isRfi ? "PREGUNTA" : "OBSERVACIÓN", ...ASK, lines };
}

/** Recuadros verdes: respuesta del RFI y cada subsanación (en gris si aún no hay). */
function greenSections(pen, data, p) {
  const out = [];
  const small = (t) => pen.wrap(t, 8, innerW).map((x) => line(x, 8, MUTED));
  if (p.isRfi) {
    const answered = !!(p.answer || "").trim();
    out.push({ label: "RESPUESTA", ...(answered ? FIX : WAIT), photos: [], lines: [
      ...pen.wrap(answered ? p.answer : "Sin respuesta todavía.", 9.5, innerW).slice(0, 40).map((t) => line(t, 9.5, answered ? INK : MUTED)),
      ...(answered && answerMeta(p) ? small(answerMeta(p)) : []),
    ] });
  }
  const fixes = data.fixesOf(p).slice(-6);
  if (!p.isRfi && !fixes.length) out.push({ label: "SUBSANACIÓN", ...WAIT, photos: [], lines: [line("Pendiente.", 9.5, MUTED)] });
  for (const e of fixes) {
    const files = data.filesOf(e), docs = files.filter((a) => !a.isPhoto);
    out.push({
      label: `SUBSANACIÓN · ${fmtDateTime(e.createdAt)}${e.author ? ` · ${e.author}` : ""}`, ...FIX, photos: files.filter((a) => a.isPhoto).slice(0, 6),
      lines: [
        ...pen.wrap(e.text || "—", 9.5, innerW).slice(0, 20).map((t) => line(t, 9.5, INK)),
        ...(e.status ? small(`Quedó: ${statusLabel(e.status, p.isRfi)}`) : []),
        ...(docs.length ? small(`Archivos: ${docs.map((a) => a.name).join(", ")}`) : []),
      ],
    });
  }
  return out;
}

/** Recorte del plano alrededor del pin, con la posición relativa del pin dentro del recorte. */
function crop(plan, p) {
  const cw = Math.min(plan.width, 480), ch = Math.min(plan.height, Math.round(cw * 0.67));
  const px = p.x * plan.width, py = p.y * plan.height;
  const x = Math.min(plan.width - cw, Math.max(0, px - cw / 2)), y = Math.min(plan.height - ch, Math.max(0, py - ch / 2));
  const c = document.createElement("canvas");
  c.width = cw;
  c.height = ch;
  c.getContext("2d").drawImage(plan, x, y, cw, ch, 0, 0, cw, ch);
  return { url: jpegUrl(c, 0.85), h: ch / cw, x: (px - x) / cw, y: (py - y) / ch };
}

async function pinBlock(flow, data, doc, p, plan) {
  const { pen } = flow;
  const ask = askSection(pen, data, doc, p);
  const loc = plan && crop(plan, p);
  const leftW = 214, locH = loc ? leftW * loc.h : 0;
  const photos = (await Promise.all(data.photosOf(p).map(async (f) => ({ caption: f.caption, img: await photoJpeg(f) })))).filter((x) => x.img);

  // El bloque arranca donde quepan el encabezado, el texto de la observación y al menos el recorte.
  flow.ensure(22 + sectionHeight(ask) + locH + 30);
  let y = flow.y;
  pen.marker(p, MARGIN + 9, y + 8, 9);
  const status = statusLabel(p.status, p.isRfi), sw = pen.width(status, 8, true) + 12;
  pen.fill(W - MARGIN - sw, y + 1, sw, 14, STATUS_COLOR[p.status]);
  pen.text(W - MARGIN - sw + 6, y + 11, 8, status, "#FFFFFF", true);
  pen.text(MARGIN + 24, y + 12, 12, pen.fit(pinTitle(p), 12, CONTENT - 30 - sw, true), INK, true);
  y += 22;

  // Recuadro rojo: datos, texto, campos, ubicación y fotos de la observación o pregunta.
  let segTop = y;
  pen.fill(MARGIN, y, CONTENT, sectionHeight(ask), ask.tint);
  drawSection(pen, ask, y);
  const rowTop = y + sectionHeight(ask) + 4, rowPage = flow.page;
  if (loc) {
    pen.image(loc.url, innerX, rowTop, leftW, locH);
    pen.box(innerX, rowTop, leftW, locH, RULE);
    pen.marker(p, innerX + loc.x * leftW, rowTop + loc.y * locH);
    pen.text(innerX, rowTop + locH + 10, 7.5, "Ubicación en el plano", MUTED);
  }
  const leftBottom = rowTop + (loc ? locH + 16 : 0);

  // Fotos a la derecha, una debajo de otra; si no caben, siguen en la página siguiente.
  let ry = rowTop;
  const px = loc ? innerX + leftW + 12 : innerX, pw = loc ? innerW - leftW - 12 : innerW * 0.62;
  for (const { caption, img } of photos) {
    let dw = pw, dh = (pw * img.h) / img.w;
    if (dh > 280) { dw = (280 * img.w) / img.h; dh = 280; }
    const text = caption ? pen.wrap(caption, 8, pw).slice(0, 3) : [];
    const cell = dh + 14 + text.length * 10;
    const before = flow.page;
    if (ry + cell > H - 40) {
      // Se cierra el recuadro en esta página y sigue en la nueva.
      closeBox(pen, segTop, Math.max(ry, before === rowPage ? leftBottom : 0), ask.color);
      flow.y = H;
      flow.ensure(cell);
      ry = segTop = flow.y;
    }
    pen.image(img.url, px + (pw - dw) / 2, ry, dw, dh);
    text.forEach((t, k) => pen.text(px, ry + dh + 11 + k * 10, 8, t, MUTED));
    ry += cell;
  }
  const bottom = (flow.page === rowPage ? Math.max(ry, leftBottom) : ry) + 4;
  closeBox(pen, segTop, bottom, ask.color);
  flow.y = bottom + 8;

  // Recuadro verde: respuesta del RFI o cada subsanación, con sus fotos en tres columnas.
  for (const s of greenSections(pen, data, p)) {
    const imgs = (await Promise.all(s.photos.map((a) => photoJpeg(a)))).filter(Boolean);
    const cw = (innerW - 16) / 3, ch = cw * 0.75;
    const h = sectionHeight(s) + (imgs.length ? Math.ceil(imgs.length / 3) * (ch + 8) + 6 : 0);
    flow.ensure(h + 8);
    pen.fill(MARGIN, flow.y, CONTENT, h, s.tint);
    drawSection(pen, s, flow.y);
    imgs.forEach((img, k) => {
      const f = Math.min(cw / img.w, ch / img.h), w = img.w * f, hh = img.h * f;
      pen.image(img.url, innerX + (k % 3) * (cw + 8) + (cw - w) / 2, flow.y + sectionHeight(s) - 2 + Math.floor(k / 3) * (ch + 8) + (ch - hh) / 2, w, hh);
    });
    closeBox(pen, flow.y, flow.y + h, s.color);
    flow.y += h + 8;
  }

  const history = historyOf(data, p).flatMap((t) => pen.wrap(t, 8.5, CONTENT - 8)).slice(0, 30);
  if (history.length) {
    flow.ensure(19 + Math.min(history.length, 6) * 10.5);
    pen.text(MARGIN, flow.y + 9, 8, "HISTORIAL", BRAND, true);
    flow.y += 13;
    for (const t of history) {
      flow.ensure(10.5);
      pen.text(MARGIN + 8, flow.y + 8, 8.5, t, MUTED);
      flow.y += 10.5;
    }
    flow.y += 4;
  }
  flow.ensure(10);
  pen.line(MARGIN, flow.y + 2, W - MARGIN, flow.y + 2);
  flow.y += 14;
}

// ------------------------------------------------------------------ tablas

/** Tabla con encabezado azul que se repite en cada página. Celdas: { text, size?, bold?, color?, lines?, right? }. */
function table(flow, title, widths, heads, list) {
  const { pen } = flow;
  const xs = widths.reduce((a, w) => [...a, a.at(-1) + w], [MARGIN]);
  const header = () => {
    pen.fill(MARGIN, flow.y, CONTENT, 16, BRAND);
    heads.forEach((h, i) => pen.text(xs[i] + 4, flow.y + 11, 8, h, "#FFFFFF", true));
    flow.y += 16;
  };
  flow.finish();
  flow.ensure(40);
  pen.text(MARGIN, flow.y + 14, 14, title, INK, true);
  flow.y += 26;
  header();
  list.forEach((cells, n) => {
    const texts = cells.map((c, i) => (c.lines ? pen.wrap(c.text, 7.5, widths[i] - 8).slice(0, c.lines) : [pen.fit(c.text, 7.5, widths[i] - 8, c.bold)]));
    const h = Math.max(16, Math.max(...texts.map((t) => t.length)) * 9.5 + 6);
    if (flow.ensure(h)) header();
    if (n % 2) pen.fill(MARGIN, flow.y, CONTENT, h, "#F4F6F9");
    cells.forEach((c, i) => texts[i].forEach((t, k) => pen.text(xs[i] + 4, flow.y + 10.5 + k * 9.5, 7.5, t, c.color ?? INK, c.bold)));
    flow.y += h;
  });
  flow.finish();
}

function rfiTable(flow, data) {
  if (!data.rfis.length) return;
  table(flow, "Registro de RFI", [52, 148, 100, 85, 58, 80], ["RFI", "Asunto / pregunta", "Plano", "Responde", "Vence", "Estado"], data.rfis.map(({ doc, pin: p }) => [
    { text: pinCode(p), bold: true }, { text: p.title || p.note || "—", lines: 3 }, { text: doc.name }, { text: p.assignee || "" },
    { text: p.dueDate ? fmtDate(p.dueDate) : "—", color: isLate(p) ? ASK.color : INK, bold: isLate(p) }, { text: statusLabel(p.status, true), color: STATUS_COLOR[p.status], bold: true },
  ]));
}

function measureTable(flow, data) {
  if (!data.allMeasures.length) return;
  table(flow, "Mediciones", [170, 40, 70, 153, 90], ["Plano", "Hoja", "Tipo", "Etiqueta", "Valor"], data.allMeasures.map(({ doc, m }) => [
    { text: doc.name }, { text: String(m.pageIndex + 1) }, { text: MEASURE[m.type] }, { text: m.label || "—", lines: 2 }, { text: M.formatValue(m.type, m.value), bold: true },
  ]));
}
