// Informes desde la web: HTML, PDF (imprimir) y Excel con las mismas observaciones y RFI de la app.
// Las fichas llevan el recorte de ubicación en el plano, las fotos, la subsanación y la respuesta.

const EXCELJS_URL = "https://cdn.jsdelivr.net/npm/exceljs@4.4.0/dist/exceljs.min.js";

const esc = (s) => String(s ?? "").replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[c]);
const fmtDate = (t) => (t ? new Date(t).toLocaleDateString("es-PE") : "");
const fmtDateTime = (t) => (t ? new Date(t).toLocaleString("es-PE") : "");

/** Ruta de carpetas "Arquitectura / Muros" para cada especialidad del proyecto. */
export function folderPaths(specialties, projectId) {
  const list = specialties.filter((s) => s.projectId === projectId);
  const byId = new Map(list.map((s) => [s.id, s]));
  const path = (s) => (s.parentId && byId.has(s.parentId) ? `${path(byId.get(s.parentId))} / ${s.name}` : s.name);
  return list.map((s) => ({ id: s.id, label: path(s) })).sort((a, b) => a.label.localeCompare(b.label));
}

/** Ids de una carpeta y de todas las que cuelgan de ella. */
export function folderTree(specialties, rootId) {
  const ids = new Set([rootId]);
  let grew = true;
  while (grew) {
    grew = false;
    for (const s of specialties) if (s.parentId && ids.has(s.parentId) && !ids.has(s.id)) (ids.add(s.id), (grew = true));
  }
  return ids;
}

/**
 * Observaciones que entran al informe.
 * filters: { projectId, kinds: Set("OBS"|"RFI"), statuses: Set, assignee: ""|nombre, folderId: ""|id, documentId: ""|id }
 */
export function selectPins({ pins, documents, specialties }, f) {
  const docs = new Map(documents.filter((d) => d.projectId === f.projectId).map((d) => [d.id, d]));
  const folder = f.folderId ? folderTree(specialties, f.folderId) : null;
  return pins
    .filter((p) => docs.has(p.documentId))
    .filter((p) => f.kinds.has(p.isRfi ? "RFI" : "OBS"))
    .filter((p) => f.statuses.has(p.status))
    .filter((p) => !f.assignee || (p.assignee || "").trim() === f.assignee)
    .filter((p) => !f.documentId || p.documentId === f.documentId)
    .filter((p) => !folder || folder.has(docs.get(p.documentId).specialtyId))
    .sort((a, b) => {
      const da = docs.get(a.documentId).name, db = docs.get(b.documentId).name;
      return da.localeCompare(db) || a.pageIndex - b.pageIndex || (a.isRfi ? 1 : 0) - (b.isRfi ? 1 : 0) || (a.isRfi ? a.rfiNumber - b.rfiNumber : a.number - b.number);
    });
}

// ------------------------------------------------------------------ imágenes

const dataUrlOf = (blob) => new Promise((ok, fail) => {
  const r = new FileReader();
  r.onload = () => ok(r.result);
  r.onerror = fail;
  r.readAsDataURL(blob);
});

/** Foto reducida a un ancho razonable para que el informe no pese cientos de MB. */
async function photoData(ctx, path, maxSide = 1100) {
  try {
    const blob = await (await fetch(await ctx.fileUrl(path))).blob();
    const bmp = await createImageBitmap(blob);
    const k = Math.min(1, maxSide / Math.max(bmp.width, bmp.height));
    const c = document.createElement("canvas");
    c.width = Math.max(1, Math.round(bmp.width * k));
    c.height = Math.max(1, Math.round(bmp.height * k));
    c.getContext("2d").drawImage(bmp, 0, 0, c.width, c.height);
    bmp.close();
    return { url: c.toDataURL("image/jpeg", 0.82), width: c.width, height: c.height };
  } catch {
    return null;
  }
}

const pdfCache = new Map();
async function loadPdf(ctx, doc) {
  if (!pdfCache.has(doc.id)) pdfCache.set(doc.id, ctx.pdfjs.getDocument(await ctx.fileUrl(doc.filePath)).promise);
  return pdfCache.get(doc.id);
}

