import type {
  AircraftType,
  AirportDetail,
  FuelPolicy,
} from '../generated/navdata-model';
import type {
  AlternateResult,
  CalculationResultView,
  EtopsAlternate,
  EtopsResult,
  FlightPlanInput,
  FuelBreakdown,
  LegResult,
  Notam,
  StationWeather,
  TrajectoryPoint,
  Warning,
  WeatherBriefing,
  WeightResult,
} from '../generated/flightplan-model';
import {
  MOCK_AIRCRAFT_TYPES,
  MOCK_AIRPORTS,
  MOCK_FUEL_POLICIES,
  MOCK_NAVDATA_CYCLE,
} from './navdata-fixtures';

export interface MockValidationIssue {
  field: string;
  message: string;
}

const RAD = Math.PI / 180;
const AIRWAY_PATTERN = /^[A-Z]{1,3}\d{1,4}$/;

function round(value: number, digits = 1): number {
  const factor = 10 ** digits;
  return Math.round(value * factor) / factor;
}

function gcdNm(a: { lat: number; lon: number }, b: { lat: number; lon: number }): number {
  const earthRadiusNm = 3440.065;
  const dLat = (b.lat - a.lat) * RAD;
  const dLon = (b.lon - a.lon) * RAD;
  const lat1 = a.lat * RAD;
  const lat2 = b.lat * RAD;
  const h =
    Math.sin(dLat / 2) ** 2 +
    Math.cos(lat1) * Math.cos(lat2) * Math.sin(dLon / 2) ** 2;
  return 2 * earthRadiusNm * Math.asin(Math.min(1, Math.sqrt(h)));
}

function bearingDeg(a: { lat: number; lon: number }, b: { lat: number; lon: number }): number {
  const lat1 = a.lat * RAD;
  const lat2 = b.lat * RAD;
  const dLon = (b.lon - a.lon) * RAD;
  const y = Math.sin(dLon) * Math.cos(lat2);
  const x = Math.cos(lat1) * Math.sin(lat2) - Math.sin(lat1) * Math.cos(lat2) * Math.cos(dLon);
  return (Math.atan2(y, x) / RAD + 360) % 360;
}

function hashString(value: string): number {
  let hash = 0;
  for (let index = 0; index < value.length; index += 1) {
    hash = (hash * 31 + value.charCodeAt(index)) >>> 0;
  }
  return hash;
}

function findAirport(icao: string): AirportDetail | undefined {
  return MOCK_AIRPORTS.find((item) => item.icao === icao);
}

