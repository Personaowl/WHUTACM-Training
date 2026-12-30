import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import test from "node:test";
import { runInNewContext } from "node:vm";
import { normalizeTheme, THEME_PRESETS, THEME_STORAGE_KEY } from "../src/utils/themePreference.js";

const init = await readFile(new URL("../public/theme-init.js", import.meta.url), "utf8");

function loadTheme(getItem) {
  const dataset = {};
  runInNewContext(init, { document: { documentElement: { dataset } }, localStorage: { getItem } });
  return dataset.theme;
}

test("every supported preset can be restored before the app renders", () => {
  assert.equal(new Set(THEME_PRESETS.map(({ id }) => id)).size, THEME_PRESETS.length);
  for (const { id } of THEME_PRESETS) {
    const restored = loadTheme(key => key === THEME_STORAGE_KEY ? id : null);
    assert.equal(restored, id === "light" ? undefined : id);
    assert.equal(normalizeTheme(restored), id);
  }
});

test("keeps the default light theme for absent, invalid, or blocked storage", () => {
  for (const value of [null, "light", "other"]) {
    assert.equal(loadTheme(() => value), undefined);
    assert.equal(normalizeTheme(value), "light");
  }
  assert.equal(loadTheme(() => { throw new Error("storage unavailable"); }), undefined);
});

test("the stylesheet supplies every preset and preserves night color-scheme for both dark palettes", async () => {
  const css = await readFile(new URL("../src/styles/theme.css", import.meta.url), "utf8");
  for (const { id } of THEME_PRESETS.filter(({ id }) => id !== "light")) {
    assert.ok(css.includes(`[data-theme="${id}"]`), `missing CSS for ${id}`);
  }
  assert.match(css, /:root:is\(\[data-theme="dark"\], \[data-theme="dusk"\]\) \{\s*color-scheme: dark;/);
});

test("theme changes animate only the picker icon, with reduced motion support", async () => {
  const [picker, css] = await Promise.all([
    readFile(new URL("../src/components/ui/ThemePicker.jsx", import.meta.url), "utf8"),
    readFile(new URL("../src/styles/topbar.css", import.meta.url), "utf8"),
  ]);
  assert.doesNotMatch(picker, /startViewTransition|flushSync/);
  assert.match(css, /\.theme-picker-icon \{ animation: theme-picker-confirm /);
  assert.match(css, /@media \(prefers-reduced-motion: reduce\) \{[^]*?\.theme-picker-icon \{ animation: none; \}/);
});

test("shared blue utilities follow the active theme instead of pinning a palette", async () => {
  const css = await readFile(new URL("../src/styles/theme.css", import.meta.url), "utf8");
  for (const [alias, token] of [["ink", "accent-strong"], ["soft", "accent-soft"], ["line", "accent"]]) {
    const definitions = css.split(`--blue-${alias}:`).slice(1);
    assert.equal(definitions.length, 1);
    assert.ok(definitions[0].split(";")[0].includes(`var(--${token})`));
  }
});
