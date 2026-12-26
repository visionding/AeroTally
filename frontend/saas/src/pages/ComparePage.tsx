import { useMemo } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import {
  ArrowLeft,
  ArrowLeftRight,
  CheckCircle2,
  CircleAlert,
  GitCompareArrows,
  MinusCircle,
  PencilLine,
  PlusCircle,
  RefreshCw,
} from 'lucide-react';
import {
  compareFlightPlans,
  type flightplanModels,
} from '@aerotally/api-client';
import { Pill } from '@/components/StatusBadge';
import { Alert } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { resolveApiError } from '@/lib/api-error';
import { formatKg, formatMin, formatNm, formatNumber, useFormatUtc } from '@/lib/format';
import { useTimeZoneLabel } from '@/store/timezone';
import { cn } from '@/lib/utils';
import {
  parseCompareSearch,
  type CompareSideParam,
} from '@/pages/compare-params';

const SUMMARY_LABELS: Record<string, string> = {
  distanceNm: '航程',
  flightTimeMin: '飞行时间',
  blockTimeMin: '轮挡时间',
  takeoffFuelKg: '起飞油量',
  tripFuelKg: '航程油量',
  landingFuelKg: '落地油量',
};

const FUEL_LABELS: Record<string, string> = {
  taxiKg: '滑行油',
  tripKg: '航程油',
  contingencyKg: '备份油',
  alternateKg: '备降油',
  finalReserveKg: '最终备份油',
  extraKg: '额外油',
  tankeringKg: '带油（Tankering）',
  takeoffFuelKg: '起飞总油',
  landingFuelKg: '落地剩油',
};

const WEIGHT_LABELS: Record<string, string> = {
  dowKg: '使用空重（DOW）',
  zfwKg: '零油重量（ZFW）',
  towKg: '起飞重量（TOW）',
  lwKg: '落地重量（LW）',
  mtowKg: '最大起飞重量（MTOW）',
  mlwKg: '最大落地重量（MLW）',
  mzfwKg: '最大零油重量（MZFW）',
  maxFuelKg: '最大燃油量',
  maxPayloadKg: '最大业载',
};

const LEG_FIELD_LABELS: Record<string, string> = {
  from: '起点',
  to: '终点',
  airway: '航路',
  distanceNm: '距离',
  trueCourseDeg: '真航向',
  windDirDeg: '风向',
  windKt: '风速',
  groundSpeedKt: '地速',
  timeMin: '时间',
  fuelKg: '燃油',
  altitudeFt: '高度',
};

const ALT_FIELD_LABELS: Record<string, string> = {
  rank: '排名',
  name: '名称',
  distanceNm: '距离',
  weatherOk: '天气',
  score: '评分',
  reason: '说明',
};

const LIMITING_FACTOR_LABELS: Record<string, string> = {
  MTOW: 'MTOW 限制',
  MLW: 'MLW 限制',
  MZFW: 'MZFW 限制',
  MAX_FUEL: '最大燃油限制',
  RUNWAY: '跑道长度限制',
  NONE: '无',
};

type DiffStatus = 'UNCHANGED' | 'CHANGED' | 'ADDED' | 'REMOVED';

function statusPill(status: DiffStatus): { label: string; tone: 'neutral' | 'success' | 'warning' | 'danger'; icon: JSX.Element } {
  switch (status) {
    case 'ADDED':
      return { label: '新增', tone: 'success', icon: <PlusCircle className="h-3 w-3" aria-hidden /> };
    case 'REMOVED':
      return { label: '删除', tone: 'danger', icon: <MinusCircle className="h-3 w-3" aria-hidden /> };
    case 'CHANGED':
      return { label: '变化', tone: 'warning', icon: <PencilLine className="h-3 w-3" aria-hidden /> };
    default:
      return { label: '未变化', tone: 'neutral', icon: <CheckCircle2 className="h-3 w-3" aria-hidden /> };
  }
}