/** Recorte del plano alrededor del pin, con el pin marcado. */
async function locationCrop(ctx, doc, pin, size = 520) {
  try {
    const pdf = await loadPdf(ctx, doc);
    const page = await pdf.getPage((doc.firstPage || 0) + pin.pageIndex + 1);
    const base = page.getViewport({ scale: 1 });
    const scale = 1800 / base.width;
    const vp = page.getViewport({ scale });
    const full = document.createElement("canvas");
    full.width = Math.floor(vp.width);
    full.height = Math.floor(vp.height);
    const g = full.getContext("2d");
    g.fillStyle = "#fff";
    g.fillRect(0, 0, full.width, full.height);
    await page.render({ canvasContext: g, viewport: vp }).promise;
    const side = Math.min(full.width, full.height) * 0.4;
    const cx = pin.x * full.width, cy = pin.y * full.height;
    const sx = Math.max(0, Math.min(full.width - side, cx - side / 2));
    const sy = Math.max(0, Math.min(full.height - side, cy - side / 2));
    const out = document.createElement("canvas");
    out.width = out.height = size;
    const o = out.getContext("2d");
    o.drawImage(full, sx, sy, side, side, 0, 0, size, size);
    const px = ((cx - sx) / side) * size, py = ((cy - sy) / side) * size;
    o.lineWidth = 5;
    o.strokeStyle = "#d62828";
    o.beginPath();
    o.arc(px, py, 22, 0, Math.PI * 2);
    o.stroke();
    o.fillStyle = "#d62828";
    o.beginPath();
    o.arc(px, py, 5, 0, Math.PI * 2);
    o.fill();
    return { url: out.toDataURL("image/jpeg", 0.85), width: size, height: size };
  } catch {
    return null;
  }
}

// ------------------------------------------------------------------ armado de datos

/** Junta todo lo que lleva la ficha de una observación. */
export async function buildEntries(ctx, pins, onProgress = () => {}) {
  const { rows, code } = ctx;
  const docs = new Map(rows("documents").map((d) => [d.id, d]));
  const out = [];
  let n = 0;
  for (const p of pins) {
    const doc = docs.get(p.documentId);
    const events = rows("pin_events").filter((e) => e.pinId === p.id).sort((a, b) => a.createdAt - b.createdAt);
    const atts = rows("attachments").filter((a) => a.pinId === p.id);
    const photos = rows("photos").filter((x) => x.pinId === p.id).sort((a, b) => a.sortOrder - b.sortOrder || a.takenAt - b.takenAt);
    const fixPhotos = atts.filter((a) => a.isPhoto && events.find((e) => e.id === a.eventId)?.type === "FIX");
    const fields = rows("custom_fields").filter((x) => x.projectId === doc.projectId);
    const values = new Map(rows("custom_field_values").filter((x) => x.pinId === p.id).map((x) => [x.fieldId, x.value]));
    const entry = {
      pin: p, doc, code: code(p), events,
      fixes: events.filter((e) => e.type === "FIX"),
      files: atts.filter((a) => !a.isPhoto),
      custom: fields.filter((x) => values.has(x.id)).map((x) => [x.name, values.get(x.id)]),
      crop: await locationCrop(ctx, doc, p),
      photos: (await Promise.all(photos.map((x) => photoData(ctx, x.thumbnailPath || x.filePath)))).filter(Boolean),
      fixPhotos: (await Promise.all(fixPhotos.map((x) => photoData(ctx, x.thumbnailPath || x.filePath)))).filter(Boolean),
    };
    out.push(entry);
    onProgress(++n, pins.length);
  }
  return out;
}

// ------------------------------------------------------------------ HTML / PDF

