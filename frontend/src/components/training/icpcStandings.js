export function formatContestTime(seconds) {
  const minutes = Math.floor(seconds / 60);
  return `${String(Math.floor(minutes / 60)).padStart(2, "0")}:${String(minutes % 60).padStart(2, "0")}`;
}

export function icpcCellView(points, result) {
  if (points === 1) {
    const time = formatContestTime(result.bestSubmissionTimeSeconds);
    return {
      state: "solved",
      mark: result.rejectedAttempts ? "+" + result.rejectedAttempts : "+",
      time,
      label: `已通过，用时 ${time}，错误提交 ${result.rejectedAttempts} 次`,
    };
  }
  if (result.rejectedAttempts) {
    return { state: "attempted", mark: "−" + result.rejectedAttempts, label: `未通过，错误提交 ${result.rejectedAttempts} 次` };
  }
  return { state: "unattempted", mark: "—", label: "未尝试" };
}
