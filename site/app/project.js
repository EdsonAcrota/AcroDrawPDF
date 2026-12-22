// Pantallas «Proyectos» y «Proyecto» (árbol de especialidades), como HomeScreen y ProjectScreen de la app.
import { MAX_UPLOAD, commit, get, rowFor, rows, store, upload, uuid } from "./core.js";
import { DEFAULT_SPECIALTIES, KEEP_DAYS, buildTree, deleteFolder, flattenFolders, inFolder, nextOrder, restore, softDelete } from "./model.js";
import { readPdf, thumbUrl } from "./pdf.js";
import { btn, chip, confirmDialog, dialog, dot, el, emptyState, fmtDate, icon, iconBtn, inputDialog, menu, newPerson, peopleOf, pickFiles, plural, progressDialog, snack, statusCounts } from "./ui.js";
import { go, setTop } from "./shell.js";

const prefs = {
  get: (k, d) => localStorage.getItem(`acrodraw.${k}`) ?? d,
  flip(k, d) { localStorage.setItem(`acrodraw.${k}`, this.get(k, d) === "1" ? "0" : "1"); },
};

const docsOf = (projectId) => rows("documents").filter((d) => d.projectId === projectId).sort((a, b) => a.importedAt - b.importedAt);
const foldersOf = (projectId) => rows("specialties").filter((s) => s.projectId === projectId).sort((a, b) => a.sortOrder - b.sortOrder || a.name.localeCompare(b.name));
const pinsByDoc = () => Map.groupBy ? Map.groupBy(rows("pins"), (p) => p.documentId) : rows("pins").reduce((m, p) => m.set(p.documentId, [...(m.get(p.documentId) ?? []), p]), new Map());

/** Miniatura del plano: se pide solo cuando se ve en pantalla. */
const seen = new IntersectionObserver((entries) => {
  for (const e of entries) {
    if (!e.isIntersecting) continue;
    seen.unobserve(e.target);
    const doc = get("documents", e.target.dataset.doc);
    if (doc) thumbUrl(doc).then((u) => e.target.replaceChildren(el("img", { src: u, alt: "" }))).catch(() => {});
  }
}, { rootMargin: "200px" });

function thumbnail(doc) {
  const box = el("div", { class: "thumb", "data-doc": doc?.id }, icon("doc", 28));
  if (doc) seen.observe(box);
  return box;
}

const clickable = (cls, open, ...children) => {
  const e = el("div", { class: cls, tabindex: "0", role: "button", onclick: open }, ...children);
  e.addEventListener("keydown", (ev) => { if (ev.key === "Enter" && ev.target === e) open(); });
  return e;
};
const viewToggle = (key, d, redraw) => {
  const list = prefs.get(key, d) === "1";
  return iconBtn(list ? "grid" : "list", list ? "Ver como vista previa" : "Ver como lista", () => { prefs.flip(key, d); redraw(); });
};
const fab = (ic, label, run) => btn(label, run, { ic, kind: "fab" });

// ------------------------------------------------------------------ Proyectos

export function renderHome(root) {
  const projects = rows("projects").filter((p) => !p.archived).sort((a, b) => b.updatedAt - a.updatedAt);
  const listMode = prefs.get("lista-proyectos", "0") === "1";
  setTop({ title: "Proyectos", actions: [viewToggle("lista-proyectos", "0", () => renderHome(root))] });
  const byDoc = pinsByDoc();
  const cards = projects.map((p) => {
    const docs = docsOf(p.id);
    const pins = docs.flatMap((d) => byDoc.get(d.id) ?? []);
    const active = pins.filter((x) => x.status !== "DISMISSED").length;
    const done = pins.filter((x) => x.status === "RESOLVED").length;
    const planos = plural(docs.length, "plano", "planos");
    const open = () => go(`proyecto/${p.id}`);
    if (listMode) {
      return clickable("prow", open, thumbnail(docs[0]),
        el("div", { class: "grow" }, el("strong", {}, p.name), el("div", { class: "muted small" }, [p.client, planos].filter(Boolean).join(" · "))), statusCounts(pins));
    }
    return clickable("pcard", open, thumbnail(docs[0]),
      el("div", { class: "pad" },
        el("h3", {}, p.name),
        p.client && el("div", { class: "muted" }, p.client),
        el("div", { class: "row between small" }, el("span", { class: "row" }, icon("doc", 18), planos), statusCounts(pins)),
        active > 0 && [el("progress", { max: active, value: done }), el("div", { class: "muted small" }, `${done} de ${active} observaciones resueltas`)],
      ));
  });
  root.replaceChildren(
    cards.length ? el("div", { class: listMode ? "plist" : "pgrid" }, cards) : emptyState("folder", "Aún no tienes proyectos", "Crea un proyecto por obra o cliente y luego importa sus planos en PDF."),
    fab("plus", "Nuevo proyecto", newProject),
  );
}

