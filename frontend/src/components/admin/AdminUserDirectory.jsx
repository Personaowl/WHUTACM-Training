import { useEffect, useMemo, useState } from "react";
import { Check, ChevronDown, Search } from "lucide-react";
import { getUserDirectoryAvatars } from "../../api/admin";
import EmptyState from "../ui/EmptyState";
import Pagination from "../ui/Pagination";
import UserAvatar from "../ui/UserAvatar";
import MemberName from "../ui/MemberName";
import "./AdminUserDirectory.css";

const PLATFORMS = [["codeforces", "Codeforces"], ["atcoder", "AtCoder"], ["nowcoder", "Nowcoder"], ["luogu", "洛谷"]];
const ROLES = [["USER", "普通用户"], ["ADMIN", "管理员"], ["SUPER_ADMIN", "超级管理员"]];
const MEMBER_TYPES = [["REGULAR", "普通成员"], ["ACTIVE_TEAM", "现役队员"]];
const PAGE_SIZE = 20;
const FIELD = "directory-field";

function CenteredSelect({ children, className = "", ...props }) {
  return <span className={"directory-select " + className}>
    <select className={FIELD} {...props}>{children}</select>
    <ChevronDown size={15} aria-hidden="true" />
  </span>;
}

function RowSelect({ label, options, onChange, ...props }) {
  return <CenteredSelect className="is-in-row" aria-label={label} onChange={event => onChange(event.target.value)} {...props}>
    {options.map(([key, text]) => <option key={key} value={key}>{text}</option>)}
  </CenteredSelect>;
}

function BindingCell({ account, groupStart }) {
  return <td className={groupStart ? "directory-group-start" : undefined}>
    {account ? <div className="directory-binding">
      <span className="directory-bound">
        <Check size={14} aria-hidden="true" />已绑定
      </span>
      <span title={account} className="directory-binding-account">{account}</span>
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
  onRoleChange, onMemberTypeChange, onResetPassword }) {
  const [search, setSearch] = useState("");
  const [membership, setMembership] = useState("");
  const [binding, setBinding] = useState("");
  const [page, setPage] = useState(1);
  const filtered = useMemo(() => {
    const keyword = search.trim().toLowerCase();
    return users.filter(user => {
      const accounts = user.bindings ?? {};
      if (membership && user.memberType !== membership) return false;
      if (binding === "all" && PLATFORMS.some(([key]) => !accounts[key])) return false;
      if (binding && binding !== "all" && accounts[binding]) return false;
      if (!keyword) return true;
      return [user.username, user.displayName, user.email, user.realName, user.college, user.className,
        ...Object.values(accounts)].some(value => value?.toLowerCase().includes(keyword));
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
          <input className={FIELD} placeholder="姓名、班级、用户名或平台账号"
            value={search} onChange={event => setFilter(setSearch, event)} />
        </span>
      </label>
      <label>成员身份
        <CenteredSelect value={membership} onChange={event => setFilter(setMembership, event)}>
          <option value="">全部身份</option>
          {MEMBER_TYPES.map(([key, label]) => <option key={key} value={key}>{label}</option>)}
        </CenteredSelect>
      </label>
      <label>平台绑定
        <CenteredSelect value={binding} onChange={event => setFilter(setBinding, event)}>
          <option value="">全部绑定状态</option>
          <option value="all">四个平台均已绑定</option>
          {PLATFORMS.map(([key, label]) => <option key={key} value={key}>未绑定 {label}</option>)}
        </CenteredSelect>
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
                  <div className="directory-account-inner">
                    <UserAvatar user={{ ...user, avatarUrl: user.hasAvatar ? avatars[user.id] : null }} size={34} decorative />
                    <div>
                      <strong><MemberName user={user} /></strong>
                      {[user.username !== name ? user.username : null, user.email !== user.username ? user.email : null]
                        .filter(Boolean).map((label, index) => <small key={index}>{label}</small>)}
                    </div>
                  </div>
                </th>
                <td className="directory-group-start">{user.realName || "—"}</td>
                <td>{user.college || "—"}</td>
                <td>{user.className || "—"}</td>
                {PLATFORMS.map(([key], index) => <BindingCell key={key} account={user.bindings?.[key]} groupStart={index === 0} />)}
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
