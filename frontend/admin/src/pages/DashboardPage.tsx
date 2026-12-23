import { useNavigate } from 'react-router-dom';
import { Banner, Button, Card, Layout, Typography } from '@douyinfe/semi-ui';
import { useAuthStore, signOut } from '@/app/auth';

const { Header, Content } = Layout;
const { Title, Text } = Typography;

export function DashboardPage(): JSX.Element {
  const navigate = useNavigate();
  const me = useAuthStore((state) => state.me);

  const handleLogout = async () => {
    await signOut();
    navigate('/login', { replace: true });
  };

  return (
    <Layout>
      <Header className="dashboard-header">
        <div className="dashboard-header-left">
          <span className="auth-brand-mark" style={{ width: 28, height: 28, fontSize: 13 }}>
            A
          </span>
          航筹 AeroTally · 系统管理后台
        </div>
        <div style={{ display: 'flex', alignItems: 'center', gap: 12 }}>
          <Text>{me?.user.displayName ?? me?.user.email}</Text>
          <Button theme="borderless" onClick={() => void handleLogout()}>
            退出登录
          </Button>
        </div>
      </Header>
      <Content className="dashboard-content">
        <Banner
          className="demo-notice"
          type="info"
          description="演示数据，非签派依据。运维概览、租户与订阅管理将在后续里程碑接入。"
          closeIcon={null}
        />
        <Card title="运营概览">
          <Title heading={5} style={{ marginTop: 0 }}>
            M1 骨架已就绪
          </Title>
          <Text type="tertiary">
            登录、会话恢复与权限上下文已打通；租户、订阅套餐、用户、监控与审计页面将按功能设计逐步实现。
          </Text>
        </Card>
      </Content>
    </Layout>
  );
}
