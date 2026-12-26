import { useEffect, useMemo, useState } from 'react';
import { Link, useNavigate, useParams, useSearchParams } from 'react-router-dom';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { toast } from 'sonner';
import {
  Archive,
  ArrowLeft,
  Calculator,
  CloudSun,
  Copy,
  Download,
  FileText,
  Fuel,
  GitCompareArrows,
  History,
  Loader2,
  Pencil,
  Plane,
  RefreshCw,
  Route as RouteIcon,
  ShieldAlert,
  Timer,
  Trash2,
} from 'lucide-react';
import {
  deleteFlightPlan,
  getFlightPlan,
  getFlightPlanVersion,
  listFlightPlanVersions,
  recalculateFlightPlan,
  type flightplanModels,
} from '@aerotally/api-client';
import { exportOfp } from '@/lib/export-ofp';
import { ConfirmDialog } from '@/components/ConfirmDialog';
import { Pill, PlanStatusBadge } from '@/components/StatusBadge';
import {
  AlternatesWeatherPanel,
  EtopsPanel,
  FuelWeightPanel,
  LegsTable,
  SummaryCards,
  TrajectoryPanel,
  WarningsPanel,
} from '@/components/plans/ResultPanels';
import { RouteMapCard } from '@/components/plans/RouteMapCard';
import { Alert } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card';
import { Select } from '@/components/ui/select';
import { extractApiError, resolveApiError } from '@/lib/api-error';
import { formatKg, formatNm, useFormatUtc } from '@/lib/format';
import { useTimeZoneLabel } from '@/store/timezone';
import { idempotencyHeaders, newIdempotencyKey } from '@/lib/idempotency';
import { usePermission } from '@/lib/permissions';
import { buildCompareHref } from '@/pages/compare-params';
import { cn } from '@/lib/utils';

type DetailTab = 'legs' | 'trajectory' | 'etops' | 'fuel' | 'weather' | 'versions';
const TABS: ReadonlyArray<DetailTab> = ['legs', 'trajectory', 'etops', 'fuel', 'weather', 'versions'];
type ConfirmAction = 'recalc' | 'compute' | 'delete' | 'archive';

function parseTab(raw: string | null): DetailTab {
  return TABS.includes(raw as DetailTab) ? (raw as DetailTab) : 'legs';
}

function triggerActionLabel(action: string): string {
  if (action === 'CREATE') return '首次计算';
  if (action === 'RECALCULATE') return '重新计算';
  return action;
}

function InputParams({ plan }: { plan: flightplanModels.FlightPlanDetail }): JSX.Element {
  const formatUtc = useFormatUtc();
  const tzLabel = useTimeZoneLabel();
  const input = plan.input;
  const rows: Array<{ label: string; value: string }> = [
    { label: '航路模式', value: input.routeMode === 'AIRWAY' ? '航路（AIRWAY）' : '大圆直飞（GREAT CIRCLE）' },
    { label: `ETD（${tzLabel}）`, value: formatUtc(input.etdUtc) },
    { label: '机型 / 机号', value: `${input.aircraftType}${input.registration ? ` / ${input.registration}` : ''}` },
    { label: '业载', value: formatKg(input.payloadKg) },
    { label: '成本指数', value: String(input.costIndex) },
    { label: '巡航高度', value: `${input.cruiseAltitudeFt.toLocaleString('en-US')} ft` },
    { label: '燃油政策', value: input.fuelPolicyId },
    { label: '额外油量', value: formatKg(input.extraFuelKg ?? 0) },
    {
      label: '备降机场',
      value: input.alternateIcao
        ? `${input.alternateIcao}（半径 ${input.alternateRadiusNm ?? 200} NM）`
        : `自动推荐（半径 ${input.alternateRadiusNm ?? 200} NM）`,
    },
    {
      label: 'ETOPS',
      value: input.etopsMinutes && input.etopsMinutes > 0 ? `${input.etopsMinutes} 分钟` : '关闭',
    },
    {
      label: '航路',
      value:
        input.routeMode === 'AIRWAY'
          ? input.routeText || '—'
          : input.routeText || '大圆直飞（忽略航路文本）',
    },
  ];
  return (
    <Card className="w-full">
      <CardHeader className="p-4 pb-2">
        <CardTitle className="text-sm">计划参数</CardTitle>
      </CardHeader>
      <CardContent className="p-4 pt-1">
        <dl className="grid w-full grid-cols-2 gap-x-6 gap-y-3 text-xs sm:grid-cols-3 xl:grid-cols-5">
          {rows.map((row) => (
            <div key={row.label} className="min-w-0">
              <dt className="text-muted-foreground">{row.label}</dt>
              <dd className="mt-0.5 truncate font-medium text-foreground" title={row.value}>
                {row.value}
              </dd>
            </div>
          ))}
        </dl>
      </CardContent>
    </Card>
  );
}