function newProject() {
  const name = el("input", { required: true });
  const client = el("input", {});
  const d = dialog({
    title: "Nuevo proyecto",
    body: [el("label", {}, "Nombre de la obra", name), el("label", {}, "Cliente (opcional)", client)],
    actions: [{ label: "Cancelar" }, {
      label: "Crear", submit: true,
      run: () => {
        const now = Date.now();
        const id = uuid();
        commit([
          rowFor("projects", { id, name: name.value.trim(), client: client.value.trim(), description: "", createdAt: now, archived: 0 }),
          ...DEFAULT_SPECIALTIES.map(([n, colorArgb], i) => rowFor("specialties", { id: uuid(), projectId: id, name: n, colorArgb, sortOrder: i, parentId: null })),
        ]);
        go(`proyecto/${id}`);
      },
    }],
  });
  const check = () => (d.buttons[1].disabled = !name.value.trim());
  name.addEventListener("input", check);
  check();
  name.focus();
}

// ------------------------------------------------------------------ Proyecto

const collapsed = new Set();
let query = "";

export function renderProject(root, projectId) {
  const project = get("projects", projectId);
  if (!project) return go("");
  const redraw = () => renderProject(root, projectId);
  const docs = docsOf(projectId);
  const tree = buildTree(foldersOf(projectId), docs);
  const all = flattenFolders(tree);
  const listMode = prefs.get("lista-planos", "1") === "1";
  const anyOpen = all.some((f) => !collapsed.has(f.folder.id));
  const byDoc = pinsByDoc();

  setTop({
    back: "", title: project.name, sub: project.client,
    actions: [
      viewToggle("lista-planos", "1", redraw),
      iconBtn(anyOpen ? "fold" : "unfold", anyOpen ? "Contraer todo" : "Expandir todo", () => {
        if (anyOpen) [...all.map((f) => f.folder.id), "none"].forEach((k) => collapsed.add(k));
        else collapsed.clear();
        redraw();
      }),
      iconBtn("folderAdd", "Nueva especialidad", () => editFolder(project, null, null)),
      iconBtn("share", "Exportar informe", async () => (await import("./report.js")).exportDialog(projectId)),
      iconBtn("more", "Más opciones", (ev) => menu(ev.currentTarget, [
        { label: "Responsables", ic: "people", run: () => peopleTable(projectId) },
        { label: "Enviar por especialidad", ic: "mail", run: () => specialtyMail(projectId) },
        { label: "Campos adicionales", ic: "tune", run: () => fieldsDialog(projectId) },
        { label: "Papelera", ic: "trash", run: () => trashDialog(projectId) },
      ])),
    ],
  });

  const docMenu = (d) => iconBtn("more", `Opciones de ${d.name}`, (ev) => {
    ev.stopPropagation();
    menu(ev.currentTarget, [
      { label: "Renombrar", ic: "edit", run: () => inputDialog({ title: "Renombrar plano", label: "Nombre", value: d.name, run: (name) => commit([rowFor("documents", { ...get("documents", d.id), name })], projectId) }) },
      { label: "Mover a otra carpeta", ic: "move", run: () => folderPicker(`Mover «${d.name}» a`, all, d.specialtyId ?? null, "Sin especialidad", (id) => commit([rowFor("documents", { ...get("documents", d.id), specialtyId: id })], projectId)) },
      { label: "Eliminar", ic: "trash", danger: true, run: () => confirmDialog("¿Eliminar plano?", `«${d.name}» y sus observaciones irán a la papelera. Podrás restaurarlo durante ${KEEP_DAYS} días desde ⋮ > Papelera.`, "Eliminar", () => {
        commit(softDelete(store, "documents", d.id), projectId);
        snack(`Plano «${d.name}» enviado a la papelera.`, { label: "Deshacer", run: () => commit(restore(store, "documents", d.id), projectId) });
      }) },
    ]);
  });
  const docRow = (d, depth) => {
    const pins = byDoc.get(d.id) ?? [];
    const row = clickable("drow", () => go(`plano/${d.id}`), thumbnail(d),
      el("div", { class: "grow" }, el("div", { class: "name" }, d.name), el("div", { class: "row small muted" }, `${d.pageCount} pág.`, pins.length > 0 && statusCounts(pins))), docMenu(d));
    row.style.marginLeft = `${depth * 20}px`;
    return row;
  };
  const docCard = (d) => {
    const pins = byDoc.get(d.id) ?? [];
    return clickable("dcard", () => go(`plano/${d.id}`), thumbnail(d),
      el("div", { class: "row top-align pad" },
        el("div", { class: "grow" }, el("strong", {}, d.name), el("div", { class: "muted small" }, plural(d.pageCount, "página", "páginas")), pins.length ? statusCounts(pins) : el("div", { class: "muted small" }, "Sin observaciones")), docMenu(d)));
  };
  const folderRow = (n, depth, open) => {
    const f = n.folder;
    const parts = [n.children.length && plural(n.children.length, "carpeta", "carpetas"), n.total && plural(n.total, "plano", "planos")].filter(Boolean);
    const row = clickable(`frow ${depth ? "" : "root"} ${open ? "open" : ""}`, () => { open ? collapsed.add(n.key) : collapsed.delete(n.key); redraw(); },
      el("span", { class: "chev" }, icon("chevron", 18)), el("span", { class: "fic" }, icon("folder", 18)),
      el("div", { class: "grow" }, el("div", { class: "name" }, f?.name ?? "Sin especialidad"), el("div", { class: "muted small" }, parts.join(" · ") || "Vacía")),
      iconBtn("more", `Opciones de ${f?.name ?? "la carpeta"}`, (ev) => {
        ev.stopPropagation();
        menu(ev.currentTarget, [
          { label: "Importar PDF aquí", ic: "pdf", run: () => importPdf(projectId, f?.id ?? null) },
          f && { label: "Nueva subcarpeta", ic: "folderAdd", run: () => editFolder(project, null, f) },
          f && { label: "Renombrar o cambiar color", ic: "edit", run: () => editFolder(project, f, null) },
          f && { label: "Mover carpeta", ic: "move", run: () => {
            const byId = new Map(all.map((x) => [x.folder.id, x.folder]));
            folderPicker(`Mover «${f.name}» dentro de`, all.filter((x) => !inFolder(byId, x.folder.id, f.id)), f.parentId ?? null, "Primer nivel (especialidad)", (id) => commit([rowFor("specialties", { ...get("specialties", f.id), parentId: id })], projectId));
          } },
          f && { label: "Eliminar carpeta", ic: "trash", danger: true, run: () => confirmDialog(`¿Eliminar «${f.name}»?`, "Sus planos y subcarpetas no se borran: pasan a la carpeta de arriba.", "Eliminar", () => commit(deleteFolder(store, get("specialties", f.id)), projectId)) },
        ]);
      }));
    row.style.marginLeft = `${depth * 20}px`;
    row.style.setProperty("--fc", f ? dot(f.colorArgb).style.background : "var(--outline-strong)");
    row.setAttribute("aria-expanded", String(open));
    return row;
  };

  const body = el("div", { class: "tree" });
  function drawTree() {
    const q = query.trim().toLowerCase();
    const out = [];
    if (q) {
      const found = docs.filter((d) => d.name.toLowerCase().includes(q));
      out.push(...(found.length ? found.map((d) => docRow(d, 0)) : [el("p", { class: "muted" }, "Ningún plano con ese nombre.")]));
    } else {
      const visit = (n, depth) => {
        const open = !collapsed.has(n.key);
        out.push(folderRow(n, depth, open));
        if (!open) return;
        n.children.forEach((c) => visit(c, depth + 1));
        if (listMode) out.push(...n.documents.map((d) => docRow(d, depth + 1)));
        else if (n.documents.length) out.push(el("div", { class: "dgrid" }, n.documents.map(docCard)));
        if (!n.children.length && !n.documents.length) {
          const e = el("p", { class: "muted small hollow" }, "Carpeta vacía. Importa un PDF aquí o crea una subcarpeta desde su menú.");
          e.style.marginLeft = `${(depth + 1) * 20 + 12}px`;
          out.push(e);
        }
      };
      tree.forEach((n) => visit(n, 0));
    }
    body.replaceChildren(...out);
  }
  const search = el("input", { type: "search", class: "search", placeholder: "Buscar plano…", "aria-label": "Buscar plano", value: query, oninput: () => { query = search.value; drawTree(); } });
  const hadFocus = document.activeElement?.classList.contains("search");
  drawTree();
  root.replaceChildren(docs.length > 5 || query ? search : "", tree.length ? body : emptyState("folder", "Proyecto sin planos", "Importa un PDF para empezar."), fab("pdf", "Importar PDF", () => importPdf(projectId, null)));
  if (hadFocus && search.isConnected) search.focus();
}

