// One request at a time. A hidden tab keeps its retry budget until it is visible again.
export function pollSnapshot(load, onData, onError) {
  const controller = new AbortController();
  const { signal } = controller;
  let retries = 0, timer, waiting = true;

  function resume() {
    if (!document.hidden && waiting && !signal.aborted) update();
  }

  async function update() {
    if (signal.aborted || !waiting) return;
    window.clearTimeout(timer);
    if (document.hidden) return;
    waiting = false;
    try {
      const data = await load(signal);
      if (signal.aborted || !onData(data) || retries >= 12) return;
      waiting = true;
      timer = window.setTimeout(update, Math.min(2500 * 2 ** retries++, 10000));
    } catch (error) {
      if (!signal.aborted) onError(error);
    }
  }

  document.addEventListener("visibilitychange", resume);
  resume();
  return () => {
    controller.abort();
    window.clearTimeout(timer);
    document.removeEventListener("visibilitychange", resume);
  };
}
