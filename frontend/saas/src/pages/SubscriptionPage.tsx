import { useMemo, useState, type FormEvent } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { toast } from 'sonner';
import {
  CalendarRange,
  CheckCircle2,
  ChevronLeft,
  ChevronRight,
  CreditCard,
  Gauge,
  Loader2,
  RefreshCw,
  RotateCcw,
  Search,
  ShieldAlert,
  Sparkles,
} from 'lucide-react';
import {
  createSubscriptionOrder,
  getSubscription,
  listSubscriptionOrders,
  listSubscriptionPlans,
  listSubscriptionUsage,
  paySubscriptionOrder,
  type SubscriptionOrder,
  type SubscriptionPlan,
  type UsageRecord,
} from '@aerotally/api-client';
import { ConfirmDialog } from '@/components/ConfirmDialog';
import { Pill } from '@/components/StatusBadge';
import { Alert } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { Select } from '@/components/ui/select';
import { resolveApiError } from '@/lib/api-error';
import { formatDateUtc, useFormatUtc } from '@/lib/format';
import { useTimeZoneLabel } from '@/store/timezone';
import { usePermission } from '@/lib/permissions';
import { cn } from '@/lib/utils';

const FEATURE_LABELS: Record<string, string> = {
  fleet: '机队与性能',
  baselineData: '基础航空数据',
  apiKeys: 'API Keys',
  webhooks: 'Webhooks',
  auditLog: '审计日志',
  prioritySupport: '优先支持',
};

function todayUtc(): string {
  return new Date().toISOString().slice(0, 10);
}

function firstDayOfMonthUtc(): string {
  return `${todayUtc().slice(0, 7)}-01`;
}

function actionLabel(action: string): string {
  switch (action) {
    case 'CREATE':
      return '新建并计算';
    case 'RECALCULATE':
      return '重算';
    case 'CALCULATE':
      return '预览计算';
    default:
      return action;
  }
}

function formatPrice(cents: number): string {
  if (cents === 0) return '免费';
  return `¥${(cents / 100).toLocaleString('zh-CN', {
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  })}`;
}

function OrderStatusPill({ status }: { status: SubscriptionOrder['status'] }): JSX.Element {
  if (status === 'PAID') return <Pill tone="success">已支付</Pill>;
  if (status === 'PENDING') return <Pill tone="warning">待支付</Pill>;
  return <Pill tone="neutral">已取消</Pill>;
}

function UsageStatusPill({ status }: { status: UsageRecord['status'] }): JSX.Element {
  return status === 'REFUNDED' ? (
    <Pill tone="warning">已退还</Pill>
  ) : (
    <Pill tone="success">成功</Pill>
  );
}

