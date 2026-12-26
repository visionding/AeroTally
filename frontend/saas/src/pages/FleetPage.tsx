import { useMemo, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { toast } from 'sonner';
import {
  Fuel,
  Loader2,
  Pencil,
  Plane,
  Plus,
  Power,
  PowerOff,
  RefreshCw,
  ShieldAlert,
} from 'lucide-react';
import {
  deleteFleetAircraft,
  listAircraftTypes,
  listFleetAircraft,
  updateFleetAircraft,
  type flightplanModels,
  type navdataModels,
} from '@aerotally/api-client';
import { ConfirmDialog } from '@/components/ConfirmDialog';
import { FleetAircraftDialog } from '@/components/fleet/FleetAircraftDialog';
import { Pill } from '@/components/StatusBadge';
import { AircraftTypesPanel, FuelPoliciesPanel } from '@/components/navdata/ReferenceTables';
import { Alert } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { Card } from '@/components/ui/card';
import { extractApiError, resolveApiError } from '@/lib/api-error';
import { useFormatUtc } from '@/lib/format';
import { useTimeZoneLabel } from '@/store/timezone';
import { usePermission } from '@/lib/permissions';
import { cn } from '@/lib/utils';

type FleetTab = 'fleet' | 'aircraft' | 'fuel';

type DialogState =
  | { mode: 'create' }
  | { mode: 'edit'; aircraft: flightplanModels.FleetAircraft };

export function FleetPage(): JSX.Element {
  const formatUtc = useFormatUtc();
  const tzLabel = useTimeZoneLabel();
  const [tab, setTab] = useState<FleetTab>('fleet');
  const [dialog, setDialog] = useState<DialogState | null>(null);
  const [deactivateTarget, setDeactivateTarget] = useState<flightplanModels.FleetAircraft | null>(
    null,
  );
  const [reactivatingId, setReactivatingId] = useState<string | null>(null);
  const queryClient = useQueryClient();
  const canWrite = usePermission('fleet:write');

  const fleetQuery = useQuery({
    queryKey: ['fleet', 'aircraft'],
    queryFn: async () => {
      const response = await listFleetAircraft();
      return response.data?.items ?? [];
    },
    enabled: tab === 'fleet',
  });

  const aircraftTypesQuery = useQuery({
    queryKey: ['aircraft-types'],
    queryFn: async () => {
      const response = await listAircraftTypes();
      return response.data?.items ?? [];
    },
    staleTime: 60_000,
  });

  const aircraftTypes = useMemo(
    () => aircraftTypesQuery.data ?? [],
    [aircraftTypesQuery.data],
  );
  const aircraftTypeNames = useMemo(
    () => new Map<string, navdataModels.AircraftType>(aircraftTypes.map((item) => [item.id, item])),
    [aircraftTypes],
  );

  const deactivateMutation = useMutation({
    mutationFn: (id: string) => deleteFleetAircraft(id),
    onSuccess: async () => {
      await queryClient.invalidateQueries({ queryKey: ['fleet', 'aircraft'] });
      toast.success('机号已停用');
      setDeactivateTarget(null);
    },
    onError: (error) => {
      toast.error(extractApiError(error, '停用机号失败').message);
      setDeactivateTarget(null);
    },
  });

  const reactivateMutation = useMutation({
    mutationFn: (id: string) => updateFleetAircraft(id, { status: 'ACTIVE' }),
    onMutate: (id) => setReactivatingId(id),
    onSuccess: async () => {
      await queryClient.invalidateQueries({ queryKey: ['fleet', 'aircraft'] });
      toast.success('机号已重新启用');
    },
    onError: (error) => {
      toast.error(extractApiError(error, '启用机号失败').message);
    },
    onSettled: () => setReactivatingId(null),
  });

  const aircraft = fleetQuery.data ?? [];
  const activeCount = aircraft.filter((item) => item.status === 'ACTIVE').length;
  const inactiveCount = aircraft.length - activeCount;

  const refreshFleet = () => {
    void fleetQuery.refetch();
  };

  const tabs: Array<{ id: FleetTab; label: string; icon: typeof Plane }> = [
    { id: 'fleet', label: '机队', icon: Plane },
    { id: 'aircraft', label: '机型性能', icon: Plane },
    { id: 'fuel', label: '燃油政策', icon: Fuel },
  ];

  return (
    <div className="w-full space-y-4">
      <Alert variant="warning" className="flex items-start gap-2">
        <ShieldAlert className="mt-0.5 h-4 w-4 shrink-0 text-warning" aria-hidden />
        <span>
          机队与性能数据为虚构演示样例（DEMO_DATA_NOT_FOR_DISPATCH），不作为实际飞行或签派依据。
        </span>
      </Alert>

      <Card className="w-full overflow-hidden">
        <div className="flex items-center gap-1 overflow-x-auto border-b border-border px-2 pt-1 sm:px-4">
          {tabs.map(({ id, label, icon: Icon }) => (
            <button
              key={id}
              type="button"
              role="tab"
              aria-selected={tab === id}
              onClick={() => setTab(id)}
              className={cn(
                'inline-flex shrink-0 items-center gap-2 border-b-2 px-3 py-3 text-sm font-medium transition-colors',
                tab === id
                  ? 'border-primary text-foreground'
                  : 'border-transparent text-muted-foreground hover:text-foreground',
              )}
            >
              <Icon className="h-4 w-4" aria-hidden />
              {label}
            </button>
          ))}
        </div>

        {tab === 'fleet' ? (
          <div className="w-full space-y-3 p-4">
            <div className="flex flex-wrap items-center justify-between gap-3">
              <div className="flex flex-wrap items-center gap-2 text-xs text-muted-foreground">
                <span>共 {aircraft.length} 架</span>
                <Pill tone="success">启用 {activeCount}</Pill>
                <Pill>停用 {inactiveCount}</Pill>
                {fleetQuery.isFetching ? (
                  <Loader2 className="h-3.5 w-3.5 animate-spin" aria-hidden />
                ) : null}
              </div>
              {canWrite ? (
                <Button size="sm" className="h-9 px-3.5" onClick={() => setDialog({ mode: 'create' })}>
                  <Plus className="h-4 w-4" aria-hidden />
                  新增机号
                </Button>
              ) : null}
            </div>

            {fleetQuery.isLoading ? (
              <div className="space-y-2">
                {Array.from({ length: 5 }).map((_, index) => (
                  <div key={index} className="h-12 animate-pulse rounded-md bg-secondary/60" />
                ))}
              </div>
            ) : fleetQuery.isError ? (
              <div className="flex flex-col items-center gap-3 py-12 text-center">
                <p className="text-sm text-destructive">
                  {resolveApiError(fleetQuery.error, '加载机队失败')}
                </p>
                <Button variant="outline" size="sm" onClick={refreshFleet}>
                  <RefreshCw className="h-3.5 w-3.5" aria-hidden />
                  重试
                </Button>
              </div>
            ) : aircraft.length === 0 ? (
              <div className="flex flex-col items-center gap-3 py-14 text-center">
                <span className="flex h-12 w-12 items-center justify-center rounded-full bg-secondary text-muted-foreground">
                  <Plane className="h-6 w-6" aria-hidden />
                </span>
                <div>
                  <p className="text-sm font-medium">还没有机号</p>
                  <p className="mt-1 text-xs text-muted-foreground">
                    添加当前租户的机号后，即可在飞行计划向导中选择。
                  </p>
                </div>
                {canWrite ? (
                  <Button size="sm" onClick={() => setDialog({ mode: 'create' })}>
                    <Plus className="h-4 w-4" aria-hidden />
                    新增机号
                  </Button>
                ) : null}
              </div>
            ) : (
              <div className="w-full overflow-x-auto rounded-md border border-border">
                <table className="w-full min-w-[760px] text-sm">
                  <thead className="bg-secondary/50 text-left text-xs text-muted-foreground">
                    <tr>
                      <th className="whitespace-nowrap px-4 py-2.5 font-medium">注册号</th>
                      <th className="whitespace-nowrap px-4 py-2.5 font-medium">机型</th>
                      <th className="whitespace-nowrap px-4 py-2.5 font-medium">状态</th>
                      <th className="whitespace-nowrap px-4 py-2.5 font-medium">更新时间（{tzLabel}）</th>
                      <th className="whitespace-nowrap px-4 py-2.5 text-right font-medium">操作</th>
                    </tr>
                  </thead>
                  <tbody>
                    {aircraft.map((item) => {
                      const type = aircraftTypeNames.get(item.aircraftTypeId);
                      const isActive = item.status === 'ACTIVE';
                      return (
                        <tr
                          key={item.id}
                          className="border-t border-border/70 transition-colors hover:bg-secondary/20"
                        >
                          <td className="whitespace-nowrap px-4 py-3">
                            <span
                              className={cn(
                                'font-mono text-sm font-semibold',
                                !isActive && 'text-muted-foreground line-through decoration-border',
                              )}
                            >
                              {item.registration}
                            </span>
                          </td>
                          <td className="whitespace-nowrap px-4 py-3">
                            <span className="font-mono text-xs font-medium">{item.aircraftTypeId}</span>
                            {type ? (
                              <span className="ml-2 text-xs text-muted-foreground">{type.name}</span>
                            ) : null}
                          </td>
                          <td className="whitespace-nowrap px-4 py-3">
                            <Pill tone={isActive ? 'success' : 'neutral'}>
                              {isActive ? '启用' : '已停用'}
                            </Pill>
                          </td>
                          <td className="whitespace-nowrap px-4 py-3 text-xs tabular-nums text-muted-foreground">
                            {formatUtc(item.updatedAt)}
                          </td>
                          <td className="whitespace-nowrap px-4 py-3">
                            {canWrite ? (
                              <div className="flex items-center justify-end gap-1">
                                <Button
                                  variant="outline"
                                  size="sm"
                                  onClick={() => setDialog({ mode: 'edit', aircraft: item })}
                                >
                                  <Pencil className="h-3.5 w-3.5" aria-hidden />
                                  编辑
                                </Button>
                                {isActive ? (
                                  <Button
                                    variant="outline"
                                    size="sm"
                                    className="text-destructive hover:text-destructive"
                                    onClick={() => setDeactivateTarget(item)}
                                  >
                                    <PowerOff className="h-3.5 w-3.5" aria-hidden />
                                    停用
                                  </Button>
                                ) : (
                                  <Button
                                    variant="outline"
                                    size="sm"
                                    disabled={reactivatingId === item.id}
                                    onClick={() => reactivateMutation.mutate(item.id)}
                                  >
                                    {reactivatingId === item.id ? (
                                      <Loader2 className="h-3.5 w-3.5 animate-spin" aria-hidden />
                                    ) : (
                                      <Power className="h-3.5 w-3.5" aria-hidden />
                                    )}
                                    启用
                                  </Button>
                                )}
                              </div>
                            ) : (
                              <span className="block text-right text-xs text-muted-foreground">—</span>
                            )}
                          </td>
                        </tr>
                      );
                    })}
                  </tbody>
                </table>
              </div>
            )}
          </div>
        ) : null}

        {tab === 'aircraft' ? <AircraftTypesPanel /> : null}

        {tab === 'fuel' ? <FuelPoliciesPanel /> : null}
      </Card>

      {dialog ? (
        <FleetAircraftDialog
          aircraft={dialog.mode === 'edit' ? dialog.aircraft : null}
          aircraftTypes={aircraftTypes}
          typesLoading={aircraftTypesQuery.isLoading}
          typesError={aircraftTypesQuery.isError}
          onRetryTypes={() => void aircraftTypesQuery.refetch()}
          onClose={() => setDialog(null)}
        />
      ) : null}

      <ConfirmDialog
        open={deactivateTarget !== null}
        title="停用机号"
        description={
          deactivateTarget
            ? `停用 ${deactivateTarget.registration} 后，该机号不可用于新建计划；历史计划仍保留原注册号。可稍后重新启用。`
            : ''
        }
        confirmLabel="确认停用"
        tone="destructive"
        busy={deactivateMutation.isPending}
        onCancel={() => setDeactivateTarget(null)}
        onConfirm={() => {
          if (deactivateTarget) deactivateMutation.mutate(deactivateTarget.id);
        }}
      />
    </div>
  );
}
