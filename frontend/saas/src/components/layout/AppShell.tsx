import { useState } from 'react';
import { Link, NavLink, Outlet, useLocation, useNavigate } from 'react-router-dom';
import {
  Building2,
  Clock,
  Code2,
  CreditCard,
  Database,
  LayoutDashboard,
  ListChecks,
  Loader2,
  LogOut,
  Plane,
  PlaneTakeoff,
  Plus,
  UserRound,
  Users,
} from 'lucide-react';
import { GlobalSearch } from '@/components/layout/GlobalSearch';
import { NotificationBell } from '@/components/layout/NotificationBell';
import { Button } from '@/components/ui/button';
import { usePermission } from '@/lib/permissions';
import { cn } from '@/lib/utils';
import { useAuthStore } from '@/store/auth';
import { useTimeZoneLabel, useTimeZoneStore } from '@/store/timezone';

const PAGE_TITLES: Array<{ match: (pathname: string) => boolean; title: string }> = [
  { match: (pathname) => pathname === '/workspace', title: '工作台' },
  { match: (pathname) => pathname === '/plans/compare', title: '计划对比' },
  { match: (pathname) => pathname === '/plans/batch', title: '批量计算' },
  { match: (pathname) => pathname === '/plans/new', title: '新建飞行计划' },
  { match: (pathname) => /^\/plans\/[^/]+\/edit$/.test(pathname), title: '编辑草稿' },
  { match: (pathname) => pathname === '/plans', title: '计划库' },
  { match: (pathname) => /^\/plans\/[^/]+$/.test(pathname), title: '计划详情' },
  { match: (pathname) => pathname === '/fleet', title: '机队与性能' },
  { match: (pathname) => pathname === '/navdata', title: '基础数据' },
  { match: (pathname) => pathname === '/team', title: '团队与权限' },
  { match: (pathname) => pathname === '/subscription', title: '订阅与用量' },
  { match: (pathname) => pathname === '/developer', title: '开发者' },
];

function pageTitle(pathname: string): string {
  return PAGE_TITLES.find((item) => item.match(pathname))?.title ?? '航筹 AeroTally';
}

