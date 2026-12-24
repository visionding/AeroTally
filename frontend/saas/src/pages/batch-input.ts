import { z } from 'zod';
import type { flightplanModels } from '@aerotally/api-client';

export const MAX_BATCH_ITEMS = 20;
export const BATCH_JOBS_STORAGE_PREFIX = 'aerotally.saas.batch-jobs.v1';

const ISO_INSTANT_PATTERN =
  /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}(?::\d{2}(?:\.\d+)?)?(?:Z|[+-]\d{2}:\d{2})$/;

function requiredInt(label: string, min: number, max: number) {
  return z
    .number({
      required_error: `缺少 ${label}`,
      invalid_type_error: `${label} 必须为数字`,
    })
    .int(`${label} 必须为整数`)
    .min(min, `${label} 范围为 ${min}–${max}`)
    .max(max, `${label} 范围为 ${min}–${max}`);
}

const batchItemSchema = z
  .object({
    origin: z
      .string({ required_error: '缺少 origin' })
      .trim()
      .toUpperCase()
      .regex(/^[A-Z]{4}$/, 'origin 须为 4 位 ICAO 机场代码'),
    destination: z
      .string({ required_error: '缺少 destination' })
      .trim()
      .toUpperCase()
      .regex(/^[A-Z]{4}$/, 'destination 须为 4 位 ICAO 机场代码'),
    etdUtc: z
      .string({ required_error: '缺少 etdUtc' })
      .refine(
        (value) => ISO_INSTANT_PATTERN.test(value) && !Number.isNaN(Date.parse(value)),
        'etdUtc 须为带时区的 ISO 8601 时间，例如 2026-12-23T08:00:00Z',
      ),
    routeMode: z
      .enum(['AIRWAY', 'GREAT_CIRCLE'], {
        errorMap: () => ({ message: 'routeMode 须为 AIRWAY 或 GREAT_CIRCLE' }),
      })
      .default('AIRWAY'),
    routeText: z.string().trim().max(1000, 'routeText 不能超过 1000 个字符').optional(),
    aircraftType: z
      .string({ required_error: '缺少 aircraftType' })
      .trim()
      .min(1, 'aircraftType 不能为空')
      .max(16, 'aircraftType 不能超过 16 个字符'),
    registration: z
      .string()
      .trim()
      .toUpperCase()
      .max(16, 'registration 不能超过 16 个字符')
      .optional(),
    payloadKg: requiredInt('payloadKg', 0, 1_000_000),
    costIndex: requiredInt('costIndex', 0, 999).default(30),
    cruiseAltitudeFt: requiredInt('cruiseAltitudeFt', 5000, 45000),
    fuelPolicyId: z
      .string({ required_error: '缺少 fuelPolicyId' })
      .trim()
      .min(1, 'fuelPolicyId 不能为空')
      .max(64, 'fuelPolicyId 不能超过 64 个字符'),
    extraFuelKg: requiredInt('extraFuelKg', 0, 100000).default(0),
    alternateIcao: z
      .string()
      .trim()
      .toUpperCase()
      .regex(/^[A-Z]{4}$/, 'alternateIcao 须为 4 位 ICAO 机场代码')
      .optional(),
    alternateRadiusNm: requiredInt('alternateRadiusNm', 50, 500).default(200),
    etopsMinutes: z
      .number({ invalid_type_error: 'etopsMinutes 必须为数字' })
      .int('etopsMinutes 必须为整数')
      .refine(
        (value) => value === 0 || (value >= 60 && value <= 370),
        'etopsMinutes 须为 0（关闭）或 60–370',
      )
      .default(0),
  })
  .superRefine((values, ctx) => {
    if (values.origin === values.destination) {
      ctx.addIssue({
        code: z.ZodIssueCode.custom,
        path: ['destination'],
        message: 'destination 不能与 origin 相同',
      });
    }
    if (values.alternateIcao && values.alternateIcao === values.origin) {
      ctx.addIssue({
        code: z.ZodIssueCode.custom,
        path: ['alternateIcao'],
        message: 'alternateIcao 不能与 origin 相同',
      });
    }
    if (values.alternateIcao && values.alternateIcao === values.destination) {
      ctx.addIssue({
        code: z.ZodIssueCode.custom,
        path: ['alternateIcao'],
        message: 'alternateIcao 不能与 destination 相同',
      });
    }
    if (values.routeMode === 'AIRWAY') {
      const trimmed = (values.routeText ?? '').trim().toUpperCase();
      if (!trimmed) {
        ctx.addIssue({
          code: z.ZodIssueCode.custom,
          path: ['routeText'],
          message: 'AIRWAY 模式须填写 routeText（示例：ZSPD A593 PUD ZBAA）',
        });
        return;
      }
      const tokens = trimmed.split(/\s+/);
      if (tokens.length < 2) {
        ctx.addIssue({
          code: z.ZodIssueCode.custom,
          path: ['routeText'],
          message: 'routeText 须以起飞机场开头、目的机场结尾',
        });
        return;
      }
      if (tokens[0] !== values.origin) {
        ctx.addIssue({
          code: z.ZodIssueCode.custom,
          path: ['routeText'],
          message: `routeText 须以 origin ${values.origin} 开头`,
        });
      }
      if (tokens[tokens.length - 1] !== values.destination) {
        ctx.addIssue({
          code: z.ZodIssueCode.custom,
          path: ['routeText'],
          message: `routeText 须以 destination ${values.destination} 结尾`,
        });
      }
    }
  });

