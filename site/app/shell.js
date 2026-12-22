// Marco de la aplicación: barra superior de cada pantalla, cuenta y nube, y direcciones (#/proyecto/…, #/plano/…).
import { bus, clearFiles, flush, pull, signOut, sync } from "./core.js";
import { btn, dialog, el, fmtDateTime, iconBtn, plural } from "./ui.js";

export const go = (path) => (location.hash = `#/${path}`);
export const $ = (id) => document.getElementById(id);

/** Barra superior: flecha atrás, título, detalle y acciones de la pantalla. */
export function setTop({ back = null, title, sub = "", actions = [] }) {
  $("top-back").replaceChildren(...(back == null ? [] : [iconBtn("back", "Atrás", () => go(back))]));
  $("top-logo").toggleAttribute("hidden", back != null); // en un <svg> no existe la propiedad .hidden
  $("top-title").textContent = title;
  $("top-sub").textContent = sub;
  $("top-actions").replaceChildren(...actions.filter(Boolean));
  document.title = `${title} · AcroDrawPDF`;
}

const syncText = () =>
  sync.error || (sync.running ? "Guardando…" : sync.pending ? `${plural(sync.pending, "cambio", "cambios")} por subir` : "Todo está subido");

export function renderSync() {
  const b = $("sync-state");
  b.className = `sync ${sync.error ? "bad" : sync.running || sync.pending ? "busy" : "ok"}`;
  b.title = syncText();
  b.querySelector("span").textContent = sync.error ? "Sin guardar" : sync.running || sync.pending ? "Guardando…" : "Guardado";
}
bus.addEventListener("sync", renderSync);

/** Cuenta y nube, como el diálogo de la app. */
export function accountDialog() {
  const mail = localStorage.getItem("acrodraw.email") || "";
  const state = el("div", {});
  const draw = () => state.replaceChildren(
    el("p", {}, sync.last ? `Última sincronización: ${fmtDateTime(sync.last)}` : "Aún no se ha sincronizado."),
    el("p", { class: sync.error ? "error" : "muted" }, `${syncText()}.`),
  );
  draw();
  bus.addEventListener("sync", draw);
  const now = btn("Sincronizar ahora", async () => {
    now.disabled = true;
    try {
      await flush();
      await pull();
    } catch (e) {
      if (!sync.error) sync.error = `No se pudo sincronizar: ${e.message === "SESSION" ? "la sesión venció" : e.message}`;
      renderSync();
      draw();
    }
    now.disabled = false;
  });
  const out = btn("Cerrar sesión", async () => {
    await flush().catch(() => {});
    if (sync.pending && !confirm("Hay cambios que no se pudieron subir y se perderán. ¿Cerrar sesión de todos modos?")) return;
    await signOut();
    await clearFiles();
    location.replace(location.pathname);
  }, { kind: "ghost" });
  dialog({
    title: "Cuenta y nube",
    body: [el("p", {}, "Conectado como ", el("strong", {}, mail)), state, el("div", { class: "row" }, now, out),
      el("p", { class: "muted small" }, "Son los mismos proyectos que en la app del celular. Lo que cambies aquí llega al celular en su próxima sincronización.")],
    actions: [{ label: "Cerrar" }],
    onclose: () => bus.removeEventListener("sync", draw),
  });
}
