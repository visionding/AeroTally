import { z } from 'zod';

export const REGISTRATION_PATTERN = /^[A-Z0-9-]{2,10}$/;

export const fleetAircraftSchema = z.object({
  registration: z
    .string()
    .trim()
    .toUpperCase()
    .regex(REGISTRATION_PATTERN, '注册号必须为 2–10 位大写字母、数字或连字符'),
  aircraftTypeId: z.string().trim().min(1, '请选择机型').max(16, '机型 ID 不能超过 16 个字符'),
  status: z.enum(['ACTIVE', 'INACTIVE'], {
    errorMap: () => ({ message: '请选择状态' }),
  }),
});

export type FleetAircraftFormValues = z.infer<typeof fleetAircraftSchema>;

export function defaultFleetFormValues(
  aircraft?: { registration: string; aircraftTypeId: string; status: 'ACTIVE' | 'INACTIVE' } | null,
): FleetAircraftFormValues {
  return {
    registration: aircraft?.registration ?? '',
    aircraftTypeId: aircraft?.aircraftTypeId ?? '',
    status: aircraft?.status ?? 'ACTIVE',
  };
}
