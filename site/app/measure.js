// Geometría de mediciones. Misma lógica que la app: todo se calcula en puntos PDF (1/72")
// y se multiplica por la escala de la página (metros reales por punto PDF).

export const METERS_PER_PDF_POINT = 0.0254 / 72;

export const metersPerPointFromRatio = (ratio) => METERS_PER_PDF_POINT * ratio;
export const ratioOf = (metersPerPoint) => metersPerPoint / METERS_PER_PDF_POINT;

export const decode = (s) =>
  String(s || "")
    .split(";")
    .map((part) => part.split(",").map(Number))
    .filter((xy) => xy.length === 2 && xy.every(Number.isFinite))
    .map(([x, y]) => ({ x, y }));

export const encode = (points) => points.map((p) => `${+p.x.toFixed(6)},${+p.y.toFixed(6)}`).join(";");

export const distancePt = (a, b, w, h) => Math.hypot((b.x - a.x) * w, (b.y - a.y) * h);

export function lengthPt(points, w, h, closed = false) {
  if (points.length < 2) return 0;
  let sum = 0;
  for (let i = 1; i < points.length; i++) sum += distancePt(points[i - 1], points[i], w, h);
  if (closed && points.length > 2) sum += distancePt(points.at(-1), points[0], w, h);
  return sum;
}

/** Área del polígono en puntos² (fórmula del cordón de zapato). */
export function areaPt2(points, w, h) {
  if (points.length < 3) return 0;
  let sum = 0;
  for (let i = 0; i < points.length; i++) {
    const a = points[i];
    const b = points[(i + 1) % points.length];
    sum += a.x * w * (b.y * h) - b.x * w * (a.y * h);
  }
  return Math.abs(sum) / 2;
}

export function measureValue(type, points, w, h, metersPerPoint) {
  return type === "AREA" ? areaPt2(points, w, h) * metersPerPoint ** 2 : lengthPt(points, w, h) * metersPerPoint;
}

export const metersPerPointFromTwoPoints = (a, b, w, h, realMeters) => {
  const d = distancePt(a, b, w, h);
  return d <= 0 || realMeters <= 0 ? null : realMeters / d;
};

const nf = (digits) => new Intl.NumberFormat("es-PE", { minimumFractionDigits: digits, maximumFractionDigits: digits });
export const formatLength = (m) => (m < 1 ? `${nf(1).format(m * 100)} cm` : `${nf(2).format(m)} m`);
export const formatArea = (m2) => `${nf(2).format(m2)} m²`;
export const formatValue = (type, value) => (type === "AREA" ? formatArea(value) : formatLength(value));

export const scaleText = (sc) => (sc ? sc.ratioLabel || `1:${Math.round(ratioOf(sc.metersPerPoint))}` : "");

/** Dónde va la etiqueta de una medición (igual que en la app y los informes). */
export function measureAnchor(type, pts) {
  const avg = (k) => pts.reduce((n, p) => n + p[k], 0) / pts.length;
  if (type === "AREA") return { x: avg("x"), y: avg("y") };
  if (type === "DISTANCE") return { x: (pts[0].x + pts.at(-1).x) / 2, y: (pts[0].y + pts.at(-1).y) / 2 };
  return pts.at(-1);
}