export function SubscriptionPage(): JSX.Element {
  const formatUtc = useFormatUtc();
  const tzLabel = useTimeZoneLabel();
  const defaultFrom = useMemo(() => firstDayOfMonthUtc(), []);
  const defaultTo = useMemo(() => todayUtc(), []);
  const [fromInput, setFromInput] = useState(defaultFrom);
  const [toInput, setToInput] = useState(defaultTo);
  const [from, setFrom] = useState(defaultFrom);
  const [to, setTo] = useState(defaultTo);
  const [page, setPage] = useState(1);
  const [size, setSize] = useState(20);
  const [pendingPlan, setPendingPlan] = useState<SubscriptionPlan | null>(null);
  const [orderError, setOrderError] = useState<string | null>(null);
  const queryClient = useQueryClient();
  const canManage = usePermission('subscription:manage');

  const subscriptionQuery = useQuery({
    queryKey: ['subscription'],
    queryFn: async () => {
      const response = await getSubscription();
      return response.data ?? null;
    },
  });

  const rangeInvalid = Boolean(fromInput && toInput && fromInput > toInput);

  const usageQuery = useQuery({
    queryKey: ['subscription', 'usage', from, to, page, size],
    queryFn: async () => {
      const response = await listSubscriptionUsage({
        ...(from ? { from } : {}),
        ...(to ? { to } : {}),
        page,
        size,
      });
      return response.data ?? { items: [], page, size, total: 0 };
    },
    placeholderData: (previous) => previous,
  });

  const plansQuery = useQuery({
    queryKey: ['subscription-plans'],
    queryFn: async () => {
      const response = await listSubscriptionPlans();
      return response.data?.items ?? [];
    },
  });

  const ordersQuery = useQuery({
    queryKey: ['subscription', 'orders'],
    queryFn: async () => {
      const response = await listSubscriptionOrders();
      return response.data?.items ?? [];
    },
    enabled: canManage,
  });

  const createOrderMutation = useMutation({
    mutationFn: (planCode: string) => createSubscriptionOrder({ planCode }),
  });
  const payOrderMutation = useMutation({
    mutationFn: (orderNo: string) => paySubscriptionOrder(orderNo),
  });
  const demoPayPending = createOrderMutation.isPending || payOrderMutation.isPending;

  const onConfirmDemoPay = async () => {
    if (!pendingPlan) return;
    setOrderError(null);
    try {
      const created = await createOrderMutation.mutateAsync(pendingPlan.code);
      const order = created.data;
      if (!order) {
        throw new Error('订单创建响应为空');
      }
      const paid = await payOrderMutation.mutateAsync(order.orderNo);
      if (!paid.data) {
        throw new Error('支付确认响应为空');
      }
      toast.success(`已切换至「${paid.data.planName}」（演示支付）`);
      setPendingPlan(null);
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ['subscription'] }),
        queryClient.invalidateQueries({ queryKey: ['subscription-plans'] }),
        queryClient.invalidateQueries({ queryKey: ['workspace'] }),
      ]);
    } catch (error) {
      const message = resolveApiError(error, '演示支付失败，请稍后重试');
      setOrderError(message);
      setPendingPlan(null);
      toast.error(message);
    }
  };

  const subscription = subscriptionQuery.data;
  const usage = usageQuery.data;
  const items = usage?.items ?? [];
  const total = usage?.total ?? 0;
  const totalPages = Math.max(1, Math.ceil(total / size));
  const quota = subscription?.calcQuotaMonthly ?? 0;
  const used = subscription?.calcUsed ?? 0;
  const ratio = quota > 0 ? used / quota : 0;
  const percent = quota > 0 ? Math.min(100, Math.round(ratio * 100)) : 0;
  const warning = quota > 0 && ratio >= 0.8;
  const exhausted = quota > 0 && used >= quota;

  const applyFilter = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (rangeInvalid) return;
    setFrom(fromInput);
    setTo(toInput);
    setPage(1);
  };

  const resetFilter = () => {
    const nextFrom = firstDayOfMonthUtc();
    const nextTo = todayUtc();
    setFromInput(nextFrom);
    setToInput(nextTo);
    setFrom(nextFrom);
    setTo(nextTo);
    setPage(1);
  };

  const features = Object.entries(subscription?.features ?? {});
  const enabledFeatures = features.filter(([, enabled]) => enabled);
  const disabledFeatures = features.filter(([, enabled]) => !enabled);

  return (
    <div className="w-full space-y-5">
      <section className="flex w-full flex-col gap-4 rounded-lg border border-border bg-card p-5 shadow-sm sm:flex-row sm:items-center sm:justify-between">
        <div className="min-w-0 space-y-1.5">
          <p className="text-xs uppercase tracking-[0.16em] text-muted-foreground">订阅与用量</p>
          <h1 className="text-2xl font-semibold tracking-tight">当前套餐与计算用量</h1>
          <p className="text-sm text-muted-foreground">
            查看当前订阅周期、月度计算配额与每一次配额扣减记录。
          </p>
        </div>
        {subscriptionQuery.isFetching ? (
          <Loader2 className="h-4 w-4 animate-spin text-muted-foreground" aria-hidden />
        ) : null}
      </section>

      {subscriptionQuery.isLoading ? (
        <Card className="w-full">
          <CardContent className="space-y-3 p-5">
            <div className="h-6 w-40 animate-pulse rounded bg-secondary/60" />
            <div className="h-3 w-full animate-pulse rounded bg-secondary/60" />
            <div className="h-20 w-full animate-pulse rounded bg-secondary/60" />
          </CardContent>
        </Card>
      ) : subscriptionQuery.isError ? (
        <Card className="w-full">
          <CardContent className="flex flex-col items-center gap-3 py-10 text-center">
            <p className="text-sm text-destructive">
              {resolveApiError(subscriptionQuery.error, '加载订阅信息失败')}
            </p>
            <Button variant="outline" size="sm" onClick={() => void subscriptionQuery.refetch()}>
              <RefreshCw className="h-3.5 w-3.5" aria-hidden />
              重试
            </Button>
          </CardContent>
        </Card>
      ) : subscription ? (
        <div className="grid w-full gap-4 xl:grid-cols-[minmax(0,1.35fr)_minmax(0,1fr)]">
          <Card className="w-full">
            <CardHeader className="flex-row items-start justify-between space-y-0 p-5 pb-3">
              <div className="flex items-start gap-3">
                <span className="mt-0.5 flex h-10 w-10 shrink-0 items-center justify-center rounded-lg bg-primary text-primary-foreground">
                  <CreditCard className="h-5 w-5" aria-hidden />
                </span>
                <div>
                  <div className="flex flex-wrap items-center gap-2">
                    <CardTitle className="text-lg">{subscription.planName}</CardTitle>
                    <Pill tone={subscription.status === 'ACTIVE' ? 'success' : 'warning'}>
                      {subscription.status === 'ACTIVE' ? '生效中' : subscription.status}
                    </Pill>
                  </div>
                  <CardDescription className="mt-1 text-xs">
                    套餐代码 <span className="font-mono">{subscription.planCode}</span>
                  </CardDescription>
                </div>
              </div>
              <span className="hidden items-center gap-1.5 rounded-full bg-secondary px-3 py-1 text-xs text-secondary-foreground sm:inline-flex">
                <CalendarRange className="h-3.5 w-3.5" aria-hidden />
                当前周期
              </span>
            </CardHeader>
            <CardContent className="space-y-5 p-5 pt-1">
              <div className="grid gap-3 rounded-md border border-border bg-secondary/30 p-3 text-sm sm:grid-cols-2">
                <div>
                  <p className="text-xs text-muted-foreground">周期开始</p>
                  <p className="mt-1 font-medium tabular-nums">
                    {formatDateUtc(subscription.startsAt)}
                    <span className="ml-1.5 text-xs font-normal text-muted-foreground">
                      {formatUtc(subscription.startsAt)}
                    </span>
                  </p>
                </div>
                <div>
                  <p className="text-xs text-muted-foreground">周期结束</p>
                  <p className="mt-1 font-medium tabular-nums">
                    {subscription.endsAt ? (
                      <>
                        {formatDateUtc(subscription.endsAt)}
                        <span className="ml-1.5 text-xs font-normal text-muted-foreground">
                          {formatUtc(subscription.endsAt)}
                        </span>
                      </>
                    ) : (
                      '长期有效'
                    )}
                  </p>
                </div>
              </div>

              <div className="space-y-2.5">
                <div className="flex flex-wrap items-end justify-between gap-2">
                  <div>
                    <p className="flex items-center gap-1.5 text-xs text-muted-foreground">
                      <Gauge className="h-3.5 w-3.5" aria-hidden />
                      月度计算配额
                    </p>
                    <p className="mt-1 text-2xl font-semibold tabular-nums tracking-tight">
                      {used.toLocaleString('en-US')}
                      <span className="text-base font-normal text-muted-foreground">
                        {' '}
                        / {quota.toLocaleString('en-US')} 次
                      </span>
                    </p>
                  </div>
                  <span
                    className={cn(
                      'text-sm font-semibold tabular-nums',
                      exhausted
                        ? 'text-destructive'
                        : warning
                          ? 'text-warning'
                          : 'text-muted-foreground',
                    )}
                  >
                    已使用 {quota > 0 ? Math.round(ratio * 100) : 0}%
                  </span>
                </div>
                <div
                  role="progressbar"
                  aria-label="月度计算配额使用进度"
                  aria-valuemin={0}
                  aria-valuemax={quota}
                  aria-valuenow={Math.min(used, quota)}
                  className="h-3 w-full overflow-hidden rounded-full bg-secondary"
                >
                  <div
                    className={cn(
                      'h-full rounded-full transition-all',
                      exhausted
                        ? 'bg-destructive'
                        : warning
                          ? 'bg-warning'
                          : 'bg-primary',
                    )}
                    style={{ width: `${percent}%` }}
                  />
                </div>
                <p className="text-xs text-muted-foreground">
                  剩余 {Math.max(0, subscription.remaining).toLocaleString('en-US')} 次计算额度；周期内用量由
                  iam-service 原子扣减并记录。
                </p>
              </div>

              {exhausted ? (
                <Alert variant="destructive" className="flex items-start gap-2 text-sm">
                  <ShieldAlert className="mt-0.5 h-4 w-4 shrink-0" aria-hidden />
                  <span>本月计算配额已用尽。请联系租户管理员升级套餐或等待下一周期。</span>
                </Alert>
              ) : warning ? (
                <Alert variant="warning" className="flex items-start gap-2 text-sm">
                  <ShieldAlert className="mt-0.5 h-4 w-4 shrink-0 text-warning" aria-hidden />
                  <span>
                    本月计算配额已使用 {Math.round(ratio * 100)}%，接近上限，请联系租户管理员评估升级套餐。
                  </span>
                </Alert>
              ) : null}
            </CardContent>
          </Card>

          <Card className="w-full">
            <CardHeader className="p-5 pb-3">
              <CardTitle className="flex items-center gap-2 text-base">
                <Sparkles className="h-4 w-4 text-muted-foreground" aria-hidden />
                套餐功能
              </CardTitle>
              <CardDescription className="text-xs">
                当前套餐包含的功能与能力标识
              </CardDescription>
            </CardHeader>
            <CardContent className="space-y-3 p-5 pt-0">
              {enabledFeatures.length === 0 && disabledFeatures.length === 0 ? (
                <p className="text-sm text-muted-foreground">该套餐未声明功能列表。</p>
              ) : (
                <>
                  <div className="flex flex-wrap gap-2">
                    {enabledFeatures.map(([key]) => (
                      <span
                        key={key}
                        className="inline-flex items-center gap-1.5 rounded-full border border-success/30 bg-success/10 px-3 py-1.5 text-xs font-medium text-success"
                      >
                        <CheckCircle2 className="h-3.5 w-3.5" aria-hidden />
                        {FEATURE_LABELS[key] ?? key}
                      </span>
                    ))}
                    {disabledFeatures.map(([key]) => (
                      <span
                        key={key}
                        className="inline-flex items-center gap-1.5 rounded-full border border-border bg-secondary/50 px-3 py-1.5 text-xs text-muted-foreground line-through"
                      >
                        {FEATURE_LABELS[key] ?? key}
                      </span>
                    ))}
                  </div>
                  <p className="text-xs leading-relaxed text-muted-foreground">
                    租户管理员可在套餐目录通过演示订单切换套餐；演示环境不接入真实支付渠道。如需临时调整额度请联系平台管理员。
                  </p>
                </>
              )}
            </CardContent>
          </Card>
        </div>
      ) : (
        <Card className="w-full">
          <CardContent className="py-10 text-center text-sm text-muted-foreground">
            当前租户暂无订阅信息，请联系平台管理员。
          </CardContent>
        </Card>
      )}

      <Card className="w-full">
        <CardHeader className="p-5 pb-3">
          <CardTitle className="flex items-center gap-2 text-base">
            <CreditCard className="h-4 w-4 text-muted-foreground" aria-hidden />
            套餐目录（演示支付）
          </CardTitle>
          <CardDescription className="mt-1 text-xs">
            由租户管理员创建演示订单并模拟支付成功，立即切换当前租户套餐；本系统不接入真实支付渠道。
          </CardDescription>
        </CardHeader>
        <CardContent className="space-y-4 p-5 pt-0">
          {orderError ? <Alert variant="destructive">{orderError}</Alert> : null}
          {plansQuery.isLoading ? (
            <div className="grid gap-3 md:grid-cols-3">
              {Array.from({ length: 3 }).map((_, index) => (
                <div key={index} className="h-44 animate-pulse rounded-md bg-secondary/60" />
              ))}
            </div>
          ) : plansQuery.isError ? (
            <div className="flex flex-col items-center gap-3 py-8 text-center">
              <p className="text-sm text-destructive">
                {resolveApiError(plansQuery.error, '加载套餐目录失败')}
              </p>
              <Button variant="outline" size="sm" onClick={() => void plansQuery.refetch()}>
                <RefreshCw className="h-3.5 w-3.5" aria-hidden />
                重试
              </Button>
            </div>
          ) : (plansQuery.data ?? []).length === 0 ? (
            <p className="py-6 text-center text-sm text-muted-foreground">暂无可选套餐。</p>
          ) : (
            <div className="grid gap-3 md:grid-cols-3">
              {(plansQuery.data ?? []).map((plan) => {
                const current = subscription?.planCode === plan.code;
                const enabled = Object.entries(plan.features).filter(([, value]) => value);
                return (
                  <div
                    key={plan.code}
                    className={cn(
                      'flex flex-col gap-3 rounded-md border p-4',
                      current ? 'border-primary bg-primary/5' : 'border-border',
                    )}
                  >
                    <div className="flex items-center justify-between gap-2">
                      <p className="font-medium">{plan.name}</p>
                      {current ? <Pill tone="success">当前套餐</Pill> : null}
                    </div>
                    <p className="text-xl font-semibold tabular-nums tracking-tight">
                      {formatPrice(plan.priceCents)}
                      <span className="ml-1 text-xs font-normal text-muted-foreground">/ 月</span>
                    </p>
                    <p className="text-xs text-muted-foreground">
                      月度计算配额 {plan.calcQuotaMonthly.toLocaleString('en-US')} 次
                    </p>
                    <div className="flex flex-wrap gap-1.5">
                      {enabled.map(([key]) => (
                        <span
                          key={key}
                          className="rounded-full border border-border bg-secondary/50 px-2 py-0.5 text-[11px] text-muted-foreground"
                        >
                          {FEATURE_LABELS[key] ?? key}
                        </span>
                      ))}
                    </div>
                    <div className="mt-auto pt-1">
                      {canManage ? (
                        <Button
                          size="sm"
                          variant={current ? 'outline' : 'default'}
                          className="w-full"
                          disabled={current || demoPayPending}
                          onClick={() => {
                            setOrderError(null);
                            setPendingPlan(plan);
                          }}
                        >
                          {current ? '当前套餐' : '选择并演示支付'}
                        </Button>
                      ) : (
                        <p className="text-xs text-muted-foreground">需订阅管理权限才能切换套餐。</p>
                      )}
                    </div>
                  </div>
                );
              })}
            </div>
          )}
          {canManage && (ordersQuery.data ?? []).length > 0 ? (
            <div className="space-y-2">
              <p className="text-xs font-medium text-muted-foreground">最近订单</p>
              <div className="overflow-x-auto rounded-md border border-border">
                <table className="w-full min-w-[680px] text-sm">
                  <thead className="bg-secondary/50 text-left text-xs text-muted-foreground">
                    <tr>
                      <th className="px-4 py-2.5 font-medium">订单号</th>
                      <th className="px-4 py-2.5 font-medium">套餐</th>
                      <th className="px-4 py-2.5 text-right font-medium">金额</th>
                      <th className="px-4 py-2.5 font-medium">状态</th>
                      <th className="px-4 py-2.5 font-medium">创建时间（{tzLabel}）</th>
                    </tr>
                  </thead>
                  <tbody>
                    {(ordersQuery.data ?? []).slice(0, 5).map((order) => (
                      <tr key={order.orderNo} className="border-t border-border/70">
                        <td className="px-4 py-2.5 font-mono text-xs">{order.orderNo}</td>
                        <td className="px-4 py-2.5">{order.planName}</td>
                        <td className="px-4 py-2.5 text-right tabular-nums">
                          {formatPrice(order.amountCents)}
                        </td>
                        <td className="px-4 py-2.5">
                          <OrderStatusPill status={order.status} />
                        </td>
                        <td className="whitespace-nowrap px-4 py-2.5 text-xs tabular-nums">
                          {formatUtc(order.createdAt)}
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </div>
          ) : null}
        </CardContent>
      </Card>

      <Card className="w-full">
        <CardHeader className="p-5 pb-3">
          <div className="flex flex-wrap items-start justify-between gap-3">
            <div>
              <CardTitle className="text-base">用量明细</CardTitle>
              <CardDescription className="mt-1 text-xs">
                每次配额扣减与退还记录；默认显示本月（UTC）并按发生时间倒序排列。
              </CardDescription>
            </div>
            {usageQuery.isFetching ? (
              <Loader2 className="h-4 w-4 animate-spin text-muted-foreground" aria-hidden />
            ) : null}
          </div>
        </CardHeader>
        <CardContent className="space-y-3 p-5 pt-0">
          <form onSubmit={applyFilter} className="flex flex-wrap items-end gap-3">
            <div className="w-full space-y-1.5 sm:w-[168px]">
              <Label htmlFor="usage-from" className="text-xs text-muted-foreground">
                开始日期（UTC）
              </Label>
              <Input
                id="usage-from"
                type="date"
                value={fromInput}
                max={toInput || undefined}
                onChange={(event) => setFromInput(event.target.value)}
              />
            </div>
            <div className="w-full space-y-1.5 sm:w-[168px]">
              <Label htmlFor="usage-to" className="text-xs text-muted-foreground">
                结束日期（UTC）
              </Label>
              <Input
                id="usage-to"
                type="date"
                value={toInput}
                min={fromInput || undefined}
                onChange={(event) => setToInput(event.target.value)}
              />
            </div>
            <div className="w-full space-y-1.5 sm:w-[120px]">
              <Label htmlFor="usage-size" className="text-xs text-muted-foreground">
                每页条数
              </Label>
              <Select
                id="usage-size"
                value={size}
                onChange={(event) => {
                  setSize(Number.parseInt(event.target.value, 10));
                  setPage(1);
                }}
              >
                <option value={20}>20 条</option>
                <option value={50}>50 条</option>
                <option value={100}>100 条</option>
              </Select>
            </div>
            <Button type="submit" disabled={rangeInvalid || usageQuery.isFetching}>
              <Search className="h-4 w-4" aria-hidden />
              查询
            </Button>
            <Button type="button" variant="outline" onClick={resetFilter}>
              <RotateCcw className="h-4 w-4" aria-hidden />
              重置
            </Button>
          </form>
          {rangeInvalid ? (
            <p role="alert" className="text-xs text-destructive">
              开始日期不能晚于结束日期。
            </p>
          ) : null}

          {usageQuery.isLoading ? (
            <div className="space-y-2">
              {Array.from({ length: 6 }).map((_, index) => (
                <div key={index} className="h-10 animate-pulse rounded-md bg-secondary/60" />
              ))}
            </div>
          ) : usageQuery.isError ? (
            <div className="flex flex-col items-center gap-3 py-10 text-center">
              <p className="text-sm text-destructive">
                {resolveApiError(usageQuery.error, '加载用量明细失败')}
              </p>
              <Button variant="outline" size="sm" onClick={() => void usageQuery.refetch()}>
                <RefreshCw className="h-3.5 w-3.5" aria-hidden />
                重试
              </Button>
            </div>
          ) : items.length === 0 ? (
            <div className="flex flex-col items-center gap-2 py-12 text-center">
              <Gauge className="h-8 w-8 text-muted-foreground/60" aria-hidden />
              <p className="text-sm font-medium">该时间范围内暂无用量记录</p>
              <p className="text-xs text-muted-foreground">
                调整日期范围，或在新建飞行计划并计算后返回查看。
              </p>
              <Button variant="outline" size="sm" onClick={resetFilter}>
                恢复本月范围
              </Button>
            </div>
          ) : (
            <>
              <div className="flex flex-wrap items-center gap-2 text-xs text-muted-foreground">
                <span>
                  共 {total.toLocaleString('en-US')} 条记录 · 第 {page} / {totalPages} 页
                </span>
                <span className="text-border">|</span>
                <span>
                  查询范围：{from || '不限'} ~ {to || '不限'}
                </span>
              </div>
              <div className="overflow-x-auto rounded-md border border-border">
                <table className="w-full min-w-[760px] text-sm">
                  <thead className="bg-secondary/50 text-left text-xs text-muted-foreground">
                    <tr>
                      <th className="px-4 py-2.5 font-medium">发生时间（{tzLabel}）</th>
                      <th className="px-4 py-2.5 font-medium">动作</th>
                      <th className="px-4 py-2.5 font-medium">关联对象</th>
                      <th className="px-4 py-2.5 text-right font-medium">次数</th>
                      <th className="px-4 py-2.5 font-medium">状态</th>
                    </tr>
                  </thead>
                  <tbody>
                    {items.map((record) => (
                      <tr key={record.id} className="border-t border-border/70 hover:bg-secondary/20">
                        <td className="whitespace-nowrap px-4 py-2.5 text-xs tabular-nums">
                          {formatUtc(record.occurredAt)}
                        </td>
                        <td className="whitespace-nowrap px-4 py-2.5">
                          {actionLabel(record.action)}
                        </td>
                        <td className="px-4 py-2.5">
                          <span className="font-mono text-xs text-muted-foreground" title={record.target}>
                            {record.target}
                          </span>
                        </td>
                        <td className="px-4 py-2.5 text-right tabular-nums">{record.units}</td>
                        <td className="whitespace-nowrap px-4 py-2.5">
                          <UsageStatusPill status={record.status} />
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
              <div className="flex flex-wrap items-center justify-between gap-2 text-xs text-muted-foreground">
                <span>
                  显示第 {(page - 1) * size + 1}–{Math.min(page * size, total)} 条，共 {total} 条
                </span>
                <div className="flex items-center gap-2">
                  <Button
                    variant="outline"
                    size="sm"
                    disabled={page <= 1 || usageQuery.isFetching}
                    onClick={() => setPage((current) => Math.max(1, current - 1))}
                  >
                    <ChevronLeft className="h-3.5 w-3.5" aria-hidden />
                    上一页
                  </Button>
                  <span className="tabular-nums">
                    {page} / {totalPages}
                  </span>
                  <Button
                    variant="outline"
                    size="sm"
                    disabled={page >= totalPages || usageQuery.isFetching}
                    onClick={() => setPage((current) => Math.min(totalPages, current + 1))}
                  >
                    下一页
                    <ChevronRight className="h-3.5 w-3.5" aria-hidden />
                  </Button>
                </div>
              </div>
            </>
          )}
        </CardContent>
      </Card>

      <ConfirmDialog
        open={Boolean(pendingPlan)}
        title="确认演示支付"
        description={
          pendingPlan
            ? `将以演示支付方式切换至「${pendingPlan.name}」，订单金额 ${formatPrice(pendingPlan.priceCents)}，月度计算配额 ${pendingPlan.calcQuotaMonthly.toLocaleString('en-US')} 次。本系统不接入真实支付渠道，确认后立即生效。`
            : ''
        }
        confirmLabel="确认支付（演示）"
        busy={demoPayPending}
        onConfirm={() => void onConfirmDemoPay()}
        onCancel={() => {
          if (!demoPayPending) setPendingPlan(null);
        }}
      />
    </div>
  );
}