// ------------------------------------------------------------------ carpetas

const COLORS = [0xff1f4e8c, 0xff8c3b1f, 0xff1f7a8c, 0xffc08a00, 0xff5b4a8c, 0xff2e7d32, 0xffad1457, 0xff6d4c41, 0xff455a64];

function editFolder(project, existing, parent) {
  const name = el("input", { value: existing?.name ?? "", placeholder: parent ? "Ej. Bloque A" : "Ej. Instalaciones de gas" });
  let color = existing?.colorArgb ?? parent?.colorArgb ?? COLORS.at(-1);
  const colors = el("div", { class: "colors" });
  const draw = () => colors.replaceChildren(...COLORS.map((c) => {
    const b = el("button", { type: "button", class: c === color ? "on" : "", "aria-label": "Color", "aria-pressed": String(c === color), onclick: () => { color = c; draw(); } }, c === color && icon("check", 18));
    b.style.background = dot(c).style.background;
    return b;
  }));
  draw();
  const d = dialog({
    title: existing ? "Editar carpeta" : parent ? `Nueva carpeta en «${parent.name}»` : "Nueva especialidad",
    body: [el("label", {}, "Nombre", name), el("div", { class: "label" }, "Color"), colors],
    actions: [{ label: "Cancelar" }, {
      label: "Guardar", submit: true,
      run: () => {
        if (parent) collapsed.delete(parent.id); // muestra la nueva subcarpeta
        const data = existing ? get("specialties", existing.id) : { id: uuid(), projectId: project.id, sortOrder: nextOrder(foldersOf(project.id)), parentId: parent?.id ?? null };
        commit([rowFor("specialties", { ...data, name: name.value.trim(), colorArgb: color })], project.id);
      },
    }],
  });
  const check = () => (d.buttons[1].disabled = !name.value.trim());
  name.addEventListener("input", check);
  check();
  name.focus();
}

