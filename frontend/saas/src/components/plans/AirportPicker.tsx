import { useEffect, useId, useMemo, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { PlaneTakeoff, Search } from 'lucide-react';
import { listAirports, navdataModels } from '@aerotally/api-client';
import { Input } from '@/components/ui/input';
import { cn } from '@/lib/utils';

export function AirportPicker({
  id,
  value,
  onChange,
  onBlur,
  exclude = [],
  placeholder = 'ICAO，如 ZSPD',
  disabled = false,
  invalid = false,
  ariaDescribedBy,
}: {
  id?: string;
  value: string;
  onChange: (icao: string) => void;
  onBlur?: () => void;
  exclude?: string[];
  placeholder?: string;
  disabled?: boolean;
  invalid?: boolean;
  ariaDescribedBy?: string;
}): JSX.Element {
  const generatedId = useId();
  const inputId = id ?? generatedId;
  const listboxId = `${inputId}-listbox`;
  const [open, setOpen] = useState(false);
  const [debounced, setDebounced] = useState('');

  useEffect(() => {
    const timer = window.setTimeout(() => setDebounced(value.trim().toUpperCase()), 180);
    return () => window.clearTimeout(timer);
  }, [value]);

  const query = useQuery({
    queryKey: ['airports', 'picker', debounced],
    queryFn: async () => {
      const response = await listAirports({
        ...(debounced ? { q: debounced } : {}),
        page: 1,
        size: 8,
      });
      return response.data?.items ?? [];
    },
    enabled: open,
    staleTime: 60_000,
  });

  const excludedUpper = useMemo(
    () => new Set(exclude.map((item) => item.toUpperCase())),
    [exclude],
  );
  const items: navdataModels.AirportSummary[] = (query.data ?? []).filter(
    (airport) => !excludedUpper.has(airport.icao.toUpperCase()),
  );
  const normalized = value.trim().toUpperCase();
  const selected = normalized.length === 4 ? items.find((item) => item.icao === normalized) : undefined;

  return (
    <div className="relative w-full">
      <div className="relative">
        <Search
          className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-muted-foreground"
          aria-hidden
        />
        <Input
          id={inputId}
          value={value}
          disabled={disabled}
          autoComplete="off"
          spellCheck={false}
          maxLength={4}
          placeholder={placeholder}
          role="combobox"
          aria-expanded={open}
          aria-controls={listboxId}
          aria-autocomplete="list"
          aria-invalid={invalid || undefined}
          aria-describedby={ariaDescribedBy}
          className={cn(
            'pl-9 font-mono uppercase tracking-wide',
            invalid && 'border-destructive focus-visible:ring-destructive',
          )}
          onChange={(event) => {
            const next = event.target.value.replace(/[^a-zA-Z]/g, '').toUpperCase().slice(0, 4);
            onChange(next);
            setOpen(true);
          }}
          onFocus={() => setOpen(true)}
          onBlur={() => {
            window.setTimeout(() => setOpen(false), 120);
            onBlur?.();
          }}
        />
      </div>

      {selected ? (
        <p className="mt-1 flex items-center gap-1.5 text-xs text-muted-foreground">
          <PlaneTakeoff className="h-3.5 w-3.5 shrink-0" aria-hidden />
          <span className="truncate">
            {selected.name} · {selected.city}
            {selected.iata ? ` (${selected.iata})` : ''}
          </span>
        </p>
      ) : null}

      {open ? (
        <div
          id={listboxId}
          role="listbox"
          className="absolute left-0 top-full z-40 mt-1 max-h-72 w-full overflow-y-auto rounded-md border border-border bg-card p-1 shadow-lg"
        >
          {query.isLoading ? (
            <p className="px-3 py-2 text-xs text-muted-foreground">搜索机场中…</p>
          ) : query.isError ? (
            <p className="px-3 py-2 text-xs text-destructive">机场搜索失败，请重试</p>
          ) : items.length === 0 ? (
            <p className="px-3 py-2 text-xs text-muted-foreground">未找到匹配机场</p>
          ) : (
            items.map((airport) => (
              <button
                key={airport.icao}
                type="button"
                role="option"
                aria-selected={airport.icao === normalized}
                className={cn(
                  'flex w-full items-center gap-2 rounded px-2.5 py-2 text-left text-sm transition-colors hover:bg-secondary focus:bg-secondary focus:outline-none',
                  airport.icao === normalized && 'bg-secondary/70',
                )}
                onMouseDown={(event) => event.preventDefault()}
                onClick={() => {
                  onChange(airport.icao);
                  setOpen(false);
                }}
              >
                <span className="w-12 shrink-0 font-mono text-xs font-semibold">{airport.icao}</span>
                <span className="min-w-0 flex-1">
                  <span className="block truncate text-xs font-medium">{airport.name}</span>
                  <span className="block truncate text-[11px] text-muted-foreground">
                    {airport.city} · {airport.country}
                    {airport.iata ? ` · ${airport.iata}` : ''}
                  </span>
                </span>
                <span className="shrink-0 text-[11px] text-muted-foreground">
                  {Math.round(airport.elevationFt)} ft
                </span>
              </button>
            ))
          )}
        </div>
      ) : null}
    </div>
  );
}