export function validatePlanInput(input: FlightPlanInput): MockValidationIssue[] {
  const issues: MockValidationIssue[] = [];
  const origin = input.origin?.trim().toUpperCase() ?? '';
  const destination = input.destination?.trim().toUpperCase() ?? '';

  if (!/^[A-Z]{4}$/.test(origin)) {
    issues.push({ field: 'origin', message: '起飞机场须为 4 位 ICAO 代码' });
  } else if (!findAirport(origin)) {
    issues.push({ field: 'origin', message: `未知起飞机场：${origin}` });
  }
  if (!/^[A-Z]{4}$/.test(destination)) {
    issues.push({ field: 'destination', message: '目的机场须为 4 位 ICAO 代码' });
  } else if (!findAirport(destination)) {
    issues.push({ field: 'destination', message: `未知目的机场：${destination}` });
  }
  if (origin && origin === destination) {
    issues.push({ field: 'destination', message: '目的机场不能与起飞机场相同' });
  }

  const etd = Date.parse(input.etdUtc);
  if (Number.isNaN(etd)) {
    issues.push({ field: 'etdUtc', message: '预计起飞时间格式不正确' });
  } else {
    const now = Date.now();
    if (etd < now - 24 * 60 * 60 * 1000) {
      issues.push({ field: 'etdUtc', message: '预计起飞时间不能早于当前时间 24 小时前' });
    } else if (etd > now + 10 * 24 * 60 * 60 * 1000) {
      issues.push({ field: 'etdUtc', message: '预计起飞时间不能晚于当前时间 10 天后' });
    }
  }

  if (!MOCK_AIRCRAFT_TYPES.some((item) => item.icaoCode === input.aircraftType)) {
    issues.push({ field: 'aircraftType', message: `未知机型：${input.aircraftType ?? ''}` });
  }
  if (!MOCK_FUEL_POLICIES.some((item) => item.id === input.fuelPolicyId)) {
    issues.push({ field: 'fuelPolicyId', message: `未知燃油政策：${input.fuelPolicyId ?? ''}` });
  }
  if (input.registration && input.registration.length > 16) {
    issues.push({ field: 'registration', message: '机号不能超过 16 个字符' });
  }
  if (!Number.isInteger(input.payloadKg) || input.payloadKg < 0 || input.payloadKg > 1_000_000) {
    issues.push({ field: 'payloadKg', message: '业载须为 0–1,000,000 的整数' });
  }
  if (!Number.isInteger(input.costIndex) || input.costIndex < 0 || input.costIndex > 999) {
    issues.push({ field: 'costIndex', message: '成本指数须为 0–999 的整数' });
  }
  if (
    !Number.isInteger(input.cruiseAltitudeFt) ||
    input.cruiseAltitudeFt < 5000 ||
    input.cruiseAltitudeFt > 45000
  ) {
    issues.push({ field: 'cruiseAltitudeFt', message: '巡航高度须为 5,000–45,000 ft 的整数' });
  }
  const extra = input.extraFuelKg ?? 0;
  if (!Number.isInteger(extra) || extra < 0 || extra > 100000) {
    issues.push({ field: 'extraFuelKg', message: '额外油量须为 0–100,000 的整数' });
  }
  const radius = input.alternateRadiusNm ?? 200;
  if (!Number.isInteger(radius) || radius < 50 || radius > 500) {
    issues.push({ field: 'alternateRadiusNm', message: '备降半径须为 50–500 NM 的整数' });
  }
  if (input.alternateIcao) {
    const alternate = input.alternateIcao.trim().toUpperCase();
    if (!/^[A-Z]{4}$/.test(alternate)) {
      issues.push({ field: 'alternateIcao', message: '备降机场须为 4 位 ICAO 代码' });
    } else if (!findAirport(alternate)) {
      issues.push({ field: 'alternateIcao', message: `未知备降机场：${alternate}` });
    } else if (alternate === origin || alternate === destination) {
      issues.push({ field: 'alternateIcao', message: '备降机场不能与起降机场相同' });
    }
  }
  const etopsMinutes = input.etopsMinutes ?? 0;
  if (
    !Number.isInteger(etopsMinutes) ||
    (etopsMinutes !== 0 && (etopsMinutes < 60 || etopsMinutes > 370))
  ) {
    issues.push({ field: 'etopsMinutes', message: 'ETOPS 改航时间须为 0（关闭）或 60–370 分钟' });
  }

  if (input.routeMode === 'AIRWAY') {
    const text = (input.routeText ?? '').trim().toUpperCase();
    if (!text) {
      issues.push({ field: 'routeText', message: '航路模式下请填写航路' });
    } else {
      const tokens = text.split(/\s+/);
      if (tokens.length > 200) {
        issues.push({ field: 'routeText', message: '航路 token 数量不能超过 200' });
      }
      if (tokens[0] !== origin) {
        issues.push({ field: 'routeText', message: `航路须以起飞机场 ${origin} 开头` });
      }
      if (tokens[tokens.length - 1] !== destination) {
        issues.push({ field: 'routeText', message: `航路须以目的机场 ${destination} 结尾` });
      }
      const unknownIdentifiers = tokens.filter(
        (token, index) =>
          index > 0 &&
          index < tokens.length - 1 &&
          !AIRWAY_PATTERN.test(token) &&
          !/^[A-Z]{2,5}$/.test(token),
      );
      if (unknownIdentifiers.length > 0) {
        issues.push({ field: 'routeText', message: `无法识别的航路 token：${unknownIdentifiers[0]}` });
      }
    }
  }

  return issues;
}

interface RoutePoint {
  ident: string;
  lat: number;
  lon: number;
  airway: string | null;
}

