import { test } from "node:test";
import assert from "node:assert/strict";
import { pollSnapshot } from "../src/utils/pollSnapshot.js";

function browser(t) {
  const page = new EventTarget();
  const timers = new Map();
  globalThis.document = page;
  globalThis.window = {
    setTimeout(fn, delay) { timers.set(fn, delay); return fn; },
    clearTimeout(fn) { timers.delete(fn); },
  };
  t.after(() => { delete globalThis.window; delete globalThis.document; });
  return {
    timers,
    visible(show) { page.hidden = !show; page.dispatchEvent(new Event("visibilitychange")); },
    tick() { return [...timers.keys()][0](); },
  };
}

test("snapshot waits for visibility, does not overlap and ignores a late result after cancellation", async t => {
  const page = browser(t);
  let resolve, signal, received = 0, calls = 0;
  page.visible(false);
  const stop = pollSnapshot(s => {
    calls++;
    signal = s;
    return new Promise(done => { resolve = done; });
  }, () => ++received, assert.fail);
  assert.equal(calls, 0);
  page.visible(true);
  page.visible(false);
  page.visible(true);
  assert.equal(calls, 1);
  resolve();
  await Promise.resolve();
  assert.deepEqual([...page.timers.values()], [2500]);
  page.visible(false);
  await page.tick();
  assert.equal(calls, 1);
  page.visible(true);
  assert.equal(calls, 2);
  stop();
  resolve();
  await Promise.resolve();
  page.visible(true);
  assert.equal(signal.aborted, true);
  assert.equal(received, 1);
  assert.equal(page.timers.size, 0);
});

test("pending snapshots stop after 12 retries and cap the delay", async t => {
  const page = browser(t);
  let count = 0;
  const stop = pollSnapshot(async () => ++count, () => true, assert.fail);
  await Promise.resolve();
  for (let i = 0; i < 12; i++) {
    assert.deepEqual([...page.timers.values()], [Math.min(2500 * 2 ** i, 10000)]);
    await page.tick();
  }
  assert.equal(count, 13);
  assert.equal(page.timers.size, 0);
  stop();
});
