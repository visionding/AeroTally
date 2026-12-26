import { useEffect, useRef, useState, type ReactNode } from 'react';
import { useNavigate } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import { Building2, Loader2, Navigation, Plane, Route as RouteIcon, Search, X } from 'lucide-react';
import {
  listAirports,
  listAirways,
  listFlightPlans,
  listWaypoints,
} from '@aerotally/api-client';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { planStatusLabel, useFormatUtc } from '@/lib/format';
import { usePermission } from '@/lib/permissions';
import { navdataSearchPath, normalizeSearchQuery } from '@/lib/search';

const RESULT_LIMIT = 5;

export function GlobalSearch(): JSX.Element {
  const navigate = useNavigate();
  const formatUtc = useFormatUtc();
  const canReadPlans = usePermission('flightplan:read');
  const canReadNavdata = usePermission('navdata:read');
  const [open, setOpen] = useState(false);
  const [query, setQuery] = useState('');
  const [debounced, setDebounced] = useState('');
  const inputRef = useRef<HTMLInputElement>(null);

  useEffect(() => {
    const onKeyDown = (event: KeyboardEvent) => {
      if ((event.metaKey || event.ctrlKey) && event.key.toLowerCase() === 'k') {
        event.preventDefault();
        setOpen((current) => !current);
      }
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, []);

  useEffect(() => {
    if (!open) return;
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') setOpen(false);
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [open]);

  useEffect(() => {
    if (open) inputRef.current?.focus();
  }, [open]);

  useEffect(() => {
    const timer = window.setTimeout(() => setDebounced(normalizeSearchQuery(query)), 220);
    return () => window.clearTimeout(timer);
  }, [query]);

  const keyword = normalizeSearchQuery(debounced);
  const active = open && keyword.length > 0;

  const plansQuery = useQuery({
    queryKey: ['global-search', 'plans', keyword],
    queryFn: async () => {
      const response = await listFlightPlans({ q: keyword, page: 1, size: RESULT_LIMIT });
      return response.data?.items ?? [];
    },
    enabled: active && canReadPlans,
    staleTime: 30_000,
  });
  const airportsQuery = useQuery({
    queryKey: ['global-search', 'airports', keyword],
    queryFn: async () => {
      const response = await listAirports({ q: keyword, page: 1, size: RESULT_LIMIT });
      return response.data?.items ?? [];
    },
    enabled: active && canReadNavdata,
    staleTime: 30_000,
  });
  const airwaysQuery = useQuery({
    queryKey: ['global-search', 'airways', keyword],
    queryFn: async () => {
      const response = await listAirways({ q: keyword, page: 1, size: RESULT_LIMIT });
      return response.data?.items ?? [];
    },
    enabled: active && canReadNavdata,
    staleTime: 30_000,
  });
  const waypointsQuery = useQuery({
    queryKey: ['global-search', 'waypoints', keyword],
    queryFn: async () => {
      const response = await listWaypoints({ q: keyword, page: 1, size: RESULT_LIMIT });
      return response.data?.items ?? [];
    },
    enabled: active && canReadNavdata,
    staleTime: 30_000,
  });

  const plans = canReadPlans ? plansQuery.data ?? [] : [];
  const airports = canReadNavdata ? airportsQuery.data ?? [] : [];
  const airways = canReadNavdata ? airwaysQuery.data ?? [] : [];
  const waypoints = canReadNavdata ? waypointsQuery.data ?? [] : [];
  const total = plans.length + airports.length + airways.length + waypoints.length;
  const sources = [
    ...(canReadPlans ? [plansQuery] : []),
    ...(canReadNavdata ? [airportsQuery, airwaysQuery, waypointsQuery] : []),
  ];
  const fetching = active && sources.some((source) => source.isFetching);
  const failed = active && total === 0 && !fetching && sources.some((source) => source.isError);

  const close = () => {
    setOpen(false);
    setQuery('');
    setDebounced('');
  };

  const go = (to: string) => {
    close();
    navigate(to);
  };

  return (
    <>
      <Button
        variant="outline"
        size="sm"
        onClick={() => setOpen(true)}
        title="全局搜索（⌘K / Ctrl+K）"
        aria-label="全局搜索"
        className="px-2.5 sm:px-3"
      >
        <Search className="h-4 w-4" aria-hidden />
        <span className="hidden sm:inline">搜索</span>
        <kbd className="ml-1 hidden rounded border border-border px-1.5 text-[10px] font-normal text-muted-foreground lg:inline">
          ⌘K
        </kbd>
      </Button>

      {open ? (
        <div
          className="fixed inset-0 z-50 flex items-start justify-center bg-black/40 p-4 pt-[12vh]"
          onMouseDown={(event) => {
            if (event.target === event.currentTarget) close();
          }}
        >
          <div
            role="dialog"
            aria-modal="true"
            aria-label="全局搜索"
            className="w-full max-w-xl overflow-hidden rounded-lg border border-border bg-card shadow-xl"
          >
            <div className="flex items-center gap-2 border-b border-border px-3">
              <Search className="h-4 w-4 shrink-0 text-muted-foreground" aria-hidden />
              <Input
                ref={inputRef}
                value={query}
                onChange={(event) => setQuery(event.target.value)}
                placeholder="搜索计划号、机场、航路或航路点…"
                maxLength={64}
                aria-label="搜索关键词"
                className="h-12 border-0 bg-transparent px-0 shadow-none focus-visible:ring-0 focus-visible:ring-offset-0"
              />
              {fetching ? (
                <Loader2 className="h-4 w-4 shrink-0 animate-spin text-muted-foreground" aria-hidden />
              ) : null}
              <button
                type="button"
                onClick={close}
                aria-label="关闭搜索"
                className="rounded p-1 text-muted-foreground hover:bg-secondary hover:text-foreground"
              >
                <X className="h-4 w-4" aria-hidden />
              </button>
            </div>

            <div className="max-h-[60vh] overflow-y-auto p-2">
              {keyword.length === 0 ? (
                <p className="px-3 py-8 text-center text-sm text-muted-foreground">
                  输入关键词，快速定位飞行计划、机场、航路与航路点
                </p>
              ) : failed ? (
                <p className="px-3 py-8 text-center text-sm text-destructive">
                  搜索失败，请稍后重试
                </p>
              ) : total === 0 && fetching ? (
                <p className="flex items-center justify-center gap-2 px-3 py-8 text-sm text-muted-foreground">
                  <Loader2 className="h-4 w-4 animate-spin" aria-hidden />
                  搜索中…
                </p>
              ) : total === 0 ? (
                <p className="px-3 py-8 text-center text-sm text-muted-foreground">
                  未找到与「{keyword}」匹配的结果
                </p>
              ) : (
                <div className="space-y-2">
                  {plans.length > 0 ? (
                    <SearchSection title="飞行计划" icon={Plane}>
                      {plans.map((plan) => (
                        <SearchResultButton
                          key={plan.id}
                          onClick={() => go(`/plans/${plan.id}`)}
                          primary={`${plan.planNo} · ${plan.origin} → ${plan.destination}`}
                          secondary={`${planStatusLabel(plan.status)} · ETD ${formatUtc(plan.etdUtc)}`}
                        />
                      ))}
                    </SearchSection>
                  ) : null}
                  {airports.length > 0 ? (
                    <SearchSection title="机场" icon={Building2}>
                      {airports.map((airport) => (
                        <SearchResultButton
                          key={airport.icao}
                          onClick={() => go(navdataSearchPath('airports', airport.icao))}
                          primary={`${airport.icao}${airport.iata ? ` / ${airport.iata}` : ''}`}
                          secondary={`${airport.name} · ${airport.city}`}
                        />
                      ))}
                    </SearchSection>
                  ) : null}
                  {airways.length > 0 ? (
                    <SearchSection title="航路" icon={RouteIcon}>
                      {airways.map((airway) => (
                        <SearchResultButton
                          key={airway.id}
                          onClick={() => go(navdataSearchPath('airways', airway.designator))}
                          primary={airway.designator}
                          secondary={`${airway.type} · ${airway.segmentCount} 航段`}
                        />
                      ))}
                    </SearchSection>
                  ) : null}
                  {waypoints.length > 0 ? (
                    <SearchSection title="航路点" icon={Navigation}>
                      {waypoints.map((waypoint) => (
                        <SearchResultButton
                          key={waypoint.ident}
                          onClick={() => go(navdataSearchPath('waypoints', waypoint.ident))}
                          primary={waypoint.ident}
                          secondary={`${waypoint.type}${waypoint.region ? ` · ${waypoint.region}` : ''}`}
                        />
                      ))}
                    </SearchSection>
                  ) : null}
                </div>
              )}
            </div>
          </div>
        </div>
      ) : null}
    </>
  );
}

function SearchSection({
  title,
  icon: Icon,
  children,
}: {
  title: string;
  icon: typeof Plane;
  children: ReactNode;
}): JSX.Element {
  return (
    <section aria-label={title}>
      <h2 className="flex items-center gap-1.5 px-2 py-1 text-[11px] font-medium uppercase tracking-wide text-muted-foreground">
        <Icon className="h-3.5 w-3.5" aria-hidden />
        {title}
      </h2>
      <div className="space-y-0.5">{children}</div>
    </section>
  );
}

function SearchResultButton({
  primary,
  secondary,
  onClick,
}: {
  primary: string;
  secondary: string;
  onClick: () => void;
}): JSX.Element {
  return (
    <button
      type="button"
      onClick={onClick}
      className="flex w-full flex-col items-start rounded-md px-2 py-2 text-left transition-colors hover:bg-secondary focus-visible:bg-secondary focus-visible:outline-none"
    >
      <span className="text-sm font-medium">{primary}</span>
      <span className="text-xs text-muted-foreground">{secondary}</span>
    </button>
  );
}
