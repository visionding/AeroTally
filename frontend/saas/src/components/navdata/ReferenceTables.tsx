import { useQuery } from '@tanstack/react-query';
import { RefreshCw } from 'lucide-react';
import { listAircraftTypes, listFuelPolicies } from '@aerotally/api-client';
import { Pill } from '@/components/StatusBadge';
import { Button } from '@/components/ui/button';
import { resolveApiError } from '@/lib/api-error';
import { formatKg, formatKt, formatMin } from '@/lib/format';

export function AircraftTypesPanel(): JSX.Element {
  const aircraftTypesQuery = useQuery({
    queryKey: ['aircraft-types'],
    queryFn: async () => {
      const response = await listAircraftTypes();
      return response.data?.items ?? [];
    },
    staleTime: 60_000,
  });

  return (
    <div className="w-full p-4">
      {aircraftTypesQuery.isLoading ? (
        <div className="space-y-2">
          {Array.from({ length: 5 }).map((_, index) => (
            <div key={index} className="h-10 animate-pulse rounded-md bg-secondary/60" />
          ))}
        </div>
      ) : aircraftTypesQuery.isError ? (
        <div className="flex flex-col items-center gap-3 py-10 text-center">
          <p className="text-sm text-destructive">
            {resolveApiError(aircraftTypesQuery.error, '加载机型模板失败')}
          </p>
          <Button variant="outline" size="sm" onClick={() => void aircraftTypesQuery.refetch()}>
            <RefreshCw className="h-3.5 w-3.5" aria-hidden />
            重试
          </Button>
        </div>
      ) : (aircraftTypesQuery.data ?? []).length === 0 ? (
        <p className="py-10 text-center text-sm text-muted-foreground">暂无机型模板</p>
      ) : (
        <div className="overflow-x-auto rounded-md border border-border">
          <table className="w-full min-w-[1000px] text-sm">
            <thead className="bg-secondary/50 text-left text-xs text-muted-foreground">
              <tr>
                <th className="whitespace-nowrap px-3 py-2.5 font-medium">ICAO</th>
                <th className="px-3 py-2.5 font-medium">机型名称</th>
                <th className="whitespace-nowrap px-3 py-2.5 font-medium">类别</th>
                <th className="whitespace-nowrap px-3 py-2.5 text-right font-medium">TAS</th>
                <th className="whitespace-nowrap px-3 py-2.5 text-right font-medium">油耗</th>
                <th className="whitespace-nowrap px-3 py-2.5 text-right font-medium">MTOW</th>
                <th className="whitespace-nowrap px-3 py-2.5 text-right font-medium">MLW</th>
                <th className="whitespace-nowrap px-3 py-2.5 text-right font-medium">MZFW</th>
                <th className="whitespace-nowrap px-3 py-2.5 text-right font-medium">DOW</th>
                <th className="whitespace-nowrap px-3 py-2.5 text-right font-medium">最大燃油</th>
                <th className="whitespace-nowrap px-3 py-2.5 text-right font-medium">所需跑道</th>
              </tr>
            </thead>
            <tbody>
              {(aircraftTypesQuery.data ?? []).map((item) => (
                <tr key={item.id} className="border-t border-border/70 hover:bg-secondary/20">
                  <td className="whitespace-nowrap px-3 py-2.5 font-mono text-xs font-semibold">
                    {item.icaoCode}
                  </td>
                  <td className="px-3 py-2.5">{item.name}</td>
                  <td className="whitespace-nowrap px-3 py-2.5">
                    <Pill>{item.category}</Pill>
                  </td>
                  <td className="whitespace-nowrap px-3 py-2.5 text-right tabular-nums">
                    {formatKt(item.tasKt)}
                  </td>
                  <td className="whitespace-nowrap px-3 py-2.5 text-right tabular-nums">
                    {item.fuelFlowKgH.toLocaleString('en-US')} kg/h
                  </td>
                  <td className="whitespace-nowrap px-3 py-2.5 text-right tabular-nums">
                    {formatKg(item.mtowKg)}
                  </td>
                  <td className="whitespace-nowrap px-3 py-2.5 text-right tabular-nums">
                    {formatKg(item.mlwKg)}
                  </td>
                  <td className="whitespace-nowrap px-3 py-2.5 text-right tabular-nums">
                    {formatKg(item.mzfwKg)}
                  </td>
                  <td className="whitespace-nowrap px-3 py-2.5 text-right tabular-nums">
                    {formatKg(item.dowKg)}
                  </td>
                  <td className="whitespace-nowrap px-3 py-2.5 text-right tabular-nums">
                    {formatKg(item.maxFuelKg)}
                  </td>
                  <td className="whitespace-nowrap px-3 py-2.5 text-right tabular-nums">
                    {item.runwayLenM.toLocaleString('en-US')} m
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </div>
  );
}

export function FuelPoliciesPanel(): JSX.Element {
  const fuelPoliciesQuery = useQuery({
    queryKey: ['fuel-policies'],
    queryFn: async () => {
      const response = await listFuelPolicies();
      return response.data?.items ?? [];
    },
    staleTime: 60_000,
  });

  return (
    <div className="w-full p-4">
      {fuelPoliciesQuery.isLoading ? (
        <div className="space-y-2">
          {Array.from({ length: 4 }).map((_, index) => (
            <div key={index} className="h-10 animate-pulse rounded-md bg-secondary/60" />
          ))}
        </div>
      ) : fuelPoliciesQuery.isError ? (
        <div className="flex flex-col items-center gap-3 py-10 text-center">
          <p className="text-sm text-destructive">
            {resolveApiError(fuelPoliciesQuery.error, '加载燃油政策失败')}
          </p>
          <Button variant="outline" size="sm" onClick={() => void fuelPoliciesQuery.refetch()}>
            <RefreshCw className="h-3.5 w-3.5" aria-hidden />
            重试
          </Button>
        </div>
      ) : (fuelPoliciesQuery.data ?? []).length === 0 ? (
        <p className="py-10 text-center text-sm text-muted-foreground">暂无燃油政策模板</p>
      ) : (
        <div className="overflow-x-auto rounded-md border border-border">
          <table className="w-full min-w-[860px] text-sm">
            <thead className="bg-secondary/50 text-left text-xs text-muted-foreground">
              <tr>
                <th className="px-4 py-2.5 font-medium">政策 ID</th>
                <th className="px-4 py-2.5 font-medium">名称</th>
                <th className="px-4 py-2.5 text-right font-medium">应急比例</th>
                <th className="px-4 py-2.5 text-right font-medium">最终储备</th>
                <th className="px-4 py-2.5 text-right font-medium">等待流量</th>
                <th className="px-4 py-2.5 text-right font-medium">滑行油</th>
                <th className="px-4 py-2.5 text-right font-medium">滑行时间</th>
                <th className="px-4 py-2.5 font-medium">带油开关</th>
              </tr>
            </thead>
            <tbody>
              {(fuelPoliciesQuery.data ?? []).map((policy) => (
                <tr key={policy.id} className="border-t border-border/70 hover:bg-secondary/20">
                  <td className="px-4 py-2.5 font-mono text-xs text-muted-foreground">
                    {policy.id}
                  </td>
                  <td className="px-4 py-2.5 font-medium">{policy.name}</td>
                  <td className="px-4 py-2.5 text-right tabular-nums">{policy.contingencyPct}%</td>
                  <td className="px-4 py-2.5 text-right tabular-nums">
                    {formatMin(policy.finalReserveMin)}
                  </td>
                  <td className="px-4 py-2.5 text-right tabular-nums">
                    {policy.holdingFlowKgH.toLocaleString('en-US')} kg/h
                  </td>
                  <td className="px-4 py-2.5 text-right tabular-nums">{formatKg(policy.taxiKg)}</td>
                  <td className="px-4 py-2.5 text-right tabular-nums">
                    {formatMin(policy.taxiMin)}
                  </td>
                  <td className="px-4 py-2.5">
                    <Pill tone={policy.tankeringEnabled ? 'success' : 'neutral'}>
                      {policy.tankeringEnabled ? '开启' : '关闭'}
                    </Pill>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </div>
  );
}
