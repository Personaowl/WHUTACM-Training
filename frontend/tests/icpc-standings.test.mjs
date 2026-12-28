import assert from "node:assert/strict";
import test from "node:test";
import { archiveCellView, formatContestTime, icpcCellView } from "../src/components/training/icpcStandings.js";

test("CF archive cells show points, elapsed time and rejected attempts without inventing missing times", () => {
  const cf = archiveCellView(490, 500, { bestSubmissionTimeSeconds: 356, rejectedAttempts: 0 }, false);
  assert.equal(cf.mark, 490);
  assert.equal(cf.time, "00:05");
  assert.equal(archiveCellView(0, 500, { rejectedAttempts: 2 }, false).mark, "−2");
  assert.equal(archiveCellView(0, null, null, false).mark, "—");
  assert.equal(archiveCellView(490, null, null, false).time, null);
  const icpc = archiveCellView(1, null, { bestSubmissionTimeSeconds: 0, rejectedAttempts: 2 }, true);
  assert.equal(icpc.mark, "+2");
  assert.equal(icpc.time, "00:00");
});

test("ICPC accepted times use elapsed hours and whole minutes", () => {
  assert.equal(formatContestTime(0), "00:00");
  assert.equal(formatContestTime(3899), "01:04");
  assert.equal(formatContestTime(18000), "05:00");
});

test("ICPC cells distinguish solved, failed attempts, and unattempted problems", () => {
  assert.equal(icpcCellView(1, { rejectedAttempts: 0, bestSubmissionTimeSeconds: 0 }).mark, "+");
  assert.equal(icpcCellView(1, { rejectedAttempts: 2, bestSubmissionTimeSeconds: 3600 }).mark, "+2");
  assert.equal(icpcCellView(0, { rejectedAttempts: 3 }).mark, "−3");
  assert.equal(icpcCellView(0, { rejectedAttempts: 0 }).mark, "—");
});

test("upsolve is a separate mark and cannot replace an in-contest solve", () => {
  assert.equal(icpcCellView(1, { rejectedAttempts: 0, bestSubmissionTimeSeconds: 60 }, ["Owl"]).state, "solved");
  const cell = icpcCellView(0, { rejectedAttempts: 2 }, ["Owl"]);
  assert.equal(cell.state, "upsolved");
  assert.equal(cell.mark, "✓");
  assert.match(cell.label, /Owl.*赛时错误提交 2 次/);
});
