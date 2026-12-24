import { useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  Banner,
  Button,
  Checkbox,
  Input,
  Layout,
  Modal,
  Table,
  Tabs,
  Tag,
  Toast,
  Typography,
} from '@douyinfe/semi-ui';
import type { ColumnProps } from '@douyinfe/semi-ui/lib/es/table/interface';
import {
  createAircraftType,
  createFuelPolicy,
  listAircraftTypes,
  listFuelPolicies,
  updateAircraftType,
  updateFuelPolicy,
  type navdataModels,
} from '@aerotally/api-client';
import { useAuthStore } from '@/app/auth';
import { AdminHeader } from '@/components/AdminHeader';
import { resolveApiError } from '@/lib/api-error';

type AircraftType = navdataModels.AircraftType;
type AircraftTypeUpsertRequest = navdataModels.AircraftTypeUpsertRequest;
type FuelPolicy = navdataModels.FuelPolicy;
type FuelPolicyUpsertRequest = navdataModels.FuelPolicyUpsertRequest;

const { Content } = Layout;
const { Text } = Typography;

function parseNumber(value: string, label: string): number {
  const parsed = Number(value.trim());
  if (!value.trim() || !Number.isFinite(parsed)) {
    throw new Error(`${label}必须为有效数字`);
  }
  return parsed;
}

function parseInteger(value: string, label: string): number {
  const parsed = parseNumber(value, label);
  if (!Number.isInteger(parsed)) {
    throw new Error(`${label}必须为整数`);
  }
  return parsed;
}

/* --------------------------------- 机型模板 -------------------------------- */

interface AircraftFormState {
  icaoCode: string;
  name: string;
  category: string;
  tasKt: string;
  fuelFlowKgH: string;
  mtowKg: string;
  mlwKg: string;
  mzfwKg: string;
  dowKg: string;
  maxFuelKg: string;
  runwayLenM: string;
}

const EMPTY_AIRCRAFT_FORM: AircraftFormState = {
  icaoCode: '',
  name: '',
  category: 'NARROW_BODY',
  tasKt: '',
  fuelFlowKgH: '',
  mtowKg: '',
  mlwKg: '',
  mzfwKg: '',
  dowKg: '',
  maxFuelKg: '',
  runwayLenM: '',
};

function aircraftToForm(item: AircraftType): AircraftFormState {
  return {
    icaoCode: item.icaoCode,
    name: item.name,
    category: item.category,
    tasKt: String(item.tasKt),
    fuelFlowKgH: String(item.fuelFlowKgH),
    mtowKg: String(item.mtowKg),
    mlwKg: String(item.mlwKg),
    mzfwKg: String(item.mzfwKg),
    dowKg: String(item.dowKg),
    maxFuelKg: String(item.maxFuelKg),
    runwayLenM: String(item.runwayLenM),
  };
}

