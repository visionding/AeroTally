import { useEffect, useRef } from 'react';
import {
  AlertTriangle,
  CircleDollarSign,
  CloudSun,
  Fuel,
  Info,
  Route,
  ShieldAlert,
  Timer,
  Weight,
} from 'lucide-react';
import type { flightplanModels } from '@aerotally/api-client';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card';
import { Pill } from '@/components/StatusBadge';
import {
  formatFt,
  formatKg,
  formatKt,
  formatMin,
  formatNm,
  formatNumber,
  formatUtc,
} from '@/lib/format';
import { cn } from '@/lib/utils';

type ResultView = flightplanModels.CalculationResultView;
type WarningItem = flightplanModels.Warning;
type FuelBreakdown = flightplanModels.FuelBreakdown;
type WeightResult = flightplanModels.WeightResult;
type LegResult = flightplanModels.LegResult;
type AlternateResult = flightplanModels.AlternateResult;
type WeatherBriefing = flightplanModels.WeatherBriefing;

export function SummaryCards({ result }: { result: ResultView }): JSX.Element {
  const items = [
    {
      icon: Route,
      label: '总距离',
      value: formatNm(result.summary.distanceNm),
      hint: `${result.legs.length} 个航段`,
    },
    {
      icon: Timer,
      label: '空中时间',
      value: formatMin(result.summary.flightTimeMin),
      hint: `航程油耗 ${formatKg(result.summary.tripFuelKg)}`,
    },
    {
      icon: Timer,
      label: '总时间',
      value: formatMin(result.summary.blockTimeMin),
      hint: 'Block · 含滑行时间',
    },
    {
      icon: Weight,
      label: '起飞重量',
      value: formatKg(result.weight.towKg),
      hint: `MTOW ${formatKg(result.weight.mtowKg)}`,
    },
    {
      icon: Weight,
      label: '着陆重量',
      value: formatKg(result.weight.lwKg),
      hint: `MLW ${formatKg(result.weight.mlwKg)}`,
    },
    {
      icon: Fuel,
      label: '起飞油量',
      value: formatKg(result.summary.takeoffFuelKg),
      hint: `着陆剩余 ${formatKg(result.summary.landingFuelKg)}`,
    },
    {
      icon: ShieldAlert,
      label: '告警',
      value: String(result.warnings.length),
      hint: result.weight.limitsOk ? '重量限制通过' : '存在重量限制告警',
    },
  ];
  return (
    <div className="grid w-full grid-cols-2 gap-3 sm:grid-cols-4 xl:grid-cols-7">
      {items.map(({ icon: Icon, label, value, hint }) => (
        <Card key={label} className="min-w-0">
          <CardContent className="flex flex-col gap-2 p-4">
            <div className="flex items-center gap-2 text-xs text-muted-foreground">
              <Icon className="h-3.5 w-3.5" aria-hidden />
              {label}
            </div>
            <p className="truncate text-lg font-semibold tracking-tight">{value}</p>
            <p className="truncate text-[11px] text-muted-foreground">{hint}</p>
          </CardContent>
        </Card>
      ))}
    </div>
  );
}