export function AppShell(): JSX.Element {
  const location = useLocation();
  const navigate = useNavigate();
  const me = useAuthStore((state) => state.me);
  const signOut = useAuthStore((state) => state.signOut);
  const toggleTimeZone = useTimeZoneStore((state) => state.toggle);
  const tzLabel = useTimeZoneLabel();
  const [signingOut, setSigningOut] = useState(false);
  const canReadPlans = usePermission('flightplan:read');
  const canCreatePlan = usePermission('flightplan:create');
  const canReadFleet = usePermission('fleet:read');
  const canReadNavdata = usePermission('navdata:read');
  const canReadTeam = usePermission('team:read');
  const canReadSubscription = usePermission('subscription:read');
  const canManageDeveloper = usePermission('developer:manage');
  const pathname = location.pathname;
  const plansActive =
    pathname === '/plans' ||
    (/^\/plans\/.+/.test(pathname) &&
      pathname !== '/plans/new' &&
      !/^\/plans\/[^/]+\/edit$/.test(pathname));

  const onSignOut = async () => {
    setSigningOut(true);
    try {
      await signOut();
      navigate('/login', { replace: true });
    } finally {
      setSigningOut(false);
    }
  };

  return (
    <div className="flex min-h-screen w-full max-w-none bg-background">
      <aside className="hidden w-60 shrink-0 flex-col border-r border-border bg-ink text-slate-100 md:flex">
        <div className="flex h-16 items-center gap-3 border-b border-white/10 px-5">
          <span className="flex h-9 w-9 items-center justify-center rounded-lg bg-sky text-ink">
            <Plane className="h-5 w-5" aria-hidden />
          </span>
          <div className="leading-tight">
            <p className="text-sm font-semibold tracking-tight">航筹 AeroTally</p>
            <p className="text-[11px] uppercase tracking-[0.18em] text-slate-400">Cloud Service</p>
          </div>
        </div>

        <div className="flex-1 space-y-1 px-3 py-4">
          <NavLink
            to="/workspace"
            className={({ isActive }) =>
              cn(
                'flex items-center gap-2.5 rounded-md px-3 py-2 text-sm transition-colors',
                isActive
                  ? 'bg-white/10 font-medium text-white'
                  : 'text-slate-300 hover:bg-white/5 hover:text-white',
              )
            }
          >
            <LayoutDashboard className="h-4 w-4" aria-hidden />
            工作台
          </NavLink>

          {canReadPlans ? (
            <Link
              to="/plans"
              className={cn(
                'flex items-center gap-2.5 rounded-md px-3 py-2 text-sm transition-colors',
                plansActive
                  ? 'bg-white/10 font-medium text-white'
                  : 'text-slate-300 hover:bg-white/5 hover:text-white',
              )}
            >
              <ListChecks className="h-4 w-4" aria-hidden />
              计划库
            </Link>
          ) : null}

          {canCreatePlan ? (
            <Link
              to="/plans/new"
              className={cn(
                'mt-3 flex items-center justify-center gap-2 rounded-md bg-sky px-3 py-2 text-sm font-medium text-ink transition-colors hover:bg-sky/90',
                pathname === '/plans/new' && 'ring-2 ring-white/40',
              )}
            >
              <Plus className="h-4 w-4" aria-hidden />
              新建飞行计划
            </Link>
          ) : null}

          {canReadFleet ? (
            <NavLink
              to="/fleet"
              className={({ isActive }) =>
                cn(
                  'mt-2 flex items-center gap-2.5 rounded-md px-3 py-2 text-sm transition-colors',
                  isActive
                    ? 'bg-white/10 font-medium text-white'
                    : 'text-slate-300 hover:bg-white/5 hover:text-white',
                )
              }
            >
              <PlaneTakeoff className="h-4 w-4" aria-hidden />
              机队与性能
            </NavLink>
          ) : null}

          {canReadNavdata ? (
            <NavLink
              to="/navdata"
              className={({ isActive }) =>
                cn(
                  'mt-2 flex items-center gap-2.5 rounded-md px-3 py-2 text-sm transition-colors',
                  isActive
                    ? 'bg-white/10 font-medium text-white'
                    : 'text-slate-300 hover:bg-white/5 hover:text-white',
                )
              }
            >
              <Database className="h-4 w-4" aria-hidden />
              基础数据
            </NavLink>
          ) : null}

          {canReadTeam || canReadSubscription || canManageDeveloper ? (
            <div className="my-3 border-t border-white/10 pt-3" />
          ) : null}

          {canReadTeam ? (
            <NavLink
              to="/team"
              className={({ isActive }) =>
                cn(
                  'flex items-center gap-2.5 rounded-md px-3 py-2 text-sm transition-colors',
                  isActive
                    ? 'bg-white/10 font-medium text-white'
                    : 'text-slate-300 hover:bg-white/5 hover:text-white',
                )
              }
            >
              <Users className="h-4 w-4" aria-hidden />
              团队与权限
            </NavLink>
          ) : null}

          {canReadSubscription ? (
            <NavLink
              to="/subscription"
              className={({ isActive }) =>
                cn(
                  'flex items-center gap-2.5 rounded-md px-3 py-2 text-sm transition-colors',
                  isActive
                    ? 'bg-white/10 font-medium text-white'
                    : 'text-slate-300 hover:bg-white/5 hover:text-white',
                )
              }
            >
              <CreditCard className="h-4 w-4" aria-hidden />
              订阅与用量
            </NavLink>
          ) : null}

          {canManageDeveloper ? (
            <NavLink
              to="/developer"
              className={({ isActive }) =>
                cn(
                  'flex items-center gap-2.5 rounded-md px-3 py-2 text-sm transition-colors',
                  isActive
                    ? 'bg-white/10 font-medium text-white'
                    : 'text-slate-300 hover:bg-white/5 hover:text-white',
                )
              }
            >
              <Code2 className="h-4 w-4" aria-hidden />
              开发者
            </NavLink>
          ) : null}
        </div>

        <div className="border-t border-white/10 px-5 py-4">
          <p className="text-[11px] leading-relaxed text-slate-400">
            演示环境 · 所有数据为虚构演示数据，不作为实际飞行或签派依据。
          </p>
        </div>
      </aside>

      <div className="flex min-w-0 flex-1 flex-col">
        <header className="sticky top-0 z-30 flex h-16 w-full shrink-0 items-center justify-between gap-4 border-b border-border bg-card/95 px-4 backdrop-blur sm:px-6 lg:px-8">
          <div className="flex min-w-0 items-center gap-3">
            <Link to="/workspace" className="flex items-center gap-2 md:hidden">
              <span className="flex h-8 w-8 items-center justify-center rounded-lg bg-primary text-primary-foreground">
                <Plane className="h-4 w-4" aria-hidden />
              </span>
            </Link>
            <div className="min-w-0">
              <p className="truncate text-base font-semibold tracking-tight">{pageTitle(pathname)}</p>
              <p className="hidden text-xs text-muted-foreground sm:block">
                演示数据 · DEMO_DATA_NOT_FOR_DISPATCH
              </p>
            </div>
          </div>

          <div className="flex shrink-0 items-center gap-2 sm:gap-3">
            <GlobalSearch />
            <Button
              variant="outline"
              size="sm"
              onClick={toggleTimeZone}
              title="切换时间显示（UTC / 本地时间）"
              aria-label={`切换时间显示，当前：${tzLabel}`}
            >
              <Clock className="h-4 w-4" aria-hidden />
              {tzLabel}
            </Button>
            <NotificationBell />
            {me?.tenant ? (
              <span className="hidden items-center gap-1.5 rounded-full bg-secondary px-3 py-1 text-xs text-secondary-foreground lg:inline-flex">
                <Building2 className="h-3.5 w-3.5" aria-hidden />
                {me.tenant.name || me.tenant.code}
              </span>
            ) : null}
            <span className="hidden items-center gap-1.5 text-sm text-muted-foreground sm:inline-flex">
              <UserRound className="h-4 w-4" aria-hidden />
              {me?.user.displayName || me?.user.email || '未登录'}
            </span>
            <Button variant="outline" size="sm" disabled={signingOut} onClick={() => void onSignOut()}>
              {signingOut ? (
                <Loader2 className="h-4 w-4 animate-spin" aria-hidden />
              ) : (
                <LogOut className="h-4 w-4" aria-hidden />
              )}
              {signingOut ? '退出中…' : '退出登录'}
            </Button>
          </div>
        </header>

        <main className="w-full max-w-none flex-1 px-4 py-5 sm:px-6 lg:px-8">
          <Outlet />
        </main>
      </div>
    </div>
  );
}
