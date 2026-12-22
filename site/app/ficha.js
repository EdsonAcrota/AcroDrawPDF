// Ficha de una observación o RFI, como PinSheet y PinHistory de la app: bloque rojo con lo observado o
// preguntado, bloque verde con la respuesta o las subsanaciones, y el historial. Todo se guarda al escribir.
import { MAX_UPLOAD, commit, fileBlob, fileUrl, get, refreshBeforeNumbering, rowFor, rows, store, upload, uploadImage, uuid } from "./core.js";
import { answerPatch, isPending, logChanges, nextOrder, pinCode, softDelete, restore, switchKind } from "./model.js";
import { EVENT, PRIORITY, STATUS, btn, chip, confirmDialog, dialog, docSpecialty, el, fmtDate, fmtDateTime, fromIsoDay, icon, iconBtn, isoDay, marker, personField, pickFiles, snack, statusLabel, withMic } from "./ui.js";

let open = null; // { root, id, onclose, ondelete }
let own = false; // el cambio lo hizo la propia ficha: los campos ya muestran lo nuevo

export function closeFicha() {
  open = null;
}

export function renderFicha(root, id, handlers) {
  open = { root, id, ...handlers };
  draw(0);
}

/** Vuelve a dibujar tras un cambio de afuera, salvo que se esté escribiendo en la ficha. */
export function refreshFicha(remote) {
  if (!open || own) return;
  const a = document.activeElement;
  const typing = open.root.contains(a) && /^(INPUT|TEXTAREA)$/.test(a.tagName);
  if (!(remote && typing)) draw();
}

const pinNow = () => get("pins", open.id);
const docNow = () => get("documents", pinNow().documentId);
const eventsOf = (id) => rows("pin_events").filter((e) => e.pinId === id).sort((a, b) => a.createdAt - b.createdAt);
const photosOf = (id) => rows("photos").filter((f) => f.pinId === id).sort((a, b) => a.sortOrder - b.sortOrder || a.takenAt - b.takenAt);

/** Guarda cambios del pin y los anota en el historial. Con [redraw] se rehace la ficha. */
function update(patch, redraw = false) {
  const before = pinNow();
  if (!before) return;
  const row = rowFor("pins", { ...before, ...patch });
  own = true;
  try {
    commit([row, ...logChanges(store, before, row.data, uuid)], docNow().projectId);
  } finally {
    own = false;
  }
  if (redraw) draw();
  else {
    // Al escribir no se rehace la ficha (se perdería el cursor); solo lo que depende del texto.
    open.root.querySelector(".history")?.replaceWith(history(pinNow()));
    const mail = open.root.querySelector(".mail-btn");
    if (mail) mail.replaceWith(mailButton(pinNow()));
  }
}

const label = (t) => el("div", { class: "label" }, t);
const block = (title, cls, ...children) => el("section", { class: `blk ${cls}` }, el("h4", {}, title), children);

