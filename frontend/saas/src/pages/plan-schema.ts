import { z } from 'zod';
import type { flightplanModels } from '@aerotally/api-client';
import { fromUtcInput, nextWholeHourUtc, toUtcInput } from '@/lib/format';

const UTC_LOCAL_PATTERN = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}$/;
const FOUR_HOURS_MS = 24 * 60 * 60 * 1000;
const TEN_DAYS_MS = 10 * 24 * 60 * 60 * 1000;

function parseUtcLocal(value: string): number {
  if (!UTC_LOCAL_PATTERN.test(value)) return Number.NaN;
  return Date.parse(`${value}:00.000Z`);
}

function requiredInt(label: string, min: number, max: number) {
  return z
    .number({
      required_error: `请输入${label}`,
      invalid_type_error: `请输入${label}`,
    })
    .int(`${label}必须为整数`)
    .min(min, `${label}范围为 ${min.toLocaleString('en-US')}–${max.toLocaleString('en-US')}`)
    .max(max, `${label}范围为 ${min.toLocaleString('en-US')}–${max.toLocaleString('en-US')}`);
}

export const planSchema = z
  .object({
    origin: z
      .string()
      .trim()
      .toUpperCase()
      .regex(/^[A-Z]{4}$/, '请输入 4 位 ICAO 机场代码'),
    destination: z
      .string()
      .trim()
      .toUpperCase()
      .regex(/^[A-Z]{4}$/, '请输入 4 位 ICAO 机场代码'),
    etdUtc: z
      .string()
      .min(1, '请选择预计起飞时间（UTC）')
      .superRefine((value, ctx) => {
        const timestamp = parseUtcLocal(value);
        if (Number.isNaN(timestamp)) {
          ctx.addIssue({ code: z.ZodIssueCode.custom, message: '时间格式不正确，请重新选择' });
          return;
        }
        const now = Date.now();
        if (timestamp < now - FOUR_HOURS_MS) {
          ctx.addIssue({
            code: z.ZodIssueCode.custom,
            message: '预计起飞时间不能早于当前时间 24 小时前',
          });
        } else if (timestamp > now + TEN_DAYS_MS) {
          ctx.addIssue({
            code: z.ZodIssueCode.custom,
            message: '预计起飞时间不能晚于当前时间 10 天后',
          });
        }
      }),
    routeMode: z.enum(['AIRWAY', 'GREAT_CIRCLE'], {
      errorMap: () => ({ message: '请选择航路模式' }),
    }),
    routeText: z.string().trim().max(1000, '航路描述不能超过 1000 个字符'),
    aircraftType: z.string().trim().min(1, '请选择机型'),
    registration: z
      .string()
      .trim()
      .toUpperCase()
      .max(16, '机号不能超过 16 个字符'),
    payloadKg: requiredInt('业载', 0, 1_000_000),
    costIndex: requiredInt('成本指数', 0, 999),
    cruiseAltitudeFt: requiredInt('巡航高度', 5000, 45000),
    fuelPolicyId: z.string().trim().min(1, '请选择燃油政策'),
    extraFuelKg: requiredInt('额外油量', 0, 100000),
    alternateIcao: z
      .string()
      .trim()
      .toUpperCase()
      .refine((value) => value === '' || /^[A-Z]{4}$/.test(value), '请输入 4 位 ICAO 机场代码'),
    alternateRadiusNm: requiredInt('备降半径', 50, 500),
    etopsMinutes: z
      .number({ invalid_type_error: '请选择 ETOPS 改航时间' })
      .int('ETOPS 改航时间必须为整数')
      .refine(
        (value) => value === 0 || (value >= 60 && value <= 370),
        'ETOPS 改航时间须为 0（关闭）或 60–370 分钟',
      ),
  })
  .superRefine((values, ctx) => {
    if (
      /^[A-Z]{4}$/.test(values.origin) &&
      /^[A-Z]{4}$/.test(values.destination) &&
      values.origin === values.destination
    ) {
      ctx.addIssue({
        code: z.ZodIssueCode.custom,
        path: ['destination'],
        message: '目的机场不能与起飞机场相同',
      });
    }

    if (values.alternateIcao && values.alternateIcao === values.origin) {
      ctx.addIssue({
        code: z.ZodIssueCode.custom,
        path: ['alternateIcao'],
        message: '备降机场不能与起飞机场相同',
      });
    }
    if (values.alternateIcao && values.alternateIcao === values.destination) {
      ctx.addIssue({
        code: z.ZodIssueCode.custom,
        path: ['alternateIcao'],
        message: '备降机场不能与目的机场相同',
      });
    }

    if (values.routeMode === 'AIRWAY') {
      const trimmed = values.routeText.trim();
      if (!trimmed) {
        ctx.addIssue({
          code: z.ZodIssueCode.custom,
          path: ['routeText'],
          message: '航路模式下请填写航路（示例：ZSPD A593 PUD ZBAA）',
        });
        return;
      }
      const tokens = trimmed.toUpperCase().split(/\s+/);
      if (tokens.length < 2) {
        ctx.addIssue({
          code: z.ZodIssueCode.custom,
          path: ['routeText'],
          message: '航路描述格式不正确：需以起飞机场开头、目的机场结尾',
        });
        return;
      }
      if (/^[A-Z]{4}$/.test(values.origin) && tokens[0] !== values.origin) {
        ctx.addIssue({
          code: z.ZodIssueCode.custom,
          path: ['routeText'],
          message: `航路需以起飞机场 ${values.origin} 开头`,
        });
      }
      if (/^[A-Z]{4}$/.test(values.destination) && tokens[tokens.length - 1] !== values.destination) {
        ctx.addIssue({
          code: z.ZodIssueCode.custom,
          path: ['routeText'],
          message: `航路需以目的机场 ${values.destination} 结尾`,
        });
      }
    }
  });

