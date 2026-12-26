import { create } from 'zustand';

export type TimeZoneMode = 'UTC' | 'LOCAL';

const STORAGE_KEY = 'aerotally.timezone-mode';

function readInitialMode(): TimeZoneMode {
  if (typeof window === 'undefined') return 'UTC';
  try {
    return window.localStorage.getItem(STORAGE_KEY) === 'LOCAL' ? 'LOCAL' : 'UTC';
  } catch {
    return 'UTC';
  }
}

export interface TimeZoneState {
  mode: TimeZoneMode;
  setMode: (mode: TimeZoneMode) => void;
  toggle: () => void;
}

export const useTimeZoneStore = create<TimeZoneState>()((set, get) => ({
  mode: readInitialMode(),
  setMode: (mode) => {
    try {
      window.localStorage.setItem(STORAGE_KEY, mode);
    } catch {
      // 忽略隐私模式等存储失败，仅保留本次会话偏好
    }
    set({ mode });
  },
  toggle: () => {
    get().setMode(get().mode === 'UTC' ? 'LOCAL' : 'UTC');
  },
}));

export function useTimeZoneMode(): TimeZoneMode {
  return useTimeZoneStore((state) => state.mode);
}

export function timeZoneLabel(mode: TimeZoneMode): string {
  return mode === 'LOCAL' ? '本地' : 'UTC';
}

export function useTimeZoneLabel(): string {
  return timeZoneLabel(useTimeZoneMode());
}