function AircraftTypesTab(): JSX.Element {
  const queryClient = useQueryClient();
  const [modalVisible, setModalVisible] = useState(false);
  const [editingId, setEditingId] = useState<string | null>(null);
  const [form, setForm] = useState<AircraftFormState>(EMPTY_AIRCRAFT_FORM);
  const [formError, setFormError] = useState<string | null>(null);

  const query = useQuery({
    queryKey: ['navdata', 'aircraft-types'],
    queryFn: () => listAircraftTypes(),
  });

  const saveMutation = useMutation({
    mutationFn: ({ id, request }: { id: string | null; request: AircraftTypeUpsertRequest }) =>
      id ? updateAircraftType(id, request) : createAircraftType(request),
    onSuccess: () => {
      Toast.success(editingId ? '机型模板已更新' : '机型模板已创建');
      setModalVisible(false);
      setFormError(null);
      void queryClient.invalidateQueries({ queryKey: ['navdata', 'aircraft-types'] });
      void queryClient.invalidateQueries({ queryKey: ['navdata', 'cycles'] });
    },
    onError: (error) => setFormError(resolveApiError(error, '保存机型模板失败')),
  });

  const openCreate = () => {
    setEditingId(null);
    setForm(EMPTY_AIRCRAFT_FORM);
    setFormError(null);
    setModalVisible(true);
  };

  const openEdit = (item: AircraftType) => {
    setEditingId(item.id);
    setForm(aircraftToForm(item));
    setFormError(null);
    setModalVisible(true);
  };

  const updateField = (field: keyof AircraftFormState, value: string) => {
    setForm((current) => ({ ...current, [field]: value }));
  };

  const handleSave = () => {
    setFormError(null);
    try {
      const request: AircraftTypeUpsertRequest = {
        icaoCode: form.icaoCode.trim().toUpperCase(),
        name: form.name.trim(),
        category: form.category.trim().toUpperCase(),
        tasKt: parseNumber(form.tasKt, '巡航真空速'),
        fuelFlowKgH: parseNumber(form.fuelFlowKgH, '燃油流量'),
        mtowKg: parseInteger(form.mtowKg, '最大起飞重量'),
        mlwKg: parseInteger(form.mlwKg, '最大着陆重量'),
        mzfwKg: parseInteger(form.mzfwKg, '最大无油重量'),
        dowKg: parseInteger(form.dowKg, '使用空重'),
        maxFuelKg: parseInteger(form.maxFuelKg, '最大燃油量'),
        runwayLenM: parseInteger(form.runwayLenM, '所需跑道长度'),
      };
      if (!/^[A-Z0-9]{2,8}$/.test(request.icaoCode)) {
        throw new Error('机型代码必须为 2–8 位大写字母或数字');
      }
      if (!request.name || !request.category) {
        throw new Error('请填写机型名称与类别');
      }
      saveMutation.mutate({ id: editingId, request });
    } catch (error) {
      setFormError(error instanceof Error ? error.message : '表单校验失败');
    }
  };

  const columns: ColumnProps<AircraftType>[] = [
    {
      title: '代码',
      dataIndex: 'icaoCode',
      width: 90,
      fixed: 'left',
      render: (value) => <span className="mono">{String(value)}</span>,
    },
    {
      title: '名称',
      dataIndex: 'name',
      width: 190,
    },
    {
      title: '类别',
      dataIndex: 'category',
      width: 130,
    },
    {
      title: '真空速（kt）',
      dataIndex: 'tasKt',
      width: 110,
    },
    {
      title: '燃油流量（kg/h）',
      dataIndex: 'fuelFlowKgH',
      width: 130,
    },
    {
      title: 'MTOW（kg）',
      dataIndex: 'mtowKg',
      width: 110,
      render: (value) => Number(value).toLocaleString('zh-CN'),
    },
    {
      title: 'MLW（kg）',
      dataIndex: 'mlwKg',
      width: 110,
      render: (value) => Number(value).toLocaleString('zh-CN'),
    },
    {
      title: 'MZFW（kg）',
      dataIndex: 'mzfwKg',
      width: 110,
      render: (value) => Number(value).toLocaleString('zh-CN'),
    },
    {
      title: 'DOW（kg）',
      dataIndex: 'dowKg',
      width: 110,
      render: (value) => Number(value).toLocaleString('zh-CN'),
    },
    {
      title: '最大燃油（kg）',
      dataIndex: 'maxFuelKg',
      width: 120,
      render: (value) => Number(value).toLocaleString('zh-CN'),
    },
    {
      title: '所需跑道（m）',
      dataIndex: 'runwayLenM',
      width: 120,
    },
    {
      title: '操作',
      dataIndex: 'id',
      width: 90,
      fixed: 'right',
      render: (_value, record) => (
        <Button size="small" onClick={() => openEdit(record)}>
          编辑
        </Button>
      ),
    },
  ];

  const rows = query.data?.data.items ?? [];

  return (
    <div className="stack-gap">
      <div
        style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: 12 }}
      >
        <Text type="tertiary" size="small">
          机型模板为全局参考数据，供 SaaS 机队与飞行计划计算引用；修改后新计算会读取最新性能参数。
        </Text>
        <Button theme="solid" type="primary" onClick={openCreate}>
          新建机型
        </Button>
      </div>

      {query.error ? (
        <Banner
          type="danger"
          description={resolveApiError(query.error, '机型模板加载失败')}
          closeIcon={null}
        />
      ) : null}

      <Table<AircraftType>
        rowKey="id"
        columns={columns}
        dataSource={rows}
        loading={query.isLoading || query.isFetching}
        empty="暂无机型模板"
        scroll={{ x: 1400 }}
        pagination={false}
      />

      <Modal
        visible={modalVisible}
        title={editingId ? `编辑机型模板 ${editingId}` : '新建机型模板'}
        width={760}
        confirmLoading={saveMutation.isPending}
        okText="保存"
        cancelText="取消"
        onCancel={() => {
          if (saveMutation.isPending) return;
          setModalVisible(false);
          setFormError(null);
        }}
        onOk={handleSave}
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
            <label htmlFor="aircraft-icao">机型代码（2–8 位大写字母/数字）</label>
            <Input
              id="aircraft-icao"
              value={form.icaoCode}
              onChange={(value) => updateField('icaoCode', value.toUpperCase())}
              placeholder="如 A320"
              maxLength={8}
            />
          </div>
          <div className="form-field">
            <label htmlFor="aircraft-name">机型名称</label>
            <Input
              id="aircraft-name"
              value={form.name}
              onChange={(value) => updateField('name', value)}
              placeholder="如 Airbus A320-200"
              maxLength={128}
            />
          </div>
          <div className="form-field">
            <label htmlFor="aircraft-category">类别</label>
            <Input
              id="aircraft-category"
              value={form.category}
              onChange={(value) => updateField('category', value.toUpperCase())}
              placeholder="NARROW_BODY / WIDE_BODY"
              maxLength={32}
            />
          </div>
          <div className="form-field">
            <label htmlFor="aircraft-tas">巡航真空速（kt）</label>
            <Input
              id="aircraft-tas"
              value={form.tasKt}
              onChange={(value) => updateField('tasKt', value)}
              placeholder="如 450"
            />
          </div>
          <div className="form-field">
            <label htmlFor="aircraft-flow">燃油流量（kg/h）</label>
            <Input
              id="aircraft-flow"
              value={form.fuelFlowKgH}
              onChange={(value) => updateField('fuelFlowKgH', value)}
              placeholder="如 2400"
            />
          </div>
          <div className="form-field">
            <label htmlFor="aircraft-mtow">MTOW（kg）</label>
            <Input
              id="aircraft-mtow"
              value={form.mtowKg}
              onChange={(value) => updateField('mtowKg', value)}
              placeholder="最大起飞重量"
            />
          </div>
          <div className="form-field">
            <label htmlFor="aircraft-mlw">MLW（kg）</label>
            <Input
              id="aircraft-mlw"
              value={form.mlwKg}
              onChange={(value) => updateField('mlwKg', value)}
              placeholder="最大着陆重量"
            />
          </div>
          <div className="form-field">
            <label htmlFor="aircraft-mzfw">MZFW（kg）</label>
            <Input
              id="aircraft-mzfw"
              value={form.mzfwKg}
              onChange={(value) => updateField('mzfwKg', value)}
              placeholder="最大无油重量"
            />
          </div>
          <div className="form-field">
            <label htmlFor="aircraft-dow">DOW（kg）</label>
            <Input
              id="aircraft-dow"
              value={form.dowKg}
              onChange={(value) => updateField('dowKg', value)}
              placeholder="使用空重"
            />
          </div>
          <div className="form-field">
            <label htmlFor="aircraft-max-fuel">最大燃油量（kg）</label>
            <Input
              id="aircraft-max-fuel"
              value={form.maxFuelKg}
              onChange={(value) => updateField('maxFuelKg', value)}
              placeholder="如 24210"
            />
          </div>
          <div className="form-field">
            <label htmlFor="aircraft-runway">所需跑道长度（m）</label>
            <Input
              id="aircraft-runway"
              value={form.runwayLenM}
              onChange={(value) => updateField('runwayLenM', value)}
              placeholder="如 1800"
            />
          </div>
        </div>
        <Text type="tertiary" size="small" style={{ display: 'block', marginTop: 12 }}>
          需满足 DOW ≤ MZFW ≤ MLW ≤ MTOW；P0 性能档案参数以结构化字段维护。
        </Text>
      </Modal>
    </div>
  );
}

