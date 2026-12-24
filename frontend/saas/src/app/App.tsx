import { useEffect, type ReactNode } from 'react';
import { Link, Navigate, Route, Routes } from 'react-router-dom';
import { Loader2, ShieldAlert } from 'lucide-react';
import { AppShell } from '@/components/layout/AppShell';
import { AcceptInvitationPage } from '@/pages/AcceptInvitationPage';
import { BatchPage } from '@/pages/BatchPage';
import { ComparePage } from '@/pages/ComparePage';
import { DeveloperPage } from '@/pages/DeveloperPage';
import { FleetPage } from '@/pages/FleetPage';
import { LoginPage } from '@/pages/LoginPage';
import { NavdataPage } from '@/pages/NavdataPage';
import { NewPlanPage } from '@/pages/NewPlanPage';
import { PlanDetailPage } from '@/pages/PlanDetailPage';
import { PlansPage } from '@/pages/PlansPage';
import { SsoCallbackPage } from '@/pages/SsoCallbackPage';
import { SubscriptionPage } from '@/pages/SubscriptionPage';
import { TeamPage } from '@/pages/TeamPage';
import { WorkspacePage } from '@/pages/WorkspacePage';
import { usePermission } from '@/lib/permissions';
import { useAuthStore } from '@/store/auth';

function FullPageLoading(): JSX.Element {
  return (
    <div className="flex min-h-screen items-center justify-center bg-background text-muted-foreground">
      <Loader2 className="mr-2 h-4 w-4 animate-spin" aria-hidden />
      正在恢复会话…
    </div>
  );
}

function ProtectedRoute({ children }: { children: JSX.Element }): JSX.Element {
  const status = useAuthStore((state) => state.status);
  if (status === 'loading') return <FullPageLoading />;
  if (status !== 'authenticated') return <Navigate to="/login" replace />;
  return children;
}

function LoginRoute(): JSX.Element {
  const status = useAuthStore((state) => state.status);
  if (status === 'loading') return <FullPageLoading />;
  if (status === 'authenticated') return <Navigate to="/workspace" replace />;
  return <LoginPage />;
}

function PermissionRoute({
  permission,
  children,
}: {
  permission: string;
  children: ReactNode;
}): JSX.Element {
  const allowed = usePermission(permission);
  if (allowed) return <>{children}</>;
  return (
    <div className="flex w-full flex-col items-center justify-center gap-4 rounded-lg border border-border bg-card px-6 py-16 text-center">
      <ShieldAlert className="h-10 w-10 text-muted-foreground/60" aria-hidden />
      <div>
        <h1 className="text-lg font-semibold">无权访问此页面</h1>
        <p className="mt-1 text-sm text-muted-foreground">
          当前账号缺少 <span className="font-mono text-xs">{permission}</span> 权限，请联系租户管理员调整角色。
        </p>
      </div>
      <Link
        to="/workspace"
        className="inline-flex h-9 items-center justify-center rounded-md bg-primary px-4 text-sm font-medium text-primary-foreground transition-colors hover:bg-primary/90"
      >
        返回工作台
      </Link>
    </div>
  );
}

export function App(): JSX.Element {
  const status = useAuthStore((state) => state.status);
  const restore = useAuthStore((state) => state.restore);

  useEffect(() => {
    if (status === 'loading') {
      void restore();
    }
  }, [restore, status]);

  return (
    <Routes>
      <Route path="/login" element={<LoginRoute />} />
      <Route path="/accept-invite" element={<AcceptInvitationPage />} />
      <Route path="/sso/callback" element={<SsoCallbackPage />} />
      <Route
        element={
          <ProtectedRoute>
            <AppShell />
          </ProtectedRoute>
        }
      >
        <Route path="/workspace" element={<WorkspacePage />} />
        <Route
          path="/plans"
          element={
            <PermissionRoute permission="flightplan:read">
              <PlansPage />
            </PermissionRoute>
          }
        />
        <Route
          path="/plans/new"
          element={
            <PermissionRoute permission="flightplan:create">
              <NewPlanPage />
            </PermissionRoute>
          }
        />
        <Route
          path="/plans/batch"
          element={
            <PermissionRoute permission="flightplan:create">
              <BatchPage />
            </PermissionRoute>
          }
        />
        <Route
          path="/plans/compare"
          element={
            <PermissionRoute permission="flightplan:read">
              <ComparePage />
            </PermissionRoute>
          }
        />
        <Route
          path="/plans/:id"
          element={
            <PermissionRoute permission="flightplan:read">
              <PlanDetailPage />
            </PermissionRoute>
          }
        />
        <Route
          path="/plans/:id/edit"
          element={
            <PermissionRoute permission="flightplan:update">
              <NewPlanPage />
            </PermissionRoute>
          }
        />
        <Route
          path="/fleet"
          element={
            <PermissionRoute permission="fleet:read">
              <FleetPage />
            </PermissionRoute>
          }
        />
        <Route
          path="/navdata"
          element={
            <PermissionRoute permission="navdata:read">
              <NavdataPage />
            </PermissionRoute>
          }
        />
        <Route
          path="/team"
          element={
            <PermissionRoute permission="team:read">
              <TeamPage />
            </PermissionRoute>
          }
        />
        <Route
          path="/subscription"
          element={
            <PermissionRoute permission="subscription:read">
              <SubscriptionPage />
            </PermissionRoute>
          }
        />
        <Route
          path="/developer"
          element={
            <PermissionRoute permission="developer:manage">
              <DeveloperPage />
            </PermissionRoute>
          }
        />
      </Route>
      <Route path="/" element={<Navigate to="/workspace" replace />} />
      <Route path="*" element={<Navigate to="/workspace" replace />} />
    </Routes>
  );
}
