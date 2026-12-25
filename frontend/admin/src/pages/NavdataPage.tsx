import { useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  Banner,
  Button,
  Checkbox,
  Input,
  Layout,
  Modal,
  Popconfirm,
  Table,
  Tabs,
  Tag,
  Toast,
  Typography,
} from '@douyinfe/semi-ui';
import type { ColumnProps } from '@douyinfe/semi-ui/lib/es/table/interface';
import {
  createAirport,
  createAirway,
  createAiracImport,
  createWaypoint,
  getAirport,
  getAirway,
  listAirports,
  listAirways,
  listAiracCycles,
  listWaypoints,
  publishAiracCycle,
  updateAirport,
  updateAirway,
  updateWaypoint,
  type navdataModels,
} from '@aerotally/api-client';

type AirwayDetail = navdataModels.AirwayDetail;
type AirwaySegment = navdataModels.AirwaySegment;
type AirwaySummary = navdataModels.AirwaySummary;
type AirwayUpsertRequest = navdataModels.AirwayUpsertRequest;
type AiracCycleSummary = navdataModels.AiracCycleSummary;
type AiracImportJob = navdataModels.AiracImportJob;
type AirportDetail = navdataModels.AirportDetail;
type AirportSummary = navdataModels.AirportSummary;
type AirportUpsertRequest = navdataModels.AirportUpsertRequest;
type Waypoint = navdataModels.Waypoint;
type WaypointUpsertRequest = navdataModels.WaypointUpsertRequest;
import { useAuthStore } from '@/app/auth';
import { AdminHeader } from '@/components/AdminHeader';
import { resolveApiError } from '@/lib/api-error';
import { formatUtc } from '@/lib/format';

const { Content } = Layout;
const { Title, Text } = Typography;

function toOptionalNumber(value: string, label: string): number {
  const parsed = Number(value.trim());
  if (!value.trim() || !Number.isFinite(parsed)) {
    throw new Error(`${label}必须为有效数字`);
  }
  return parsed;
}

function formatNumber(value: number | undefined | null, suffix = ''): string {
  if (value === undefined || value === null) return '—';
  return `${value.toLocaleString('zh-CN')}${suffix}`;
}

/* ---------------------------------- 机场 ---------------------------------- */

interface RunwayFormRow {
  designator: string;
  lengthM: string;
  headingDeg: string;
  surface: string;
  ils: boolean;
}

interface AirportFormState {
  icao: string;
  iata: string;
  name: string;
  city: string;
  country: string;
  lat: string;
  lon: string;
  elevationFt: string;
  tz: string;
  runways: RunwayFormRow[];
}

const EMPTY_AIRPORT_FORM: AirportFormState = {
  icao: '',
  iata: '',
  name: '',
  city: '',
  country: 'CN',
  lat: '',
  lon: '',
  elevationFt: '',
  tz: '',
  runways: [],
};

const EMPTY_RUNWAY: RunwayFormRow = {
  designator: '',
  lengthM: '',
  headingDeg: '',
  surface: '',
  ils: false,
};

function airportToForm(detail: AirportDetail): AirportFormState {
  return {
    icao: detail.icao,
    iata: detail.iata ?? '',
    name: detail.name,
    city: detail.city,
    country: detail.country,
    lat: String(detail.lat),
    lon: String(detail.lon),
    elevationFt: String(detail.elevationFt),
    tz: detail.tz ?? '',
    runways: detail.runways.map((runway) => ({
      designator: runway.designator,
      lengthM: String(runway.lengthM),
      headingDeg: runway.headingDeg !== undefined ? String(runway.headingDeg) : '',
      surface: runway.surface ?? '',
      ils: runway.ils,
    })),
  };
}