const CSS = `
body{font:13px/1.45 system-ui,"Segoe UI",Roboto,sans-serif;color:#1d2430;margin:0;padding:24px}
h1{font-size:22px;margin:0 0 4px}h2{font-size:15px;margin:24px 0 8px;border-bottom:2px solid #1a5fb4;padding-bottom:3px}
.sub{color:#5a6578;margin:0 0 14px}
table.sum{border-collapse:collapse;width:100%;margin:8px 0 16px;font-size:12px}
table.sum th,table.sum td{border:1px solid #d6dde6;padding:4px 6px;text-align:left;vertical-align:top}
table.sum th{background:#eef2f7}
.ficha{display:grid;grid-template-columns:42% 1fr;gap:14px;border:1px solid #cfd8e3;border-radius:8px;padding:12px;margin:0 0 14px;break-inside:avoid}
.ficha .left img{width:100%;border:1px solid #cfd8e3;border-radius:6px;display:block}
.ficha .right img{max-width:100%;max-height:300px;object-fit:contain;border-radius:6px;margin:0 0 8px;display:block}
.hd{grid-column:1/-1;display:flex;gap:10px;align-items:baseline;flex-wrap:wrap}
.code{font-weight:700;font-size:15px}.badge{border-radius:999px;padding:1px 9px;font-size:11px;color:#fff;background:#1a5fb4}
.s-OPEN{background:#d62828}.s-IN_PROGRESS{background:#e8890c}.s-RESOLVED{background:#2f9e44}.s-DISMISSED{background:#868e96}
.meta{color:#5a6578;font-size:12px}
.box{border-radius:6px;padding:6px 9px;margin:6px 0;white-space:pre-wrap}
.red{border:2px solid #d62828;background:#fff5f5}.green{border:2px solid #2f9e44;background:#f1faf3}.blue{border:2px solid #1a5fb4;background:#f2f6fd}
.box>b{display:block;font-size:11px;text-transform:uppercase;letter-spacing:.04em;margin-bottom:2px}
.ev{font-size:12px;color:#3b4656;margin:2px 0}
@page{size:A4;margin:14mm}
@media print{body{padding:0}.ficha{break-inside:avoid}h2{break-after:avoid}}
`;

export function renderHtml({ title, subtitle, entries, STATUS, PRIORITY }) {
  const counts = {};
  for (const e of entries) counts[e.pin.status] = (counts[e.pin.status] || 0) + 1;
  const summary = Object.entries(STATUS).map(([k, v]) => `${esc(v)}: ${counts[k] || 0}`).join(" · ");
  const person = (p) => esc(p.assignee || "—");
  const table = `<table class="sum"><tr><th>Código</th><th>Plano</th><th>Título</th><th>Estado</th><th>Prioridad</th><th>Responsable</th><th>Límite</th></tr>${entries
    .map((e) => `<tr><td>${esc(e.code)}</td><td>${esc(e.doc.name)}</td><td>${esc(e.pin.title)}</td><td>${esc(STATUS[e.pin.status])}</td><td>${esc(PRIORITY[e.pin.priority] || e.pin.priority)}</td><td>${person(e.pin)}</td><td>${fmtDate(e.pin.dueDate)}</td></tr>`)
    .join("")}</table>`;
  let lastDoc = "";
  const fichas = entries
    .map((e) => {
      const p = e.pin;
      const head = e.doc.id !== lastDoc ? `<h2>${esc(e.doc.name)}</h2>` : "";
      lastDoc = e.doc.id;
      const left = [e.crop ? `<img alt="Ubicación" src="${e.crop.url}">` : `<div class="meta">Plano no disponible en la nube.</div>`].join("");
      const right = [
        ...e.photos.map((x) => `<img alt="Foto" src="${x.url}">`),
      ].join("");
      const fixes = e.fixes.map((f) => `<div><b>${esc(f.author || "Subsanación")}</b> · ${fmtDateTime(f.createdAt)}<br>${esc(f.text)}</div>`).join("");
      const history = e.events.filter((x) => x.type !== "FIX").map((x) => `<div class="ev">${fmtDateTime(x.createdAt)} · ${esc(x.type === "STATUS" ? `Estado: ${STATUS[x.status] || ""}` : x.type === "ASSIGNED" ? `Asignada a ${x.text}` : [x.author, x.text].filter(Boolean).join(": "))}</div>`).join("");
      return `${head}<section class="ficha">
<div class="hd"><span class="code">${esc(e.code)}</span><span class="badge s-${esc(p.status)}">${esc(STATUS[p.status])}</span><span class="meta">${esc(e.doc.name)} · prioridad ${esc(PRIORITY[p.priority] || p.priority)} · responsable ${person(p)}${p.dueDate ? ` · límite ${fmtDate(p.dueDate)}` : ""}</span></div>
<div class="left">${left}</div>
<div class="right">
<div class="box ${p.isRfi ? "blue" : "red"}"><b>${p.isRfi ? "Consulta" : "Observación"}${p.title ? `: ${esc(p.title)}` : ""}</b>${esc(p.note)}</div>
${p.isRfi && p.answer ? `<div class="box green"><b>Respuesta${p.answeredBy ? ` · ${esc(p.answeredBy)}` : ""}</b>${esc(p.answer)}</div>` : ""}
${fixes ? `<div class="box green"><b>Subsanación</b>${fixes}</div>` : ""}
${e.custom.map(([k, v]) => `<div class="meta"><b>${esc(k)}:</b> ${esc(v)}</div>`).join("")}
${right}
${e.fixPhotos.map((x) => `<img alt="Foto de subsanación" src="${x.url}">`).join("")}
${e.files.length ? `<div class="meta">Adjuntos: ${e.files.map((a) => esc(a.name)).join(", ")}</div>` : ""}
${history ? `<div>${history}</div>` : ""}
</div></section>`;
    })
    .join("\n");
  return `<!doctype html><html lang="es"><head><meta charset="utf-8"><title>${esc(title)}</title><style>${CSS}</style></head><body>
<h1>${esc(title)}</h1><p class="sub">${esc(subtitle)} · ${entries.length} ${entries.length === 1 ? "ficha" : "fichas"} · ${summary} · generado ${fmtDateTime(Date.now())}</p>
${table}${fichas}</body></html>`;
}

