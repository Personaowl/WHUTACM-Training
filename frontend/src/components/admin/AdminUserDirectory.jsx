import { useMemo, useState } from "react";
import { Check, Search } from "lucide-react";
import EmptyState from "../ui/EmptyState";
import Pagination from "../ui/Pagination";
import UserAvatar from "../ui/UserAvatar";

const PLATFORMS = [["codeforces", "Codeforces"], ["atcoder", "AtCoder"], ["nowcoder", "Nowcoder"], ["luogu", "洛谷"]];
const ROLES = [["USER", "普通用户"], ["ADMIN", "管理员"], ["SUPER_ADMIN", "超级管理员"]];
const MEMBER_TYPES = [["REGULAR", "普通成员"], ["ACTIVE_TEAM", "现役队员"]];
const PAGE_SIZE = 20;
const FIELD = "min-h-10 rounded-ui border border-border bg-white px-2 text-sm text-text-primary";
const HEADER = "whitespace-nowrap px-3 py-2 text-left font-semibold";
const CELL = "px-3 py-3 align-middle text-text-secondary";
const ACCOUNT = "md:sticky md:left-0 md:z-10";

function RowSelect({ label, value, options, onChange, disabled }) {
  return <select aria-label={label} className={FIELD + " w-full"} value={value} disabled={disabled}
    onChange={event => onChange(event.target.value)}>
    {options.map(([key, text]) => <option key={key} value={key}>{text}</option>)}
  </select>;
}

