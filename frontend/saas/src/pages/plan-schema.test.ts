import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import {
  defaultPlanFormValues,
  fromFlightPlanInput,
  planSchema,
  stepForField,
  toFlightPlanInput,
  type PlanFormValues,
} from './plan-schema';

const NOW = Date.parse('2026-12-23T08:30:00.000Z');

function validValues(overrides: Partial<PlanFormValues> = {}): PlanFormValues {
  return {
    ...defaultPlanFormValues(),
    origin: 'ZSPD',
    destination: 'ZBAA',
    etdUtc: '2026-12-24T08:00',
    routeMode: 'AIRWAY',
    routeText: 'ZSPD A593 PUD ZBAA',
    aircraftType: 'A320',
    payloadKg: 12000,
    fuelPolicyId: 'standard-jet',
    ...overrides,
  };
}

describe('planSchema', () => {
  beforeEach(() => {
    vi.useFakeTimers();
    vi.setSystemTime(NOW);
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  it('accepts a complete valid airway plan', () => {
    const result = planSchema.safeParse(validValues());
    expect(result.success).toBe(true);
  });

  it('requires route text that starts at origin and ends at destination in AIRWAY mode', () => {
    const missing = planSchema.safeParse(validValues({ routeText: '' }));
    expect(missing.success).toBe(false);
    if (!missing.success) {
      expect(missing.error.flatten().fieldErrors.routeText?.[0]).toContain('请填写航路');
    }

    const mismatch = planSchema.safeParse(validValues({ routeText: 'ZGGG A593 PUD ZBAA' }));
    expect(mismatch.success).toBe(false);
    if (!mismatch.success) {
      expect(mismatch.error.flatten().fieldErrors.routeText?.[0]).toContain('ZSPD');
    }
  });

  it('ignores empty route text for GREAT_CIRCLE mode', () => {
    const result = planSchema.safeParse(validValues({ routeMode: 'GREAT_CIRCLE', routeText: '' }));
    expect(result.success).toBe(true);
    if (result.success) {
      expect(toFlightPlanInput(result.data).routeText).toBeUndefined();
    }
  });

  it('rejects identical origin and destination', () => {
    const result = planSchema.safeParse(validValues({ destination: 'ZSPD' }));
    expect(result.success).toBe(false);
    if (!result.success) {
      expect(result.error.flatten().fieldErrors.destination?.[0]).toBe('目的机场不能与起飞机场相同');
    }
  });

  it('rejects an alternate equal to origin or destination', () => {
    const result = planSchema.safeParse(validValues({ alternateIcao: 'ZBAA' }));
    expect(result.success).toBe(false);
    if (!result.success) {
      expect(result.error.flatten().fieldErrors.alternateIcao?.[0]).toBe('备降机场不能与目的机场相同');
    }
  });

  it('enforces ETD window and numeric bounds', () => {
    const tooEarly = planSchema.safeParse(validValues({ etdUtc: '2026-12-21T08:00' }));
    expect(tooEarly.success).toBe(false);

    const tooFar = planSchema.safeParse(validValues({ etdUtc: '2027-01-05T08:00' }));
    expect(tooFar.success).toBe(false);

    const badAltitude = planSchema.safeParse(validValues({ cruiseAltitudeFt: 46000 }));
    expect(badAltitude.success).toBe(false);
  });

  it('maps form values to API input with UTC ISO time and uppercase codes', () => {
    const values = validValues({
      origin: ' zspd ',
      destination: 'zbaa',
      registration: ' b-1001 ',
      alternateIcao: 'zbtj',
      alternateRadiusNm: 150,
      extraFuelKg: 500,
      etopsMinutes: 120,
    });
    const parsed = planSchema.parse(values);
    const input = toFlightPlanInput(parsed);
    expect(input.origin).toBe('ZSPD');
    expect(input.destination).toBe('ZBAA');
    expect(input.etdUtc).toBe('2026-12-24T08:00:00.000Z');
    expect(input.registration).toBe('B-1001');
    expect(input.alternateIcao).toBe('ZBTJ');
    expect(input.alternateRadiusNm).toBe(150);
    expect(input.extraFuelKg).toBe(500);
    expect(input.etopsMinutes).toBe(120);
  });

  it('accepts disabled or 60–370 minute ETOPS and rejects other values', () => {
    expect(planSchema.safeParse(validValues({ etopsMinutes: 0 })).success).toBe(true);
    expect(planSchema.safeParse(validValues({ etopsMinutes: 60 })).success).toBe(true);
    expect(planSchema.safeParse(validValues({ etopsMinutes: 370 })).success).toBe(true);
    expect(planSchema.safeParse(validValues({ etopsMinutes: 30 })).success).toBe(false);
    expect(planSchema.safeParse(validValues({ etopsMinutes: 371 })).success).toBe(false);
  });

  it('round-trips an API input back to form values', () => {
    const values = fromFlightPlanInput({
      origin: 'ZSPD',
      destination: 'ZBAA',
      etdUtc: '2026-12-24T08:00:00Z',
      routeMode: 'GREAT_CIRCLE',
      aircraftType: 'A320',
      registration: 'B-1001',
      payloadKg: 9000,
      costIndex: 20,
      cruiseAltitudeFt: 31000,
      fuelPolicyId: 'standard-jet',
      extraFuelKg: 200,
      alternateIcao: 'ZBTJ',
      alternateRadiusNm: 180,
      etopsMinutes: 180,
    });
    expect(values.etdUtc).toBe('2026-12-24T08:00');
    expect(values.routeMode).toBe('GREAT_CIRCLE');
    expect(values.alternateRadiusNm).toBe(180);
    expect(values.extraFuelKg).toBe(200);
    expect(values.etopsMinutes).toBe(180);

    const legacy = fromFlightPlanInput({
      origin: 'ZSPD',
      destination: 'ZBAA',
      etdUtc: '2026-12-24T08:00:00Z',
      routeMode: 'AIRWAY',
      aircraftType: 'A320',
      payloadKg: 9000,
      costIndex: 20,
      cruiseAltitudeFt: 31000,
      fuelPolicyId: 'standard-jet',
    });
    expect(legacy.etopsMinutes).toBe(0);
  });

  it('maps server field names to wizard steps', () => {
    expect(stepForField('origin')).toBe(1);
    expect(stepForField('input.routeText')).toBe(1);
    expect(stepForField('payloadKg')).toBe(2);
    expect(stepForField('fuelPolicyId')).toBe(3);
    expect(stepForField('alternateIcao')).toBe(4);
    expect(stepForField('etopsMinutes')).toBe(4);
    expect(stepForField('unknown')).toBeNull();
  });
});
