import { useCallback, useState } from 'react';

export const AUTO_REFRESH_INTERVAL_MS = 30_000;

const STORAGE_KEY = 'aerotally.admin.monitor-auto-refresh';

type ReadableStorage = Pick<Storage, 'getItem'>;
type WritableStorage = Pick<Storage, 'setItem'>;

export function readAutoRefreshPreference(storage?: ReadableStorage): boolean {
  try {
    const target = storage ?? window.localStorage;
    const raw = target.getItem(STORAGE_KEY);
    if (raw === null) return true;
    return raw !== '0';
  } catch {
    return true;
  }
}

export function writeAutoRefreshPreference(enabled: boolean, storage?: WritableStorage): void {
  try {
    const target = storage ?? window.localStorage;
    target.setItem(STORAGE_KEY, enabled ? '1' : '0');
  } catch {
    // Ignore storage failures (private mode, quota, etc.) — in-memory toggle still works.
  }
}

export function autoRefreshInterval(enabled: boolean): number | false {
  return enabled ? AUTO_REFRESH_INTERVAL_MS : false;
}

/**
 * Shared auto-refresh toggle for admin monitoring pages. Defaults to enabled and persists the
 * preference in localStorage so Dashboard and Monitor stay consistent across reloads.
 */
export function useAutoRefreshPreference(): [boolean, (enabled: boolean) => void] {
  const [enabled, setEnabledState] = useState<boolean>(() => readAutoRefreshPreference());
  const setEnabled = useCallback((next: boolean) => {
    setEnabledState(next);
    writeAutoRefreshPreference(next);
  }, []);
  return [enabled, setEnabled];
}