function AirportsTab({ canWrite }: { canWrite: boolean }): JSX.Element {
  const queryClient = useQueryClient();
  const [qInput, setQInput] = useState('');
  const [appliedQ, setAppliedQ] = useState('');
  const [page, setPage] = useState(1);
  const [size, setSize] = useState(20);
  const [modalVisible, setModalVisible] = useState(false);
  const [editingIcao, setEditingIcao] = useState<string | null>(null);
  const [form, setForm] = useState<AirportFormState>(EMPTY_AIRPORT_FORM);
  const [formError, setFormError] = useState<string | null>(null);
  const [detailLoading, setDetailLoading] = useState(false);

  const query = useQuery({
    queryKey: ['navdata', 'airports', appliedQ, page, size],
    queryFn: () =>
      listAirports({
        ...(appliedQ ? { q: appliedQ } : {}),
        page,
        size,
      }),
  });

  const refresh = () => {
    void queryClient.invalidateQueries({ queryKey: ['navdata', 'airports'] });
    void queryClient.invalidateQueries({ queryKey: ['navdata', 'cycles'] });
  };

  const saveMutation = useMutation({
    mutationFn: ({ icao, request }: { icao: string | null; request: AirportUpsertRequest }) =>
      icao ? updateAirport(icao, request) : createAirport(request),
    onSuccess: () => {
      Toast.success(editingIcao ? '机场已更新' : '机场已创建');
      setModalVisible(false);
      setFormError(null);
      refresh();
    },
    onError: (error) => setFormError(resolveApiError(error, '保存机场失败')),
  });

  const openCreate = () => {
    setEditingIcao(null);
    setForm(EMPTY_AIRPORT_FORM);
    setFormError(null);
    setModalVisible(true);
  };

  const openEdit = async (icao: string) => {
    setDetailLoading(true);
    try {
      const response = await getAirport(icao);
      setEditingIcao(icao);
      setForm(airportToForm(response.data));
      setFormError(null);
      setModalVisible(true);
    } catch (error) {
      Toast.error(resolveApiError(error, '加载机场详情失败'));
    } finally {
      setDetailLoading(false);
    }
  };

  const updateRunway = (index: number, patch: Partial<RunwayFormRow>) => {
    setForm((current) => ({
      ...current,
      runways: current.runways.map((runway, i) => (i === index ? { ...runway, ...patch } : runway)),
    }));
  };

  const handleSave = () => {
    setFormError(null);
    try {
      const icao = form.icao.trim().toUpperCase();
      if (!editingIcao && !/^[A-Z]{4}$/.test(icao)) {
        throw new Error('ICAO 代码必须为 4 位大写字母');
      }
      if (!form.name.trim() || !form.city.trim() || !form.country.trim()) {
        throw new Error('请填写名称、城市与国家');
      }
      const request: AirportUpsertRequest = {
        ...(editingIcao ? {} : { icao }),
        iata: form.iata.trim() ? form.iata.trim().toUpperCase() : null,
        name: form.name.trim(),
        city: form.city.trim(),
        country: form.country.trim(),
        lat: toOptionalNumber(form.lat, '纬度'),
        lon: toOptionalNumber(form.lon, '经度'),
        elevationFt: toOptionalNumber(form.elevationFt, '标高'),
        tz: form.tz.trim() || null,
        runways: form.runways.map((runway) => ({
          designator: runway.designator.trim().toUpperCase(),
          lengthM: toOptionalNumber(runway.lengthM, '跑道长度'),
          ...(runway.headingDeg.trim()
            ? { headingDeg: toOptionalNumber(runway.headingDeg, '跑道航向') }
            : {}),
          ...(runway.surface.trim() ? { surface: runway.surface.trim() } : {}),
          ils: runway.ils,
        })),
      };
      saveMutation.mutate({ icao: editingIcao, request });
    } catch (error) {
      setFormError(error instanceof Error ? error.message : '表单校验失败');
    }
  };

  const columns: ColumnProps<AirportSummary>[] = [
    {
      title: 'ICAO / IATA',
      dataIndex: 'icao',
      width: 130,
      render: (_value, record) => (
        <span>
          <div className="mono">{record.icao}</div>
          <Text type="tertiary" size="small" className="mono">
            {record.iata ?? '—'}
          </Text>
        </span>
      ),
    },
    {
      title: '机场名称',
      dataIndex: 'name',
      width: 220,
      render: (_value, record) => (
        <span>
          <div>{record.name}</div>
          <Text type="tertiary" size="small">
            {record.city} · {record.country}
          </Text>
        </span>
      ),
    },
    {
      title: '坐标',
      dataIndex: 'lat',
      width: 190,
      render: (_value, record) => (
        <span className="mono">
          {record.lat.toFixed(4)}, {record.lon.toFixed(4)}
        </span>
      ),
    },
    {
      title: '标高',
      dataIndex: 'elevationFt',
      width: 100,
      render: (value) => formatNumber(value as number, ' ft'),
    },
    {
      title: '时区',
      dataIndex: 'tz',
      width: 150,
      render: (value) => (value ? String(value) : '—'),
    },
    ...(canWrite
      ? [
          {
            title: '操作',
            dataIndex: 'icao',
            width: 100,
            fixed: 'right' as const,
            render: (_value: unknown, record: AirportSummary) => (
              <Button
                size="small"
                loading={detailLoading}
                onClick={() => void openEdit(record.icao)}
              >
                编辑
              </Button>
            ),
          },
        ]
      : []),
  ];

  const rows = query.data?.data.items ?? [];
  const total = query.data?.data.total ?? 0;

  return (
    <div className="stack-gap">
      <div className="toolbar" style={{ marginBottom: 0 }}>
        <div className="toolbar-field" style={{ flex: 1, minWidth: 220 }}>
          <label htmlFor="airport-q">搜索机场</label>
          <Input
            id="airport-q"
            value={qInput}
            onChange={setQInput}
            placeholder="ICAO、IATA、名称或城市"
            onEnterPress={() => {
              setAppliedQ(qInput.trim());
              setPage(1);
            }}
          />
        </div>
        <div className="toolbar-actions">
          <Button
            theme="solid"
            type="primary"
            onClick={() => {
              setAppliedQ(qInput.trim());
              setPage(1);
            }}
          >
            查询
          </Button>
          <Button
            onClick={() => {
              setQInput('');
              setAppliedQ('');
              setPage(1);
            }}
          >
            重置
          </Button>
          {canWrite ? (
            <Button theme="solid" type="primary" onClick={openCreate}>
              新建机场
            </Button>
          ) : null}
        </div>
      </div>

      {query.error ? (
        <Banner
          type="danger"
          description={resolveApiError(query.error, '机场列表加载失败')}
          closeIcon={null}
        />
      ) : null}

      <Table<AirportSummary>
        rowKey="icao"
        columns={columns}
        dataSource={rows}
        loading={query.isLoading || query.isFetching}
        empty="暂无机场数据"
        scroll={{ x: 900 }}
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

      <Modal
        visible={modalVisible}
        title={editingIcao ? `编辑机场 ${editingIcao}` : '新建机场'}
        width={780}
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
            <label htmlFor="airport-icao">ICAO 代码</label>
            <Input
              id="airport-icao"
              value={form.icao}
              disabled={Boolean(editingIcao)}
              onChange={(value) =>
                setForm((current) => ({ ...current, icao: value.toUpperCase() }))
              }
              placeholder="如 ZSPD"
              maxLength={4}
            />
          </div>
          <div className="form-field">
            <label htmlFor="airport-iata">IATA 代码（可选）</label>
            <Input
              id="airport-iata"
              value={form.iata}
              onChange={(value) =>
                setForm((current) => ({ ...current, iata: value.toUpperCase() }))
              }
              placeholder="如 PVG"
              maxLength={3}
            />
          </div>
          <div className="form-field">
            <label htmlFor="airport-name">机场名称</label>
            <Input
              id="airport-name"
              value={form.name}
              onChange={(value) => setForm((current) => ({ ...current, name: value }))}
              maxLength={128}
            />
          </div>
          <div className="form-field">
            <label htmlFor="airport-city">城市</label>
            <Input
              id="airport-city"
              value={form.city}
              onChange={(value) => setForm((current) => ({ ...current, city: value }))}
              maxLength={64}
            />
          </div>
          <div className="form-field">
            <label htmlFor="airport-country">国家/地区代码</label>
            <Input
              id="airport-country"
              value={form.country}
              onChange={(value) =>
                setForm((current) => ({ ...current, country: value.toUpperCase() }))
              }
              placeholder="如 CN"
              maxLength={64}
            />
          </div>
          <div className="form-field">
            <label htmlFor="airport-tz">时区（可选）</label>
            <Input
              id="airport-tz"
              value={form.tz}
              onChange={(value) => setForm((current) => ({ ...current, tz: value }))}
              placeholder="如 Asia/Shanghai"
              maxLength={64}
            />
          </div>
          <div className="form-field">
            <label htmlFor="airport-lat">纬度（-90..90）</label>
            <Input
              id="airport-lat"
              value={form.lat}
              onChange={(value) => setForm((current) => ({ ...current, lat: value }))}
              placeholder="如 31.1443"
            />
          </div>
          <div className="form-field">
            <label htmlFor="airport-lon">经度（-180..180）</label>
            <Input
              id="airport-lon"
              value={form.lon}
              onChange={(value) => setForm((current) => ({ ...current, lon: value }))}
              placeholder="如 121.8083"
            />
          </div>
          <div className="form-field">
            <label htmlFor="airport-elevation">标高（ft）</label>
            <Input
              id="airport-elevation"
              value={form.elevationFt}
              onChange={(value) => setForm((current) => ({ ...current, elevationFt: value }))}
              placeholder="如 13"
            />
          </div>
        </div>

        <div style={{ marginTop: 18 }}>
          <div
            style={{
              display: 'flex',
              alignItems: 'center',
              justifyContent: 'space-between',
              marginBottom: 8,
            }}
          >
            <Title heading={6} style={{ margin: 0 }}>
              跑道（{form.runways.length}）
            </Title>
            <Button
              size="small"
              onClick={() =>
                setForm((current) => ({
                  ...current,
                  runways: [...current.runways, { ...EMPTY_RUNWAY }],
                }))
              }
            >
              添加跑道
            </Button>
          </div>
          {form.runways.length === 0 ? (
            <Text type="tertiary" size="small">
              暂未配置跑道，可点击“添加跑道”补充。
            </Text>
          ) : null}
          {form.runways.map((runway, index) => (
            <div
              key={index}
              className="form-grid"
              style={{
                border: '1px solid #e4e7ed',
                borderRadius: 8,
                padding: 12,
                marginBottom: 10,
              }}
            >
              <div className="form-field">
                <label htmlFor={`runway-designator-${index}`}>跑道编号</label>
                <Input
                  id={`runway-designator-${index}`}
                  value={runway.designator}
                  onChange={(value) => updateRunway(index, { designator: value.toUpperCase() })}
                  placeholder="如 16R"
                  maxLength={8}
                />
              </div>
              <div className="form-field">
                <label htmlFor={`runway-length-${index}`}>长度（m，500–6000）</label>
                <Input
                  id={`runway-length-${index}`}
                  value={runway.lengthM}
                  onChange={(value) => updateRunway(index, { lengthM: value })}
                  placeholder="如 3800"
                />
              </div>
              <div className="form-field">
                <label htmlFor={`runway-heading-${index}`}>磁航向（0–360，可选）</label>
                <Input
                  id={`runway-heading-${index}`}
                  value={runway.headingDeg}
                  onChange={(value) => updateRunway(index, { headingDeg: value })}
                  placeholder="如 160"
                />
              </div>
              <div className="form-field">
                <label htmlFor={`runway-surface-${index}`}>道面（可选）</label>
                <Input
                  id={`runway-surface-${index}`}
                  value={runway.surface}
                  onChange={(value) => updateRunway(index, { surface: value })}
                  placeholder="如 CONCRETE"
                  maxLength={32}
                />
              </div>
              <div
                className="form-field form-field-full"
                style={{
                  flexDirection: 'row',
                  alignItems: 'center',
                  justifyContent: 'space-between',
                }}
              >
                <Checkbox
                  checked={runway.ils}
                  onChange={(event) => updateRunway(index, { ils: Boolean(event.target.checked) })}
                >
                  配备 ILS
                </Checkbox>
                <Button
                  size="small"
                  type="danger"
                  onClick={() =>
                    setForm((current) => ({
                      ...current,
                      runways: current.runways.filter((_, i) => i !== index),
                    }))
                  }
                >
                  移除
                </Button>
              </div>
            </div>
          ))}
        </div>
      </Modal>
    </div>
  );
}