function draw(scroll = open.root.querySelector(".ficha")?.scrollTop ?? 0) {
  const p = pinNow();
  if (!p) return;
  const doc = docNow();
  const rfi = !!p.isRfi;
  const preferred = docSpecialty(doc);
  const area = (value, placeholder, rows, oninput) => {
    const t = el("textarea", { value, placeholder, rows });
    const grow = () => { t.style.height = "auto"; t.style.height = `${t.scrollHeight + 2}px`; };
    t.addEventListener("input", () => { oninput(t.value); grow(); });
    requestAnimationFrame(grow);
    return withMic(t);
  };

  const title = el("input", { class: "title", value: p.title || "", placeholder: rfi ? "Asunto de la consulta" : "Título de la observación", "aria-label": "Título", oninput: () => update({ title: title.value }) });
  const setKind = async (to) => {
    if (to === rfi) return;
    await refreshBeforeNumbering();
    if (open) update(switchKind(store, doc.projectId, pinNow(), to), true);
  };

  const due = el("input", { type: "date", value: p.dueDate ? isoDay(p.dueDate) : "", "aria-label": "Fecha límite" });
  due.addEventListener("change", () => update({ dueDate: due.value ? fromIsoDay(due.value) : null }, true));
  let dueText = "";
  if (p.dueDate && isPending(p)) {
    const days = Math.round((fromIsoDay(isoDay(p.dueDate)) - fromIsoDay(isoDay(Date.now()))) / 86_400_000);
    dueText = days < 0 ? `Vencida hace ${-days} días` : days === 0 ? "Vence hoy" : `Faltan ${days} días`;
  }

  const photos = photosOf(p.id);
  const strip = el("div", { class: "photos" }, photos.map((f, i) => photoThumb(f.thumbnailPath || f.filePath, f.caption, () => photoViewer(p.id, i))));
  const addPhotos = async (capture) => {
    const files = await pickFiles({ accept: "image/*", multiple: !capture, capture });
    if (!files.length || !open) return;
    const pinId = p.id;
    const wait = el("div", { class: "ph loading" }, el("i", { class: "spin" }));
    strip.append(wait);
    let failed = 0, why = "";
    for (const file of files) {
      try {
        const img = await uploadImage(file, "photos");
        const { sizeBytes, ...data } = img;
        commit([rowFor("photos", { ...data, pinId, caption: "", takenAt: Date.now(), sortOrder: nextOrder(photosOf(pinId)) })], doc.projectId);
      } catch (e) {
        failed++;
        why = e.message;
      }
    }
    wait.remove();
    if (failed) snack(`${failed === 1 ? "No se pudo guardar una foto" : `No se pudieron guardar ${failed} fotos`}: ${why}.`);
  };

  const fields = rows("custom_fields").filter((f) => f.projectId === doc.projectId).sort((a, b) => a.sortOrder - b.sortOrder);
  const answerSection = () => {
    const meta = el("p", { class: "muted small" }, p.answeredAt ? `Respondida el ${fmtDate(p.answeredAt)}` : "");
    return block("Respuesta", (p.answer || "").trim() ? "fix" : "wait",
      area(p.answer || "", "Respuesta del proyectista", 3, (v) => {
        const patch = answerPatch(pinNow(), v);
        update(patch);
        // La primera respuesta cambia el estado y el color del bloque, sin soltar el cursor.
        const now = pinNow();
        meta.textContent = now.answeredAt ? `Respondida el ${fmtDate(now.answeredAt)}` : "";
        meta.closest(".blk").className = `blk ${(now.answer || "").trim() ? "fix" : "wait"}`;
        if (patch.status) statusRow.replaceWith((statusRow = statusChips(now)));
      }),
      label("Respondido por"),
      personField({ value: p.answeredBy || "", projectId: doc.projectId, preferred, oninput: (v) => update({ answeredBy: v.trim() || null }) }).root, meta);
  };

  let statusRow = statusChips(p);
  function statusChips(pin) {
    return el("div", { class: "chips" }, Object.keys(STATUS).map((s) => chip(statusLabel(s, rfi), pin.status === s, () => update({ status: s }, true), { "data-s": s })));
  }

  const body = el("div", { class: "ficha" },
    el("header", { class: "ficha-head" },
      marker(p, "big"),
      el("div", { class: "grow" }, el("small", { class: "code" }, pinCode(p)), title),
      iconBtn("trash", "Eliminar observación", () => open.ondelete(pinNow())),
      iconBtn("close", "Cerrar ficha", () => open.onclose())),
    label("Tipo"),
    el("div", { class: "chips" }, chip("Observación", !rfi, () => setKind(false)), chip("RFI (consulta)", rfi, () => setKind(true))),

    block(rfi ? "Pregunta" : "Observación", "ask",
      label("Estado"), statusRow,
      label("Prioridad"),
      el("div", { class: "chips" }, Object.entries(PRIORITY).map(([k, l]) => chip(l, p.priority === k, () => update({ priority: k }, true)))),
      label(rfi ? "Consulta" : "Descripción"),
      area(p.note || "", rfi ? "¿Qué se necesita aclarar? Cita planos, ejes o especificaciones…" : "Describe lo observado, ubicación, medidas…", 3, (v) => update({ note: v })),
      label(rfi ? "Responde" : "Responsable"),
      personField({ value: p.assignee || "", projectId: doc.projectId, preferred, placeholder: rfi ? "Proyectista o especialista que debe responder" : "Quién debe levantar la observación", oninput: (v) => update({ assignee: v }) }).root,
      label("Fecha límite"), due, dueText && el("p", { class: `small ${dueText.startsWith("Vencida") ? "error" : "muted"}` }, dueText),
      mailButton(p),
      label(photos.length ? `Fotos (${photos.length})` : "Fotos"),
      el("div", { class: "row" },
        matchMedia("(pointer: coarse)").matches && btn("Tomar foto", () => addPhotos("environment"), { ic: "camera", kind: "tonal" }),
        btn("Agregar fotos", () => addPhotos(), { ic: "image", kind: "ghost" })),
      strip,
      fields.length
        ? [label("Campos adicionales"), fields.map((f) => fieldInput(p, f, doc.projectId))]
        : el("p", { class: "muted small" }, "Puedes definir campos adicionales (partida, contratista…) en el menú ⋮ del proyecto.")),

    rfi ? answerSection() : block("Subsanación", "fix", fixes(p)),
    label("Historial"), history(p),
  );
  open.root.replaceChildren(body);
  body.scrollTop = scroll;
}