function buildRoutePoints(
  mode: FlightPlanInput['routeMode'],
  routeText: string | undefined,
  origin: AirportDetail,
  destination: AirportDetail,
): RoutePoint[] {
  const start: RoutePoint = {
    ident: origin.icao,
    lat: origin.lat,
    lon: origin.lon,
    airway: null,
  };
  const end: RoutePoint = {
    ident: destination.icao,
    lat: destination.lat,
    lon: destination.lon,
    airway: null,
  };

  if (mode !== 'AIRWAY' || !routeText) {
    return [start, end];
  }

  const tokens = routeText.trim().toUpperCase().split(/\s+/);
  const middle = tokens.slice(1, -1);
  const waypoints: Array<{ ident: string; airway: string | null }> = [];
  let currentAirway: string | null = null;
  for (const token of middle) {
    if (AIRWAY_PATTERN.test(token)) {
      currentAirway = token;
    } else {
      waypoints.push({ ident: token, airway: currentAirway });
    }
  }

  if (waypoints.length === 0) {
    return [start, end];
  }

  const dLat = destination.lat - origin.lat;
  const dLon = destination.lon - origin.lon;
  const perpendicularScale = 0.06;
  const count = waypoints.length;
  const points: RoutePoint[] = [start];
  waypoints.forEach((waypoint, index) => {
    const fraction = (index + 1) / (count + 1);
    const drift =
      ((hashString(waypoint.ident) % 11) - 5) * 0.01 * perpendicularScale * 20 * fraction * (1 - fraction);
    const lat = origin.lat + dLat * fraction + dLon * drift;
    const lon = origin.lon + dLon * fraction - dLat * drift;
    points.push({ ident: waypoint.ident, lat, lon, airway: waypoint.airway });
  });
  points.push(end);
  return points;
}

function buildWeather(
  origin: AirportDetail,
  destination: AirportDetail,
  alternate: AirportDetail | null,
  now: string,
): WeatherBriefing {
  const stations = [origin, destination, ...(alternate ? [alternate] : [])];
  const stationWeather: StationWeather[] = [];
  for (const station of stations) {
    const temperature = 5 + (hashString(station.icao) % 18);
    const issuedAt = new Date(Date.parse(now) - 25 * 60 * 1000).toISOString();
    const validFrom = new Date(Date.parse(now) - 30 * 60 * 1000).toISOString();
    const validTo = new Date(Date.parse(now) + 6 * 60 * 60 * 1000).toISOString();
    stationWeather.push({
      stationIcao: station.icao,
      kind: 'METAR',
      raw: `METAR ${station.icao} ${issuedAt.slice(11, 16).replace(':', '')}Z 27012KT 9999 FEW030 ${String(
        temperature,
      ).padStart(2, '0')}/12 Q1013 NOSIG`,
      issuedAt,
      validFrom,
      validTo,
      source: 'DEMO',
      stale: false,
    });
    stationWeather.push({
      stationIcao: station.icao,
      kind: 'TAF',
      raw: `TAF ${station.icao} ${issuedAt.slice(11, 16).replace(':', '')}Z 30012KT 9999 SCT030 TEMPO 4000 -RA`,
      issuedAt,
      validFrom,
      validTo,
      source: 'DEMO',
      stale: false,
    });
  }
  const notams: Notam[] = [
    {
      id: `DEMO-${origin.icao}-001`,
      airportIcao: origin.icao,
      fir: 'ZSHA',
      classification: 'AD',
      validFrom: validFrom(now),
      validTo: validTo(now),
      text: `演示 NOTAM：${origin.icao} 机场滑行道部分区域维护，请以实际航行通告为准。`,
      source: 'DEMO',
      stale: false,
    },
    {
      id: `DEMO-${destination.icao}-002`,
      airportIcao: destination.icao,
      fir: 'ZBPE',
      classification: 'AD',
      validFrom: validFrom(now),
      validTo: validTo(now),
      text: `演示 NOTAM：${destination.icao} 机场灯光设备演示性检查，不作为签派依据。`,
      source: 'DEMO',
      stale: false,
    },
  ];
  return {
    generatedAt: now,
    observedAt: new Date(Date.parse(now) - 30 * 60 * 1000).toISOString(),
    source: 'DEMO',
    stale: false,
    stationWeather,
    notams,
  };
}

