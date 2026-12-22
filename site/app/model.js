// Reglas de datos que comparten la web y la app Android (sin tocar la página, para poder probarlas):
// claves, borrado en cascada, correlativos, historial y árbol de carpetas.

/** Tablas que se sincronizan, en orden padre → hijo (igual que SyncTables.ORDER en la app). */
export const ORDER = [
  "projects", "specialties", "categories", "custom_fields", "people",
  "documents", "pages", "page_scales", "pins", "measurements", "annotations",
  "photos", "custom_field_values", "pin_events", "attachments",
];

const KEYS = { pages: ["documentId", "pageIndex"], page_scales: ["documentId", "pageIndex"], custom_field_values: ["pinId", "fieldId"] };

/** Id para el servidor: la clave primaria; si es compuesta, sus partes unidas con ":". */
export const rowId = (tbl, data) => (KEYS[tbl] ?? ["id"]).map((k) => data[k]).join(":");

/** Padre → hijas (igual que SyncSchema.CASCADES en la app). */
export const CASCADES = {
  projects: [["specialties", "projectId"], ["documents", "projectId"], ["categories", "projectId"], ["custom_fields", "projectId"], ["people", "projectId"]],
  documents: [["pages", "documentId"], ["pins", "documentId"], ["page_scales", "documentId"], ["measurements", "documentId"], ["annotations", "documentId"]],
  pins: [["photos", "pinId"], ["custom_field_values", "pinId"], ["pin_events", "pinId"]],
  custom_fields: [["custom_field_values", "fieldId"]],
  pin_events: [["attachments", "eventId"]],
};

export const KEEP_DAYS = 30;

/** Especialidades que se crean con cada proyecto nuevo (nombre y color), como en la app. */
export const DEFAULT_SPECIALTIES = [
  ["Arquitectura", 0xff1f4e8c], ["Estructuras", 0xff8c3b1f], ["Instalaciones sanitarias", 0xff1f7a8c],
  ["Instalaciones eléctricas", 0xffc08a00], ["Instalaciones mecánicas", 0xff5b4a8c],
];

/** Filas en memoria: vigentes y borradas (estas hacen falta para la papelera y los correlativos). */
export class Store {
  constructor() {
    this.live = {};
    this.dead = {};
  }
  clear() {
    this.live = {};
    this.dead = {};
  }
  rows(t) {
    return [...(this.live[t]?.values() ?? [])];
  }
  trashed(t) {
    return [...(this.dead[t]?.values() ?? [])];
  }
  get(t, id) {
    return this.live[t]?.get(id);
  }
  /** Guarda una fila { tbl, id, data, deletedAt } en el lado que le toca. */
  set(r) {
    const [to, from] = r.deletedAt == null ? [this.live, this.dead] : [this.dead, this.live];
    from[r.tbl]?.delete(r.id);
    (to[r.tbl] ??= new Map()).set(r.id, { ...r.data, deletedAt: r.deletedAt ?? null });
  }
  updatedAt(t, id) {
    return (this.live[t]?.get(id) ?? this.dead[t]?.get(id))?.updatedAt ?? -1;
  }
}

/** Fila lista para subir: sello de tiempo nuevo (siempre mayor al anterior) y sin la marca local. */
export function rowFor(tbl, data, now = Date.now()) {
  const d = { ...data, updatedAt: Math.max(now, (data.updatedAt || 0) + 1), deletedAt: data.deletedAt ?? null };
  delete d.dirty;
  return { tbl, id: rowId(tbl, d), data: d, updatedAt: d.updatedAt, deletedAt: d.deletedAt };
}

/** Borra una fila y todo lo que cuelga de ella con la misma marca de tiempo. Devuelve las filas a subir. */
export function softDelete(store, tbl, id, now = Date.now()) {
  const data = store.get(tbl, id);
  if (!data) return [];
  const out = [rowFor(tbl, { ...data, deletedAt: now }, now)];
  for (const [child, col] of CASCADES[tbl] ?? []) {
    for (const c of store.rows(child)) if (c[col] === data.id) out.push(...softDelete(store, child, rowId(child, c), now));
  }
  // Un valor de campo cuelga del pin y del campo: no debe salir dos veces.
  return [...new Map(out.map((r) => [`${r.tbl}|${r.id}`, r])).values()];
}

/** Restaura una fila y solo lo que se borró junto con ella (misma marca de tiempo). */
export function restore(store, tbl, id, now = Date.now()) {
  const data = store.dead[tbl]?.get(id);
  if (!data) return [];
  const out = [rowFor(tbl, { ...data, deletedAt: null }, now)];
  for (const [child, col] of CASCADES[tbl] ?? []) {
    for (const c of store.trashed(child)) {
      if (c[col] === data.id && c.deletedAt === data.deletedAt) out.push(...restore(store, child, rowId(child, c), now));
    }
  }
  return out;
}

/** Siguiente correlativo del proyecto (OBS o RFI). Cuenta también lo borrado para no repetir números. */
export function nextNumber(store, projectId, field = "number") {
  const docs = new Set([...store.rows("documents"), ...store.trashed("documents")].filter((d) => d.projectId === projectId).map((d) => d.id));
  return [...store.rows("pins"), ...store.trashed("pins")].reduce((max, p) => (docs.has(p.documentId) ? Math.max(max, p[field] || 0) : max), 0) + 1;
}

export const nextOrder = (list) => list.reduce((max, x) => Math.max(max, x.sortOrder ?? 0), -1) + 1;

// ------------------------------------------------------------------ pines

