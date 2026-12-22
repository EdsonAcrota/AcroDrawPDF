// Reglas de datos que la web debe cumplir igual que la app Android.
import test from "node:test";
import assert from "node:assert/strict";
import * as m from "../site/app/model.js";

let n = 0;
const uuid = () => `id-${++n}`;
function sample() {
  const s = new m.Store();
  const put = (tbl, data) => s.set(m.rowFor(tbl, data, 1));
  put("projects", { id: "P", name: "Obra" });
  put("documents", { id: "D", projectId: "P", specialtyId: "B" });
  put("documents", { id: "X", projectId: "OTRO" });
  put("custom_fields", { id: "F", projectId: "P" });
  put("pins", { id: "A", documentId: "D", number: 4, isRfi: 0, rfiNumber: null, status: "OPEN", assignee: "" });
  put("pins", { id: "R", documentId: "D", number: 0, isRfi: 1, rfiNumber: 2, status: "OPEN", assignee: "" });
  put("pins", { id: "Z", documentId: "X", number: 99, isRfi: 0 });
  put("custom_field_values", { pinId: "A", fieldId: "F", value: "1" });
  put("pin_events", { id: "E", pinId: "A", type: "FIX", createdAt: 1 });
  put("attachments", { id: "T", eventId: "E", pinId: "A" });
  return s;
}
const apply = (s, rows) => rows.forEach((r) => s.set(r));

test("la fila que se sube siempre es más nueva que la anterior y no lleva marcas locales", () => {
  const r = m.rowFor("pins", { id: "A", updatedAt: 500, dirty: 1 }, 100);
  assert.equal(r.updatedAt, 501);
  assert.equal(r.data.updatedAt, 501);
  assert.ok(!("dirty" in r.data));
  assert.equal(m.rowFor("pages", { documentId: "D", pageIndex: 2 }).id, "D:2");
  assert.equal(m.rowFor("custom_field_values", { pinId: "A", fieldId: "F" }).id, "A:F");
});

test("borrar arrastra a los hijos y restaurar devuelve solo lo que se borró junto", () => {
  const s = sample();
  apply(s, m.softDelete(s, "pins", "R", 50));
  const gone = m.softDelete(s, "documents", "D", 100);
  assert.deepEqual(gone.map((r) => `${r.tbl}|${r.id}`).sort(), ["attachments|T", "custom_field_values|A:F", "documents|D", "pin_events|E", "pins|A"]);
  assert.ok(gone.every((r) => r.deletedAt === 100));
  apply(s, gone);
  assert.equal(s.get("pins", "A"), undefined);
  apply(s, m.restore(s, "documents", "D", 200));
  assert.ok(s.get("attachments", "T") && s.get("pins", "A"));
  assert.equal(s.get("pins", "R"), undefined, "lo borrado antes sigue borrado");
});

test("borrar un pin y su campo a la vez no repite el valor", () => {
  const s = sample();
  assert.equal(m.softDelete(s, "projects", "P", 9).filter((r) => r.tbl === "custom_field_values").length, 1);
});

test("los correlativos son por proyecto y no repiten números borrados", () => {
  const s = sample();
  assert.equal(m.nextNumber(s, "P"), 5);
  assert.equal(m.nextNumber(s, "P", "rfiNumber"), 3);
  apply(s, m.softDelete(s, "documents", "D", 100));
  assert.equal(m.nextNumber(s, "P"), 5);
  assert.equal(m.nextNumber(s, "VACIO"), 1);
});

test("un pin creado como RFI recibe número de observación solo si se convierte", () => {
  const s = sample();
  const p = m.newPin(s, "P", { id: "N", documentId: "D", pageIndex: 0, x: 0, y: 0, rfi: true });
  assert.equal(m.pinCode(p), "RFI-003");
  assert.equal(p.number, 0);
  const o = m.switchKind(s, "P", p, false);
  assert.equal(m.pinCode(o), "OBS-005");
  assert.equal(m.pinCode(m.switchKind(s, "P", o, true)), "RFI-003", "conserva su número de RFI");
});

test("la primera respuesta fecha el RFI y lo marca como respondido", () => {
  assert.deepEqual(m.answerPatch({ answer: null, answeredAt: null, status: "OPEN" }, "Sí", 7), { answer: "Sí", answeredAt: 7, status: "RESOLVED" });
  assert.deepEqual(m.answerPatch({ answer: "Sí", answeredAt: 7, status: "OPEN" }, "Sí, 2.60", 9), { answer: "Sí, 2.60" });
  assert.deepEqual(m.answerPatch({ answer: "Sí", answeredAt: 7, status: "RESOLVED" }, "  "), { answer: null, answeredAt: null });
});

test("el historial junta los cambios seguidos del mismo tipo", () => {
  const s = sample();
  const a = s.get("pins", "A");
  const b = { ...a, assignee: "An" }, c = { ...a, assignee: "Ana" };
  apply(s, m.logChanges(s, a, b, uuid, 1000));
  apply(s, m.logChanges(s, b, c, uuid, 2000));
  const mine = () => s.rows("pin_events").filter((e) => e.type === "ASSIGNED");
  assert.deepEqual(mine().map((e) => e.text), ["Ana"]);
  apply(s, m.logChanges(s, c, { ...c, assignee: "Luis" }, uuid, 2000 + m.COALESCE_MS));
  assert.deepEqual(mine().map((e) => e.text), ["Ana", "Luis"]);
});

test("árbol: huérfanas arriba, planos sueltos al final y sin ciclos infinitos", () => {
  const f = [{ id: "A", parentId: null }, { id: "B", parentId: "A" }, { id: "H", parentId: "no-existe" }];
  const t = m.buildTree(f, [{ id: "1", specialtyId: "B" }, { id: "2", specialtyId: null }]);
  assert.deepEqual(t.map((x) => x.key), ["A", "H", "none"]);
  assert.equal(t[0].total, 1);
  assert.deepEqual(m.flattenFolders(t).map((x) => [x.folder.id, x.depth]), [["A", 0], ["B", 1], ["H", 0]]);
  const loop = new Map([["A", { id: "A", parentId: "B" }], ["B", { id: "B", parentId: "A" }]]);
  assert.equal(m.inFolder(loop, "A", "Z"), false);
});

test("al borrar una carpeta sus planos y subcarpetas suben un nivel", () => {
  const s = new m.Store();
  apply(s, [m.rowFor("specialties", { id: "A", parentId: null }), m.rowFor("specialties", { id: "B", parentId: "A" }), m.rowFor("specialties", { id: "C", parentId: "B" }), m.rowFor("documents", { id: "D", specialtyId: "B" })]);
  apply(s, m.deleteFolder(s, s.get("specialties", "B")));
  assert.equal(s.get("documents", "D").specialtyId, "A");
  assert.equal(s.get("specialties", "C").parentId, "A");
  assert.equal(s.get("specialties", "B"), undefined);
});
