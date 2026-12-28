export function formatContestTime(seconds) {
  const minutes = Math.floor(seconds / 60);
  return `${String(Math.floor(minutes / 60)).padStart(2, "0")}:${String(minutes % 60).padStart(2, "0")}`;
}

export function archiveCellView(points, maxPoints, result, icpc) {
  const attempts = result?.rejectedAttempts;
  const seconds = result?.bestSubmissionTimeSeconds;
  if (!(points > 0)) {
    return attempts > 0
      ? { mark: "−" + attempts, tone: "miss", label: `未得分，错误提交 ${attempts} 次` }
      : { mark: "—", tone: "empty", label: "无得分记录" };
  }
  const time = Number.isInteger(seconds) && seconds >= 0 ? formatContestTime(seconds) : null;
  const mark = icpc ? (attempts > 0 ? "+" + attempts : "+") : points;
  const ratio = maxPoints > 0 && !icpc ? points / maxPoints : 1;
  const tone = ratio >= 0.9 ? "high" : ratio >= 0.75 ? "medium" : "low";
  const label = [icpc ? "通过" : `得分 ${points}`, time && `用时 ${time}`,
    attempts != null && `错误提交 ${attempts} 次`].filter(Boolean).join("，");
  return { mark, time, tone, label };
}

export function icpcCellView(points, result, upsolvers = []) {
  if (points === 1) {
    const time = formatContestTime(result.bestSubmissionTimeSeconds);
    return {
      state: "solved",
      mark: result.rejectedAttempts ? "+" + result.rejectedAttempts : "+",
      time,
      label: `已通过，用时 ${time}，错误提交 ${result.rejectedAttempts} 次`,
    };
  }
  if (upsolvers.length > 0) {
    return {
      state: "upsolved",
      mark: "✓",
      label: `赛后补题通过：${upsolvers.join("、")}；赛时错误提交 ${result.rejectedAttempts} 次`,
    };
  }
  if (result.rejectedAttempts) {
    return { state: "attempted", mark: "−" + result.rejectedAttempts, label: `未通过，错误提交 ${result.rejectedAttempts} 次` };
  }
  return { state: "unattempted", mark: "—", label: "未尝试" };
}
