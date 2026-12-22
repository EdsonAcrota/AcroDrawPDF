// Arranque de la web: entrar a la cuenta y mostrar la pantalla que dice la dirección (#/proyecto/…, #/plano/…).
import { NeedsCode, apiUrl, bus, pending, pull, resetData, sendCode, setPending, signIn, sync, token, verifyCode } from "./core.js";
import { btn, el, emptyState } from "./ui.js";
import { $, accountDialog, renderSync, setTop } from "./shell.js";
import { renderHome, renderProject } from "./project.js";
import { closeDoc, refreshViewer, showDoc, wireViewer } from "./viewer.js";

const SCREENS = ["login", "verify", "setup", "screen", "workspace"];
let ready = false; // ya hay datos en pantalla

function show(id) {
  for (const s of SCREENS) $(s).hidden = s !== id;
  const out = id !== "screen" && id !== "workspace";
  document.body.classList.toggle("out", out);
  $("sync-state").hidden = out;
  if (out) {
    ready = false;
    setTop({ title: "AcroDrawPDF" });
  }
}

// ------------------------------------------------------------------ pantallas

let where = "";

function route() {
  if (!ready) return;
  const [screen, id, pin] = location.hash.replace(/^#\/?/, "").split("/").map(decodeURIComponent);
  const next = screen === "plano" ? "plano" : `${screen}/${id ?? ""}`;
  if (screen === "plano" && id) {
    show("workspace");
    showDoc(id, pin || null);
  } else {
    if (where === "plano") closeDoc();
    show("screen");
    if (screen === "proyecto" && id) renderProject($("screen"), id);
    else renderHome($("screen"));
    if (where !== next) scrollTo(0, 0);
  }
  where = next;
}
addEventListener("hashchange", () => {
  // «Atrás» del navegador cierra lo que esté abierto encima de la pantalla.
  document.querySelectorAll("dialog[open]").forEach((d) => d.close());
  document.querySelector(".menu")?.remove();
  route();
});

bus.addEventListener("data", (ev) => {
  if (!ready) return;
  if (where === "plano") refreshViewer(ev.detail.remote);
  else route();
});
bus.addEventListener("session", () => {
  $("login-error").textContent = "La sesión venció. Entra de nuevo; tus cambios sin subir siguen aquí.";
  $("email").value = localStorage.getItem("acrodraw.email") || "";
  show("login");
});

// ------------------------------------------------------------------ entrar

async function start() {
  if (!apiUrl()) return show("setup");
  try {
    await token();
  } catch {
    return show("login");
  }
  // Los cambios que no se subieron solo se conservan si vuelve a entrar la misma cuenta.
  const mail = localStorage.getItem("acrodraw.email") || "";
  if (start.mail && start.mail !== mail) resetData();
  start.mail = mail;
  show("screen");
  renderSync();
  if (!sync.last) $("screen").replaceChildren(el("p", { class: "muted loading" }, el("i", { class: "spin" }), "Cargando tus proyectos…"));
  try {
    await pull();
  } catch (e) {
    if (e.message === "SESSION") return show("login");
    $("screen").replaceChildren(emptyState("cloud", "No se pudo cargar", `${e.message}. Revisa tu conexión.`), el("p", { class: "center" }, btn("Reintentar", start)));
    return;
  }
  ready = true;
  where = "";
  route();
}

const BLOCKED = "El navegador bloqueó la sesión. Permite cookies de terceros para este sitio o usa otro navegador.";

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

/** Envía un formulario sin permitir dobles toques y muestra el error debajo. */
function onSubmit(form, error, run) {
  $(form).addEventListener("submit", async (ev) => {
    ev.preventDefault();
    const b = $(form).querySelector("[type=submit]");
    $(error).textContent = "";
    b.disabled = true;
    try {
      await run();
      $("password").value = "";
      setMode(false);
      await start();
    } catch (e) {
      if (e instanceof NeedsCode) askCode(e);
      else $(error).textContent = e.message === "SESSION" ? BLOCKED : e.message;
    } finally {
      b.disabled = false;
    }
  });
}
const onLink = (id, run) => $(id).addEventListener("click", (ev) => { ev.preventDefault(); run(); });

function resend() {
  $("verify-error").textContent = "";
  return sendCode(pending.email).then(() => ($("verify-info").textContent = "Te enviamos un código nuevo.")).catch((e) => ($("verify-error").textContent = e.message));
}

function askCode(e) {
  setPending({ email: e.email, password: e.password });
  $("verify-email").textContent = e.email;
  $("verify-error").textContent = $("verify-info").textContent = $("code").value = "";
  show("verify");
  if (!e.sent) resend();
  $("code").focus();
}

onSubmit("login-form", "login-error", async () => {
  await signIn($("email").value.trim(), $("password").value, signUpMode ? $("name").value.trim() : null);
  await token();
});
onSubmit("verify-form", "verify-error", async () => {
  await verifyCode($("code").value.trim());
  await token();
});
onLink("resend", resend);
onLink("verify-back", () => { setPending(null); show("login"); });
onLink("mode-toggle", () => setMode(!signUpMode));
$("setup-form").addEventListener("submit", (ev) => {
  ev.preventDefault();
  localStorage.setItem("acrodraw.api", $("api-url").value.trim().replace(/\/+$/, ""));
  start();
});
$("sync-state").addEventListener("click", accountDialog);

wireViewer();
start();