function formatMetric(key: string, value: number): string {
  if (key.endsWith('Nm')) return formatNm(value);
  if (key.endsWith('Min')) return formatMin(value);
  if (key.endsWith('Kg')) return formatKg(value);
  return formatNumber(value);
}

function formatDelta(key: string, value: number): string {
  if (!Number.isFinite(value) || Math.abs(value) < 0.0005) {
    if (key.endsWith('Nm')) return '0.0 NM';
    if (key.endsWith('Min')) return '0 min';
    if (key.endsWith('Kg')) return '0 kg';
    return '0';
  }
  const sign = value > 0 ? '+' : '−';
  const absolute = Math.abs(value);
  if (key.endsWith('Nm')) return `${sign}${absolute.toFixed(1)} NM`;
  if (key.endsWith('Min')) return `${sign}${Math.round(absolute)} min`;
  if (key.endsWith('Kg')) return `${sign}${Math.round(absolute).toLocaleString('en-US')} kg`;
  return `${sign}${formatNumber(absolute)}`;
}

function DeltaText({ metric, className }: { metric: flightplanModels.CompareMetric; className?: string }): JSX.Element {
  const zero = Math.abs(metric.delta) < 0.0005;
  return (
    <span
      className={cn(
        'tabular-nums',
        zero ? 'text-muted-foreground' : metric.delta > 0 ? 'text-foreground' : 'text-muted-foreground',
        className,
      )}
    >
      {formatDelta(metric.key, metric.delta)}
    </span>
  );
}

function MetricGrid({ metrics, labels }: { metrics: flightplanModels.CompareMetric[]; labels: Record<string, string> }): JSX.Element {
  return (
    <div className="grid w-full gap-3 sm:grid-cols-2 xl:grid-cols-3">
      {metrics.map((metric) => (
        <div key={metric.key} className="rounded-md border border-border bg-secondary/20 p-3">
          <div className="flex items-center justify-between gap-2">
            <span className="text-xs font-medium text-foreground">{labels[metric.key] ?? metric.key}</span>
            <DeltaText metric={metric} className="text-sm font-semibold" />
          </div>
          <div className="mt-2 grid grid-cols-2 gap-2 text-xs">
            <div>
              <span className="text-muted-foreground">A：</span>
              <span className="tabular-nums">{formatMetric(metric.key, metric.left)}</span>
            </div>
            <div>
              <span className="text-muted-foreground">B：</span>
              <span className="tabular-nums">{formatMetric(metric.key, metric.right)}</span>
            </div>
          </div>
        </div>
      ))}
    </div>
  );
}

