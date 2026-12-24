import { describe, expect, it } from 'vitest';
import {
  batchJobsStorageKey,
  parseBatchInput,
  readBatchJobs,
  sampleBatchItems,
  writeBatchJobs,
  type BatchJobEntry,
} from './batch-input';

const VALID_ITEM = {
  origin: 'zspd',
  destination: 'ZBAA',
  etdUtc: '2026-12-23T08:00:00Z',
  routeMode: 'AIRWAY',
  routeText: 'zspd a593 pud zbaa',
  aircraftType: 'A320',
  payloadKg: 12000,
  cruiseAltitudeFt: 33000,
  fuelPolicyId: 'standard-jet',
};

describe('parseBatchInput', () => {
  it('accepts an array or items wrapper and applies defaults', () => {
    const direct = parseBatchInput(JSON.stringify([VALID_ITEM]));
    expect(direct.ok).toBe(true);
    if (direct.ok) {
      expect(direct.items).toHaveLength(1);
      expect(direct.items[0]).toMatchObject({
        origin: 'ZSPD',
        destination: 'ZBAA',
        routeMode: 'AIRWAY',
        routeText: 'ZSPD A593 PUD ZBAA',
        costIndex: 30,
        extraFuelKg: 0,
        alternateRadiusNm: 200,
        etopsMinutes: 0,
      });
      expect(direct.items[0]?.routeText).toBe('ZSPD A593 PUD ZBAA');
    }

    const wrapped = parseBatchInput(JSON.stringify({ items: [VALID_ITEM] }));
    expect(wrapped.ok).toBe(true);
  });

  it('uses GREAT_CIRCLE without routeText and drops routeText', () => {
    const result = parseBatchInput(
      JSON.stringify([
        {
          ...VALID_ITEM,
          routeMode: 'GREAT_CIRCLE',
          routeText: undefined,
        },
      ]),
    );
    expect(result.ok).toBe(true);
    if (result.ok) {
      expect(result.items[0]?.routeMode).toBe('GREAT_CIRCLE');
      expect(result.items[0]?.routeText).toBeUndefined();
    }
  });

  it('reports malformed JSON, empty input and size limits', () => {
    const malformed = parseBatchInput('{not json');
    expect(malformed.ok).toBe(false);
    if (!malformed.ok) expect(malformed.errors[0]).toContain('JSON 解析失败');

    const empty = parseBatchInput('');
    expect(empty.ok).toBe(false);

    const notArray = parseBatchInput('{"foo": 1}');
    expect(notArray.ok).toBe(false);

    const tooMany = parseBatchInput(JSON.stringify(Array.from({ length: 21 }, () => VALID_ITEM)));
    expect(tooMany.ok).toBe(false);
    if (!tooMany.ok) expect(tooMany.errors[0]).toContain('最多提交 20 项');
  });

  it('prefixes field errors with items[i]', () => {
    const result = parseBatchInput(
      JSON.stringify([
        VALID_ITEM,
        {
          ...VALID_ITEM,
          origin: 'ZSPD',
          destination: 'ZSPD',
          routeText: 'ZSPD A593 PUD ZBAA',
          payloadKg: -1,
          etopsMinutes: 30,
          alternateIcao: 'ZSPD',
        },
      ]),
    );
    expect(result.ok).toBe(false);
    if (!result.ok) {
      const messages = result.errors.join('\n');
      expect(messages).toContain('items[1].destination');
      expect(messages).toContain('items[1].payloadKg');
      expect(messages).toContain('items[1].etopsMinutes');
      expect(messages).toContain('items[1].alternateIcao');
    }
  });

  it('requires AIRWAY route text to start at origin and end at destination', () => {
    const missing = parseBatchInput(
      JSON.stringify([{ ...VALID_ITEM, routeText: '' }]),
    );
    expect(missing.ok).toBe(false);
    if (!missing.ok) expect(missing.errors[0]).toContain('items[0].routeText');

    const mismatch = parseBatchInput(
      JSON.stringify([{ ...VALID_ITEM, routeText: 'ZGGG A593 PUD ZBAA' }]),
    );
    expect(mismatch.ok).toBe(false);
    if (!mismatch.ok) expect(mismatch.errors.join('\n')).toContain('origin ZSPD');

    const wrongEnd = parseBatchInput(
      JSON.stringify([{ ...VALID_ITEM, routeText: 'ZSPD A593 PUD ZGGG' }]),
    );
    expect(wrongEnd.ok).toBe(false);
    if (!wrongEnd.ok) expect(wrongEnd.errors.join('\n')).toContain('destination ZBAA');
  });

  it('rejects etdUtc without a timezone and invalid scalar ranges', () => {
    const noZone = parseBatchInput(
      JSON.stringify([{ ...VALID_ITEM, etdUtc: '2026-12-23T08:00:00' }]),
    );
    expect(noZone.ok).toBe(false);
    if (!noZone.ok) expect(noZone.errors.join('\n')).toContain('items[0].etdUtc');

    const badInt = parseBatchInput(
      JSON.stringify([{ ...VALID_ITEM, costIndex: 1.5, cruiseAltitudeFt: 45001 }]),
    );
    expect(badInt.ok).toBe(false);
    if (!badInt.ok) {
      expect(badInt.errors.join('\n')).toContain('items[0].costIndex');
      expect(badInt.errors.join('\n')).toContain('items[0].cruiseAltitudeFt');
    }
  });
});

describe('sampleBatchItems', () => {
  it('round-trips through parseBatchInput', () => {
    const items = sampleBatchItems(new Date('2026-12-23T06:15:00Z'));
    expect(items).toHaveLength(2);
    expect(items[0]?.etdUtc).toBe('2026-12-23T08:00:00.000Z');
    expect(items[1]?.etdUtc).toBe('2026-12-23T09:00:00.000Z');

    const parsed = parseBatchInput(JSON.stringify(items));
    expect(parsed.ok).toBe(true);
    if (parsed.ok) {
      expect(parsed.items).toHaveLength(2);
      expect(parsed.items[1]?.routeMode).toBe('GREAT_CIRCLE');
    }
  });
});

describe('batch job storage', () => {
  function memoryStorage(initial: Record<string, string> = {}) {
    const data = new Map(Object.entries(initial));
    return {
      getItem: (key: string) => data.get(key) ?? null,
      setItem: (key: string, value: string) => {
        data.set(key, value);
      },
      dump: () => data,
    };
  }

  it('round-trips entries per tenant and filters malformed rows', () => {
    const storage = memoryStorage();
    const entry: BatchJobEntry = {
      jobId: 'cj_12',
      item: sampleBatchItems(new Date('2026-12-23T06:00:00Z'))[0]!,
      submittedAt: '2026-12-23T06:00:00.000Z',
    };
    writeBatchJobs('demo', [entry], storage);
    expect(readBatchJobs('demo', storage)).toEqual([entry]);
    expect(readBatchJobs('other', storage)).toEqual([]);

    storage.setItem(batchJobsStorageKey('demo'), JSON.stringify([entry, { jobId: 'bad' }]));
    expect(readBatchJobs('demo', storage)).toEqual([entry]);

    storage.setItem(batchJobsStorageKey('demo'), 'not-json');
    expect(readBatchJobs('demo', storage)).toEqual([]);
  });

  it('swallows storage failures', () => {
    const failing = {
      getItem: () => {
        throw new Error('denied');
      },
      setItem: () => {
        throw new Error('quota');
      },
    };
    expect(readBatchJobs('demo', failing)).toEqual([]);
    expect(() =>
      writeBatchJobs('demo', [], failing),
    ).not.toThrow();
  });
});
