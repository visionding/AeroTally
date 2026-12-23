import { useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { Building2, LogOut, Plane, ShieldAlert, UserRound } from 'lucide-react';
import { Alert } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { useAuthStore } from '@/store/auth';

export function WorkspacePage(): JSX.Element {
  const navigate = useNavigate();
  const me = useAuthStore((state) => state.me);
  const signOut = useAuthStore((state) => state.signOut);
  const [signingOut, setSigningOut] = useState(false);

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
    <div className="flex min-h-screen flex-col bg-background">
      <header className="border-b border-border bg-card">
        <div className="mx-auto flex h-16 max-w-6xl items-center justify-between gap-4 px-4 sm:px-6">
          <div className="flex items-center gap-3">
            <span className="flex h-9 w-9 items-center justify-center rounded-lg bg-primary text-primary-foreground">
              <Plane className="h-5 w-5" aria-hidden />
            </span>
            <div className="leading-tight">
              <p className="text-sm font-semibold tracking-tight">航筹 AeroTally</p>
              <p className="text-xs text-muted-foreground">云服务工作台</p>
            </div>
          </div>

          <div className="flex items-center gap-3">
            {me?.tenant ? (
              <span className="hidden items-center gap-1.5 rounded-full bg-secondary px-3 py-1 text-xs text-secondary-foreground sm:inline-flex">
                <Building2 className="h-3.5 w-3.5" aria-hidden />
                {me.tenant.name || me.tenant.code}
              </span>
            ) : null}
            <span className="hidden items-center gap-1.5 text-sm text-muted-foreground sm:inline-flex">
              <UserRound className="h-4 w-4" aria-hidden />
              {me?.user.displayName || me?.user.email || '未登录'}
            </span>
            <Button
              variant="outline"
              size="sm"
              disabled={signingOut}
              onClick={() => void onSignOut()}
            >
              <LogOut className="h-4 w-4" aria-hidden />
              {signingOut ? '退出中…' : '退出登录'}
            </Button>
          </div>
        </div>
      </header>

      <main className="mx-auto w-full max-w-6xl flex-1 space-y-6 px-4 py-8 sm:px-6">
        <Alert variant="warning" className="flex items-start gap-2">
          <ShieldAlert className="mt-0.5 h-4 w-4 shrink-0 text-warning" aria-hidden />
          <span>
            当前为演示环境（DEMO_DATA_NOT_FOR_DISPATCH），所有数据均为虚构演示数据，不作为实际飞行或签派依据。
          </span>
        </Alert>

        <div className="grid gap-6 md:grid-cols-[1.4fr_1fr]">
          <Card>
            <CardHeader>
              <CardTitle>工作台（M1 骨架）</CardTitle>
              <CardDescription>认证会话已打通，业务工作区将在后续里程碑中实现。</CardDescription>
            </CardHeader>
            <CardContent className="space-y-4 text-sm text-muted-foreground">
              <p>
                当前已接入登录、多租户选择、静默刷新与退出登录流程。后续里程碑将在此接入计划列表、航路与燃油计算、签派
                协同等功能。
              </p>
              <div className="grid gap-3 sm:grid-cols-3">
                {['计划工作台', '航路与燃油', '签派协同'].map((item) => (
                  <div
                    key={item}
                    className="rounded-md border border-dashed border-border bg-secondary/40 px-3 py-4 text-center text-xs text-muted-foreground"
                  >
                    {item}
                    <span className="mt-1 block text-[11px] text-muted-foreground/70">
                      即将上线
                    </span>
                  </div>
                ))}
              </div>
            </CardContent>
          </Card>

          <Card>
            <CardHeader>
              <CardTitle>当前会话</CardTitle>
              <CardDescription>来自 /api/v1/me 的用户与租户信息。</CardDescription>
            </CardHeader>
            <CardContent className="space-y-3 text-sm">
              <div className="flex items-center justify-between gap-4">
                <span className="text-muted-foreground">用户</span>
                <span className="font-medium">{me?.user.displayName || me?.user.email || '—'}</span>
              </div>
              <div className="flex items-center justify-between gap-4">
                <span className="text-muted-foreground">邮箱</span>
                <span className="font-medium">{me?.user.email ?? '—'}</span>
              </div>
              <div className="flex items-center justify-between gap-4">
                <span className="text-muted-foreground">租户</span>
                <span className="font-medium">
                  {me?.tenant ? `${me.tenant.name || me.tenant.code} (${me.tenant.code})` : '—'}
                </span>
              </div>
              <div className="flex items-start justify-between gap-4">
                <span className="text-muted-foreground">角色</span>
                <span className="flex flex-wrap justify-end gap-1.5">
                  {me?.roles?.length
                    ? me.roles.map((role) => (
                        <span
                          key={role}
                          className="rounded-full bg-secondary px-2 py-0.5 text-xs text-secondary-foreground"
                        >
                          {role}
                        </span>
                      ))
                    : '—'}
                </span>
              </div>
            </CardContent>
          </Card>
        </div>
      </main>
    </div>
  );
}
