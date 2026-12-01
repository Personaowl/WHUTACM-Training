export const PRIMARY = "inline-flex min-h-11 items-center justify-center gap-2 rounded-ui bg-text-primary px-4 py-2 text-sm font-semibold text-white hover:opacity-90 disabled:opacity-50";
export const SECONDARY = "inline-flex min-h-11 items-center justify-center gap-2 rounded-ui border border-border bg-white px-3 py-2 text-sm font-semibold text-text-primary hover:bg-bg-secondary disabled:opacity-50";
export const TIME = new Intl.DateTimeFormat("zh-CN", { timeZone: "Asia/Shanghai", dateStyle: "medium", timeStyle: "short" });

export function codeforcesStandingsUrl(contestUrl) {
  try {
    const url = new URL(contestUrl);
    if (url.origin !== "https://codeforces.com" || url.username || url.password) return null;
    const path = url.pathname.replace(/\/$/, "").replace(/^\/contests\//, "/contest/");
    if (!/^\/(?:contest|gym|group\/[a-z0-9]+\/contest)\/[1-9]\d*$/i.test(path)) return null;
    return url.origin + path + "/standings";
  } catch {
    return null;
  }
}