/** Árbol de carpetas como opciones (sangradas por nivel), más una opción sin carpeta. */
function folderOptions(folders, current, noneLabel) {
  const state = { value: current };
  const group = uuid();
  const option = (id, label, color, depth) => {
    const l = el("label", { class: "radio" }, el("input", { type: "radio", name: group, checked: id === current, onchange: () => (state.value = id) }), dot(color), label);
    l.style.paddingLeft = `${depth * 20}px`;
    return l;
  };
  state.root = el("div", { class: "options" }, option(null, noneLabel, null, 0), folders.map((f) => option(f.folder.id, f.folder.name, f.folder.colorArgb, f.depth)));
  return state;
}

function folderPicker(title, folders, current, noneLabel, run) {
  const o = folderOptions(folders, current, noneLabel);
  dialog({ title, body: o.root, actions: [{ label: "Cancelar" }, { label: "Guardar", submit: true, run: () => run(o.value) }] });
}

// ------------------------------------------------------------------ importar PDF

const hex = (buf) => [...new Uint8Array(buf)].map((b) => b.toString(16).padStart(2, "0")).join("");

async function importPdf(projectId, folderId) {
  const [file] = await pickFiles({ accept: "application/pdf,.pdf" });
  if (!file) return;
  if (file.size > MAX_UPLOAD) return snack("Desde la web se pueden subir PDF de hasta 25 MB. Impórtalo desde la app del celular.");
  const busy = progressDialog("Importando", "Leyendo el PDF…");
  let sizes, sha256;
  try {
    const pdf = await readPdf(file);
    sizes = [];
    for (let i = 1; i <= pdf.numPages; i++) {
      const v = (await pdf.getPage(i)).getViewport({ scale: 1 });
      sizes.push([Math.round(v.width), Math.round(v.height)]);
    }
    pdf.destroy();
    sha256 = hex(await crypto.subtle.digest("SHA-256", await file.arrayBuffer()));
  } catch (e) {
    busy.close();
    return snack(e.name === "PasswordException" ? "El PDF está protegido con contraseña." : "No se pudo leer el PDF: archivo dañado o no válido.");
  }
  busy.close();

  const name = file.name.replace(/\.pdf$/i, "") || "Plano";
  const same = docsOf(projectId).find((d) => d.sha256 === sha256);
  const n = sizes.length;
  const folders = flattenFolders(buildTree(foldersOf(projectId), []));
  const target = folderOptions(folders, folderId, "Sin especialidad");
  const split = el("input", { type: "checkbox", class: "switch", checked: n > 1 });
  const hint = el("small", { class: "muted" });
  const say = () => (hint.textContent = split.checked ? `Se crearán ${n} planos: «${name} - Hoja 1», …` : `Un solo plano con ${n} páginas.`);
  split.addEventListener("change", say);
  say();
  dialog({
    title: `Importar «${name}»`,
    body: [
      el("p", { class: "muted" }, plural(n, "hoja", "hojas")),
      same && el("p", { class: "error" }, `Este PDF ya está en el proyecto como «${same.name}». Puedes importarlo otra vez si lo necesitas.`),
      n > 1 && el("label", { class: "row between" }, el("span", {}, el("strong", {}, "Separar cada hoja en un plano"), el("br"), hint), split),
      el("div", { class: "label" }, "Carpeta"), target.root,
    ],
    actions: [{ label: "Cancelar" }, { label: "Importar", submit: true, run: () => { save(n > 1 && split.checked, target.value); } }],
  });

  async function save(splitSheets, specialtyId) {
    const wait = progressDialog("Importando", "Subiendo el plano…");
    try {
      const filePath = `/files/pdfs/${uuid()}.pdf`;
      await upload(filePath, file, "application/pdf");
      const now = Date.now();
      const make = (docName, pageCount, firstPage) => ({ id: uuid(), projectId, name: docName, filePath, sha256, pageCount, revision: "", importedAt: now + firstPage, firstPage, specialtyId });
      const docs = splitSheets ? sizes.map((_, i) => make(`${name} - Hoja ${i + 1}`, 1, i)) : [make(name, n, 0)];
      if (specialtyId) collapsed.delete(specialtyId);
      commit([
        ...docs.map((d) => rowFor("documents", d)),
        ...docs.flatMap((d) => Array.from({ length: d.pageCount }, (_, i) => {
          const [widthPt, heightPt] = sizes[d.firstPage + i];
          return rowFor("pages", { documentId: d.id, pageIndex: i, widthPt, heightPt, rotation: 0, label: "" });
        })),
      ], projectId);
      if (docs.length === 1) go(`plano/${docs[0].id}`);
      else snack(`Se crearon ${docs.length} planos, uno por hoja.`);
    } catch (e) {
      snack(e.message === "SESSION" ? "La sesión venció. Vuelve a entrar." : `No se pudo subir el plano: ${e.message}`);
    } finally {
      wait.close();
    }
  }
}

