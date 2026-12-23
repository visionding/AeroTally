import { useEffect, useState } from 'react';
import { Controller, useForm } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { toast } from 'sonner';
import { Loader2, Plane, X } from 'lucide-react';
import {
  createFleetAircraft,
  updateFleetAircraft,
  type flightplanModels,
  type navdataModels,
} from '@aerotally/api-client';
import { Alert } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { Select } from '@/components/ui/select';
import { extractApiError } from '@/lib/api-error';
import {
  defaultFleetFormValues,
  fleetAircraftSchema,
  type FleetAircraftFormValues,
} from '@/pages/fleet-schema';

const FIELD_NAMES: ReadonlyArray<keyof FleetAircraftFormValues> = [
  'registration',
  'aircraftTypeId',
  'status',
];

function isFleetField(value: string): value is keyof FleetAircraftFormValues {
  return (FIELD_NAMES as ReadonlyArray<string>).includes(value);
}

export function FleetAircraftDialog({
  aircraft,
  aircraftTypes,
  typesLoading,
  typesError,
  onRetryTypes,
  onClose,
}: {
  aircraft: flightplanModels.FleetAircraft | null;
  aircraftTypes: navdataModels.AircraftType[];
  typesLoading: boolean;
  typesError: boolean;
  onRetryTypes: () => void;
  onClose: () => void;
}): JSX.Element {
  const isEdit = aircraft !== null;
  const queryClient = useQueryClient();
  const [formError, setFormError] = useState<string | null>(null);
  const {
    register,
    control,
    handleSubmit,
    setError,
    clearErrors,
    formState: { errors },
  } = useForm<FleetAircraftFormValues>({
    resolver: zodResolver(fleetAircraftSchema),
    defaultValues: defaultFleetFormValues(aircraft),
    mode: 'onBlur',
  });

  const saveMutation = useMutation({
    mutationFn: async (values: FleetAircraftFormValues) => {
      if (aircraft) {
        return updateFleetAircraft(aircraft.id, {
          registration: values.registration,
          aircraftTypeId: values.aircraftTypeId,
          status: values.status,
        });
      }
      return createFleetAircraft({
        registration: values.registration,
        aircraftTypeId: values.aircraftTypeId,
        status: values.status,
      });
    },
    onSuccess: async () => {
      await queryClient.invalidateQueries({ queryKey: ['fleet', 'aircraft'] });
      toast.success(isEdit ? '机号已更新' : '机号已添加');
      onClose();
    },
    onError: (error) => {
      const parsed = extractApiError(error, isEdit ? '更新机号失败' : '添加机号失败');
      let mapped = 0;
      for (const issue of parsed.details) {
        if (isFleetField(issue.field)) {
          setError(issue.field, { type: 'server', message: issue.message });
          mapped += 1;
        }
      }
      if (mapped === 0) setFormError(parsed.message);
      toast.error(parsed.message);
    },
  });

  const pending = saveMutation.isPending;

  useEffect(() => {
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape' && !pending) onClose();
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [onClose, pending]);

  const onSubmit = handleSubmit((values) => {
    setFormError(null);
    clearErrors();
    saveMutation.mutate(values);
  }, () => {
    toast.error('请检查并修正标红的表单字段');
  });

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center bg-ink/40 p-4"
      onMouseDown={(event) => {
        if (event.target === event.currentTarget && !pending) onClose();
      }}
    >
      <div
        role="dialog"
        aria-modal="true"
        aria-labelledby="fleet-dialog-title"
        className="w-full max-w-lg rounded-lg border border-border bg-card shadow-xl"
      >
        <div className="flex items-start justify-between gap-4 border-b border-border px-6 py-4">
          <div className="flex items-start gap-3">
            <span className="mt-0.5 flex h-9 w-9 shrink-0 items-center justify-center rounded-md bg-secondary text-secondary-foreground">
              <Plane className="h-4 w-4" aria-hidden />
            </span>
            <div>
              <h2 id="fleet-dialog-title" className="text-base font-semibold">
                {isEdit ? `编辑机号 ${aircraft?.registration ?? ''}` : '新增机号'}
              </h2>
              <p className="mt-0.5 text-xs text-muted-foreground">
                注册号在当前租户内唯一，机型须存在于平台机型库。
              </p>
            </div>
          </div>
          <button
            type="button"
            aria-label="关闭弹窗"
            disabled={pending}
            className="rounded p-1 text-muted-foreground transition-colors hover:bg-secondary hover:text-foreground disabled:opacity-50"
            onClick={onClose}
          >
            <X className="h-4 w-4" aria-hidden />
          </button>
        </div>

        <form onSubmit={onSubmit} noValidate className="space-y-4 px-6 py-5">
          {formError ? <Alert variant="destructive">{formError}</Alert> : null}

          <div className="space-y-1.5">
            <Label htmlFor="fleet-registration" className="text-xs font-medium">
              注册号<span className="ml-0.5 text-destructive">*</span>
            </Label>
            <Input
              id="fleet-registration"
              maxLength={10}
              placeholder="B-0001"
              spellCheck={false}
              autoComplete="off"
              autoFocus
              disabled={pending}
              className="font-mono uppercase"
              aria-invalid={Boolean(errors.registration) || undefined}
              aria-describedby={errors.registration ? 'fleet-registration-error' : 'fleet-registration-hint'}
              {...register('registration')}
            />
            {errors.registration ? (
              <p id="fleet-registration-error" role="alert" className="text-xs text-destructive">
                {errors.registration.message}
              </p>
            ) : (
              <p id="fleet-registration-hint" className="text-xs text-muted-foreground">
                2–10 位大写字母、数字或连字符，例如 B-0001。
              </p>
            )}
          </div>

          <div className="space-y-1.5">
            <Label htmlFor="fleet-aircraft-type" className="text-xs font-medium">
              机型<span className="ml-0.5 text-destructive">*</span>
            </Label>
            <Controller
              control={control}
              name="aircraftTypeId"
              render={({ field }) => (
                <Select
                  id="fleet-aircraft-type"
                  value={field.value}
                  onChange={field.onChange}
                  onBlur={field.onBlur}
                  disabled={pending || typesLoading || typesError}
                  aria-invalid={Boolean(errors.aircraftTypeId) || undefined}
                  aria-describedby={
                    errors.aircraftTypeId
                      ? 'fleet-aircraft-type-error'
                      : typesError
                        ? 'fleet-aircraft-type-error'
                        : 'fleet-aircraft-type-hint'
                  }
                >
                  {typesLoading ? <option value="">加载机型中…</option> : null}
                  <option value="">请选择机型</option>
                  {aircraftTypes.map((item) => (
                    <option key={item.id} value={item.id}>
                      {item.icaoCode} · {item.name}
                    </option>
                  ))}
                  {isEdit &&
                  aircraft &&
                  !aircraftTypes.some((item) => item.id === aircraft.aircraftTypeId) ? (
                    <option value={aircraft.aircraftTypeId}>{aircraft.aircraftTypeId}</option>
                  ) : null}
                </Select>
              )}
            />
            {errors.aircraftTypeId ? (
              <p id="fleet-aircraft-type-error" role="alert" className="text-xs text-destructive">
                {errors.aircraftTypeId.message}
              </p>
            ) : typesError ? (
              <p id="fleet-aircraft-type-error" role="alert" className="text-xs text-destructive">
                机型列表加载失败。
                <button type="button" className="ml-1 underline" onClick={onRetryTypes}>
                  重试
                </button>
              </p>
            ) : (
              <p id="fleet-aircraft-type-hint" className="text-xs text-muted-foreground">
                机型列表来自平台导航数据模板。
              </p>
            )}
          </div>

          <div className="space-y-1.5">
            <Label htmlFor="fleet-status" className="text-xs font-medium">
              状态<span className="ml-0.5 text-destructive">*</span>
            </Label>
            <Select
              id="fleet-status"
              disabled={pending}
              aria-invalid={Boolean(errors.status) || undefined}
              aria-describedby={errors.status ? 'fleet-status-error' : 'fleet-status-hint'}
              {...register('status')}
            >
              <option value="ACTIVE">启用（ACTIVE）</option>
              <option value="INACTIVE">停用（INACTIVE）</option>
            </Select>
            {errors.status ? (
              <p id="fleet-status-error" role="alert" className="text-xs text-destructive">
                {errors.status.message}
              </p>
            ) : (
              <p id="fleet-status-hint" className="text-xs text-muted-foreground">
                停用后的机号不可用于新建计划，历史计划仍保留原注册号。
              </p>
            )}
          </div>

          <div className="flex justify-end gap-2 border-t border-border pt-4">
            <Button variant="outline" onClick={onClose} disabled={pending}>
              取消
            </Button>
            <Button type="submit" disabled={pending || typesLoading || typesError}>
              {pending ? <Loader2 className="h-4 w-4 animate-spin" aria-hidden /> : null}
              {isEdit ? '保存修改' : '添加机号'}
            </Button>
          </div>
        </form>
      </div>
    </div>
  );
}