/* ---------------------------------- 航路 ---------------------------------- */

interface SegmentFormRow {
  seq: string;
  fromIdent: string;
  toIdent: string;
  distanceNm: string;
  routeType: string;
}

interface AirwayFormState {
  designator: string;
  type: string;
  lowerFt: string;
  upperFt: string;
  segments: SegmentFormRow[];
}

const EMPTY_AIRWAY_FORM: AirwayFormState = {
  designator: '',
  type: 'RNAV',
  lowerFt: '',
  upperFt: '',
  segments: [{ seq: '1', fromIdent: '', toIdent: '', distanceNm: '', routeType: 'RNAV' }],
};

function airwayToForm(detail: AirwayDetail): AirwayFormState {
  return {
    designator: detail.designator,
    type: detail.type,
    lowerFt: detail.lowerFt !== undefined ? String(detail.lowerFt) : '',
    upperFt: detail.upperFt !== undefined ? String(detail.upperFt) : '',
    segments: detail.segments.map((segment) => ({
      seq: String(segment.seq),
      fromIdent: segment.fromIdent,
      toIdent: segment.toIdent,
      distanceNm: String(segment.distanceNm),
      routeType: segment.routeType ?? 'RNAV',
    })),
  };
}

function AirwaysTab({ canWrite }: { canWrite: boolean }): JSX.Element {
  const queryClient = useQueryClient();
  const [qInput, setQInput] = useState('');
  const [appliedQ, setAppliedQ] = useState('');
  const [page, setPage] = useState(1);
  const [size, setSize] = useState(20);
  const [modalVisible, setModalVisible] = useState(false);
  const [editingId, setEditingId] = useState<string | null>(null);
  const [form, setForm] = useState<AirwayFormState>(EMPTY_AIRWAY_FORM);
  const [formError, setFormError] = useState<string | null>(null);
  const [detailLoading, setDetailLoading] = useState(false);

  const query = useQuery({
    queryKey: ['navdata', 'airways', appliedQ, page, size],
    queryFn: () =>
      listAirways({
        ...(appliedQ ? { q: appliedQ } : {}),
        page,
        size,
      }),
  });

  const refresh = () => {
    void queryClient.invalidateQueries({ queryKey: ['navdata', 'airways'] });
    void queryClient.invalidateQueries({ queryKey: ['navdata', 'cycles'] });
  };

  const saveMutation = useMutation({
    mutationFn: ({ id, request }: { id: string | null; request: AirwayUpsertRequest }) =>
      id ? updateAirway(id, request) : createAirway(request),
    onSuccess: () => {
      Toast.success(editingId ? '航路已更新' : '航路已创建');
      setModalVisible(false);
      setFormError(null);
      refresh();
    },
    onError: (error) => setFormError(resolveApiError(error, '保存航路失败')),
  });

  const openCreate = () => {
    setEditingId(null);
    setForm({
      ...EMPTY_AIRWAY_FORM,
      segments: EMPTY_AIRWAY_FORM.segments.map((segment) => ({ ...segment })),
    });
    setFormError(null);
    setModalVisible(true);
  };

  const openEdit = async (id: string) => {
    setDetailLoading(true);
    try {
      const response = await getAirway(id);
      setEditingId(id);
      setForm(airwayToForm(response.data));
      setFormError(null);
      setModalVisible(true);
    } catch (error) {
      Toast.error(resolveApiError(error, '加载航路详情失败'));
    } finally {
      setDetailLoading(false);
    }
  };

  const updateSegment = (index: number, patch: Partial<SegmentFormRow>) => {
    setForm((current) => ({
      ...current,
      segments: current.segments.map((segment, i) =>
        i === index ? { ...segment, ...patch } : segment,
      ),
    }));
  };

  const handleSave = () => {
    setFormError(null);
    try {
      if (!/^[A-Z0-9]{1,8}$/.test(form.designator.trim().toUpperCase())) {
        throw new Error('航路代号必须为 1–8 位大写字母或数字');
      }
      if (form.segments.length === 0) {
        throw new Error('至少需要配置一个航段');
      }
      const segments: AirwaySegment[] = form.segments.map((segment, index) => ({
        seq: toOptionalNumber(segment.seq, `第 ${index + 1} 段序号`),
        fromIdent: segment.fromIdent.trim().toUpperCase(),
        toIdent: segment.toIdent.trim().toUpperCase(),
        distanceNm: toOptionalNumber(segment.distanceNm, `第 ${index + 1} 段距离`),
        ...(segment.routeType.trim() ? { routeType: segment.routeType.trim().toUpperCase() } : {}),
      }));
      const request: AirwayUpsertRequest = {
        designator: form.designator.trim().toUpperCase(),
        ...(form.type.trim() ? { type: form.type.trim() } : {}),
        ...(form.lowerFt.trim()
          ? { lowerFt: toOptionalNumber(form.lowerFt, '下限高度') }
          : { lowerFt: null }),
        ...(form.upperFt.trim()
          ? { upperFt: toOptionalNumber(form.upperFt, '上限高度') }
          : { upperFt: null }),
        segments,
      };
      saveMutation.mutate({ id: editingId, request });
    } catch (error) {
      setFormError(error instanceof Error ? error.message : '表单校验失败');
    }
  };

  const columns: ColumnProps<AirwaySummary>[] = [
    {
      title: '航路代号',
      dataIndex: 'designator',
      width: 120,
      render: (value) => <span className="mono">{String(value)}</span>,
    },
    {
      title: '类型',
      dataIndex: 'type',
      width: 100,
    },
    {
      title: '高度范围（ft）',
      dataIndex: 'lowerFt',
      width: 180,
      render: (_value, record) =>
        record.lowerFt !== undefined || record.upperFt !== undefined
          ? `${formatNumber(record.lowerFt)} – ${formatNumber(record.upperFt)}`
          : '—',
    },
    {
      title: '航段数',
      dataIndex: 'segmentCount',
      width: 90,
    },
    ...(canWrite
      ? [
          {
            title: '操作',
            dataIndex: 'id',
            width: 100,
            fixed: 'right' as const,
            render: (_value: unknown, record: AirwaySummary) => (
              <Button size="small" loading={detailLoading} onClick={() => void openEdit(record.id)}>
                编辑
              </Button>
            ),
          },
        ]
      : []),
  ];

  const rows = query.data?.data.items ?? [];
  const total = query.data?.data.total ?? 0;

  return (
    <div className="stack-gap">
      <div className="toolbar" style={{ marginBottom: 0 }}>
        <div className="toolbar-field" style={{ flex: 1, minWidth: 220 }}>
          <label htmlFor="airway-q">搜索航路</label>
          <Input
            id="airway-q"
            value={qInput}
            onChange={setQInput}
            placeholder="航路代号"
            onEnterPress={() => {
              setAppliedQ(qInput.trim());
              setPage(1);
            }}
          />
        </div>
        <div className="toolbar-actions">
          <Button
            theme="solid"
            type="primary"
            onClick={() => {
              setAppliedQ(qInput.trim());
              setPage(1);
            }}
          >
            查询
          </Button>
          <Button
            onClick={() => {
              setQInput('');
              setAppliedQ('');
              setPage(1);
            }}
          >
            重置
          </Button>
          {canWrite ? (
            <Button theme="solid" type="primary" onClick={openCreate}>
              新建航路
            </Button>
          ) : null}
        </div>
      </div>

      {query.error ? (
        <Banner
          type="danger"
          description={resolveApiError(query.error, '航路列表加载失败')}
          closeIcon={null}
        />
      ) : null}

      <Table<AirwaySummary>
        rowKey="id"
        columns={columns}
        dataSource={rows}
        loading={query.isLoading || query.isFetching}
        empty="暂无航路数据"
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

      <Modal
        visible={modalVisible}
        title={editingId ? `编辑航路 ${form.designator}` : '新建航路'}
        width={820}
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
            <label htmlFor="airway-designator">航路代号</label>
            <Input
              id="airway-designator"
              value={form.designator}
              onChange={(value) =>
                setForm((current) => ({ ...current, designator: value.toUpperCase() }))
              }
              placeholder="如 A593"
              maxLength={8}
            />
          </div>
          <div className="form-field">
            <label htmlFor="airway-type">类型</label>
            <Input
              id="airway-type"
              value={form.type}
              onChange={(value) =>
                setForm((current) => ({ ...current, type: value.toUpperCase() }))
              }
              placeholder="RNAV"
              maxLength={16}
            />
          </div>
          <div className="form-field">
            <label htmlFor="airway-lower">下限高度（ft，可选）</label>
            <Input
              id="airway-lower"
              value={form.lowerFt}
              onChange={(value) => setForm((current) => ({ ...current, lowerFt: value }))}
              placeholder="如 4000"
            />
          </div>
          <div className="form-field">
            <label htmlFor="airway-upper">上限高度（ft，可选）</label>
            <Input
              id="airway-upper"
              value={form.upperFt}
              onChange={(value) => setForm((current) => ({ ...current, upperFt: value }))}
              placeholder="如 45000"
            />
          </div>
        </div>

        <div style={{ marginTop: 18 }}>
          <div
            style={{
              display: 'flex',
              alignItems: 'center',
              justifyContent: 'space-between',
              marginBottom: 8,
            }}
          >
            <Title heading={6} style={{ margin: 0 }}>
              航段（{form.segments.length}）
            </Title>
            <Button
              size="small"
              onClick={() =>
                setForm((current) => ({
                  ...current,
                  segments: [
                    ...current.segments,
                    {
                      seq: String(current.segments.length + 1),
                      fromIdent: '',
                      toIdent: '',
                      distanceNm: '',
                      routeType: 'RNAV',
                    },
                  ],
                }))
              }
            >
              添加航段
            </Button>
          </div>
          {form.segments.map((segment, index) => (
            <div
              key={index}
              className="form-grid"
              style={{
                border: '1px solid #e4e7ed',
                borderRadius: 8,
                padding: 12,
                marginBottom: 10,
                gridTemplateColumns: 'repeat(3, minmax(0, 1fr))',
              }}
            >
              <div className="form-field">
                <label htmlFor={`segment-seq-${index}`}>序号</label>
                <Input
                  id={`segment-seq-${index}`}
                  value={segment.seq}
                  onChange={(value) => updateSegment(index, { seq: value })}
                />
              </div>
              <div className="form-field">
                <label htmlFor={`segment-from-${index}`}>起点</label>
                <Input
                  id={`segment-from-${index}`}
                  value={segment.fromIdent}
                  onChange={(value) => updateSegment(index, { fromIdent: value.toUpperCase() })}
                  placeholder="机场或航路点标识"
                  maxLength={16}
                />
              </div>
              <div className="form-field">
                <label htmlFor={`segment-to-${index}`}>终点</label>
                <Input
                  id={`segment-to-${index}`}
                  value={segment.toIdent}
                  onChange={(value) => updateSegment(index, { toIdent: value.toUpperCase() })}
                  placeholder="机场或航路点标识"
                  maxLength={16}
                />
              </div>
              <div className="form-field">
                <label htmlFor={`segment-distance-${index}`}>距离（NM）</label>
                <Input
                  id={`segment-distance-${index}`}
                  value={segment.distanceNm}
                  onChange={(value) => updateSegment(index, { distanceNm: value })}
                  placeholder="如 37.78"
                />
              </div>
              <div className="form-field">
                <label htmlFor={`segment-route-type-${index}`}>航路类型</label>
                <Input
                  id={`segment-route-type-${index}`}
                  value={segment.routeType}
                  onChange={(value) => updateSegment(index, { routeType: value.toUpperCase() })}
                  placeholder="RNAV"
                  maxLength={16}
                />
              </div>
              <div className="form-field" style={{ justifyContent: 'flex-end' }}>
                <Button
                  size="small"
                  type="danger"
                  disabled={form.segments.length <= 1}
                  onClick={() =>
                    setForm((current) => ({
                      ...current,
                      segments: current.segments.filter((_, i) => i !== index),
                    }))
                  }
                >
                  移除航段
                </Button>
              </div>
            </div>
          ))}
        </div>
      </Modal>
    </div>
  );
}

