import { useNavigate } from 'react-router-dom';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { Banner, Button, Card, Layout, Spin, Switch, Table, Tag, Typography } from '@douyinfe/semi-ui';
import type { ColumnProps } from '@douyinfe/semi-ui/lib/es/table/interface';
import {
  getAdminDashboardSummary,
  type AuditLogEntry,
  type ServiceHealth,
  type SyncJob,
} from '@aerotally/api-client';
import { useAuthStore } from '@/app/auth';
import { AdminHeader } from '@/components/AdminHeader';
import { autoRefreshInterval, useAutoRefreshPreference } from '@/lib/auto-refresh';
import { resolveApiError } from '@/lib/api-error';
import { formatDurationMs, formatRatioAsPercent, formatUtc } from '@/lib/format';
import {
  DATASET_LABELS,
  JOB_STATUS_LABELS,
  SERVICE_STATUS_LABELS,
  formatDegradedSections,
  jobStatusColor,
  serviceStatusColor,
} from '@/lib/monitor';

const { Content } = Layout;
const { Title, Text } = Typography;

const serviceColumns: ColumnProps<ServiceHealth>[] = [
  {
    title: '服务',
    dataIndex: 'name',
    render: (value) => <span className="mono">{String(value)}</span>,
  },
  {
    title: '状态',
    dataIndex: 'status',
    width: 100,
    render: (value) => {
      const status = String(value);
      return (
        <Tag color={serviceStatusColor(status)}>{SERVICE_STATUS_LABELS[status] ?? status}</Tag>
      );
    },
  },
  {
    title: '延迟',
    dataIndex: 'latencyMs',
    width: 90,
    render: (value) => formatDurationMs(value as number | undefined),
  },
  {
    title: '详情',
    dataIndex: 'detail',
    render: (value) => (value ? String(value) : '—'),
  },
];

const jobColumns: ColumnProps<SyncJob>[] = [
  {
    title: '数据集',
    dataIndex: 'dataset',
    width: 100,
    render: (value) => DATASET_LABELS[String(value)] ?? String(value),
  },
  {
    title: '数据源',
    dataIndex: 'provider',
    width: 90,
    render: (value) => <span className="mono">{String(value)}</span>,
  },
  {
    title: '状态',
    dataIndex: 'status',
    width: 100,
    render: (value) => {
      const status = String(value);
      return <Tag color={jobStatusColor(status)}>{JOB_STATUS_LABELS[status] ?? status}</Tag>;
    },
  },
  {
    title: '拉取 / 失败',
    dataIndex: 'fetched',
    width: 100,
    render: (_value, record) => `${record.fetched} / ${record.failed}`,
  },
  {
    title: '耗时',
    dataIndex: 'durationMs',
    width: 90,
    render: (value) => formatDurationMs(value as number | undefined),
  },
  {
    title: '开始时间（UTC）',
    dataIndex: 'startedAt',
    width: 190,
    render: (value) => formatUtc(value as string),
  },
];

const auditColumns: ColumnProps<AuditLogEntry>[] = [
  {
    title: '时间（UTC）',
    dataIndex: 'createdAt',
    width: 180,
    render: (value) => formatUtc(value as string),
  },
  {
    title: '动作',
    dataIndex: 'action',
    render: (value) => <code>{String(value)}</code>,
  },
  {
    title: '租户',
    dataIndex: 'tenantName',
    width: 150,
    render: (_value, record) => record.tenantName ?? <Text type="tertiary">平台</Text>,
  },
  {
    title: '操作人',
    dataIndex: 'actorEmail',
    width: 180,
    render: (_value, record) => record.actorEmail ?? '—',
  },
  {
    title: '结果',
    dataIndex: 'result',
    width: 80,
    render: (value) =>
      value === 'FAILURE' ? <Tag color="red">失败</Tag> : <Tag color="green">成功</Tag>,
  },
];

