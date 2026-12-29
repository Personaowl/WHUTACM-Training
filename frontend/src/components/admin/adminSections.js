import {
  Activity, CalendarCheck2, CalendarClock, ChartNoAxesCombined, ClipboardCheck, Flag,
  ListChecks, ScrollText, Settings2, Trophy, Users,
} from "lucide-react";

export const training = {
  label: "训练看板", to: "/admin/training", icon: ChartNoAxesCombined, tone: "mint",
  sections: [
    { to: "/admin/training/records", label: "周统计与审核", icon: ClipboardCheck },
    { to: "/admin/training/daily", label: "每日趋势", icon: CalendarCheck2 },
    { to: "/admin/training/weekly", label: "ABC 管理", icon: Trophy },
  ],
};

export const operations = {
  label: "系统运维", to: "/admin/system", icon: Activity, superOnly: true,
  sections: [
    { to: "/admin/system", label: "系统监控", icon: Activity },
    { to: "/admin/tasks", label: "任务中心", icon: ListChecks },
    { to: "/admin/audit", label: "操作审计", icon: ScrollText },
  ],
};

export const content = {
  label: "内容管理", to: "/admin/daily", icon: Settings2, tone: "violet",
  sections: [
    { to: "/admin/daily", label: "每日一题", icon: CalendarCheck2 },
    { to: "/admin/daily?tab=reviews", label: "题单审核", icon: ClipboardCheck },
    { to: "/admin/daily?tab=contests", label: "比赛同步", icon: CalendarClock },
  ],
};

export const adminItems = [
  training,
  { to: "/admin/team-training", label: "训练赛管理", icon: Flag },
  content,
  { to: "/admin/users", label: "用户管理", icon: Users },
  operations,
];

export function currentSection(group, { pathname, search }) {
  const tab = new URLSearchParams(search).get("tab");
  const path = group === content && tab ? pathname + "?tab=" + tab : pathname;
  return group.sections.find(item => item.to === path) || group.sections[0];
}

export function adminTitle(location) {
  const group = adminItems.find(item => item.to === location.pathname ||
    item.sections?.some(section => section.to === location.pathname));
  if (!group) return null;
  return group.sections ? group.label + " / " + currentSection(group, location).label : group.label;
}
