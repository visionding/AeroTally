import { useNavigate } from 'react-router-dom';
import { Button, Layout, Typography } from '@douyinfe/semi-ui';
import { signOut, useAuthStore } from '@/app/auth';

const { Header } = Layout;
const { Text } = Typography;

export function AdminHeader({ active }: { active: 'dashboard' | 'audit' }): JSX.Element {
  const navigate = useNavigate();
  const me = useAuthStore((state) => state.me);
  const canAudit = me?.permissions.includes('audit:read') ?? false;

  const handleLogout = async () => {
    await signOut();
    navigate('/login', { replace: true });
  };

  return (
    <Header className="dashboard-header">
      <div className="dashboard-header-left">
        <span className="auth-brand-mark" style={{ width: 28, height: 28, fontSize: 13 }}>
          A
        </span>
        航筹 AeroTally · 系统管理后台
        <nav className="admin-nav" aria-label="后台导航">
          <Button
            theme={active === 'dashboard' ? 'light' : 'borderless'}
            size="small"
            onClick={() => navigate('/dashboard')}
          >
            运营概览
          </Button>
          {canAudit ? (
            <Button
              theme={active === 'audit' ? 'light' : 'borderless'}
              size="small"
              onClick={() => navigate('/audit')}
            >
              审计日志
            </Button>
          ) : null}
        </nav>
      </div>
      <div style={{ display: 'flex', alignItems: 'center', gap: 12 }}>
        <Text>{me?.user.displayName ?? me?.user.email}</Text>
        <Button theme="borderless" onClick={() => void handleLogout()}>
          退出登录
        </Button>
      </div>
    </Header>
  );
}