/* --------------------------------- 航路点 -------------------------------- */

interface WaypointFormState {
  ident: string;
  lat: string;
  lon: string;
  type: string;
  region: string;
}

const EMPTY_WAYPOINT_FORM: WaypointFormState = {
  ident: '',
  lat: '',
  lon: '',
  type: 'FIX',
  region: '',
};

function WaypointsTab({ canWrite }: { canWrite: boolean }): JSX.Element {
  const queryClient = useQueryClient();
  const [qInput, setQInput] = useState('');
  const [appliedQ, setAppliedQ] = useState('');
  const [page, setPage] = useState(1);
  const [size, setSize] = useState(20);
  const [modalVisible, setModalVisible] = useState(false);
  const [editingIdent, setEditingIdent] = useState<string | null>(null);
  const [form, setForm] = useState<WaypointFormState>(EMPTY_WAYPOINT_FORM);
  const [formError, setFormError] = useState<string | null>(null);

  const query = useQuery({
    queryKey: ['navdata', 'waypoints', appliedQ, page, size],
    queryFn: () =>
      listWaypoints({
        ...(appliedQ ? { q: appliedQ } : {}),
        page,
        size,
      }),
  });

  const refresh = () => {
    void queryClient.invalidateQueries({ queryKey: ['navdata', 'waypoints'] });
    void queryClient.invalidateQueries({ queryKey: ['navdata', 'cycles'] });
  };

  const saveMutation = useMutation({
    mutationFn: ({ ident, request }: { ident: string | null; request: WaypointUpsertRequest }) =>
      ident ? updateWaypoint(ident, request) : createWaypoint(request),
    onSuccess: () => {
      Toast.success(editingIdent ? '航路点已更新' : '航路点已创建');
      setModalVisible(false);
      setFormError(null);
      refresh();
    },
    onError: (error) => setFormError(resolveApiError(error, '保存航路点失败')),
  });

  const openCreate = () => {
    setEditingIdent(null);
    setForm(EMPTY_WAYPOINT_FORM);
    setFormError(null);
    setModalVisible(true);
  };

  const openEdit = (waypoint: Waypoint) => {
    setEditingIdent(waypoint.ident);
    setForm({
      ident: waypoint.ident,
      lat: String(waypoint.lat),
      lon: String(waypoint.lon),
      type: waypoint.type,
      region: waypoint.region ?? '',
    });
    setFormError(null);
    setModalVisible(true);
  };

  const handleSave = () => {
    setFormError(null);
    try {
      const ident = form.ident.trim().toUpperCase();
      if (!/^[A-Z0-9]{1,5}$/.test(ident)) {
        throw new Error('航路点标识必须为 1–5 位大写字母或数字');
      }
      const request: WaypointUpsertRequest = {
        ...(editingIdent ? {} : { ident }),
        lat: toOptionalNumber(form.lat, '纬度'),
        lon: toOptionalNumber(form.lon, '经度'),
        ...(form.type.trim() ? { type: form.type.trim() } : {}),
        region: form.region.trim() || null,
      };
      saveMutation.mutate({ ident: editingIdent, request });
    } catch (error) {
      setFormError(error instanceof Error ? error.message : '表单校验失败');
    }
  };

  const columns: ColumnProps<Waypoint>[] = [
    {
      title: '标识',
      dataIndex: 'ident',
      width: 130,
      render: (value) => <span className="mono">{String(value)}</span>,
    },
    {
      title: '类型',
      dataIndex: 'type',
      width: 100,
    },
    {
      title: '纬度',
      dataIndex: 'lat',
      width: 130,
      render: (value) => <span className="mono">{Number(value).toFixed(4)}</span>,
    },
    {
      title: '经度',
      dataIndex: 'lon',
      width: 130,
      render: (value) => <span className="mono">{Number(value).toFixed(4)}</span>,
    },
    {
      title: '区域',
      dataIndex: 'region',
      width: 120,
      render: (value) => (value ? String(value) : '—'),
    },
    ...(canWrite
      ? [
          {
            title: '操作',
            dataIndex: 'ident',
            width: 100,
            fixed: 'right' as const,
            render: (_value: unknown, record: Waypoint) => (
              <Button size="small" onClick={() => openEdit(record)}>
                编辑
              </Button>
            ),
          },
        ]
      : []),
  ];

  const rows = query.data?.data.items ?? [];
  const total = query.data?.data.total ?? 0;

  return (
    <div className="stack-gap">
      <div className="toolbar" style={{ marginBottom: 0 }}>
        <div className="toolbar-field" style={{ flex: 1, minWidth: 220 }}>
          <label htmlFor="waypoint-q">搜索航路点</label>
          <Input
            id="waypoint-q"
            value={qInput}
            onChange={setQInput}
            placeholder="标识、类型或区域"
            onEnterPress={() => {
              setAppliedQ(qInput.trim());
              setPage(1);
            }}
          />
        </div>
        <div className="toolbar-actions">
          <Button
            theme="solid"
            type="primary"
            onClick={() => {
              setAppliedQ(qInput.trim());
              setPage(1);
            }}
          >
            查询
          </Button>
          <Button
            onClick={() => {
              setQInput('');
              setAppliedQ('');
              setPage(1);
            }}
          >
            重置
          </Button>
          {canWrite ? (
            <Button theme="solid" type="primary" onClick={openCreate}>
              新建航路点
            </Button>
          ) : null}
        </div>
      </div>

      {query.error ? (
        <Banner
          type="danger"
          description={resolveApiError(query.error, '航路点列表加载失败')}
          closeIcon={null}
        />
      ) : null}

      <Table<Waypoint>
        rowKey="ident"
        columns={columns}
        dataSource={rows}
        loading={query.isLoading || query.isFetching}
        empty="暂无航路点数据"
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

      <Modal
        visible={modalVisible}
        title={editingIdent ? `编辑航路点 ${editingIdent}` : '新建航路点'}
        width={560}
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
            <label htmlFor="waypoint-ident">标识</label>
            <Input
              id="waypoint-ident"
              value={form.ident}
              disabled={Boolean(editingIdent)}
              onChange={(value) =>
                setForm((current) => ({ ...current, ident: value.toUpperCase() }))
              }
              placeholder="如 PUD"
              maxLength={5}
            />
          </div>
          <div className="form-field">
            <label htmlFor="waypoint-type">类型</label>
            <Input
              id="waypoint-type"
              value={form.type}
              onChange={(value) =>
                setForm((current) => ({ ...current, type: value.toUpperCase() }))
              }
              placeholder="FIX"
              maxLength={16}
            />
          </div>
          <div className="form-field">
            <label htmlFor="waypoint-lat">纬度（-90..90）</label>
            <Input
              id="waypoint-lat"
              value={form.lat}
              onChange={(value) => setForm((current) => ({ ...current, lat: value }))}
              placeholder="如 31.6"
            />
          </div>
          <div className="form-field">
            <label htmlFor="waypoint-lon">经度（-180..180）</label>
            <Input
              id="waypoint-lon"
              value={form.lon}
              onChange={(value) => setForm((current) => ({ ...current, lon: value }))}
              placeholder="如 121.3"
            />
          </div>
          <div className="form-field form-field-full">
            <label htmlFor="waypoint-region">区域（可选）</label>
            <Input
              id="waypoint-region"
              value={form.region}
              onChange={(value) =>
                setForm((current) => ({ ...current, region: value.toUpperCase() }))
              }
              placeholder="如 CN"
              maxLength={32}
            />
          </div>
        </div>
      </Modal>
    </div>
  );
}