export function download(name, blob) {
  const a = document.createElement("a");
  a.href = URL.createObjectURL(blob);
  a.download = name;
  document.body.append(a);
  a.click();
  setTimeout(() => (URL.revokeObjectURL(a.href), a.remove()), 4000);
}

/** PDF: abre el cuadro de imprimir del navegador con el informe; ahí se elige «Guardar como PDF». */
export function printHtml(html) {
  const frame = document.createElement("iframe");
  frame.style.cssText = "position:fixed;right:0;bottom:0;width:0;height:0;border:0";
  document.body.append(frame);
  const doc = frame.contentDocument;
  doc.open();
  doc.write(html);
  doc.close();
  const go = () => {
    frame.contentWindow.focus();
    frame.contentWindow.print();
    setTimeout(() => frame.remove(), 60000);
  };
  const imgs = [...doc.images];
  Promise.all(imgs.map((i) => (i.complete ? 0 : new Promise((r) => ((i.onload = r), (i.onerror = r)))))).then(go);
}

// ------------------------------------------------------------------ Excel

function loadExcelJs() {
  if (window.ExcelJS) return Promise.resolve(window.ExcelJS);
  return new Promise((ok, fail) => {
    const s = document.createElement("script");
    s.src = EXCELJS_URL;
    s.onload = () => ok(window.ExcelJS);
    s.onerror = () => fail(new Error("No se pudo cargar el generador de Excel (revisa tu conexión)."));
    document.head.append(s);
  });
}

