import { useState, type FormEvent } from 'react';
import { useQuery } from '@tanstack/react-query';
import {
  ChevronLeft,
  ChevronRight,
  Loader2,
  Navigation,
  RefreshCw,
  RotateCcw,
  Route as RouteIcon,
  Search,
  X,
} from 'lucide-react';
import {
  getAirway,
  listAirways,
  listWaypoints,
  type navdataModels,
} from '@aerotally/api-client';
import { Pill } from '@/components/StatusBadge';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { resolveApiError } from '@/lib/api-error';
import { formatNumber, formatNm } from '@/lib/format';
import { cn } from '@/lib/utils';

const ROUTE_PAGE_SIZE = 20;

export function AirwaysPanel({ initialQuery = '' }: { initialQuery?: string }): JSX.Element {
  const [searchInput, setSearchInput] = useState(initialQuery);
  const [q, setQ] = useState(initialQuery);
  const [page, setPage] = useState(1);
  const [selectedId, setSelectedId] = useState<string | null>(null);

  const airwaysQuery = useQuery({
    queryKey: ['navdata', 'airways', q, page],
    queryFn: async () => {
      const response = await listAirways({
        ...(q ? { q } : {}),
        page,
        size: ROUTE_PAGE_SIZE,
      });
      return response.data ?? { items: [], page, size: ROUTE_PAGE_SIZE, total: 0 };
    },
    placeholderData: (previous) => previous,
  });

  const detailQuery = useQuery({
    queryKey: ['navdata', 'airway', selectedId],
    queryFn: async () => {
      const response = await getAirway(selectedId as string);
      return response.data ?? null;
    },
    enabled: Boolean(selectedId),
  });

  const airways = airwaysQuery.data?.items ?? [];
  const total = airwaysQuery.data?.total ?? 0;
  const totalPages = Math.max(1, Math.ceil(total / ROUTE_PAGE_SIZE));
  const detail: navdataModels.AirwayDetail | null = detailQuery.data ?? null;

  const submitSearch = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    setQ(searchInput.trim());
    setPage(1);
  };

  const resetSearch = () => {
    setSearchInput('');
    setQ('');
    setPage(1);
  };

  return (
    <div className="grid w-full gap-4 p-4 xl:grid-cols-[minmax(0,1fr)_380px]">
      <div className="min-w-0 space-y-3">
        <form onSubmit={submitSearch} className="flex flex-wrap items-end gap-2" role="search">
          <div className="min-w-[220px] flex-1">
            <label htmlFor="navdata-airway-q" className="sr-only">
              搜索航路
            </label>
            <div className="relative">
              <Search
                className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-muted-foreground"
                aria-hidden
              />
              <Input
                id="navdata-airway-q"
                value={searchInput}
                maxLength={64}
                onChange={(event) => setSearchInput(event.target.value)}
                placeholder="按航路代号搜索（如 A593）"
                className="pl-9"
              />
            </div>
          </div>
          <Button type="submit" size="sm" className="h-10 px-4">
            <Search className="h-4 w-4" aria-hidden />
            搜索
          </Button>
          {q || searchInput ? (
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
          共 {total.toLocaleString('en-US')} 条航路
          {airwaysQuery.isFetching ? (
            <Loader2 className="h-3.5 w-3.5 animate-spin" aria-hidden />
          ) : null}
        </div>

        {airwaysQuery.isLoading ? (
          <div className="space-y-2">
            {Array.from({ length: 8 }).map((_, index) => (
              <div key={index} className="h-10 animate-pulse rounded-md bg-secondary/60" />
            ))}
          </div>
        ) : airwaysQuery.isError ? (
          <div className="flex flex-col items-center gap-3 py-10 text-center">
            <p className="text-sm text-destructive">
              {resolveApiError(airwaysQuery.error, '加载航路列表失败')}
            </p>
            <Button variant="outline" size="sm" onClick={() => void airwaysQuery.refetch()}>
              <RefreshCw className="h-3.5 w-3.5" aria-hidden />
              重试
            </Button>
          </div>
        ) : airways.length === 0 ? (
          <div className="flex flex-col items-center gap-2 py-12 text-center">
            <RouteIcon className="h-8 w-8 text-muted-foreground/60" aria-hidden />
            <p className="text-sm font-medium">无匹配航路</p>
            <p className="text-xs text-muted-foreground">尝试更换航路代号关键词。</p>
            <Button variant="outline" size="sm" onClick={resetSearch}>
              清除搜索
            </Button>
          </div>
        ) : (
          <>
            <div className="overflow-x-auto rounded-md border border-border">
              <table className="w-full min-w-[560px] text-sm">
                <thead className="bg-secondary/50 text-left text-xs text-muted-foreground">
                  <tr>
                    <th className="px-3 py-2.5 font-medium">航路代号</th>
                    <th className="px-3 py-2.5 font-medium">类型</th>
                    <th className="px-3 py-2.5 text-right font-medium">下限</th>
                    <th className="px-3 py-2.5 text-right font-medium">上限</th>
                    <th className="px-3 py-2.5 text-right font-medium">航段数</th>
                  </tr>
                </thead>
                <tbody>
                  {airways.map((airway) => {
                    const active = airway.id === selectedId;
                    return (
                      <tr
                        key={airway.id}
                        className={cn(
                          'border-t border-border/70 transition-colors hover:bg-secondary/30',
                          active && 'bg-secondary/50',
                        )}
                      >
                        <td className="px-3 py-2.5">
                          <button
                            type="button"
                            className="font-mono text-xs font-semibold underline-offset-2 hover:underline"
                            onClick={() => setSelectedId(airway.id)}
                          >
                            {airway.designator}
                          </button>
                        </td>
                        <td className="px-3 py-2.5">
                          <Pill>{airway.type}</Pill>
                        </td>
                        <td className="px-3 py-2.5 text-right tabular-nums">
                          {airway.lowerFt != null
                            ? `${airway.lowerFt.toLocaleString('en-US')} ft`
                            : '—'}
                        </td>
                        <td className="px-3 py-2.5 text-right tabular-nums">
                          {airway.upperFt != null
                            ? `${airway.upperFt.toLocaleString('en-US')} ft`
                            : '—'}
                        </td>
                        <td className="px-3 py-2.5 text-right tabular-nums">
                          {airway.segmentCount}
                        </td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
            </div>

            <div className="flex flex-wrap items-center justify-between gap-2 text-xs text-muted-foreground">
              <span>
                第 {page} / {totalPages} 页
              </span>
              <div className="flex items-center gap-2">
                <Button
                  variant="outline"
                  size="sm"
                  disabled={page <= 1 || airwaysQuery.isFetching}
                  onClick={() => setPage((current) => Math.max(1, current - 1))}
                >
                  <ChevronLeft className="h-3.5 w-3.5" aria-hidden />
                  上一页
                </Button>
                <Button
                  variant="outline"
                  size="sm"
                  disabled={page >= totalPages || airwaysQuery.isFetching}
                  onClick={() => setPage((current) => Math.min(totalPages, current + 1))}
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
            <h2 className="text-sm font-semibold">航路详情</h2>
            {selectedId ? (
              <button
                type="button"
                aria-label="关闭航路详情"
                className="rounded p-1 text-muted-foreground hover:bg-secondary hover:text-foreground"
                onClick={() => setSelectedId(null)}
              >
                <X className="h-4 w-4" aria-hidden />
              </button>
            ) : null}
          </div>
          <div className="p-4">
            {!selectedId ? (
              <div className="flex flex-col items-center gap-2 py-10 text-center">
                <RouteIcon className="h-7 w-7 text-muted-foreground/60" aria-hidden />
                <p className="text-xs text-muted-foreground">
                  点击左侧航路代号查看航段明细。
                </p>
              </div>
            ) : detailQuery.isLoading ? (
              <div className="space-y-2">
                <div className="h-6 w-24 animate-pulse rounded bg-secondary/60" />
                <div className="h-4 w-full animate-pulse rounded bg-secondary/60" />
                <div className="h-24 w-full animate-pulse rounded bg-secondary/60" />
              </div>
            ) : detailQuery.isError ? (
              <div className="flex flex-col items-center gap-2 py-8 text-center">
                <p className="text-xs text-destructive">
                  {resolveApiError(detailQuery.error, '加载航路详情失败')}
                </p>
                <Button variant="outline" size="sm" onClick={() => void detailQuery.refetch()}>
                  <RefreshCw className="h-3.5 w-3.5" aria-hidden />
                  重试
                </Button>
              </div>
            ) : detail ? (
              <div className="space-y-4">
                <div>
                  <div className="flex flex-wrap items-center gap-2">
                    <span className="font-mono text-lg font-semibold">{detail.designator}</span>
                    <Pill>{detail.type}</Pill>
                  </div>
                  <p className="mt-1 text-xs text-muted-foreground">
                    高度层 {detail.lowerFt?.toLocaleString('en-US') ?? '—'} –{' '}
                    {detail.upperFt?.toLocaleString('en-US') ?? '—'} ft · {detail.segments.length}{' '}
                    个航段
                  </p>
                </div>
                <div className="overflow-x-auto rounded-md border border-border">
                  <table className="w-full text-xs">
                    <thead className="bg-secondary/50 text-left text-muted-foreground">
                      <tr>
                        <th className="px-2.5 py-2 font-medium">#</th>
                        <th className="px-2.5 py-2 font-medium">起点 → 终点</th>
                        <th className="px-2.5 py-2 text-right font-medium">距离</th>
                        <th className="px-2.5 py-2 font-medium">类型</th>
                      </tr>
                    </thead>
                    <tbody>
                      {detail.segments.map((segment) => (
                        <tr key={segment.seq} className="border-t border-border/70">
                          <td className="px-2.5 py-2 tabular-nums text-muted-foreground">
                            {segment.seq}
                          </td>
                          <td className="whitespace-nowrap px-2.5 py-2 font-mono">
                            {segment.fromIdent} → {segment.toIdent}
                          </td>
                          <td className="whitespace-nowrap px-2.5 py-2 text-right tabular-nums">
                            {formatNm(segment.distanceNm)}
                          </td>
                          <td className="px-2.5 py-2 text-muted-foreground">
                            {segment.routeType || '—'}
                          </td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              </div>
            ) : (
              <p className="text-xs text-muted-foreground">暂无数据</p>
            )}
          </div>
        </div>
      </aside>
    </div>
  );
}

export function WaypointsPanel({ initialQuery = '' }: { initialQuery?: string }): JSX.Element {
  const [searchInput, setSearchInput] = useState(initialQuery);
  const [q, setQ] = useState(initialQuery);
  const [page, setPage] = useState(1);

  const waypointsQuery = useQuery({
    queryKey: ['navdata', 'waypoints', q, page],
    queryFn: async () => {
      const response = await listWaypoints({
        ...(q ? { q } : {}),
        page,
        size: ROUTE_PAGE_SIZE,
      });
      return response.data ?? { items: [], page, size: ROUTE_PAGE_SIZE, total: 0 };
    },
    placeholderData: (previous) => previous,
  });

  const waypoints = waypointsQuery.data?.items ?? [];
  const total = waypointsQuery.data?.total ?? 0;
  const totalPages = Math.max(1, Math.ceil(total / ROUTE_PAGE_SIZE));

  const submitSearch = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    setQ(searchInput.trim());
    setPage(1);
  };

  const resetSearch = () => {
    setSearchInput('');
    setQ('');
    setPage(1);
  };

  return (
    <div className="w-full space-y-3 p-4">
      <form onSubmit={submitSearch} className="flex flex-wrap items-end gap-2" role="search">
        <div className="min-w-[220px] flex-1">
          <label htmlFor="navdata-waypoint-q" className="sr-only">
            搜索航路点
          </label>
          <div className="relative">
            <Search
              className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-muted-foreground"
              aria-hidden
            />
            <Input
              id="navdata-waypoint-q"
              value={searchInput}
              maxLength={64}
              onChange={(event) => setSearchInput(event.target.value)}
              placeholder="按航路点名称、类型或区域搜索（如 PUD）"
              className="pl-9"
            />
          </div>
        </div>
        <Button type="submit" size="sm" className="h-10 px-4">
          <Search className="h-4 w-4" aria-hidden />
          搜索
        </Button>
        {q || searchInput ? (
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
        共 {total.toLocaleString('en-US')} 个航路点
        {waypointsQuery.isFetching ? (
          <Loader2 className="h-3.5 w-3.5 animate-spin" aria-hidden />
        ) : null}
      </div>

      {waypointsQuery.isLoading ? (
        <div className="space-y-2">
          {Array.from({ length: 8 }).map((_, index) => (
            <div key={index} className="h-10 animate-pulse rounded-md bg-secondary/60" />
          ))}
        </div>
      ) : waypointsQuery.isError ? (
        <div className="flex flex-col items-center gap-3 py-10 text-center">
          <p className="text-sm text-destructive">
            {resolveApiError(waypointsQuery.error, '加载航路点列表失败')}
          </p>
          <Button variant="outline" size="sm" onClick={() => void waypointsQuery.refetch()}>
            <RefreshCw className="h-3.5 w-3.5" aria-hidden />
            重试
          </Button>
        </div>
      ) : waypoints.length === 0 ? (
        <div className="flex flex-col items-center gap-2 py-12 text-center">
          <Navigation className="h-8 w-8 text-muted-foreground/60" aria-hidden />
          <p className="text-sm font-medium">无匹配航路点</p>
          <p className="text-xs text-muted-foreground">尝试更换航路点名称、类型或区域关键词。</p>
          <Button variant="outline" size="sm" onClick={resetSearch}>
            清除搜索
          </Button>
        </div>
      ) : (
        <>
          <div className="overflow-x-auto rounded-md border border-border">
            <table className="w-full min-w-[680px] text-sm">
              <thead className="bg-secondary/50 text-left text-xs text-muted-foreground">
                <tr>
                  <th className="px-3 py-2.5 font-medium">航路点</th>
                  <th className="px-3 py-2.5 font-medium">类型</th>
                  <th className="px-3 py-2.5 font-medium">区域</th>
                  <th className="px-3 py-2.5 text-right font-medium">纬度</th>
                  <th className="px-3 py-2.5 text-right font-medium">经度</th>
                </tr>
              </thead>
              <tbody>
                {waypoints.map((waypoint) => (
                  <tr
                    key={waypoint.ident}
                    className="border-t border-border/70 transition-colors hover:bg-secondary/20"
                  >
                    <td className="px-3 py-2.5 font-mono text-xs font-semibold">
                      {waypoint.ident}
                    </td>
                    <td className="px-3 py-2.5">
                      <Pill>{waypoint.type}</Pill>
                    </td>
                    <td className="px-3 py-2.5 text-muted-foreground">
                      {waypoint.region || '—'}
                    </td>
                    <td className="px-3 py-2.5 text-right tabular-nums">
                      {formatNumber(waypoint.lat, 4)}
                    </td>
                    <td className="px-3 py-2.5 text-right tabular-nums">
                      {formatNumber(waypoint.lon, 4)}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>

          <div className="flex flex-wrap items-center justify-between gap-2 text-xs text-muted-foreground">
            <span>
              第 {page} / {totalPages} 页
            </span>
            <div className="flex items-center gap-2">
              <Button
                variant="outline"
                size="sm"
                disabled={page <= 1 || waypointsQuery.isFetching}
                onClick={() => setPage((current) => Math.max(1, current - 1))}
              >
                <ChevronLeft className="h-3.5 w-3.5" aria-hidden />
                上一页
              </Button>
              <Button
                variant="outline"
                size="sm"
                disabled={page >= totalPages || waypointsQuery.isFetching}
                onClick={() => setPage((current) => Math.min(totalPages, current + 1))}
              >
                下一页
                <ChevronRight className="h-3.5 w-3.5" aria-hidden />
              </Button>
            </div>
          </div>
        </>
      )}
    </div>
  );
}
