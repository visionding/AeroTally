import { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import {
  Banner,
  Button,
  Card,
  Input,
  Layout,
  SideSheet,
  Table,
  Tag,
  Toast,
  Typography,
} from '@douyinfe/semi-ui';
import type { ColumnProps } from '@douyinfe/semi-ui/lib/es/table/interface';
import {
  exportAuditLogs,
  getAuditLog,
  searchAuditLogs,
  type AuditLogEntry,
  type AuditLogSearchRequest,
} from '@aerotally/api-client';
import { useAuthStore } from '@/app/auth';
import { AdminHeader } from '@/components/AdminHeader';
import { resolveApiError } from '@/lib/api-error';

const { Content } = Layout;
const { Title, Text } = Typography;

interface FilterState {
  tenantId: string;
  actionPrefix: string;
  resourceType: string;
  actor: string;
  from: string;
  to: string;
  q: string;
}

const EMPTY_FILTERS: FilterState = {
  tenantId: '',
  actionPrefix: '',
  resourceType: '',
  actor: '',
  from: '',
  to: '',
  q: '',
};

function formatUtc(value?: string | null): string {
  if (!value) return '—';
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return value;
  return `${date.toLocaleString('zh-CN', {
    timeZone: 'UTC',
    hour12: false,
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit',
  })} UTC`;
}

function parseIso(value: string, label: string): string | null {
  const trimmed = value.trim();
  if (!trimmed) return null;
  const time = Date.parse(trimmed);
  if (Number.isNaN(time)) {
    Toast.error(`${label}格式无效，请使用 ISO 8601 时间（例如 2026-12-01T00:00:00Z）`);
    return null;
  }
  return new Date(time).toISOString();
}

function buildRequest(filters: FilterState, page: number, size: number): AuditLogSearchRequest | null {
  const from = parseIso(filters.from, '开始时间');
  if (filters.from.trim() && !from) return null;
  const to = parseIso(filters.to, '结束时间');
  if (filters.to.trim() && !to) return null;
  if (from && to && from > to) {
    Toast.error('开始时间不能晚于结束时间');
    return null;
  }
  const request: AuditLogSearchRequest = { page, size };
  if (filters.tenantId.trim()) request.tenantId = filters.tenantId.trim();
  if (filters.actionPrefix.trim()) request.actionPrefix = filters.actionPrefix.trim();
  if (filters.resourceType.trim()) request.resourceType = filters.resourceType.trim();
  if (filters.actor.trim()) request.actor = filters.actor.trim().toLowerCase();
  if (from) request.from = from;
  if (to) request.to = to;
  if (filters.q.trim()) request.q = filters.q.trim();
  return request;
}

async function extractExportError(error: unknown): Promise<string> {
  if (typeof error === 'object' && error !== null && 'response' in error) {
    const data = (error as { response?: { data?: unknown } }).response?.data;
    if (data instanceof Blob) {
      try {
        const parsed = JSON.parse(await data.text()) as { message?: string };
        if (parsed.message) return parsed.message;
      } catch {
        // Fall through to the generic resolver.
      }
    }
  }
  return resolveApiError(error, '导出审计日志失败，请稍后重试');
}

const columns: ColumnProps<AuditLogEntry>[] = [
  {
    title: '时间（UTC）',
    dataIndex: 'createdAt',
    width: 190,
    render: (value) => formatUtc(value as string),
  },
  {
    title: '租户',
    dataIndex: 'tenantName',
    width: 170,
    render: (_value, record) =>
      record.tenantName ? (
        <span>
          {record.tenantName}
          <Text type="tertiary" size="small" style={{ marginLeft: 6 }}>
            {record.tenantCode}
          </Text>
        </span>
      ) : (
        <Text type="tertiary">平台</Text>
      ),
  },
  {
    title: '操作人',
    dataIndex: 'actorEmail',
    width: 200,
    render: (_value, record) =>
      record.actorEmail ? (
        <span>
          {record.actorName ?? '—'}
          <div>
            <Text type="tertiary" size="small">
              {record.actorEmail}
            </Text>
          </div>
        </span>
      ) : (
        '—'
      ),
  },
  {
    title: '动作',
    dataIndex: 'action',
    width: 200,
    render: (value) => <code>{String(value)}</code>,
  },
  {
    title: '资源',
    dataIndex: 'resourceType',
    width: 170,
    render: (_value, record) =>
      record.resourceType ? (
        <code>
          {record.resourceType}
          {record.resourceId ? `#${record.resourceId}` : ''}
        </code>
      ) : (
        '—'
      ),
  },
  {
    title: '结果',
    dataIndex: 'result',
    width: 90,
    render: (value) =>
      value === 'FAILURE' ? (
        <Tag color="red">失败</Tag>
      ) : (
        <Tag color="green">成功</Tag>
      ),
  },
  {
    title: 'traceId',
    dataIndex: 'traceId',
    width: 170,
    render: (value) =>
      value ? (
        <Text ellipsis={{ showTooltip: true }} style={{ maxWidth: 150 }}>
          {String(value)}
        </Text>
      ) : (
        '—'
      ),
  },
];

export function AuditPage(): JSX.Element {
  const me = useAuthStore((state) => state.me);
  const canRead = me?.permissions.includes('audit:read') ?? false;

  const [filters, setFilters] = useState<FilterState>(EMPTY_FILTERS);
  const [applied, setApplied] = useState<FilterState>(EMPTY_FILTERS);
  const [page, setPage] = useState(1);
  const [size, setSize] = useState(20);
  const [selectedId, setSelectedId] = useState<string | null>(null);
  const [exporting, setExporting] = useState(false);

  const request = canRead ? buildRequest(applied, page, size) : null;
  const query = useQuery({
    queryKey: ['audit', 'search', applied, page, size],
    queryFn: () => searchAuditLogs(request ?? {}),
    enabled: canRead && request !== null,
  });
  const detailQuery = useQuery({
    queryKey: ['audit', 'detail', selectedId],
    queryFn: () => getAuditLog(selectedId as string),
    enabled: canRead && selectedId !== null,
  });

  const rows = query.data?.data?.items ?? [];
  const total = query.data?.data?.total ?? 0;
  const detail = detailQuery.data?.data;

  const updateFilter = (key: keyof FilterState, value: string) => {
    setFilters((current) => ({ ...current, [key]: value }));
  };

  const handleSearch = () => {
    const next = buildRequest(filters, 1, size);
    if (!next) return;
    setPage(1);
    setApplied({ ...filters });
  };

  const handleReset = () => {
    setFilters(EMPTY_FILTERS);
    setApplied(EMPTY_FILTERS);
    setPage(1);
  };

  const handleExport = async () => {
    const exportRequest = buildRequest(applied, 1, size);
    if (!exportRequest) return;
    setExporting(true);
    try {
      const blob = await exportAuditLogs(exportRequest);
      const url = URL.createObjectURL(blob);
      const anchor = document.createElement('a');
      anchor.href = url;
      anchor.download = `audit-logs-${new Date()
        .toISOString()
        .slice(0, 19)
        .replace(/[-:T]/g, '')}.csv`;
      document.body.appendChild(anchor);
      anchor.click();
      anchor.remove();
      URL.revokeObjectURL(url);
      Toast.success('审计日志已导出');
    } catch (error) {
      Toast.error(await extractExportError(error));
    } finally {
      setExporting(false);
    }
  };

  return (
    <Layout>
      <AdminHeader active="audit" />
      <Content className="dashboard-content audit-content">
        <Banner
          className="demo-notice"
          type="info"
          description="演示数据，非签派依据。审计日志支持按租户、动作前缀、操作人、时间范围与关键字检索，并导出为 UTF-8 CSV。"
          closeIcon={null}
        />
        {!canRead ? (
          <Banner
            type="warning"
            description="当前账号缺少 audit:read 权限，无法查看审计日志。"
            closeIcon={null}
          />
        ) : (
          <Card title="审计日志">
            <form
              className="audit-filters"
              onSubmit={(event) => {
                event.preventDefault();
                handleSearch();
              }}
            >
              <div className="audit-filter-field">
                <label htmlFor="audit-tenant">租户标识</label>
                <Input
                  id="audit-tenant"
                  value={filters.tenantId}
                  onChange={(value) => updateFilter('tenantId', value)}
                  placeholder="如 tn_1，留空为全部"
                />
              </div>
              <div className="audit-filter-field">
                <label htmlFor="audit-action-prefix">动作前缀</label>
                <Input
                  id="audit-action-prefix"
                  value={filters.actionPrefix}
                  onChange={(value) => updateFilter('actionPrefix', value)}
                  placeholder="如 login. 或 team."
                />
              </div>
              <div className="audit-filter-field">
                <label htmlFor="audit-resource-type">资源类型</label>
                <Input
                  id="audit-resource-type"
                  value={filters.resourceType}
                  onChange={(value) => updateFilter('resourceType', value)}
                  placeholder="如 user、team_invitation"
                />
              </div>
              <div className="audit-filter-field">
                <label htmlFor="audit-actor">操作人邮箱</label>
                <Input
                  id="audit-actor"
                  value={filters.actor}
                  onChange={(value) => updateFilter('actor', value)}
                  placeholder="精确匹配，如 admin@demo.aero"
                />
              </div>
              <div className="audit-filter-field">
                <label htmlFor="audit-from">开始时间（ISO 8601 UTC）</label>
                <Input
                  id="audit-from"
                  value={filters.from}
                  onChange={(value) => updateFilter('from', value)}
                  placeholder="2026-12-01T00:00:00Z"
                />
              </div>
              <div className="audit-filter-field">
                <label htmlFor="audit-to">结束时间（ISO 8601 UTC）</label>
                <Input
                  id="audit-to"
                  value={filters.to}
                  onChange={(value) => updateFilter('to', value)}
                  placeholder="2026-12-31T23:59:59Z"
                />
              </div>
              <div className="audit-filter-field audit-filter-wide">
                <label htmlFor="audit-q">关键字</label>
                <Input
                  id="audit-q"
                  value={filters.q}
                  onChange={(value) => updateFilter('q', value)}
                  placeholder="匹配动作、资源、traceId、操作人或详情文本"
                  maxLength={200}
                />
              </div>
              <div className="audit-filter-actions">
                <Button htmlType="submit" theme="solid" type="primary">
                  检索
                </Button>
                <Button htmlType="button" onClick={handleReset}>
                  重置
                </Button>
                <Button
                  htmlType="button"
                  loading={exporting}
                  disabled={!query.data || total === 0}
                  onClick={() => void handleExport()}
                >
                  导出 CSV
                </Button>
              </div>
            </form>

            {query.error ? (
              <Banner
                type="danger"
                description={resolveApiError(query.error, '审计日志加载失败，请稍后重试')}
                closeIcon={null}
                style={{ marginBottom: 12 }}
              />
            ) : null}

            <Table<AuditLogEntry>
              rowKey="id"
              columns={columns}
              dataSource={rows}
              loading={query.isLoading || query.isFetching}
              empty="暂无符合条件的审计日志"
              pagination={{
                currentPage: page,
                pageSize: size,
                total,
                onPageChange: (nextPage: number) => setPage(nextPage),
                onPageSizeChange: (nextSize: number) => {
                  setSize(nextSize);
                  setPage(1);
                },
              }}
              onRow={(record) => ({
                onClick: () => {
                  if (record) setSelectedId(record.id);
                },
                style: { cursor: 'pointer' },
              })}
            />
          </Card>
        )}

        <SideSheet
          visible={selectedId !== null}
          title="审计日志详情"
          width={560}
          onCancel={() => setSelectedId(null)}
        >
          {detailQuery.isLoading ? (
            <Text type="tertiary">加载中…</Text>
          ) : detailQuery.error ? (
            <Banner
              type="danger"
              description={resolveApiError(detailQuery.error, '审计日志详情加载失败')}
              closeIcon={null}
            />
          ) : detail ? (
            <div className="audit-detail">
              <Title heading={6} style={{ marginTop: 0 }}>
                {detail.action}
              </Title>
              <dl className="audit-detail-list">
                <dt>时间（UTC）</dt>
                <dd>{formatUtc(detail.createdAt)}</dd>
                <dt>结果</dt>
                <dd>{detail.result === 'FAILURE' ? '失败' : '成功'}</dd>
                <dt>租户</dt>
                <dd>
                  {detail.tenantName
                    ? `${detail.tenantName}（${detail.tenantCode ?? ''} / ${detail.tenantId ?? ''}）`
                    : '平台'}
                </dd>
                <dt>操作人</dt>
                <dd>
                  {detail.actorEmail
                    ? `${detail.actorName ?? '—'}（${detail.actorEmail} / ${detail.actorId ?? ''}）`
                    : '—'}
                </dd>
                <dt>资源</dt>
                <dd>
                  {detail.resourceType
                    ? `${detail.resourceType}${detail.resourceId ? `#${detail.resourceId}` : ''}`
                    : '—'}
                </dd>
                <dt>traceId</dt>
                <dd>
                  <code>{detail.traceId || '—'}</code>
                </dd>
              </dl>
              <Text strong>detail</Text>
              <pre className="audit-json">{JSON.stringify(detail.detail, null, 2)}</pre>
            </div>
          ) : null}
        </SideSheet>
      </Content>
    </Layout>
  );
}
