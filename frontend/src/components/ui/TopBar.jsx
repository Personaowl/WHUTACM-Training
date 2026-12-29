import * as Dropdown from "@radix-ui/react-dropdown-menu";
import { ChevronDown, Link2, LogOut, Menu, UserRound } from "lucide-react";
import { useLocation, useNavigate } from "react-router-dom";
import { useAuth } from "../../context/AuthContext";
import UserAvatar from "./UserAvatar";
import MemberName from "./MemberName";
import ThemePicker from "./ThemePicker";

const PAGE_NAMES = {
  "/": "首页",
  "/daily": "每日一题",
  "/weekly-training": "我的周训练",
  "/contests": "近期比赛",
  "/team-training": "校内训练赛",
  "/admin/team-training": "训练赛管理",
  "/leaderboard": "排行榜",
  "/practice": "自主练习",
  "/upsolve": "补题计划",
  "/problem-lists": "我的题单",
  "/shared-problem-lists": "共享题单",
  "/profile": "个人中心",
  "/account-binding": "账号绑定",
  "/admin/training": "训练看板",
  "/admin/training/daily": "训练看板 / 每日一题",
  "/admin/training/weekly": "训练看板 / 每周一赛",
  "/admin/training/records": "训练看板 / 周训练记录",
  "/admin/daily": "题目与题单管理",
  "/admin/users": "用户管理",
  "/admin/system": "系统监控",
  "/admin/audit": "操作审计",
  "/admin/tasks": "任务中心",
};

export default function TopBar({ onMenuToggle, menuOpen }) {
  const { user, isAuthenticated, logout } = useAuth();
  const activeTeam = user?.memberType === "ACTIVE_TEAM";
  const navigate = useNavigate();
  const location = useLocation();
  const pageName = location.pathname.startsWith("/members/")
    ? "成员主页"
    : PAGE_NAMES[location.pathname] || "WHUT-ACM";

  return (
    <header className="app-topbar">
      <div className="topbar-title">
        <button className="topbar-menu" onClick={onMenuToggle} aria-label="打开导航" aria-controls="app-sidebar" aria-expanded={menuOpen}>
          <Menu size={20} aria-hidden="true" />
        </button>
        <span className="topbar-route">/ {pageName}</span>
        <span className="topbar-context">训练工作台</span>
      </div>

      <div className="topbar-actions">
        <span className="topbar-date">
          {new Intl.DateTimeFormat("zh-CN", {
            month: "2-digit",
            day: "2-digit",
            weekday: "short",
          }).format(new Date())}
        </span>
        <ThemePicker />
        {isAuthenticated && user ? (
          <Dropdown.Root>
            <Dropdown.Trigger asChild>
              <button type="button" className="user-menu-trigger" aria-label={`账号菜单：${user.displayName || user.username || ""}${activeTeam ? "，现役队员" : ""}`}>
                <UserAvatar user={user} size={30} />
                <span className={activeTeam ? "user-menu-copy is-active-team" : "user-menu-copy"}>
                  <strong><MemberName user={user} compact showTeamLabel /></strong>
                  <small>@{user.username}</small>
                </span>
                <ChevronDown size={14} aria-hidden="true" />
              </button>
            </Dropdown.Trigger>
            <Dropdown.Portal>
              <Dropdown.Content
                className="dropdown-content"
                sideOffset={8}
                align="end"
              >
                <Dropdown.Item className="dropdown-item" onClick={() => navigate("/profile")}>
                  <UserRound size={16} />个人资料
                </Dropdown.Item>
                <Dropdown.Item className="dropdown-item" onClick={() => navigate("/account-binding")}>
                  <Link2 size={16} />账号绑定
                </Dropdown.Item>
                <Dropdown.Separator className="dropdown-separator" />
                <Dropdown.Item className="dropdown-item" onClick={() => logout()}>
                  <LogOut size={16} />退出登录
                </Dropdown.Item>
              </Dropdown.Content>
            </Dropdown.Portal>
          </Dropdown.Root>
        ) : (
          <div className="topbar-auth-actions">
            <button onClick={() => navigate("/login")} className="button-ghost">登录</button>
            <button onClick={() => navigate("/register")} className="button-primary">注册</button>
          </div>
        )}
      </div>
    </header>
  );
}
