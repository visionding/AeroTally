import { useNavigate } from 'react-router-dom';
import { Button, Layout, Typography } from '@douyinfe/semi-ui';
import { signOut, useAuthStore } from '@/app/auth';

const { Header } = Layout;
const { Text } = Typography;

type AdminNavKey =
  | 'dashboard'
  | 'monitor'
  | 'navdata'
  | 'templates'
  | 'tenants'
  | 'subscription-plans'
  | 'users'
  | 'audit'
  | 'settings';

export function AdminHeader({ active }: { active: AdminNavKey }): JSX.Element {
  const navigate = useNavigate();
  const me = useAuthStore((state) => state.me);
  const canAudit = me?.permissions.includes('audit:read') ?? false;
  const canManage = me?.permissions.includes('tenant:manage') ?? false;
  const canMonitor = me?.permissions.includes('monitor:read') ?? false;
  const canNavdata =
    (me?.permissions.includes('navdata:read') ?? false) ||
    (me?.permissions.includes('navdata:write') ?? false);
  const canTemplates = me?.permissions.includes('navdata:write') ?? false;
  const canSettings = me?.permissions.includes('setting:manage') ?? false;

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
          {canMonitor ? (
            <Button
              theme={active === 'monitor' ? 'light' : 'borderless'}
              size="small"
              onClick={() => navigate('/monitor')}
            >
              运行监控
            </Button>
          ) : null}
          {canNavdata ? (
            <Button
              theme={active === 'navdata' ? 'light' : 'borderless'}
              size="small"
              onClick={() => navigate('/navdata')}
            >
              航空数据
            </Button>
          ) : null}
          {canTemplates ? (
            <Button
              theme={active === 'templates' ? 'light' : 'borderless'}
              size="small"
              onClick={() => navigate('/templates')}
            >
              机型与模板
            </Button>
          ) : null}
          {canManage ? (
            <>
              <Button
                theme={active === 'tenants' ? 'light' : 'borderless'}
                size="small"
                onClick={() => navigate('/tenants')}
              >
                租户管理
              </Button>
              <Button
                theme={active === 'subscription-plans' ? 'light' : 'borderless'}
                size="small"
                onClick={() => navigate('/subscription-plans')}
              >
                套餐与订阅
              </Button>
              <Button
                theme={active === 'users' ? 'light' : 'borderless'}
                size="small"
                onClick={() => navigate('/users')}
              >
                平台用户
              </Button>
            </>
          ) : null}
          {canAudit ? (
            <Button
              theme={active === 'audit' ? 'light' : 'borderless'}
              size="small"
              onClick={() => navigate('/audit')}
            >
              审计日志
            </Button>
          ) : null}
          {canSettings ? (
            <Button
              theme={active === 'settings' ? 'light' : 'borderless'}
              size="small"
              onClick={() => navigate('/settings')}
            >
              系统配置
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
