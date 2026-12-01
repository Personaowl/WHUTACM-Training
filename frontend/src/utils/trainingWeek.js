export function mondayOf(date) {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(date || "")) return "";
  const parsed = new Date(`${date}T00:00:00Z`);
  if (
    Number.isNaN(parsed.getTime()) ||
    parsed.toISOString().slice(0, 10) !== date
  )
    return "";
  parsed.setUTCDate(parsed.getUTCDate() - ((parsed.getUTCDay() + 6) % 7));
  return parsed.toISOString().slice(0, 10);
}

export function shiftWeek(monday, amount) {
  const normalized = mondayOf(monday);
  if (!normalized) return "";
  const date = new Date(`${normalized}T00:00:00Z`);
  date.setUTCDate(date.getUTCDate() + amount * 7);
  return date.toISOString().slice(0, 10);
}

export const TRAINING_STATUS = {
  AUTO: { label: "自动判定", color: "bg-bg-secondary text-text-secondary" },
  COMPLETED: { label: "已达标", color: "bg-tone-mint text-success" },
  EXEMPT: { label: "已豁免", color: "bg-tone-blue text-ink-blue" },
  INCOMPLETE: { label: "未达标", color: "bg-tone-danger text-error" },
  IN_PROGRESS: { label: "进行中", color: "bg-tone-blue text-ink-blue" },
  PENDING: { label: "待确认", color: "bg-tone-amber text-warning" },
  DATA_ERROR: { label: "数据异常", color: "bg-tone-amber text-warning" },
  NOT_REQUIRED: {
    label: "无需参加",
    color: "bg-bg-secondary text-text-secondary",
  },
  UNBOUND: { label: "未绑定账号", color: "bg-tone-danger text-error" },
  PARTICIPATED: {
    label: "已参赛·未达标",
    color: "bg-tone-amber text-warning",
  },
  ABSENT: { label: "缺席", color: "bg-tone-danger text-error" },
  UPCOMING: { label: "待开始", color: "bg-bg-secondary text-text-secondary" },
};

export const REVIEW_LABELS = {
  NONE: "未提交说明",
  PENDING: "待审核",
  APPROVED: "已同意",
  REJECTED: "未同意",
};

export function readableTime(value) {
  if (!value) return "";
  return value.replace("T", " ").slice(0, 16);
}