// ------------------------------------------------------------------ papelera

function trashDialog(projectId) {
  const list = el("div", { class: "rows" });
  const day = 86_400_000;
  const draw = () => {
    const gone = store.trashed("documents").filter((d) => d.projectId === projectId && Date.now() - d.deletedAt < KEEP_DAYS * day).sort((a, b) => b.deletedAt - a.deletedAt);
    list.replaceChildren(...(gone.length ? gone.map((d) => el("div", { class: "line" },
      el("div", { class: "grow" }, d.name, el("div", { class: "muted small" }, `Borrado el ${fmtDate(d.deletedAt)} · quedan ${Math.max(0, KEEP_DAYS - Math.floor((Date.now() - d.deletedAt) / day))} días`)),
      btn("Restaurar", () => { commit(restore(store, "documents", d.id), projectId); draw(); snack(`Plano «${d.name}» restaurado.`); }, { kind: "text" }),
    )) : [el("p", {}, "No hay planos borrados.")]));
  };
  draw();
  dialog({ title: "Papelera", body: [el("p", { class: "muted small" }, `Lo borrado se guarda ${KEEP_DAYS} días y luego se elimina definitivamente.`), list], actions: [{ label: "Cerrar" }] });
}

// ------------------------------------------------------------------ responsables

function peopleTable(projectId) {
  const body = el("tbody");
  const hint = el("p", { class: "muted" }, "Todavía no hay responsables. Toca Agregar.");
  const tops = foldersOf(projectId).filter((s) => !s.parentId);
  const save = (id, patch) => { const p = get("people", id); if (p) commit([rowFor("people", { ...p, ...patch })], projectId); };

  function row(p) {
    const cell = (key, placeholder, type = "text") => {
      const input = el("input", { value: p[key] ?? "", placeholder, type, "aria-label": placeholder });
      input.addEventListener("input", () => save(p.id, { [key]: input.value.trim() }));
      return el("td", {}, input);
    };
    const spec = el("select", { "aria-label": "Especialidad" }, el("option", { value: "" }, "Ninguna"), tops.map((s) => el("option", { value: s.id, selected: s.id === p.specialtyId }, s.name)));
    spec.addEventListener("change", () => save(p.id, { specialtyId: spec.value || null }));
    const tr = el("tr", {}, cell("name", "Nombre"), el("td", {}, spec), cell("role", "Cargo"), cell("company", "Empresa"), cell("phone", "Teléfono", "tel"), cell("email", "correo@…", "email"),
      el("td", { class: "acts" },
        iconBtn("mail", "Enviar sus pendientes por correo", async () => {
          const now = get("people", p.id);
          if (!now?.name.trim()) return snack("Escribe primero el nombre.");
          (await import("./report.js")).mailAssignee(projectId, now.name);
        }),
        iconBtn("trash", "Borrar", () => {
          const who = get("people", p.id)?.name;
          confirmDialog(who ? `¿Borrar a ${who}?` : "¿Borrar esta fila?", "Sale del catálogo. Las observaciones que ya tenía asignadas conservan su nombre.", "Borrar", () => {
            commit(softDelete(store, "people", p.id), projectId);
            tr.remove();
            hint.hidden = body.childElementCount > 0;
          });
        })));
    return tr;
  }
  const add = () => {
    const r = newPerson(projectId);
    commit([r], projectId);
    const tr = row(r.data);
    body.append(tr);
    hint.hidden = true;
    tr.querySelector("input").focus();
  };
  body.append(...peopleOf(projectId).sort((a, b) => a.name.localeCompare(b.name)).map(row));
  hint.hidden = body.childElementCount > 0;
  dialog({
    title: "Responsables", cls: "wide",
    body: [
      el("p", { class: "muted small" }, "Toca una celda para corregirla; se guarda sola. Con el sobre se arma un PDF con lo pendiente de esa persona y se abre tu correo."),
      hint,
      el("div", { class: "tbl" }, el("table", { class: "people" }, el("thead", {}, el("tr", {}, ["Nombre", "Especialidad", "Cargo", "Empresa", "Teléfono", "Correo", ""].map((h) => el("th", {}, h)))), body)),
      btn("Agregar", add, { ic: "personAdd", kind: "tonal" }),
    ],
    actions: [{ label: "Listo" }],
  });
}

