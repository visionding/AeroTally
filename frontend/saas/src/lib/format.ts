import { useCallback } from 'react';
import { useTimeZoneMode, useTimeZoneStore, type TimeZoneMode } from '@/store/timezone';

export function formatTimestamp(value: string | null | undefined, mode: TimeZoneMode): string {
  if (!value) return '—';
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return '—';
  const pad = (n: number) => String(n).padStart(2, '0');
  if (mode === 'LOCAL') {
    const offsetMinutes = -date.getTimezoneOffset();
    const sign = offsetMinutes >= 0 ? '+' : '-';
    const absOffset = Math.abs(offsetMinutes);
    const offset = `UTC${sign}${pad(Math.floor(absOffset / 60))}:${pad(absOffset % 60)}`;
    return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(
      date.getHours(),
    )}:${pad(date.getMinutes())} ${offset}`;
  }
  return `${date.getUTCFullYear()}-${pad(date.getUTCMonth() + 1)}-${pad(date.getUTCDate())} ${pad(
    date.getUTCHours(),
  )}:${pad(date.getUTCMinutes())} UTC`;
}

/** Non-reactive formatter using the current stored preference. */
export function formatUtc(value?: string | null): string {
  return formatTimestamp(value, useTimeZoneStore.getState().mode);
}

/** Reactive formatter: components re-render when the UTC/local preference toggles. */
export function useFormatUtc(): (value?: string | null) => string {
  const mode = useTimeZoneMode();
  return useCallback((value?: string | null) => formatTimestamp(value, mode), [mode]);
}

export function formatDateUtc(value?: string | null): string {
  if (!value) return '—';
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return '—';
  return date.toISOString().slice(0, 10);
}

export function formatNm(value?: number | null): string {
  if (value == null || Number.isNaN(value)) return '—';
  return `${value.toFixed(1)} NM`;
}

export function formatKg(value?: number | null): string {
  if (value == null || Number.isNaN(value)) return '—';
  return `${Math.round(value).toLocaleString('en-US')} kg`;
}

export function formatFt(value?: number | null): string {
  if (value == null || Number.isNaN(value)) return '—';
  return `${Math.round(value).toLocaleString('en-US')} ft`;
}

export function formatMin(value?: number | null): string {
  if (value == null || Number.isNaN(value)) return '—';
  return `${Math.round(value)} min`;
}

export function formatKt(value?: number | null): string {
  if (value == null || Number.isNaN(value)) return '—';
  return `${Math.round(value)} kt`;
}

export function formatNumber(value?: number | null, digits = 1): string {
  if (value == null || Number.isNaN(value)) return '—';
  return value.toFixed(digits);
}

export function toUtcInput(date: Date): string {
  return date.toISOString().slice(0, 16);
}

export function fromUtcInput(value: string): string {
  const parsed = new Date(`${value}:00.000Z`);
  if (Number.isNaN(parsed.getTime())) return value;
  return parsed.toISOString();
}

export function nextWholeHourUtc(): string {
  const date = new Date();
  date.setUTCMinutes(0, 0, 0);
  date.setUTCHours(date.getUTCHours() + 1);
  return toUtcInput(date);
}

export function planStatusLabel(status: string): string {
  switch (status) {
    case 'DRAFT':
      return '草稿';
    case 'CALCULATED':
      return '已计算';
    case 'ARCHIVED':
      return '已归档';
    default:
      return status;
  }
}

export function planStatusClass(status: string): string {
  switch (status) {
    case 'CALCULATED':
      return 'border-success/30 bg-success/10 text-success';
    case 'ARCHIVED':
      return 'border-border bg-secondary text-muted-foreground';
    case 'DRAFT':
    default:
      return 'border-border bg-secondary/70 text-secondary-foreground';
  }
}