/* -------------------------------- 燃油政策 -------------------------------- */

interface FuelPolicyFormState {
  name: string;
  contingencyPct: string;
  finalReserveMin: string;
  holdingFlowKgH: string;
  taxiKg: string;
  taxiMin: string;
  tankeringEnabled: boolean;
}

const EMPTY_FUEL_POLICY_FORM: FuelPolicyFormState = {
  name: '',
  contingencyPct: '5',
  finalReserveMin: '45',
  holdingFlowKgH: '',
  taxiKg: '',
  taxiMin: '15',
  tankeringEnabled: false,
};

function fuelPolicyToForm(item: FuelPolicy): FuelPolicyFormState {
  return {
    name: item.name,
    contingencyPct: String(item.contingencyPct),
    finalReserveMin: String(item.finalReserveMin),
    holdingFlowKgH: String(item.holdingFlowKgH),
    taxiKg: String(item.taxiKg),
    taxiMin: String(item.taxiMin),
    tankeringEnabled: item.tankeringEnabled,
  };
}

function FuelPoliciesTab(): JSX.Element {
  const queryClient = useQueryClient();
  const [modalVisible, setModalVisible] = useState(false);
  const [editingId, setEditingId] = useState<string | null>(null);
  const [form, setForm] = useState<FuelPolicyFormState>(EMPTY_FUEL_POLICY_FORM);
  const [formError, setFormError] = useState<string | null>(null);

  const query = useQuery({
    queryKey: ['navdata', 'fuel-policies'],
    queryFn: () => listFuelPolicies(),
  });

  const saveMutation = useMutation({
    mutationFn: ({ id, request }: { id: string | null; request: FuelPolicyUpsertRequest }) =>
      id ? updateFuelPolicy(id, request) : createFuelPolicy(request),
    onSuccess: () => {
      Toast.success(editingId ? '燃油政策模板已更新' : '燃油政策模板已创建');
      setModalVisible(false);
      setFormError(null);
      void queryClient.invalidateQueries({ queryKey: ['navdata', 'fuel-policies'] });
      void queryClient.invalidateQueries({ queryKey: ['navdata', 'cycles'] });
    },
    onError: (error) => setFormError(resolveApiError(error, '保存燃油政策模板失败')),
  });

  const openCreate = () => {
    setEditingId(null);
    setForm(EMPTY_FUEL_POLICY_FORM);
    setFormError(null);
    setModalVisible(true);
  };

  const openEdit = (item: FuelPolicy) => {
    setEditingId(item.id);
    setForm(fuelPolicyToForm(item));
    setFormError(null);
    setModalVisible(true);
  };

  const handleSave = () => {
    setFormError(null);
    try {
      const request: FuelPolicyUpsertRequest = {
        name: form.name.trim(),
        contingencyPct: parseNumber(form.contingencyPct, '备用油比例'),
        finalReserveMin: parseInteger(form.finalReserveMin, '最终储备时间'),
        holdingFlowKgH: parseNumber(form.holdingFlowKgH, '等待燃油流量'),
        taxiKg: parseNumber(form.taxiKg, '滑行燃油'),
        taxiMin: parseInteger(form.taxiMin, '滑行时间'),
        tankeringEnabled: form.tankeringEnabled,
      };
      if (!request.name) {
        throw new Error('请填写政策名称');
      }
      saveMutation.mutate({ id: editingId, request });
    } catch (error) {
      setFormError(error instanceof Error ? error.message : '表单校验失败');
    }
  };

  const columns: ColumnProps<FuelPolicy>[] = [
    {
      title: '名称',
      dataIndex: 'name',
      width: 180,
    },
    {
      title: '备用油比例',
      dataIndex: 'contingencyPct',
      width: 110,
      render: (value) => `${Number(value)}%`,
    },
    {
      title: '最终储备（min）',
      dataIndex: 'finalReserveMin',
      width: 140,
    },
    {
      title: '等待流量（kg/h）',
      dataIndex: 'holdingFlowKgH',
      width: 140,
    },
    {
      title: '滑行燃油（kg）',
      dataIndex: 'taxiKg',
      width: 130,
    },
    {
      title: '滑行时间（min）',
      dataIndex: 'taxiMin',
      width: 130,
    },
    {
      title: 'Tankering',
      dataIndex: 'tankeringEnabled',
      width: 110,
      render: (value) => (value ? <Tag color="green">启用</Tag> : <Tag color="grey">关闭</Tag>),
    },
    {
      title: '模板范围',
      dataIndex: 'id',
      width: 120,
      render: () => <Tag color="blue">平台模板</Tag>,
    },
    {
      title: '操作',
      dataIndex: 'id',
      width: 90,
      fixed: 'right',
      render: (_value, record) => (
        <Button size="small" onClick={() => openEdit(record)}>
          编辑
        </Button>
      ),
    },
  ];

  const rows = query.data?.data.items ?? [];

  return (
    <div className="stack-gap">
      <div
        style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: 12 }}
      >
        <Text type="tertiary" size="small">
          燃油政策模板为平台全局模板，P0 不支持租户自定义政策；修改后新计算将使用更新后的参数。
        </Text>
        <Button theme="solid" type="primary" onClick={openCreate}>
          新建燃油政策
        </Button>
      </div>

      {query.error ? (
        <Banner
          type="danger"
          description={resolveApiError(query.error, '燃油政策模板加载失败')}
          closeIcon={null}
        />
      ) : null}

      <Table<FuelPolicy>
        rowKey="id"
        columns={columns}
        dataSource={rows}
        loading={query.isLoading || query.isFetching}
        empty="暂无燃油政策模板"
        scroll={{ x: 1120 }}
        pagination={false}
      />

      <Modal
        visible={modalVisible}
        title={editingId ? '编辑燃油政策模板' : '新建燃油政策模板'}
        width={640}
        confirmLoading={saveMutation.isPending}
        okText="保存"
        cancelText="取消"
        onCancel={() => {
          if (saveMutation.isPending) return;
          setModalVisible(false);
          setFormError(null);
        }}
        onOk={handleSave}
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
          <div className="form-field form-field-full">
            <label htmlFor="policy-name">政策名称</label>
            <Input
              id="policy-name"
              value={form.name}
              onChange={(value) => setForm((current) => ({ ...current, name: value }))}
              placeholder="如 标准喷气机"
              maxLength={128}
            />
          </div>
          <div className="form-field">
            <label htmlFor="policy-contingency">备用油比例（0–100%）</label>
            <Input
              id="policy-contingency"
              value={form.contingencyPct}
              onChange={(value) => setForm((current) => ({ ...current, contingencyPct: value }))}
              placeholder="如 5"
            />
          </div>
          <div className="form-field">
            <label htmlFor="policy-final-reserve">最终储备时间（15–120 min）</label>
            <Input
              id="policy-final-reserve"
              value={form.finalReserveMin}
              onChange={(value) => setForm((current) => ({ ...current, finalReserveMin: value }))}
              placeholder="如 45"
            />
          </div>
          <div className="form-field">
            <label htmlFor="policy-holding-flow">等待燃油流量（kg/h，&gt;0）</label>
            <Input
              id="policy-holding-flow"
              value={form.holdingFlowKgH}
              onChange={(value) => setForm((current) => ({ ...current, holdingFlowKgH: value }))}
              placeholder="如 2400"
            />
          </div>
          <div className="form-field">
            <label htmlFor="policy-taxi-kg">滑行燃油（kg，≥0）</label>
            <Input
              id="policy-taxi-kg"
              value={form.taxiKg}
              onChange={(value) => setForm((current) => ({ ...current, taxiKg: value }))}
              placeholder="如 220"
            />
          </div>
          <div className="form-field">
            <label htmlFor="policy-taxi-min">滑行时间（min，默认 15）</label>
            <Input
              id="policy-taxi-min"
              value={form.taxiMin}
              onChange={(value) => setForm((current) => ({ ...current, taxiMin: value }))}
              placeholder="15"
            />
          </div>
          <div className="form-field form-field-full">
            <Checkbox
              checked={form.tankeringEnabled}
              onChange={(event) =>
                setForm((current) => ({
                  ...current,
                  tankeringEnabled: Boolean(event.target.checked),
                }))
              }
            >
              启用 Tankering（P0 仅保存开关，计算带油量固定为 0）
            </Checkbox>
          </div>
        </div>
      </Modal>
    </div>
  );
}