export function DashboardPage(): JSX.Element {
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const me = useAuthStore((state) => state.me);
  const canManage = me?.permissions.includes('tenant:manage') ?? false;
  const canAudit = me?.permissions.includes('audit:read') ?? false;
  const canMonitor = me?.permissions.includes('monitor:read') ?? false;

  const [autoRefresh, setAutoRefresh] = useAutoRefreshPreference();

  const summaryQuery = useQuery({
    queryKey: ['monitor', 'dashboard-summary'],
    queryFn: () => getAdminDashboardSummary(),
    enabled: canMonitor,
    refetchInterval: autoRefreshInterval(autoRefresh),
  });
  const summary = summaryQuery.data?.data;
  const degradedSections = summary?.degradedSections ?? [];

  return (
    <Layout>
      <AdminHeader active="dashboard" />
      <Content className="dashboard-content">
        <Banner
          className="demo-notice"
          type="info"
          description="演示数据，非签派依据。运营概览汇总租户、用量、计算任务、同步任务、服务健康与当前 AIRAC 周期；单个依赖不可用时对应区块降级展示。"
          closeIcon={null}
        />
        <div className="page-header">
          <div>
            <Title heading={3} style={{ margin: 0 }}>
              运营概览
            </Title>
            <div className="page-header-sub">
              {summary ? `生成时间 ${formatUtc(summary.generatedAt)}` : '平台运行状态与关键指标'}
            </div>
          </div>
          <div className="toolbar-actions">
            {canMonitor ? (
              <label className="auto-refresh-toggle">
                <Switch
                  size="small"
                  checked={autoRefresh}
                  onChange={(checked) => setAutoRefresh(checked)}
                  aria-label="自动刷新（30s）"
                />
                <Text size="small">自动刷新（30s）</Text>
              </label>
            ) : null}
            {canMonitor ? <Button onClick={() => navigate('/monitor')}>运行监控</Button> : null}
            <Button
              theme="solid"
              type="primary"
              loading={summaryQuery.isFetching}
              onClick={() => void queryClient.invalidateQueries({ queryKey: ['monitor'] })}
            >
              刷新
            </Button>
          </div>
        </div>

        {!canMonitor ? (
          <Banner
            type="warning"
            description="当前账号缺少 monitor:read 权限，无法查看运营概览指标。"
            closeIcon={null}
          />
        ) : null}

        {summaryQuery.isError ? (
          <Banner
            type="danger"
            className="demo-notice"
            description={`加载运营概览失败：${resolveApiError(summaryQuery.error, '请稍后重试')}`}
            closeIcon={null}
          />
        ) : null}

        {degradedSections.length > 0 ? (
          <Banner
            type="warning"
            className="demo-notice"
            description={`部分区块已降级：${formatDegradedSections(degradedSections)}。降级区块展示为空或 0，请检查对应服务状态。`}
            closeIcon={null}
          />
        ) : null}

        {canMonitor && summaryQuery.isLoading ? (
          <div className="monitor-loading">
            <Spin size="large" />
          </div>
        ) : null}

        {canMonitor && summary ? (
          <div className="stack-gap">
            <div className="kpi-grid">
              <div className="kpi-card">
                <span className="kpi-label">租户总数</span>
                <span className="kpi-value">{summary.kpis.tenantsTotal}</span>
                <span className="kpi-sub">活跃租户 {summary.kpis.tenantsActive}</span>
              </div>
              <div className="kpi-card">
                <span className="kpi-label">活跃用户</span>
                <span className="kpi-value">{summary.kpis.usersActive}</span>
                <span className="kpi-sub">启用账号的租户成员</span>
              </div>
              <div className="kpi-card">
                <span className="kpi-label">本月计算用量</span>
                <span className="kpi-value">
                  {summary.kpis.calcUsedThisMonth} / {summary.kpis.calcQuotaThisMonth}
                </span>
                <span className="kpi-sub">
                  配额利用率{' '}
                  {summary.kpis.calcQuotaThisMonth > 0
                    ? (
                        (summary.kpis.calcUsedThisMonth * 100) /
                        summary.kpis.calcQuotaThisMonth
                      ).toFixed(1)
                    : '0.0'}
                  %
                </span>
              </div>
              <div className="kpi-card">
                <span className="kpi-label">24h 计算任务</span>
                <span className="kpi-value">{summary.kpis.calcSucceeded24h}</span>
                <span className="kpi-sub">
                  失败 {summary.kpis.calcFailed24h} · 失败率{' '}
                  {formatRatioAsPercent(summary.kpis.calcFailureRate24h)} · P95{' '}
                  {formatDurationMs(summary.kpis.calcP95DurationMs24h)}
                </span>
              </div>
            </div>

            <Card title="快捷入口" bodyStyle={{ padding: 16 }}>
              <div style={{ display: 'flex', flexWrap: 'wrap', gap: 8 }}>
                {canMonitor ? (
                  <Button theme="solid" type="primary" onClick={() => navigate('/monitor')}>
                    运行监控详情
                  </Button>
                ) : null}
                {canManage ? (
                  <>
                    <Button onClick={() => navigate('/tenants')}>租户管理</Button>
                    <Button onClick={() => navigate('/subscription-plans')}>套餐与订阅</Button>
                    <Button onClick={() => navigate('/users')}>平台用户</Button>
                  </>
                ) : null}
                {canAudit ? <Button onClick={() => navigate('/audit')}>审计日志</Button> : null}
              </div>
            </Card>

            <div className="monitor-grid">
              <Card title="服务健康" bodyStyle={{ padding: 0 }}>
                <Table
                  columns={serviceColumns}
                  dataSource={summary.services}
                  rowKey="name"
                  pagination={false}
                  size="small"
                  empty="暂无服务探针"
                />
              </Card>
              <Card title="当前 AIRAC 周期" bodyStyle={{ padding: 16 }}>
                {summary.activeCycle ? (
                  <div className="stack-gap">
                    <div className="monitor-cycle-meta">
                      <div>
                        <span className="muted">AIRAC</span>
                        <div className="monitor-cycle-code">
                          {summary.activeCycle.airacCode ?? '—'}
                        </div>
                      </div>
                      <div>
                        <span className="muted">状态</span>
                        <div>{summary.activeCycle.status ?? '—'}</div>
                      </div>
                      <div>
                        <span className="muted">生效时间（UTC）</span>
                        <div>
                          {formatUtc(summary.activeCycle.effectiveFrom)} –{' '}
                          {formatUtc(summary.activeCycle.effectiveTo)}
                        </div>
                      </div>
                    </div>
                    <div className="cycle-counts">
                      <div className="cycle-count">
                        <span className="muted">机场</span>
                        <strong>{summary.activeCycle.counts.airports}</strong>
                      </div>
                      <div className="cycle-count">
                        <span className="muted">跑道</span>
                        <strong>{summary.activeCycle.counts.runways}</strong>
                      </div>
                      <div className="cycle-count">
                        <span className="muted">航路点</span>
                        <strong>{summary.activeCycle.counts.waypoints}</strong>
                      </div>
                      <div className="cycle-count">
                        <span className="muted">航路</span>
                        <strong>{summary.activeCycle.counts.airways}</strong>
                      </div>
                      <div className="cycle-count">
                        <span className="muted">机型</span>
                        <strong>{summary.activeCycle.counts.aircraftTypes}</strong>
                      </div>
                      <div className="cycle-count">
                        <span className="muted">燃油政策</span>
                        <strong>{summary.activeCycle.counts.fuelPolicies}</strong>
                      </div>
                    </div>
                  </div>
                ) : (
                  <Text type="tertiary">
                    {degradedSections.includes('AIRAC')
                      ? 'AIRAC 周期数据暂不可用。'
                      : '暂无生效的 AIRAC 周期。'}
                  </Text>
                )}
              </Card>
            </div>

            <Card title="最近同步任务" bodyStyle={{ padding: 0 }}>
              <Table
                columns={jobColumns}
                dataSource={summary.recentJobs}
                rowKey="id"
                pagination={false}
                size="small"
                empty="暂无同步记录"
              />
            </Card>

            <Card title="最近审计事件" bodyStyle={{ padding: 0 }}>
              <Table
                columns={auditColumns}
                dataSource={summary.recentAudit}
                rowKey={(record) => String(record?.id ?? '')}
                pagination={false}
                size="small"
                empty="暂无审计记录"
              />
            </Card>
          </div>
        ) : null}
      </Content>
    </Layout>
  );
}