function mailButton(p) {
  const who = (p.assignee || "").trim();
  return btn(who ? `Enviar por correo a ${who}` : "Asigna un responsable para enviarle esta observación",
    async () => (await import("./report.js")).mailAssignee(docNow().projectId, who, p.id), { ic: "mail", kind: "ghost wide mail-btn", disabled: !who });
}

// ------------------------------------------------------------------ campos adicionales

function fieldInput(p, f, projectId) {
  const old = store.get("custom_field_values", `${p.id}:${f.id}`);
  const value = old?.value ?? "";
  const set = (v, redraw) => {
    const key = `${p.id}:${f.id}`;
    const now = store.get("custom_field_values", key) ?? store.dead.custom_field_values?.get(key) ?? { pinId: p.id, fieldId: f.id, value: "" };
    if (!v.trim() && !store.get("custom_field_values", key)) return;
    own = true;
    try {
      commit([rowFor("custom_field_values", { ...now, value: v.trim() ? v : now.value, deletedAt: v.trim() ? null : Date.now() })], projectId);
    } finally {
      own = false;
    }
    if (redraw) draw();
  };
  if (f.type === "BOOLEAN") {
    return el("label", { class: "row between field" }, f.name, el("input", { type: "checkbox", class: "switch", checked: value === "true", onchange: (ev) => set(ev.target.checked ? "true" : "") }));
  }
  if (f.type === "CHOICE") {
    const options = (f.options || "").split("\n").map((s) => s.trim()).filter(Boolean);
    return el("div", { class: "field" }, el("div", { class: "muted small" }, f.name), el("div", { class: "chips" }, options.map((o) => chip(o, value === o, () => set(value === o ? "" : o, true)))));
  }
  const input = el("input", { value, type: f.type === "DATE" ? "date" : "text", inputmode: f.type === "NUMBER" ? "decimal" : null });
  input.addEventListener("input", () => {
    if (f.type === "NUMBER" && input.value && input.value !== "-" && !Number.isFinite(Number(input.value.replace(",", ".")))) {
      input.setCustomValidity("Escribe solo números");
      return void input.reportValidity();
    }
    input.setCustomValidity("");
    set(input.value);
  });
  return el("label", { class: "field" }, f.name, input);
}

// ------------------------------------------------------------------ subsanaciones e historial