/* --------------------------------- AIRAC -------------------------------- */

const AIRAC_TEMPLATE = {
  airports: [
    {
      icao: 'ZTST',
      name: '示例机场',
      city: '示例城市',
      country: 'CN',
      lat: 30.0,
      lon: 120.0,
      elevationFt: 10,
      tz: 'Asia/Shanghai',
      runways: [
        {
          designator: '09',
          lengthM: 3000,
          headingDeg: 90,
          surface: 'CONCRETE',
          ils: true,
        },
      ],
    },
  ],
  waypoints: [{ ident: 'TSTWP', lat: 30.5, lon: 120.5, type: 'FIX', region: 'CN' }],
  airways: [
    {
      designator: 'TST1',
      type: 'RNAV',
      lowerFt: 3000,
      upperFt: 12000,
      segments: [
        {
          seq: 1,
          fromIdent: 'ZTST',
          toIdent: 'TSTWP',
          distanceNm: 35.2,
          routeType: 'RNAV',
        },
      ],
    },
  ],
};

function cycleStatusTag(status: AiracCycleSummary['status']): JSX.Element {
  if (status === 'ACTIVE') return <Tag color="green">ACTIVE</Tag>;
  if (status === 'DRAFT') return <Tag color="grey">DRAFT</Tag>;
  return <Tag color="orange">EXPIRED</Tag>;
}

