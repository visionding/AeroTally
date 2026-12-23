import { Link } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import {
  ArrowRight,
  Building2,
  CalendarClock,
  CheckCircle2,
  Database,
  FileEdit,
  ListChecks,
  Loader2,
  Plane,
  PlaneTakeoff,
  Plus,
  RefreshCw,
  ShieldAlert,
  Archive,
} from 'lucide-react';
import { listFlightPlans, type flightplanModels } from '@aerotally/api-client';
import { Alert } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { PlanStatusBadge } from '@/components/StatusBadge';
import { resolveApiError } from '@/lib/api-error';
import { formatUtc } from '@/lib/format';
import { usePermission } from '@/lib/permissions';
import { useAuthStore } from '@/store/auth';

interface WorkspaceOverview {
  recent: flightplanModels.FlightPlanListItem[];
  total: number;
  draft: number;
  calculated: number;
  archived: number;
}

async function fetchOverview(): Promise<WorkspaceOverview> {
  const [recentRes, totalRes, draftRes, calculatedRes, archivedRes] = await Promise.all([
    listFlightPlans({ page: 1, size: 5, sort: 'createdAtDesc', status: 'ALL' }),
    listFlightPlans({ page: 1, size: 1, status: 'ALL' }),
    listFlightPlans({ page: 1, size: 1, status: 'DRAFT' }),
    listFlightPlans({ page: 1, size: 1, status: 'CALCULATED' }),
    listFlightPlans({ page: 1, size: 1, status: 'ARCHIVED' }),
  ]);
  return {
    recent: recentRes.data?.items ?? [],
    total: totalRes.data?.total ?? 0,
    draft: draftRes.data?.total ?? 0,
    calculated: calculatedRes.data?.total ?? 0,
    archived: archivedRes.data?.total ?? 0,
  };
}

export function WorkspacePage(): JSX.Element {
  const me = useAuthStore((state) => state.me);
  const canReadPlans = usePermission('flightplan:read');
  const canCreatePlan = usePermission('flightplan:create');
  const canReadFleet = usePermission('fleet:read');
  const canReadNavdata = usePermission('navdata:read');

  const overviewQuery = useQuery({
    queryKey: ['workspace', 'overview'],
    queryFn: fetchOverview,
    enabled: canReadPlans,
  });
  const overview = overviewQuery.data;
  const displayName = me?.user.displayName || me?.user.email || '用户';

  const statCards = [
    {
      label: '全部计划',
      value: overview?.total,
      icon: ListChecks,
      to: '/plans',
      tone: 'text-foreground',
    },
    {
      label: '草稿',
      value: overview?.draft,
      icon: FileEdit,
      to: '/plans?status=DRAFT',
      tone: 'text-muted-foreground',
    },
    {
      label: '已计算',
      value: overview?.calculated,
      icon: CheckCircle2,
      to: '/plans?status=CALCULATED',
      tone: 'text-success',
    },
    {
      label: '已归档',
      value: overview?.archived,
      icon: Archive,
      to: '/plans?status=ARCHIVED',
      tone: 'text-muted-foreground',
    },
  ];

  return (
    <div className="w-full space-y-5">
      <Alert variant="warning" className="flex items-start gap-2">
        <ShieldAlert className="mt-0.5 h-4 w-4 shrink-0 text-warning" aria-hidden />
        <span>
          当前为演示环境（DEMO_DATA_NOT_FOR_DISPATCH），所有数据均为虚构演示数据，不作为实际飞行或签派依据。
        </span>
      </Alert>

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

      {canReadPlans ? (
        <div className="grid w-full grid-cols-2 gap-3 xl:grid-cols-4">
          {statCards.map(({ label, value, icon: Icon, to, tone }) => (
            <Link
              key={label}
              to={to}
              className="group rounded-lg border border-border bg-card p-4 shadow-sm transition-colors hover:border-ring/60 hover:bg-secondary/30"
            >
              <div className="flex items-center justify-between gap-2 text-xs text-muted-foreground">
                <span>{label}</span>
                <Icon className={`h-4 w-4 ${tone}`} aria-hidden />
              </div>
              <p className="mt-2 text-2xl font-semibold tabular-nums tracking-tight">
                {overviewQuery.isLoading ? (
                  <Loader2 className="h-5 w-5 animate-spin text-muted-foreground" aria-hidden />
                ) : overviewQuery.isError ? (
                  '—'
                ) : (
                  (value ?? 0).toLocaleString('en-US')
                )}
              </p>
            </Link>
          ))}
        </div>
      ) : null}

      <div className="w-full space-y-5">
        <Card className="w-full">
          <CardHeader className="p-5 pb-3">
            <CardTitle className="text-base">快捷操作</CardTitle>
            <CardDescription className="text-xs">常用入口</CardDescription>
          </CardHeader>
          <CardContent className="grid gap-3 p-5 pt-0 sm:grid-cols-2 xl:grid-cols-4">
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
                    AIRAC 周期、机场、机型与燃油政策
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
            {canReadPlans ? (
              <Link
                to="/plans"
                className="inline-flex items-center gap-1 text-xs font-medium text-muted-foreground hover:text-foreground"
              >
                查看全部
                <ArrowRight className="h-3.5 w-3.5" aria-hidden />
              </Link>
            ) : null}
          </CardHeader>
          <CardContent className="p-0">
            {!canReadPlans ? (
              <div className="px-5 pb-5 text-sm text-muted-foreground">
                当前账号无飞行计划查看权限，请联系租户管理员分配角色。
              </div>
            ) : overviewQuery.isLoading ? (
              <div className="space-y-2 px-5 pb-5">
                {Array.from({ length: 4 }).map((_, index) => (
                  <div key={index} className="h-11 animate-pulse rounded-md bg-secondary/60" />
                ))}
              </div>
            ) : overviewQuery.isError ? (
              <div className="flex flex-col items-start gap-3 px-5 pb-5">
                <p className="text-sm text-destructive">
                  {resolveApiError(overviewQuery.error, '加载工作台数据失败')}
                </p>
                <Button
                  variant="outline"
                  size="sm"
                  onClick={() => void overviewQuery.refetch()}
                >
                  <RefreshCw className="h-3.5 w-3.5" aria-hidden />
                  重试
                </Button>
              </div>
            ) : overview && overview.recent.length > 0 ? (
              <div className="w-full overflow-x-auto">
                <table className="w-full min-w-[820px] text-sm">
                  <thead className="bg-secondary/50 text-left text-xs text-muted-foreground">
                    <tr>
                      <th className="whitespace-nowrap px-5 py-2.5 font-medium">计划号</th>
                      <th className="whitespace-nowrap px-4 py-2.5 font-medium">航线</th>
                      <th className="whitespace-nowrap px-4 py-2.5 font-medium">ETD（UTC）</th>
                      <th className="whitespace-nowrap px-4 py-2.5 font-medium">状态</th>
                      <th className="whitespace-nowrap px-4 py-2.5 font-medium">创建时间</th>
                      <th className="whitespace-nowrap px-5 py-2.5 text-right font-medium">操作</th>
                    </tr>
                  </thead>
                  <tbody>
                    {overview.recent.map((plan) => (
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