function validFrom(now: string): string {
  return new Date(Date.parse(now) - 24 * 60 * 60 * 1000).toISOString();
}

function validTo(now: string): string {
  return new Date(Date.parse(now) + 24 * 60 * 60 * 1000).toISOString();
}

function longestRunway(airport: AirportDetail): { designator: string; lengthM: number } | null {
  if (airport.runways.length === 0) return null;
  return airport.runways.reduce((best, runway) =>
    runway.lengthM > best.lengthM ? runway : best,
  );
}

function buildMockEtops(
  input: FlightPlanInput,
  aircraft: AircraftType,
  points: RoutePoint[],
  legs: LegResult[],
  warnings: Warning[],
): EtopsResult {
  const diversionSpeedKt = round(aircraft.tasKt * 0.85, 1);
  const ruleTimeMin = input.etopsMinutes ?? 0;
  if (ruleTimeMin === 0) {
    return {
      enabled: false,
      ruleTimeMin: 0,
      diversionSpeedKt,
      radiusNm: 0,
      maxDiversionDistanceNm: null,
      maxDiversionTimeMin: null,
      withinLimit: true,
      suitableAirportCount: 0,
      criticalPoint: null,
      alternates: [],
    };
  }
  const radiusRaw = (diversionSpeedKt * ruleTimeMin) / 60;
  const suitable = MOCK_AIRPORTS.filter((airport) => {
    const runway = longestRunway(airport);
    return runway != null && runway.lengthM >= aircraft.runwayLenM;
  }).sort((a, b) => a.icao.localeCompare(b.icao));
  if (suitable.length === 0) {
    warnings.push({
      code: 'ETOPS_LIMIT_EXCEEDED',
      message: 'ETOPS 评估失败：无满足跑道要求的备降机场',
      severity: 'ERROR',
    });
    return {
      enabled: true,
      ruleTimeMin,
      diversionSpeedKt,
      radiusNm: round(radiusRaw, 1),
      maxDiversionDistanceNm: null,
      maxDiversionTimeMin: null,
      withinLimit: false,
      suitableAirportCount: 0,
      criticalPoint: null,
      alternates: [],
    };
  }

  const minDistanceByAirport = new Map<string, number>();
  let maxNearestDistance: number | null = null;
  let critical: {
    lat: number;
    lon: number;
    elapsedMin: number;
    icao: string;
    distanceNm: number;
  } | null = null;
  let elapsedBeforeLeg = 0;
  for (let index = 0; index < legs.length; index += 1) {
    const from = points[index];
    const to = points[index + 1];
    const leg = legs[index];
    const geometryDistance = gcdNm(from, to);
    const steps = Math.max(1, Math.ceil(geometryDistance / 50));
    const start = index === 0 ? 0 : 1;
    for (let s = start; s <= steps; s += 1) {
      const fraction = s / steps;
      const sample = {
        lat: from.lat + (to.lat - from.lat) * fraction,
        lon: from.lon + (to.lon - from.lon) * fraction,
      };
      const sampleElapsed = elapsedBeforeLeg + leg.timeMin * fraction;
      let nearestIcao = '';
      let nearestDistance = Number.POSITIVE_INFINITY;
      for (const airport of suitable) {
        const distance = gcdNm(sample, airport);
        if (
          distance < nearestDistance ||
          (distance === nearestDistance && airport.icao < nearestIcao)
        ) {
          nearestIcao = airport.icao;
          nearestDistance = distance;
        }
        const previous = minDistanceByAirport.get(airport.icao);
        if (previous == null || distance < previous) {
          minDistanceByAirport.set(airport.icao, distance);
        }
      }
      if (maxNearestDistance == null || nearestDistance > maxNearestDistance) {
        maxNearestDistance = nearestDistance;
        critical = {
          lat: sample.lat,
          lon: sample.lon,
          elapsedMin: sampleElapsed,
          icao: nearestIcao,
          distanceNm: nearestDistance,
        };
      }
    }
    elapsedBeforeLeg += leg.timeMin;
  }

  const maxDistance = maxNearestDistance ?? 0;
  const maxDiversionTimeMin = round((maxDistance / diversionSpeedKt) * 60, 1);
  const withinLimit = maxDistance <= radiusRaw;
  if (!withinLimit) {
    warnings.push({
      code: 'ETOPS_LIMIT_EXCEEDED',
      message: `ETOPS 改航时间超限：最大改航时间 ${maxDiversionTimeMin.toFixed(1)} 分钟，超过限制 ${ruleTimeMin} 分钟`,
      severity: 'ERROR',
    });
  }

  const alternates: EtopsAlternate[] = suitable
    .map((airport) => ({
      airport,
      distanceNm: minDistanceByAirport.get(airport.icao) ?? 0,
    }))
    .sort(
      (a, b) =>
        a.distanceNm - b.distanceNm || a.airport.icao.localeCompare(b.airport.icao),
    )
    .slice(0, 5)
    .map(({ airport, distanceNm }) => ({
      icao: airport.icao,
      name: airport.name,
      distanceToRouteNm: round(distanceNm, 1),
      runwayLengthM: longestRunway(airport)?.lengthM ?? 0,
      weatherOk: hashString(`${airport.icao}-${input.destination}`) % 5 !== 0,
    }));

  return {
    enabled: true,
    ruleTimeMin,
    diversionSpeedKt,
    radiusNm: round(radiusRaw, 1),
    maxDiversionDistanceNm: round(maxDistance, 1),
    maxDiversionTimeMin,
    withinLimit,
    suitableAirportCount: suitable.length,
    criticalPoint: critical
      ? {
          lat: round(critical.lat, 4),
          lon: round(critical.lon, 4),
          elapsedMin: round(critical.elapsedMin, 1),
          nearestIcao: critical.icao,
          nearestDistanceNm: round(critical.distanceNm, 1),
          nearestTimeMin: round((critical.distanceNm / diversionSpeedKt) * 60, 1),
        }
      : null,
    alternates,
  };
}