export const pinCode = (p) => (p.isRfi && p.rfiNumber != null ? "RFI-" + String(p.rfiNumber).padStart(3, "0") : "OBS-" + String(p.number).padStart(3, "0"));
export const shownNumber = (p) => (p.isRfi ? (p.rfiNumber ?? p.number) : p.number);
export const isPending = (p) => p.status === "OPEN" || p.status === "IN_PROGRESS";

export function newPin(store, projectId, { id, documentId, pageIndex, x, y, rfi }, now = Date.now()) {
  return {
    id, documentId, pageIndex, x, y,
    // El RFI usa su propio correlativo; el de observación se le da si pasa a ser observación.
    number: rfi ? 0 : nextNumber(store, projectId),
    title: "", note: "", categoryId: null, status: "OPEN", priority: "MEDIUM", assignee: "", dueDate: null, createdAt: now,
    isRfi: rfi ? 1 : 0, rfiNumber: rfi ? nextNumber(store, projectId, "rfiNumber") : null,
    answer: null, answeredBy: null, answeredAt: null,
  };
}

/** Convierte la observación en RFI (asigna correlativo la primera vez) o la vuelve observación. */
export function switchKind(store, projectId, pin, rfi) {
  return {
    ...pin,
    isRfi: rfi ? 1 : 0,
    rfiNumber: pin.rfiNumber ?? (rfi ? nextNumber(store, projectId, "rfiNumber") : null),
    number: !rfi && !pin.number ? nextNumber(store, projectId) : pin.number,
  };
}

/** Cambio en la respuesta de un RFI: la primera se fecha y, si estaba sin respuesta, pasa a Respondida. */
export function answerPatch(pin, text, now = Date.now()) {
  const patch = { answer: text.trim() ? text : null };
  if (!text.trim()) patch.answeredAt = null;
  else if (!(pin.answer || "").trim() && pin.answeredAt == null) {
    patch.answeredAt = now;
    if (pin.status === "OPEN") patch.status = "RESOLVED";
  }
  return patch;
}

/** Cambios del mismo tipo dentro de este lapso se juntan en un solo evento. */
export const COALESCE_MS = 3 * 60_000;

/** Eventos del historial por cambio de estado, de responsable o de respuesta. */
export function logChanges(store, before, after, uuid, now = Date.now()) {
  let last = store.rows("pin_events").filter((e) => e.pinId === after.id).sort((a, b) => b.createdAt - a.createdAt)[0];
  const out = [];
  const record = (type, text, author, status) => {
    const same = last && last.type === type && now - last.createdAt < COALESCE_MS;
    const r = rowFor("pin_events", same ? { ...last, text, author, status, createdAt: now } : { id: uuid(), pinId: after.id, type, text, author, status, createdAt: now }, now);
    last = r.data;
    out.push(r);
  };
  const t = (s) => (s || "").trim();
  if (before.status !== after.status) record("STATUS", "", "", after.status);
  if (t(before.assignee) !== t(after.assignee) && t(after.assignee)) record("ASSIGNED", t(after.assignee), "", null);
  if (after.isRfi && t(after.answer) && (t(before.answer) !== t(after.answer) || (before.answeredBy || "") !== (after.answeredBy || ""))) {
    record("ANSWER", t(after.answer), t(after.answeredBy), null);
  }
  return out;
}

// ------------------------------------------------------------------ carpetas

/** Árbol de carpetas. Las que perdieron a su madre suben al primer nivel; los planos sueltos van al final. */
export function buildTree(folders, documents) {
  const ids = new Set(folders.map((f) => f.id));
  const parentOf = (f) => (f.parentId && ids.has(f.parentId) && f.parentId !== f.id ? f.parentId : null);
  const node = (f, seen) => {
    const path = new Set(seen).add(f.id);
    const children = folders.filter((c) => parentOf(c) === f.id && !path.has(c.id)).map((c) => node(c, path));
    const docs = documents.filter((d) => d.specialtyId === f.id);
    return { key: f.id, folder: f, children, documents: docs, total: docs.length + children.reduce((n, c) => n + c.total, 0) };
  };
  const roots = folders.filter((f) => parentOf(f) === null).map((f) => node(f, new Set()));
  const loose = documents.filter((d) => !d.specialtyId || !ids.has(d.specialtyId));
  return loose.length ? [...roots, { key: "none", folder: null, children: [], documents: loose, total: loose.length }] : roots;
}

/** Todas las carpetas con su profundidad, para los selectores. */
export function flattenFolders(roots, depth = 0) {
  return roots.flatMap((n) => (n.folder ? [{ folder: n.folder, depth }, ...flattenFolders(n.children, depth + 1)] : []));
}

/** true si la carpeta [folderId] es [rootId] o está dentro de ella. */
export function inFolder(byId, folderId, rootId) {
  for (let id = folderId, guard = 0; id && guard < 50; id = byId.get(id)?.parentId, guard++) if (id === rootId) return true;
  return false;
}

/** Carpeta de primer nivel (especialidad) que contiene a [folderId]. */
export function topSpecialty(byId, folderId) {
  for (let f = byId.get(folderId), guard = 0; f && guard < 50; guard++) {
    if (!f.parentId || !byId.has(f.parentId)) return f.id;
    f = byId.get(f.parentId);
  }
  return null;
}

/** Al borrar una carpeta, sus planos y subcarpetas suben a la carpeta madre; nada se pierde. */
export function deleteFolder(store, folder, now = Date.now()) {
  const up = folder.parentId ?? null;
  return [
    ...store.rows("documents").filter((d) => d.specialtyId === folder.id).map((d) => rowFor("documents", { ...d, specialtyId: up }, now)),
    ...store.rows("specialties").filter((s) => s.parentId === folder.id).map((s) => rowFor("specialties", { ...s, parentId: up }, now)),
    rowFor("specialties", { ...folder, deletedAt: now }, now),
  ];
}
