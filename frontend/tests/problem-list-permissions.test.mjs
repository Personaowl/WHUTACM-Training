import test from "node:test";
import assert from "node:assert/strict";
import { canAddProblem, filterProblemLists, visibleProblemLists } from "../src/utils/problemListPermissions.js";

test("personal and shared pages select their own lists", () => {
  const lists = [{ owner: true, shared: false }, { owner: false, shared: true }, { owner: true, shared: true }];
  assert.equal(visibleProblemLists(lists).length, 2);
  assert.equal(visibleProblemLists(lists, true).length, 2);
});

test("only the author can write, and historic submissions stay archived", () => {
  assert.equal(canAddProblem({ owner: true, shared: true }), true);
  assert.equal(canAddProblem({ owner: true, archived: true }), false);
  assert.equal(canAddProblem({ owner: false, shared: true }), false);
});

test("search filters author and title without confusing favorites, official and archived lists", () => {
  const official = { shared: true, name: "DP", official: true, ownerDisplayName: "老师" };
  const member = { shared: true, name: "图论", ownerUsername: "Owl", favorite: true };
  const lists = [official, member, { shared: true, archived: true }];
  assert.deepEqual(filterProblemLists(lists, " owL ", "favorite"), [member]);
  assert.deepEqual(filterProblemLists(lists, "", "public"), [member]);
  assert.deepEqual(filterProblemLists(lists, "dp", "official"), [official]);
  assert.deepEqual(filterProblemLists(lists, "老师", "all"), [official]);
});

test("personal review filter separates submitted and returned lists from drafts and published lists", () => {
  const pending = { reviewStatus: "PENDING", problemCount: 2 };
  const rejected = { reviewStatus: "REJECTED", problemCount: 1 };
  const empty = { reviewStatus: "PENDING", problemCount: 0 };
  const approved = { shared: true, reviewStatus: "APPROVED" };
  const draft = { shared: false, reviewStatus: null };
  const lists = [pending, rejected, empty, approved, draft];
  assert.deepEqual(filterProblemLists(lists, "", "review"), [pending, rejected, empty]);
  assert.deepEqual(filterProblemLists(lists, "", "private"), [draft]);
  assert.deepEqual(filterProblemLists(lists, "", "published"), [approved]);
});
