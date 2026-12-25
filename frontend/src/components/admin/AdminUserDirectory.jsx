import { useEffect, useMemo, useState } from "react";
import { Link, useLocation } from "react-router-dom";
import { Check, ChevronDown, Pencil, Search } from "lucide-react";
import { getUserDirectoryAvatars } from "../../api/admin";
import EmptyState from "../ui/EmptyState";
import Pagination from "../ui/Pagination";
import UserAvatar from "../ui/UserAvatar";
import MemberName from "../ui/MemberName";
import "./AdminUserDirectory.css";

const PLATFORMS = [["codeforces", "Codeforces"], ["atcoder", "AtCoder"], ["nowcoder", "Nowcoder"], ["luogu", "洛谷"]];
const ROLES = [["USER", "普通用户"], ["ADMIN", "管理员"], ["SUPER_ADMIN", "超级管理员"]];
const MEMBER_TYPES = [["REGULAR", "普通成员"], ["ACTIVE_TEAM", "现役队员"]];
const MEMBERSHIP_FILTERS = [["", "全部身份"], ...MEMBER_TYPES];
const BINDING_FILTERS = [["", "全部绑定状态"], ["all", "四个平台均已绑定"],
  ...PLATFORMS.map(([key, label]) => [key, "未绑定 " + label])];
const PAGE_SIZE = 20;
const FIELD = "directory-field";

function CenteredSelect({ options, value, className = "", ...props }) {
  return <span className={"directory-select " + className}>
    <select className={FIELD} value={value} {...props}>
      {options.map(([key, text]) => <option key={key} value={key}>{text}</option>)}
    </select>
    <span className="directory-select-value" aria-hidden="true">
      {options.find(([key]) => key === value)?.[1] ?? options[0][1]}
    </span>
    <ChevronDown size={15} aria-hidden="true" />
  </span>;
}

function RowSelect({ label, options, onChange, ...props }) {
  return <CenteredSelect className="is-in-row" aria-label={label} options={options}
    onChange={event => onChange(event.target.value)} {...props} />;
}

function BindingCell({ account, nickname, groupStart }) {
  const name = nickname?.trim();
  return <td className={groupStart ? "directory-group-start" : undefined}>
    {account ? <div className="directory-binding">
      <span className="directory-bound">
        <Check size={14} aria-hidden="true" />已绑定
      </span>
      <span title={name ? `${name} · UID ${account}` : account} className="directory-binding-account">
        {name || account}
      </span>
    </div> : <span className="directory-unbound">未绑定</span>}
  </td>;
}

function useDirectoryAvatars(ids) {
  const [avatars, setAvatars] = useState({});
  useEffect(() => {
    if (!ids) return undefined;
    const controller = new AbortController();
    getUserDirectoryAvatars(ids, controller.signal).then(response => {
      if (!controller.signal.aborted && response?.code === 200 && response.data) {
        setAvatars(response.data);
      }
    }).catch(() => { /* Initials remain visible if avatars cannot load. */ });
    return () => controller.abort();
  }, [ids]);
  return avatars;
}

