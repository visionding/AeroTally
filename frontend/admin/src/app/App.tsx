import { useEffect } from 'react';
import { Navigate, Route, Routes } from 'react-router-dom';
import { Spin } from '@douyinfe/semi-ui';
import { useAuthStore, restoreSession } from '@/app/auth';
import { AuditPage } from '@/pages/AuditPage';
import { DashboardPage } from '@/pages/DashboardPage';
import { LoginPage } from '@/pages/LoginPage';

function ProtectedRoute({ children }: { children: JSX.Element }): JSX.Element {
  const status = useAuthStore((state) => state.status);
  if (status === 'loading') {
    return (
      <div className="auth-page">
        <Spin size="large" />
      </div>
    );
  }
  if (status !== 'authenticated') {
    return <Navigate to="/login" replace />;
  }
  return children;
}

export function App(): JSX.Element {
  const status = useAuthStore((state) => state.status);

  useEffect(() => {
    void restoreSession();
  }, []);

  return (
    <Routes>
      <Route
        path="/login"
        element={status === 'authenticated' ? <Navigate to="/dashboard" replace /> : <LoginPage />}
      />
      <Route
        path="/dashboard"
        element={
          <ProtectedRoute>
            <DashboardPage />
          </ProtectedRoute>
        }
      />
      <Route
        path="/audit"
        element={
          <ProtectedRoute>
            <AuditPage />
          </ProtectedRoute>
        }
      />
      <Route path="*" element={<Navigate to="/dashboard" replace />} />
    </Routes>
  );
}
