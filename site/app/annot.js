// Anotaciones sobre el plano. Misma geometría que AnnotGeometry/AnnotPainter de la app: los tamaños son
// proporcionales a la página, así una nube se ve igual en el celular, en la web y en los informes.
import { decode } from "./measure.js";

/** Colores de anotación: rojo, azul, verde, naranja y negro. */
export const ANNOT_COLORS = [0xffd93f3f, 0xff1f5fbf, 0xff2e9d5b, 0xffe07a1f, 0xff1b1f27];
export const ANNOT_LABEL = { CLOUD: "Nube", ARROW: "Flecha", RECT: "Rectángulo", TEXT: "Texto", PEN: "Trazo" };

export const argbToCss = (c) => `#${(Number(c) % 0x1000000).toString(16).padStart(6, "0")}`;
export const strokeWidth = (w, h, weight) => Math.max(w, h) * 0.0022 * weight;
export const textSize = (w, h, weight) => Math.max(w, h) * 0.016 * weight;

function corners(a, b) {
  const l = Math.min(a.x, b.x), r = Math.max(a.x, b.x), t = Math.min(a.y, b.y), d = Math.max(a.y, b.y);
  return [{ x: l, y: t }, { x: r, y: t }, { x: r, y: d }, { x: l, y: d }];
}

/** Contorno de nube: el rectángulo recorrido en sentido horario con arcos hacia afuera. */
export function cloud(a, b, bump) {
  const c = corners(a, b);
  const out = [];
  const minSide = Math.min(c[1].x - c[0].x, c[2].y - c[1].y);
  const d = Math.max(1, Math.min(bump, Math.max(minSide / 2, 1)));
  for (let i = 0; i < 4; i++) {
    const s = c[i], e = c[(i + 1) % 4];
    const len = Math.hypot(e.x - s.x, e.y - s.y);
    if (len < 1e-3) continue;
    const n = Math.max(1, Math.round(len / d));
    const dx = (e.x - s.x) / len, dy = (e.y - s.y) / len;
    const seg = len / n, r = seg / 2;
    for (let k = 0; k < n; k++) {
      const mx = s.x + dx * (k * seg + r), my = s.y + dy * (k * seg + r);
      for (let j = 0; j <= 10; j++) {
        if (out.length && j === 0) continue;
        const t = (Math.PI * j) / 10, ct = Math.cos(t), st = Math.sin(t);
        out.push({ x: mx - dx * r * ct + dy * r * st, y: my - dy * r * ct - dx * r * st });
      }
    }
  }
  return out;
}

/** Trazo (abierto o cerrado) y punta de flecha de una anotación, en unidades de una página de w×h. */
export function shape(type, points, w, h, weight = 1) {
  const pts = points.map((p) => ({ x: p.x * w, y: p.y * h }));
  if (pts.length < 2 || type === "TEXT") return null;
  const sw = strokeWidth(w, h, weight);
  const a = pts[0], b = pts.at(-1);
  if (type === "PEN") return { line: pts, closed: false, sw };
  if (type === "RECT") return { line: corners(a, b), closed: true, sw };
  if (type === "CLOUD") return { line: cloud(a, b, Math.max(w, h) * 0.022), closed: true, sw };
  const len = Math.hypot(b.x - a.x, b.y - a.y);
  if (len < 1e-3) return null;
  const ux = (b.x - a.x) / len, uy = (b.y - a.y) / len;
  const hl = Math.min(sw * 6, len * 0.6);
  const base = { x: b.x - ux * hl, y: b.y - uy * hl };
  const head = [b, { x: base.x - uy * hl * 0.5, y: base.y + ux * hl * 0.5 }, { x: base.x + uy * hl * 0.5, y: base.y - ux * hl * 0.5 }];
  return { line: [a, base], closed: false, head, sw };
}

/** Caja aproximada del texto (sin medir la fuente). */
export function textBox(p, text, size) {
  const lines = (text || "").split("\n");
  return { x: p.x, y: p.y, w: Math.max(...lines.map((l) => l.length)) * size * 0.56 + size * 0.6, h: lines.length * size * 1.25 + size * 0.4, lines };
}

const segDist = (p, a, b) => {
  const vx = b.x - a.x, vy = b.y - a.y, l2 = vx * vx + vy * vy;
  const t = l2 <= 0 ? 0 : Math.min(1, Math.max(0, ((p.x - a.x) * vx + (p.y - a.y) * vy) / l2));
  return Math.hypot(p.x - (a.x + t * vx), p.y - (a.y + t * vy));
};

/** true si [p] toca la anotación, con tolerancia [tol] en unidades de dibujo. */
export function hit(a, w, h, p, tol) {
  const points = decode(a.points);
  if (a.type === "TEXT") {
    if (!points.length) return false;
    const b = textBox({ x: points[0].x * w, y: points[0].y * h }, a.text, textSize(w, h, a.weight || 1));
    return p.x >= b.x - tol && p.x <= b.x + b.w + tol && p.y >= b.y - tol && p.y <= b.y + b.h + tol;
  }
  const s = shape(a.type, points, w, h, a.weight || 1);
  if (!s) return false;
  const lines = [s.closed ? [...s.line, s.line[0]] : s.line, s.head ?? []];
  return lines.some((l) => l.some((q, i) => i > 0 && segDist(p, l[i - 1], q) <= tol + s.sw));
}

/** Reduce un trazo a mano alzada: descarta los puntos que están a menos de [minStep]. */
export function simplify(points, minStep) {
  if (points.length < 3) return points;
  const out = [points[0]];
  for (const p of points.slice(1, -1)) if (Math.hypot(p.x - out.at(-1).x, p.y - out.at(-1).y) >= minStep) out.push(p);
  return [...out, points.at(-1)];
}

/** Dibuja anotaciones sobre un canvas de w×h (recortes e imágenes de los informes). */
export function paint(g, w, h, annotations) {
  g.save();
  g.lineCap = g.lineJoin = "round";
  for (const a of annotations) {
    const points = decode(a.points);
    const color = argbToCss(a.colorArgb);
    if (a.type === "TEXT") {
      if (!points.length || !a.text) continue;
      const size = textSize(w, h, a.weight || 1);
      const b = textBox({ x: points[0].x * w, y: points[0].y * h }, a.text, size);
      g.font = `700 ${size}px Roboto, system-ui, sans-serif`;
      b.w = Math.max(...b.lines.map((l) => g.measureText(l).width)) + size * 0.6;
      g.fillStyle = "#ffffffe6";
      g.fillRect(b.x, b.y, b.w, b.h);
      g.strokeStyle = g.fillStyle = color;
      g.lineWidth = strokeWidth(w, h, 0.6);
      g.strokeRect(b.x, b.y, b.w, b.h);
      b.lines.forEach((l, i) => g.fillText(l, b.x + size * 0.3, b.y + (i + 1) * size * 1.25 - size * 0.1));
      continue;
    }
    const s = shape(a.type, points, w, h, a.weight || 1);
    if (!s) continue;
    const trace = (pts, close) => {
      g.beginPath();
      pts.forEach((p, i) => (i ? g.lineTo(p.x, p.y) : g.moveTo(p.x, p.y)));
      if (close) g.closePath();
    };
    g.strokeStyle = g.fillStyle = color;
    g.lineWidth = s.sw;
    trace(s.line, s.closed);
    g.stroke();
    if (s.head) {
      trace(s.head, true);
      g.fill();
    }
  }
  g.restore();
}