function specialtyMail(projectId) {
  const folders = foldersOf(projectId);
  const byId = new Map(folders.map((f) => [f.id, f]));
  const roots = folders.filter((f) => !f.parentId);
  if (!roots.length) return snack("El proyecto no tiene especialidades todavía.");
  let spec = roots[0], kind = "ALL", pendingOnly = true;
  let chosen = new Set();
  const body = el("div", {});
  const extra = el("input", { placeholder: "Otros correos (separados por coma)", "aria-label": "Otros correos" });
  const team = () => peopleOf(projectId).filter((p) => p.name.trim() && inFolder(byId, p.specialtyId, spec.id));
  const pick = (s) => { spec = s; chosen = new Set(team().filter((p) => p.email.trim()).map((p) => p.id)); draw(); };
  function draw() {
    const people = team();
    body.replaceChildren(
      el("div", { class: "label" }, "Especialidad"), el("div", { class: "chips" }, roots.map((s) => chip(s.name, s === spec, () => pick(s)))),
      el("div", { class: "label" }, "Qué enviar"),
      el("div", { class: "chips" }, [["ALL", "Todo"], ["OBS", "Observaciones"], ["RFI", "RFI"]].map(([k, l]) => chip(l, kind === k, () => { kind = k; draw(); }))),
      el("div", { class: "chips" }, chip("Solo pendientes", pendingOnly, () => { pendingOnly = true; draw(); }), chip("Todas", !pendingOnly, () => { pendingOnly = false; draw(); })),
      el("div", { class: "label" }, "Para"),
      people.length ? "" : el("p", { class: "muted small" }, "No hay responsables de esta especialidad en el catálogo. Escribe los correos abajo."),
      ...people.map((p) => el("label", { class: "check" },
        el("input", { type: "checkbox", checked: chosen.has(p.id), disabled: !p.email.trim(), onchange: (ev) => (ev.target.checked ? chosen.add(p.id) : chosen.delete(p.id)) }),
        el("span", {}, p.name, el("small", { class: "muted" }, p.email.trim() || "Sin correo (agrégalo en Responsables)")))),
      extra,
    );
  }
  pick(spec);
  dialog({
    title: "Enviar por especialidad", body,
    actions: [{ label: "Cancelar" }, {
      label: "Preparar correo", submit: true,
      run: () => {
        const to = [...team().filter((p) => chosen.has(p.id)).map((p) => p.email.trim()), ...extra.value.split(/[,;]/).map((s) => s.trim()).filter(Boolean)];
        import("./report.js").then((r) => r.mailSpecialty(projectId, spec.id, { observations: kind !== "RFI", rfis: kind !== "OBS", pendingOnly }, [...new Set(to)]));
      },
    }],
  });
}