type ParsedBatchItem = z.infer<typeof batchItemSchema>;

export type ParseBatchResult =
  | { ok: true; items: flightplanModels.FlightPlanInput[] }
  | { ok: false; errors: string[] };

function toFlightPlanInput(parsed: ParsedBatchItem): flightplanModels.FlightPlanInput {
  const input: flightplanModels.FlightPlanInput = {
    origin: parsed.origin,
    destination: parsed.destination,
    etdUtc: new Date(parsed.etdUtc).toISOString(),
    routeMode: parsed.routeMode,
    aircraftType: parsed.aircraftType,
    payloadKg: parsed.payloadKg,
    costIndex: parsed.costIndex,
    cruiseAltitudeFt: parsed.cruiseAltitudeFt,
    fuelPolicyId: parsed.fuelPolicyId,
    extraFuelKg: parsed.extraFuelKg,
    alternateRadiusNm: parsed.alternateRadiusNm,
    etopsMinutes: parsed.etopsMinutes,
  };
  if (parsed.routeMode === 'AIRWAY' && parsed.routeText) {
    input.routeText = parsed.routeText.toUpperCase();
  }
  if (parsed.registration) input.registration = parsed.registration;
  if (parsed.alternateIcao) input.alternateIcao = parsed.alternateIcao;
  return input;
}

function extractRawItems(root: unknown): unknown[] | null {
  if (Array.isArray(root)) return root;
  if (
    typeof root === 'object' &&
    root !== null &&
    Array.isArray((root as { items?: unknown }).items)
  ) {
    return (root as { items: unknown[] }).items;
  }
  return null;
}

export function parseBatchInput(raw: string): ParseBatchResult {
  const trimmed = raw.trim();
  if (!trimmed) {
    return { ok: false, errors: ['请粘贴或上传待计算的飞行计划 JSON'] };
  }
  let root: unknown;
  try {
    root = JSON.parse(trimmed);
  } catch (error) {
    const detail = error instanceof Error ? error.message : '未知语法错误';
    return { ok: false, errors: [`JSON 解析失败：${detail}`] };
  }
  const rawItems = extractRawItems(root);
  if (!rawItems) {
    return { ok: false, errors: ['输入须为 JSON 数组，或包含 items 数组的对象'] };
  }
  if (rawItems.length === 0) {
    return { ok: false, errors: ['至少需要 1 项飞行计划输入'] };
  }
  if (rawItems.length > MAX_BATCH_ITEMS) {
    return {
      ok: false,
      errors: [`单次最多提交 ${MAX_BATCH_ITEMS} 项，当前为 ${rawItems.length} 项`],
    };
  }

  const errors: string[] = [];
  const items: flightplanModels.FlightPlanInput[] = [];
  rawItems.forEach((rawItem, index) => {
    const result = batchItemSchema.safeParse(rawItem);
    if (result.success) {
      items.push(toFlightPlanInput(result.data));
      return;
    }
    for (const issue of result.error.issues) {
      const path = issue.path.length > 0 ? `.${issue.path.join('.')}` : '';
      errors.push(`items[${index}]${path}: ${issue.message}`);
    }
  });

  if (errors.length > 0) return { ok: false, errors };
  return { ok: true, items };
}

