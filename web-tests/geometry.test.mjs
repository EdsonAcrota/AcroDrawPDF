// Mediciones y anotaciones: mismos valores que MeasureMathTest y AnnotGeometryTest de la app.
import test from "node:test";
import assert from "node:assert/strict";
import * as M from "../site/app/measure.js";
import * as A from "../site/app/annot.js";

const near = (a, b, tol = 1e-6) => assert.ok(Math.abs(a - b) < tol, `${a} ≠ ${b}`);

test("medidas a escala 1:50", () => {
  const k = M.metersPerPointFromRatio(50);
  near(M.measureValue("DISTANCE", [{ x: 0, y: 0 }, { x: 1, y: 0 }], 72, 100, k), 0.0254 * 50);
  near(M.measureValue("AREA", [{ x: 0, y: 0 }, { x: 1, y: 0 }, { x: 1, y: 1 }, { x: 0, y: 1 }], 72, 72, k), (0.0254 * 50) ** 2);
  assert.equal(M.metersPerPointFromTwoPoints({ x: 0, y: 0 }, { x: 0, y: 0 }, 10, 10, 5), null);
  assert.equal(M.scaleText({ metersPerPoint: k, ratioLabel: "" }), "1:50");
});

test("los puntos se guardan y se leen igual", () => {
  const pts = [{ x: 0.123456, y: 0.5 }, { x: 1, y: 0 }];
  assert.deepEqual(M.decode(M.encode(pts)), pts);
  assert.deepEqual(M.decode("basura;0.1,0.2"), [{ x: 0.1, y: 0.2 }]);
});

test("la nube rodea el rectángulo sin alejarse más que un arco", () => {
  for (const p of A.cloud({ x: 100, y: 80 }, { x: 10, y: 20 }, 10)) assert.ok(p.x > 3 && p.x < 107 && p.y > 13 && p.y < 87);
});

test("tocar una anotación la encuentra solo cerca de su trazo", () => {
  const r = { type: "RECT", points: "0.1,0.1;0.5,0.5", weight: 1 };
  assert.ok(A.hit(r, 100, 100, { x: 10, y: 30 }, 2));
  assert.ok(!A.hit(r, 100, 100, { x: 30, y: 30 }, 2));
});

test("colores de la app en CSS y flecha con punta", () => {
  assert.equal(A.argbToCss(0xffd93f3f), "#d93f3f");
  assert.equal(A.shape("ARROW", [{ x: 0, y: 0 }, { x: 1, y: 1 }], 100, 100).head.length, 3);
  assert.equal(A.shape("ARROW", [{ x: 0, y: 0 }, { x: 0, y: 0 }], 100, 100), null);
});
