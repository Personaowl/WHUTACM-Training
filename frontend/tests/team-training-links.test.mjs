import assert from "node:assert/strict";
import test from "node:test";
import { codeforcesContestUrl, codeforcesStandingsUrl } from "../src/components/training/teamTrainingLinks.js";

test("links to the original CF standings for each supported contest path", () => {
  for (const [source, target] of [
    ["/contests/1234", "/contest/1234/standings"],
    ["/contests/735509", "/gym/735509/standings"],
    ["/contest/123456", "/contest/123456/standings"],
    ["/gym/123456/", "/gym/123456/standings"],
    ["/group/TestGroup/contest/123456", "/group/TestGroup/contest/123456/standings"],
  ]) {
    assert.equal(codeforcesStandingsUrl("https://codeforces.com" + source), "https://codeforces.com" + target);
    assert.equal(codeforcesContestUrl("https://codeforces.com" + source), "https://codeforces.com" + target.replace(/\/standings$/, ""));
  }
});

test("does not turn invitations or non-Codeforces URLs into standings links", () => {
  for (const input of [
    "https://codeforces.com/contestInvitation/fixture-only",
    "https://codeforces.com.example.com/contest/123456",
    "https://fixture@codeforces.com/contest/123456",
    "http://codeforces.com/contest/123456",
  ]) assert.equal(codeforcesStandingsUrl(input), null);
});
