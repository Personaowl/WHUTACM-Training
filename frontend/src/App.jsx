import { lazy, Suspense } from "react";
import { Routes, Route, Navigate, useLocation } from "react-router-dom";
import { useAuth } from "./context/AuthContext";
import AppLayout from "./components/layout/AppLayout";
import { training, operations } from "./components/admin/adminSections";
import "./Refinements.css";

const LoginPage = lazy(() => import("./pages/LoginPage"));
const RegisterPage = lazy(() => import("./pages/RegisterPage"));
const HomePage = lazy(() => import("./pages/HomePage"));
const DailyProblemPage = lazy(() => import("./pages/DailyProblemPage"));
const WeeklyTrainingPage = lazy(() => import("./pages/WeeklyTrainingPage"));
const ContestsPage = lazy(() => import("./pages/ContestsPage"));
const TeamTrainingPage = lazy(() => import("./pages/TeamTrainingPage"));
const AdminTeamTrainingPage = lazy(() => import("./pages/admin/AdminTeamTrainingPage"));
const LeaderboardPage = lazy(() => import("./pages/LeaderboardPage"));
const PracticePage = lazy(() => import("./pages/PracticePage"));
const ProblemListsPage = lazy(() => import("./pages/ProblemListsPage"));
const UpsolvePlanPage = lazy(() => import("./pages/UpsolvePlanPage"));
const ProfilePage = lazy(() => import("./pages/ProfilePage"));
const AccountBindingPage = lazy(() => import("./pages/AccountBindingPage"));
const MemberProfilePage = lazy(() => import("./pages/MemberProfilePage"));
const AdminDailyPage = lazy(() => import("./pages/admin/AdminDailyPage"));
const AdminTrainingDashboardPage = lazy(() => import("./pages/admin/AdminTrainingDashboardPage"));
const AdminSectionLayout = lazy(() => import("./pages/admin/AdminSectionLayout"));
const AdminWeeklyTrainingPage = lazy(() => import("./pages/admin/AdminWeeklyTrainingPage"));
const AdminWeeklyRecordsPage = lazy(() => import("./pages/admin/AdminWeeklyRecordsPage"));
const AdminUsersPage = lazy(() => import("./pages/admin/AdminUsersPage"));
const AdminSystemPage = lazy(() => import("./pages/admin/AdminSystemPage"));
const AdminAuditPage = lazy(() => import("./pages/admin/AdminAuditPage"));
const AdminTasksPage = lazy(() => import("./pages/admin/AdminTasksPage"));
const NotFoundPage = lazy(() => import("./pages/NotFoundPage"));

function AuthGuard({ children }) {
  const { pathname, search } = useLocation();
  const { isAuthenticated, isLoading } = useAuth();
  if (isLoading) {
    return (
      <div className="flex items-center justify-center h-screen">
        <p className="text-text-secondary">加载中...</p>
      </div>
    );
  }
  if (!isAuthenticated) {
    const list = pathname === "/shared-problem-lists" ? new URLSearchParams(search).get("list") : null;
    return <Navigate to="/login" state={{ list }} replace />;
  }
  return children;
}

function AdminGuard({ children, superOnly = false }) {
  const { isAdmin, isSuperAdmin } = useAuth();
  if (superOnly ? !isSuperAdmin : !isAdmin) {
    return (
      <div className="flex items-center justify-center h-64">
        <p className="text-text-secondary">权限不足，需要{superOnly ? "超级管理员" : "管理员"}角色</p>
      </div>
    );
  }
  return children;
}

function GuestGuard({ children }) {
  const { isAuthenticated } = useAuth();
  const list = useLocation().state?.list;
  if (isAuthenticated) {
    return <Navigate to={/^\d+$/.test(list) ? `/shared-problem-lists?list=${list}` : "/"} replace />;
  }
  return children;
}

export default function App() {
  return (
    <Suspense fallback={<RouteFallback />}>
      <Routes>
      {/* Public / guest routes */}
      <Route path="/login" element={<GuestGuard><LoginPage /></GuestGuard>} />
      <Route path="/register" element={<GuestGuard><RegisterPage /></GuestGuard>} />

      {/* Authenticated routes */}
      <Route element={<AuthGuard><AppLayout /></AuthGuard>}>
        <Route path="/" element={<HomePage />} />
        <Route path="/daily" element={<DailyProblemPage />} />
        <Route path="/weekly-training" element={<WeeklyTrainingPage />} />
        <Route path="/contests" element={<ContestsPage />} />
        <Route path="/team-training" element={<TeamTrainingPage />} />
        <Route path="/leaderboard" element={<LeaderboardPage />} />
        <Route path="/practice" element={<PracticePage />} />
        <Route path="/upsolve" element={<UpsolvePlanPage />} />
        <Route path="/problem-lists" element={<ProblemListsPage key="personal" />} />
        <Route path="/shared-problem-lists" element={<ProblemListsPage key="shared" sharedOnly />} />
        <Route path="/profile" element={<ProfilePage />} />
        <Route path="/account-binding" element={<AccountBindingPage />} />
        <Route path="/members/:id" element={<MemberProfilePage />} />

        {/* Admin routes */}
        <Route path="/admin/training" element={<AdminGuard><AdminSectionLayout group={training} /></AdminGuard>}>
          <Route index element={<Navigate to="records" replace />} />
          <Route path="daily" element={<AdminTrainingDashboardPage />} />
          <Route path="weekly" element={<AdminWeeklyTrainingPage />} />
          <Route path="records" element={<AdminWeeklyRecordsPage />} />
        </Route>
        <Route path="/admin/daily" element={<AdminGuard><AdminDailyPage /></AdminGuard>} />
        <Route path="/admin/users" element={<AdminGuard><AdminUsersPage /></AdminGuard>} />
        <Route element={<AdminGuard superOnly><AdminSectionLayout group={operations} /></AdminGuard>}>
          <Route path="/admin/system" element={<AdminSystemPage />} />
          <Route path="/admin/tasks" element={<AdminTasksPage />} />
          <Route path="/admin/audit" element={<AdminAuditPage />} />
        </Route>
        <Route path="/admin/team-training" element={<AdminGuard><AdminTeamTrainingPage /></AdminGuard>} />
      </Route>

      {/* 404 */}
      <Route path="*" element={<NotFoundPage />} />
      </Routes>
    </Suspense>
  );
}

function RouteFallback() {
  return (
    <div className="flex min-h-[45vh] items-center justify-center" role="status">
      <span className="route-loader" aria-hidden="true" />
      <span className="sr-only">页面加载中</span>
    </div>
  );
}