const statusTag = (s, rfi) => el("span", { class: "tag", "data-s": s }, `Quedó ${statusLabel(s, rfi).toLowerCase()}`);

function removeEvent(e, what) {
  confirmDialog(`¿Quitar ${what}?`, "Se quita del historial junto con sus fotos y archivos.", "Quitar", () => {
    const projectId = docNow().projectId;
    commit(softDelete(store, "pin_events", e.id), projectId);
    snack("Se quitó del historial", { label: "Deshacer", run: () => commit(restore(store, "pin_events", e.id), projectId) });
  });
}

function fixes(p) {
  const list = eventsOf(p.id).filter((e) => e.type === "FIX").reverse();
  return [
    !list.length && el("p", { class: "muted small" }, "Todavía no se registra la subsanación. Aquí va quién la hizo, qué hizo y sus fotos o archivos."),
    list.map((e) => el("div", { class: "fixrow" },
      el("div", { class: "row between top-align" },
        el("div", { class: "grow" }, el("small", { class: "muted" }, [fmtDateTime(e.createdAt), e.author].filter(Boolean).join(" · ")), e.text && el("p", {}, e.text), e.status && statusTag(e.status, p.isRfi)),
        iconBtn("close", "Quitar subsanación", () => removeEvent(e, "la subsanación"), "tiny")),
      attachments(e.id))),
    btn("Registrar subsanación", () => eventDialog("FIX"), { ic: "plus", kind: "ghost wide" }),
  ];
}

const EVENT_ICON = { STATUS: "flag", ASSIGNED: "person", FIX: "build", ANSWER: "answer", COMMENT: "chat" };

/** Línea de tiempo: cambios, respuestas y comentarios (las subsanaciones van aparte). */
function history(p) {
  const line = (ic, title, time, ...rest) => el("div", { class: "hrow" }, el("span", { class: "hic" }, icon(ic, 16)), el("div", { class: "grow" }, el("strong", {}, title), el("small", { class: "muted" }, fmtDateTime(time)), rest));
  return el("div", { class: "history" },
    eventsOf(p.id).filter((e) => e.type !== "FIX").reverse().map((e) => {
      const title = e.type === "STATUS" ? `Estado: ${statusLabel(e.status, p.isRfi)}` : e.type === "ASSIGNED" ? `Asignada a ${e.text}` : `${EVENT[e.type] ?? e.type}${e.author ? ` · ${e.author}` : ""}`;
      const row = line(EVENT_ICON[e.type] ?? "chat", title, e.createdAt,
        !["STATUS", "ASSIGNED"].includes(e.type) && e.text && el("p", {}, e.text), e.type !== "STATUS" && e.status && statusTag(e.status, p.isRfi), attachments(e.id));
      if (e.type === "COMMENT") row.append(iconBtn("close", "Quitar comentario", () => removeEvent(e, "el comentario"), "tiny"));
      return row;
    }),
    line("flag", "Creada", p.createdAt),
    btn("Agregar comentario", () => eventDialog("COMMENT"), { ic: "chat", kind: "text" }));
}

/** Fotos y archivos de un evento: miniaturas y fichas que se abren al tocarlas. */
function attachments(eventId) {
  const list = rows("attachments").filter((a) => a.eventId === eventId).sort((a, b) => a.createdAt - b.createdAt);
  const pics = list.filter((a) => a.isPhoto), files = list.filter((a) => !a.isPhoto);
  return [
    pics.length > 0 && el("div", { class: "photos" }, pics.map((a) => photoThumb(a.thumbnailPath || a.filePath, a.name, () => openAttachment(a)))),
    files.length > 0 && el("div", { class: "chips" }, files.map((a) => btn(a.name, () => openAttachment(a), { ic: "doc", kind: "chip file" }))),
  ];
}

