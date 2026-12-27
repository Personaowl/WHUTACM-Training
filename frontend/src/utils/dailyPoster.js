import { trainingSummary, weeklyRoster } from "./trainingSummary.js";

export const POSTER_PAGE_SIZE = 90;

// Project onto a small, explicit set of fields; never pass profiles or review notes to the renderer.
export function dailyPoster(report, { activeOnly, showNames }) {
  const members = weeklyRoster(report.members, activeOnly, !showNames);
  const dates = members[0]?.days.map(day => day.date) ?? [];
  const scope = activeOnly ? "现役队员" : "周训练名册";
  const stats = trainingSummary(members);
  const done = stats.onTime + stats.makeup;
  const total = done + stats.pending + stats.missing;
  const labels = members.map(m => [showNames && m.realName, m.displayName, m.username]
    .find(label => label && !label.includes("@")) || `成员 #${m.userId}`);
  const seen = new Set();
  const duplicates = new Set();
  for (const label of labels) {
    if (seen.has(label)) duplicates.add(label);
    seen.add(label);
  }
  const rows = stats.rows.map(({ member, onTime, makeup }, index) => ({
    name: labels[index], id: duplicates.has(labels[index]) ? member.userId : null,
    done: onTime.length + makeup.length,
    cells: member.days.map(d => d.status),
  }));
  return {
    dates, scope, rows, done, total,
    stop: report.today < report.weekEnd ? report.today : report.weekEnd,
    onTime: stats.onTime, makeup: stats.makeup, missing: stats.missing, pending: stats.pending,
  };
}
