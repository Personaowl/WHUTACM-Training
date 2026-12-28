import test from "node:test";
import assert from "node:assert/strict";
import { plotSeries, summarizeProbes } from "../src/pages/admin/historySeries.js";

test("an unobserved interval is neither an outage nor a success", () => {
  assert.deepEqual(summarizeProbes({
    probes: [null, 2, 2, 4, 0, 1], passed: [null, 0, 2, 3, 0, null],
  }), {
    states: ["missing", "failed", "ok", "failed", "missing", "missing"],
    total: 8, failed: 3,
  });
});

test("gaps split lines, while zero and isolated samples remain visible", () => {
  const chart = plotSeries([null, 0, 50, null, 20], true);
  assert.equal(chart.max, 100);
  assert.equal(chart.peak, 50);
  assert.deepEqual(chart.segments, [[[300, 150], [500, 75]], [[900, 120]]]);
  assert.equal(plotSeries([null, null], false), null);
  assert.equal(plotSeries([0], false).max, 1);
});
