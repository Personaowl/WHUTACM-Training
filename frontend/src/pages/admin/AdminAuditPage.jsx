import { useEffect, useState } from "react";
import { Link } from "react-router-dom";
import { RefreshCw, ScrollText, Search } from "lucide-react";
import PageHeading from "../../components/ui/PageHeading";
import { getAudit } from "../../api/admin";
import "./AdminOperations.css";

const categories = ["成员", "题目", "训练", "训练赛", "系统"];
const labels = { ACTIVE_TEAM: "现役队员", REGULAR: "普通成员", SUPER_ADMIN: "超级管理员", ADMIN: "管理员",
  USER: "普通用户", PENDING: "待审核", APPROVED: "已通过", REJECTED: "已拒绝" };
function AuditRecord({ row }) {
  const outcome = row.status == null ? "未确认" : row.status >= 400 ? "失败" : "成功";
  return (
    <li>
      <div>
        <small>{new Date(row.created).toLocaleString("zh-CN", { timeZone: "Asia/Shanghai", hour12: false })}</small>
        <Link to={"/members/" + row.actor}>{labels[row.role]} #{row.actor}</Link>
      </div>
      <div>
        <strong>{row.action}</strong>
        <small>{row.target}</small>
      </div>
      <div>
        <span data-state={row.status == null ? "PARTIAL" : row.status >= 400 ? "FAILED" : "SUCCESS"}>{outcome}</span>
        <span>{row.summary.replace(/[A-Z_]+/g, key => labels[key] || key)}</span>
      </div>
    </li>
  );
}

export default function AdminAuditPage() {
  const [filters, setFilters] = useState({});
  const [cursors, setCursors] = useState([]);
  const [data, setData] = useState(null);
  const [error, setError] = useState("");
  const [reload, setReload] = useState(0);

  useEffect(() => {
    const controller = new AbortController();
    setData(null);
    setError("");
    getAudit({ ...filters, before: cursors.at(-1) }, controller.signal).then(result => {
      if (controller.signal.aborted) return;
      if (result.code === 200) setData(result.data);
      else setError(result.message || "审计记录加载失败");
    }).catch(() => {
      if (!controller.signal.aborted) setError("无法读取操作记录，请稍后刷新。");
    });
    return () => controller.abort();
  }, [filters, cursors, reload]);

  function submit(event) {
    event.preventDefault();
    const values = new FormData(event.currentTarget);
    setFilters(Object.fromEntries([...values].filter(([, value]) => value)));
    setCursors([]);
  }

  return (
    <div className="admin-operations">
      <header className="ops-row">
        <div>
          <PageHeading title="操作审计" icon={ScrollText} />
          <small>北京时间 · 校内资料仅记录变更字段 · 点击操作人查看主页</small>
        </div>
        <button type="button" onClick={() => setReload(n => n + 1)}><RefreshCw size={16} aria-hidden="true" />刷新</button>
      </header>
      <article>
        <form className="audit-search" onSubmit={submit} onReset={() => { setFilters({}); setCursors([]); }}>
          <label>操作类型<select name="category">
            <option value="">全部类型</option>
            {categories.map(c => <option key={c}>{c}</option>)}
          </select></label>
          <label>操作人 ID<input name="actor" inputMode="numeric" pattern="[0-9]{1,18}" placeholder="输入数字 ID" /></label>
          <label>操作日期<input name="day" type="date" /></label>
          <button type="submit"><Search size={16} aria-hidden="true" />查询</button>
          <button type="reset">重置</button>
        </form>
        {error && <p role="alert">{error}</p>}
        {!data && !error && <p role="status">正在读取记录…</p>}
        {data?.entries.length === 0 && <p role="status">暂无符合条件的操作记录。</p>}
        {data && <>
          <ul className="audit-records">
            {data.entries.map(row => <AuditRecord key={row.id} row={row} />)}
          </ul>
          <div className="ops-row">
            <button type="button" disabled={!cursors.length} onClick={() => setCursors(cursors.slice(0, -1))}>上一页</button>
            <small>第 {cursors.length + 1} 页 · 本页 {data.entries.length} 条</small>
            <button type="button" disabled={!data.more} onClick={() => setCursors([...cursors, data.entries.at(-1).id])}>下一页</button>
          </div>
        </>}
      </article>
    </div>
  );
}
