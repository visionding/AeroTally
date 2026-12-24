import { useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  Banner,
  Button,
  Card,
  Input,
  Layout,
  Modal,
  Popconfirm,
  Select,
  Table,
  Tag,
  Toast,
  Typography,
} from '@douyinfe/semi-ui';
import type { ColumnProps } from '@douyinfe/semi-ui/lib/es/table/interface';
import {
  createTenant,
  listSubscriptionPlans,
  listTenants,
  updateTenant,
  type AdminTenant,
  type CreateTenantRequest,
} from '@aerotally/api-client';
import { useAuthStore } from '@/app/auth';
import { AdminHeader } from '@/components/AdminHeader';
import { resolveApiError } from '@/lib/api-error';
import { copyText, formatPriceCents, formatUtc } from '@/lib/format';

const { Content } = Layout;
const { Title, Text } = Typography;

interface CreateFormState {
  code: string;
  name: string;
  planCode: string;
  adminEmail: string;
  adminDisplayName: string;
}

const EMPTY_FORM: CreateFormState = {
  code: '',
  name: '',
  planCode: '',
  adminEmail: '',
  adminDisplayName: '',
};

export function TenantsPage(): JSX.Element {
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const me = useAuthStore((state) => state.me);
  const canManage = me?.permissions.includes('tenant:manage') ?? false;

  const [qInput, setQInput] = useState('');
  const [status, setStatus] = useState<'ALL' | 'ACTIVE' | 'SUSPENDED'>('ALL');
  const [planCode, setPlanCode] = useState('');
  const [applied, setApplied] = useState({
    q: '',
    status: 'ALL' as 'ALL' | 'ACTIVE' | 'SUSPENDED',
    planCode: '',
  });
  const [page, setPage] = useState(1);
  const [size, setSize] = useState(20);

  const [createVisible, setCreateVisible] = useState(false);
  const [form, setForm] = useState<CreateFormState>(EMPTY_FORM);
  const [formError, setFormError] = useState<string | null>(null);
  const [secretVisible, setSecretVisible] = useState(false);
  const [issued, setIssued] = useState<{ title: string; email: string; password: string } | null>(
    null,
  );

  const plansQuery = useQuery({
    queryKey: ['admin', 'plans'],
    queryFn: () => listSubscriptionPlans(),
    enabled: canManage,
  });
  const plans = plansQuery.data?.data.items ?? [];
  const activePlans = plans.filter((plan) => plan.status === 'ACTIVE');

  const query = useQuery({
    queryKey: ['admin', 'tenants', applied, page, size],
    queryFn: () =>
      listTenants({
        ...(applied.q ? { q: applied.q } : {}),
        status: applied.status,
        ...(applied.planCode ? { planCode: applied.planCode } : {}),
        page,
        size,
      }),
    enabled: canManage,
  });

  const refreshAdminQueries = () => {
    void queryClient.invalidateQueries({ queryKey: ['admin', 'tenants'] });
    void queryClient.invalidateQueries({ queryKey: ['admin', 'plans'] });
  };

  const createMutation = useMutation({
    mutationFn: (request: CreateTenantRequest) => createTenant(request),
    onSuccess: (response) => {
      const data = response.data;
      setCreateVisible(false);
      setForm(EMPTY_FORM);
      setFormError(null);
      setIssued({
        title: '租户已创建',
        email: form.adminEmail.trim().toLowerCase(),
        password: data.initialPassword,
      });
      setSecretVisible(true);
      setPage(1);
      refreshAdminQueries();
    },
    onError: (error) => setFormError(resolveApiError(error, '创建租户失败')),
  });

  const statusMutation = useMutation({
    mutationFn: ({ id, next }: { id: string; next: 'ACTIVE' | 'SUSPENDED' }) =>
      updateTenant(id, { status: next }),
    onSuccess: (_response, variables) => {
      Toast.success(variables.next === 'SUSPENDED' ? '租户已暂停，成员会话将被撤销' : '租户已恢复');
      refreshAdminQueries();
    },
    onError: (error) => Toast.error(resolveApiError(error, '更新租户状态失败')),
  });

  const handleSearch = () => {
    setApplied({ q: qInput.trim(), status, planCode: planCode.trim().toLowerCase() });
    setPage(1);
  };

  const handleIssue = async () => {
    if (!issued) return;
    const ok = await copyText(issued.password);
    Toast.success(ok ? '初始密码已复制' : '复制失败，请手动记录初始密码');
  };

  const columns: ColumnProps<AdminTenant>[] = [
    {
      title: '租户',
      dataIndex: 'name',
      width: 200,
      render: (_value, record) => (
        <span>
          <div>{record.name}</div>
          <Text type="tertiary" size="small">
            {record.code}
          </Text>
        </span>
      ),
    },
    {
      title: '状态',
      dataIndex: 'status',
      width: 90,
      render: (value) =>
        value === 'SUSPENDED' ? <Tag color="orange">已暂停</Tag> : <Tag color="green">正常</Tag>,
    },
    {
      title: '套餐',
      dataIndex: 'planName',
      width: 160,
      render: (_value, record) =>
        record.planCode ? (
          <span>
            <div>{record.planName ?? record.planCode}</div>
            <Text type="tertiary" size="small">
              {record.planCode}
            </Text>
          </span>
        ) : (
          <Text type="tertiary">未订阅</Text>
        ),
    },
    {
      title: '月度配额',
      dataIndex: 'calcQuotaMonthly',
      width: 150,
      render: (_value, record) => (
        <span>
          {record.calcUsed} / {record.calcQuotaMonthly}
          {record.quotaOverride !== null && record.quotaOverride !== undefined ? (
            <div>
              <Tag size="small" color="purple">
                自定义配额
              </Tag>
            </div>
          ) : null}
        </span>
      ),
    },
    {
      title: '成员数',
      dataIndex: 'memberCount',
      width: 80,
    },
    {
      title: '周期结束（UTC）',
      dataIndex: 'endsAt',
      width: 190,
      render: (value) => formatUtc(value as string | null | undefined),
    },
    {
      title: '创建时间（UTC）',
      dataIndex: 'createdAt',
      width: 190,
      render: (value) => formatUtc(value as string),
    },
    {
      title: '操作',
      dataIndex: 'id',
      width: 200,
      fixed: 'right',
      render: (_value, record) => (
        <span style={{ display: 'inline-flex', gap: 8 }}>
          <Button size="small" onClick={() => navigate(`/tenants/${record.id}`)}>
            查看
          </Button>
          <Popconfirm
            title={record.status === 'ACTIVE' ? '暂停该租户？' : '恢复该租户？'}
            content={
              record.status === 'ACTIVE'
                ? '暂停后该租户成员将无法继续使用现有会话。'
                : '恢复后租户成员可重新登录使用。'
            }
            onConfirm={() =>
              statusMutation.mutate({
                id: record.id,
                next: record.status === 'ACTIVE' ? 'SUSPENDED' : 'ACTIVE',
              })
            }
          >
            <Button
              size="small"
              type={record.status === 'ACTIVE' ? 'danger' : 'primary'}
              loading={statusMutation.isPending && statusMutation.variables?.id === record.id}
            >
              {record.status === 'ACTIVE' ? '暂停' : '恢复'}
            </Button>
          </Popconfirm>
        </span>
      ),
    },
  ];

  const rows = query.data?.data.items ?? [];
  const total = query.data?.data.total ?? 0;

  return (
    <Layout>
      <AdminHeader active="tenants" />
      <Content className="dashboard-content page-content">
        <Banner
          className="demo-notice"
          type="info"
          description="演示数据，非签派依据。租户管理用于开通与暂停租户、分配套餐及调整配额；新租户的初始管理员密码仅在创建成功时显示一次。"
          closeIcon={null}
        />
        {!canManage ? (
          <Banner
            type="warning"
            description="当前账号缺少 tenant:manage 权限，无法管理租户。"
            closeIcon={null}
          />
        ) : (
          <Card
            title="租户列表"
            headerExtraContent={
              <Button theme="solid" type="primary" onClick={() => setCreateVisible(true)}>
                新建租户
              </Button>
            }
          >
            <div className="toolbar">
              <div className="toolbar-field" style={{ flex: 1, minWidth: 220 }}>
                <label htmlFor="tenant-q">名称或代码</label>
                <Input
                  id="tenant-q"
                  value={qInput}
                  onChange={setQInput}
                  placeholder="搜索租户名称或代码"
                  onEnterPress={handleSearch}
                />
              </div>
              <div className="toolbar-field">
                <label htmlFor="tenant-status">状态</label>
                <Select
                  id="tenant-status"
                  value={status}
                  style={{ width: 140 }}
                  optionList={[
                    { value: 'ALL', label: '全部' },
                    { value: 'ACTIVE', label: '正常' },
                    { value: 'SUSPENDED', label: '已暂停' },
                  ]}
                  onChange={(value) => setStatus(value as 'ALL' | 'ACTIVE' | 'SUSPENDED')}
                />
              </div>
              <div className="toolbar-field">
                <label htmlFor="tenant-plan">套餐</label>
                <Select
                  id="tenant-plan"
                  value={planCode || undefined}
                  placeholder="全部套餐"
                  showClear
                  style={{ width: 160 }}
                  optionList={plans.map((plan) => ({
                    value: plan.code,
                    label: `${plan.name}（${plan.code}）`,
                  }))}
                  onChange={(value) => setPlanCode(value ? String(value) : '')}
                />
              </div>
              <div className="toolbar-actions">
                <Button theme="solid" type="primary" onClick={handleSearch}>
                  查询
                </Button>
                <Button
                  onClick={() => {
                    setQInput('');
                    setStatus('ALL');
                    setPlanCode('');
                    setApplied({ q: '', status: 'ALL', planCode: '' });
                    setPage(1);
                  }}
                >
                  重置
                </Button>
              </div>
            </div>

            {query.error ? (
              <Banner
                type="danger"
                description={resolveApiError(query.error, '租户列表加载失败')}
                closeIcon={null}
                style={{ marginBottom: 12 }}
              />
            ) : null}

            <Table<AdminTenant>
              rowKey="id"
              columns={columns}
              dataSource={rows}
              loading={query.isLoading || query.isFetching}
              empty="暂无符合条件的租户"
              scroll={{ x: 1140 }}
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
            />
          </Card>
        )}

        <Modal
          visible={createVisible}
          title="新建租户"
          width={620}
          confirmLoading={createMutation.isPending}
          okText="创建租户"
          cancelText="取消"
          onCancel={() => {
            if (createMutation.isPending) return;
            setCreateVisible(false);
            setFormError(null);
          }}
          onOk={() => {
            setFormError(null);
            if (!form.code.trim() || !form.name.trim()) {
              setFormError('请填写租户代码与名称');
              return;
            }
            if (!form.planCode) {
              setFormError('请选择初始套餐');
              return;
            }
            if (!form.adminEmail.trim() || !form.adminDisplayName.trim()) {
              setFormError('请填写初始管理员邮箱与姓名');
              return;
            }
            createMutation.mutate({
              code: form.code.trim().toLowerCase(),
              name: form.name.trim(),
              planCode: form.planCode,
              adminEmail: form.adminEmail.trim().toLowerCase(),
              adminDisplayName: form.adminDisplayName.trim(),
            });
          }}
        >
          {formError ? (
            <Banner
              type="danger"
              description={formError}
              closeIcon={null}
              style={{ marginBottom: 12 }}
            />
          ) : null}
          <div className="form-grid">
            <div className="form-field">
              <label htmlFor="create-tenant-code">租户代码</label>
              <Input
                id="create-tenant-code"
                value={form.code}
                onChange={(value) => setForm((current) => ({ ...current, code: value }))}
                placeholder="如 skyline（小写字母、数字、连字符）"
                maxLength={32}
              />
            </div>
            <div className="form-field">
              <label htmlFor="create-tenant-name">租户名称</label>
              <Input
                id="create-tenant-name"
                value={form.name}
                onChange={(value) => setForm((current) => ({ ...current, name: value }))}
                placeholder="如 天际航空"
                maxLength={128}
              />
            </div>
            <div className="form-field form-field-full">
              <label htmlFor="create-tenant-plan">初始套餐</label>
              <Select
                id="create-tenant-plan"
                value={form.planCode || undefined}
                placeholder="选择生效中的套餐"
                style={{ width: '100%' }}
                optionList={activePlans.map((plan) => ({
                  value: plan.code,
                  label: `${plan.name}（${plan.code}）· ${formatPriceCents(plan.priceCents)} / 月 · 配额 ${plan.calcQuotaMonthly}`,
                }))}
                onChange={(value) =>
                  setForm((current) => ({ ...current, planCode: String(value ?? '') }))
                }
              />
            </div>
            <div className="form-field">
              <label htmlFor="create-tenant-admin-email">管理员邮箱</label>
              <Input
                id="create-tenant-admin-email"
                value={form.adminEmail}
                onChange={(value) => setForm((current) => ({ ...current, adminEmail: value }))}
                placeholder="admin@skyline.aero"
              />
            </div>
            <div className="form-field">
              <label htmlFor="create-tenant-admin-name">管理员姓名</label>
              <Input
                id="create-tenant-admin-name"
                value={form.adminDisplayName}
                onChange={(value) =>
                  setForm((current) => ({ ...current, adminDisplayName: value }))
                }
                placeholder="初始租户管理员"
                maxLength={100}
              />
            </div>
          </div>
          <Text type="tertiary" size="small" style={{ display: 'block', marginTop: 12 }}>
            创建后将生成一次性初始密码，用于管理员首次登录。
          </Text>
        </Modal>

        <Modal
          visible={secretVisible}
          title={issued?.title ?? '创建成功'}
          width={520}
          onCancel={() => setSecretVisible(false)}
          footer={
            <div style={{ display: 'flex', justifyContent: 'flex-end', gap: 8 }}>
              <Button onClick={() => void handleIssue()}>复制初始密码</Button>
              <Button theme="solid" type="primary" onClick={() => setSecretVisible(false)}>
                我已记录
              </Button>
            </div>
          }
        >
          <Title heading={6} style={{ marginTop: 0 }}>
            初始管理员密码（仅显示一次）
          </Title>
          <Text type="tertiary" size="small">
            管理员账号：{issued?.email}
          </Text>
          <div className="secret-box" style={{ marginTop: 12 }}>
            <span className="secret-value">{issued?.password}</span>
            <Text type="warning" size="small">
              请立即通过安全渠道转交管理员；关闭本窗口后无法再次查看。
            </Text>
          </div>
        </Modal>
      </Content>
    </Layout>
  );
}
