import { describe, expect, it } from 'vitest';
import {
  AUTO_REFRESH_INTERVAL_MS,
  autoRefreshInterval,
  readAutoRefreshPreference,
  writeAutoRefreshPreference,
} from './auto-refresh';

function memoryStorage(initial: Record<string, string> = {}) {
  const values = new Map(Object.entries(initial));
  return {
    getItem: (key: string) => values.get(key) ?? null,
    setItem: (key: string, value: string) => {
      values.set(key, value);
    },
    values,
  };
}

describe('auto refresh preference', () => {
  it('defaults to enabled when nothing is stored or storage throws', () => {
    expect(readAutoRefreshPreference(memoryStorage())).toBe(true);
    expect(
      readAutoRefreshPreference({
        getItem: () => {
          throw new Error('blocked');
        },
      }),
    ).toBe(true);
  });

  it('round-trips disabled and enabled preferences', () => {
    const storage = memoryStorage();
    writeAutoRefreshPreference(false, storage);
    expect(readAutoRefreshPreference(storage)).toBe(false);
    writeAutoRefreshPreference(true, storage);
    expect(readAutoRefreshPreference(storage)).toBe(true);
    expect(storage.values.get('aerotally.admin.monitor-auto-refresh')).toBe('1');
  });

  it('ignores storage write failures and maps interval', () => {
    expect(() =>
      writeAutoRefreshPreference(
        false,
        {
          setItem: () => {
            throw new Error('quota');
          },
        },
      ),
    ).not.toThrow();
    expect(autoRefreshInterval(true)).toBe(AUTO_REFRESH_INTERVAL_MS);
    expect(autoRefreshInterval(false)).toBe(false);
  });
});