// ------------------------------------------------------------------ campos adicionales

const FIELD_TYPES = { TEXT: "Texto", NUMBER: "Número", DATE: "Fecha", CHOICE: "Lista de opciones", BOOLEAN: "Sí / No" };

function fieldsDialog(projectId) {
  const list = el("div", { class: "rows" });
  const fields = () => rows("custom_fields").filter((f) => f.projectId === projectId).sort((a, b) => a.sortOrder - b.sortOrder);
  const draw = () => list.replaceChildren(...(fields().length ? fields().map((f) => el("div", { class: "line" },
    el("div", { class: "grow" }, f.name, el("div", { class: "muted small" }, FIELD_TYPES[f.type])),
    iconBtn("edit", `Editar ${f.name}`, () => edit(f)),
    iconBtn("trash", `Eliminar ${f.name}`, () => confirmDialog(`¿Eliminar «${f.name}»?`, "Se borrará este campo y lo que se haya escrito en él en todas las observaciones.", "Eliminar", () => { commit(softDelete(store, "custom_fields", f.id), projectId); draw(); })),
  )) : [el("p", {}, "Todavía no hay campos.")]));

  function edit(existing) {
    let type = existing?.type ?? "TEXT";
    const name = el("input", { value: existing?.name ?? "", placeholder: "Ej. Partida, Contratista" });
    const options = el("textarea", { rows: 4, value: existing?.options ?? "" });
    const optionsRow = el("label", {}, "Opciones, una por línea", options);
    const types = el("div", { class: "chips" });
    const drawTypes = () => {
      types.replaceChildren(...Object.entries(FIELD_TYPES).map(([k, l]) => chip(l, k === type, () => { type = k; drawTypes(); })));
      optionsRow.hidden = type !== "CHOICE";
      check();
    };
    const d = dialog({
      title: existing ? "Editar campo" : "Nuevo campo",
      body: [el("label", {}, "Nombre", name), el("div", { class: "label" }, "Tipo"), types, optionsRow],
      actions: [{ label: "Cancelar" }, {
        label: "Guardar", submit: true,
        run: () => {
          const data = existing ? get("custom_fields", existing.id) : { id: uuid(), projectId, sortOrder: nextOrder(fields()) };
          commit([rowFor("custom_fields", { ...data, name: name.value.trim(), type, options: options.value.trim() })], projectId);
          draw();
        },
      }],
    });
    function check() { d.buttons[1].disabled = !name.value.trim() || (type === "CHOICE" && !options.value.trim()); }
    name.addEventListener("input", check);
    options.addEventListener("input", check);
    drawTypes();
    name.focus();
  }
  draw();
  dialog({
    title: "Campos adicionales",
    body: [el("p", { class: "muted small" }, "Aparecen en cada observación del proyecto, en el informe y en el Excel."), list, btn("Añadir campo", () => edit(null), { ic: "plus", kind: "text" })],
    actions: [{ label: "Listo" }],
  });
}