export interface MockCalculationOptions {
  version?: number | null;
  calculatedAt?: string;
  weatherSnapshotAt?: string;
  aircraftType?: AircraftType;
  fuelPolicy?: FuelPolicy;
}

export function buildMockCalculation(
  input: FlightPlanInput,
  options: MockCalculationOptions = {},
): CalculationResultView | null {
  const origin = findAirport(input.origin);
  const destination = findAirport(input.destination);
  const aircraft =
    options.aircraftType ?? MOCK_AIRCRAFT_TYPES.find((item) => item.icaoCode === input.aircraftType);
  const policy =
    options.fuelPolicy ?? MOCK_FUEL_POLICIES.find((item) => item.id === input.fuelPolicyId);
  if (!origin || !destination || !aircraft || !policy) return null;

  const now = options.calculatedAt ?? new Date().toISOString();
  const points = buildRoutePoints(input.routeMode, input.routeText, origin, destination);
  const windDirDeg = 270;
  const windKt = 15 + Math.abs(input.cruiseAltitudeFt - 30000) / 5000;

  const legs: LegResult[] = [];
  for (let index = 0; index < points.length - 1; index += 1) {
    const from = points[index];
    const to = points[index + 1];
    const distanceNm = gcdNm(from, to);
    const trueCourseDeg = bearingDeg(from, to);
    const headwind = windKt * Math.cos((trueCourseDeg - windDirDeg) * RAD);
    const groundSpeedKt = Math.max(120, aircraft.tasKt - headwind);
    const timeMin = (distanceNm / groundSpeedKt) * 60;
    const fuelKg = (aircraft.fuelFlowKgH * timeMin) / 60;
    legs.push({
      seq: index + 1,
      from: from.ident,
      to: to.ident,
      airway: from.airway ?? (input.routeMode === 'GREAT_CIRCLE' ? null : 'DCT'),
      distanceNm: round(distanceNm, 1),
      trueCourseDeg: round(trueCourseDeg, 1),
      windDirDeg,
      windKt: round(windKt, 0),
      groundSpeedKt: round(groundSpeedKt, 1),
      timeMin: round(timeMin, 1),
      fuelKg: round(fuelKg, 1),
      altitudeFt: input.cruiseAltitudeFt,
    });
  }

  const totalDistanceNm = legs.reduce((sum, leg) => sum + leg.distanceNm, 0);
  const totalFlightTimeMin = legs.reduce((sum, leg) => sum + leg.timeMin, 0);
  const tripFuelKg = legs.reduce((sum, leg) => sum + leg.fuelKg, 0);

  const etdMs = Date.parse(input.etdUtc);
  const trajectory: TrajectoryPoint[] = [];
  let cumulativeMin = 0;
  const validEtdMs = Number.isNaN(etdMs) ? 0 : etdMs;
  trajectory.push({
    seq: 1,
    ident: points[0].ident,
    lat: round(points[0].lat, 4),
    lon: round(points[0].lon, 4),
    timeUtc: new Date(validEtdMs).toISOString(),
    elapsedMin: 0,
    altitudeFt: 0,
    phase: 'ORIGIN',
  });
  legs.forEach((leg, index) => {
    cumulativeMin += leg.timeMin;
    const point = points[index + 1];
    const last = index === legs.length - 1;
    trajectory.push({
      seq: index + 2,
      ident: point.ident,
      lat: round(point.lat, 4),
      lon: round(point.lon, 4),
      timeUtc: new Date(validEtdMs + Math.round(cumulativeMin * 60) * 1000).toISOString(),
      elapsedMin: round(cumulativeMin, 1),
      altitudeFt: last ? 0 : input.cruiseAltitudeFt,
      phase: last ? 'DESTINATION' : 'ENROUTE',
    });
  });

  const etopsWarnings: Warning[] = [];
  const etops = buildMockEtops(input, aircraft, points, legs, etopsWarnings);

  const radiusNm = input.alternateRadiusNm ?? 200;
  const candidates = MOCK_AIRPORTS.filter(
    (item) => item.icao !== origin.icao && item.icao !== destination.icao,
  )
    .map((item) => {
      const distanceNm = gcdNm(destination, item);
      const weatherOk = hashString(`${item.icao}-${destination.icao}`) % 5 !== 0;
      const score = Math.max(0, 100 - distanceNm * 0.18 + (weatherOk ? 15 : -25));
      return { item, distanceNm, weatherOk, score };
    })
    .filter((entry) => entry.distanceNm >= 20 && entry.distanceNm <= radiusNm)
    .sort((a, b) => {
      if (a.weatherOk !== b.weatherOk) return a.weatherOk ? -1 : 1;
      if (b.score !== a.score) return b.score - a.score;
      return a.distanceNm - b.distanceNm;
    });

  const alternates: AlternateResult[] = candidates.slice(0, 3).map((entry, index) => ({
    rank: index + 1,
    icao: entry.item.icao,
    name: entry.item.name,
    distanceNm: round(entry.distanceNm, 1),
    weatherOk: entry.weatherOk,
    score: round(entry.score, 1),
    reason: entry.weatherOk
      ? `距离 ${round(entry.distanceNm, 1)} NM，天气可用`
      : `距离 ${round(entry.distanceNm, 1)} NM，天气不可用`,
  }));

  const requestedAlternate = input.alternateIcao
    ? findAirport(input.alternateIcao)
    : candidates[0]?.item ?? null;
  const alternateDistanceNm = requestedAlternate ? gcdNm(destination, requestedAlternate) : 0;
  const alternateFuelKg = requestedAlternate
    ? (alternateDistanceNm / aircraft.tasKt) * aircraft.fuelFlowKgH
    : 0;

  const taxiKg = policy.taxiKg;
  const contingencyKg = (tripFuelKg * policy.contingencyPct) / 100;
  const finalReserveKg = (policy.holdingFlowKgH * policy.finalReserveMin) / 60;
  const extraKg = input.extraFuelKg ?? 0;
  const tankeringKg = 0;
  const takeoffFuelKg = Math.round(
    taxiKg + tripFuelKg + contingencyKg + alternateFuelKg + finalReserveKg + extraKg + tankeringKg,
  );
  const landingFuelKg = Math.round(takeoffFuelKg - taxiKg - tripFuelKg);

  const fuel: FuelBreakdown = {
    taxiKg: Math.round(taxiKg),
    tripKg: Math.round(tripFuelKg),
    contingencyKg: Math.round(contingencyKg),
    alternateKg: Math.round(alternateFuelKg),
    finalReserveKg: Math.round(finalReserveKg),
    extraKg: Math.round(extraKg),
    tankeringKg,
    takeoffFuelKg,
    landingFuelKg,
  };

  const zfwKg = aircraft.dowKg + input.payloadKg;
  const towKg = zfwKg + takeoffFuelKg;
  const lwKg = zfwKg + landingFuelKg;
  const limits: Array<{ factor: NonNullable<WeightResult['limitingFactor']>; ok: boolean }> = [
    { factor: 'ZFW', ok: zfwKg <= aircraft.mzfwKg },
    { factor: 'MTOW', ok: towKg <= aircraft.mtowKg },
    { factor: 'MLW', ok: lwKg <= aircraft.mlwKg },
    { factor: 'MAX_FUEL', ok: takeoffFuelKg <= aircraft.maxFuelKg },
  ];
  const failedLimit = limits.find((item) => !item.ok);
  const takeoffRunway = longestRunway(origin);
  const landingRunway = longestRunway(destination);
  const weight: WeightResult = {
    dowKg: aircraft.dowKg,
    zfwKg,
    towKg,
    lwKg,
    mtowKg: aircraft.mtowKg,
    mlwKg: aircraft.mlwKg,
    mzfwKg: aircraft.mzfwKg,
    maxFuelKg: aircraft.maxFuelKg,
    cgPct: null,
    cgStatus: 'NOT_COMPUTED',
    limitsOk: !failedLimit,
    limitingFactor: failedLimit?.factor ?? null,
    maxPayloadKg: Math.max(0, aircraft.mzfwKg - aircraft.dowKg),
    takeoffRunway: takeoffRunway?.designator,
    landingRunway: landingRunway?.designator,
    takeoffRunwayLengthM: takeoffRunway?.lengthM,
    landingRunwayLengthM: landingRunway?.lengthM,
    requiredRunwayLengthM: aircraft.runwayLenM,
  };

  const warnings: Warning[] = [
    {
      code: 'DEMO_DATA_NOT_FOR_DISPATCH',
      message: '演示数据，不作为实际飞行或签派依据。',
      severity: 'INFO',
    },
    ...etopsWarnings,
  ];
  if (failedLimit) {
    warnings.push({
      code: 'WEIGHT_LIMIT_EXCEEDED',
      message: `重量超出限制：${failedLimit.factor}（演示性校验，请核对载重与燃油）。`,
      severity: 'WARNING',
    });
  }
  if (!requestedAlternate) {
    warnings.push({
      code: 'ALTERNATE_NONE',
      message: `在目的机场 ${radiusNm} NM 半径内未找到可用备降机场。`,
      severity: 'WARNING',
    });
  }
  if (weight.requiredRunwayLengthM != null) {
    const tooShortTakeoff =
      takeoffRunway && takeoffRunway.lengthM < weight.requiredRunwayLengthM
        ? takeoffRunway
        : null;
    const tooShortLanding =
      landingRunway && landingRunway.lengthM < weight.requiredRunwayLengthM ? landingRunway : null;
    if (tooShortTakeoff || tooShortLanding) {
      warnings.push({
        code: 'RUNWAY_LENGTH_INSUFFICIENT',
        message: `跑道长度不足：机型所需 ${weight.requiredRunwayLengthM} m。`,
        severity: 'WARNING',
      });
    }
  }

  const weather = buildWeather(origin, destination, requestedAlternate ?? null, now);

  return {
    summary: {
      distanceNm: round(totalDistanceNm, 1),
      flightTimeMin: round(totalFlightTimeMin, 1),
      blockTimeMin: round(totalFlightTimeMin + policy.taxiMin, 1),
      takeoffFuelKg,
      tripFuelKg: Math.round(tripFuelKg),
      landingFuelKg,
    },
    fuel,
    weight,
    legs,
    trajectory,
    etops,
    alternates,
    weather,
    warnings,
    meta: {
      version: options.version ?? null,
      calculatedAt: now,
      navdataCycle: MOCK_NAVDATA_CYCLE.airacCode,
      weatherSnapshotAt: options.weatherSnapshotAt ?? now,
      stale: false,
    },
  };
}
