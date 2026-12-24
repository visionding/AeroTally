import { useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  Banner,
  Button,
  Card,
  Checkbox,
  Input,
  Layout,
  Modal,
  Select,
  Table,
  Tag,
  Toast,
  Typography,
} from '@douyinfe/semi-ui';
import type { ColumnProps } from '@douyinfe/semi-ui/lib/es/table/interface';
import {
  createSubscriptionPlan,
  listSubscriptionPlans,
  listSubscriptions,
  updateSubscriptionPlan,
  type CreateSubscriptionPlanRequest,
  type SubscriptionPlan,
  type SubscriptionRecord,
} from '@aerotally/api-client';
import { useAuthStore } from '@/app/auth';
import { AdminHeader } from '@/components/AdminHeader';
import { resolveApiError } from '@/lib/api-error';
import { formatPriceCents, formatUtc } from '@/lib/format';

const { Content } = Layout;
const { Text } = Typography;

const FEATURE_LABELS: Record<string, string> = {
  fleet: '机队管理',
  baselineData: '基础航行数据',
  apiKeys: 'API Key',
  webhooks: 'Webhook',
  auditLog: '审计日志',
  prioritySupport: '优先支持',
};

interface PlanFormState {
  code: string;
  name: string;
  description: string;
  priceCents: string;
  calcQuotaMonthly: string;
  status: 'ACTIVE' | 'INACTIVE';
  features: Record<string, boolean>;
}

const EMPTY_PLAN_FORM: PlanFormState = {
  code: '',
  name: '',
  description: '',
  priceCents: '0',
  calcQuotaMonthly: '100',
  status: 'ACTIVE',
  features: { fleet: true, baselineData: true },
};

