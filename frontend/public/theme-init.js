// Read the preference before first paint. External so it works with script-src 'self'.
try {
  if (localStorage.getItem("whut-acm:theme") === "dark") {
    document.documentElement.dataset.theme = "dark";
  }
} catch {
  // Light is the default when storage is unavailable.
}