export function sampleBatchItems(now: Date = new Date()): flightplanModels.FlightPlanInput[] {
  const nextHour = (offsetHours: number): string => {
    const etd = new Date(now);
    etd.setUTCMinutes(0, 0, 0);
    etd.setUTCHours(etd.getUTCHours() + offsetHours);
    return etd.toISOString();
  };
  return [
    {
      origin: 'ZSPD',
      destination: 'ZBAA',
      etdUtc: nextHour(2),
      routeMode: 'AIRWAY',
      routeText: 'ZSPD A593 PUD ZBAA',
      aircraftType: 'A320',
      payloadKg: 12000,
      costIndex: 30,
      cruiseAltitudeFt: 33000,
      fuelPolicyId: 'standard-jet',
      extraFuelKg: 0,
      alternateRadiusNm: 200,
      etopsMinutes: 0,
    },
    {
      origin: 'ZGGG',
      destination: 'ZBAA',
      etdUtc: nextHour(3),
      routeMode: 'GREAT_CIRCLE',
      aircraftType: 'A320',
      payloadKg: 15000,
      costIndex: 25,
      cruiseAltitudeFt: 35000,
      fuelPolicyId: 'standard-jet',
      extraFuelKg: 500,
      alternateRadiusNm: 200,
      etopsMinutes: 0,
    },
  ];
}

export interface BatchJobEntry {
  jobId: string;
  item: flightplanModels.FlightPlanInput;
  submittedAt: string;
}

export function batchJobsStorageKey(tenantCode: string): string {
  const key = tenantCode.trim() || 'default';
  return `${BATCH_JOBS_STORAGE_PREFIX}.${key}`;
}

type StorageLike = Pick<Storage, 'getItem' | 'setItem'>;

function defaultStorage(): StorageLike | undefined {
  if (typeof window === 'undefined') return undefined;
  try {
    return window.localStorage;
  } catch {
    return undefined;
  }
}

function isBatchJobEntry(value: unknown): value is BatchJobEntry {
  if (typeof value !== 'object' || value === null) return false;
  const candidate = value as Partial<BatchJobEntry>;
  return (
    typeof candidate.jobId === 'string' &&
    candidate.jobId.startsWith('cj_') &&
    typeof candidate.submittedAt === 'string' &&
    typeof candidate.item === 'object' &&
    candidate.item !== null
  );
}

export function readBatchJobs(
  tenantCode: string,
  storage: StorageLike | undefined = defaultStorage(),
): BatchJobEntry[] {
  if (!storage) return [];
  try {
    const raw = storage.getItem(batchJobsStorageKey(tenantCode));
    if (!raw) return [];
    const parsed: unknown = JSON.parse(raw);
    if (!Array.isArray(parsed)) return [];
    return parsed.filter(isBatchJobEntry);
  } catch {
    return [];
  }
}

export function writeBatchJobs(
  tenantCode: string,
  entries: BatchJobEntry[],
  storage: StorageLike | undefined = defaultStorage(),
): void {
  if (!storage) return;
  try {
    storage.setItem(batchJobsStorageKey(tenantCode), JSON.stringify(entries));
  } catch {
    // ignore storage failures (quota exceeded, private mode etc.)
  }
}