export function WarningsPanel({
  warnings,
  className,
}: {
  warnings: WarningItem[];
  className?: string;
}): JSX.Element {
  const severityIcon = (severity: string) =>
    severity === 'ERROR' ? ShieldAlert : severity === 'WARNING' ? AlertTriangle : Info;
  const severityClass = (severity: string) => {
    if (severity === 'ERROR') return 'border-destructive/30 bg-destructive/10 text-destructive';
    if (severity === 'WARNING') return 'border-warning/40 bg-warning/10 text-foreground';
    return 'border-accent/40 bg-accent/10 text-foreground';
  };
  return (
    <Card className={cn('w-full', className)}>
      <CardHeader className="p-4 pb-2">
        <CardTitle className="flex items-center gap-2 text-sm">
          <AlertTriangle className="h-4 w-4 text-warning" aria-hidden />
          计算告警（{warnings.length}）
        </CardTitle>
      </CardHeader>
      <CardContent className="space-y-2 p-4 pt-2">
        {warnings.length === 0 ? (
          <p className="text-xs text-muted-foreground">无告警</p>
        ) : (
          warnings.map((warning, index) => {
            const Icon = severityIcon(warning.severity);
            return (
              <div
                key={`${warning.code}-${index}`}
                className={cn(
                  'flex items-start gap-2 rounded-md border px-3 py-2 text-xs',
                  severityClass(warning.severity),
                )}
              >
                <Icon className="mt-0.5 h-3.5 w-3.5 shrink-0" aria-hidden />
                <div className="min-w-0">
                  <p className="font-mono text-[11px] font-semibold">{warning.code}</p>
                  <p className="mt-0.5 leading-relaxed">{warning.message}</p>
                </div>
              </div>
            );
          })
        )}
      </CardContent>
    </Card>
  );
}

const FUEL_ROWS: Array<{ key: keyof FuelBreakdown; label: string }> = [
  { key: 'taxiKg', label: '滑行油' },
  { key: 'tripKg', label: '航程油' },
  { key: 'contingencyKg', label: '应急油' },
  { key: 'alternateKg', label: '备降油' },
  { key: 'finalReserveKg', label: '最终储备' },
  { key: 'extraKg', label: '额外油' },
  { key: 'tankeringKg', label: '带油' },
  { key: 'takeoffFuelKg', label: '起飞总油量' },
  { key: 'landingFuelKg', label: '着陆剩余油量' },
];