function BindingCell({ account }) {
  return <td className={CELL}>
    {account ? <>
      <span className="inline-flex items-center gap-1 whitespace-nowrap rounded-full bg-emerald-50 px-2 py-1 text-sm font-medium text-emerald-800">
        <Check size={13} aria-hidden="true" />已绑定
      </span>
      <span className="mt-1 block max-w-32 break-all text-sm">{account}</span>
    </> : <span className="whitespace-nowrap">未绑定</span>}
  </td>;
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
  const setFilter = (setter, event) => { setter(event.target.value); setPage(1); };

  return <section className="min-w-0 rounded-ui border border-border bg-white" aria-label="用户目录">
    <div className="flex flex-wrap items-end gap-3 border-b border-border p-4">
      <label className="grid min-w-0 flex-[1_1_16rem] gap-1 text-sm font-medium">搜索用户
        <span className="relative block">
          <Search size={16} aria-hidden="true" className="pointer-events-none absolute left-3 top-1/2 -translate-y-1/2 text-text-secondary" />
          <input className={FIELD + " w-full min-w-0 pl-9"} placeholder="姓名、班级、用户名或平台账号"
            value={search} onChange={event => setFilter(setSearch, event)} />
        </span>
      </label>
      <label className="grid gap-1 text-sm font-medium">成员身份
        <select className={FIELD} value={membership} onChange={event => setFilter(setMembership, event)}>
          <option value="">全部身份</option>
          {MEMBER_TYPES.map(([key, label]) => <option key={key} value={key}>{label}</option>)}
        </select>
      </label>
      <label className="grid gap-1 text-sm font-medium">平台绑定
        <select className={FIELD} value={binding} onChange={event => setFilter(setBinding, event)}>
          <option value="">全部绑定状态</option>
          <option value="all">四个平台均已绑定</option>
          {PLATFORMS.map(([key, label]) => <option key={key} value={key}>未绑定 {label}</option>)}
        </select>
      </label>
    </div>
    <div className="flex flex-wrap items-center justify-between gap-2 px-4 py-3 text-sm text-text-secondary">
      <p className="m-0" role="status">显示 {filtered.length} / {users.length} 位成员 · 现役 {users.filter(u => u.memberType === "ACTIVE_TEAM").length} 人</p>
      {visible.length > 0 && <span>表格可横向滚动，查看全部资料与操作 →</span>}
    </div>
    {visible.length === 0 ? <div className="p-4"><EmptyState title={users.length ? "未找到匹配用户" : "暂无用户"} /></div> :
      <div className="overflow-x-auto border-y border-border" role="region" tabIndex={0} aria-label="成员资料与平台绑定（可横向滚动）">
        <table className="w-full min-w-[76rem] border-separate border-spacing-0 text-sm">
          <colgroup span={1} /><colgroup span={3} /><colgroup span={4} /><colgroup span={3} />
          {isSuperAdmin && <colgroup span={1} />}
          <thead className="bg-bg-secondary text-text-primary">
            <tr className="bg-bg-secondary">
              <th scope="col" rowSpan={2} className={HEADER + " " + ACCOUNT + " min-w-36 bg-bg-secondary"}>用户 / 邮箱</th>
              <th scope="colgroup" colSpan={3} className={HEADER + " border-l border-b border-border"}>校内资料</th>
              <th scope="colgroup" colSpan={4} className={HEADER + " border-l border-b border-border"}>平台绑定</th>
              <th scope="colgroup" colSpan={3} className={HEADER + " border-l border-b border-border"}>站内身份</th>
              {isSuperAdmin && <th scope="col" rowSpan={2} className={HEADER + " border-l border-border"}>操作</th>}
            </tr>
            <tr className="text-text-secondary">
              {["姓名", "学院", "班级", ...PLATFORMS.map(([, label]) => label), "角色", "成员身份", "积分"]
                .map((label, index) => <th key={label} scope="col"
                  className={HEADER + ([0, 3, 7].includes(index) ? " border-l border-border" : "")}>{label}</th>)}
            </tr>
          </thead>
          <tbody className="[&>tr>td]:border-t [&>tr>td]:border-border [&>tr>th]:border-t [&>tr>th]:border-border">
            {visible.map(user => {
              const name = user.displayName || user.username;
              return <tr key={user.id} className="group even:bg-bg-secondary/50 hover:bg-bg-secondary">
                <th scope="row" className={ACCOUNT + " bg-white px-3 py-3 text-left font-normal group-even:bg-bg-secondary group-hover:bg-bg-secondary"}>
                  <div className="flex items-start gap-2">
                    <UserAvatar user={user} size={26} />
                    <div className="min-w-0 max-w-40 break-all">
                      <strong className="block font-semibold text-text-primary">{name}</strong>
                      {[user.username !== name ? user.username : null, user.email !== user.username ? user.email : null]
                        .filter(Boolean).map((label, index) => <span key={index} className="block text-text-secondary">{label}</span>)}
                    </div>
                  </div>
                </th>
                <td className={CELL + " min-w-20 border-l"}>{user.realName || "—"}</td>
                <td className={CELL + " min-w-24"}>{user.college || "—"}</td>
                <td className={CELL + " min-w-20"}>{user.className || "—"}</td>
                {PLATFORMS.map(([key]) => <BindingCell key={key} account={user.bindings?.[key]} />)}
                <td className={CELL + " min-w-28 border-l"}>
                  {isSuperAdmin ? <RowSelect label={name + "的角色"} value={user.role || "USER"} options={ROLES} disabled={editing}
                    onChange={role => onRoleChange(user.id, role)} />
                    : ROLES.find(([key]) => key === user.role)?.[1] ?? "普通用户"}
                </td>
                <td className={CELL + " min-w-28"}>
                  <RowSelect label={name + "的成员身份"} value={user.memberType || "REGULAR"} options={MEMBER_TYPES} disabled={editing}
                    onChange={type => onMemberTypeChange(user.id, type)} />
                </td>
                <td className={CELL + " whitespace-nowrap font-medium tabular-nums text-text-primary"}>{(user.totalPoints ?? 0).toLocaleString("zh-CN")}</td>
                {isSuperAdmin && <td className={CELL + " whitespace-nowrap border-l"}>
                  {user.id !== currentUserId && user.role !== "SUPER_ADMIN" ? <button type="button"
                    className="min-h-10 rounded-ui border border-red-200 bg-white px-2 text-sm font-medium text-error hover:bg-red-50 disabled:opacity-50"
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
