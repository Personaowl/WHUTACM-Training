import assert from "node:assert/strict";
import test from "node:test";
import { formatContestTime, icpcCellView } from "../src/components/training/icpcStandings.js";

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