export async function buildXlsx({ entries, STATUS, PRIORITY, title }) {
  const ExcelJS = await loadExcelJs();
  const wb = new ExcelJS.Workbook();
  wb.creator = "AcroDrawPDF";
  wb.created = new Date();

  const sum = wb.addWorksheet("Resumen");
  sum.columns = [
    { header: "Código", key: "code", width: 11 }, { header: "Plano", key: "doc", width: 22 }, { header: "Tipo", key: "kind", width: 14 },
    { header: "Título", key: "title", width: 28 }, { header: "Descripción", key: "note", width: 42 }, { header: "Estado", key: "status", width: 13 },
    { header: "Prioridad", key: "prio", width: 11 }, { header: "Responsable", key: "who", width: 18 }, { header: "Fecha límite", key: "due", width: 13 },
    { header: "Creada", key: "created", width: 13 }, { header: "Respuesta (RFI)", key: "answer", width: 36 }, { header: "Subsanación", key: "fix", width: 42 },
  ];
  sum.getRow(1).font = { bold: true, color: { argb: "FFFFFFFF" } };
  sum.getRow(1).fill = { type: "pattern", pattern: "solid", fgColor: { argb: "FF1A5FB4" } };
  sum.views = [{ state: "frozen", ySplit: 1 }];
  for (const e of entries) {
    const p = e.pin;
    sum.addRow({
      code: e.code, doc: e.doc.name, kind: p.isRfi ? "Consulta (RFI)" : "Observación", title: p.title || "", note: p.note || "",
      status: STATUS[p.status], prio: PRIORITY[p.priority] || p.priority, who: p.assignee || "", due: fmtDate(p.dueDate), created: fmtDate(p.createdAt),
      answer: p.answer || "", fix: e.fixes.map((f) => `${f.author ? `${f.author}: ` : ""}${f.text}`).join("\n"),
    });
  }
  sum.eachRow((r) => r.eachCell((c) => (c.alignment = { vertical: "top", wrapText: true })));
  sum.autoFilter = { from: "A1", to: "L1" };

  const sheet = wb.addWorksheet("Fichas");
  sheet.columns = [{ width: 12 }, { width: 38 }, { width: 38 }, { width: 38 }, { width: 38 }, { width: 38 }];
  const ROW_H = 190; // puntos; las imágenes miden unos 250 px
  const img = async (x, col, row, size = 245) => {
    const id = wb.addImage({ base64: x.url, extension: "jpeg" });
    const k = Math.min(size / x.width, size / x.height);
    sheet.addImage(id, { tl: { col: col + 0.05, row: row + 0.05 }, ext: { width: x.width * k, height: x.height * k } });
  };
  let r = 1;
  for (const e of entries) {
    const p = e.pin;
    const head = sheet.getRow(r);
    head.getCell(1).value = e.code;
    head.getCell(2).value = `${e.doc.name} · ${STATUS[p.status]} · prioridad ${PRIORITY[p.priority] || p.priority} · ${p.assignee || "sin responsable"}${p.dueDate ? ` · límite ${fmtDate(p.dueDate)}` : ""}`;
    head.font = { bold: true };
    head.eachCell((c) => (c.fill = { type: "pattern", pattern: "solid", fgColor: { argb: "FFEEF2F7" } }));
    sheet.mergeCells(r, 2, r, 6);
    const text = sheet.getRow(r + 1);
    text.getCell(1).value = p.isRfi ? "Consulta" : "Observación";
    text.getCell(2).value = [p.title, p.note].filter(Boolean).join("\n");
    text.getCell(2).alignment = { wrapText: true, vertical: "top" };
    text.getCell(2).fill = { type: "pattern", pattern: "solid", fgColor: { argb: p.isRfi ? "FFE7F0FD" : "FFFDE8E8" } };
    sheet.mergeCells(r + 1, 2, r + 1, 6);
    text.height = Math.max(32, Math.ceil(((p.title || "").length + (p.note || "").length) / 110) * 15 + 6);
    let next = r + 2;
    const answer = [p.isRfi && p.answer ? `Respuesta${p.answeredBy ? ` (${p.answeredBy})` : ""}: ${p.answer}` : "", ...e.fixes.map((f) => `Subsanación${f.author ? ` (${f.author})` : ""}: ${f.text}`)].filter(Boolean).join("\n");
    if (answer) {
      const a = sheet.getRow(next);
      a.getCell(1).value = "Atención";
      a.getCell(2).value = answer;
      a.getCell(2).alignment = { wrapText: true, vertical: "top" };
      a.getCell(2).fill = { type: "pattern", pattern: "solid", fgColor: { argb: "FFE9F7EC" } };
      sheet.mergeCells(next, 2, next, 6);
      a.height = Math.max(32, Math.ceil(answer.length / 110) * 15 + 6);
      next++;
    }
    const pics = [e.crop, ...e.photos, ...e.fixPhotos].filter(Boolean);
    sheet.getRow(next).height = ROW_H;
    sheet.getRow(next).getCell(1).value = "Ubicación y fotos";
    sheet.getRow(next).getCell(1).alignment = { vertical: "top", wrapText: true };
    for (let i = 0; i < Math.min(pics.length, 5); i++) await img(pics[i], 1 + i, next - 1);
    r = next + 2;
  }
  sheet.getColumn(1).alignment = { vertical: "top", wrapText: true };
  sheet.getColumn(1).font = { bold: true };
  const buf = await wb.xlsx.writeBuffer();
  return new Blob([buf], { type: "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" });
}
