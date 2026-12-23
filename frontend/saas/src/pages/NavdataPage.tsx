import { useState, type FormEvent } from 'react';
import { useQuery } from '@tanstack/react-query';
import {
  Building2,
  CalendarRange,
  ChevronLeft,
  ChevronRight,
  Database,
  Fuel,
  Loader2,
  MapPin,
  Plane,
  RefreshCw,
  RotateCcw,
  Search,
  ShieldAlert,
  X,
} from 'lucide-react';
import {
  getAirport,
  getNavdataCycle,
  listAircraftTypes,
  listAirports,
  listFuelPolicies,
  type navdataModels,
} from '@aerotally/api-client';
import { Pill } from '@/components/StatusBadge';
import { Alert } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { resolveApiError } from '@/lib/api-error';
import { formatDateUtc, formatKg, formatKt, formatMin, formatNumber, formatUtc } from '@/lib/format';
import { cn } from '@/lib/utils';

type NavdataTab = 'airports' | 'aircraft' | 'fuel';
const AIRPORT_PAGE_SIZE = 20;

export function NavdataPage(): JSX.Element {
  const [tab, setTab] = useState<NavdataTab>('airports');
  const [searchInput, setSearchInput] = useState('');
  const [airportQ, setAirportQ] = useState('');
  const [airportPage, setAirportPage] = useState(1);
  const [selectedIcao, setSelectedIcao] = useState<string | null>(null);

  const cycleQuery = useQuery({
    queryKey: ['navdata', 'cycle'],
    queryFn: async () => {
      const response = await getNavdataCycle();
      return response.data ?? null;
    },
    staleTime: 60_000,
  });

  const airportsQuery = useQuery({
    queryKey: ['navdata', 'airports', airportQ, airportPage],
    queryFn: async () => {
      const response = await listAirports({
        ...(airportQ ? { q: airportQ } : {}),
        page: airportPage,
        size: AIRPORT_PAGE_SIZE,
      });
      return response.data ?? { items: [], page: airportPage, size: AIRPORT_PAGE_SIZE, total: 0 };
    },
    enabled: tab === 'airports',
    placeholderData: (previous) => previous,
  });

  const airportDetailQuery = useQuery({
    queryKey: ['navdata', 'airport', selectedIcao],
    queryFn: async () => {
      const response = await getAirport(selectedIcao as string);
      return response.data ?? null;
    },
    enabled: Boolean(selectedIcao),
  });

  const aircraftTypesQuery = useQuery({
    queryKey: ['aircraft-types'],
    queryFn: async () => {
      const response = await listAircraftTypes();
      return response.data?.items ?? [];
    },
    enabled: tab === 'aircraft',
    staleTime: 60_000,
  });

  const fuelPoliciesQuery = useQuery({
    queryKey: ['fuel-policies'],
    queryFn: async () => {
      const response = await listFuelPolicies();
      return response.data?.items ?? [];
    },
    enabled: tab === 'fuel',
    staleTime: 60_000,
  });

  const airports = airportsQuery.data?.items ?? [];
  const airportTotal = airportsQuery.data?.total ?? 0;
  const airportTotalPages = Math.max(1, Math.ceil(airportTotal / AIRPORT_PAGE_SIZE));

  const submitSearch = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    setAirportQ(searchInput.trim());
    setAirportPage(1);
  };

  const resetSearch = () => {
    setSearchInput('');
    setAirportQ('');
    setAirportPage(1);
  };

  const cycle = cycleQuery.data ?? null;
  const airportDetail: navdataModels.AirportDetail | null = airportDetailQuery.data ?? null;
  const tabs: Array<{ id: NavdataTab; label: string; icon: typeof Database }> = [
    { id: 'airports', label: '机场', icon: Building2 },
    { id: 'aircraft', label: '机型性能', icon: Plane },
    { id: 'fuel', label: '燃油政策', icon: Fuel },
  ];

  return (
    <div className="w-full space-y-4">
      <Alert variant="warning" className="flex items-start gap-2">
        <ShieldAlert className="mt-0.5 h-4 w-4 shrink-0 text-warning" aria-hidden />
        <span>
          航空基础数据均为虚构演示样例（DEMO_DATA_NOT_FOR_DISPATCH），不作为实际飞行或签派依据。
        </span>
      </Alert>

      <Card className="w-full">
        <CardContent className="flex flex-col gap-3 p-4 sm:flex-row sm:items-center sm:justify-between">
          <div className="flex items-start gap-3">
            <span className="flex h-9 w-9 shrink-0 items-center justify-center rounded-md bg-secondary text-secondary-foreground">
              <CalendarRange className="h-4 w-4" aria-hidden />
            </span>
            <div className="min-w-0">
              <p className="text-xs text-muted-foreground">当前生效 AIRAC 周期</p>
              {cycleQuery.isLoading ? (
                <p className="mt-1 flex items-center gap-1.5 text-sm text-muted-foreground">
                  <Loader2 className="h-3.5 w-3.5 animate-spin" aria-hidden />
                  加载周期中…
                </p>
              ) : cycleQuery.isError ? (
                <p className="mt-1 flex flex-wrap items-center gap-2 text-sm text-destructive">
                  {resolveApiError(cycleQuery.error, 'AIRAC 周期加载失败')}
                  <button
                    type="button"
                    className="underline underline-offset-2"
                    onClick={() => void cycleQuery.refetch()}
                  >
                    重试
                  </button>
                </p>
              ) : cycle ? (
                <div className="mt-1 flex flex-wrap items-center gap-2">
                  <span className="font-mono text-base font-semibold">{cycle.airacCode}</span>
                  <Pill tone={cycle.status === 'ACTIVE' ? 'success' : 'neutral'}>{cycle.status}</Pill>
                  <span className="text-xs tabular-nums text-muted-foreground">
                    {formatDateUtc(cycle.effectiveFrom)} → {formatDateUtc(cycle.effectiveTo)}
                  </span>
                </div>
              ) : (
                <p className="mt-1 text-sm text-muted-foreground">暂无生效周期</p>
              )}
            </div>
          </div>
          {cycle?.publishedAt ? (
            <p className="text-xs text-muted-foreground">
              发布时间 {formatUtc(cycle.publishedAt)}
            </p>
          ) : null}
        </CardContent>
      </Card>

      <Card className="w-full overflow-hidden">
        <div className="flex items-center gap-1 overflow-x-auto border-b border-border px-2 pt-1 sm:px-4">
          {tabs.map(({ id, label, icon: Icon }) => (
            <button
              key={id}
              type="button"
              role="tab"
              aria-selected={tab === id}
              onClick={() => setTab(id)}
              className={cn(
                'inline-flex shrink-0 items-center gap-2 border-b-2 px-3 py-3 text-sm font-medium transition-colors',
                tab === id
                  ? 'border-primary text-foreground'
                  : 'border-transparent text-muted-foreground hover:text-foreground',
              )}
            >
              <Icon className="h-4 w-4" aria-hidden />
              {label}
            </button>
          ))}
        </div>

        {tab === 'airports' ? (
          <div className="grid w-full gap-4 p-4 xl:grid-cols-[minmax(0,1fr)_380px]">
            <div className="min-w-0 space-y-3">
              <form onSubmit={submitSearch} className="flex flex-wrap items-end gap-2" role="search">
                <div className="min-w-[220px] flex-1">
                  <label htmlFor="navdata-airport-q" className="sr-only">
                    搜索机场
                  </label>
                  <div className="relative">
                    <Search
                      className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-muted-foreground"
                      aria-hidden
                    />
                    <Input
                      id="navdata-airport-q"
                      value={searchInput}
                      maxLength={64}
                      onChange={(event) => setSearchInput(event.target.value)}
                      placeholder="按 ICAO / IATA / 名称 / 城市搜索"
                      className="pl-9"
                    />
                  </div>
                </div>
                <Button type="submit" size="sm" className="h-10 px-4">
                  <Search className="h-4 w-4" aria-hidden />
                  搜索
                </Button>
                {airportQ || searchInput ? (
                  <Button
                    type="button"
                    variant="outline"
                    size="sm"
                    className="h-10 px-3"
                    onClick={resetSearch}
                  >
                    <RotateCcw className="h-4 w-4" aria-hidden />
                    重置
                  </Button>
                ) : null}
              </form>

              <div className="flex items-center gap-2 text-xs text-muted-foreground">
                共 {airportTotal.toLocaleString('en-US')} 个机场
                {airportQ ? (
                  <span className="inline-flex items-center gap-1 rounded-full bg-secondary px-2 py-0.5">
                    “{airportQ}”
                    <button
                      type="button"
                      aria-label="清除搜索"
                      className="rounded-full p-0.5 hover:bg-background"
                      onClick={resetSearch}
                    >
                      <X className="h-3 w-3" aria-hidden />
                    </button>
                  </span>
                ) : null}
                {airportsQuery.isFetching ? (
                  <Loader2 className="h-3.5 w-3.5 animate-spin" aria-hidden />
                ) : null}
              </div>

              {airportsQuery.isLoading ? (
                <div className="space-y-2">
                  {Array.from({ length: 8 }).map((_, index) => (
                    <div key={index} className="h-10 animate-pulse rounded-md bg-secondary/60" />
                  ))}
                </div>
              ) : airportsQuery.isError ? (
                <div className="flex flex-col items-center gap-3 py-10 text-center">
                  <p className="text-sm text-destructive">
                    {resolveApiError(airportsQuery.error, '加载机场列表失败')}
                  </p>
                  <Button variant="outline" size="sm" onClick={() => void airportsQuery.refetch()}>
                    <RefreshCw className="h-3.5 w-3.5" aria-hidden />
                    重试
                  </Button>
                </div>
              ) : airports.length === 0 ? (
                <div className="flex flex-col items-center gap-2 py-12 text-center">
                  <MapPin className="h-8 w-8 text-muted-foreground/60" aria-hidden />
                  <p className="text-sm font-medium">无匹配机场</p>
                  <p className="text-xs text-muted-foreground">尝试更换 ICAO、IATA、名称或城市关键词。</p>
                  <Button variant="outline" size="sm" onClick={resetSearch}>
                    清除搜索
                  </Button>
                </div>
              ) : (
                <>
                  <div className="overflow-x-auto rounded-md border border-border">
                    <table className="w-full min-w-[640px] text-sm">
                      <thead className="bg-secondary/50 text-left text-xs text-muted-foreground">
                        <tr>
                          <th className="px-3 py-2.5 font-medium">ICAO</th>
                          <th className="px-3 py-2.5 font-medium">IATA</th>
                          <th className="px-3 py-2.5 font-medium">名称</th>
                          <th className="px-3 py-2.5 font-medium">城市</th>
                          <th className="px-3 py-2.5 font-medium">国家</th>
                          <th className="px-3 py-2.5 text-right font-medium">标高</th>
                        </tr>
                      </thead>
                      <tbody>
                        {airports.map((airport) => {
                          const active = airport.icao === selectedIcao;
                          return (
                            <tr
                              key={airport.icao}
                              className={cn(
                                'border-t border-border/70 transition-colors hover:bg-secondary/30',
                                active && 'bg-secondary/50',
                              )}
                            >
                              <td className="px-3 py-2.5">
                                <button
                                  type="button"
                                  className="font-mono text-xs font-semibold underline-offset-2 hover:underline"
                                  onClick={() => setSelectedIcao(airport.icao)}
                                >
                                  {airport.icao}
                                </button>
                              </td>
                              <td className="px-3 py-2.5 font-mono text-xs text-muted-foreground">
                                {airport.iata || '—'}
                              </td>
                              <td className="px-3 py-2.5">{airport.name}</td>
                              <td className="px-3 py-2.5 text-muted-foreground">{airport.city}</td>
                              <td className="px-3 py-2.5 font-mono text-xs text-muted-foreground">
                                {airport.country}
                              </td>
                              <td className="px-3 py-2.5 text-right tabular-nums">
                                {airport.elevationFt.toLocaleString('en-US')} ft
                              </td>
                            </tr>
                          );
                        })}
                      </tbody>
                    </table>
                  </div>

                  <div className="flex flex-wrap items-center justify-between gap-2 text-xs text-muted-foreground">
                    <span>
                      第 {airportPage} / {airportTotalPages} 页
                    </span>
                    <div className="flex items-center gap-2">
                      <Button
                        variant="outline"
                        size="sm"
                        disabled={airportPage <= 1 || airportsQuery.isFetching}
                        onClick={() => setAirportPage((current) => Math.max(1, current - 1))}
                      >
                        <ChevronLeft className="h-3.5 w-3.5" aria-hidden />
                        上一页
                      </Button>
                      <Button
                        variant="outline"
                        size="sm"
                        disabled={airportPage >= airportTotalPages || airportsQuery.isFetching}
                        onClick={() =>
                          setAirportPage((current) => Math.min(airportTotalPages, current + 1))
                        }
                      >
                        下一页
                        <ChevronRight className="h-3.5 w-3.5" aria-hidden />
                      </Button>
                    </div>
                  </div>
                </>
              )}
            </div>

            <aside className="min-w-0">
              <div className="sticky top-20 rounded-lg border border-border bg-card">
                <div className="flex items-center justify-between gap-2 border-b border-border px-4 py-3">
                  <h2 className="text-sm font-semibold">机场详情</h2>
                  {selectedIcao ? (
                    <button
                      type="button"
                      aria-label="关闭机场详情"
                      className="rounded p-1 text-muted-foreground hover:bg-secondary hover:text-foreground"
                      onClick={() => setSelectedIcao(null)}
                    >
                      <X className="h-4 w-4" aria-hidden />
                    </button>
                  ) : null}
                </div>
                <div className="p-4">
                  {!selectedIcao ? (
                    <div className="flex flex-col items-center gap-2 py-10 text-center">
                      <MapPin className="h-7 w-7 text-muted-foreground/60" aria-hidden />
                      <p className="text-xs text-muted-foreground">
                        点击左侧机场 ICAO 查看坐标、时区与跑道信息。
                      </p>
                    </div>
                  ) : airportDetailQuery.isLoading ? (
                    <div className="space-y-2">
                      <div className="h-6 w-28 animate-pulse rounded bg-secondary/60" />
                      <div className="h-4 w-full animate-pulse rounded bg-secondary/60" />
                      <div className="h-4 w-2/3 animate-pulse rounded bg-secondary/60" />
                      <div className="h-24 w-full animate-pulse rounded bg-secondary/60" />
                    </div>
                  ) : airportDetailQuery.isError ? (
                    <div className="flex flex-col items-center gap-2 py-8 text-center">
                      <p className="text-xs text-destructive">
                        {resolveApiError(airportDetailQuery.error, '加载机场详情失败')}
                      </p>
                      <Button
                        variant="outline"
                        size="sm"
                        onClick={() => void airportDetailQuery.refetch()}
                      >
                        <RefreshCw className="h-3.5 w-3.5" aria-hidden />
                        重试
                      </Button>
                    </div>
                  ) : airportDetail ? (
                    <div className="space-y-4">
                      <div>
                        <div className="flex flex-wrap items-center gap-2">
                          <span className="font-mono text-lg font-semibold">
                            {airportDetail.icao}
                          </span>
                          {airportDetail.iata ? (
                            <Pill>{airportDetail.iata}</Pill>
                          ) : null}
                          {airportDetail.status ? (
                            <Pill tone={airportDetail.status === 'ACTIVE' ? 'success' : 'neutral'}>
                              {airportDetail.status}
                            </Pill>
                          ) : null}
                        </div>
                        <p className="mt-1 text-sm font-medium">{airportDetail.name}</p>
                        <p className="text-xs text-muted-foreground">
                          {airportDetail.city} · {airportDetail.country}
                        </p>
                      </div>
                      <dl className="grid grid-cols-2 gap-x-4 gap-y-2 text-xs">
                        <div>
                          <dt className="text-muted-foreground">坐标</dt>
                          <dd className="mt-0.5 font-mono">
                            {formatNumber(airportDetail.lat, 4)}, {formatNumber(airportDetail.lon, 4)}
                          </dd>
                        </div>
                        <div>
                          <dt className="text-muted-foreground">标高</dt>
                          <dd className="mt-0.5 tabular-nums">
                            {airportDetail.elevationFt.toLocaleString('en-US')} ft
                          </dd>
                        </div>
                        <div>
                          <dt className="text-muted-foreground">时区</dt>
                          <dd className="mt-0.5">{airportDetail.tz || '—'}</dd>
                        </div>
                        <div>
                          <dt className="text-muted-foreground">跑道数</dt>
                          <dd className="mt-0.5 tabular-nums">{airportDetail.runways.length}</dd>
                        </div>
                      </dl>
                      <div>
                        <p className="mb-2 text-xs font-semibold">跑道</p>
                        {airportDetail.runways.length === 0 ? (
                          <p className="text-xs text-muted-foreground">暂无跑道数据</p>
                        ) : (
                          <div className="overflow-x-auto rounded-md border border-border">
                            <table className="w-full text-xs">
                              <thead className="bg-secondary/50 text-left text-muted-foreground">
                                <tr>
                                  <th className="px-2.5 py-2 font-medium">跑道</th>
                                  <th className="px-2.5 py-2 text-right font-medium">长度</th>
                                  <th className="px-2.5 py-2 text-right font-medium">磁向</th>
                                  <th className="px-2.5 py-2 font-medium">道面</th>
                                  <th className="px-2.5 py-2 font-medium">ILS</th>
                                </tr>
                              </thead>
                              <tbody>
                                {airportDetail.runways.map((runway) => (
                                  <tr key={runway.designator} className="border-t border-border/70">
                                    <td className="px-2.5 py-2 font-mono font-semibold">
                                      {runway.designator}
                                    </td>
                                    <td className="px-2.5 py-2 text-right tabular-nums">
                                      {runway.lengthM.toLocaleString('en-US')} m
                                    </td>
                                    <td className="px-2.5 py-2 text-right tabular-nums">
                                      {runway.headingDeg != null ? `${runway.headingDeg}°` : '—'}
                                    </td>
                                    <td className="px-2.5 py-2 text-muted-foreground">
                                      {runway.surface || '—'}
                                    </td>
                                    <td className="px-2.5 py-2">
                                      <Pill tone={runway.ils ? 'success' : 'neutral'}>
                                        {runway.ils ? '有' : '无'}
                                      </Pill>
                                    </td>
                                  </tr>
                                ))}
                              </tbody>
                            </table>
                          </div>
                        )}
                      </div>
                    </div>
                  ) : (
                    <p className="text-xs text-muted-foreground">暂无数据</p>
                  )}
                </div>
              </div>
            </aside>
          </div>
        ) : null}

        {tab === 'aircraft' ? (
          <div className="w-full p-4">
            {aircraftTypesQuery.isLoading ? (
              <div className="space-y-2">
                {Array.from({ length: 5 }).map((_, index) => (
                  <div key={index} className="h-10 animate-pulse rounded-md bg-secondary/60" />
                ))}
              </div>
            ) : aircraftTypesQuery.isError ? (
              <div className="flex flex-col items-center gap-3 py-10 text-center">
                <p className="text-sm text-destructive">
                  {resolveApiError(aircraftTypesQuery.error, '加载机型模板失败')}
                </p>
                <Button variant="outline" size="sm" onClick={() => void aircraftTypesQuery.refetch()}>
                  <RefreshCw className="h-3.5 w-3.5" aria-hidden />
                  重试
                </Button>
              </div>
            ) : (aircraftTypesQuery.data ?? []).length === 0 ? (
              <p className="py-10 text-center text-sm text-muted-foreground">暂无机型模板</p>
            ) : (
              <div className="overflow-x-auto rounded-md border border-border">
                <table className="w-full min-w-[1000px] text-sm">
                  <thead className="bg-secondary/50 text-left text-xs text-muted-foreground">
                    <tr>
                      <th className="whitespace-nowrap px-3 py-2.5 font-medium">ICAO</th>
                      <th className="px-3 py-2.5 font-medium">机型名称</th>
                      <th className="whitespace-nowrap px-3 py-2.5 font-medium">类别</th>
                      <th className="whitespace-nowrap px-3 py-2.5 text-right font-medium">TAS</th>
                      <th className="whitespace-nowrap px-3 py-2.5 text-right font-medium">油耗</th>
                      <th className="whitespace-nowrap px-3 py-2.5 text-right font-medium">MTOW</th>
                      <th className="whitespace-nowrap px-3 py-2.5 text-right font-medium">MLW</th>
                      <th className="whitespace-nowrap px-3 py-2.5 text-right font-medium">MZFW</th>
                      <th className="whitespace-nowrap px-3 py-2.5 text-right font-medium">DOW</th>
                      <th className="whitespace-nowrap px-3 py-2.5 text-right font-medium">最大燃油</th>
                      <th className="whitespace-nowrap px-3 py-2.5 text-right font-medium">所需跑道</th>
                    </tr>
                  </thead>
                  <tbody>
                    {(aircraftTypesQuery.data ?? []).map((item) => (
                      <tr key={item.id} className="border-t border-border/70 hover:bg-secondary/20">
                        <td className="whitespace-nowrap px-3 py-2.5 font-mono text-xs font-semibold">
                          {item.icaoCode}
                        </td>
                        <td className="px-3 py-2.5">{item.name}</td>
                        <td className="whitespace-nowrap px-3 py-2.5">
                          <Pill>{item.category}</Pill>
                        </td>
                        <td className="whitespace-nowrap px-3 py-2.5 text-right tabular-nums">
                          {formatKt(item.tasKt)}
                        </td>
                        <td className="whitespace-nowrap px-3 py-2.5 text-right tabular-nums">
                          {item.fuelFlowKgH.toLocaleString('en-US')} kg/h
                        </td>
                        <td className="whitespace-nowrap px-3 py-2.5 text-right tabular-nums">
                          {formatKg(item.mtowKg)}
                        </td>
                        <td className="whitespace-nowrap px-3 py-2.5 text-right tabular-nums">
                          {formatKg(item.mlwKg)}
                        </td>
                        <td className="whitespace-nowrap px-3 py-2.5 text-right tabular-nums">
                          {formatKg(item.mzfwKg)}
                        </td>
                        <td className="whitespace-nowrap px-3 py-2.5 text-right tabular-nums">
                          {formatKg(item.dowKg)}
                        </td>
                        <td className="whitespace-nowrap px-3 py-2.5 text-right tabular-nums">
                          {formatKg(item.maxFuelKg)}
                        </td>
                        <td className="whitespace-nowrap px-3 py-2.5 text-right tabular-nums">
                          {item.runwayLenM.toLocaleString('en-US')} m
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
          </div>
        ) : null}

        {tab === 'fuel' ? (
          <div className="w-full p-4">
            {fuelPoliciesQuery.isLoading ? (
              <div className="space-y-2">
                {Array.from({ length: 4 }).map((_, index) => (
                  <div key={index} className="h-10 animate-pulse rounded-md bg-secondary/60" />
                ))}
              </div>
            ) : fuelPoliciesQuery.isError ? (
              <div className="flex flex-col items-center gap-3 py-10 text-center">
                <p className="text-sm text-destructive">
                  {resolveApiError(fuelPoliciesQuery.error, '加载燃油政策失败')}
                </p>
                <Button variant="outline" size="sm" onClick={() => void fuelPoliciesQuery.refetch()}>
                  <RefreshCw className="h-3.5 w-3.5" aria-hidden />
                  重试
                </Button>
              </div>
            ) : (fuelPoliciesQuery.data ?? []).length === 0 ? (
              <p className="py-10 text-center text-sm text-muted-foreground">暂无燃油政策模板</p>
            ) : (
              <div className="overflow-x-auto rounded-md border border-border">
                <table className="w-full min-w-[860px] text-sm">
                  <thead className="bg-secondary/50 text-left text-xs text-muted-foreground">
                    <tr>
                      <th className="px-4 py-2.5 font-medium">政策 ID</th>
                      <th className="px-4 py-2.5 font-medium">名称</th>
                      <th className="px-4 py-2.5 text-right font-medium">应急比例</th>
                      <th className="px-4 py-2.5 text-right font-medium">最终储备</th>
                      <th className="px-4 py-2.5 text-right font-medium">等待流量</th>
                      <th className="px-4 py-2.5 text-right font-medium">滑行油</th>
                      <th className="px-4 py-2.5 text-right font-medium">滑行时间</th>
                      <th className="px-4 py-2.5 font-medium">带油开关</th>
                    </tr>
                  </thead>
                  <tbody>
                    {(fuelPoliciesQuery.data ?? []).map((policy) => (
                      <tr key={policy.id} className="border-t border-border/70 hover:bg-secondary/20">
                        <td className="px-4 py-2.5 font-mono text-xs text-muted-foreground">
                          {policy.id}
                        </td>
                        <td className="px-4 py-2.5 font-medium">{policy.name}</td>
                        <td className="px-4 py-2.5 text-right tabular-nums">
                          {policy.contingencyPct}%
                        </td>
                        <td className="px-4 py-2.5 text-right tabular-nums">
                          {formatMin(policy.finalReserveMin)}
                        </td>
                        <td className="px-4 py-2.5 text-right tabular-nums">
                          {policy.holdingFlowKgH.toLocaleString('en-US')} kg/h
                        </td>
                        <td className="px-4 py-2.5 text-right tabular-nums">{formatKg(policy.taxiKg)}</td>
                        <td className="px-4 py-2.5 text-right tabular-nums">
                          {formatMin(policy.taxiMin)}
                        </td>
                        <td className="px-4 py-2.5">
                          <Pill tone={policy.tankeringEnabled ? 'success' : 'neutral'}>
                            {policy.tankeringEnabled ? '开启' : '关闭'}
                          </Pill>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
          </div>
        ) : null}
      </Card>

      <Card className="w-full">
        <CardHeader className="p-4 pb-2">
          <CardTitle className="flex items-center gap-2 text-sm">
            <Database className="h-4 w-4 text-muted-foreground" aria-hidden />
            数据说明
          </CardTitle>
        </CardHeader>
        <CardContent className="p-4 pt-1 text-xs leading-relaxed text-muted-foreground">
          当前页面展示 AIRAC 周期、机场与跑道、机型性能模板和燃油政策模板。航路与航路点浏览接口尚未在契约中提供，待后续迭代接入。
        </CardContent>
      </Card>
    </div>
  );
}
