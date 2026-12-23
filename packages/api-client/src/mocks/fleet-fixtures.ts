import type { FleetAircraft } from '../generated/flightplan-model';

export interface MockFleetAircraft extends FleetAircraft {
  tenantCode: string;
}

// Mirrors backend demo-migration/V1_1__seed_fleet.sql. NOT operational fleet data.
export const MOCK_FLEET_AIRCRAFT: MockFleetAircraft[] = [
  {
    id: 'ac_1',
    tenantCode: 'demo',
    registration: 'B-1001',
    aircraftTypeId: 'A320',
    status: 'ACTIVE',
    createdAt: '2026-12-01T00:00:00Z',
    updatedAt: '2026-12-10T08:00:00Z',
  },
  {
    id: 'ac_2',
    tenantCode: 'demo',
    registration: 'B-1002',
    aircraftTypeId: 'A320',
    status: 'ACTIVE',
    createdAt: '2026-12-01T00:00:00Z',
    updatedAt: '2026-12-11T08:00:00Z',
  },
  {
    id: 'ac_3',
    tenantCode: 'demo',
    registration: 'B-2001',
    aircraftTypeId: 'B738',
    status: 'ACTIVE',
    createdAt: '2026-12-01T00:00:00Z',
    updatedAt: '2026-12-12T08:00:00Z',
  },
  {
    id: 'ac_4',
    tenantCode: 'demo',
    registration: 'B-3001',
    aircraftTypeId: 'A359',
    status: 'ACTIVE',
    createdAt: '2026-12-01T00:00:00Z',
    updatedAt: '2026-12-13T08:00:00Z',
  },
  {
    id: 'ac_5',
    tenantCode: 'north',
    registration: 'B-9001',
    aircraftTypeId: 'C919',
    status: 'ACTIVE',
    createdAt: '2026-12-01T00:00:00Z',
    updatedAt: '2026-12-13T08:00:00Z',
  },
];