function photoThumb(path, alt, onclick) {
  const b = el("button", { type: "button", class: "ph", title: alt || "Foto", "aria-label": alt || "Foto", onclick }, icon("image", 24));
  fileUrl(path).then((src) => b.replaceChildren(el("img", { src, alt: alt || "Foto" }))).catch(() => (b.title = "La foto aún no está en la nube"));
  return b;
}

/** Tipos que el navegador muestra sin ejecutar nada; el resto se descarga. */
const VIEWABLE = /^(application\/pdf|image\/(jpeg|png|webp|gif)|text\/plain)$/;

async function openAttachment(a) {
  // La pestaña se abre antes de bajar el archivo: después el navegador la bloquearía.
  const tab = VIEWABLE.test(a.mime) ? window.open("", "_blank") : null;
  try {
    const url = URL.createObjectURL(new Blob([await fileBlob(a.filePath)], { type: a.mime }));
    if (tab) tab.location = url;
    else el("a", { href: url, download: a.name || "archivo" }).click();
  } catch {
    tab?.close();
    snack(`${a.name || "El archivo"} aún no está en la nube. Abre la app del celular con internet.`);
  }
}

/** Registrar una subsanación (quién la hizo, qué hizo, fotos y archivos) o un comentario. */
function eventDialog(type) {
  const p = pinNow(), doc = docNow();
  const fix = type === "FIX";
  const pending = [];
  const who = personField({ value: fix ? p.assignee || "" : localStorage.getItem("acrodraw.author") || "", projectId: doc.projectId, preferred: docSpecialty(doc) });
  const text = el("textarea", { rows: 3, "aria-label": fix ? "Qué se hizo" : "Comentario" });
  const close = el("input", { type: "checkbox", checked: true });
  const canClose = fix && p.status !== "RESOLVED";
  const files = el("div", { class: "chips" });
  const note = el("p", { class: "error", role: "alert" });
  const drawFiles = () => {
    files.replaceChildren(...pending.map((f) => btn([f.name || "foto.jpg", icon("close", 14)], () => { pending.splice(pending.indexOf(f), 1); drawFiles(); }, { ic: f.photo ? "camera" : "doc", kind: "chip file", title: "Quitar" })));
    check();
  };
  const add = async (photo, options) => {
    for (const f of await pickFiles(options)) pending.push(Object.assign(f, { photo }));
    drawFiles();
  };
  const d = dialog({
    title: fix ? "Registrar subsanación" : "Comentario",
    body: [
      label(fix ? "Quién la realizó" : "Quién comenta"), who.root,
      label(fix ? "Qué se hizo" : "Comentario"), withMic(text),
      el("div", { class: "row" },
        matchMedia("(pointer: coarse)").matches && btn("Foto", () => add(true, { accept: "image/*", capture: "environment" }), { ic: "camera", kind: "text" }),
        btn("Fotos", () => add(true, { accept: "image/*", multiple: true }), { ic: "image", kind: "text" }),
        btn("Archivo", () => add(false, { multiple: true }), { ic: "clip", kind: "text" })),
      files, canClose && el("label", { class: "check" }, close, `Marcar como ${statusLabel("RESOLVED", p.isRfi).toLowerCase()}`), note,
    ],
    actions: [{ label: "Cancelar" }, { label: "Guardar", submit: true, run: save }],
  });
  function check() { d.buttons[1].disabled = !text.value.trim() && !pending.length; }
  text.addEventListener("input", check);
  check();

  async function save() {
    const status = canClose && close.checked ? "RESOLVED" : null;
    const author = who.input.value.trim();
    if (!fix && author) localStorage.setItem("acrodraw.author", author);
    d.buttons.forEach((b) => (b.disabled = true));
    const eventId = uuid();
    const out = [];
    try {
      for (const [i, f] of pending.entries()) {
        d.buttons[1].textContent = `Subiendo ${i + 1} de ${pending.length}…`;
        const common = { eventId, pinId: p.id, name: f.photo ? `${(f.name || "foto").replace(/\.\w+$/, "")}.jpg` : f.name || "archivo", createdAt: Date.now() + i };
        if (f.photo) {
          const img = await uploadImage(f, "attachments/photos");
          out.push(rowFor("attachments", { ...common, ...img, isPhoto: 1, mime: "image/jpeg" }));
        } else {
          if (f.size > MAX_UPLOAD) throw new Error("pesa más de 25 MB");
          const filePath = `/files/attachments/${uuid()}/${f.name.replace(/[\\/:*?"<>|]+/g, "_").slice(-80)}`;
          await upload(filePath, f, f.type || "application/octet-stream");
          out.push(rowFor("attachments", { ...common, id: uuid(), isPhoto: 0, mime: f.type || "application/octet-stream", filePath, thumbnailPath: null, width: 0, height: 0, sizeBytes: f.size }));
        }
        pending[i].done = true;
      }
    } catch (e) {
      const bad = pending.find((f) => !f.done);
      note.textContent = e.message === "SESSION" ? "La sesión venció. Vuelve a entrar." : `No se pudo subir ${bad?.name ?? "el archivo"}: ${e.message}.`;
      d.buttons.forEach((b) => (b.disabled = false));
      d.buttons[1].textContent = "Guardar";
      return false;
    }
    const now = get("pins", p.id);
    const changes = status && now && status !== now.status;
    commit([
      rowFor("pin_events", { id: eventId, pinId: p.id, type, text: text.value.trim(), author, status: changes ? status : null, createdAt: Date.now() }),
      ...out, ...(changes ? [rowFor("pins", { ...now, status })] : []),
    ], doc.projectId);
  }
}

