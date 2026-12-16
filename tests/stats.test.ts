import test from "node:test";
import assert from "node:assert/strict";
import { cvWindow, tirWindow } from "../src/lib/refine";

const M = 60_000;
const DAY = 24 * 60 * M;
const now = Date.now();
const r = (agoMin: number, mgdl: number) => ({ ts: now - agoMin * M, mgdl, trend: "Flat", source: "xdrip" }) as never;

test("CV: SD over mean, within the window only", () => {
  // 100 and 140 alternating: mean 120, SD 20 → CV 16.7%
  const rs = Array.from({ length: 12 }, (_, i) => r(i * 5, i % 2 ? 140 : 100));
  const c = cvWindow(rs, DAY, now)!;
  assert.equal(c.n, 12);
  assert.equal(c.mean, 120);
  assert.equal(c.sd, 20);
  assert.ok(Math.abs(c.cv - 20 / 120) < 1e-9);
  // a wild reading outside the window doesn't count
  assert.equal(cvWindow([...rs, r(4 * 24 * 60, 400)], 3 * DAY, now)!.cv, c.cv);
});

test("CV: flat glucose is 0%; too little data is no answer", () => {
  assert.equal(cvWindow([r(0, 110), r(5, 110), r(10, 110)], DAY, now)!.cv, 0);
  assert.equal(cvWindow([r(0, 110)], DAY, now), null);
  assert.equal(cvWindow([], DAY, now), null);
});

test("TIR follows the range it's given (the profile's), over 9 days", () => {
  // one reading a day for 9 days: 60, 75, 90, …, 180
  const rs = Array.from({ length: 9 }, (_, i) => r(i * 24 * 60 + 1, 60 + 15 * i));
  const def = tirWindow(rs, 9 * DAY, 70, 160);
  assert.equal(def.n, 9);
  assert.equal(def.tir, 6 / 9); // 75..150
  const tight = tirWindow(rs, 9 * DAY, 80, 140);
  assert.equal(tight.tir, 4 / 9); // 90..135
  assert.equal(tight.below, 2 / 9);
  assert.equal(tight.above, 3 / 9);
  // the 3-day window sees only the newest three
  assert.equal(tirWindow(rs, 3 * DAY, 70, 160).n, 3);
});
