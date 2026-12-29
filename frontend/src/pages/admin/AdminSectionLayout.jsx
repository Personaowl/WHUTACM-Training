import { Suspense } from "react";
import { Link, Outlet, useLocation } from "react-router-dom";
import PageHeading from "../../components/ui/PageHeading";
import { currentSection } from "../../components/admin/adminSections";

export default function AdminSectionLayout({ group, children, counts }) {
  const current = currentSection(group, useLocation());
  return (
    <div className="stack-y-6">
      <header className="flex flex-wrap items-center justify-between gap-4">
        <PageHeading icon={group.icon} title={group.label} tone={group.tone} />
        <nav aria-label={group.label} className="training-sections inline-flex max-w-full flex-wrap gap-1 rounded-2xl border border-border p-1.5">
          {group.sections.map(({ to, label, icon: Icon }) => (
            <Link key={to} to={to} aria-current={current.to === to ? "page" : undefined}
              className="training-section-link inline-flex items-center justify-center gap-2 px-3 text-sm font-bold text-text-secondary">
              <Icon size={17} aria-hidden="true" />{label}
              {!!counts?.[to] && <span className="rounded-full bg-tone-blue px-2 py-0.5 text-xs text-ink-blue">{counts[to]}</span>}
            </Link>
          ))}
        </nav>
      </header>
      <Suspense fallback={<p role="status">正在加载管理数据…</p>}>
        {children ?? <Outlet />}
      </Suspense>
    </div>
  );
}
