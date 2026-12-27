// Remove identifying fields before passing the roster to tables, dialogs or the poster.
export function weeklyRoster(members, activeOnly, hideRealNames) {
  const roster = activeOnly ? members.filter(member => member.memberType === "ACTIVE_TEAM") : members;
  if (!hideRealNames) return roster;
  return roster.map(member => {
    const name = member.realName?.trim().toLowerCase();
    const safe = label => label && !label.includes("@") && !(name && label.toLowerCase().includes(name));
    const username = safe(member.username) ? member.username : null;
    return {
      ...member, realName: null, college: null, className: null, username,
      displayName: safe(member.displayName) ? member.displayName : username || `成员 #${member.userId}`,
    };
  });
}

// A person-day is counted once. Today's unfinished work is pending, not an absence.
export function trainingSummary(members) {
  const rows = members.map(member => {
    const dates = status => member.days.filter(day => day.status === status).map(day => day.date.slice(5));
    return {
      member,
      onTime: dates("COMPLETED"),
      makeup: dates("MAKEUP"),
      makeupCount: member.days.reduce((sum, day) => sum + (day.makeupCount ?? 0), 0),
      missing: dates("INCOMPLETE"),
      todayPending: dates("IN_PROGRESS").length > 0,
      points: member.days.reduce((sum, day) => sum + day.score, 0),
    };
  });
  const count = (field, value) => members.filter(member => member[field] === value).length;
  const days = field => rows.reduce((sum, row) => sum + row[field].length, 0);
  return {
    rows,
    onTime: days("onTime"),
    makeup: days("makeup"),
    missing: days("missing"),
    pending: rows.filter(row => row.todayPending).length,
    abc: count("contestStatus", "COMPLETED"),
    exemptABC: count("contestStatus", "EXEMPT"),
    optionalABC: count("contestStatus", "NOT_REQUIRED"),
    complete: count("effectiveStatus", "COMPLETED"),
    exempt: count("effectiveStatus", "EXEMPT"),
    incomplete: count("effectiveStatus", "INCOMPLETE"),
    review: members.filter(member => member.explanation.reviewStatus === "PENDING").length,
  };
}
