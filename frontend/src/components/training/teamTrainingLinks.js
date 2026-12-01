export const PRIMARY = "inline-flex min-h-11 items-center justify-center gap-2 rounded-ui bg-action px-4 py-2 text-sm font-semibold text-white hover:opacity-90 disabled:opacity-50";
export const SECONDARY = "inline-flex min-h-11 items-center justify-center gap-2 rounded-ui border border-border bg-bg-primary px-3 py-2 text-sm font-semibold text-text-primary hover:bg-bg-secondary disabled:opacity-50";
export const TIME = new Intl.DateTimeFormat("zh-CN", { timeZone: "Asia/Shanghai", dateStyle: "medium", timeStyle: "short" });

export function codeforcesContestUrl(contestUrl) {
  try {
    const url = new URL(contestUrl);
    if (url.origin !== "https://codeforces.com" || url.username || url.password) return null;
    let path = url.pathname.replace(/\/$/, "");
    const legacyId = /^\/contests\/([1-9]\d*)$/.exec(path)?.[1];
    // Resolve our legacy plural URLs. Explicit /contest, /group and /gym links keep their namespace.
    if (legacyId) path = `/${legacyId.length >= 6 ? "gym" : "contest"}/${legacyId}`;
    if (!/^\/(?:contest|gym|group\/[A-Za-z0-9]+\/contest)\/[1-9]\d*$/.test(path)) return null;
    return url.origin + path;
  } catch {
    return null;
  }
}

export function codeforcesStandingsUrl(contestUrl) {
  const contest = codeforcesContestUrl(contestUrl);
  return contest && contest + "/standings";
}