// ------------------------------------------------------------------ visor de fotos

/** Fotos a pantalla completa: pasar entre ellas, ampliar, leyenda y borrar. */
function photoViewer(pinId, index) {
  const img = el("img", { alt: "" });
  const frame = el("div", { class: "pv-img", onclick: () => frame.classList.toggle("big") }, img);
  const count = el("span", {});
  const caption = el("input", { placeholder: "Añadir leyenda", "aria-label": "Leyenda" });
  const projectId = docNow().projectId;
  const nav = (step) => { index += step; show(); };
  const prev = iconBtn("prev", "Anterior", () => nav(-1)), next = iconBtn("next", "Siguiente", () => nav(1));
  caption.addEventListener("input", () => { const f = photosOf(pinId)[index]; if (f) commit([rowFor("photos", { ...f, caption: caption.value })], projectId); });
  const root = el("dialog", { class: "pv" },
    el("div", { class: "pv-top" }, iconBtn("close", "Cerrar", () => root.close()), count, iconBtn("trash", "Eliminar foto", () => {
      const f = photosOf(pinId)[index];
      commit(softDelete(store, "photos", f.id), projectId);
      snack("Foto eliminada", { label: "Deshacer", run: () => { commit(restore(store, "photos", f.id), projectId); if (root.open) show(); } });
      if (photosOf(pinId).length) show();
      else root.close();
    })), frame, prev, next, el("div", { class: "pv-cap" }, caption));
  function show() {
    const list = photosOf(pinId);
    index = Math.max(0, Math.min(index, list.length - 1));
    const f = list[index];
    count.textContent = `${index + 1} / ${list.length}`;
    prev.hidden = index === 0;
    next.hidden = index === list.length - 1;
    caption.value = f.caption || "";
    frame.classList.remove("big");
    img.removeAttribute("src");
    fileUrl(f.filePath).then((u) => { if (photosOf(pinId)[index]?.id === f.id) img.src = u; }).catch(() => snack("La foto aún no está en la nube."));
  }
  root.addEventListener("keydown", (ev) => {
    if (ev.target === caption) return;
    if (ev.key === "ArrowLeft" && !prev.hidden) nav(-1);
    if (ev.key === "ArrowRight" && !next.hidden) nav(1);
  });
  root.addEventListener("close", () => root.remove());
  document.body.append(root);
  root.showModal();
  show();
}