export default function AdminUserDirectory({ users, isSuperAdmin, currentUserId, editing, resettingUserId,
  onRoleChange, onMemberTypeChange, onResetPassword, onEditSchool }) {
  const previous = useLocation().state?.directory;
  const [search, setSearch] = useState(previous?.search ?? "");
  const [membership, setMembership] = useState(previous?.membership ?? "");
  const [binding, setBinding] = useState(previous?.binding ?? "");
  const [page, setPage] = useState(previous?.page ?? 1);
  const filtered = useMemo(() => {
    const keyword = search.trim().toLowerCase();
    return users.filter(user => {
      const accounts = user.bindings ?? {};
      if (membership && user.memberType !== membership) return false;
      if (binding === "all" && PLATFORMS.some(([key]) => !accounts[key])) return false;
      if (binding && binding !== "all" && accounts[binding]) return false;
      if (!keyword) return true;
      return [user.username, user.displayName, user.email, user.realName, user.college, user.className,
        ...Object.values(accounts), ...Object.values(user.bindingNames ?? {})]
        .some(value => value?.toLowerCase().includes(keyword));
    });
  }, [users, search, membership, binding]);
  const totalPages = Math.max(1, Math.ceil(filtered.length / PAGE_SIZE));
  const currentPage = Math.min(page, totalPages);
  const visible = filtered.slice((currentPage - 1) * PAGE_SIZE, currentPage * PAGE_SIZE);
  const avatars = useDirectoryAvatars(visible.filter(user => user.hasAvatar).map(user => user.id).join(","));
  const setFilter = (setter, event) => { setter(event.target.value); setPage(1); };

  return <section className="directory-card" aria-label="用户目录">
    <div className="directory-toolbar">
      <label className="directory-search-label">搜索用户
        <span className="directory-search">
          <Search size={17} aria-hidden="true" />
          <input className={FIELD} placeholder="姓名、班级、用户名、平台昵称或 UID"
            value={search} onChange={event => setFilter(setSearch, event)} />
        </span>
      </label>
      <label>成员身份
        <CenteredSelect options={MEMBERSHIP_FILTERS} value={membership} onChange={event => setFilter(setMembership, event)} />
      </label>
      <label>平台绑定
        <CenteredSelect options={BINDING_FILTERS} value={binding} onChange={event => setFilter(setBinding, event)} />
      </label>
    </div>
    <div className="directory-summary">
      <p role="status">显示 <strong>{filtered.length} / {users.length}</strong> 位成员<span className="directory-roster">现役 {users.filter(u => u.memberType === "ACTIVE_TEAM").length} 人</span></p>
      {visible.length > 0 && <span>表格可横向滚动 →</span>}
    </div>
    {visible.length === 0 ? <div className="p-4"><EmptyState title={users.length ? "未找到匹配用户" : "暂无用户"} /></div> :
      <div className="directory-scroll" role="region" tabIndex={0} aria-label="成员资料与平台绑定（可横向滚动）">
        <table className="directory-table">
          <colgroup span={1} /><colgroup span={3} /><colgroup span={4} /><colgroup span={3} />
          {isSuperAdmin && <colgroup span={1} />}
          <thead>
            <tr>
              <th scope="col" rowSpan={2} className="directory-account">用户 / 邮箱</th>
              <th scope="colgroup" colSpan={3} className="directory-group-start">校内资料</th>
              <th scope="colgroup" colSpan={4} className="directory-group-start">平台绑定</th>
              <th scope="colgroup" colSpan={3} className="directory-group-start">站内身份</th>
              {isSuperAdmin && <th scope="col" rowSpan={2} className="directory-group-start">操作</th>}
            </tr>
            <tr>
              {["姓名", "学院", "班级", ...PLATFORMS.map(([, label]) => label), "角色", "成员身份", "积分"]
                .map((label, index) => <th key={label} scope="col"
                  className={[0, 3, 7].includes(index) ? "directory-group-start" : undefined}>{label}</th>)}
            </tr>
          </thead>
          <tbody>
            {visible.map(user => {
              const name = user.displayName || user.username;
              return <tr key={user.id}>
                <th scope="row" className="directory-account">
                  <Link className="directory-account-inner" to={`/members/${user.id}`}
                    state={{ directory: { search, membership, binding, page: currentPage } }}
                    aria-label={`查看 ${name} 的个人主页`}>
                    <UserAvatar user={{ ...user, avatarUrl: user.hasAvatar ? avatars[user.id] : null }} size={34} decorative />
                    <div>
                      <strong><MemberName user={user} /></strong>
                      {[user.username !== name ? user.username : null, user.email !== user.username ? user.email : null]
                        .filter(Boolean).map((label, index) => <small key={index}>{label}</small>)}
                    </div>
                  </Link>
                </th>
                <td className="directory-group-start">
                  <button type="button" className="directory-school-edit" disabled={editing}
                    aria-label={`编辑 ${name} 的校内资料`} title="编辑姓名、学院和班级" aria-haspopup="dialog"
                    onClick={event => onEditSchool(user, event.currentTarget)}>
                    <span>{user.realName || "填写"}</span><Pencil size={14} aria-hidden="true" />
                  </button>
                </td>
                <td className="directory-school-field">{user.college || "—"}</td>
                <td className="directory-school-field">{user.className || "—"}</td>
                {PLATFORMS.map(([key], index) => <BindingCell key={key} account={user.bindings?.[key]}
                  nickname={user.bindingNames?.[key]} groupStart={index === 0} />)}
                <td className="directory-group-start">
                  {isSuperAdmin ? <RowSelect label={name + "的角色"} value={user.role || "USER"} options={ROLES} disabled={editing}
                    onChange={role => onRoleChange(user.id, role)} />
                    : ROLES.find(([key]) => key === user.role)?.[1] ?? "普通用户"}
                </td>
                <td>
                  <RowSelect label={name + "的成员身份"} value={user.memberType || "REGULAR"} options={MEMBER_TYPES} disabled={editing}
                    onChange={type => onMemberTypeChange(user.id, type)} />
                </td>
                <td className="directory-points">{(user.totalPoints ?? 0).toLocaleString("zh-CN")}</td>
                {isSuperAdmin && <td className="directory-group-start">
                  {user.id !== currentUserId && user.role !== "SUPER_ADMIN" ? <button type="button"
                    className="directory-reset"
                    onClick={() => onResetPassword(user)} disabled={resettingUserId != null}>
                    {resettingUserId === user.id ? "重置中…" : "重置密码"}
                  </button> : "—"}
                </td>}
              </tr>;
            })}
          </tbody>
        </table>
      </div>}
    {totalPages > 1 && <div className="pb-4"><Pagination page={currentPage} totalPages={totalPages} onPageChange={setPage} /></div>}
  </section>;
}
