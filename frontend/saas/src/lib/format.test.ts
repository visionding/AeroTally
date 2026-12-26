import { beforeEach, describe, expect, it } from 'vitest';
import { formatTimestamp, formatUtc } from './format';
import { useTimeZoneStore } from '@/store/timezone';

const SAMPLE = '2026-12-26T12:34:00Z';

describe('formatTimestamp', () => {
  it('formats UTC timestamps', () => {
    expect(formatTimestamp(SAMPLE, 'UTC')).toBe('2026-12-26 12:34 UTC');
  });

  it('returns an em dash for empty or invalid values', () => {
    expect(formatTimestamp(null, 'UTC')).toBe('—');
    expect(formatTimestamp('not-a-date', 'LOCAL')).toBe('—');
  });

  it('formats local timestamps with a numeric UTC offset', () => {
    const date = new Date(SAMPLE);
    const pad = (value: number) => String(value).padStart(2, '0');
    const offsetMinutes = -date.getTimezoneOffset();
    const sign = offsetMinutes >= 0 ? '+' : '-';
    const absOffset = Math.abs(offsetMinutes);
    const expected =
      `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} ` +
      `${pad(date.getHours())}:${pad(date.getMinutes())} ` +
      `UTC${sign}${pad(Math.floor(absOffset / 60))}:${pad(absOffset % 60)}`;
    expect(formatTimestamp(SAMPLE, 'LOCAL')).toBe(expected);
  });
});

describe('timezone preference', () => {
  beforeEach(() => {
    window.localStorage.clear();
    useTimeZoneStore.getState().setMode('UTC');
  });

  it('toggles between UTC and local and persists the choice', () => {
    useTimeZoneStore.getState().toggle();
    expect(useTimeZoneStore.getState().mode).toBe('LOCAL');
    expect(window.localStorage.getItem('aerotally.timezone-mode')).toBe('LOCAL');
    expect(formatUtc(SAMPLE)).toMatch(/ UTC[+-]\d{2}:\d{2}$/);

    useTimeZoneStore.getState().toggle();
    expect(useTimeZoneStore.getState().mode).toBe('UTC');
    expect(window.localStorage.getItem('aerotally.timezone-mode')).toBe('UTC');
    expect(formatUtc(SAMPLE)).toBe('2026-12-26 12:34 UTC');
  });
});