function MetricTable({ metrics, labels }: { metrics: flightplanModels.CompareMetric[]; labels: Record<string, string> }): JSX.Element {
  return (
    <div className="w-full overflow-x-auto">
      <table className="w-full min-w-[560px] text-sm">
        <thead className="bg-secondary/50 text-left text-xs text-muted-foreground">
          <tr>
            <th className="whitespace-nowrap px-4 py-2.5 font-medium">项目</th>
            <th className="whitespace-nowrap px-4 py-2.5 text-right font-medium">A（基准）</th>
            <th className="whitespace-nowrap px-4 py-2.5 text-right font-medium">B（对比）</th>
            <th className="whitespace-nowrap px-4 py-2.5 text-right font-medium">差值（B − A）</th>
          </tr>
        </thead>
        <tbody>
          {metrics.map((metric) => (
            <tr key={metric.key} className="border-t border-border/70">
              <td className="whitespace-nowrap px-4 py-2.5 font-medium">{labels[metric.key] ?? metric.key}</td>
              <td className="whitespace-nowrap px-4 py-2.5 text-right tabular-nums text-muted-foreground">
                {formatMetric(metric.key, metric.left)}
              </td>
              <td className="whitespace-nowrap px-4 py-2.5 text-right tabular-nums">
                {formatMetric(metric.key, metric.right)}
              </td>
              <td className="whitespace-nowrap px-4 py-2.5 text-right font-medium">
                <DeltaText metric={metric} />
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

function FieldBadges({ fields, labels }: { fields: string[]; labels: Record<string, string> }): JSX.Element {
  if (fields.length === 0) return <span className="text-xs text-muted-foreground">—</span>;
  return (
    <div className="flex flex-wrap gap-1">
      {fields.map((field) => (
        <span
          key={field}
          className="rounded border border-warning/40 bg-warning/10 px-1.5 py-0.5 text-[10px] text-warning"
        >
          {labels[field] ?? field}
        </span>
      ))}
    </div>
  );
}

function CompareCells({
  leftValue,
  rightValue,
  changed,
  align = 'left',
}: {
  leftValue: string;
  rightValue: string;
  changed: boolean;
  align?: 'left' | 'right';
}): JSX.Element {
  const alignClass = align === 'right' ? 'text-right' : 'text-left';
  if (leftValue === rightValue) {
    return <span className={cn('tabular-nums', alignClass)}>{rightValue}</span>;
  }
  return (
    <div className={cn('space-y-0.5 text-xs', alignClass)}>
      <div className={cn('tabular-nums text-muted-foreground', changed && 'line-through')}>
        {leftValue}
      </div>
      <div className={cn('tabular-nums', changed && 'font-semibold text-warning')}>{rightValue}</div>
    </div>
  );
}

function SideCard({
  side,
  label,
  tone,
}: {
  side: flightplanModels.CompareSide;
  label: string;
  tone: 'info' | 'neutral';
}): JSX.Element {
  const formatUtc = useFormatUtc();
  const tzLabel = useTimeZoneLabel();
  return (
    <Card className="w-full">
      <CardContent className="space-y-3 p-4">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div className="flex items-center gap-2">
            <Pill tone={tone}>{label}</Pill>
            <Link
              to={`/plans/${side.planId}`}
              className="font-mono text-sm font-semibold hover:underline"
            >
              {side.planNo}
            </Link>
            <span className="rounded bg-secondary px-1.5 py-0.5 text-[10px] text-muted-foreground">
              v{side.version}
            </span>
          </div>
          <span className="text-xs text-muted-foreground">AIRAC {side.navdataCycle}</span>
        </div>
        <div className="flex flex-wrap items-center gap-2 text-base font-semibold">
          {side.origin}
          <span className="text-muted-foreground">→</span>
          {side.destination}
        </div>
        <dl className="grid grid-cols-2 gap-x-4 gap-y-2 text-xs">
          <div>
            <dt className="text-muted-foreground">机型 / 机号</dt>
            <dd className="mt-0.5 font-medium">
              {side.aircraftType}
              {side.registration ? ` / ${side.registration}` : ''}
            </dd>
          </div>
          <div>
            <dt className="text-muted-foreground">ETD（{tzLabel}）</dt>
            <dd className="mt-0.5 tabular-nums font-medium">{formatUtc(side.etdUtc)}</dd>
          </div>
          <div>
            <dt className="text-muted-foreground">计算时间（{tzLabel}）</dt>
            <dd className="mt-0.5 tabular-nums font-medium">{formatUtc(side.calculatedAt)}</dd>
          </div>
          <div>
            <dt className="text-muted-foreground">版本</dt>
            <dd className="mt-0.5 font-medium">v{side.version}</dd>
          </div>
        </dl>
      </CardContent>
    </Card>
  );
}

function EmptyGuide({ invalid }: { invalid: boolean }): JSX.Element {
  return (
    <Card className="w-full">
      <CardContent className="flex flex-col items-center gap-4 px-6 py-14 text-center">
        <GitCompareArrows className="h-10 w-10 text-muted-foreground/60" aria-hidden />
        <div>
          <p className="text-base font-semibold">
            {invalid ? '对比参数无效或缺失' : '请选择两份计划或两个版本进行对比'}
          </p>
          <p className="mt-1 max-w-lg text-sm text-muted-foreground">
            在计划库勾选两份已计算/已归档的计划，或在计划详情「版本历史」中选择两个版本；链接格式为{' '}
            <span className="font-mono text-xs">/plans/compare?left=fp_1@1&amp;right=fp_2@1</span>。
          </p>
        </div>
        <Link
          to="/plans"
          className="inline-flex h-9 items-center justify-center gap-2 rounded-md bg-primary px-4 text-sm font-medium text-primary-foreground transition-colors hover:bg-primary/90"
        >
          <ArrowLeft className="h-4 w-4" aria-hidden />
          前往计划库选择
        </Link>
      </CardContent>
    </Card>
  );
}

export function ComparePage(): JSX.Element {
  const [searchParams, setSearchParams] = useSearchParams();
  const parsed = parseCompareSearch(searchParams);
  const left = parsed?.left ?? null;
  const right = parsed?.right ?? null;

  const compareQuery = useQuery({
    queryKey: [
      'flight-plan-compare',
      left?.planId ?? '',
      left?.version ?? null,
      right?.planId ?? '',
      right?.version ?? null,
    ],
    queryFn: async () => {
      if (!left || !right) return null;
      const response = await compareFlightPlans({
        left: { planId: left.planId, version: left.version },
        right: { planId: right.planId, version: right.version },
      });
      return response.data ?? null;
    },
    enabled: Boolean(left && right),
    retry: false,
  });

  const compare = compareQuery.data ?? null;

  const legCounts = useMemo(() => {
    const counts: Record<DiffStatus, number> = { UNCHANGED: 0, CHANGED: 0, ADDED: 0, REMOVED: 0 };
    compare?.legs.forEach((leg) => {
      counts[leg.status] += 1;
    });
    return counts;
  }, [compare]);

  const swap = () => {
    if (!left || !right) return;
    const next = new URLSearchParams(searchParams);
    const leftParam = formatSide(left);
    const rightParam = formatSide(right);
    next.set('left', rightParam);
    next.set('right', leftParam);
    setSearchParams(next, { replace: true });
  };

  if (!left || !right) {
    return (
      <div className="w-full space-y-4">
        <div className="flex items-center gap-2 text-sm">
          <Link to="/plans" className="inline-flex items-center gap-1.5 text-muted-foreground hover:text-foreground">
            <ArrowLeft className="h-4 w-4" aria-hidden />
            返回计划库
          </Link>
        </div>
        <EmptyGuide invalid={searchParams.has('left') || searchParams.has('right')} />
      </div>
    );
  }

  return (
    <div className="w-full space-y-4">
      <Alert variant="warning" className="flex items-start gap-2">
        <span>
          演示环境 · 对比结果基于计划版本快照的历史计算数据（DEMO_DATA_NOT_FOR_DISPATCH），不作为实际飞行或签派依据。
        </span>
      </Alert>

      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="min-w-0">
          <div className="flex items-center gap-2 text-sm">
            <Link to="/plans" className="inline-flex items-center gap-1.5 text-muted-foreground hover:text-foreground">
              <ArrowLeft className="h-4 w-4" aria-hidden />
              返回计划库
            </Link>
          </div>
          <h1 className="mt-2 flex items-center gap-2 text-2xl font-semibold tracking-tight">
            <GitCompareArrows className="h-6 w-6 text-muted-foreground" aria-hidden />
            计划对比
          </h1>
          <p className="mt-1 text-sm text-muted-foreground">
            仅比较同租户下已计算或已归档的计划版本快照；差值为 B（对比）− A（基准）。
          </p>
        </div>
        <Button variant="outline" className="h-9" onClick={swap} disabled={compareQuery.isFetching}>
          <ArrowLeftRight className="h-4 w-4" aria-hidden />
          交换左右
        </Button>
      </div>

      {compareQuery.isLoading ? (
        <div className="space-y-3">
          <div className="grid gap-3 md:grid-cols-2">
            <div className="h-44 animate-pulse rounded-lg bg-secondary/60" />
            <div className="h-44 animate-pulse rounded-lg bg-secondary/60" />
          </div>
          <div className="h-56 animate-pulse rounded-lg bg-secondary/60" />
        </div>
      ) : compareQuery.isError ? (
        <Card className="w-full">
          <CardContent className="flex flex-col items-center gap-3 px-6 py-12 text-center">
            <CircleAlert className="h-8 w-8 text-destructive/70" aria-hidden />
            <p className="text-sm font-medium text-destructive">
              {resolveApiError(compareQuery.error, '计划对比失败，请稍后重试')}
            </p>
            <div className="flex flex-wrap items-center justify-center gap-2">
              <Button variant="outline" size="sm" onClick={() => void compareQuery.refetch()}>
                <RefreshCw className="h-3.5 w-3.5" aria-hidden />
                重试
              </Button>
              <Link
                to="/plans"
                className="inline-flex h-8 items-center justify-center rounded-md border border-input bg-background px-3 text-xs font-medium transition-colors hover:bg-secondary"
              >
                返回计划库重新选择
              </Link>
            </div>
            <p className="text-xs text-muted-foreground">
              当前对比：{formatSide(left)} ↔ {formatSide(right)}（草稿或未计算计划不可对比）
            </p>
          </CardContent>
        </Card>
      ) : !compare ? (
        <EmptyGuide invalid={false} />
      ) : (
        <>
          <div className="grid w-full gap-3 md:grid-cols-2">
            <SideCard side={compare.left} label="A · 基准" tone="info" />
            <SideCard side={compare.right} label="B · 对比" tone="neutral" />
          </div>

          <Card className="w-full">
            <CardHeader className="p-5 pb-3">
              <CardTitle className="text-base">摘要差异</CardTitle>
              <CardDescription className="mt-1 text-xs">
                航程、时间与油量的关键指标对比（B 相对 A 的差值）。
              </CardDescription>
            </CardHeader>
            <CardContent className="p-5 pt-2">
              <MetricGrid metrics={compare.summary} labels={SUMMARY_LABELS} />
            </CardContent>
          </Card>

          <Card className="w-full">
            <CardHeader className="flex-row flex-wrap items-center justify-between gap-2 space-y-0 p-5 pb-3">
              <div>
                <CardTitle className="text-base">航路分段 diff</CardTitle>
                <CardDescription className="mt-1 text-xs">
                  按航段顺序对齐比较；新增、删除与变化航段高亮展示，并标出变化字段。
                </CardDescription>
              </div>
              <div className="flex flex-wrap items-center gap-1.5">
                <Pill tone="neutral">未变化 {legCounts.UNCHANGED}</Pill>
                <Pill tone="warning">变化 {legCounts.CHANGED}</Pill>
                <Pill tone="success">新增 {legCounts.ADDED}</Pill>
                <Pill tone="danger">删除 {legCounts.REMOVED}</Pill>
              </div>
            </CardHeader>
            <CardContent className="p-0">
              {compare.legs.length === 0 ? (
                <p className="px-5 py-10 text-center text-sm text-muted-foreground">两个版本均无航段数据。</p>
              ) : (
                <div className="w-full overflow-x-auto">
                  <table className="w-full min-w-[1100px] text-sm">
                    <thead className="bg-secondary/50 text-left text-xs text-muted-foreground">
                      <tr>
                        <th className="whitespace-nowrap px-4 py-2.5 font-medium">状态</th>
                        <th className="whitespace-nowrap px-4 py-2.5 font-medium">航段</th>
                        <th className="whitespace-nowrap px-4 py-2.5 font-medium">航路</th>
                        <th className="whitespace-nowrap px-4 py-2.5 font-medium">距离</th>
                        <th className="whitespace-nowrap px-4 py-2.5 font-medium">时间</th>
                        <th className="whitespace-nowrap px-4 py-2.5 font-medium">燃油</th>
                        <th className="whitespace-nowrap px-4 py-2.5 font-medium">高度</th>
                        <th className="whitespace-nowrap px-4 py-2.5 font-medium">变化字段</th>
                      </tr>
                    </thead>
                    <tbody>
                      {compare.legs.map((leg, index) => {
                        const leftLeg = leg.left;
                        const rightLeg = leg.right;
                        const active = rightLeg ?? leftLeg;
                        const pill = statusPill(leg.status);
                        const changedSet = new Set(leg.changedFields);
                        const rowTone =
                          leg.status === 'ADDED'
                            ? 'bg-success/5'
                            : leg.status === 'REMOVED'
                              ? 'bg-destructive/5'
                              : leg.status === 'CHANGED'
                                ? 'bg-warning/5'
                                : '';
                        const prevLeg = leftLeg;
                        return (
                          <tr key={index} className={cn('border-t border-border/70 align-top', rowTone)}>
                            <td className="whitespace-nowrap px-4 py-3">
                              <Pill tone={pill.tone} className="gap-1">
                                {pill.icon}
                                {pill.label}
                              </Pill>
                            </td>
                            <td className="px-4 py-3">
                              <div className="font-medium">
                                {active ? (
                                  changedSet.has('from') || changedSet.has('to') ? (
                                    <span className="space-y-0.5">
                                      <span className="block text-muted-foreground line-through">
                                        {prevLeg ? `${prevLeg.from} → ${prevLeg.to}` : '—'}
                                      </span>
                                      <span className="block font-semibold text-warning">
                                        {active.from} → {active.to}
                                      </span>
                                    </span>
                                  ) : (
                                    <span className="tabnums">
                                      {active.from}
                                      <span className="mx-1 text-muted-foreground">→</span>
                                      {active.to}
                                    </span>
                                  )
                                ) : (
                                  '—'
                                )}
                              </div>
                              {active?.seq != null ? (
                                <div className="mt-0.5 text-[11px] text-muted-foreground">段 {active.seq}</div>
                              ) : null}
                            </td>
                            <td className="px-4 py-3">
                              <CompareCells
                                leftValue={prevLeg?.airway || '—'}
                                rightValue={rightLeg?.airway || '—'}
                                changed={changedSet.has('airway')}
                              />
                            </td>
                            <td className="px-4 py-3">
                              <CompareCells
                                leftValue={prevLeg ? formatNm(prevLeg.distanceNm) : '—'}
                                rightValue={rightLeg ? formatNm(rightLeg.distanceNm) : '—'}
                                changed={changedSet.has('distanceNm')}
                              />
                            </td>
                            <td className="px-4 py-3">
                              <CompareCells
                                leftValue={prevLeg ? formatMin(prevLeg.timeMin) : '—'}
                                rightValue={rightLeg ? formatMin(rightLeg.timeMin) : '—'}
                                changed={changedSet.has('timeMin')}
                              />
                            </td>
                            <td className="px-4 py-3">
                              <CompareCells
                                leftValue={prevLeg ? formatKg(prevLeg.fuelKg) : '—'}
                                rightValue={rightLeg ? formatKg(rightLeg.fuelKg) : '—'}
                                changed={changedSet.has('fuelKg')}
                              />
                            </td>
                            <td className="px-4 py-3">
                              <CompareCells
                                leftValue={prevLeg ? `${prevLeg.altitudeFt.toLocaleString('en-US')} ft` : '—'}
                                rightValue={rightLeg ? `${rightLeg.altitudeFt.toLocaleString('en-US')} ft` : '—'}
                                changed={changedSet.has('altitudeFt')}
                              />
                            </td>
                            <td className="px-4 py-3">
                              <FieldBadges fields={leg.changedFields} labels={LEG_FIELD_LABELS} />
                            </td>
                          </tr>
                        );
                      })}
                    </tbody>
                  </table>
                </div>
              )}
            </CardContent>
          </Card>

          <div className="grid w-full gap-4 xl:grid-cols-2">
            <Card className="w-full">
              <CardHeader className="p-5 pb-3">
                <CardTitle className="text-base">燃油分项 delta</CardTitle>
                <CardDescription className="mt-1 text-xs">各项燃油构成与起飞/落地油量对比。</CardDescription>
              </CardHeader>
              <CardContent className="p-0">
                <MetricTable metrics={compare.fuel} labels={FUEL_LABELS} />
              </CardContent>
            </Card>

            <Card className="w-full">
              <CardHeader className="p-5 pb-3">
                <CardTitle className="text-base">重量限制差异</CardTitle>
                <CardDescription className="mt-1 text-xs">重量限制状态、限制因素与各项重量对比。</CardDescription>
              </CardHeader>
              <CardContent className="p-0">
                <div className="flex flex-wrap items-center gap-2 border-b border-border px-4 py-3 text-xs">
                  <span className="text-muted-foreground">A 限制状态：</span>
                  <Pill tone={compare.weight.leftLimitsOk ? 'success' : 'danger'}>
                    {compare.weight.leftLimitsOk ? '满足限制' : '超限'}
                  </Pill>
                  {compare.weight.leftLimitingFactor ? (
                    <span className="text-muted-foreground">
                      限制因素：{LIMITING_FACTOR_LABELS[compare.weight.leftLimitingFactor] ?? compare.weight.leftLimitingFactor}
                    </span>
                  ) : null}
                  <span className="mx-1 text-border">|</span>
                  <span className="text-muted-foreground">B 限制状态：</span>
                  <Pill tone={compare.weight.rightLimitsOk ? 'success' : 'danger'}>
                    {compare.weight.rightLimitsOk ? '满足限制' : '超限'}
                  </Pill>
                  {compare.weight.rightLimitingFactor ? (
                    <span className="text-muted-foreground">
                      限制因素：{LIMITING_FACTOR_LABELS[compare.weight.rightLimitingFactor] ?? compare.weight.rightLimitingFactor}
                    </span>
                  ) : null}
                </div>
                <MetricTable metrics={compare.weight.items} labels={WEIGHT_LABELS} />
              </CardContent>
            </Card>
          </div>

          <Card className="w-full">
            <CardHeader className="p-5 pb-3">
              <CardTitle className="text-base">备降场差异</CardTitle>
              <CardDescription className="mt-1 text-xs">
                按 ICAO 对齐比较备降场；新增、删除与变化备降场高亮展示。
              </CardDescription>
            </CardHeader>
            <CardContent className="p-0">
              {compare.alternates.length === 0 ? (
                <p className="px-5 py-10 text-center text-sm text-muted-foreground">两个版本均无备降场数据。</p>
              ) : (
                <div className="w-full overflow-x-auto">
                  <table className="w-full min-w-[1000px] text-sm">
                    <thead className="bg-secondary/50 text-left text-xs text-muted-foreground">
                      <tr>
                        <th className="whitespace-nowrap px-4 py-2.5 font-medium">状态</th>
                        <th className="whitespace-nowrap px-4 py-2.5 font-medium">ICAO</th>
                        <th className="whitespace-nowrap px-4 py-2.5 font-medium">名称</th>
                        <th className="whitespace-nowrap px-4 py-2.5 font-medium">排名</th>
                        <th className="whitespace-nowrap px-4 py-2.5 font-medium">距离</th>
                        <th className="whitespace-nowrap px-4 py-2.5 font-medium">天气</th>
                        <th className="whitespace-nowrap px-4 py-2.5 font-medium">评分</th>
                        <th className="whitespace-nowrap px-4 py-2.5 font-medium">说明</th>
                        <th className="whitespace-nowrap px-4 py-2.5 font-medium">变化字段</th>
                      </tr>
                    </thead>
                    <tbody>
                      {compare.alternates.map((alt) => {
                        const leftAlt = alt.left;
                        const rightAlt = alt.right;
                        const pill = statusPill(alt.status);
                        const changedSet = new Set(alt.changedFields);
                        const rowTone =
                          alt.status === 'ADDED'
                            ? 'bg-success/5'
                            : alt.status === 'REMOVED'
                              ? 'bg-destructive/5'
                              : alt.status === 'CHANGED'
                                ? 'bg-warning/5'
                                : '';
                        return (
                          <tr key={alt.icao} className={cn('border-t border-border/70 align-top', rowTone)}>
                            <td className="whitespace-nowrap px-4 py-3">
                              <Pill tone={pill.tone} className="gap-1">
                                {pill.icon}
                                {pill.label}
                              </Pill>
                            </td>
                            <td className="whitespace-nowrap px-4 py-3 font-mono text-xs font-semibold">{alt.icao}</td>
                            <td className="px-4 py-3">
                              <CompareCells
                                leftValue={leftAlt?.name ?? '—'}
                                rightValue={rightAlt?.name ?? '—'}
                                changed={changedSet.has('name')}
                              />
                            </td>
                            <td className="px-4 py-3">
                              <CompareCells
                                leftValue={leftAlt ? `#${leftAlt.rank}` : '—'}
                                rightValue={rightAlt ? `#${rightAlt.rank}` : '—'}
                                changed={changedSet.has('rank')}
                              />
                            </td>
                            <td className="px-4 py-3">
                              <CompareCells
                                leftValue={leftAlt ? formatNm(leftAlt.distanceNm) : '—'}
                                rightValue={rightAlt ? formatNm(rightAlt.distanceNm) : '—'}
                                changed={changedSet.has('distanceNm')}
                              />
                            </td>
                            <td className="px-4 py-3">
                              <CompareCells
                                leftValue={leftAlt ? (leftAlt.weatherOk ? '适航' : '不适航') : '—'}
                                rightValue={rightAlt ? (rightAlt.weatherOk ? '适航' : '不适航') : '—'}
                                changed={changedSet.has('weatherOk')}
                              />
                            </td>
                            <td className="px-4 py-3">
                              <CompareCells
                                leftValue={leftAlt ? formatNumber(leftAlt.score, 2) : '—'}
                                rightValue={rightAlt ? formatNumber(rightAlt.score, 2) : '—'}
                                changed={changedSet.has('score')}
                              />
                            </td>
                            <td className="max-w-[260px] px-4 py-3">
                              <CompareCells
                                leftValue={leftAlt?.reason ?? '—'}
                                rightValue={rightAlt?.reason ?? '—'}
                                changed={changedSet.has('reason')}
                              />
                            </td>
                            <td className="px-4 py-3">
                              <FieldBadges fields={alt.changedFields} labels={ALT_FIELD_LABELS} />
                            </td>
                          </tr>
                        );
                      })}
                    </tbody>
                  </table>
                </div>
              )}
            </CardContent>
          </Card>

          <div className="flex flex-wrap items-center justify-between gap-2 text-xs text-muted-foreground">
            <span>
              对比对象：{compare.left.planNo} v{compare.left.version} ↔ {compare.right.planNo} v
              {compare.right.version}（链接可分享或收藏）
            </span>
            <Link to="/plans" className="inline-flex items-center gap-1.5 hover:text-foreground">
              <ArrowLeft className="h-3.5 w-3.5" aria-hidden />
              返回计划库
            </Link>
          </div>
        </>
      )}
    </div>
  );
}

function formatSide(side: CompareSideParam): string {
  return side.version ? `${side.planId}@${side.version}` : side.planId;
}
