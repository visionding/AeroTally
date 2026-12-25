import { useEffect, useMemo, useRef, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import maplibregl from 'maplibre-gl';
import 'maplibre-gl/dist/maplibre-gl.css';
import { Calculator, Loader2, Map as MapIcon, RefreshCw, Route as RouteIcon } from 'lucide-react';
import {
  getAirport,
  listWaypoints,
  type flightplanModels,
} from '@aerotally/api-client';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { resolveApiError } from '@/lib/api-error';
import { formatNm } from '@/lib/format';
import { usePermission } from '@/lib/permissions';

interface RoutePointCoord {
  ident: string;
  lat: number;
  lon: number;
  kind: 'airport' | 'waypoint';
  name?: string;
}

const EMPTY_COLLECTION = { type: 'FeatureCollection' as const, features: [] };

// Tiles are disabled by default so route coordinates are never sent to a third
// party. Deployments that want an imagery/street basemap must point this at
// their own (or an explicitly approved) tile service.
const MAP_TILE_URL = (import.meta.env.VITE_MAP_TILE_URL ?? '').trim();
const MAP_TILE_ATTRIBUTION =
  (import.meta.env.VITE_MAP_TILE_ATTRIBUTION ?? '').trim() ||
  '© OpenStreetMap contributors';

const GRATICULE_COLLECTION = (() => {
  const features: Array<{
    type: 'Feature';
    properties: Record<string, never>;
    geometry: { type: 'LineString'; coordinates: Array<[number, number]> };
  }> = [];
  for (let lon = -180; lon <= 180; lon += 5) {
    features.push({
      type: 'Feature',
      properties: {},
      geometry: {
        type: 'LineString',
        coordinates: [
          [lon, -85],
          [lon, 85],
        ],
      },
    });
  }
  for (let lat = -80; lat <= 80; lat += 5) {
    features.push({
      type: 'Feature',
      properties: {},
      geometry: {
        type: 'LineString',
        coordinates: [
          [-180, lat],
          [180, lat],
        ],
      },
    });
  }
  return { type: 'FeatureCollection' as const, features };
})();

const ROLE_COLORS: Record<'origin' | 'destination' | 'alternate' | 'waypoint', string> = {
  origin: '#0ea5e9',
  destination: '#0f172a',
  alternate: '#64748b',
  waypoint: '#f8fafc',
};

function routeIdentsOf(
  plan: flightplanModels.FlightPlanDetail,
  result: flightplanModels.CalculationResultView | null,
): string[] {
  if (!result) return [plan.input.origin, plan.input.destination].filter(Boolean);
  if (result.legs.length > 0) {
    const idents = [result.legs[0].from, ...result.legs.map((leg) => leg.to)];
    return idents.filter((ident, index) => ident && idents.indexOf(ident) === index);
  }
  return [plan.input.origin, plan.input.destination];
}

async function resolveAirport(ident: string): Promise<RoutePointCoord | null> {
  try {
    const response = await getAirport(ident);
    const airport = response.data;
    if (airport) {
      return {
        ident,
        lat: airport.lat,
        lon: airport.lon,
        kind: 'airport',
        name: airport.name,
      };
    }
  } catch {
    // unknown airport
  }
  return null;
}

async function resolveWaypoint(
  ident: string,
): Promise<RoutePointCoord | null> {
  try {
    const response = await listWaypoints({ q: ident, size: 20 });
    const matched = response.data?.items?.find(
      (item) => item.ident.toUpperCase() === ident,
    );
    if (matched) {
      return {
        ident,
        lat: matched.lat,
        lon: matched.lon,
        kind: 'waypoint',
        name: matched.type,
      };
    }
  } catch {
    // unknown waypoint
  }
  return null;
}

async function resolvePoint(
  ident: string,
  preferAirport: boolean,
): Promise<RoutePointCoord | null> {
  if (preferAirport) {
    return (await resolveAirport(ident)) ?? (await resolveWaypoint(ident));
  }
  return (await resolveWaypoint(ident)) ?? (await resolveAirport(ident));
}

function buildLegCollection(
  legs: flightplanModels.LegResult[],
  points: Record<string, RoutePointCoord>,
) {
  const features = legs.flatMap((leg) => {
    const from = points[leg.from.toUpperCase()];
    const to = points[leg.to.toUpperCase()];
    if (!from || !to) return [];
    return [
      {
        type: 'Feature' as const,
        properties: { seq: leg.seq },
        geometry: {
          type: 'LineString' as const,
          coordinates: [
            [from.lon, from.lat],
            [to.lon, to.lat],
          ],
        },
      },
    ];
  });
  return { type: 'FeatureCollection' as const, features };
}

function buildSelectedCollection(
  leg: flightplanModels.LegResult | undefined,
  points: Record<string, RoutePointCoord>,
) {
  if (!leg) return EMPTY_COLLECTION;
  const from = points[leg.from.toUpperCase()];
  const to = points[leg.to.toUpperCase()];
  if (!from || !to) return EMPTY_COLLECTION;
  return {
    type: 'FeatureCollection' as const,
    features: [
      {
        type: 'Feature' as const,
        properties: { seq: leg.seq },
        geometry: {
          type: 'LineString' as const,
          coordinates: [
            [from.lon, from.lat],
            [to.lon, to.lat],
          ],
        },
      },
    ],
  };
}

function createMarkerElement(
  point: RoutePointCoord,
  role: 'origin' | 'destination' | 'alternate' | 'waypoint',
): HTMLDivElement {
  const wrapper = document.createElement('div');
  wrapper.style.display = 'flex';
  wrapper.style.alignItems = 'center';
  wrapper.style.gap = '5px';
  wrapper.style.pointerEvents = 'auto';
  wrapper.title = point.name ? `${point.ident} · ${point.name}` : point.ident;
  if (role === 'alternate') wrapper.style.flexDirection = 'row-reverse';

  const dot = document.createElement('span');
  const isWaypoint = role === 'waypoint';
  const size = isWaypoint ? 9 : 13;
  dot.style.width = `${size}px`;
  dot.style.height = `${size}px`;
  dot.style.borderRadius = '9999px';
  dot.style.background = ROLE_COLORS[role];
  dot.style.border = isWaypoint ? `2px solid ${ROLE_COLORS.destination}` : '2px solid #ffffff';
  dot.style.boxShadow = '0 1px 4px rgba(15, 23, 42, 0.35)';
  dot.style.flexShrink = '0';
  wrapper.appendChild(dot);

  const label = document.createElement('span');
  label.textContent = point.ident;
  label.style.fontFamily = 'ui-monospace, SFMono-Regular, Menlo, monospace';
  label.style.fontSize = isWaypoint ? '10px' : '11px';
  label.style.fontWeight = isWaypoint ? '500' : '700';
  label.style.lineHeight = '1.2';
  label.style.padding = '1px 5px';
  label.style.borderRadius = '4px';
  label.style.color = isWaypoint ? '#475569' : '#0f172a';
  label.style.background = 'rgba(255, 255, 255, 0.92)';
  label.style.border = '1px solid rgba(15, 23, 42, 0.14)';
  label.style.boxShadow = '0 1px 2px rgba(15, 23, 42, 0.08)';
  label.style.whiteSpace = 'nowrap';
  wrapper.appendChild(label);
  return wrapper;
}

export function RouteMapCard({
  plan,
  result,
  selectedLegSeq,
  onSelectLeg,
  canCompute,
  onCompute,
}: {
  plan: flightplanModels.FlightPlanDetail;
  result: flightplanModels.CalculationResultView | null;
  selectedLegSeq: number | null;
  onSelectLeg: (seq: number | null) => void;
  canCompute: boolean;
  onCompute?: () => void;
}): JSX.Element {
  const canReadNavdata = usePermission('navdata:read');
  const containerRef = useRef<HTMLDivElement | null>(null);
  const mapRef = useRef<maplibregl.Map | null>(null);
  const markersRef = useRef<maplibregl.Marker[]>([]);
  const onSelectLegRef = useRef(onSelectLeg);
  onSelectLegRef.current = onSelectLeg;
  const [mapReady, setMapReady] = useState(false);
  const [mapError, setMapError] = useState(false);

  const routeIdents = useMemo(() => routeIdentsOf(plan, result), [plan, result]);
  const alternateIdents = useMemo(() => {
    if (!result) return [] as string[];
    return result.alternates
      .map((alternate) => alternate.icao.toUpperCase())
      .filter(
        (icao, index, list) =>
          list.indexOf(icao) === index &&
          icao !== plan.input.origin.toUpperCase() &&
          icao !== plan.input.destination.toUpperCase(),
      );
  }, [plan.input.destination, plan.input.origin, result]);

  const airportIdents = useMemo(() => {
    const set = new Set<string>([
      plan.input.origin.toUpperCase(),
      plan.input.destination.toUpperCase(),
      ...alternateIdents,
    ]);
    return set;
  }, [alternateIdents, plan.input.destination, plan.input.origin]);

  const allIdents = useMemo(() => {
    const set = new Set<string>([
      ...airportIdents,
      ...routeIdents.map((ident) => ident.toUpperCase()),
    ]);
    return [...set].sort();
  }, [airportIdents, routeIdents]);
  const identsKey = allIdents.join(',');

  const pointsQuery = useQuery({
    queryKey: ['route-map-points', identsKey],
    queryFn: async () => {
      const entries = await Promise.all(
        allIdents.map(async (ident) => {
          const point = await resolvePoint(ident, airportIdents.has(ident));
          return point ? ([ident, point] as const) : null;
        }),
      );
      return Object.fromEntries(entries.filter((entry): entry is readonly [string, RoutePointCoord] =>
        entry !== null,
      )) as Record<string, RoutePointCoord>;
    },
    enabled: Boolean(result) && canReadNavdata && allIdents.length > 0,
    staleTime: 5 * 60_000,
  });

  const points = useMemo(() => pointsQuery.data ?? {}, [pointsQuery.data]);
  const resultKey = result
    ? `${plan.id}:${result.meta?.version ?? 0}:${routeIdents.join('-')}`
    : '';
  const selectedLeg = result?.legs.find((leg) => leg.seq === selectedLegSeq);

  useEffect(() => {
    if (!result || !containerRef.current) return;
    const style: maplibregl.StyleSpecification = {
      version: 8,
      sources: {
        graticule: {
          type: 'geojson',
          data: GRATICULE_COLLECTION as never,
        },
        ...(MAP_TILE_URL
          ? {
              tiles: {
                type: 'raster' as const,
                tiles: [MAP_TILE_URL],
                tileSize: 256,
                attribution: MAP_TILE_ATTRIBUTION,
              },
            }
          : {}),
      },
      layers: [
        {
          id: 'background',
          type: 'background',
          paint: { 'background-color': '#e8eef5' },
        },
        {
          id: 'graticule-line',
          type: 'line',
          source: 'graticule',
          paint: {
            'line-color': '#94a3b8',
            'line-width': 0.6,
            'line-opacity': 0.35,
          },
        },
        ...(MAP_TILE_URL
          ? [
              {
                id: 'tiles',
                type: 'raster' as const,
                source: 'tiles',
                paint: {
                  'raster-opacity': 0.82,
                  'raster-saturation': -0.25,
                  'raster-contrast': 0.04,
                },
              },
            ]
          : []),
      ],
    };
    let map: maplibregl.Map;
    try {
      map = new maplibregl.Map({
        container: containerRef.current,
        style,
        center: [113, 31],
        zoom: 4,
        attributionControl: MAP_TILE_URL ? { compact: true } : false,
      });
    } catch (error) {
      // Headless / GPU-less environments cannot create a WebGL context; keep the rest of the
      // plan detail page usable and show a textual fallback instead of crashing the route.
      console.warn('Route map unavailable; WebGL context could not be created', error);
      setMapError(true);
      return;
    }
    setMapError(false);
    mapRef.current = map;
    map.addControl(new maplibregl.NavigationControl({ showCompass: false }), 'top-right');
    map.on('load', () => {
      map.addSource('route-legs', { type: 'geojson', data: EMPTY_COLLECTION });
      map.addLayer({
        id: 'route-legs-line',
        type: 'line',
        source: 'route-legs',
        layout: { 'line-cap': 'round', 'line-join': 'round' },
        paint: {
          'line-color': '#0f172a',
          'line-width': 3.5,
          'line-opacity': 0.88,
        },
      });
      map.addSource('selected-leg', { type: 'geojson', data: EMPTY_COLLECTION });
      map.addLayer({
        id: 'selected-leg-line',
        type: 'line',
        source: 'selected-leg',
        layout: { 'line-cap': 'round', 'line-join': 'round' },
        paint: {
          'line-color': '#f59e0b',
          'line-width': 7,
          'line-opacity': 0.95,
        },
      });
      map.on('click', 'route-legs-line', (event) => {
        const raw = event.features?.[0]?.properties?.seq;
        const seq = typeof raw === 'number' ? raw : Number.parseInt(String(raw ?? ''), 10);
        if (Number.isFinite(seq)) onSelectLegRef.current(seq);
      });
      map.on('mouseenter', 'route-legs-line', () => {
        map.getCanvas().style.cursor = 'pointer';
      });
      map.on('mouseleave', 'route-legs-line', () => {
        map.getCanvas().style.cursor = '';
      });
      setMapReady(true);
    });
    return () => {
      setMapReady(false);
      for (const marker of markersRef.current) marker.remove();
      markersRef.current = [];
      map.remove();
      mapRef.current = null;
    };
  }, [result, resultKey]);

  useEffect(() => {
    const map = mapRef.current;
    if (!map || !mapReady || !result) return;
    const legs = buildLegCollection(result.legs, points);
    const source = map.getSource('route-legs') as maplibregl.GeoJSONSource | undefined;
    source?.setData(legs as never);
  }, [mapReady, points, result, resultKey]);

  useEffect(() => {
    const map = mapRef.current;
    if (!map || !mapReady || !result) return;
    const selected = buildSelectedCollection(selectedLeg, points);
    const source = map.getSource('selected-leg') as maplibregl.GeoJSONSource | undefined;
    source?.setData(selected as never);
  }, [mapReady, points, result, selectedLeg, selectedLegSeq]);

  useEffect(() => {
    const map = mapRef.current;
    if (!map || !mapReady || !result) return;
    for (const marker of markersRef.current) marker.remove();
    markersRef.current = [];
    const origin = plan.input.origin.toUpperCase();
    const destination = plan.input.destination.toUpperCase();
    const orderedIdents = [
      ...routeIdents.map((ident) => ident.toUpperCase()),
      ...alternateIdents,
    ].filter((ident, index, list) => list.indexOf(ident) === index);
    const coords: Array<[number, number]> = [];
    for (const ident of orderedIdents) {
      const point = points[ident];
      if (!point) continue;
      const role: 'origin' | 'destination' | 'alternate' | 'waypoint' =
        ident === origin
          ? 'origin'
          : ident === destination
            ? 'destination'
            : alternateIdents.includes(ident)
              ? 'alternate'
              : 'waypoint';
      const element = createMarkerElement(point, role);
      const marker = new maplibregl.Marker({
        element,
        anchor: role === 'alternate' ? 'right' : 'left',
      })
        .setLngLat([point.lon, point.lat])
        .addTo(map);
      markersRef.current.push(marker);
      coords.push([point.lon, point.lat]);
    }
    if (coords.length >= 2) {
      const bounds = coords.reduce(
        (current, coord) => current.extend(coord),
        new maplibregl.LngLatBounds(coords[0], coords[0]),
      );
      map.fitBounds(bounds, { padding: 64, maxZoom: 7, duration: 0 });
    } else if (coords.length === 1) {
      map.jumpTo({ center: coords[0], zoom: 7 });
    }
  }, [alternateIdents, mapReady, plan.input.destination, plan.input.origin, points, result, routeIdents]);

  if (!result) {
    return (
      <Card className="w-full border-dashed">
        <CardContent className="flex flex-col items-center gap-3 px-4 py-12 text-center">
          <span className="flex h-12 w-12 items-center justify-center rounded-full bg-secondary text-muted-foreground">
            <MapIcon className="h-6 w-6" aria-hidden />
          </span>
          <div>
            <p className="text-sm font-semibold">尚未计算</p>
            <p className="mt-1 text-xs text-muted-foreground">
              当前计划为草稿，计算后将在地图上展示航路折线、航路点与起降/备降机场。
            </p>
          </div>
          {canCompute && onCompute ? (
            <Button size="sm" onClick={onCompute}>
              <Calculator className="h-4 w-4" aria-hidden />
              立即计算并生成
            </Button>
          ) : (
            <p className="text-xs text-muted-foreground">
              当前账号无计算权限，请联系有权限的签派员或管理员。
            </p>
          )}
        </CardContent>
      </Card>
    );
  }

  const routeLabel = routeIdents.join(' → ');
  const missingIdents =
    canReadNavdata && pointsQuery.isSuccess
      ? allIdents.filter((ident) => !points[ident])
      : [];

  return (
    <Card className="w-full overflow-hidden">
      <CardHeader className="flex-row flex-wrap items-center justify-between gap-2 space-y-0 p-4 pb-3">
        <div className="min-w-0">
          <CardTitle className="flex items-center gap-2 text-sm">
            <RouteIcon className="h-4 w-4 text-muted-foreground" aria-hidden />
            航路地图
          </CardTitle>
          <CardDescription className="mt-1 truncate text-xs">
            {routeLabel} · {formatNm(result.summary.distanceNm)} · 点击地图航段可与下方分段表联动
          </CardDescription>
        </div>
        {selectedLeg ? (
          <button
            type="button"
            onClick={() => onSelectLeg(null)}
            title="点击清除航段高亮"
            className="inline-flex items-center gap-1.5 rounded-full border border-warning/40 bg-warning/10 px-2.5 py-1 text-xs font-medium text-warning transition-colors hover:bg-warning/20"
          >
            当前航段 #{selectedLeg.seq}：{selectedLeg.from} → {selectedLeg.to}
            {selectedLeg.airway ? `（${selectedLeg.airway}）` : ''}
            <span aria-hidden>×</span>
          </button>
        ) : (
          <span className="text-[11px] text-muted-foreground">点击航段查看高亮</span>
        )}
      </CardHeader>
      <div className="relative h-[340px] w-full border-t border-border bg-secondary/40 sm:h-[380px]">
        <div
          ref={containerRef}
          className={`absolute inset-0 h-full w-full${mapError ? ' hidden' : ''}`}
          aria-label="航路地图"
        />

        {mapError ? (
          <div
            role="status"
            className="flex h-full w-full flex-col items-center justify-center gap-2 p-6 text-center"
          >
            <MapIcon className="h-6 w-6 text-muted-foreground" aria-hidden />
            <p className="text-sm font-medium">当前环境无法初始化 WebGL 地图</p>
            <p className="text-xs text-muted-foreground">
              航路与航段数据仍可在下方分段表中查看。
            </p>
          </div>
        ) : !canReadNavdata ? (
          <div className="pointer-events-none absolute inset-0 flex items-center justify-center p-4">
            <div className="rounded-md border border-border bg-card/95 px-3 py-2 text-xs text-muted-foreground shadow-sm">
              缺少 navdata:read 权限，无法解析航路点坐标。
            </div>
          </div>
        ) : pointsQuery.isLoading ? (
          <div className="pointer-events-none absolute left-3 top-3 inline-flex items-center gap-1.5 rounded-md border border-border bg-card/95 px-2.5 py-1.5 text-xs text-muted-foreground shadow-sm">
            <Loader2 className="h-3.5 w-3.5 animate-spin" aria-hidden />
            正在解析航路点坐标…
          </div>
        ) : pointsQuery.isError ? (
          <div className="absolute left-3 top-3 flex items-center gap-2 rounded-md border border-destructive/30 bg-card/95 px-2.5 py-1.5 text-xs text-destructive shadow-sm">
            <span>{resolveApiError(pointsQuery.error, '航路坐标加载失败')}</span>
            <button
              type="button"
              className="rounded p-0.5 hover:bg-secondary"
              aria-label="重试加载航路坐标"
              onClick={() => void pointsQuery.refetch()}
            >
              <RefreshCw className="h-3 w-3" aria-hidden />
            </button>
          </div>
        ) : missingIdents.length > 0 ? (
          <div className="pointer-events-none absolute left-3 top-3 rounded-md border border-warning/40 bg-card/95 px-2.5 py-1.5 text-xs text-warning shadow-sm">
            部分坐标未能解析：{missingIdents.join('、')}
          </div>
        ) : null}

        {!mapError ? (
        <div className="pointer-events-none absolute bottom-3 left-3 flex max-w-[calc(100%-4rem)] flex-wrap items-center gap-x-3 gap-y-1.5 rounded-md border border-border bg-card/95 px-3 py-2 text-[11px] text-muted-foreground shadow-sm backdrop-blur">
          <span className="inline-flex items-center gap-1.5">
            <span
              className="inline-block h-2.5 w-2.5 rounded-full border-2 border-white shadow-sm"
              style={{ background: ROLE_COLORS.origin }}
              aria-hidden
            />
            起飞机场
          </span>
          <span className="inline-flex items-center gap-1.5">
            <span
              className="inline-block h-2.5 w-2.5 rounded-full border-2 border-white shadow-sm"
              style={{ background: ROLE_COLORS.destination }}
              aria-hidden
            />
            降落机场
          </span>
          <span className="inline-flex items-center gap-1.5">
            <span
              className="inline-block h-2.5 w-2.5 rounded-full border-2 border-white shadow-sm"
              style={{ background: ROLE_COLORS.alternate }}
              aria-hidden
            />
            备降机场
          </span>
          <span className="inline-flex items-center gap-1.5">
            <span
              className="inline-block h-2 w-2 rounded-full border-2"
              style={{ background: ROLE_COLORS.waypoint, borderColor: ROLE_COLORS.destination }}
              aria-hidden
            />
            航路点
          </span>
          <span className="inline-flex items-center gap-1.5">
            <span className="inline-block h-[3px] w-5 rounded-full bg-warning" aria-hidden />
            当前航段
          </span>
          {!MAP_TILE_URL ? (
            <span className="text-muted-foreground/80">示意底图（无外部瓦片请求）</span>
          ) : null}
        </div>
        ) : null}
      </div>
    </Card>
  );
}
