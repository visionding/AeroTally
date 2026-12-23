import { useEffect } from 'react';
import { Navigate, Route, Routes } from 'react-router-dom';
import { Loader2 } from 'lucide-react';
import { LoginPage } from '@/pages/LoginPage';
import { WorkspacePage } from '@/pages/WorkspacePage';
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
      <Route
        path="/workspace"
        element={
          <ProtectedRoute>
            <WorkspacePage />
          </ProtectedRoute>
        }
      />
      <Route path="/" element={<Navigate to="/workspace" replace />} />
      <Route path="*" element={<Navigate to="/workspace" replace />} />
    </Routes>
  );
}