export function FuelWeightPanel({
  fuel,
  weight,
}: {
  fuel: FuelBreakdown;
  weight: WeightResult;
}): JSX.Element {
  const weightRows = [
    { label: 'DOW', value: weight.dowKg, limit: undefined as number | undefined },
    { label: 'ZFW', value: weight.zfwKg, limit: weight.mzfwKg },
    { label: 'TOW', value: weight.towKg, limit: weight.mtowKg },
    { label: 'LW', value: weight.lwKg, limit: weight.mlwKg },
    { label: '起飞油量', value: fuel.takeoffFuelKg, limit: weight.maxFuelKg },
  ];
  return (
    <div className="grid w-full gap-4 xl:grid-cols-2">
      <Card>
        <CardHeader className="p-4 pb-3">
          <CardTitle className="flex items-center gap-2 text-sm">
            <Fuel className="h-4 w-4 text-muted-foreground" aria-hidden />
            燃油分解
          </CardTitle>
        </CardHeader>
        <CardContent className="p-0">
          <table className="w-full text-sm">
            <tbody>
              {FUEL_ROWS.map(({ key, label }) => {
                const emphasized = key === 'takeoffFuelKg' || key === 'landingFuelKg';
                return (
                  <tr key={key} className="border-t border-border/70">
                    <td className="px-4 py-2 text-muted-foreground">{label}</td>
                    <td
                      className={cn(
                        'px-4 py-2 text-right tabular-nums',
                        emphasized && 'font-semibold text-foreground',
                      )}
                    >
                      {formatKg(fuel[key])}
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </CardContent>
      </Card>

      <Card>
        <CardHeader className="flex-row items-center justify-between space-y-0 p-4 pb-3">
          <CardTitle className="flex items-center gap-2 text-sm">
            <CircleDollarSign className="h-4 w-4 text-muted-foreground" aria-hidden />
            重量校验
          </CardTitle>
          <Pill tone={weight.limitsOk ? 'success' : 'danger'}>
            {weight.limitsOk ? '限制通过' : '超出限制'}
          </Pill>
        </CardHeader>
        <CardContent className="p-0">
          <div className="grid grid-cols-2 gap-3 border-b border-border/70 px-4 pb-3 text-xs sm:grid-cols-3">
            <div>
              <p className="text-muted-foreground">重心</p>
              <p className="mt-0.5 font-medium">{weight.cgStatus === 'NOT_COMPUTED' ? '未计算' : weight.cgStatus}</p>
            </div>
            <div>
              <p className="text-muted-foreground">限制因素</p>
              <p className="mt-0.5 font-medium">{weight.limitingFactor ?? '—'}</p>
            </div>
            <div>
              <p className="text-muted-foreground">最大业载</p>
              <p className="mt-0.5 font-medium">{formatKg(weight.maxPayloadKg)}</p>
            </div>
          </div>
          <table className="w-full text-sm">
            <thead>
              <tr className="text-left text-xs text-muted-foreground">
                <th className="px-4 py-2 font-medium">项目</th>
                <th className="px-4 py-2 text-right font-medium">当前</th>
                <th className="px-4 py-2 text-right font-medium">限制</th>
              </tr>
            </thead>
            <tbody>
              {weightRows.map((row) => {
                const exceeded = row.limit != null && row.value > row.limit;
                return (
                  <tr key={row.label} className="border-t border-border/70">
                    <td className="px-4 py-2 text-muted-foreground">{row.label}</td>
                    <td
                      className={cn(
                        'px-4 py-2 text-right tabular-nums',
                        exceeded && 'font-semibold text-destructive',
                      )}
                    >
                      {formatKg(row.value)}
                    </td>
                    <td className="px-4 py-2 text-right tabular-nums text-muted-foreground">
                      {row.limit == null ? '—' : formatKg(row.limit)}
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
          {(weight.takeoffRunway || weight.landingRunway) && (
            <div className="flex flex-wrap gap-x-6 gap-y-1 border-t border-border/70 px-4 py-3 text-xs text-muted-foreground">
              {weight.takeoffRunway ? (
                <span>
                  起飞跑道 {weight.takeoffRunway}
                  {weight.takeoffRunwayLengthM ? ` · ${weight.takeoffRunwayLengthM} m` : ''}
                </span>
              ) : null}
              {weight.landingRunway ? (
                <span>
                  着陆跑道 {weight.landingRunway}
                  {weight.landingRunwayLengthM ? ` · ${weight.landingRunwayLengthM} m` : ''}
                </span>
              ) : null}
              {weight.requiredRunwayLengthM ? (
                <span>所需跑道 {weight.requiredRunwayLengthM} m</span>
              ) : null}
            </div>
          )}
        </CardContent>
      </Card>
    </div>
  );
}

export function LegsTable({
  legs,
  selectedLegSeq = null,
  onSelectLeg,
}: {
  legs: LegResult[];
  selectedLegSeq?: number | null;
  onSelectLeg?: (seq: number | null) => void;
}): JSX.Element {
  const rowRefs = useRef(new Map<number, HTMLTableRowElement>());

  useEffect(() => {
    if (selectedLegSeq == null) return;
    rowRefs.current.get(selectedLegSeq)?.scrollIntoView({
      block: 'nearest',
      behavior: 'smooth',
    });
  }, [selectedLegSeq]);

  if (legs.length === 0) {
    return (
      <Card>
        <CardContent className="p-6 text-sm text-muted-foreground">暂无航段数据</CardContent>
      </Card>
    );
  }
  return (
    <Card className="w-full overflow-hidden">
      <div className="w-full overflow-x-auto">
        <table className="w-full min-w-[980px] text-sm">
          <thead className="bg-secondary/50 text-left text-xs text-muted-foreground">
            <tr>
              <th className="px-4 py-2.5 font-medium">#</th>
              <th className="px-4 py-2.5 font-medium">起点</th>
              <th className="px-4 py-2.5 font-medium">终点</th>
              <th className="px-4 py-2.5 font-medium">航路</th>
              <th className="px-4 py-2.5 text-right font-medium">距离</th>
              <th className="px-4 py-2.5 text-right font-medium">真航向</th>
              <th className="px-4 py-2.5 text-right font-medium">风</th>
              <th className="px-4 py-2.5 text-right font-medium">地速</th>
              <th className="px-4 py-2.5 text-right font-medium">时间</th>
              <th className="px-4 py-2.5 text-right font-medium">油耗</th>
              <th className="px-4 py-2.5 text-right font-medium">高度</th>
            </tr>
          </thead>
          <tbody>
            {legs.map((leg) => {
              const selected = selectedLegSeq === leg.seq;
              return (
              <tr
                key={leg.seq}
                ref={(node) => {
                  if (node) rowRefs.current.set(leg.seq, node);
                  else rowRefs.current.delete(leg.seq);
                }}
                data-selected={selected || undefined}
                tabIndex={onSelectLeg ? 0 : undefined}
                aria-selected={onSelectLeg ? selected : undefined}
                onClick={
                  onSelectLeg
                    ? () => onSelectLeg(selected ? null : leg.seq)
                    : undefined
                }
                onKeyDown={
                  onSelectLeg
                    ? (event) => {
                        if (event.key === 'Enter' || event.key === ' ') {
                          event.preventDefault();
                          onSelectLeg(selected ? null : leg.seq);
                        }
                      }
                    : undefined
                }
                className={cn(
                  'border-t border-border/70 transition-colors',
                  onSelectLeg && 'cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-ring',
                  selected ? 'bg-warning/10 hover:bg-warning/15' : onSelectLeg && 'hover:bg-secondary/40',
                )}
              >
                <td
                  className={cn(
                    'px-4 py-2.5 tabular-nums',
                    selected ? 'font-semibold text-warning' : 'text-muted-foreground',
                  )}
                >
                  {leg.seq}
                </td>
                <td className="px-4 py-2.5 font-medium">{leg.from}</td>
                <td className="px-4 py-2.5 font-medium">{leg.to}</td>
                <td className="px-4 py-2.5">
                  {leg.airway ? (
                    <span className="rounded bg-secondary px-1.5 py-0.5 font-mono text-xs">
                      {leg.airway}
                    </span>
                  ) : (
                    '—'
                  )}
                </td>
                <td className="px-4 py-2.5 text-right tabular-nums">{formatNm(leg.distanceNm)}</td>
                <td className="px-4 py-2.5 text-right tabular-nums">
                  {formatNumber(leg.trueCourseDeg, 0)}°
                </td>
                <td className="px-4 py-2.5 text-right tabular-nums text-muted-foreground">
                  {leg.windDirDeg}° / {leg.windKt} kt
                </td>
                <td className="px-4 py-2.5 text-right tabular-nums">{formatKt(leg.groundSpeedKt)}</td>
                <td className="px-4 py-2.5 text-right tabular-nums">{formatMin(leg.timeMin)}</td>
                <td className="px-4 py-2.5 text-right tabular-nums">{formatKg(leg.fuelKg)}</td>
                <td className="px-4 py-2.5 text-right tabular-nums">{formatFt(leg.altitudeFt)}</td>
              </tr>
              );
            })}
          </tbody>
        </table>
      </div>
    </Card>
  );
}

export function AlternatesWeatherPanel({
  alternates,
  weather,
}: {
  alternates: AlternateResult[];
  weather: WeatherBriefing;
}): JSX.Element {
  return (
    <div className="grid w-full gap-4 xl:grid-cols-[minmax(0,1.1fr)_minmax(0,1fr)]">
      <Card>
        <CardHeader className="p-4 pb-3">
          <CardTitle className="text-sm">备降场推荐（Top {alternates.length}）</CardTitle>
        </CardHeader>
        <CardContent className="p-0">
          {alternates.length === 0 ? (
            <p className="px-4 pb-4 text-sm text-muted-foreground">无可用备降场</p>
          ) : (
            <div className="overflow-x-auto">
              <table className="w-full min-w-[560px] text-sm">
                <thead className="bg-secondary/50 text-left text-xs text-muted-foreground">
                  <tr>
                    <th className="px-4 py-2 font-medium">#</th>
                    <th className="px-4 py-2 font-medium">机场</th>
                    <th className="px-4 py-2 font-medium">名称</th>
                    <th className="px-4 py-2 text-right font-medium">距离</th>
                    <th className="px-4 py-2 font-medium">天气</th>
                    <th className="px-4 py-2 text-right font-medium">评分</th>
                    <th className="px-4 py-2 font-medium">说明</th>
                  </tr>
                </thead>
                <tbody>
                  {alternates.map((alt) => (
                    <tr key={alt.icao} className="border-t border-border/70">
                      <td className="px-4 py-2 tabular-nums text-muted-foreground">{alt.rank}</td>
                      <td className="px-4 py-2 font-medium">{alt.icao}</td>
                      <td className="px-4 py-2 text-muted-foreground">{alt.name}</td>
                      <td className="px-4 py-2 text-right tabular-nums">{formatNm(alt.distanceNm)}</td>
                      <td className="px-4 py-2">
                        <Pill tone={alt.weatherOk ? 'success' : 'warning'}>
                          {alt.weatherOk ? '可用' : '不可用'}
                        </Pill>
                      </td>
                      <td className="px-4 py-2 text-right tabular-nums">{alt.score.toFixed(0)}</td>
                      <td className="px-4 py-2 text-xs text-muted-foreground">{alt.reason}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </CardContent>
      </Card>

      <Card>
        <CardHeader className="flex-row items-center justify-between space-y-0 p-4 pb-3">
          <CardTitle className="flex items-center gap-2 text-sm">
            <CloudSun className="h-4 w-4 text-muted-foreground" aria-hidden />
            气象与 NOTAM
          </CardTitle>
          <div className="flex items-center gap-2">
            <Pill tone={weather.stale ? 'warning' : 'success'}>{weather.stale ? '过期' : '有效'}</Pill>
            <span className="text-xs text-muted-foreground">{weather.source}</span>
          </div>
        </CardHeader>
        <CardContent className="space-y-4 p-4 pt-0">
          <p className="text-xs text-muted-foreground">
            观测时间 {formatUtc(weather.observedAt)} · 生成时间 {formatUtc(weather.generatedAt)}
          </p>
          <div className="space-y-2">
            <p className="text-xs font-semibold uppercase tracking-wide text-muted-foreground">
              机场天气
            </p>
            {weather.stationWeather.length === 0 ? (
              <p className="text-sm text-muted-foreground">暂无天气数据</p>
            ) : (
              weather.stationWeather.map((item, index) => (
                <div
                  key={`${item.stationIcao}-${item.kind}-${index}`}
                  className="rounded-md border border-border/70 bg-secondary/30 px-3 py-2"
                >
                  <div className="flex items-center justify-between gap-2">
                    <span className="text-sm font-medium">
                      {item.stationIcao} · {item.kind}
                    </span>
                    <span className="text-[11px] text-muted-foreground">
                      {formatUtc(item.issuedAt)}
                    </span>
                  </div>
                  <p className="mt-1 break-words font-mono text-xs text-muted-foreground">
                    {item.raw}
                  </p>
                </div>
              ))
            )}
          </div>
          <div className="space-y-2">
            <p className="text-xs font-semibold uppercase tracking-wide text-muted-foreground">NOTAM</p>
            {weather.notams.length === 0 ? (
              <p className="text-sm text-muted-foreground">暂无 NOTAM</p>
            ) : (
              weather.notams.map((notam, index) => (
                <div
                  key={`${notam.id}-${index}`}
                  className="rounded-md border border-border/70 px-3 py-2 text-xs"
                >
                  <div className="flex flex-wrap items-center gap-2">
                    <span className="font-mono text-[11px] font-semibold">{notam.id}</span>
                    <span className="text-muted-foreground">
                      {notam.airportIcao} · {notam.classification}
                    </span>
                  </div>
                  <p className="mt-1 leading-relaxed text-muted-foreground">{notam.text}</p>
                </div>
              ))
            )}
          </div>
        </CardContent>
      </Card>
    </div>
  );
}
