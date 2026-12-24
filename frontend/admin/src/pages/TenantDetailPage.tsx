import { useEffect, useState } from 'react';
import { useNavigate, useParams } from 'react-router-dom';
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
  getTenant,
  listSubscriptionPlans,
  listTenantMembers,
  updateTenant,
  updateTenantSubscription,
  type TeamMember,
  type UpdateTenantSubscriptionRequest,
} from '@aerotally/api-client';
import { useAuthStore } from '@/app/auth';
import { AdminHeader } from '@/components/AdminHeader';
import { resolveApiError } from '@/lib/api-error';
import { formatPriceCents, formatUtc } from '@/lib/format';

const { Content } = Layout;
const { Text } = Typography;

export function TenantDetailPage(): JSX.Element {
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const { id = '' } = useParams<{ id: string }>();
  const me = useAuthStore((state) => state.me);
  const canManage = me?.permissions.includes('tenant:manage') ?? false;

  const [renameVisible, setRenameVisible] = useState(false);
  const [nameDraft, setNameDraft] = useState('');
  const [renameError, setRenameError] = useState<string | null>(null);

  const [subVisible, setSubVisible] = useState(false);
  const [subPlanCode, setSubPlanCode] = useState('');
  const [subQuota, setSubQuota] = useState('');
  const [subEndsAt, setSubEndsAt] = useState('');
  const [subError, setSubError] = useState<string | null>(null);

  const tenantQuery = useQuery({
    queryKey: ['admin', 'tenants', 'detail', id],
    queryFn: () => getTenant(id),
    enabled: canManage && id.length > 0,
  });
  const membersQuery = useQuery({
    queryKey: ['admin', 'tenants', 'members', id],
    queryFn: () => listTenantMembers(id),
    enabled: canManage && id.length > 0,
  });
  const plansQuery = useQuery({
    queryKey: ['admin', 'plans'],
    queryFn: () => listSubscriptionPlans(),
    enabled: canManage,
  });

  const tenant = tenantQuery.data?.data;
  const members = membersQuery.data?.data.items ?? [];
  const activePlans = (plansQuery.data?.data.items ?? []).filter(
    (plan) => plan.status === 'ACTIVE',
  );

  useEffect(() => {
    if (tenant) {
      setNameDraft(tenant.name);
    }
  }, [tenant]);

  const refresh = () => {
    void queryClient.invalidateQueries({ queryKey: ['admin', 'tenants'] });
  };

  const renameMutation = useMutation({
    mutationFn: (name: string) => updateTenant(id, { name }),
    onSuccess: () => {
      Toast.success('租户信息已更新');
      setRenameVisible(false);
      refresh();
    },
    onError: (error) => setRenameError(resolveApiError(error, '更新租户失败')),
  });

  const statusMutation = useMutation({
    mutationFn: (next: 'ACTIVE' | 'SUSPENDED') => updateTenant(id, { status: next }),
    onSuccess: (_response, next) => {
      Toast.success(next === 'SUSPENDED' ? '租户已暂停' : '租户已恢复');
      refresh();
    },
    onError: (error) => Toast.error(resolveApiError(error, '更新租户状态失败')),
  });

  const subMutation = useMutation({
    mutationFn: (request: UpdateTenantSubscriptionRequest) => updateTenantSubscription(id, request),
    onSuccess: () => {
      Toast.success('租户订阅已更新');
      setSubVisible(false);
      refresh();
    },
    onError: (error) => setSubError(resolveApiError(error, '更新订阅失败')),
  });

  const openSubscriptionModal = () => {
    if (!tenant) return;
    setSubPlanCode(tenant.planCode ?? '');
    setSubQuota(
      tenant.quotaOverride !== null && tenant.quotaOverride !== undefined
        ? String(tenant.quotaOverride)
        : '',
    );
    setSubEndsAt(tenant.endsAt ?? '');
    setSubError(null);
    setSubVisible(true);
  };

  const handleSubscriptionSubmit = () => {
    setSubError(null);
    if (!subPlanCode) {
      setSubError('请选择套餐');
      return;
    }
    const request: UpdateTenantSubscriptionRequest = { planCode: subPlanCode };
    if (subQuota.trim() === '') {
      request.quotaOverride = null;
    } else {
      const quota = Number(subQuota.trim());
      if (!Number.isInteger(quota) || quota < 0) {
        setSubError('自定义配额必须为非负整数');
        return;
      }
      request.quotaOverride = quota;
    }
    if (subEndsAt.trim() !== '') {
      const time = Date.parse(subEndsAt.trim());
      if (Number.isNaN(time)) {
        setSubError('周期结束时间格式无效，请使用 ISO 8601（如 2027-01-31T23:59:59Z）');
        return;
      }
      request.endsAt = new Date(time).toISOString();
    }
    subMutation.mutate(request);
  };

  const memberColumns: ColumnProps<TeamMember>[] = [
    {
      title: '成员',
      dataIndex: 'displayName',
      width: 220,
      render: (_value, record) => (
        <span>
          <div>{record.displayName}</div>
          <Text type="tertiary" size="small">
            {record.email}
          </Text>
        </span>
      ),
    },
    { title: '角色', dataIndex: 'roleName', width: 140 },
    {
      title: '状态',
      dataIndex: 'status',
      width: 100,
      render: (value) =>
        value === 'DISABLED' ? <Tag color="red">已禁用</Tag> : <Tag color="green">正常</Tag>,
    },
    {
      title: '加入时间（UTC）',
      dataIndex: 'joinedAt',
      width: 190,
      render: (value) => formatUtc(value as string),
    },
  ];

  return (
    <Layout>
      <AdminHeader active="tenants" />
      <Content className="dashboard-content page-content">
        <Banner
          className="demo-notice"
          type="info"
          description="演示数据，非签派依据。租户详情支持修改名称、暂停/恢复租户、调整套餐与配额，并查看成员列表。"
          closeIcon={null}
        />
        {!canManage ? (
          <Banner
            type="warning"
            description="当前账号缺少 tenant:manage 权限，无法查看租户详情。"
            closeIcon={null}
          />
        ) : tenantQuery.isLoading ? (
          <Card loading />
        ) : tenantQuery.error ? (
          <Banner
            type="danger"
            description={resolveApiError(tenantQuery.error, '租户详情加载失败')}
            closeIcon={null}
          />
        ) : tenant ? (
          <div className="stack-gap">
            <div className="page-header" style={{ marginBottom: 0 }}>
              <div>
                <Button theme="borderless" size="small" onClick={() => navigate('/tenants')}>
                  ← 返回租户列表
                </Button>
                <h2>
                  {tenant.name}{' '}
                  {tenant.status === 'SUSPENDED' ? (
                    <Tag color="orange">已暂停</Tag>
                  ) : (
                    <Tag color="green">正常</Tag>
                  )}
                </h2>
                <div className="page-header-sub">
                  租户标识 <code>{tenant.code}</code> · 数据标识 <code>{tenant.id}</code>
                </div>
              </div>
              <span style={{ display: 'inline-flex', gap: 8 }}>
                <Button onClick={() => setRenameVisible(true)}>编辑名称</Button>
                <Button type="primary" theme="solid" onClick={openSubscriptionModal}>
                  调整订阅
                </Button>
                <Popconfirm
                  title={tenant.status === 'ACTIVE' ? '暂停该租户？' : '恢复该租户？'}
                  content={
                    tenant.status === 'ACTIVE'
                      ? '暂停后该租户成员将无法继续使用现有会话。'
                      : '恢复后租户成员可重新登录使用。'
                  }
                  onConfirm={() =>
                    statusMutation.mutate(tenant.status === 'ACTIVE' ? 'SUSPENDED' : 'ACTIVE')
                  }
                >
                  <Button
                    type={tenant.status === 'ACTIVE' ? 'danger' : 'primary'}
                    loading={statusMutation.isPending}
                  >
                    {tenant.status === 'ACTIVE' ? '暂停租户' : '恢复租户'}
                  </Button>
                </Popconfirm>
              </span>
            </div>

            <div className="tenant-detail-grid">
              <Card title="租户与套餐">
                <dl className="audit-detail-list" style={{ margin: 0 }}>
                  <dt>租户代码</dt>
                  <dd className="mono">{tenant.code}</dd>
                  <dt>当前套餐</dt>
                  <dd>
                    {tenant.planCode
                      ? `${tenant.planName ?? tenant.planCode}（${tenant.planCode}）`
                      : '未订阅'}
                  </dd>
                  <dt>月度配额</dt>
                  <dd>
                    {tenant.calcUsed} / {tenant.calcQuotaMonthly}（剩余 {tenant.remaining}）
                    {tenant.quotaOverride !== null && tenant.quotaOverride !== undefined ? (
                      <Tag size="small" color="purple" style={{ marginLeft: 8 }}>
                        自定义配额
                      </Tag>
                    ) : null}
                  </dd>
                  <dt>订阅周期</dt>
                  <dd>
                    {formatUtc(tenant.startsAt)} →{' '}
                    {tenant.endsAt ? formatUtc(tenant.endsAt) : '长期'}
                  </dd>
                  <dt>成员数</dt>
                  <dd>{tenant.memberCount}</dd>
                  <dt>创建时间</dt>
                  <dd>{formatUtc(tenant.createdAt)}</dd>
                </dl>
              </Card>
              <Card title="套餐权益">
                {tenant.planCode ? (
                  (() => {
                    const plan = (plansQuery.data?.data.items ?? []).find(
                      (item) => item.code === tenant.planCode,
                    );
                    if (!plan) {
                      return <Text type="tertiary">套餐目录加载中…</Text>;
                    }
                    const features = Object.entries(plan.features);
                    return (
                      <div style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
                        <Text>
                          {plan.name} · {formatPriceCents(plan.priceCents)} / 月 · 默认配额{' '}
                          {plan.calcQuotaMonthly}
                        </Text>
                        {plan.description ? <Text type="tertiary">{plan.description}</Text> : null}
                        <div style={{ display: 'flex', flexWrap: 'wrap', gap: 8 }}>
                          {features.length === 0 ? (
                            <Text type="tertiary">未配置功能开关</Text>
                          ) : (
                            features.map(([key, enabled]) => (
                              <Tag key={key} color={enabled ? 'green' : 'grey'}>
                                {key}: {enabled ? '启用' : '关闭'}
                              </Tag>
                            ))
                          )}
                        </div>
                      </div>
                    );
                  })()
                ) : (
                  <Text type="tertiary">该租户尚未订阅套餐，请调整订阅。</Text>
                )}
              </Card>
            </div>

            <Card title={`租户成员（${members.length}）`}>
              {membersQuery.error ? (
                <Banner
                  type="danger"
                  description={resolveApiError(membersQuery.error, '成员列表加载失败')}
                  closeIcon={null}
                  style={{ marginBottom: 12 }}
                />
              ) : null}
              <Table<TeamMember>
                rowKey="id"
                columns={memberColumns}
                dataSource={members}
                loading={membersQuery.isLoading || membersQuery.isFetching}
                empty="该租户暂无成员"
                pagination={false}
              />
            </Card>
          </div>
        ) : null}

        <Modal
          visible={renameVisible}
          title="编辑租户名称"
          width={460}
          confirmLoading={renameMutation.isPending}
          okText="保存"
          cancelText="取消"
          onCancel={() => {
            if (renameMutation.isPending) return;
            setRenameVisible(false);
            setRenameError(null);
          }}
          onOk={() => {
            setRenameError(null);
            if (!nameDraft.trim()) {
              setRenameError('租户名称不能为空');
              return;
            }
            renameMutation.mutate(nameDraft.trim());
          }}
        >
          {renameError ? (
            <Banner
              type="danger"
              description={renameError}
              closeIcon={null}
              style={{ marginBottom: 12 }}
            />
          ) : null}
          <div className="form-field">
            <label htmlFor="tenant-rename">租户名称</label>
            <Input id="tenant-rename" value={nameDraft} onChange={setNameDraft} maxLength={128} />
          </div>
        </Modal>

        <Modal
          visible={subVisible}
          title="调整租户订阅"
          width={520}
          confirmLoading={subMutation.isPending}
          okText="保存订阅"
          cancelText="取消"
          onCancel={() => {
            if (subMutation.isPending) return;
            setSubVisible(false);
            setSubError(null);
          }}
          onOk={handleSubscriptionSubmit}
        >
          {subError ? (
            <Banner
              type="danger"
              description={subError}
              closeIcon={null}
              style={{ marginBottom: 12 }}
            />
          ) : null}
          <div className="form-grid">
            <div className="form-field form-field-full">
              <label htmlFor="tenant-sub-plan">套餐</label>
              <Select
                id="tenant-sub-plan"
                value={subPlanCode || undefined}
                placeholder="选择生效中的套餐"
                style={{ width: '100%' }}
                optionList={activePlans.map((plan) => ({
                  value: plan.code,
                  label: `${plan.name}（${plan.code}）· 默认配额 ${plan.calcQuotaMonthly}`,
                }))}
                onChange={(value) => {
                  const next = String(value ?? '');
                  setSubPlanCode(next);
                }}
              />
            </div>
            <div className="form-field form-field-full">
              <label htmlFor="tenant-sub-quota">自定义月度配额（可选）</label>
              <Input
                id="tenant-sub-quota"
                value={subQuota}
                onChange={setSubQuota}
                placeholder="留空表示使用套餐默认配额"
                inputMode="numeric"
              />
              <span className="form-hint">
                填写非负整数覆盖套餐默认月度计算配额；留空会清除已有覆盖。
              </span>
            </div>
            <div className="form-field form-field-full">
              <label htmlFor="tenant-sub-ends">周期结束时间（可选，ISO 8601 UTC）</label>
              <Input
                id="tenant-sub-ends"
                value={subEndsAt}
                onChange={setSubEndsAt}
                placeholder="如 2027-01-31T23:59:59Z；留空保持原值"
              />
            </div>
          </div>
        </Modal>
      </Content>
    </Layout>
  );
}
