import { trainingSummary, weeklyRoster } from "./trainingSummary.js";

export const POSTER_PAGE_SIZE = 30;

function posterLabel(member, showNames) {
  const name = member.realName?.trim().toLowerCase();
  const candidates = [showNames && member.realName, member.displayName, member.username];
  return candidates.find(label => label && !label.includes("@") &&
    (showNames || !name || !label.toLowerCase().includes(name))) || `成员 #${member.userId}`;
}

// Project onto a small, explicit set of fields; never pass profiles or review notes to the renderer.
function summary(data) {
  const count = value => Number.isSafeInteger(value) && value >= 0 ? value : null;
  return {
    solved: count(data?.solved), contests: count(data?.contests),
    activeDays: count(data?.activeDays),
    partial: data?.partial === true, missingBoards: data?.missingBoards === true,
  };
}

export function dailyPoster(report, { activeOnly, showNames, stats: reviews = {} }) {
  const members = weeklyRoster(report.members, activeOnly);
  const dates = members[0]?.days.map(day => day.date) ?? [];
  const scope = activeOnly ? "现役队员" : "周训练名册";
  const stats = trainingSummary(members);
  const done = stats.onTime + stats.makeup;
  const total = done + stats.pending + stats.missing;
  const labels = members.map(member => posterLabel(member, showNames));
  const seen = new Set();
  const duplicates = new Set();
  for (const label of labels) {
    if (seen.has(label)) duplicates.add(label);
    seen.add(label);
  }
  const rows = stats.rows.map(({ member, onTime, makeup }, index) => ({
    name: labels[index], id: duplicates.has(labels[index]) ? member.userId : null,
    done: onTime.length + makeup.length,
    summary: summary(reviews[member.userId]),
    cells: member.days.map(d => d.status),
  }));
  return {
    dates, scope, rows, done, total,
    stop: report.today < report.weekEnd ? report.today : report.weekEnd,
    onTime: stats.onTime, makeup: stats.makeup, missing: stats.missing, pending: stats.pending,
  };
}
