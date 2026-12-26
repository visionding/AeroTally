import { Link } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import {
  ArrowRight,
  Building2,
  CalendarClock,
  CheckCircle2,
  CreditCard,
  Database,
  FileEdit,
  Gauge,
  ListChecks,
  Loader2,
  Plane,
  PlaneTakeoff,
  Plus,
  RefreshCw,
  ShieldAlert,
  Users,
} from 'lucide-react';
import { getWorkspaceSummary, type WorkspaceSummary } from '@aerotally/api-client';
import { Alert } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { PlanStatusBadge } from '@/components/StatusBadge';
import { resolveApiError } from '@/lib/api-error';
import { useFormatUtc } from '@/lib/format';
import { useTimeZoneLabel } from '@/store/timezone';
import { usePermission } from '@/lib/permissions';
import { cn } from '@/lib/utils';
import { useAuthStore } from '@/store/auth';

function quotaTone(ratio: number): 'normal' | 'warning' | 'danger' {
  if (ratio >= 1) return 'danger';
  if (ratio >= 0.8) return 'warning';
  return 'normal';
}

export function WorkspacePage(): JSX.Element {
  const formatUtc = useFormatUtc();
  const tzLabel = useTimeZoneLabel();
  const me = useAuthStore((state) => state.me);
  const canReadPlans = usePermission('flightplan:read');
  const canCreatePlan = usePermission('flightplan:create');
  const canReadFleet = usePermission('fleet:read');
  const canReadNavdata = usePermission('navdata:read');
  const canReadTeam = usePermission('team:read');
  const canReadSubscription = usePermission('subscription:read');

  const summaryQuery = useQuery({
    queryKey: ['workspace', 'summary'],
    queryFn: async () => {
      const response = await getWorkspaceSummary();
      return response.data ?? null;
    },
  });
  const summary: WorkspaceSummary | null = summaryQuery.data ?? null;
  const displayName = me?.user.displayName || me?.user.email || '用户';

  const usage = summary?.usage;
  const quota = usage?.calcQuota ?? 0;
  const used = usage?.calcUsed ?? 0;
  const ratio = quota > 0 ? used / quota : 0;
  const tone = quotaTone(ratio);
  const percent = quota > 0 ? Math.min(100, Math.round(ratio * 100)) : 0;
  const draftCount = summary?.counts.draft ?? 0;
  const calculatedCount = summary?.counts.calculated ?? 0;
  const recentPlans = summary?.recentPlans ?? [];
  const notices = (summary?.notices ?? []).filter(
    (notice) => !notice.includes('DEMO_DATA_NOT_FOR_DISPATCH') && !notice.includes('演示环境'),
  );

  return (
    <div className="w-full space-y-5">
      <Alert variant="warning" className="flex items-start gap-2">
        <ShieldAlert className="mt-0.5 h-4 w-4 shrink-0 text-warning" aria-hidden />
        <span>
          当前为演示环境（DEMO_DATA_NOT_FOR_DISPATCH），所有数据均为虚构演示数据，不作为实际飞行或签派依据。
        </span>
      </Alert>

      {notices.map((notice) => (
        <Alert
          key={notice}
          variant={notice.includes('已用尽') ? 'destructive' : 'warning'}
          className="flex items-start gap-2"
        >
          <Gauge className="mt-0.5 h-4 w-4 shrink-0" aria-hidden />
          <span>{notice}</span>
        </Alert>
      ))}

      <section className="flex w-full flex-col gap-4 rounded-lg border border-border bg-card p-5 shadow-sm sm:flex-row sm:items-center sm:justify-between">
        <div className="min-w-0 space-y-1.5">
          <p className="text-xs uppercase tracking-[0.16em] text-muted-foreground">工作台</p>
          <h1 className="truncate text-2xl font-semibold tracking-tight">欢迎回来，{displayName}</h1>
          <p className="flex flex-wrap items-center gap-x-3 gap-y-1 text-sm text-muted-foreground">
            {me?.tenant ? (
              <span className="inline-flex items-center gap-1.5">
                <Building2 className="h-3.5 w-3.5" aria-hidden />
                {me.tenant.name || me.tenant.code}
                <span className="font-mono text-xs">({me.tenant.code})</span>
              </span>
            ) : (
              <span>当前账号未绑定租户，无法访问租户计划数据。</span>
            )}
            {me?.roles?.length ? (
              <span className="text-xs">角色：{me.roles.join(' / ')}</span>
            ) : null}
          </p>
        </div>
        <div className="flex shrink-0 flex-wrap items-center gap-2">
          {canCreatePlan ? (
            <Link
              to="/plans/new"
              className="inline-flex h-10 items-center justify-center gap-2 rounded-md bg-primary px-4 text-sm font-medium text-primary-foreground shadow-sm transition-colors hover:bg-primary/90"
            >
              <Plus className="h-4 w-4" aria-hidden />
              新建飞行计划
            </Link>
          ) : null}
          {canReadPlans ? (
            <Link
              to="/plans"
              className="inline-flex h-10 items-center justify-center gap-2 rounded-md border border-input bg-card px-4 text-sm font-medium transition-colors hover:bg-secondary"
            >
              <ListChecks className="h-4 w-4" aria-hidden />
              计划库
            </Link>
          ) : null}
        </div>
      </section>

      <div className="grid w-full gap-3 sm:grid-cols-2 xl:grid-cols-3">
        <Card className="shadow-sm">
          <CardContent className="p-4">
            <div className="flex items-center justify-between gap-2 text-xs text-muted-foreground">
              <span className="inline-flex items-center gap-1.5">
                <Gauge className="h-4 w-4" aria-hidden />
                本月计算用量
                {usage?.period ? <span className="font-mono text-[11px]">({usage.period})</span> : null}
              </span>
              {warningOrDanger(tone) ? (
                <span
                  className={cn(
                    'text-[11px] font-semibold',
                    tone === 'danger' ? 'text-destructive' : 'text-warning',
                  )}
                >
                  {tone === 'danger' ? '已用尽' : `已使用 ${percent}%`}
                </span>
              ) : null}
            </div>
            {summaryQuery.isLoading ? (
              <Loader2 className="mt-3 h-5 w-5 animate-spin text-muted-foreground" aria-hidden />
            ) : summaryQuery.isError ? (
              <p className="mt-2 text-2xl font-semibold">—</p>
            ) : (
              <>
                <p className="mt-2 text-2xl font-semibold tabular-nums tracking-tight">
                  {used.toLocaleString('en-US')}
                  <span className="text-base font-normal text-muted-foreground">
                    {' '}
                    / {quota.toLocaleString('en-US')} 次
                  </span>
                </p>
                <div
                  role="progressbar"
                  aria-label="本月计算配额使用进度"
                  aria-valuemin={0}
                  aria-valuemax={quota}
                  aria-valuenow={Math.min(used, quota)}
                  className="mt-3 h-2 w-full overflow-hidden rounded-full bg-secondary"
                >
                  <div
                    className={cn(
                      'h-full rounded-full transition-all',
                      tone === 'danger'
                        ? 'bg-destructive'
                        : tone === 'warning'
                          ? 'bg-warning'
                          : 'bg-primary',
                    )}
                    style={{ width: `${percent}%` }}
                  />
                </div>
                <p className="mt-2 text-xs text-muted-foreground">
                  剩余 {Math.max(0, usage?.remaining ?? quota - used).toLocaleString('en-US')} 次
                  {canReadSubscription ? (
                    <Link
                      to="/subscription"
                      className="ml-2 inline-flex items-center gap-1 font-medium text-foreground hover:underline"
                    >
                      查看用量明细
                      <ArrowRight className="h-3 w-3" aria-hidden />
                    </Link>
                  ) : null}
                </p>
              </>
            )}
          </CardContent>
        </Card>

        <Link
          to="/plans?status=DRAFT"
          className="group rounded-lg border border-border bg-card p-4 shadow-sm transition-colors hover:border-ring/60 hover:bg-secondary/30"
        >
          <div className="flex items-center justify-between gap-2 text-xs text-muted-foreground">
            <span>草稿</span>
            <FileEdit className="h-4 w-4 text-muted-foreground" aria-hidden />
          </div>
          <p className="mt-2 text-2xl font-semibold tabular-nums tracking-tight">
            {summaryQuery.isLoading ? (
              <Loader2 className="h-5 w-5 animate-spin text-muted-foreground" aria-hidden />
            ) : summaryQuery.isError ? (
              '—'
            ) : (
              draftCount.toLocaleString('en-US')
            )}
          </p>
          <p className="mt-2 text-xs text-muted-foreground">待完善的飞行计划</p>
        </Link>

        <Link
          to="/plans?status=CALCULATED"
          className="group rounded-lg border border-border bg-card p-4 shadow-sm transition-colors hover:border-ring/60 hover:bg-secondary/30"
        >
          <div className="flex items-center justify-between gap-2 text-xs text-muted-foreground">
            <span>已计算</span>
            <CheckCircle2 className="h-4 w-4 text-success" aria-hidden />
          </div>
          <p className="mt-2 text-2xl font-semibold tabular-nums tracking-tight">
            {summaryQuery.isLoading ? (
              <Loader2 className="h-5 w-5 animate-spin text-muted-foreground" aria-hidden />
            ) : summaryQuery.isError ? (
              '—'
            ) : (
              calculatedCount.toLocaleString('en-US')
            )}
          </p>
          <p className="mt-2 text-xs text-muted-foreground">已生成结果与版本快照</p>
        </Link>
      </div>

      <div className="w-full space-y-5">
        <Card className="w-full">
          <CardHeader className="p-5 pb-3">
            <CardTitle className="text-base">快捷操作</CardTitle>
            <CardDescription className="text-xs">常用入口</CardDescription>
          </CardHeader>
          <CardContent className="grid gap-3 p-5 pt-0 sm:grid-cols-2 xl:grid-cols-3">
            {canCreatePlan ? (
              <Link
                to="/plans/new"
                className="flex items-center gap-3 rounded-md border border-border px-3 py-3 text-sm transition-colors hover:bg-secondary/50"
              >
                <span className="flex h-8 w-8 shrink-0 items-center justify-center rounded-md bg-primary text-primary-foreground">
                  <Plus className="h-4 w-4" aria-hidden />
                </span>
                <span className="min-w-0 flex-1">
                  <span className="block font-medium">新建飞行计划</span>
                  <span className="block truncate text-xs text-muted-foreground">
                    五步向导生成并预览计算
                  </span>
                </span>
                <ArrowRight className="h-4 w-4 shrink-0 text-muted-foreground" aria-hidden />
              </Link>
            ) : null}
            {canReadPlans ? (
              <Link
                to="/plans"
                className="flex items-center gap-3 rounded-md border border-border px-3 py-3 text-sm transition-colors hover:bg-secondary/50"
              >
                <span className="flex h-8 w-8 shrink-0 items-center justify-center rounded-md bg-secondary text-secondary-foreground">
                  <ListChecks className="h-4 w-4" aria-hidden />
                </span>
                <span className="min-w-0 flex-1">
                  <span className="block font-medium">计划库</span>
                  <span className="block truncate text-xs text-muted-foreground">
                    筛选、重算、复制与导出 OFP
                  </span>
                </span>
                <ArrowRight className="h-4 w-4 shrink-0 text-muted-foreground" aria-hidden />
              </Link>
            ) : null}
            {canReadFleet ? (
              <Link
                to="/fleet"
                className="flex items-center gap-3 rounded-md border border-border px-3 py-3 text-sm transition-colors hover:bg-secondary/50"
              >
                <span className="flex h-8 w-8 shrink-0 items-center justify-center rounded-md bg-secondary text-secondary-foreground">
                  <Plane className="h-4 w-4" aria-hidden />
                </span>
                <span className="min-w-0 flex-1">
                  <span className="block font-medium">机队与性能</span>
                  <span className="block truncate text-xs text-muted-foreground">
                    管理机号、查看机型与燃油政策
                  </span>
                </span>
                <ArrowRight className="h-4 w-4 shrink-0 text-muted-foreground" aria-hidden />
              </Link>
            ) : null}
            {canReadNavdata ? (
              <Link
                to="/navdata"
                className="flex items-center gap-3 rounded-md border border-border px-3 py-3 text-sm transition-colors hover:bg-secondary/50"
              >
                <span className="flex h-8 w-8 shrink-0 items-center justify-center rounded-md bg-secondary text-secondary-foreground">
                  <Database className="h-4 w-4" aria-hidden />
                </span>
                <span className="min-w-0 flex-1">
                  <span className="block font-medium">基础数据</span>
                  <span className="block truncate text-xs text-muted-foreground">
                    AIRAC 周期、机场、航路与机型政策
                  </span>
                </span>
                <ArrowRight className="h-4 w-4 shrink-0 text-muted-foreground" aria-hidden />
              </Link>
            ) : null}
            {canReadTeam ? (
              <Link
                to="/team"
                className="flex items-center gap-3 rounded-md border border-border px-3 py-3 text-sm transition-colors hover:bg-secondary/50"
              >
                <span className="flex h-8 w-8 shrink-0 items-center justify-center rounded-md bg-secondary text-secondary-foreground">
                  <Users className="h-4 w-4" aria-hidden />
                </span>
                <span className="min-w-0 flex-1">
                  <span className="block font-medium">团队与权限</span>
                  <span className="block truncate text-xs text-muted-foreground">
                    添加成员、调整角色与启停账号
                  </span>
                </span>
                <ArrowRight className="h-4 w-4 shrink-0 text-muted-foreground" aria-hidden />
              </Link>
            ) : null}
            {canReadSubscription ? (
              <Link
                to="/subscription"
                className="flex items-center gap-3 rounded-md border border-border px-3 py-3 text-sm transition-colors hover:bg-secondary/50"
              >
                <span className="flex h-8 w-8 shrink-0 items-center justify-center rounded-md bg-secondary text-secondary-foreground">
                  <CreditCard className="h-4 w-4" aria-hidden />
                </span>
                <span className="min-w-0 flex-1">
                  <span className="block font-medium">订阅与用量</span>
                  <span className="block truncate text-xs text-muted-foreground">
                    查看套餐、周期与配额扣减记录
                  </span>
                </span>
                <ArrowRight className="h-4 w-4 shrink-0 text-muted-foreground" aria-hidden />
              </Link>
            ) : null}
          </CardContent>
        </Card>

        <Card className="min-w-0">
          <CardHeader className="flex-row items-center justify-between space-y-0 p-5 pb-3">
            <div>
              <CardTitle className="text-base">最近计划</CardTitle>
              <CardDescription className="mt-1 text-xs">最近创建的 5 条飞行计划</CardDescription>
            </div>
            <div className="flex items-center gap-2">
              {summaryQuery.isFetching && !summaryQuery.isLoading ? (
                <Loader2 className="h-3.5 w-3.5 animate-spin text-muted-foreground" aria-hidden />
              ) : null}
              {canReadPlans ? (
                <Link
                  to="/plans"
                  className="inline-flex items-center gap-1 text-xs font-medium text-muted-foreground hover:text-foreground"
                >
                  查看全部
                  <ArrowRight className="h-3.5 w-3.5" aria-hidden />
                </Link>
              ) : null}
            </div>
          </CardHeader>
          <CardContent className="p-0">
            {!canReadPlans ? (
              <div className="px-5 pb-5 text-sm text-muted-foreground">
                当前账号无飞行计划查看权限，请联系租户管理员分配角色。
              </div>
            ) : summaryQuery.isLoading ? (
              <div className="space-y-2 px-5 pb-5">
                {Array.from({ length: 4 }).map((_, index) => (
                  <div key={index} className="h-11 animate-pulse rounded-md bg-secondary/60" />
                ))}
              </div>
            ) : summaryQuery.isError ? (
              <div className="flex flex-col items-start gap-3 px-5 pb-5">
                <p className="text-sm text-destructive">
                  {resolveApiError(summaryQuery.error, '加载工作台数据失败')}
                </p>
                <Button variant="outline" size="sm" onClick={() => void summaryQuery.refetch()}>
                  <RefreshCw className="h-3.5 w-3.5" aria-hidden />
                  重试
                </Button>
              </div>
            ) : recentPlans.length > 0 ? (
              <div className="w-full overflow-x-auto">
                <table className="w-full min-w-[820px] text-sm">
                  <thead className="bg-secondary/50 text-left text-xs text-muted-foreground">
                    <tr>
                      <th className="whitespace-nowrap px-5 py-2.5 font-medium">计划号</th>
                      <th className="whitespace-nowrap px-4 py-2.5 font-medium">航线</th>
                      <th className="whitespace-nowrap px-4 py-2.5 font-medium">ETD（{tzLabel}）</th>
                      <th className="whitespace-nowrap px-4 py-2.5 font-medium">状态</th>
                      <th className="whitespace-nowrap px-4 py-2.5 font-medium">创建时间</th>
                      <th className="whitespace-nowrap px-5 py-2.5 text-right font-medium">操作</th>
                    </tr>
                  </thead>
                  <tbody>
                    {recentPlans.map((plan) => (
                      <tr key={plan.id} className="border-t border-border/70 hover:bg-secondary/20">
                        <td className="whitespace-nowrap px-5 py-3">
                          <Link
                            to={`/plans/${plan.id}`}
                            className="font-mono text-xs font-semibold hover:text-accent-foreground hover:underline"
                          >
                            {plan.planNo}
                          </Link>
                        </td>
                        <td className="whitespace-nowrap px-4 py-3">
                          <span className="inline-flex items-center gap-1.5 font-medium">
                            {plan.origin}
                            <PlaneTakeoff className="h-3.5 w-3.5 text-muted-foreground" aria-hidden />
                            {plan.destination}
                          </span>
                        </td>
                        <td className="whitespace-nowrap px-4 py-3 text-xs tabular-nums text-muted-foreground">
                          {formatUtc(plan.etdUtc)}
                        </td>
                        <td className="px-4 py-3">
                          <PlanStatusBadge status={plan.status} />
                        </td>
                        <td className="whitespace-nowrap px-4 py-3 text-xs tabular-nums text-muted-foreground">
                          {formatUtc(plan.createdAt)}
                        </td>
                        <td className="whitespace-nowrap px-5 py-3 text-right">
                          <Link
                            to={`/plans/${plan.id}`}
                            className="inline-flex items-center gap-1 whitespace-nowrap text-xs font-medium text-muted-foreground hover:text-foreground"
                          >
                            查看
                            <ArrowRight className="h-3.5 w-3.5" aria-hidden />
                          </Link>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            ) : (
              <div className="flex flex-col items-center gap-3 px-5 py-10 text-center">
                <CalendarClock className="h-8 w-8 text-muted-foreground/60" aria-hidden />
                <div>
                  <p className="text-sm font-medium">还没有飞行计划</p>
                  <p className="mt-1 text-xs text-muted-foreground">
                    创建第一个飞行计划，预览航路、燃油与重量结果。
                  </p>
                </div>
                {canCreatePlan ? (
                  <Link
                    to="/plans/new"
                    className="inline-flex h-9 items-center justify-center gap-2 rounded-md bg-primary px-4 text-sm font-medium text-primary-foreground transition-colors hover:bg-primary/90"
                  >
                    <Plus className="h-4 w-4" aria-hidden />
                    新建飞行计划
                  </Link>
                ) : null}
              </div>
            )}
          </CardContent>
        </Card>
      </div>
    </div>
  );
}

function warningOrDanger(tone: 'normal' | 'warning' | 'danger'): boolean {
  return tone === 'warning' || tone === 'danger';
}