export function TemplatesPage(): JSX.Element {
  const me = useAuthStore((state) => state.me);
  const canWrite = me?.permissions.includes('navdata:write') ?? false;
  const [activeTab, setActiveTab] = useState('aircraft-types');

  return (
    <Layout>
      <AdminHeader active="templates" />
      <Content className="dashboard-content page-content">
        <Banner
          className="demo-notice"
          type="info"
          description="演示数据，非签派依据（DEMO_DATA_NOT_FOR_DISPATCH）。机型与燃油模板为平台全局模板；修改会影响后续计算，请谨慎编辑。"
          closeIcon={null}
        />
        {!canWrite ? (
          <Banner
            type="warning"
            description="当前账号缺少 navdata:write 权限，无法管理机型与燃油模板。"
            closeIcon={null}
          />
        ) : (
          <Tabs type="line" activeKey={activeTab} onChange={(key) => setActiveTab(String(key))}>
            <Tabs.TabPane tab="机型模板" itemKey="aircraft-types">
              <AircraftTypesTab />
            </Tabs.TabPane>
            <Tabs.TabPane tab="燃油政策" itemKey="fuel-policies">
              <FuelPoliciesTab />
            </Tabs.TabPane>
          </Tabs>
        )}
      </Content>
    </Layout>
  );
}
