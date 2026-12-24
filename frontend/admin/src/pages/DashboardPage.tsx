import { Banner, Card, Layout, Typography } from '@douyinfe/semi-ui';
import { AdminHeader } from '@/components/AdminHeader';

const { Content } = Layout;
const { Title, Text } = Typography;

export function DashboardPage(): JSX.Element {
  return (
    <Layout>
      <AdminHeader active="dashboard" />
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
            登录、会话恢复与权限上下文已打通；租户、订阅套餐、用户、监控与审计页面将按功能设计逐步实现。审计日志检索与 CSV 导出已可从顶部导航进入。
          </Text>
        </Card>
      </Content>
    </Layout>
  );
}
