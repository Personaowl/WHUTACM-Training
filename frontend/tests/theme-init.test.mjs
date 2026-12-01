import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import test from "node:test";
import { runInNewContext } from "node:vm";

const init = await readFile(new URL("../public/theme-init.js", import.meta.url), "utf8");

function loadTheme(getItem) {
  const dataset = {};
  runInNewContext(init, { document: { documentElement: { dataset } }, localStorage: { getItem } });
  return dataset.theme;
}

test("applies a saved night preference before the app renders", () => {
  assert.equal(loadTheme(key => key === "whut-acm:theme" ? "dark" : null), "dark");
});

test("keeps the default light theme for absent, invalid, or blocked storage", () => {
  for (const value of [null, "light", "other"]) {
    assert.equal(loadTheme(() => value), undefined);
  }
  assert.equal(loadTheme(() => { throw new Error("storage unavailable"); }), undefined);
});