function AiracTab({ canWrite }: { canWrite: boolean }): JSX.Element {
  const queryClient = useQueryClient();
  const [importVisible, setImportVisible] = useState(false);
  const [airacCode, setAiracCode] = useState('');
  const [effectiveFrom, setEffectiveFrom] = useState('');
  const [effectiveTo, setEffectiveTo] = useState('');
  const [file, setFile] = useState<File | null>(null);
  const [importError, setImportError] = useState<string | null>(null);
  const [importJob, setImportJob] = useState<AiracImportJob | null>(null);

  const query = useQuery({
    queryKey: ['navdata', 'cycles'],
    queryFn: () => listAiracCycles(),
  });

  const refresh = () => {
    void queryClient.invalidateQueries({ queryKey: ['navdata'] });
  };

  const importMutation = useMutation({
    mutationFn: (input: {
      file: File;
      airacCode: string;
      effectiveFrom: string;
      effectiveTo: string;
    }) => createAiracImport(input),
    onSuccess: (response) => {
      const job = response.data;
      setImportJob(job);
      refresh();
      if (job.status === 'COMPLETED') {
        Toast.success('AIRAC 数据校验通过，已生成 DRAFT 周期');
      } else {
        Toast.error('AIRAC 数据校验未通过，请查看错误明细');
      }
    },
    onError: (error) => setImportError(resolveApiError(error, '导入 AIRAC 数据失败')),
  });

  const publishMutation = useMutation({
    mutationFn: (id: string) => publishAiracCycle(id),
    onSuccess: (response) => {
      Toast.success(`AIRAC 周期 ${response.data.airacCode} 已发布并生效`);
      refresh();
    },
    onError: (error) => Toast.error(resolveApiError(error, '发布 AIRAC 周期失败')),
  });

  const openImport = () => {
    setAiracCode('');
    setEffectiveFrom('');
    setEffectiveTo('');
    setFile(null);
    setImportError(null);
    setImportJob(null);
    setImportVisible(true);
  };

  const handleImport = () => {
    setImportError(null);
    if (!/^[0-9]{4}$/.test(airacCode.trim())) {
      setImportError('AIRAC 代码必须为 4 位数字（如 2701）');
      return;
    }
    const fromTime = Date.parse(effectiveFrom);
    const toTime = Date.parse(effectiveTo);
    if (Number.isNaN(fromTime) || Number.isNaN(toTime) || fromTime >= toTime) {
      setImportError('请填写有效的生效开始与结束时间（ISO 8601，如 2027-01-01T00:00:00Z）');
      return;
    }
    if (!file) {
      setImportError('请选择要上传的 .json 或 .zip 文件');
      return;
    }
    const lowerName = file.name.toLowerCase();
    if (!lowerName.endsWith('.json') && !lowerName.endsWith('.zip')) {
      setImportError('仅支持上传 .json 或 .zip 文件');
      return;
    }
    importMutation.mutate({
      file,
      airacCode: airacCode.trim(),
      effectiveFrom: new Date(fromTime).toISOString(),
      effectiveTo: new Date(toTime).toISOString(),
    });
  };

  const downloadTemplate = () => {
    const blob = new Blob([JSON.stringify(AIRAC_TEMPLATE, null, 2)], {
      type: 'application/json',
    });
    const url = URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.href = url;
    link.download = 'airac-template.json';
    link.click();
    URL.revokeObjectURL(url);
  };

  const columns: ColumnProps<AiracCycleSummary>[] = [
    {
      title: 'AIRAC 代码',
      dataIndex: 'airacCode',
      width: 130,
      render: (value) => <span className="mono">{String(value)}</span>,
    },
    {
      title: '状态',
      dataIndex: 'status',
      width: 100,
      render: (_value, record) => cycleStatusTag(record.status),
    },
    {
      title: '生效开始（UTC）',
      dataIndex: 'effectiveFrom',
      width: 190,
      render: (value) => formatUtc(value as string),
    },
    {
      title: '生效结束（UTC）',
      dataIndex: 'effectiveTo',
      width: 190,
      render: (value) => formatUtc(value as string),
    },
    {
      title: '发布时间（UTC）',
      dataIndex: 'publishedAt',
      width: 190,
      render: (value) => formatUtc(value as string | null | undefined),
    },
    {
      title: '数据量（机场 / 航路 / 航路点）',
      dataIndex: 'airports',
      width: 220,
      render: (_value, record) => `${record.airports} / ${record.airways} / ${record.waypoints}`,
    },
    ...(canWrite
      ? [
          {
            title: '操作',
            dataIndex: 'id',
            width: 110,
            fixed: 'right' as const,
            render: (_value: unknown, record: AiracCycleSummary) =>
              record.status === 'DRAFT' ? (
                <Popconfirm
                  title={`发布 AIRAC 周期 ${record.airacCode}？`}
                  content="发布后将用该周期的暂存数据更新机场、航路与航路点，并将当前 ACTIVE 周期标记为 EXPIRED。"
                  onConfirm={() => publishMutation.mutate(record.id)}
                >
                  <Button
                    size="small"
                    theme="solid"
                    type="primary"
                    loading={publishMutation.isPending && publishMutation.variables === record.id}
                  >
                    发布
                  </Button>
                </Popconfirm>
              ) : (
                <Text type="tertiary" size="small">
                  —
                </Text>
              ),
          },
        ]
      : []),
  ];

  const rows = query.data?.data.items ?? [];

  return (
    <div className="stack-gap">
      <div
        style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: 12 }}
      >
        <Text type="tertiary" size="small">
          AIRAC 参考数据为全局生效周期；导入仅暂存为 DRAFT，发布后才会写入并切换当前 ACTIVE 周期。
        </Text>
        {canWrite ? (
          <div style={{ display: 'flex', gap: 8 }}>
            <Button onClick={downloadTemplate}>下载 JSON 模板</Button>
            <Button theme="solid" type="primary" onClick={openImport}>
              导入 AIRAC 数据
            </Button>
          </div>
        ) : null}
      </div>

      {query.error ? (
        <Banner
          type="danger"
          description={resolveApiError(query.error, 'AIRAC 周期加载失败')}
          closeIcon={null}
        />
      ) : null}

      <Table<AiracCycleSummary>
        rowKey="id"
        columns={columns}
        dataSource={rows}
        loading={query.isLoading || query.isFetching}
        empty="暂无 AIRAC 周期"
        scroll={{ x: 1120 }}
        pagination={false}
      />

      <Modal
        visible={importVisible}
        title="导入 AIRAC 数据（JSON / ZIP）"
        width={680}
        onCancel={() => {
          if (importMutation.isPending) return;
          setImportVisible(false);
        }}
        footer={
          <div style={{ display: 'flex', justifyContent: 'flex-end', gap: 8 }}>
            {importJob?.status === 'COMPLETED' ? (
              <Button theme="solid" type="primary" onClick={() => setImportVisible(false)}>
                完成
              </Button>
            ) : (
              <>
                <Button disabled={importMutation.isPending} onClick={() => setImportVisible(false)}>
                  取消
                </Button>
                <Button
                  theme="solid"
                  type="primary"
                  loading={importMutation.isPending}
                  onClick={handleImport}
                >
                  开始导入
                </Button>
              </>
            )}
          </div>
        }
      >
        {importError ? (
          <Banner
            type="danger"
            description={importError}
            closeIcon={null}
            style={{ marginBottom: 12 }}
          />
        ) : null}

        {importJob ? (
          <div className="stack-gap">
            <Banner
              type={importJob.status === 'COMPLETED' ? 'success' : 'danger'}
              description={
                importJob.status === 'COMPLETED'
                  ? `导入任务 ${importJob.id} 校验通过：已处理 ${importJob.processed} 条数据，并生成/更新 DRAFT 周期 ${importJob.airacCode}。`
                  : `导入任务 ${importJob.id} 校验失败：已处理 ${importJob.processed} 条，其中 ${importJob.failed} 条无效。未创建或更新 DRAFT 周期。`
              }
              closeIcon={null}
            />
            {importJob.errors.length > 0 ? (
              <Table
                size="small"
                rowKey={(record?: unknown) => {
                  const item = record as { row: number; field: string; message: string };
                  return `${item.row}-${item.field}-${item.message}`;
                }}
                columns={[
                  { title: '行', dataIndex: 'row', width: 70 },
                  { title: '字段', dataIndex: 'field', width: 200 },
                  { title: '错误信息', dataIndex: 'message' },
                ]}
                dataSource={importJob.errors}
                pagination={false}
              />
            ) : null}
            {importJob.status === 'FAILED' ? (
              <Button
                onClick={() => {
                  setImportJob(null);
                  setImportError(null);
                }}
              >
                返回修改
              </Button>
            ) : null}
          </div>
        ) : (
          <>
            <div className="form-grid">
              <div className="form-field">
                <label htmlFor="airac-code">AIRAC 代码</label>
                <Input
                  id="airac-code"
                  value={airacCode}
                  onChange={setAiracCode}
                  placeholder="如 2701"
                  maxLength={4}
                />
              </div>
              <div className="form-field">
                <label htmlFor="airac-file">数据文件（.json 或 .zip，≤20MB）</label>
                <input
                  id="airac-file"
                  type="file"
                  accept=".json,.zip,application/json,application/zip"
                  onChange={(event) => setFile(event.target.files?.[0] ?? null)}
                />
              </div>
              <div className="form-field">
                <label htmlFor="airac-from">生效开始（ISO 8601 UTC）</label>
                <Input
                  id="airac-from"
                  value={effectiveFrom}
                  onChange={setEffectiveFrom}
                  placeholder="2027-01-01T00:00:00Z"
                />
              </div>
              <div className="form-field">
                <label htmlFor="airac-to">生效结束（ISO 8601 UTC）</label>
                <Input
                  id="airac-to"
                  value={effectiveTo}
                  onChange={setEffectiveTo}
                  placeholder="2027-02-28T23:59:59Z"
                />
              </div>
            </div>
            <Text type="tertiary" size="small" style={{ display: 'block', marginTop: 12 }}>
              JSON 文件顶层可包含 airports、waypoints、airways 数组；ZIP 可内含 data.json，或
              UTF-8 CSV（首行表头）：airports.csv、waypoints.csv、airways.csv，以及可选的
              runways.csv、airway_segments.csv（可选列留空使用默认值）。ZIP 解压后总大小不超过
              20MB；校验失败时返回前 20 条错误，且不会生成 DRAFT 周期。可先点击“下载 JSON
              模板”参考字段格式。
            </Text>
          </>
        )}
      </Modal>
    </div>
  );
}