export type PlanFormValues = z.infer<typeof planSchema>;

export type PlanFieldName = keyof PlanFormValues;

const STEP_FIELD_LIST: ReadonlyArray<ReadonlyArray<PlanFieldName>> = [
  ['origin', 'destination', 'etdUtc', 'routeMode', 'routeText'],
  ['aircraftType', 'registration', 'payloadKg', 'costIndex', 'cruiseAltitudeFt'],
  ['fuelPolicyId', 'extraFuelKg'],
  ['alternateIcao', 'alternateRadiusNm', 'etopsMinutes'],
  [],
];

export const WIZARD_STEPS: ReadonlyArray<{ id: number; title: string; fields: ReadonlyArray<PlanFieldName> }> = [
  { id: 1, title: '基本信息', fields: STEP_FIELD_LIST[0] },
  { id: 2, title: '机型与载重', fields: STEP_FIELD_LIST[1] },
  { id: 3, title: '燃油政策', fields: STEP_FIELD_LIST[2] },
  { id: 4, title: '备降与航路', fields: STEP_FIELD_LIST[3] },
  { id: 5, title: '检查并计算', fields: [] },
];

export const PLAN_FIELD_NAMES: ReadonlyArray<PlanFieldName> = STEP_FIELD_LIST.flat();

export function isPlanField(value: string): value is PlanFieldName {
  return (PLAN_FIELD_NAMES as ReadonlyArray<string>).includes(value);
}

export function normalizeServerField(field: string): string {
  const cleaned = field.replace(/^input\./, '').replace(/^request\./, '');
  return cleaned;
}

export function stepForField(field: string): number | null {
  const normalized = normalizeServerField(field);
  for (let index = 0; index < STEP_FIELD_LIST.length; index += 1) {
    if ((STEP_FIELD_LIST[index] as ReadonlyArray<string>).includes(normalized)) {
      return index + 1;
    }
  }
  return null;
}

export function stepFields(step: number): ReadonlyArray<PlanFieldName> {
  return STEP_FIELD_LIST[step - 1] ?? [];
}

export function defaultPlanFormValues(): PlanFormValues {
  return {
    origin: '',
    destination: '',
    etdUtc: nextWholeHourUtc(),
    routeMode: 'AIRWAY',
    routeText: '',
    aircraftType: '',
    registration: '',
    payloadKg: 12000,
    costIndex: 30,
    cruiseAltitudeFt: 33000,
    fuelPolicyId: '',
    extraFuelKg: 0,
    alternateIcao: '',
    alternateRadiusNm: 200,
    etopsMinutes: 0,
  };
}

export function toFlightPlanInput(values: PlanFormValues): flightplanModels.FlightPlanInput {
  const input: flightplanModels.FlightPlanInput = {
    origin: values.origin.trim().toUpperCase(),
    destination: values.destination.trim().toUpperCase(),
    etdUtc: fromUtcInput(values.etdUtc),
    routeMode: values.routeMode,
    aircraftType: values.aircraftType.trim(),
    payloadKg: values.payloadKg,
    costIndex: values.costIndex,
    cruiseAltitudeFt: values.cruiseAltitudeFt,
    fuelPolicyId: values.fuelPolicyId.trim(),
    extraFuelKg: values.extraFuelKg,
    alternateRadiusNm: values.alternateRadiusNm,
    etopsMinutes: values.etopsMinutes,
  };
  if (values.routeMode === 'AIRWAY') {
    input.routeText = values.routeText.trim().toUpperCase();
  }
  const registration = values.registration.trim().toUpperCase();
  if (registration) input.registration = registration;
  const alternateIcao = values.alternateIcao.trim().toUpperCase();
  if (alternateIcao) input.alternateIcao = alternateIcao;
  return input;
}

export function fromFlightPlanInput(
  input: flightplanModels.FlightPlanInput,
): PlanFormValues {
  let etdUtc = nextWholeHourUtc();
  const parsed = new Date(input.etdUtc);
  if (!Number.isNaN(parsed.getTime())) {
    etdUtc = toUtcInput(parsed);
  }
  return {
    origin: input.origin ?? '',
    destination: input.destination ?? '',
    etdUtc,
    routeMode: input.routeMode ?? 'AIRWAY',
    routeText: input.routeText ?? '',
    aircraftType: input.aircraftType ?? '',
    registration: input.registration ?? '',
    payloadKg: input.payloadKg ?? 0,
    costIndex: input.costIndex ?? 30,
    cruiseAltitudeFt: input.cruiseAltitudeFt ?? 33000,
    fuelPolicyId: input.fuelPolicyId ?? '',
    extraFuelKg: input.extraFuelKg ?? 0,
    alternateIcao: input.alternateIcao ?? '',
    alternateRadiusNm: input.alternateRadiusNm ?? 200,
    etopsMinutes: input.etopsMinutes ?? 0,
  };
}