export function SubscriptionPlansPage(): JSX.Element {
  const queryClient = useQueryClient();
  const me = useAuthStore((state) => state.me);
  const canManage = me?.permissions.includes('tenant:manage') ?? false;

  const [planModalVisible, setPlanModalVisible] = useState(false);
  const [editingPlanId, setEditingPlanId] = useState<string | null>(null);
  const [planForm, setPlanForm] = useState<PlanFormState>(EMPTY_PLAN_FORM);
  const [planError, setPlanError] = useState<string | null>(null);

  const [tenantFilterInput, setTenantFilterInput] = useState('');
  const [subStatusInput, setSubStatusInput] = useState<'' | 'ACTIVE' | 'EXPIRED'>('');
  const [subApplied, setSubApplied] = useState<{
    tenantId: string;
    status: '' | 'ACTIVE' | 'EXPIRED';
  }>({ tenantId: '', status: '' });
  const [subPage, setSubPage] = useState(1);
  const [subSize, setSubSize] = useState(20);

  const plansQuery = useQuery({
    queryKey: ['admin', 'plans'],
    queryFn: () => listSubscriptionPlans(),
    enabled: canManage,
  });
  const subscriptionsQuery = useQuery({
    queryKey: ['admin', 'subscriptions', subApplied, subPage, subSize],
    queryFn: () =>
      listSubscriptions({
        ...(subApplied.tenantId ? { tenantId: subApplied.tenantId } : {}),
        ...(subApplied.status ? { status: subApplied.status } : {}),
        page: subPage,
        size: subSize,
      }),
    enabled: canManage,
  });

  const refreshPlans = () => {
    void queryClient.invalidateQueries({ queryKey: ['admin', 'plans'] });
    void queryClient.invalidateQueries({ queryKey: ['admin', 'tenants'] });
    void queryClient.invalidateQueries({ queryKey: ['admin', 'subscriptions'] });
  };

  const savePlanMutation = useMutation({
    mutationFn: (form: PlanFormState) => {
      if (editingPlanId) {
        return updateSubscriptionPlan(editingPlanId, {
          name: form.name.trim(),
          description: form.description.trim(),
          priceCents: Number(form.priceCents),
          calcQuotaMonthly: Number(form.calcQuotaMonthly),
          features: form.features,
          status: form.status,
        });
      }
      const request: CreateSubscriptionPlanRequest = {
        code: form.code.trim().toLowerCase(),
        name: form.name.trim(),
        ...(form.description.trim() ? { description: form.description.trim() } : {}),
        priceCents: Number(form.priceCents),
        calcQuotaMonthly: Number(form.calcQuotaMonthly),
        features: form.features,
        status: form.status,
      };
      return createSubscriptionPlan(request);
    },
    onSuccess: () => {
      Toast.success(editingPlanId ? '套餐已更新' : '套餐已创建');
      setPlanModalVisible(false);
      setPlanError(null);
      refreshPlans();
    },
    onError: (error) => setPlanError(resolveApiError(error, '保存套餐失败')),
  });

  const openCreateModal = () => {
    setEditingPlanId(null);
    setPlanForm(EMPTY_PLAN_FORM);
    setPlanError(null);
    setPlanModalVisible(true);
  };

  const openEditModal = (plan: SubscriptionPlan) => {
    setEditingPlanId(plan.id);
    setPlanForm({
      code: plan.code,
      name: plan.name,
      description: plan.description ?? '',
      priceCents: String(plan.priceCents),
      calcQuotaMonthly: String(plan.calcQuotaMonthly),
      status: plan.status,
      features: { ...plan.features },
    });
    setPlanError(null);
    setPlanModalVisible(true);
  };

  const handleSavePlan = () => {
    setPlanError(null);
    if (!editingPlanId && !/^[a-z0-9-]{1,32}$/.test(planForm.code.trim().toLowerCase())) {
      setPlanError('套餐代码须为 1–32 位小写字母、数字或连字符');
      return;
    }
    if (!planForm.name.trim()) {
      setPlanError('套餐名称不能为空');
      return;
    }
    const price = Number(planForm.priceCents);
    if (!Number.isInteger(price) || price < 0) {
      setPlanError('价格（分）必须为非负整数');
      return;
    }
    const quota = Number(planForm.calcQuotaMonthly);
    if (!Number.isInteger(quota) || quota < 1) {
      setPlanError('月度计算配额必须为正整数');
      return;
    }
    if (planForm.description.trim().length > 500) {
      setPlanError('套餐描述不得超过 500 个字符');
      return;
    }
    savePlanMutation.mutate(planForm);
  };

  const handleSubscriptionSearch = () => {
    const tenantId = tenantFilterInput.trim();
    if (tenantId && !/^tn_[0-9]+$/.test(tenantId)) {
      Toast.error('租户标识格式应为 tn_ 加数字，例如 tn_1');
      return;
    }
    setSubApplied({ tenantId, status: subStatusInput });
    setSubPage(1);
  };

  const planColumns: ColumnProps<SubscriptionPlan>[] = [
    {
      title: '套餐',
      dataIndex: 'name',
      width: 180,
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
      title: '描述',
      dataIndex: 'description',
      render: (value) => (value ? <Text>{String(value)}</Text> : <Text type="tertiary">—</Text>),
    },
    {
      title: '月费',
      dataIndex: 'priceCents',
      width: 110,
      render: (value) => formatPriceCents(Number(value ?? 0)),
    },
    {
      title: '月度配额',
      dataIndex: 'calcQuotaMonthly',
      width: 110,
    },
    {
      title: '功能开关',
      dataIndex: 'features',
      width: 230,
      render: (_value, record) => {
        const enabled = Object.entries(record.features).filter(([, on]) => on);
        return enabled.length === 0 ? (
          <Text type="tertiary">—</Text>
        ) : (
          <span style={{ display: 'inline-flex', flexWrap: 'wrap', gap: 4 }}>
            {enabled.map(([key]) => (
              <Tag key={key} size="small">
                {FEATURE_LABELS[key] ?? key}
              </Tag>
            ))}
          </span>
        );
      },
    },
    {
      title: '状态',
      dataIndex: 'status',
      width: 90,
      render: (value) =>
        value === 'ACTIVE' ? <Tag color="green">生效中</Tag> : <Tag color="grey">已停用</Tag>,
    },
    {
      title: '操作',
      dataIndex: 'id',
      width: 90,
      fixed: 'right',
      render: (_value, record) => (
        <Button size="small" onClick={() => openEditModal(record)}>
          编辑
        </Button>
      ),
    },
  ];

  const subscriptionColumns: ColumnProps<SubscriptionRecord>[] = [
    {
      title: '租户',
      dataIndex: 'tenantName',
      width: 190,
      render: (_value, record) => (
        <span>
          <div>{record.tenantName}</div>
          <Text type="tertiary" size="small">
            {record.tenantCode} · {record.tenantId}
          </Text>
        </span>
      ),
    },
    {
      title: '套餐',
      dataIndex: 'planName',
      width: 150,
      render: (_value, record) => (
        <span>
          <div>{record.planName}</div>
          <Text type="tertiary" size="small">
            {record.planCode}
          </Text>
        </span>
      ),
    },
    {
      title: '状态',
      dataIndex: 'status',
      width: 90,
      render: (value) =>
        value === 'ACTIVE' ? <Tag color="green">生效中</Tag> : <Tag color="orange">已过期</Tag>,
    },
    {
      title: '用量 / 配额',
      dataIndex: 'calcUsed',
      width: 140,
      render: (_value, record) => `${record.calcUsed} / ${record.calcQuotaMonthly}`,
    },
    {
      title: '开始时间（UTC）',
      dataIndex: 'startsAt',
      width: 190,
      render: (value) => formatUtc(value as string),
    },
    {
      title: '结束时间（UTC）',
      dataIndex: 'endsAt',
      width: 190,
      render: (value) => (value ? formatUtc(value as string) : '长期'),
    },
  ];

  const plans = plansQuery.data?.data.items ?? [];
  const subscriptions = subscriptionsQuery.data?.data.items ?? [];
  const subscriptionTotal = subscriptionsQuery.data?.data.total ?? 0;
  const featureKeys = Array.from(
    new Set([...Object.keys(FEATURE_LABELS), ...Object.keys(planForm.features)]),
  );

  return (
    <Layout>
      <AdminHeader active="subscription-plans" />
      <Content className="dashboard-content page-content">
        <Banner
          className="demo-notice"
          type="info"
          description="演示数据，非签派依据。套餐目录与订阅记录用于平台运营配置；停用套餐不会影响已订阅租户的当前周期，但新租户与调整订阅时不可选择。"
          closeIcon={null}
        />
        {!canManage ? (
          <Banner
            type="warning"
            description="当前账号缺少 tenant:manage 权限，无法管理套餐与订阅。"
            closeIcon={null}
          />
        ) : (
          <div className="stack-gap">
            <Card
              title="订阅套餐"
              headerExtraContent={
                <Button theme="solid" type="primary" onClick={openCreateModal}>
                  新建套餐
                </Button>
              }
            >
              {plansQuery.error ? (
                <Banner
                  type="danger"
                  description={resolveApiError(plansQuery.error, '套餐列表加载失败')}
                  closeIcon={null}
                  style={{ marginBottom: 12 }}
                />
              ) : null}
              <Table<SubscriptionPlan>
                rowKey="id"
                columns={planColumns}
                dataSource={plans}
                loading={plansQuery.isLoading || plansQuery.isFetching}
                empty="暂无套餐"
                pagination={false}
                scroll={{ x: 1040 }}
              />
            </Card>

            <Card title="订阅记录">
              <div className="toolbar">
                <div className="toolbar-field">
                  <label htmlFor="sub-tenant">租户标识</label>
                  <Input
                    id="sub-tenant"
                    value={tenantFilterInput}
                    onChange={setTenantFilterInput}
                    placeholder="如 tn_1，留空为全部"
                    onEnterPress={handleSubscriptionSearch}
                  />
                </div>
                <div className="toolbar-field">
                  <label htmlFor="sub-status">状态</label>
                  <Select
                    id="sub-status"
                    value={subStatusInput}
                    style={{ width: 150 }}
                    optionList={[
                      { value: '', label: '全部' },
                      { value: 'ACTIVE', label: '生效中' },
                      { value: 'EXPIRED', label: '已过期' },
                    ]}
                    onChange={(value) => setSubStatusInput(value as '' | 'ACTIVE' | 'EXPIRED')}
                  />
                </div>
                <div className="toolbar-actions">
                  <Button theme="solid" type="primary" onClick={handleSubscriptionSearch}>
                    查询
                  </Button>
                  <Button
                    onClick={() => {
                      setTenantFilterInput('');
                      setSubStatusInput('');
                      setSubApplied({ tenantId: '', status: '' });
                      setSubPage(1);
                    }}
                  >
                    重置
                  </Button>
                </div>
              </div>
              {subscriptionsQuery.error ? (
                <Banner
                  type="danger"
                  description={resolveApiError(subscriptionsQuery.error, '订阅记录加载失败')}
                  closeIcon={null}
                  style={{ marginBottom: 12 }}
                />
              ) : null}
              <Table<SubscriptionRecord>
                rowKey="tenantId"
                columns={subscriptionColumns}
                dataSource={subscriptions}
                loading={subscriptionsQuery.isLoading || subscriptionsQuery.isFetching}
                empty="暂无符合条件的订阅记录"
                scroll={{ x: 1000 }}
                pagination={{
                  currentPage: subPage,
                  pageSize: subSize,
                  total: subscriptionTotal,
                  onPageChange: (nextPage: number) => setSubPage(nextPage),
                  onPageSizeChange: (nextSize: number) => {
                    setSubSize(nextSize);
                    setSubPage(1);
                  },
                }}
              />
            </Card>
          </div>
        )}

        <Modal
          visible={planModalVisible}
          title={editingPlanId ? '编辑套餐' : '新建套餐'}
          width={620}
          confirmLoading={savePlanMutation.isPending}
          okText={editingPlanId ? '保存修改' : '创建套餐'}
          cancelText="取消"
          onCancel={() => {
            if (savePlanMutation.isPending) return;
            setPlanModalVisible(false);
            setPlanError(null);
          }}
          onOk={handleSavePlan}
        >
          {planError ? (
            <Banner
              type="danger"
              description={planError}
              closeIcon={null}
              style={{ marginBottom: 12 }}
            />
          ) : null}
          <div className="form-grid">
            <div className="form-field">
              <label htmlFor="plan-code">套餐代码</label>
              <Input
                id="plan-code"
                value={planForm.code}
                disabled={editingPlanId !== null}
                onChange={(value) =>
                  setPlanForm((current) => ({ ...current, code: value.toLowerCase() }))
                }
                placeholder="如 team"
                maxLength={32}
              />
              {editingPlanId ? <span className="form-hint">套餐代码创建后不可修改。</span> : null}
            </div>
            <div className="form-field">
              <label htmlFor="plan-name">套餐名称</label>
              <Input
                id="plan-name"
                value={planForm.name}
                onChange={(value) => setPlanForm((current) => ({ ...current, name: value }))}
                placeholder="如 团队版"
                maxLength={128}
              />
            </div>
            <div className="form-field form-field-full">
              <label htmlFor="plan-description">套餐描述</label>
              <Input
                id="plan-description"
                value={planForm.description}
                onChange={(value) => setPlanForm((current) => ({ ...current, description: value }))}
                placeholder="用于 SaaS 套餐页展示，可留空"
                maxLength={500}
              />
            </div>
            <div className="form-field">
              <label htmlFor="plan-price">月费（分）</label>
              <Input
                id="plan-price"
                value={planForm.priceCents}
                onChange={(value) => setPlanForm((current) => ({ ...current, priceCents: value }))}
                inputMode="numeric"
                placeholder="29900"
              />
              <span className="form-hint">
                演示价格，仅用于订单展示：{formatPriceCents(Number(planForm.priceCents) || 0)}
              </span>
            </div>
            <div className="form-field">
              <label htmlFor="plan-quota">月度计算配额</label>
              <Input
                id="plan-quota"
                value={planForm.calcQuotaMonthly}
                onChange={(value) =>
                  setPlanForm((current) => ({ ...current, calcQuotaMonthly: value }))
                }
                inputMode="numeric"
                placeholder="1000"
              />
              <span className="form-hint">每个自然月可执行的飞行计划计算次数。</span>
            </div>
            <div className="form-field form-field-full">
              <label htmlFor="plan-status">状态</label>
              <Select
                id="plan-status"
                value={planForm.status}
                style={{ width: '100%' }}
                optionList={[
                  { value: 'ACTIVE', label: '生效中（租户可选）' },
                  { value: 'INACTIVE', label: '已停用（仅平台可见）' },
                ]}
                onChange={(value) =>
                  setPlanForm((current) => ({
                    ...current,
                    status: value as 'ACTIVE' | 'INACTIVE',
                  }))
                }
              />
            </div>
            <div className="form-field form-field-full">
              <label>功能开关</label>
              <div className="feature-grid">
                {featureKeys.map((key) => (
                  <Checkbox
                    key={key}
                    checked={Boolean(planForm.features[key])}
                    onChange={(event) =>
                      setPlanForm((current) => ({
                        ...current,
                        features: {
                          ...current.features,
                          [key]: Boolean(event.target.checked),
                        },
                      }))
                    }
                  >
                    {FEATURE_LABELS[key] ?? key}
                  </Checkbox>
                ))}
              </div>
            </div>
          </div>
        </Modal>
      </Content>
    </Layout>
  );
}
