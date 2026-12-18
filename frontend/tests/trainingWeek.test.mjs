import assert from "node:assert/strict";
import { test } from "node:test";
import { mondayOf, shiftWeek } from "../src/utils/trainingWeek.js";
import { trainingSummary } from "../src/utils/trainingSummary.js";

test("weekly breakdown separates missed, upcoming, makeup, exempt and pending review", () => {
  const stats = trainingSummary([{
    days: ["COMPLETED", "MAKEUP", "INCOMPLETE", "IN_PROGRESS", "UPCOMING"].map((status, i) => ({
      status, date: "2026-12-0" + (i + 1), score: i === 0 ? 1200 : 0,
      makeupCount: i === 0 ? 2 : i === 1 ? 3 : 0,
    })),
    contestStatus: "EXEMPT", effectiveStatus: "IN_PROGRESS", explanation: { reviewStatus: "PENDING" },
  }]);
  assert.deepEqual([stats.onTime, stats.makeup, stats.missing, stats.pending], [1, 1, 1, 1]);
  assert.deepEqual(stats.rows[0].missing, ["12-03"]);
  assert.equal(stats.rows[0].points, 1200);
  assert.equal(stats.rows[0].makeupCount, 5);
  assert.deepEqual([stats.abc, stats.exemptABC, stats.complete, stats.review], [0, 1, 0, 1]);
  assert.equal(trainingSummary([]).missing, 0);
});

test("weeks run Monday to Sunday including the Sunday year boundary", () => {
  assert.equal(mondayOf("2027-01-03"), "2026-12-28");
  assert.equal(mondayOf("2027-01-04"), "2027-01-04");
  assert.equal(mondayOf("2026-10-15"), "2026-10-12");
});

test("week navigation crosses years and leap-day months without local timezone shifts", () => {
  assert.equal(shiftWeek("2026-12-28", 1), "2027-01-04");
  assert.equal(shiftWeek("2024-03-04", -1), "2024-02-26");
  assert.equal(shiftWeek("2026-10-15", -1), "2026-10-05");
});

test("invalid or temporarily empty date inputs do not create a training week", () => {
  for (const input of [
    "",
    null,
    undefined,
    "2026-02-30",
    "2026-13-01",
    "bad-date",
  ]) {
    assert.equal(mondayOf(input), "");
    assert.equal(shiftWeek(input, 1), "");
  }
});
