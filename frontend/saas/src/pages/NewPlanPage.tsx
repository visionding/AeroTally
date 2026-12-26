import { useEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import { Link, useNavigate, useParams, useSearchParams } from 'react-router-dom';
import { Controller, useForm, type FieldErrors } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { toast } from 'sonner';
import {
  AlertTriangle,
  ArrowLeft,
  Calculator,
  Check,
  ChevronLeft,
  ChevronRight,
  CloudSun,
  Fuel,
  Gauge,
  Loader2,
  Plane,
  Plus,
  RefreshCw,
  Route as RouteIcon,
  Save,
  ShieldAlert,
  Weight,
} from 'lucide-react';
import {
  calculateFlightPlanPreview,
  createFlightPlan,
  getFlightPlan,
  listAircraftTypes,
  listFleetAircraft,
  listFuelPolicies,
  recalculateFlightPlan,
  updateFlightPlan,
  type flightplanModels,
  type navdataModels,
} from '@aerotally/api-client';
import { AirportPicker } from '@/components/plans/AirportPicker';
import {
  AlternatesWeatherPanel,
  EtopsPanel,
  FuelWeightPanel,
  LegsTable,
  SummaryCards,
  TrajectoryPanel,
  WarningsPanel,
} from '@/components/plans/ResultPanels';
import { Alert } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { Select } from '@/components/ui/select';
import { Textarea } from '@/components/ui/textarea';
import { extractApiError } from '@/lib/api-error';
import { formatFt, formatKg, formatKt, formatMin, useFormatUtc, nextWholeHourUtc } from '@/lib/format';
import { idempotencyHeaders, newIdempotencyKey } from '@/lib/idempotency';
import { usePermission } from '@/lib/permissions';
import { cn } from '@/lib/utils';
import {
  WIZARD_STEPS,
  defaultPlanFormValues,
  fromFlightPlanInput,
  isPlanField,
  normalizeServerField,
  planSchema,
  stepFields,
  stepForField,
  toFlightPlanInput,
  type PlanFieldName,
  type PlanFormValues,
} from './plan-schema';

type PendingAction = 'preview' | 'draft' | 'calc' | null;

function FieldShell({
  id,
  label,
  required,
  optional,
  error,
  hint,
  children,
  className,
}: {
  id: string;
  label: string;
  required?: boolean;
  optional?: boolean;
  error?: string;
  hint?: ReactNode;
  children: ReactNode;
  className?: string;
}): JSX.Element {
  return (
    <div className={cn('space-y-1.5', className)}>
      <div className="flex items-center justify-between gap-2">
        <Label htmlFor={id} className="text-xs font-medium">
          {label}
          {required ? <span className="ml-0.5 text-destructive">*</span> : null}
          {optional ? <span className="ml-1 font-normal text-muted-foreground">（可选）</span> : null}
        </Label>
      </div>
      {children}
      {error ? (
        <p id={`${id}-error`} role="alert" className="text-xs text-destructive">
          {error}
        </p>
      ) : hint ? (
        <p id={`${id}-hint`} className="text-xs text-muted-foreground">
          {hint}
        </p>
      ) : null}
    </div>
  );
}

function SummaryGroup({
  title,
  icon: Icon,
  rows,
  onEdit,
}: {
  title: string;
  icon: typeof Plane;
  rows: Array<{ label: string; value: string }>;
  onEdit: () => void;
}): JSX.Element {
  return (
    <div className="rounded-lg border border-border bg-card p-4">
      <div className="mb-3 flex items-center justify-between gap-2">
        <h3 className="flex items-center gap-2 text-sm font-semibold">
          <Icon className="h-4 w-4 text-muted-foreground" aria-hidden />
          {title}
        </h3>
        <button
          type="button"
          className="text-xs font-medium text-muted-foreground underline-offset-2 hover:text-foreground hover:underline"
          onClick={onEdit}
        >
          修改
        </button>
      </div>
      <dl className="space-y-2 text-xs">
        {rows.map((row) => (
          <div key={row.label} className="flex items-start justify-between gap-4">
            <dt className="shrink-0 text-muted-foreground">{row.label}</dt>
            <dd className="min-w-0 break-words text-right font-medium">{row.value}</dd>
          </div>
        ))}
      </dl>
    </div>
  );
}

function describeErrorCode(
  code: string | undefined,
  fallback: string,
  retryAfterSeconds?: number,
): string {
  switch (code) {
    case 'QUOTA_EXCEEDED':
      return '本月计算配额已用尽，请联系租户管理员升级套餐或稍后重试。';
    case 'QUOTA_UNAVAILABLE':
      return '配额服务暂不可用，请稍后重试。';
    case 'CALC_BUSY':
      return retryAfterSeconds
        ? `计算服务繁忙，请约 ${retryAfterSeconds} 秒后重试。`
        : '计算服务繁忙，请稍后重试。';
    case 'NAVDATA_UNAVAILABLE':
      return '导航数据服务暂不可用，请稍后重试。';
    case 'CONFLICT':
      return fallback || '请求冲突，请刷新后重试。';
    default:
      return fallback;
  }
}

function displayValue(value: unknown): string {
  if (value == null) return '—';
  if (typeof value === 'number') {
    return Number.isNaN(value) ? '—' : value.toLocaleString('en-US');
  }
  const text = String(value).trim();
  return text || '—';
}

export function NewPlanPage(): JSX.Element {
  const formatUtc = useFormatUtc();
  const { id: editId } = useParams<{ id: string }>();
  const [searchParams] = useSearchParams();
  const navigate = useNavigate();
  const copyFromId = searchParams.get('copyFrom');
  const isEdit = Boolean(editId);
  const sourceId = editId ?? copyFromId ?? null;

  const [step, setStep] = useState(1);
  const [pendingAction, setPendingAction] = useState<PendingAction>(null);
  const [preview, setPreview] = useState<{ result: flightplanModels.CalculationResultView; key: string } | null>(
    null,
  );
  const [previewError, setPreviewError] = useState<string | null>(null);
  const [formError, setFormError] = useState<string | null>(null);
  const [initializedSource, setInitializedSource] = useState<string | null>(null);

  const canReadFleet = usePermission('fleet:read');
  const busyRef = useRef(false);
  const previewKeyRef = useRef<string | null>(null);
  const draftKeyRef = useRef<string | null>(null);
  const calcKeyRef = useRef<string | null>(null);

  const queryClient = useQueryClient();
  const {
    register,
    control,
    handleSubmit,
    reset,
    watch,
    setValue,
    setError,
    clearErrors,
    trigger,
    formState: { errors },
  } = useForm<PlanFormValues>({
    resolver: zodResolver(planSchema),
    defaultValues: defaultPlanFormValues(),
    mode: 'onBlur',
  });

  const values = watch();
  const input = useMemo(() => toFlightPlanInput(values), [values]);
  const inputKey = JSON.stringify(input);

  const sourceQuery = useQuery({
    queryKey: ['flight-plan', sourceId, 'wizard-source'],
    queryFn: async () => {
      const response = await getFlightPlan(sourceId as string);
      if (!response.data) throw new Error('计划数据为空');
      return response.data;
    },
    enabled: Boolean(sourceId),
    staleTime: 0,
  });

  const aircraftTypesQuery = useQuery({
    queryKey: ['aircraft-types'],
    queryFn: async () => {
      const response = await listAircraftTypes();
      return response.data?.items ?? [];
    },
    staleTime: 60_000,
  });

  const fuelPoliciesQuery = useQuery({
    queryKey: ['fuel-policies'],
    queryFn: async () => {
      const response = await listFuelPolicies();
      return response.data?.items ?? [];
    },
    staleTime: 60_000,
  });

  const fleetQuery = useQuery({
    queryKey: ['fleet', 'aircraft', { aircraftTypeId: values.aircraftType, status: 'ACTIVE' }],
    queryFn: async () => {
      const response = await listFleetAircraft({
        aircraftTypeId: values.aircraftType,
        status: 'ACTIVE',
      });
      return response.data?.items ?? [];
    },
    enabled: canReadFleet && Boolean(values.aircraftType),
    staleTime: 30_000,
  });

  const aircraftTypes = useMemo(() => aircraftTypesQuery.data ?? [], [aircraftTypesQuery.data]);
  const fuelPolicies = useMemo(() => fuelPoliciesQuery.data ?? [], [fuelPoliciesQuery.data]);
  const fleetAircraft = useMemo(() => fleetQuery.data ?? [], [fleetQuery.data]);
  const aircraftTypeField = register('aircraftType');

  useEffect(() => {
    if (!sourceId || !sourceQuery.data || initializedSource === sourceId) return;
    reset(fromFlightPlanInput(sourceQuery.data.input));
    setInitializedSource(sourceId);
  }, [initializedSource, reset, sourceId, sourceQuery.data]);

  useEffect(() => {
    if (!values.aircraftType && aircraftTypes.length > 0) {
      setValue('aircraftType', aircraftTypes[0].icaoCode, { shouldDirty: false });
    }
  }, [aircraftTypes, setValue, values.aircraftType]);

  useEffect(() => {
    if (!values.fuelPolicyId && fuelPolicies.length > 0) {
      setValue('fuelPolicyId', fuelPolicies[0].id, { shouldDirty: false });
    }
  }, [fuelPolicies, setValue, values.fuelPolicyId]);

  useEffect(() => {
    previewKeyRef.current = null;
    draftKeyRef.current = null;
    calcKeyRef.current = null;
    setPreview(null);
    setPreviewError(null);
    setFormError(null);
  }, [inputKey]);

  const selectedAircraft: navdataModels.AircraftType | undefined = aircraftTypes.find(
    (item) => item.icaoCode === values.aircraftType,
  );
  const selectedFuelPolicy: navdataModels.FuelPolicy | undefined = fuelPolicies.find(
    (item) => item.id === values.fuelPolicyId,
  );
  const estimatedZfwKg =
    selectedAircraft && Number.isFinite(values.payloadKg)
      ? selectedAircraft.dowKg + values.payloadKg
      : null;
  const previewFresh = preview && preview.key === inputKey ? preview.result : null;

  const isBusy = pendingAction !== null;

  const invalidatePlanQueries = (planId?: string) => {
    void Promise.all([
      queryClient.invalidateQueries({ queryKey: ['flight-plans'] }),
      queryClient.invalidateQueries({ queryKey: ['workspace'] }),
      ...(planId
        ? [queryClient.invalidateQueries({ queryKey: ['flight-plan', planId] })]
        : []),
    ]);
  };

  const markServerErrors = (
    error: unknown,
    scope: 'preview' | 'form',
  ): { message: string; mapped: number } => {
    const parsed = extractApiError(error, '请求失败，请稍后重试');
    let mapped = 0;
    let firstStep: number | null = null;
    for (const issue of parsed.details) {
      const field = normalizeServerField(issue.field);
      if (!isPlanField(field)) continue;
      mapped += 1;
      setError(field, { type: 'server', message: issue.message });
      if (firstStep === null) firstStep = stepForField(field);
    }
    const specialCodes = ['QUOTA_EXCEEDED', 'QUOTA_UNAVAILABLE', 'CALC_BUSY', 'NAVDATA_UNAVAILABLE'];
    const hasSpecialCode = Boolean(parsed.code && specialCodes.includes(parsed.code));
    let message = describeErrorCode(parsed.code, parsed.message, parsed.retryAfterSeconds);
    if (mapped > 0 && !hasSpecialCode && parsed.code !== 'CONFLICT') {
      message = '请检查并修正标红的字段后重试。';
    }
    if (firstStep !== null) setStep(firstStep);
    if (scope === 'preview') setPreviewError(message);
    else setFormError(message);
    return { message, mapped };
  };

  const onInvalid = (formErrors: FieldErrors<PlanFormValues>) => {
    const keys = Object.keys(formErrors);
    const firstKey = keys[0];
    if (firstKey) {
      const target = stepForField(firstKey);
      if (target && target !== step) setStep(target);
    }
    toast.error('请检查并修正标红的表单字段');
  };

  const clearFieldError = (field: PlanFieldName) => {
    if (errors[field]) clearErrors(field);
  };

  const submitPreview = handleSubmit(async (formValues) => {
    if (busyRef.current) return;
    busyRef.current = true;
    setPendingAction('preview');
    clearErrors();
    setPreviewError(null);
    setFormError(null);
    const key = previewKeyRef.current ?? (previewKeyRef.current = newIdempotencyKey());
    try {
      const payload = toFlightPlanInput(formValues);
      const response = await calculateFlightPlanPreview(
        { input: payload },
        { headers: idempotencyHeaders(key) },
      );
      if (!response.data?.result) throw new Error('预览结果为空，请稍后重试');
      previewKeyRef.current = null;
      setPreview({ result: response.data.result, key: JSON.stringify(payload) });
      toast.success('预览计算完成');
    } catch (error) {
      const { message } = markServerErrors(error, 'preview');
      toast.error(message);
    } finally {
      busyRef.current = false;
      setPendingAction(null);
    }
  }, onInvalid);

  const submitDraft = handleSubmit(async (formValues) => {
    if (busyRef.current) return;
    busyRef.current = true;
    setPendingAction('draft');
    clearErrors();
    setFormError(null);
    setPreviewError(null);
    try {
      const payload = toFlightPlanInput(formValues);
      if (isEdit && editId) {
        const response = await updateFlightPlan(editId, { input: payload });
        const planId = response.data?.id ?? editId;
        toast.success('草稿已保存');
        draftKeyRef.current = null;
        invalidatePlanQueries(planId);
        navigate(`/plans/${planId}`);
      } else {
        const key = draftKeyRef.current ?? (draftKeyRef.current = newIdempotencyKey());
        const response = await createFlightPlan(
          { draft: true, calculate: false, input: payload },
          { headers: idempotencyHeaders(key) },
        );
        const planId = response.data?.id;
        if (!planId) throw new Error('保存响应缺少计划 ID');
        draftKeyRef.current = null;
        toast.success('草稿已保存');
        invalidatePlanQueries(planId);
        navigate(`/plans/${planId}`);
      }
    } catch (error) {
      const { message } = markServerErrors(error, 'form');
      toast.error(message);
    } finally {
      busyRef.current = false;
      setPendingAction(null);
    }
  }, onInvalid);

  const submitCalculate = handleSubmit(async (formValues) => {
    if (busyRef.current) return;
    busyRef.current = true;
    setPendingAction('calc');
    clearErrors();
    setFormError(null);
    setPreviewError(null);
    try {
      const payload = toFlightPlanInput(formValues);
      if (isEdit && editId) {
        await updateFlightPlan(editId, { input: payload });
        const key = calcKeyRef.current ?? (calcKeyRef.current = newIdempotencyKey());
        const response = await recalculateFlightPlan(editId, {
          headers: idempotencyHeaders(key),
        });
        calcKeyRef.current = null;
        const version = response.data?.version;
        toast.success(`计划已保存并生成${version ? ` v${version}` : ''}`);
        invalidatePlanQueries(editId);
        navigate(`/plans/${editId}`);
      } else {
        const key = calcKeyRef.current ?? (calcKeyRef.current = newIdempotencyKey());
        const response = await createFlightPlan(
          { draft: false, calculate: true, input: payload },
          { headers: idempotencyHeaders(key) },
        );
        const planId = response.data?.id;
        if (!planId) throw new Error('保存响应缺少计划 ID');
        const version = response.data?.version;
        calcKeyRef.current = null;
        toast.success(`计划已保存并生成${version ? ` v${version}` : ''}`);
        invalidatePlanQueries(planId);
        navigate(`/plans/${planId}`);
      }
    } catch (error) {
      const { message } = markServerErrors(error, 'form');
      toast.error(message);
    } finally {
      busyRef.current = false;
      setPendingAction(null);
    }
  }, onInvalid);

  const triggerStep = async (currentStep: number): Promise<boolean> => {
    const fields = [...stepFields(currentStep)];
    if (fields.length === 0) return true;
    return trigger(fields);
  };

  const onNext = async () => {
    const valid = await triggerStep(step);
    if (valid) setStep((current) => Math.min(WIZARD_STEPS.length, current + 1));
  };

  const errorEntries = (Object.keys(errors) as PlanFieldName[])
    .filter((field) => Boolean(errors[field]?.message))
    .map((field) => ({
      field,
      message: String(errors[field]?.message),
      step: stepForField(field) ?? 1,
    }));

  if (sourceId && sourceQuery.isLoading) {
    return (
      <div className="flex w-full items-center justify-center rounded-lg border border-border bg-card px-6 py-20 text-sm text-muted-foreground">
        <Loader2 className="mr-2 h-4 w-4 animate-spin" aria-hidden />
        正在加载计划输入…
      </div>
    );
  }

  if (sourceId && sourceQuery.isError) {
    const parsed = extractApiError(sourceQuery.error, '加载计划输入失败');
    return (
      <div className="flex w-full flex-col items-center justify-center gap-3 rounded-lg border border-border bg-card px-6 py-16 text-center">
        <ShieldAlert className="h-9 w-9 text-muted-foreground/60" aria-hidden />
        <p className="text-sm font-medium">
          {parsed.status === 404 ? '源计划不存在或无权访问' : '加载计划输入失败'}
        </p>
        <p className="text-xs text-muted-foreground">{parsed.message}</p>
        <div className="flex items-center gap-2">
          <Link
            to="/plans"
            className="inline-flex h-9 items-center justify-center gap-2 rounded-md border border-input bg-card px-4 text-sm font-medium transition-colors hover:bg-secondary"
          >
            <ArrowLeft className="h-4 w-4" aria-hidden />
            返回计划库
          </Link>
          <Button variant="outline" size="sm" className="h-9" onClick={() => void sourceQuery.refetch()}>
            <RefreshCw className="h-3.5 w-3.5" aria-hidden />
            重试
          </Button>
        </div>
      </div>
    );
  }

  if (isEdit && sourceQuery.data && sourceQuery.data.status !== 'DRAFT') {
    return (
      <div className="flex w-full flex-col items-center justify-center gap-3 rounded-lg border border-border bg-card px-6 py-16 text-center">
        <AlertTriangle className="h-9 w-9 text-warning" aria-hidden />
        <p className="text-sm font-medium">仅草稿状态可编辑</p>
        <p className="text-xs text-muted-foreground">
          计划 {sourceQuery.data.planNo} 当前状态为 {sourceQuery.data.status}，请返回详情查看或复制为新计划。
        </p>
        <Link
          to={`/plans/${sourceQuery.data.id}`}
          className="inline-flex h-9 items-center justify-center gap-2 rounded-md bg-primary px-4 text-sm font-medium text-primary-foreground transition-colors hover:bg-primary/90"
        >
          <ArrowLeft className="h-4 w-4" aria-hidden />
          返回计划详情
        </Link>
      </div>
    );
  }

  const backTo = isEdit && editId
    ? `/plans/${editId}`
    : copyFromId
      ? `/plans/${copyFromId}`
      : '/plans';

  const pageTitle = isEdit ? '编辑草稿' : copyFromId ? '复制飞行计划' : '新建飞行计划';
  const pageDescription = isEdit
    ? `正在编辑草稿 ${sourceQuery.data?.planNo ?? ''}；保存后仍为草稿，保存并生成将计算并写入新版本。`
    : copyFromId
      ? `已预填计划 ${sourceQuery.data?.planNo ?? ''} 的输入参数（不含旧结果），保存后生成新计划。`
      : '按 5 个步骤填写计划参数，可先预览计算，再保存草稿或保存并生成。';

  const etdDisplay =
    values.etdUtc && !Number.isNaN(Date.parse(`${values.etdUtc}:00.000Z`))
      ? formatUtc(`${values.etdUtc}:00.000Z`)
      : displayValue(values.etdUtc);

  return (
    <div className="w-full space-y-4">
      <div className="flex flex-col gap-2 sm:flex-row sm:items-start sm:justify-between">
        <div>
          <Link
            to={backTo}
            className="mb-2 inline-flex items-center gap-1.5 text-xs font-medium text-muted-foreground hover:text-foreground"
          >
            <ArrowLeft className="h-3.5 w-3.5" aria-hidden />
            {isEdit ? '返回计划详情' : copyFromId ? '返回源计划' : '返回计划库'}
          </Link>
          <h1 className="text-xl font-semibold tracking-tight">{pageTitle}</h1>
          <p className="mt-1 text-xs text-muted-foreground">{pageDescription}</p>
        </div>
        <PillDemo />
      </div>

      <Card className="w-full">
        <CardContent className="p-3 sm:p-4">
          <ol className="flex w-full items-stretch gap-1 overflow-x-auto pb-1" aria-label="新建计划步骤">
            {WIZARD_STEPS.map((item) => {
              const active = item.id === step;
              const done = item.id < step;
              return (
                <li key={item.id} className="flex min-w-[128px] flex-1">
                  <button
                    type="button"
                    aria-current={active ? 'step' : undefined}
                    onClick={() => setStep(item.id)}
                    className={cn(
                      'flex w-full items-center gap-2 rounded-md border px-2.5 py-2 text-left text-xs transition-colors',
                      active
                        ? 'border-primary bg-primary text-primary-foreground'
                        : done
                          ? 'border-success/30 bg-success/5 text-foreground hover:bg-success/10'
                          : 'border-border bg-card text-muted-foreground hover:bg-secondary/50',
                    )}
                  >
                    <span
                      className={cn(
                        'flex h-6 w-6 shrink-0 items-center justify-center rounded-full border text-[11px] font-semibold',
                        active
                          ? 'border-primary-foreground/40 bg-primary-foreground/15'
                          : done
                            ? 'border-success/40 bg-success/15 text-success'
                            : 'border-border bg-secondary text-muted-foreground',
                      )}
                    >
                      {done ? <Check className="h-3.5 w-3.5" aria-hidden /> : item.id}
                    </span>
                    <span className="min-w-0">
                      <span className="block text-[10px] uppercase tracking-wide opacity-70">
                        Step {item.id}
                      </span>
                      <span className="block truncate font-medium">{item.title}</span>
                    </span>
                  </button>
                </li>
              );
            })}
          </ol>
        </CardContent>
      </Card>

      {formError ? (
        <Alert variant="destructive" className="flex items-start gap-2">
          <AlertTriangle className="mt-0.5 h-4 w-4 shrink-0" aria-hidden />
          <span>{formError}</span>
        </Alert>
      ) : null}

      <form
        onSubmit={(event) => {
          event.preventDefault();
          if (step < WIZARD_STEPS.length) {
            void onNext();
          }
        }}
        noValidate
        aria-busy={isBusy}
      >
        <Card className="w-full">
          <CardHeader className="p-4 pb-3 sm:p-5 sm:pb-3">
            <CardTitle className="flex items-center gap-2 text-base">
              {step === 1 ? '基本信息' : null}
              {step === 2 ? '机型与载重' : null}
              {step === 3 ? '燃油政策' : null}
              {step === 4 ? '备降与航路' : null}
              {step === 5 ? '检查并计算' : null}
              <span className="text-xs font-normal text-muted-foreground">
                第 {step} / {WIZARD_STEPS.length} 步
              </span>
            </CardTitle>
            <CardDescription className="text-xs">
              {step === 1 ? '起降机场、预计起飞时间（UTC）与航路模式。' : null}
              {step === 2 ? '选择机型并填写业载、成本指数与巡航高度。' : null}
              {step === 3 ? '选择燃油政策模板，可选填额外油量。' : null}
              {step === 4 ? '可选指定备降机场；未指定时按半径自动推荐。' : null}
              {step === 5 ? '核对参数后预览计算，确认无误再保存或生成。' : null}
            </CardDescription>
          </CardHeader>
          <CardContent className="space-y-5 p-4 pt-2 sm:p-5 sm:pt-2">
            {step === 1 ? (
              <div className="grid w-full gap-4 md:grid-cols-2 xl:grid-cols-4">
                <FieldShell
                  id="plan-origin"
                  label="起飞机场（ICAO）"
                  required
                  error={errors.origin?.message}
                  className="xl:col-span-1"
                >
                  <Controller
                    control={control}
                    name="origin"
                    render={({ field }) => (
                      <AirportPicker
                        id="plan-origin"
                        value={field.value}
                        onChange={(next) => {
                          field.onChange(next);
                          clearFieldError('origin');
                        }}
                        onBlur={field.onBlur}
                        exclude={values.destination ? [values.destination] : []}
                        invalid={Boolean(errors.origin)}
                        ariaDescribedBy={errors.origin ? 'plan-origin-error' : undefined}
                      />
                    )}
                  />
                </FieldShell>

                <FieldShell
                  id="plan-destination"
                  label="目的机场（ICAO）"
                  required
                  error={errors.destination?.message}
                >
                  <Controller
                    control={control}
                    name="destination"
                    render={({ field }) => (
                      <AirportPicker
                        id="plan-destination"
                        value={field.value}
                        onChange={(next) => {
                          field.onChange(next);
                          clearFieldError('destination');
                        }}
                        onBlur={field.onBlur}
                        exclude={values.origin ? [values.origin] : []}
                        invalid={Boolean(errors.destination)}
                        ariaDescribedBy={errors.destination ? 'plan-destination-error' : undefined}
                      />
                    )}
                  />
                </FieldShell>

                <FieldShell
                  id="plan-etd"
                  label="预计起飞时间（UTC）"
                  required
                  error={errors.etdUtc?.message}
                  hint={`UTC：${etdDisplay}`}
                >
                  <div className="flex gap-2">
                    <Input
                      id="plan-etd"
                      type="datetime-local"
                      step={60}
                      className="min-w-0 flex-1"
                      aria-invalid={Boolean(errors.etdUtc) || undefined}
                      aria-describedby={errors.etdUtc ? 'plan-etd-error' : 'plan-etd-hint'}
                      {...register('etdUtc')}
                    />
                    <Button
                      type="button"
                      variant="outline"
                      size="sm"
                      className="h-10 shrink-0 px-2.5"
                      title="设为下一个整点（UTC）"
                      onClick={() => {
                        setValue('etdUtc', nextWholeHourUtc(), {
                          shouldDirty: true,
                          shouldValidate: true,
                        });
                        clearFieldError('etdUtc');
                      }}
                    >
                      <RefreshCw className="h-3.5 w-3.5" aria-hidden />
                      整点
                    </Button>
                  </div>
                </FieldShell>

                <FieldShell
                  id="plan-route-mode"
                  label="航路模式"
                  required
                  error={errors.routeMode?.message}
                >
                  <Select
                    id="plan-route-mode"
                    aria-invalid={Boolean(errors.routeMode) || undefined}
                    {...register('routeMode')}
                  >
                    <option value="AIRWAY">航路（AIRWAY）</option>
                    <option value="GREAT_CIRCLE">大圆直飞（GREAT CIRCLE）</option>
                  </Select>
                </FieldShell>

                <div className="md:col-span-2 xl:col-span-4">
                  {values.routeMode === 'AIRWAY' ? (
                    <FieldShell
                      id="plan-route-text"
                      label="航路描述"
                      required
                      error={errors.routeText?.message}
                      hint="以起飞机场开头、目的机场结尾，示例：ZSPD A593 PUD ZBAA；最多 1000 字符。"
                    >
                      <Textarea
                        id="plan-route-text"
                        rows={3}
                        maxLength={1000}
                        spellCheck={false}
                        placeholder="ZSPD A593 PUD ZBAA"
                        className="font-mono uppercase"
                        aria-invalid={Boolean(errors.routeText) || undefined}
                        aria-describedby={errors.routeText ? 'plan-route-text-error' : 'plan-route-text-hint'}
                        {...register('routeText')}
                      />
                    </FieldShell>
                  ) : (
                    <div className="rounded-md border border-dashed border-border bg-secondary/30 px-4 py-3 text-xs text-muted-foreground">
                      大圆直飞模式无需填写航路文本，系统将按起降机场大圆航线计算。
                    </div>
                  )}
                </div>
              </div>
            ) : null}

            {step === 2 ? (
              <div className="grid w-full gap-4 md:grid-cols-2 xl:grid-cols-3">
                <FieldShell
                  id="plan-aircraft-type"
                  label="机型"
                  required
                  error={errors.aircraftType?.message}
                  hint={
                    aircraftTypesQuery.isError ? (
                      <span className="text-destructive">
                        机型列表加载失败。
                        <button
                          type="button"
                          className="ml-1 underline"
                          onClick={() => void aircraftTypesQuery.refetch()}
                        >
                          重试
                        </button>
                      </span>
                    ) : undefined
                  }
                >
                  <Select
                    id="plan-aircraft-type"
                    disabled={aircraftTypesQuery.isLoading}
                    aria-invalid={Boolean(errors.aircraftType) || undefined}
                    {...aircraftTypeField}
                    onChange={(event) => {
                      const nextType = event.target.value;
                      aircraftTypeField.onChange(event);
                      if (nextType !== values.aircraftType) {
                        setValue('registration', '', { shouldDirty: true, shouldValidate: false });
                        clearFieldError('registration');
                      }
                    }}
                  >
                    {aircraftTypesQuery.isLoading ? (
                      <option value="">加载机型中…</option>
                    ) : null}
                    <option value="">请选择机型</option>
                    {aircraftTypes.map((item) => (
                      <option key={item.icaoCode} value={item.icaoCode}>
                        {item.icaoCode} · {item.name}
                      </option>
                    ))}
                  </Select>
                </FieldShell>

                <FieldShell
                  id="plan-registration"
                  label="机号"
                  optional
                  error={errors.registration?.message}
                  hint={
                    !canReadFleet
                      ? '当前账号无 fleet:read 权限，可手工填写机号（如 B-1001）。'
                      : !values.aircraftType
                        ? '请先选择机型，再选择匹配的已启用机号。'
                        : fleetQuery.isLoading
                          ? '加载可用机号中…'
                          : fleetQuery.isError ? (
                              <span className="text-destructive">
                                机号列表加载失败。
                                <button
                                  type="button"
                                  className="ml-1 underline"
                                  onClick={() => void fleetQuery.refetch()}
                                >
                                  重试
                                </button>
                              </span>
                            ) : (
                              '仅显示当前机型下已启用机号，也可不指定机号。'
                            )
                  }
                >
                  {canReadFleet ? (
                    <Select
                      id="plan-registration"
                      disabled={!values.aircraftType || fleetQuery.isLoading}
                      aria-invalid={Boolean(errors.registration) || undefined}
                      className="font-mono"
                      {...register('registration')}
                    >
                      {fleetQuery.isLoading && values.aircraftType ? (
                        <option value="">加载机号中…</option>
                      ) : null}
                      <option value="">不指定机号</option>
                      {fleetAircraft.map((item) => (
                        <option key={item.id} value={item.registration}>
                          {item.registration} · {item.aircraftTypeId}
                        </option>
                      ))}
                      {values.registration &&
                      !fleetAircraft.some((item) => item.registration === values.registration) ? (
                        <option value={values.registration}>
                          {values.registration}（未在启用机队中）
                        </option>
                      ) : null}
                    </Select>
                  ) : (
                    <Input
                      id="plan-registration"
                      maxLength={16}
                      placeholder="B-1001"
                      spellCheck={false}
                      className="font-mono uppercase"
                      aria-invalid={Boolean(errors.registration) || undefined}
                      {...register('registration')}
                    />
                  )}
                </FieldShell>

                <FieldShell
                  id="plan-payload"
                  label="业载（kg）"
                  required
                  error={errors.payloadKg?.message}
                  hint="0–1,000,000 的整数"
                >
                  <Input
                    id="plan-payload"
                    type="number"
                    min={0}
                    max={1000000}
                    step={1}
                    aria-invalid={Boolean(errors.payloadKg) || undefined}
                    {...register('payloadKg', { valueAsNumber: true })}
                  />
                </FieldShell>

                <FieldShell
                  id="plan-cost-index"
                  label="成本指数"
                  required
                  error={errors.costIndex?.message}
                  hint="0–999，默认 30"
                >
                  <Input
                    id="plan-cost-index"
                    type="number"
                    min={0}
                    max={999}
                    step={1}
                    aria-invalid={Boolean(errors.costIndex) || undefined}
                    {...register('costIndex', { valueAsNumber: true })}
                  />
                </FieldShell>

                <FieldShell
                  id="plan-cruise-alt"
                  label="巡航高度（ft）"
                  required
                  error={errors.cruiseAltitudeFt?.message}
                  hint="5,000–45,000 ft，步长 1,000"
                >
                  <Input
                    id="plan-cruise-alt"
                    type="number"
                    min={5000}
                    max={45000}
                    step={1000}
                    aria-invalid={Boolean(errors.cruiseAltitudeFt) || undefined}
                    {...register('cruiseAltitudeFt', { valueAsNumber: true })}
                  />
                </FieldShell>

                <div className="rounded-lg border border-border bg-secondary/30 p-3 text-xs md:col-span-2 xl:col-span-1">
                  <div className="flex items-center gap-1.5 text-muted-foreground">
                    <Weight className="h-3.5 w-3.5" aria-hidden />
                    零油重量（只读估算）
                  </div>
                  <p className="mt-1.5 text-lg font-semibold tabular-nums">
                    {estimatedZfwKg != null ? formatKg(estimatedZfwKg) : '—'}
                  </p>
                  <p className="mt-1 text-muted-foreground">
                    DOW {selectedAircraft ? formatKg(selectedAircraft.dowKg) : '—'} + 业载{' '}
                    {formatKg(values.payloadKg)}；最终以服务端计算为准。
                  </p>
                </div>

                {selectedAircraft ? (
                  <div className="rounded-lg border border-border bg-secondary/20 p-3 text-xs md:col-span-2 xl:col-span-3">
                    <p className="mb-2 font-medium">
                      {selectedAircraft.name}（{selectedAircraft.icaoCode}）性能摘要
                    </p>
                    <div className="grid grid-cols-2 gap-x-5 gap-y-2 sm:grid-cols-4 xl:grid-cols-6">
                      <span>
                        <span className="block text-muted-foreground">TAS</span>
                        <span className="font-medium">{formatKt(selectedAircraft.tasKt)}</span>
                      </span>
                      <span>
                        <span className="block text-muted-foreground">油耗</span>
                        <span className="font-medium">
                          {selectedAircraft.fuelFlowKgH.toLocaleString('en-US')} kg/h
                        </span>
                      </span>
                      <span>
                        <span className="block text-muted-foreground">MTOW</span>
                        <span className="font-medium">{formatKg(selectedAircraft.mtowKg)}</span>
                      </span>
                      <span>
                        <span className="block text-muted-foreground">MLW</span>
                        <span className="font-medium">{formatKg(selectedAircraft.mlwKg)}</span>
                      </span>
                      <span>
                        <span className="block text-muted-foreground">MZFW</span>
                        <span className="font-medium">{formatKg(selectedAircraft.mzfwKg)}</span>
                      </span>
                      <span>
                        <span className="block text-muted-foreground">最大燃油</span>
                        <span className="font-medium">{formatKg(selectedAircraft.maxFuelKg)}</span>
                      </span>
                    </div>
                  </div>
                ) : null}
              </div>
            ) : null}

            {step === 3 ? (
              <div className="grid w-full gap-4 md:grid-cols-2 xl:grid-cols-3">
                <FieldShell
                  id="plan-fuel-policy"
                  label="燃油政策"
                  required
                  error={errors.fuelPolicyId?.message}
                  hint={
                    fuelPoliciesQuery.isError ? (
                      <span className="text-destructive">
                        燃油政策加载失败。
                        <button
                          type="button"
                          className="ml-1 underline"
                          onClick={() => void fuelPoliciesQuery.refetch()}
                        >
                          重试
                        </button>
                      </span>
                    ) : undefined
                  }
                >
                  <Select
                    id="plan-fuel-policy"
                    disabled={fuelPoliciesQuery.isLoading}
                    aria-invalid={Boolean(errors.fuelPolicyId) || undefined}
                    {...register('fuelPolicyId')}
                  >
                    {fuelPoliciesQuery.isLoading ? (
                      <option value="">加载燃油政策中…</option>
                    ) : null}
                    <option value="">请选择燃油政策</option>
                    {fuelPolicies.map((policy) => (
                      <option key={policy.id} value={policy.id}>
                        {policy.name}（{policy.id}）
                      </option>
                    ))}
                  </Select>
                </FieldShell>

                <FieldShell
                  id="plan-extra-fuel"
                  label="额外油量（kg）"
                  optional
                  error={errors.extraFuelKg?.message}
                  hint="0–100,000 的整数，默认 0"
                >
                  <Input
                    id="plan-extra-fuel"
                    type="number"
                    min={0}
                    max={100000}
                    step={1}
                    aria-invalid={Boolean(errors.extraFuelKg) || undefined}
                    {...register('extraFuelKg', { valueAsNumber: true })}
                  />
                </FieldShell>

                {selectedFuelPolicy ? (
                  <div className="rounded-lg border border-border bg-secondary/20 p-4 text-xs md:col-span-2 xl:col-span-3">
                    <p className="mb-3 flex items-center gap-1.5 font-medium">
                      <Fuel className="h-3.5 w-3.5 text-muted-foreground" aria-hidden />
                      燃油政策摘要 · {selectedFuelPolicy.name}
                    </p>
                    <div className="grid grid-cols-2 gap-x-5 gap-y-3 sm:grid-cols-3 xl:grid-cols-6">
                      <span>
                        <span className="block text-muted-foreground">应急比例</span>
                        <span className="font-medium">{selectedFuelPolicy.contingencyPct}%</span>
                      </span>
                      <span>
                        <span className="block text-muted-foreground">最终储备</span>
                        <span className="font-medium">
                          {formatMin(selectedFuelPolicy.finalReserveMin)}
                        </span>
                      </span>
                      <span>
                        <span className="block text-muted-foreground">等待流量</span>
                        <span className="font-medium">
                          {selectedFuelPolicy.holdingFlowKgH.toLocaleString('en-US')} kg/h
                        </span>
                      </span>
                      <span>
                        <span className="block text-muted-foreground">滑行油</span>
                        <span className="font-medium">{formatKg(selectedFuelPolicy.taxiKg)}</span>
                      </span>
                      <span>
                        <span className="block text-muted-foreground">滑行时间</span>
                        <span className="font-medium">{formatMin(selectedFuelPolicy.taxiMin)}</span>
                      </span>
                      <span>
                        <span className="block text-muted-foreground">带油开关</span>
                        <span className="font-medium">
                          {selectedFuelPolicy.tankeringEnabled
                            ? '开启（P0 计算带油量恒为 0）'
                            : '关闭（P0 携带油量恒为 0）'}
                        </span>
                      </span>
                    </div>
                  </div>
                ) : null}
              </div>
            ) : null}

            {step === 4 ? (
              <div className="grid w-full gap-4 md:grid-cols-2 xl:grid-cols-3">
                <FieldShell
                  id="plan-alternate"
                  label="备降机场（ICAO）"
                  optional
                  error={errors.alternateIcao?.message}
                  hint="留空时将按备降半径自动推荐；填写后须与起降机场不同。"
                >
                  <Controller
                    control={control}
                    name="alternateIcao"
                    render={({ field }) => (
                      <AirportPicker
                        id="plan-alternate"
                        value={field.value}
                        placeholder="如 ZBTJ（可留空）"
                        onChange={(next) => {
                          field.onChange(next);
                          clearFieldError('alternateIcao');
                        }}
                        onBlur={field.onBlur}
                        exclude={[values.origin, values.destination].filter(Boolean)}
                        invalid={Boolean(errors.alternateIcao)}
                        ariaDescribedBy={
                          errors.alternateIcao ? 'plan-alternate-error' : 'plan-alternate-hint'
                        }
                      />
                    )}
                  />
                </FieldShell>

                <FieldShell
                  id="plan-alternate-radius"
                  label="备降半径（NM）"
                  required
                  error={errors.alternateRadiusNm?.message}
                  hint="50–500 NM，默认 200 NM"
                >
                  <Input
                    id="plan-alternate-radius"
                    type="number"
                    min={50}
                    max={500}
                    step={10}
                    aria-invalid={Boolean(errors.alternateRadiusNm) || undefined}
                    {...register('alternateRadiusNm', { valueAsNumber: true })}
                  />
                </FieldShell>

                <FieldShell
                  id="plan-etops"
                  label="ETOPS 改航时间限制"
                  optional
                  error={errors.etopsMinutes?.message}
                  hint="关闭或 60–370 分钟；演示级评估，不作为放行依据。"
                >
                  <Select
                    id="plan-etops"
                    aria-invalid={Boolean(errors.etopsMinutes) || undefined}
                    {...register('etopsMinutes', { valueAsNumber: true })}
                  >
                    <option value={0}>关闭</option>
                    <option value={60}>60 分钟</option>
                    <option value={90}>90 分钟</option>
                    <option value={120}>120 分钟</option>
                    <option value={180}>180 分钟</option>
                    <option value={240}>240 分钟</option>
                    {Number.isFinite(values.etopsMinutes) &&
                    values.etopsMinutes > 0 &&
                    ![60, 90, 120, 180, 240].includes(values.etopsMinutes) ? (
                      <option value={values.etopsMinutes}>{values.etopsMinutes} 分钟</option>
                    ) : null}
                  </Select>
                </FieldShell>

                <div className="rounded-lg border border-dashed border-border bg-secondary/30 p-4 text-xs text-muted-foreground md:col-span-2 xl:col-span-1">
                  <p className="flex items-center gap-1.5 font-medium text-foreground">
                    <CloudSun className="h-3.5 w-3.5" aria-hidden />
                    备降与航路说明
                  </p>
                  <p className="mt-2 leading-relaxed">
                    未指定备降机场时，计算引擎会在目的机场周边半径内按天气与距离评分推荐 Top
                    备降场。航路模式与航路文本已在上一步填写。
                  </p>
                </div>
              </div>
            ) : null}

            {step === 5 ? (
              <div className="w-full space-y-4">
                {errorEntries.length > 0 ? (
                  <Alert variant="destructive" className="space-y-2">
                    <div className="flex items-start gap-2">
                      <AlertTriangle className="mt-0.5 h-4 w-4 shrink-0" aria-hidden />
                      <span className="font-medium">
                        有 {errorEntries.length} 项待修正，点击可跳转对应步骤：
                      </span>
                    </div>
                    <ul className="space-y-1 pl-6">
                      {errorEntries.map((entry) => (
                        <li key={entry.field}>
                          <button
                            type="button"
                            className="text-left text-xs underline underline-offset-2"
                            onClick={() => setStep(entry.step)}
                          >
                            第 {entry.step} 步 · {entry.message}
                          </button>
                        </li>
                      ))}
                    </ul>
                  </Alert>
                ) : null}

                <div className="grid w-full gap-3 md:grid-cols-2 xl:grid-cols-4">
                  <SummaryGroup
                    title="基本信息"
                    icon={RouteIcon}
                    onEdit={() => setStep(1)}
                    rows={[
                      { label: '起飞机场', value: displayValue(values.origin).toUpperCase() },
                      { label: '目的机场', value: displayValue(values.destination).toUpperCase() },
                      { label: 'ETD（UTC）', value: etdDisplay },
                      {
                        label: '航路模式',
                        value: values.routeMode === 'AIRWAY' ? '航路（AIRWAY）' : '大圆直飞',
                      },
                      {
                        label: '航路',
                        value:
                          values.routeMode === 'AIRWAY'
                            ? displayValue(values.routeText).toUpperCase()
                            : '大圆直飞（忽略航路文本）',
                      },
                    ]}
                  />
                  <SummaryGroup
                    title="机型与载重"
                    icon={Plane}
                    onEdit={() => setStep(2)}
                    rows={[
                      {
                        label: '机型',
                        value: selectedAircraft
                          ? `${selectedAircraft.icaoCode} · ${selectedAircraft.name}`
                          : displayValue(values.aircraftType),
                      },
                      { label: '机号', value: displayValue(values.registration).toUpperCase() },
                      { label: '业载', value: formatKg(values.payloadKg) },
                      {
                        label: 'ZFW 估算',
                        value: estimatedZfwKg != null ? formatKg(estimatedZfwKg) : '—',
                      },
                      { label: '成本指数', value: displayValue(values.costIndex) },
                      {
                        label: '巡航高度',
                        value: Number.isFinite(values.cruiseAltitudeFt)
                          ? formatFt(values.cruiseAltitudeFt)
                          : '—',
                      },
                    ]}
                  />
                  <SummaryGroup
                    title="燃油政策"
                    icon={Fuel}
                    onEdit={() => setStep(3)}
                    rows={[
                      {
                        label: '燃油政策',
                        value: selectedFuelPolicy
                          ? `${selectedFuelPolicy.name}（${selectedFuelPolicy.id}）`
                          : displayValue(values.fuelPolicyId),
                      },
                      { label: '额外油量', value: formatKg(values.extraFuelKg) },
                    ]}
                  />
                  <SummaryGroup
                    title="备降与航路"
                    icon={Gauge}
                    onEdit={() => setStep(4)}
                    rows={[
                      {
                        label: '备降机场',
                        value: values.alternateIcao
                          ? values.alternateIcao.toUpperCase()
                          : '自动推荐',
                      },
                      {
                        label: '备降半径',
                        value: Number.isFinite(values.alternateRadiusNm)
                          ? `${values.alternateRadiusNm} NM`
                          : '—',
                      },
                      {
                        label: 'ETOPS',
                        value:
                          Number.isFinite(values.etopsMinutes) && values.etopsMinutes > 0
                            ? `${values.etopsMinutes} 分钟`
                            : '关闭',
                      },
                    ]}
                  />
                </div>

                {previewError ? (
                  <Alert variant="destructive" className="flex items-start gap-2">
                    <AlertTriangle className="mt-0.5 h-4 w-4 shrink-0" aria-hidden />
                    <span>{previewError}</span>
                  </Alert>
                ) : null}

                {pendingAction === 'preview' ? (
                  <div className="flex items-center gap-2 rounded-md border border-border bg-secondary/30 px-4 py-3 text-sm text-muted-foreground">
                    <Loader2 className="h-4 w-4 animate-spin" aria-hidden />
                    正在预览计算，请稍候…
                  </div>
                ) : null}

                <div className="flex flex-wrap items-center gap-2 rounded-lg border border-border bg-secondary/20 p-3">
                  <Button
                    type="button"
                    onClick={() => void submitPreview()}
                    disabled={isBusy}
                  >
                    {pendingAction === 'preview' ? (
                      <Loader2 className="h-4 w-4 animate-spin" aria-hidden />
                    ) : (
                      <Calculator className="h-4 w-4" aria-hidden />
                    )}
                    预览计算
                  </Button>
                  <Button
                    type="button"
                    variant="outline"
                    onClick={() => void submitDraft()}
                    disabled={isBusy}
                  >
                    {pendingAction === 'draft' ? (
                      <Loader2 className="h-4 w-4 animate-spin" aria-hidden />
                    ) : (
                      <Save className="h-4 w-4" aria-hidden />
                    )}
                    保存草稿
                  </Button>
                  <Button
                    type="button"
                    onClick={() => void submitCalculate()}
                    disabled={isBusy}
                  >
                    {pendingAction === 'calc' ? (
                      <Loader2 className="h-4 w-4 animate-spin" aria-hidden />
                    ) : (
                      <Plus className="h-4 w-4" aria-hidden />
                    )}
                    {isEdit ? '保存并计算' : '保存并生成'}
                  </Button>
                  <span className="ml-auto text-[11px] text-muted-foreground">
                    预览不落库、不扣配额；保存并生成将消耗 1 次计算配额。
                  </span>
                </div>

                {previewFresh ? (
                  <section className="w-full space-y-4 rounded-lg border border-border bg-card p-4 shadow-sm sm:p-5">
                    <div className="flex flex-wrap items-start justify-between gap-3">
                      <div>
                        <h2 className="flex items-center gap-2 text-base font-semibold">
                          <Calculator className="h-4 w-4" aria-hidden />
                          预览结果
                        </h2>
                        <p className="mt-1 text-xs text-muted-foreground">
                          预览不落库、不占版本、不扣配额 · AIRAC {previewFresh.meta.navdataCycle} ·
                          计算时间 {formatUtc(previewFresh.meta.calculatedAt)}
                        </p>
                      </div>
                      <div className="flex flex-wrap items-center gap-2">
                        <Button
                          type="button"
                          variant="outline"
                          onClick={() => void submitDraft()}
                          disabled={isBusy}
                        >
                          {pendingAction === 'draft' ? (
                            <Loader2 className="h-4 w-4 animate-spin" aria-hidden />
                          ) : (
                            <Save className="h-4 w-4" aria-hidden />
                          )}
                          保存草稿
                        </Button>
                        <Button
                          type="button"
                          onClick={() => void submitCalculate()}
                          disabled={isBusy}
                        >
                          {pendingAction === 'calc' ? (
                            <Loader2 className="h-4 w-4 animate-spin" aria-hidden />
                          ) : (
                            <Plus className="h-4 w-4" aria-hidden />
                          )}
                          保存为计划
                        </Button>
                      </div>
                    </div>
                    <SummaryCards result={previewFresh} />
                    <WarningsPanel warnings={previewFresh.warnings} />
                    <FuelWeightPanel fuel={previewFresh.fuel} weight={previewFresh.weight} />
                    <LegsTable legs={previewFresh.legs} />
                    <TrajectoryPanel trajectory={previewFresh.trajectory ?? []} />
                    <EtopsPanel etops={previewFresh.etops ?? null} />
                    <AlternatesWeatherPanel
                      alternates={previewFresh.alternates}
                      weather={previewFresh.weather}
                    />
                  </section>
                ) : null}
              </div>
            ) : null}

            {step < WIZARD_STEPS.length ? (
              <div className="flex items-center justify-between gap-2 border-t border-border pt-4">
                <Button
                  type="button"
                  variant="outline"
                  disabled={step === 1 || isBusy}
                  onClick={() => setStep((current) => Math.max(1, current - 1))}
                >
                  <ChevronLeft className="h-4 w-4" aria-hidden />
                  上一步
                </Button>
                <div className="flex items-center gap-2">
                  <span className="hidden text-xs text-muted-foreground sm:inline">
                    步骤可点击切换，下一步前会校验当前步骤。
                  </span>
                  <Button type="button" onClick={() => void onNext()} disabled={isBusy}>
                    下一步
                    <ChevronRight className="h-4 w-4" aria-hidden />
                  </Button>
                </div>
              </div>
            ) : (
              <div className="flex items-center justify-between gap-2 border-t border-border pt-4">
                <Button
                  type="button"
                  variant="outline"
                  disabled={isBusy}
                  onClick={() => setStep((current) => Math.max(1, current - 1))}
                >
                  <ChevronLeft className="h-4 w-4" aria-hidden />
                  上一步
                </Button>
                <span className="text-xs text-muted-foreground">
                  核对参数后预览计算，或直接保存草稿 / 保存并生成。
                </span>
              </div>
            )}
          </CardContent>
        </Card>
      </form>
    </div>
  );
}

function PillDemo(): JSX.Element {
  return (
    <span className="inline-flex shrink-0 items-center gap-1.5 rounded-full border border-warning/40 bg-warning/10 px-3 py-1 text-[11px] font-medium text-foreground">
      <ShieldAlert className="h-3.5 w-3.5 text-warning" aria-hidden />
      DEMO_DATA_NOT_FOR_DISPATCH
    </span>
  );
}
