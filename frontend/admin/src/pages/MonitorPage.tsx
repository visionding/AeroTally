import { useState } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import {
  Banner,
  Button,
  Card,
  Input,
  Layout,
  Select,
  Spin,
  Switch,
  Table,
  Tag,
  Toast,
  Typography,
} from '@douyinfe/semi-ui';
import type { ColumnProps } from '@douyinfe/semi-ui/lib/es/table/interface';
import {
  MonitorApiUsageGroupBy,
  getMonitorApiUsage,
  getMonitorCalcTasks,
  getMonitorOverview,
  listMonitorJobs,
  type ApiUsageRow,
  type CalcFailure,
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

interface RangeInput {
  from: string;
  to: string;
}

interface UsageInput extends RangeInput {
  groupBy: MonitorApiUsageGroupBy;
}

const EMPTY_RANGE: RangeInput = { from: '', to: '' };
const DEFAULT_USAGE: UsageInput = {
  from: '',
  to: '',
  groupBy: MonitorApiUsageGroupBy.TENANT,
};

const MAX_RANGE_MS = 366 * 86_400_000;

function parseRange(input: RangeInput, label: string): RangeInput | null {
  const parse = (value: string, field: string): string | null | undefined => {
    const trimmed = value.trim();
    if (!trimmed) return undefined;
    const time = Date.parse(trimmed);
    if (Number.isNaN(time)) {
      Toast.error(`${label}${field}格式无效，请使用 ISO 8601 时间（例如 2026-12-01T00:00:00Z）`);
      return null;
    }
    return new Date(time).toISOString();
  };
  const from = parse(input.from, '开始时间');
  if (from === null) return null;
  const to = parse(input.to, '结束时间');
  if (to === null) return null;
  if (from && to) {
    const diff = Date.parse(to) - Date.parse(from);
    if (diff <= 0) {
      Toast.error(`${label}开始时间必须早于结束时间`);
      return null;
    }
    if (diff > MAX_RANGE_MS) {
      Toast.error(`${label}时间范围不能超过 366 天`);
      return null;
    }
  }
  return { from: from ?? '', to: to ?? '' };
}

const serviceColumns: ColumnProps<ServiceHealth>[] = [
  {
    title: '服务',
    dataIndex: 'name',
    render: (value) => <span className="mono">{String(value)}</span>,
  },
  {
    title: '状态',
    dataIndex: 'status',
    width: 110,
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
    width: 100,
    render: (value) => formatDurationMs(value as number | undefined),
  },
  {
    title: '检查时间（UTC）',
    dataIndex: 'checkedAt',
    width: 200,
    render: (value) => formatUtc(value as string),
  },
  {
    title: '详情',
    dataIndex: 'detail',
    render: (value) => (value ? String(value) : '—'),
  },
];

const jobColumns: ColumnProps<SyncJob>[] = [
  {
    title: '任务 ID',
    dataIndex: 'id',
    width: 100,
    render: (value) => <span className="mono">{String(value)}</span>,
  },
  {
    title: '数据集',
    dataIndex: 'dataset',
    width: 110,
    render: (value) => {
      const dataset = String(value);
      return DATASET_LABELS[dataset] ?? dataset;
    },
  },
  {
    title: '数据源',
    dataIndex: 'provider',
    width: 100,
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
    width: 110,
    render: (_value, record) => `${record.fetched} / ${record.failed}`,
  },
  {
    title: '耗时',
    dataIndex: 'durationMs',
    width: 100,
    render: (value) => formatDurationMs(value as number | undefined),
  },
  {
    title: '最近成功（UTC）',
    dataIndex: 'lastSuccessAt',
    width: 200,
    render: (value) => formatUtc(value as string | undefined),
  },
  {
    title: '开始时间（UTC）',
    dataIndex: 'startedAt',
    width: 200,
    render: (value) => formatUtc(value as string),
  },
];

const failureColumns: ColumnProps<CalcFailure>[] = [
  {
    title: '发生时间（UTC）',
    dataIndex: 'occurredAt',
    width: 200,
    render: (value) => formatUtc(value as string),
  },
  {
    title: '飞行计划',
    dataIndex: 'planNo',
    width: 170,
    render: (_value, record) =>
      record.planNo ? (
        <span>
          {record.planNo}
          {record.planId ? (
            <div>
              <Text type="tertiary" size="small" className="mono">
                {record.planId}
              </Text>
            </div>
          ) : null}
        </span>
      ) : record.planId ? (
        <span className="mono">{record.planId}</span>
      ) : (
        '—'
      ),
  },
  {
    title: '错误码',
    dataIndex: 'errorCode',
    width: 160,
    render: (value) => <code>{String(value)}</code>,
  },
  {
    title: '错误信息',
    dataIndex: 'message',
    render: (value) => <span className="monitor-error-message">{String(value)}</span>,
  },
  {
    title: 'traceId',
    dataIndex: 'traceId',
    width: 170,
    render: (value) =>
      value ? (
        <Text ellipsis={{ showTooltip: true }} style={{ maxWidth: 150 }} className="mono">
          {String(value)}
        </Text>
      ) : (
        '—'
      ),
  },
];

const usageColumns: ColumnProps<ApiUsageRow>[] = [
  {
    title: '维度',
    dataIndex: 'label',
    render: (_value, record) =>
      record.tenantId ? (
        <span>
          {record.label}
          <Text type="tertiary" size="small" style={{ marginLeft: 6 }} className="mono">
            {record.tenantId}
          </Text>
        </span>
      ) : (
        <span>{record.label}</span>
      ),
  },
  {
    title: '调用次数',
    dataIndex: 'count',
    width: 140,
    render: (value) => Number(value).toLocaleString('zh-CN'),
  },
];

export function MonitorPage(): JSX.Element {
  const me = useAuthStore((state) => state.me);
  const canMonitor = me?.permissions.includes('monitor:read') ?? false;
  const queryClient = useQueryClient();

  const [calcFilters, setCalcFilters] = useState<RangeInput>(EMPTY_RANGE);
  const [calcApplied, setCalcApplied] = useState<RangeInput>(EMPTY_RANGE);
  const [usageFilters, setUsageFilters] = useState<UsageInput>(DEFAULT_USAGE);
  const [usageApplied, setUsageApplied] = useState<UsageInput>(DEFAULT_USAGE);
  const [autoRefresh, setAutoRefresh] = useAutoRefreshPreference();
  const refreshInterval = autoRefreshInterval(autoRefresh);

  const overviewQuery = useQuery({
    queryKey: ['monitor', 'overview'],
    queryFn: () => getMonitorOverview(),
    enabled: canMonitor,
    refetchInterval: refreshInterval,
  });
  const jobsQuery = useQuery({
    queryKey: ['monitor', 'jobs', 20],
    queryFn: () => listMonitorJobs({ limit: 20 }),
    enabled: canMonitor,
    refetchInterval: refreshInterval,
  });
  const calcQuery = useQuery({
    queryKey: ['monitor', 'calc-tasks', calcApplied],
    queryFn: () =>
      getMonitorCalcTasks({
        ...(calcApplied.from ? { from: calcApplied.from } : {}),
        ...(calcApplied.to ? { to: calcApplied.to } : {}),
      }),
    enabled: canMonitor,
    refetchInterval: refreshInterval,
  });
  const usageQuery = useQuery({
    queryKey: ['monitor', 'api-usage', usageApplied],
    queryFn: () =>
      getMonitorApiUsage({
        ...(usageApplied.from ? { from: usageApplied.from } : {}),
        ...(usageApplied.to ? { to: usageApplied.to } : {}),
        groupBy: usageApplied.groupBy,
      }),
    enabled: canMonitor,
    refetchInterval: refreshInterval,
  });

  const overview = overviewQuery.data?.data;
  const jobs = jobsQuery.data?.data;
  const calc = calcQuery.data?.data;
  const usage = usageQuery.data?.data;

  const handleRefresh = () => {
    void queryClient.invalidateQueries({ queryKey: ['monitor'] });
  };

  const handleCalcSearch = () => {
    const parsed = parseRange(calcFilters, '计算任务');
    if (!parsed) return;
    setCalcApplied(parsed);
  };

  const handleCalcReset = () => {
    setCalcFilters(EMPTY_RANGE);
    setCalcApplied(EMPTY_RANGE);
  };

  const handleUsageSearch = () => {
    const parsed = parseRange(usageFilters, 'API 调用统计');
    if (!parsed) return;
    setUsageApplied({ ...parsed, groupBy: usageFilters.groupBy });
  };

  const handleUsageReset = () => {
    setUsageFilters(DEFAULT_USAGE);
    setUsageApplied(DEFAULT_USAGE);
  };

  if (!canMonitor) {
    return (
      <Layout>
        <AdminHeader active="monitor" />
        <Content className="dashboard-content page-content">
          <Banner
            type="warning"
            description="当前账号缺少 monitor:read 权限，无法查看运行监控。"
            closeIcon={null}
          />
        </Content>
      </Layout>
    );
  }

  const degradedSections = overview?.degradedSections ?? [];

  return (
    <Layout>
      <AdminHeader active="monitor" />
      <Content className="dashboard-content page-content">
        <Banner
          className="demo-notice"
          type="info"
          description="演示数据，非签派依据。监控指标来自各服务内部运维接口与 Actuator 健康探针；单个依赖不可用时对应区块降级展示。"
          closeIcon={null}
        />
        <div className="page-header">
          <div>
            <Title heading={3} style={{ margin: 0 }}>
              运行监控
            </Title>
            <div className="page-header-sub">
              计算任务、同步任务、服务健康、AIRAC 周期与 API 调用统计
            </div>
          </div>
          <div className="toolbar-actions">
            <label className="auto-refresh-toggle">
              <Switch
                size="small"
                checked={autoRefresh}
                onChange={(checked) => setAutoRefresh(checked)}
                aria-label="自动刷新（30s）"
              />
              <Text size="small">自动刷新（30s）</Text>
            </label>
            <Button onClick={handleRefresh} loading={overviewQuery.isFetching}>
              刷新
            </Button>
          </div>
        </div>

        {overviewQuery.isError ? (
          <Banner
            type="danger"
            className="demo-notice"
            description={`加载监控概览失败：${resolveApiError(overviewQuery.error, '请稍后重试')}`}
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

        {overviewQuery.isLoading ? (
          <div className="monitor-loading">
            <Spin size="large" />
          </div>
        ) : overview ? (
          <>
            <div className="kpi-grid">
              <div className="kpi-card">
                <span className="kpi-label">24h 成功计算</span>
                <span className="kpi-value">{overview.calc24h.succeeded}</span>
                <span className="kpi-sub">
                  失败 {overview.calc24h.failed} · 失败率{' '}
                  {formatRatioAsPercent(overview.calc24h.failureRate)}
                </span>
              </div>
              <div className="kpi-card">
                <span className="kpi-label">24h P95 耗时</span>
                <span className="kpi-value">
                  {formatDurationMs(overview.calc24h.p95DurationMs)}
                </span>
                <span className="kpi-sub">
                  本月失败率 {formatRatioAsPercent(overview.calcThisMonth.failureRate)}
                </span>
              </div>
              <div className="kpi-card">
                <span className="kpi-label">本月计算用量</span>
                <span className="kpi-value">
                  {overview.usage.calcUsedThisMonth} / {overview.usage.calcQuotaThisMonth}
                </span>
                <span className="kpi-sub">
                  配额利用率 {overview.usage.utilizationPct.toFixed(1)}%
                </span>
              </div>
              <div className="kpi-card">
                <span className="kpi-label">活跃租户 / 用户</span>
                <span className="kpi-value">
                  {overview.usage.tenantsActive} / {overview.usage.usersActive}
                </span>
                <span className="kpi-sub">生成时间 {formatUtc(overview.generatedAt)}</span>
              </div>
            </div>

            <div className="monitor-grid">
              <Card title="服务健康" bodyStyle={{ padding: 0 }}>
                <Table
                  columns={serviceColumns}
                  dataSource={overview.services}
                  rowKey="name"
                  pagination={false}
                  size="small"
                  empty="暂无服务探针配置"
                />
              </Card>
              <Card title="当前 AIRAC 周期">
                {overview.activeCycle ? (
                  <div className="stack-gap">
                    <div className="monitor-cycle-meta">
                      <div>
                        <span className="muted">AIRAC</span>
                        <div className="monitor-cycle-code">
                          {overview.activeCycle.airacCode ?? '—'}
                        </div>
                      </div>
                      <div>
                        <span className="muted">状态</span>
                        <div>{overview.activeCycle.status ?? '—'}</div>
                      </div>
                      <div>
                        <span className="muted">生效时间（UTC）</span>
                        <div>
                          {formatUtc(overview.activeCycle.effectiveFrom)} –{' '}
                          {formatUtc(overview.activeCycle.effectiveTo)}
                        </div>
                      </div>
                      <div>
                        <span className="muted">发布时间（UTC）</span>
                        <div>{formatUtc(overview.activeCycle.publishedAt)}</div>
                      </div>
                    </div>
                    <div className="cycle-counts">
                      <div className="cycle-count">
                        <span className="muted">机场</span>
                        <strong>{overview.activeCycle.counts.airports}</strong>
                      </div>
                      <div className="cycle-count">
                        <span className="muted">跑道</span>
                        <strong>{overview.activeCycle.counts.runways}</strong>
                      </div>
                      <div className="cycle-count">
                        <span className="muted">航路点</span>
                        <strong>{overview.activeCycle.counts.waypoints}</strong>
                      </div>
                      <div className="cycle-count">
                        <span className="muted">航路</span>
                        <strong>{overview.activeCycle.counts.airways}</strong>
                      </div>
                      <div className="cycle-count">
                        <span className="muted">机型</span>
                        <strong>{overview.activeCycle.counts.aircraftTypes}</strong>
                      </div>
                      <div className="cycle-count">
                        <span className="muted">燃油政策</span>
                        <strong>{overview.activeCycle.counts.fuelPolicies}</strong>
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

            <Card
              title="气象与 NOTAM 同步任务"
              className="monitor-section"
              bodyStyle={{ padding: 0 }}
            >
              {jobsQuery.isError ? (
                <div className="monitor-inline-error">
                  <Text type="danger">
                    加载同步任务失败：{resolveApiError(jobsQuery.error, '请稍后重试')}
                  </Text>
                </div>
              ) : (
                <>
                  {jobs?.degraded ? (
                    <div className="monitor-inline-error">
                      <Text type="warning">aero-info 服务暂不可用，同步任务数据已降级。</Text>
                    </div>
                  ) : null}
                  <Table
                    columns={jobColumns}
                    dataSource={jobs?.items ?? []}
                    rowKey="id"
                    loading={jobsQuery.isLoading}
                    pagination={false}
                    size="small"
                    empty="暂无同步记录"
                  />
                </>
              )}
            </Card>
          </>
        ) : null}

        <Card title="飞行计划计算任务" className="monitor-section" bodyStyle={{ padding: 16 }}>
          <div className="toolbar">
            <label className="toolbar-field">
              开始时间（UTC，ISO 8601）
              <Input
                value={calcFilters.from}
                onChange={(value) => setCalcFilters((current) => ({ ...current, from: value }))}
                placeholder="缺省为结束时间前 24 小时"
                showClear
              />
            </label>
            <label className="toolbar-field">
              结束时间（UTC，ISO 8601）
              <Input
                value={calcFilters.to}
                onChange={(value) => setCalcFilters((current) => ({ ...current, to: value }))}
                placeholder="缺省为当前时间"
                showClear
              />
            </label>
            <div className="toolbar-actions">
              <Button theme="solid" onClick={handleCalcSearch}>
                查询
              </Button>
              <Button onClick={handleCalcReset}>重置</Button>
            </div>
          </div>
          {calcQuery.isError ? (
            <Banner
              type="danger"
              description={`加载计算任务失败：${resolveApiError(calcQuery.error, '请稍后重试')}`}
              closeIcon={null}
            />
          ) : calc ? (
            <>
              {calc.degraded ? (
                <Banner
                  type="warning"
                  className="demo-notice"
                  description="flightplan 服务暂不可用，计算任务指标已降级为空。"
                  closeIcon={null}
                />
              ) : null}
              <div className="monitor-stats-grid">
                <div className="monitor-stat">
                  <span className="muted">排队中</span>
                  <strong>{calc.queued}</strong>
                </div>
                <div className="monitor-stat">
                  <span className="muted">运行中</span>
                  <strong>{calc.running}</strong>
                </div>
                <div className="monitor-stat">
                  <span className="muted">成功</span>
                  <strong>{calc.succeeded}</strong>
                </div>
                <div className="monitor-stat">
                  <span className="muted">失败</span>
                  <strong>{calc.failed}</strong>
                </div>
                <div className="monitor-stat">
                  <span className="muted">失败率</span>
                  <strong>{formatRatioAsPercent(calc.failureRate)}</strong>
                </div>
                <div className="monitor-stat">
                  <span className="muted">P95 耗时</span>
                  <strong>{formatDurationMs(calc.p95DurationMs)}</strong>
                </div>
              </div>
              <Text type="tertiary" size="small">
                统计区间：{formatUtc(calc.from)} – {formatUtc(calc.to)}
              </Text>
              <Title heading={6} style={{ marginTop: 16 }}>
                最近计算失败
              </Title>
              <Table
                columns={failureColumns}
                dataSource={calc.failures}
                rowKey={(record) =>
                  `${record?.occurredAt ?? ''}-${record?.planId ?? 'none'}-${record?.errorCode ?? ''}`
                }
                pagination={false}
                size="small"
                empty="该时间范围内没有计算失败记录"
              />
            </>
          ) : calcQuery.isLoading ? (
            <Spin />
          ) : null}
        </Card>

        <Card title="API 调用统计" className="monitor-section" bodyStyle={{ padding: 16 }}>
          <Text type="tertiary" size="small" style={{ display: 'block', marginBottom: 12 }}>
            当前以审计事件近似统计各租户/按日的 API 调用量；请求级计数将在后续迭代接入。
          </Text>
          <div className="toolbar">
            <label className="toolbar-field">
              开始时间（UTC，ISO 8601）
              <Input
                value={usageFilters.from}
                onChange={(value) => setUsageFilters((current) => ({ ...current, from: value }))}
                placeholder="缺省为结束时间前 7 天"
                showClear
              />
            </label>
            <label className="toolbar-field">
              结束时间（UTC，ISO 8601）
              <Input
                value={usageFilters.to}
                onChange={(value) => setUsageFilters((current) => ({ ...current, to: value }))}
                placeholder="缺省为当前时间"
                showClear
              />
            </label>
            <label className="toolbar-field">
              分组方式
              <Select
                value={usageFilters.groupBy}
                onChange={(value) =>
                  setUsageFilters((current) => ({
                    ...current,
                    groupBy: value as MonitorApiUsageGroupBy,
                  }))
                }
                style={{ width: '100%' }}
                optionList={[
                  { value: MonitorApiUsageGroupBy.TENANT, label: '按租户' },
                  { value: MonitorApiUsageGroupBy.DAY, label: '按日' },
                ]}
              />
            </label>
            <div className="toolbar-actions">
              <Button theme="solid" onClick={handleUsageSearch}>
                查询
              </Button>
              <Button onClick={handleUsageReset}>重置</Button>
            </div>
          </div>
          {usageQuery.isError ? (
            <Banner
              type="danger"
              description={`加载 API 调用统计失败：${resolveApiError(
                usageQuery.error,
                '请稍后重试',
              )}`}
              closeIcon={null}
            />
          ) : usage ? (
            <>
              <div className="monitor-usage-summary">
                <span>
                  统计区间：{formatUtc(usage.from)} – {formatUtc(usage.to)}
                </span>
                <span>
                  合计 <strong>{usage.total.toLocaleString('zh-CN')}</strong> 次
                </span>
              </div>
              <Table
                columns={usageColumns}
                dataSource={usage.items}
                rowKey="key"
                loading={usageQuery.isLoading}
                pagination={false}
                size="small"
                empty="该时间范围内暂无调用记录"
              />
            </>
          ) : usageQuery.isLoading ? (
            <Spin />
          ) : null}
        </Card>
      </Content>
    </Layout>
  );
}
