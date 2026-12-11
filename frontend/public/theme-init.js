// Read the preference before first paint. External so it works with script-src 'self'.
try {
  const saved = localStorage.getItem("whut-acm:theme");
  // Keep this pre-paint allowlist in sync with THEME_PRESETS (covered by tests).
  if (["dark", "forest", "blush", "sand", "dusk"].includes(saved)) {
    document.documentElement.dataset.theme = saved;
  }
} catch {
  // Light is the default when storage is unavailable.
}
