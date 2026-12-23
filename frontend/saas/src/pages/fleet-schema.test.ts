import { describe, expect, it } from 'vitest';
import { defaultFleetFormValues, fleetAircraftSchema } from './fleet-schema';

describe('fleetAircraftSchema', () => {
  it('accepts a valid registration, aircraft type and status', () => {
    const result = fleetAircraftSchema.safeParse({
      registration: ' b-0001 ',
      aircraftTypeId: 'A320',
      status: 'ACTIVE',
    });
    expect(result.success).toBe(true);
    if (result.success) {
      expect(result.data.registration).toBe('B-0001');
    }
  });

  it('rejects a registration outside the 2–10 uppercase alphanumeric/hyphen pattern', () => {
    for (const registration of ['', 'B', 'B_0001', 'B 0001', 'B-0001-EXTRA']) {
      const result = fleetAircraftSchema.safeParse({
        registration,
        aircraftTypeId: 'A320',
        status: 'ACTIVE',
      });
      expect(result.success).toBe(false);
    }
  });

  it('requires an aircraft type and a known status', () => {
    const missingType = fleetAircraftSchema.safeParse({
      registration: 'B-0001',
      aircraftTypeId: '',
      status: 'ACTIVE',
    });
    expect(missingType.success).toBe(false);

    const badStatus = fleetAircraftSchema.safeParse({
      registration: 'B-0001',
      aircraftTypeId: 'A320',
      status: 'RETIRED',
    });
    expect(badStatus.success).toBe(false);
  });

  it('defaults new aircraft to ACTIVE with empty fields', () => {
    expect(defaultFleetFormValues()).toEqual({
      registration: '',
      aircraftTypeId: '',
      status: 'ACTIVE',
    });
    expect(
      defaultFleetFormValues({ registration: 'B-1001', aircraftTypeId: 'A320', status: 'INACTIVE' }),
    ).toEqual({ registration: 'B-1001', aircraftTypeId: 'A320', status: 'INACTIVE' });
  });
});
