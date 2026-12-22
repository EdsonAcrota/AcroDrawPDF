// Planos en PDF: se abren una vez y se comparten entre el visor, las miniaturas y los informes.
import * as pdfjs from "https://cdn.jsdelivr.net/npm/pdfjs-dist@4.10.38/build/pdf.min.mjs";
import { cached, fileBlob } from "./core.js";

pdfjs.GlobalWorkerOptions.workerSrc = "https://cdn.jsdelivr.net/npm/pdfjs-dist@4.10.38/build/pdf.worker.min.mjs";

const open = new Map(); // ruta → Promise<PDFDocumentProxy>; se quedan los últimos usados

export const readPdf = async (blob) => pdfjs.getDocument({ data: await blob.arrayBuffer() }).promise;

export function loadPdf(path) {
  let p = open.get(path);
  if (!p) {
    p = fileBlob(path).then(readPdf);
    p.catch(() => open.delete(path));
  }
  open.delete(path);
  open.set(path, p);
  if (open.size > 4) {
    const [oldest, old] = open.entries().next().value;
    open.delete(oldest);
    // Con un margen, por si alguna pantalla todavía lo está dibujando.
    old.then((d) => setTimeout(() => ![...open.values()].includes(old) && d.destroy(), 60_000)).catch(() => {});
  }
  return p;
}

/** Hoja [index] del plano: un plano separado de un PDF de varias hojas empieza en firstPage. */
export const docPage = async (doc, index) => (await loadPdf(doc.filePath)).getPage((doc.firstPage || 0) + index + 1);

/** Dibuja la hoja completa en un canvas de [width] píxeles, sobre blanco. */
export async function renderPage(page, width) {
  const viewport = page.getViewport({ scale: width / page.getViewport({ scale: 1 }).width });
  const c = document.createElement("canvas");
  c.width = Math.max(1, Math.floor(viewport.width));
  c.height = Math.max(1, Math.floor(viewport.height));
  await page.render({ canvasContext: c.getContext("2d"), viewport }).promise;
  return c;
}

// Miniaturas: se hacen de a una, solo las que se ven, y quedan guardadas en el navegador.
const thumbs = new Map(); // id del plano → Promise<url>
let turn = Promise.resolve();

export function thumbUrl(doc) {
  if (!thumbs.has(doc.id)) {
    const p = (turn = turn.catch(() => {}).then(async () => {
      const blob = await cached(`miniaturas/${doc.id}`, async () => {
        const c = await renderPage(await docPage(doc, 0), 480);
        return new Promise((ok, fail) => c.toBlob((b) => (b ? ok(b) : fail(new Error("miniatura"))), "image/png"));
      });
      return URL.createObjectURL(blob);
    }));
    p.catch(() => thumbs.delete(doc.id));
    thumbs.set(doc.id, p);
  }
  return thumbs.get(doc.id);
}