function EmptyResult({
  onCompute,
  canCompute,
  label = '尚未计算',
}: {
  onCompute?: () => void;
  canCompute: boolean;
  label?: string;
}): JSX.Element {
  return (
    <div className="flex flex-col items-center gap-3 px-4 py-12 text-center">
      <Calculator className="h-8 w-8 text-muted-foreground/60" aria-hidden />
      <div>
        <p className="text-sm font-medium">{label}</p>
        <p className="mt-1 text-xs text-muted-foreground">
          当前计划为草稿，计算后将生成航段、燃油、重量、备降与气象结果。
        </p>
      </div>
      {canCompute && onCompute ? (
        <Button size="sm" onClick={onCompute}>
          <Calculator className="h-4 w-4" aria-hidden />
          立即计算
        </Button>
      ) : null}
    </div>
  );
}

export function PlanDetailPage(): JSX.Element {
  const formatUtc = useFormatUtc();
  const { id } = useParams<{ id: string }>();
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const [searchParams, setSearchParams] = useSearchParams();
  const tab = parseTab(searchParams.get('tab'));
  const [selectedVersion, setSelectedVersion] = useState<number | null>(null);
  const [compareLeft, setCompareLeft] = useState<number | null>(null);
  const [compareRight, setCompareRight] = useState<number | null>(null);
  const [selectedLegSeq, setSelectedLegSeq] = useState<number | null>(null);
  const [confirmAction, setConfirmAction] = useState<ConfirmAction | null>(null);
  const [exportingKey, setExportingKey] = useState<string | null>(null);

  const canCreate = usePermission('flightplan:create');
  const canUpdate = usePermission('flightplan:update');
  const canDelete = usePermission('flightplan:delete');
  const canExport = usePermission('flightplan:export');

  const detailQuery = useQuery({
    queryKey: ['flight-plan', id],
    queryFn: async () => {
      const response = await getFlightPlan(id as string);
      if (!response.data) throw new Error('计划数据为空');
      return response.data;
    },
    enabled: Boolean(id),
  });
  const plan = detailQuery.data;
  const currentResultVersion = plan?.result?.meta?.version ?? null;

  useEffect(() => {
    setSelectedLegSeq(null);
  }, [id, currentResultVersion]);

  const versionsQuery = useQuery({
    queryKey: ['flight-plan', id, 'versions'],
    queryFn: async () => {
      const response = await listFlightPlanVersions(id as string);
      return response.data?.items ?? [];
    },
    enabled: Boolean(id) && tab === 'versions',
  });
  const versions = useMemo(() => versionsQuery.data ?? [], [versionsQuery.data]);
  const sortedVersions = useMemo(
    () => [...versions].sort((a, b) => b.version - a.version),
    [versions],
  );

  useEffect(() => {
    if (tab !== 'versions' || sortedVersions.length === 0) return;
    setCompareLeft((prev) =>
      prev != null && sortedVersions.some((item) => item.version === prev)
        ? prev
        : sortedVersions[0].version,
    );
    setCompareRight((prev) =>
      prev != null && sortedVersions.some((item) => item.version === prev)
        ? prev
        : (sortedVersions[1]?.version ?? sortedVersions[0].version),
    );
  }, [tab, sortedVersions]);

  useEffect(() => {
    if (tab !== 'versions' || selectedVersion !== null || versions.length === 0) return;
    setSelectedVersion(Math.max(...versions.map((item) => item.version)));
  }, [tab, selectedVersion, versions]);

  const versionDetailQuery = useQuery({
    queryKey: ['flight-plan', id, 'version', selectedVersion],
    queryFn: async () => {
      const response = await getFlightPlanVersion(id as string, selectedVersion as number);
      if (!response.data) throw new Error('版本数据为空');
      return response.data;
    },
    enabled: Boolean(id) && tab === 'versions' && selectedVersion !== null,
  });

  const recalcMutation = useMutation({
    mutationFn: () =>
      recalculateFlightPlan(id as string, {
        headers: idempotencyHeaders(newIdempotencyKey()),
      }),
    onSuccess: async (response) => {
      const version = response.data?.version;
      const action = plan?.status === 'DRAFT' ? '生成' : '重新计算';
      toast.success(`计划已${action}${version ? `（v${version}）` : ''}`);
      setConfirmAction(null);
      setSelectedVersion(null);
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ['flight-plan', id] }),
        queryClient.invalidateQueries({ queryKey: ['flight-plans'] }),
        queryClient.invalidateQueries({ queryKey: ['workspace'] }),
      ]);
    },
    onError: (error) => {
      toast.error(resolveApiError(error, '计算失败，请稍后重试'));
    },
  });

  const deleteMutation = useMutation({
    mutationFn: () => deleteFlightPlan(id as string),
    onSuccess: async () => {
      const wasDraft = plan?.status === 'DRAFT';
      toast.success(wasDraft ? '草稿已删除' : '计划已归档');
      setConfirmAction(null);
      if (wasDraft) {
        navigate('/plans', { replace: true });
        await Promise.all([
          queryClient.invalidateQueries({ queryKey: ['flight-plans'] }),
          queryClient.invalidateQueries({ queryKey: ['workspace'] }),
        ]);
        return;
      }
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ['flight-plan', id] }),
        queryClient.invalidateQueries({ queryKey: ['flight-plans'] }),
        queryClient.invalidateQueries({ queryKey: ['workspace'] }),
      ]);
    },
    onError: (error) => {
      toast.error(resolveApiError(error, '操作失败，请稍后重试'));
    },
  });

  const setTab = (next: DetailTab) => {
    const nextParams = new URLSearchParams(searchParams);
    if (next === 'legs') nextParams.delete('tab');
    else nextParams.set('tab', next);
    setSearchParams(nextParams, { replace: true });
  };

  const handleExport = async (format: 'html' | 'pdf', version?: number) => {
    if (!plan) return;
    const key = version != null ? `${format}-v${version}` : format;
    setExportingKey(key);
    try {
      await exportOfp(plan.id, plan.planNo, format, version);
      toast.success(
        `已生成 ${plan.planNo}${version != null ? ` v${version}` : ''} 的 ${format.toUpperCase()} OFP`,
      );
    } catch (error) {
      const parsed = extractApiError(error, '导出 OFP 失败，请稍后重试');
      toast.error(parsed.message);
    } finally {
      setExportingKey(null);
    }
  };

  if (detailQuery.isLoading) {
    return (
      <div className="w-full space-y-4">
        <div className="h-8 w-56 animate-pulse rounded bg-secondary/60" />
        <div className="h-24 w-full animate-pulse rounded-lg bg-secondary/60" />
        <div className="grid grid-cols-2 gap-3 sm:grid-cols-4 xl:grid-cols-7">
          {Array.from({ length: 7 }).map((_, index) => (
            <div key={index} className="h-24 animate-pulse rounded-lg bg-secondary/60" />
          ))}
        </div>
        <div className="h-64 w-full animate-pulse rounded-lg bg-secondary/60" />
      </div>
    );
  }

  if (detailQuery.isError || !plan) {
    const parsed = extractApiError(detailQuery.error, '加载计划详情失败');
    const notFound = parsed.status === 404 || parsed.code === 'NOT_FOUND';
    const forbidden = parsed.status === 403 || parsed.code === 'FORBIDDEN';
    return (
      <div className="flex w-full flex-col items-center justify-center gap-4 rounded-lg border border-border bg-card px-6 py-16 text-center">
        <ShieldAlert className="h-10 w-10 text-muted-foreground/60" aria-hidden />
        <div>
          <h1 className="text-lg font-semibold">
            {notFound ? '计划不存在或无权访问' : forbidden ? '无权访问该计划' : '加载计划失败'}
          </h1>
          <p className="mt-1 text-sm text-muted-foreground">
            {notFound
              ? '该计划可能已被删除，或您没有访问权限。'
              : forbidden
                ? '当前角色缺少 flightplan:read 权限，请联系租户管理员。'
                : parsed.message}
          </p>
        </div>
        <div className="flex items-center gap-2">
          <Link
            to="/plans"
            className="inline-flex h-9 items-center justify-center gap-2 rounded-md border border-input bg-card px-4 text-sm font-medium transition-colors hover:bg-secondary"
          >
            <ArrowLeft className="h-4 w-4" aria-hidden />
            返回计划库
          </Link>
          {!notFound && !forbidden ? (
            <Button variant="outline" size="sm" className="h-9" onClick={() => void detailQuery.refetch()}>
              <RefreshCw className="h-3.5 w-3.5" aria-hidden />
              重试
            </Button>
          ) : null}
        </div>
      </div>
    );
  }

  const result = plan.result ?? null;
  const confirmBusy = recalcMutation.isPending || deleteMutation.isPending;
  const activeVersionDetail = versionDetailQuery.data;

  const tabs: Array<{ id: DetailTab; label: string; icon: typeof RouteIcon; badge?: string }> = [
    { id: 'legs', label: '航路分段', icon: RouteIcon, badge: result ? String(result.legs.length) : undefined },
    {
      id: 'trajectory',
      label: '4D 航迹',
      icon: Timer,
      badge: result?.trajectory ? String(result.trajectory.length) : undefined,
    },
    {
      id: 'etops',
      label: 'ETOPS',
      icon: ShieldAlert,
      badge: result?.etops?.enabled ? `${result.etops.ruleTimeMin} min` : undefined,
    },
    { id: 'fuel', label: '燃油与重量', icon: Fuel },
    { id: 'weather', label: '备降与气象', icon: CloudSun },
    { id: 'versions', label: '版本历史', icon: History },
  ];

  return (
    <div className="w-full space-y-4">
      <div>
        <Link
          to="/plans"
          className="mb-2 inline-flex items-center gap-1.5 text-xs font-medium text-muted-foreground hover:text-foreground"
        >
          <ArrowLeft className="h-3.5 w-3.5" aria-hidden />
          返回计划库
        </Link>
        <Card className="w-full">
          <CardContent className="flex flex-col gap-4 p-5 xl:flex-row xl:items-center xl:justify-between">
            <div className="min-w-0 space-y-2">
              <div className="flex flex-wrap items-center gap-2">
                <h1 className="font-mono text-xl font-semibold tracking-tight">{plan.planNo}</h1>
                <PlanStatusBadge status={plan.status} />
                <Pill>v{plan.version}</Pill>
                {result?.meta?.stale ? <Pill tone="warning">天气快照已过期</Pill> : null}
              </div>
              <p className="flex flex-wrap items-center gap-2 text-base font-medium">
                <span>{plan.input.origin}</span>
                <Plane className="h-4 w-4 text-muted-foreground" aria-hidden />
                <span>{plan.input.destination}</span>
                <span className="text-sm font-normal text-muted-foreground">
                  {plan.input.aircraftType}
                  {plan.input.registration ? ` / ${plan.input.registration}` : ''}
                </span>
              </p>
              <p className="flex flex-wrap gap-x-4 gap-y-1 text-xs text-muted-foreground">
                <span>ETD {formatUtc(plan.input.etdUtc)}</span>
                <span>创建时间 {formatUtc(plan.createdAt)}</span>
                <span>更新时间 {formatUtc(plan.updatedAt)}</span>
                {plan.createdBy ? <span>创建人 {plan.createdBy}</span> : null}
              </p>
            </div>

            <div className="flex shrink-0 flex-wrap items-center gap-2">
              {plan.status === 'DRAFT' ? (
                <>
                  {canUpdate ? (
                    <Link
                      to={`/plans/${plan.id}/edit`}
                      className="inline-flex h-9 items-center justify-center gap-2 rounded-md bg-primary px-3.5 text-sm font-medium text-primary-foreground shadow-sm transition-colors hover:bg-primary/90"
                    >
                      <Pencil className="h-4 w-4" aria-hidden />
                      编辑草稿
                    </Link>
                  ) : null}
                  {canUpdate ? (
                    <Button size="sm" className="h-9" onClick={() => setConfirmAction('compute')}>
                      <Calculator className="h-4 w-4" aria-hidden />
                      计算并生成
                    </Button>
                  ) : null}
                  {canDelete ? (
                    <Button
                      variant="outline"
                      size="sm"
                      className="h-9 text-destructive hover:text-destructive"
                      onClick={() => setConfirmAction('delete')}
                    >
                      <Trash2 className="h-4 w-4" aria-hidden />
                      删除草稿
                    </Button>
                  ) : null}
                </>
              ) : null}

              {plan.status === 'CALCULATED' ? (
                <>
                  {canUpdate ? (
                    <Button
                      variant="outline"
                      size="sm"
                      className="h-9"
                      onClick={() => setConfirmAction('recalc')}
                    >
                      <Calculator className="h-4 w-4" aria-hidden />
                      重算
                    </Button>
                  ) : null}
                  {canCreate ? (
                    <Link
                      to={`/plans/new?copyFrom=${encodeURIComponent(plan.id)}`}
                      className="inline-flex h-9 items-center justify-center gap-2 rounded-md border border-input bg-card px-3.5 text-sm font-medium transition-colors hover:bg-secondary"
                    >
                      <Copy className="h-4 w-4" aria-hidden />
                      复制
                    </Link>
                  ) : null}
                  {canExport ? (
                    <>
                      <Button
                        variant="outline"
                        size="sm"
                        className="h-9"
                        disabled={exportingKey !== null}
                        onClick={() => void handleExport('html')}
                      >
                        {exportingKey === 'html' ? (
                          <Loader2 className="h-4 w-4 animate-spin" aria-hidden />
                        ) : (
                          <FileText className="h-4 w-4" aria-hidden />
                        )}
                        OFP HTML
                      </Button>
                      <Button
                        variant="outline"
                        size="sm"
                        className="h-9"
                        disabled={exportingKey !== null}
                        onClick={() => void handleExport('pdf')}
                      >
                        {exportingKey === 'pdf' ? (
                          <Loader2 className="h-4 w-4 animate-spin" aria-hidden />
                        ) : (
                          <Download className="h-4 w-4" aria-hidden />
                        )}
                        OFP PDF
                      </Button>
                    </>
                  ) : null}
                  {canDelete ? (
                    <Button
                      variant="outline"
                      size="sm"
                      className="h-9 text-destructive hover:text-destructive"
                      onClick={() => setConfirmAction('archive')}
                    >
                      <Archive className="h-4 w-4" aria-hidden />
                      归档
                    </Button>
                  ) : null}
                </>
              ) : null}

              {plan.status === 'ARCHIVED' && canCreate ? (
                <Link
                  to={`/plans/new?copyFrom=${encodeURIComponent(plan.id)}`}
                  className="inline-flex h-9 items-center justify-center gap-2 rounded-md border border-input bg-card px-3.5 text-sm font-medium transition-colors hover:bg-secondary"
                >
                  <Copy className="h-4 w-4" aria-hidden />
                  复制为新计划
                </Link>
              ) : null}
            </div>
          </CardContent>
        </Card>
      </div>

      <Alert variant="warning" className="flex items-start gap-2">
        <ShieldAlert className="mt-0.5 h-4 w-4 shrink-0 text-warning" aria-hidden />
        <span>
          演示数据（DEMO_DATA_NOT_FOR_DISPATCH）· 本页所有计算结果均为演示用途，不作为实际飞行或签派依据。
        </span>
      </Alert>

      <InputParams plan={plan} />

      <RouteMapCard
        plan={plan}
        result={result}
        selectedLegSeq={selectedLegSeq}
        onSelectLeg={(seq) => {
          setSelectedLegSeq(seq);
          if (seq !== null && tab !== 'legs') setTab('legs');
        }}
        canCompute={plan.status === 'DRAFT' && canUpdate}
        onCompute={() => setConfirmAction('compute')}
      />

      {result ? (
        <>
          <SummaryCards result={result} />
          {result.meta ? (
            <p className="flex flex-wrap items-center gap-x-4 gap-y-1 px-1 text-xs text-muted-foreground">
              <span>计算时间 {formatUtc(result.meta.calculatedAt)}</span>
              <span>AIRAC {result.meta.navdataCycle}</span>
              <span>天气快照 {formatUtc(result.meta.weatherSnapshotAt)}</span>
              {result.meta.version != null ? <span>结果版本 v{result.meta.version}</span> : null}
            </p>
          ) : null}
          <WarningsPanel warnings={result.warnings} />
        </>
      ) : null}

      <Card className="w-full overflow-hidden">
        <div className="flex w-full items-center gap-1 overflow-x-auto border-b border-border px-2 pt-1 sm:px-4">
          {tabs.map(({ id: tabId, label, icon: Icon, badge }) => (
            <button
              key={tabId}
              type="button"
              role="tab"
              aria-selected={tab === tabId}
              onClick={() => setTab(tabId)}
              className={cn(
                'inline-flex shrink-0 items-center gap-2 border-b-2 px-3 py-3 text-sm font-medium transition-colors',
                tab === tabId
                  ? 'border-primary text-foreground'
                  : 'border-transparent text-muted-foreground hover:text-foreground',
              )}
            >
              <Icon className="h-4 w-4" aria-hidden />
              {label}
              {badge ? (
                <span className="rounded-full bg-secondary px-1.5 py-0.5 text-[10px] tabular-nums text-muted-foreground">
                  {badge}
                </span>
              ) : null}
            </button>
          ))}
        </div>

        <div className="w-full p-4 sm:p-5">
          {tab === 'legs' ? (
            result ? (
              <LegsTable
                legs={result.legs}
                selectedLegSeq={selectedLegSeq}
                onSelectLeg={setSelectedLegSeq}
              />
            ) : (
              <EmptyResult
                canCompute={plan.status === 'DRAFT' && canUpdate}
                onCompute={() => setConfirmAction('compute')}
                label="尚未计算，暂无航段"
              />
            )
          ) : null}

          {tab === 'trajectory' ? (
            result ? (
              <TrajectoryPanel trajectory={result.trajectory ?? []} />
            ) : (
              <EmptyResult
                canCompute={plan.status === 'DRAFT' && canUpdate}
                onCompute={() => setConfirmAction('compute')}
                label="尚未计算，暂无 4D 航迹"
              />
            )
          ) : null}

          {tab === 'etops' ? (
            result ? (
              <EtopsPanel etops={result.etops ?? null} />
            ) : (
              <EmptyResult
                canCompute={plan.status === 'DRAFT' && canUpdate}
                onCompute={() => setConfirmAction('compute')}
                label="尚未计算，暂无 ETOPS 评估"
              />
            )
          ) : null}

          {tab === 'fuel' ? (
            result ? (
              <FuelWeightPanel fuel={result.fuel} weight={result.weight} />
            ) : (
              <EmptyResult
                canCompute={plan.status === 'DRAFT' && canUpdate}
                onCompute={() => setConfirmAction('compute')}
                label="尚未计算，暂无燃油与重量结果"
              />
            )
          ) : null}

          {tab === 'weather' ? (
            result ? (
              <AlternatesWeatherPanel alternates={result.alternates} weather={result.weather} />
            ) : (
              <EmptyResult
                canCompute={plan.status === 'DRAFT' && canUpdate}
                onCompute={() => setConfirmAction('compute')}
                label="尚未计算，暂无备降与气象数据"
              />
            )
          ) : null}

          {tab === 'versions' ? (
            <div className="w-full space-y-4">
              {versionsQuery.isLoading ? (
                <div className="space-y-2">
                  {Array.from({ length: 3 }).map((_, index) => (
                    <div key={index} className="h-12 animate-pulse rounded-md bg-secondary/60" />
                  ))}
                </div>
              ) : versionsQuery.isError ? (
                <div className="flex flex-col items-center gap-3 py-10 text-center">
                  <p className="text-sm text-destructive">
                    {resolveApiError(versionsQuery.error, '加载版本历史失败')}
                  </p>
                  <Button variant="outline" size="sm" onClick={() => void versionsQuery.refetch()}>
                    <RefreshCw className="h-3.5 w-3.5" aria-hidden />
                    重试
                  </Button>
                </div>
              ) : versions.length === 0 ? (
                <div className="flex flex-col items-center gap-2 py-10 text-center">
                  <History className="h-8 w-8 text-muted-foreground/60" aria-hidden />
                  <p className="text-sm font-medium">暂无版本历史</p>
                  <p className="text-xs text-muted-foreground">
                    {plan.status === 'DRAFT'
                      ? '草稿尚未计算，生成结果后将保留版本快照。'
                      : '尚未生成任何计算版本。'}
                  </p>
                </div>
              ) : (
                <>
                {sortedVersions.length >= 2 ? (
                  <Card className="w-full">
                    <CardContent className="flex flex-wrap items-end gap-3 p-4">
                      <div className="flex items-center gap-2 text-sm font-semibold">
                        <GitCompareArrows className="h-4 w-4 text-muted-foreground" aria-hidden />
                        版本对比
                      </div>
                      <div className="space-y-1">
                        <label
                          htmlFor="compare-version-left"
                          className="text-[11px] font-medium text-muted-foreground"
                        >
                          版本 A（基准）
                        </label>
                        <Select
                          id="compare-version-left"
                          className="h-9 w-[130px] text-xs"
                          value={compareLeft ?? ''}
                          onChange={(event) => setCompareLeft(Number.parseInt(event.target.value, 10))}
                        >
                          {sortedVersions.map((item) => (
                            <option key={item.version} value={item.version}>
                              v{item.version}
                            </option>
                          ))}
                        </Select>
                      </div>
                      <div className="space-y-1">
                        <label
                          htmlFor="compare-version-right"
                          className="text-[11px] font-medium text-muted-foreground"
                        >
                          版本 B（对比）
                        </label>
                        <Select
                          id="compare-version-right"
                          className="h-9 w-[130px] text-xs"
                          value={compareRight ?? ''}
                          onChange={(event) => setCompareRight(Number.parseInt(event.target.value, 10))}
                        >
                          {sortedVersions.map((item) => (
                            <option key={item.version} value={item.version}>
                              v{item.version}
                            </option>
                          ))}
                        </Select>
                      </div>
                      <Button
                        type="button"
                        className="h-9"
                        disabled={compareLeft == null || compareRight == null || compareLeft === compareRight}
                        title={
                          compareLeft === compareRight
                            ? '请选择两个不同的版本进行对比'
                            : '对比所选两个版本'
                        }
                        onClick={() => {
                          if (compareLeft == null || compareRight == null) return;
                          navigate(
                            buildCompareHref(
                              { planId: id as string, version: compareLeft },
                              { planId: id as string, version: compareRight },
                            ),
                          );
                        }}
                      >
                        <GitCompareArrows className="h-4 w-4" aria-hidden />
                        对比所选版本
                      </Button>
                      {compareLeft === compareRight ? (
                        <p className="text-[11px] text-muted-foreground">请选择两个不同的版本。</p>
                      ) : null}
                    </CardContent>
                  </Card>
                ) : null}
                <div className="grid w-full gap-4 xl:grid-cols-[minmax(280px,360px)_minmax(0,1fr)]">
                  <div className="space-y-2">
                    {versions.map((version) => {
                      const active = version.version === selectedVersion;
                      return (
                        <button
                          key={version.version}
                          type="button"
                          onClick={() => setSelectedVersion(version.version)}
                          className={cn(
                            'w-full rounded-md border px-3.5 py-3 text-left text-sm transition-colors',
                            active
                              ? 'border-primary bg-secondary/60 shadow-sm'
                              : 'border-border bg-card hover:bg-secondary/30',
                          )}
                        >
                          <div className="flex items-center justify-between gap-2">
                            <span className="flex items-center gap-2 font-semibold">
                              v{version.version}
                              <Pill tone={version.triggerAction === 'CREATE' ? 'info' : 'neutral'}>
                                {triggerActionLabel(version.triggerAction)}
                              </Pill>
                            </span>
                            <span className="text-[11px] text-muted-foreground">
                              AIRAC {version.navdataCycle}
                            </span>
                          </div>
                          <div className="mt-1.5 space-y-0.5 text-[11px] text-muted-foreground">
                            <p>计算时间 {formatUtc(version.calculatedAt)}</p>
                            <p>
                              天气快照 {formatUtc(version.weatherSnapshotAt)}
                              {version.triggeredBy ? ` · 触发人 ${version.triggeredBy}` : ''}
                            </p>
                          </div>
                        </button>
                      );
                    })}
                  </div>

                  <div className="min-w-0 space-y-4">
                    {versionDetailQuery.isLoading ? (
                      <div className="space-y-2">
                        <div className="h-16 animate-pulse rounded-md bg-secondary/60" />
                        <div className="h-40 animate-pulse rounded-md bg-secondary/60" />
                      </div>
                    ) : versionDetailQuery.isError ? (
                      <div className="flex flex-col items-center gap-3 rounded-md border border-border py-10 text-center">
                        <p className="text-sm text-destructive">
                          {resolveApiError(versionDetailQuery.error, '加载版本快照失败')}
                        </p>
                        <Button
                          variant="outline"
                          size="sm"
                          onClick={() => void versionDetailQuery.refetch()}
                        >
                          <RefreshCw className="h-3.5 w-3.5" aria-hidden />
                          重试
                        </Button>
                      </div>
                    ) : activeVersionDetail ? (
                      <>
                        <Card>
                          <CardContent className="flex flex-wrap items-center justify-between gap-3 p-4">
                            <div className="flex flex-wrap items-center gap-x-4 gap-y-1 text-xs text-muted-foreground">
                              <span className="text-sm font-semibold text-foreground">
                                版本 v{activeVersionDetail.version}
                              </span>
                              <span>{triggerActionLabel(activeVersionDetail.triggerAction)}</span>
                              <span>计算时间 {formatUtc(activeVersionDetail.calculatedAt)}</span>
                              <span>AIRAC {activeVersionDetail.navdataCycle}</span>
                              <span>天气快照 {formatUtc(activeVersionDetail.weatherSnapshotAt)}</span>
                            </div>
                            {canExport ? (
                              <div className="flex items-center gap-2">
                                <Button
                                  variant="outline"
                                  size="sm"
                                  disabled={exportingKey !== null}
                                  onClick={() =>
                                    void handleExport('html', activeVersionDetail.version)
                                  }
                                >
                                  {exportingKey === `html-v${activeVersionDetail.version}` ? (
                                    <Loader2 className="h-3.5 w-3.5 animate-spin" aria-hidden />
                                  ) : (
                                    <FileText className="h-3.5 w-3.5" aria-hidden />
                                  )}
                                  导出 v{activeVersionDetail.version} HTML
                                </Button>
                                <Button
                                  variant="outline"
                                  size="sm"
                                  disabled={exportingKey !== null}
                                  onClick={() =>
                                    void handleExport('pdf', activeVersionDetail.version)
                                  }
                                >
                                  {exportingKey === `pdf-v${activeVersionDetail.version}` ? (
                                    <Loader2 className="h-3.5 w-3.5 animate-spin" aria-hidden />
                                  ) : (
                                    <Download className="h-3.5 w-3.5" aria-hidden />
                                  )}
                                  导出 PDF
                                </Button>
                              </div>
                            ) : null}
                          </CardContent>
                        </Card>
                        <p className="text-xs text-muted-foreground">
                          快照输入：{activeVersionDetail.input.origin} →{' '}
                          {activeVersionDetail.input.destination} ·{' '}
                          {activeVersionDetail.input.aircraftType}
                          {activeVersionDetail.input.registration
                            ? ` / ${activeVersionDetail.input.registration}`
                            : ''}{' '}
                          · 业载 {formatKg(activeVersionDetail.input.payloadKg)} · 距离{' '}
                          {formatNm(activeVersionDetail.result.summary.distanceNm)}
                        </p>
                        <SummaryCards result={activeVersionDetail.result} />
                        <WarningsPanel warnings={activeVersionDetail.result.warnings} />
                        <LegsTable legs={activeVersionDetail.result.legs} />
                        <TrajectoryPanel
                          trajectory={activeVersionDetail.result.trajectory ?? []}
                        />
                        <EtopsPanel etops={activeVersionDetail.result.etops ?? null} />
                        <FuelWeightPanel
                          fuel={activeVersionDetail.result.fuel}
                          weight={activeVersionDetail.result.weight}
                        />
                        <AlternatesWeatherPanel
                          alternates={activeVersionDetail.result.alternates}
                          weather={activeVersionDetail.result.weather}
                        />
                      </>
                    ) : (
                      <p className="text-sm text-muted-foreground">请选择左侧版本查看快照。</p>
                    )}
                  </div>
                </div>
                </>
              )}
            </div>
          ) : null}
        </div>
      </Card>

      <ConfirmDialog
        open={confirmAction !== null}
        title={
          confirmAction === 'recalc'
            ? '重新计算并生成新版本'
            : confirmAction === 'compute'
              ? '计算并生成 v1'
              : confirmAction === 'delete'
                ? '删除草稿'
                : '归档计划'
        }
        description={
          confirmAction === 'recalc'
            ? `将按当前参数重新计算 ${plan.planNo}，生成新版本快照，并消耗 1 次计算配额。`
            : confirmAction === 'compute'
              ? `将计算 ${plan.planNo} 并生成版本 v1，同时消耗 1 次计算配额。`
              : confirmAction === 'delete'
                ? `删除草稿 ${plan.planNo} 后不可恢复。`
                : `归档后 ${plan.planNo} 将变为只读，不再允许重算。`
        }
        confirmLabel={
          confirmAction === 'recalc'
            ? '确认重算'
            : confirmAction === 'compute'
              ? '确认计算'
              : confirmAction === 'delete'
                ? '确认删除'
                : '确认归档'
        }
        tone={confirmAction === 'delete' ? 'destructive' : 'default'}
        busy={confirmBusy}
        onCancel={() => {
          if (!confirmBusy) setConfirmAction(null);
        }}
        onConfirm={() => {
          if (confirmAction === 'recalc' || confirmAction === 'compute') {
            recalcMutation.mutate();
          } else if (confirmAction === 'delete' || confirmAction === 'archive') {
            deleteMutation.mutate();
          }
        }}
      />
    </div>
  );
}