/* --------------------------------- 页面 ---------------------------------- */

export function NavdataPage(): JSX.Element {
  const me = useAuthStore((state) => state.me);
  const canRead = me?.permissions.includes('navdata:read') ?? false;
  const canWrite = me?.permissions.includes('navdata:write') ?? false;
  const [activeTab, setActiveTab] = useState('airports');

  return (
    <Layout>
      <AdminHeader active="navdata" />
      <Content className="dashboard-content page-content">
        <Banner
          className="demo-notice"
          type="info"
          description="演示数据，非签派依据（DEMO_DATA_NOT_FOR_DISPATCH）。航空基础数据为全局参考数据；AIRAC 导入会先暂存为 DRAFT，发布后才切换生效周期。"
          closeIcon={null}
        />
        {!canRead ? (
          <Banner
            type="warning"
            description="当前账号缺少 navdata:read 权限，无法浏览航空基础数据；写入操作需要 navdata:write 权限。"
            closeIcon={null}
          />
        ) : (
          <Tabs type="line" activeKey={activeTab} onChange={(key) => setActiveTab(String(key))}>
            <Tabs.TabPane tab="机场" itemKey="airports">
              <AirportsTab canWrite={canWrite} />
            </Tabs.TabPane>
            <Tabs.TabPane tab="航路" itemKey="airways">
              <AirwaysTab canWrite={canWrite} />
            </Tabs.TabPane>
            <Tabs.TabPane tab="航路点" itemKey="waypoints">
              <WaypointsTab canWrite={canWrite} />
            </Tabs.TabPane>
            <Tabs.TabPane tab="AIRAC 周期与导入" itemKey="airac">
              <AiracTab canWrite={canWrite} />
            </Tabs.TabPane>
          </Tabs>
        )}
      </Content>
    </Layout>
  );
}
