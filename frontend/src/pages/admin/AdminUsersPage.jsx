import { useEffect, useState } from "react";
import { adminCreateUser, changeUserMemberType, changeUserRole, getUserDirectory, resetUserPassword } from "../../api/admin";
import { useAuth } from "../../context/AuthContext";
import { ListSkeleton } from "../../components/ui/Skeleton";
import AdminUserDirectory from "../../components/admin/AdminUserDirectory";
import SchoolProfileDialog from "../../components/admin/SchoolProfileDialog";
import * as Dialog from "@radix-ui/react-dialog";
import { UserPlus, Users } from "lucide-react";
import PageHeading from "../../components/ui/PageHeading";

const FIELD = "w-full min-h-11 rounded-ui border border-border bg-bg-primary px-3 py-2 text-sm";

export default function AdminUsersPage() {
  const { user, isSuperAdmin, updateUser } = useAuth();
  const [schoolEdit, setSchoolEdit] = useState(null);
  const [users, setUsers] = useState([]);
  const [loading, setLoading] = useState(true);
  const [message, setMessage] = useState("");
  const [loadError, setLoadError] = useState("");
  const [editingUserId, setEditingUserId] = useState(null);
  const [resettingUserId, setResettingUserId] = useState(null);

  // Create user modal
  const [createOpen, setCreateOpen] = useState(false);
  const [createUsername, setCreateUsername] = useState("");
  const [createEmail, setCreateEmail] = useState("");
  const [createPassword, setCreatePassword] = useState("");
  const [createRole, setCreateRole] = useState("USER");
  const [creating, setCreating] = useState(false);
  const [createError, setCreateError] = useState("");

  useEffect(() => { loadUsers(); }, []);

  async function loadUsers() {
    setLoadError("");
    try {
      const resp = await getUserDirectory();
      if (resp.code === 200) setUsers(resp.data || []);
      else setLoadError(resp.message || "无法加载用户目录");
    } catch {
      setLoadError("无法加载用户目录，请稍后重试");
    } finally {
      setLoading(false);
    }
  }

  async function handleCreate(event) {
    event.preventDefault();
    if (creating) return;
    if (!createUsername.trim() || createPassword.trim().length < 8) {
      setCreateError("请填写用户名和至少 8 位的密码");
      return;
    }
    setCreating(true);
    setCreateError("");
    try {
      const resp = await adminCreateUser({
        username: createUsername.trim(),
        email: createEmail.trim() || `${createUsername.trim()}@whut.local`,
        password: createPassword,
        role: isSuperAdmin ? createRole : "USER",
      });
      if (resp.code === 200) {
        setCreateOpen(false);
        setCreateUsername("");
        setCreateEmail("");
        setCreatePassword("");
        setCreateRole("USER");
        setMessage("用户创建成功");
        loadUsers();
      } else {
        setCreateError(resp.message || "创建失败");
      }
    } catch {
      setCreateError("请求失败，请稍后重试");
    } finally {
      setCreating(false);
    }
  }

  async function handleChangeRole(userId, newRole) {
    if (editingUserId != null) return;
    setEditingUserId(userId);
    try {
      const resp = await changeUserRole(userId, newRole);
      if (resp.code === 200) {
        setMessage("角色已更新");
        await loadUsers();
      } else {
        setMessage(resp.message || "操作失败");
      }
    } catch {
      setMessage("请求失败");
    } finally {
      setEditingUserId(null);
    }
  }

  async function handleChangeMemberType(userId, memberType) {
    if (editingUserId != null) return;
    setEditingUserId(userId);
    try {
      const resp = await changeUserMemberType(userId, memberType);
      if (resp.code === 200) {
        if (userId === user?.id) updateUser({ memberType });
        setMessage("成员身份已更新");
        await loadUsers();
      } else {
        setMessage(resp.message || "操作失败");
      }
    } catch {
      setMessage("请求失败");
    } finally {
      setEditingUserId(null);
    }
  }

  async function handleResetPassword(target) {
    if (!window.confirm(`确认将 ${target.displayName || target.username} 的密码重置为 123456？该用户当前所有登录将立即失效。`)) {
      return;
    }
    setResettingUserId(target.id);
    setMessage("");
    try {
      const resp = await resetUserPassword(target.id);
      if (resp.code === 200) {
        setMessage(`已将 ${target.displayName || target.username} 的密码重置为 123456，并注销其旧登录。`);
      } else {
        setMessage(resp.message || "密码重置失败");
      }
    } catch {
      setMessage("密码重置失败");
    } finally {
      setResettingUserId(null);
    }
  }

  return (
    <div className="stack-y-4">
      <header className="flex flex-wrap items-start justify-between gap-3">
        <div>
          <PageHeading icon={Users} title="用户管理" />
          <p className="mt-2 mb-0 text-sm text-text-secondary">查看成员身份、校内资料与四个平台的绑定状态。</p>
        </div>
        <button type="button" className="inline-flex min-h-11 items-center gap-2 rounded-ui bg-action px-4 text-sm font-semibold text-white hover:opacity-90"
          onClick={() => { setCreateError(""); setCreateOpen(true); }}>
          <UserPlus size={16} aria-hidden="true" /> 创建用户
        </button>
      </header>
      {message && <p role="status" className="m-0 rounded-ui bg-bg-secondary px-3 py-2 text-sm text-text-secondary">{message}</p>}
      {loadError && <div className="flex flex-wrap items-center gap-2">
        <p role="alert" className="m-0 text-sm text-error">{loadError}</p>
        <button type="button" className="min-h-10 rounded-ui border border-border bg-bg-primary px-3 text-sm" onClick={loadUsers}>重试</button>
      </div>}
      {loading ? <ListSkeleton rows={8} /> : (!loadError || users.length > 0) && (
        <AdminUserDirectory users={users} currentUserId={user?.id} isSuperAdmin={isSuperAdmin}
          editing={editingUserId != null} resettingUserId={resettingUserId}
          onEditSchool={(target, trigger) => { setMessage(""); setSchoolEdit({ target, trigger }); }}
          onRoleChange={handleChangeRole} onMemberTypeChange={handleChangeMemberType} onResetPassword={handleResetPassword} />
      )}

      {schoolEdit && (
        <SchoolProfileDialog {...schoolEdit} onClose={() => setSchoolEdit(null)}
          onSaved={profile => {
            const { target } = schoolEdit;
            setUsers(rows => rows.map(row => row.id === target.id ? { ...row, ...profile } : row));
            if (target.id === user?.id) updateUser(profile);
            setMessage(`${target.displayName || target.username} 的校内资料已更新`);
            setSchoolEdit(null);
          }} />
      )}

      {/* Create user modal */}
      <Dialog.Root open={createOpen} onOpenChange={open => { if (!creating) setCreateOpen(open); }}>
        <Dialog.Portal>
          <Dialog.Overlay className="fixed inset-0 bg-black/30 z-40" />
          <Dialog.Content className="fixed left-1/2 top-1/2 z-50 max-h-[90dvh] w-[min(90vw,460px)] -translate-x-1/2 -translate-y-1/2 overflow-y-auto rounded-ui border border-border bg-bg-primary p-5 shadow-lg sm:p-6">
            <Dialog.Title className="m-0 text-lg font-bold">创建用户</Dialog.Title>
            <Dialog.Description className="mt-1 text-sm text-text-secondary">新账号建成后，可在用户目录调整成员身份。</Dialog.Description>
            <form className="grid gap-3" onSubmit={handleCreate}>
              {createError && <p role="alert" className="m-0 text-sm text-error">{createError}</p>}
              <fieldset disabled={creating} className="m-0 grid min-w-0 gap-3 border-0 p-0">
                <label className="grid gap-1 text-sm font-medium">用户名
                  <input className={FIELD} required maxLength={64} autoComplete="off"
                    value={createUsername} onChange={e => setCreateUsername(e.target.value)} />
                </label>
                <label className="grid gap-1 text-sm font-medium">邮箱（可选）
                  <input className={FIELD} type="email" value={createEmail} onChange={e => setCreateEmail(e.target.value)} />
                </label>
                <label className="grid gap-1 text-sm font-medium">初始密码（至少 8 位）
                  <input className={FIELD} type="password" required minLength={8} autoComplete="new-password"
                    value={createPassword} onChange={e => setCreatePassword(e.target.value)} />
                </label>
                {isSuperAdmin && <label className="grid gap-1 text-sm font-medium">账号角色
                  <select className={FIELD} value={createRole} onChange={e => setCreateRole(e.target.value)}>
                    <option value="USER">普通用户</option>
                    <option value="ADMIN">管理员</option>
                  </select>
                </label>}
              </fieldset>
              <div className="flex justify-end gap-2">
                <button type="button" className="min-h-11 rounded-ui border border-border bg-bg-primary px-3 text-sm hover:bg-bg-secondary"
                  disabled={creating} onClick={() => setCreateOpen(false)}>取消</button>
                <button type="submit" className="min-h-11 rounded-ui bg-action px-3 text-sm font-semibold text-white hover:opacity-90 disabled:opacity-50"
                  disabled={creating}>{creating ? "创建中…" : "创建"}</button>
              </div>
            </form>
          </Dialog.Content>
        </Dialog.Portal>
      </Dialog.Root>
    </div>
  );
}
