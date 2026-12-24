import { useState } from 'react';
import { useForm } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
import { useMutation, useQuery } from '@tanstack/react-query';
import { useNavigate, useSearchParams } from 'react-router-dom';
import { toast } from 'sonner';
import {
  ArrowLeft,
  ArrowRight,
  Building2,
  Gauge,
  KeyRound,
  Loader2,
  Lock,
  Mail,
  Plane,
  Route,
  ShieldCheck,
} from 'lucide-react';
import {
  listSsoProviders,
  login as loginRequest,
  selectTenant as selectTenantRequest,
  startSsoLogin,
  type LoginRequest,
  type TenantOption,
} from '@aerotally/api-client';
import { Alert } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { resolveApiError } from '@/lib/api-error';
import { useAuthStore } from '@/store/auth';
import { loginSchema, type LoginFormValues } from './login-schema';

const LAST_EMAIL_KEY = 'aerotally.saas.lastEmail';

const SSO_ERROR_MESSAGES: Record<string, string> = {
  UNAUTHORIZED: '单点登录未完成或身份校验失败，请重新登录',
  FORBIDDEN: '单点登录账号未开通或已停用，请联系管理员',
  TENANT_DISABLED: '单点登录账号的租户不可用，请联系管理员',
  SERVICE_UNAVAILABLE: '单点登录服务暂不可用，请稍后重试',
};

const FEATURES = [
  { icon: Route, title: '航路与燃油计算', description: '基于导航数据的航路规划、燃油与备降评估。' },
  { icon: Gauge, title: '多租户签派协作', description: '租户隔离、角色权限与审计留痕。' },
  { icon: ShieldCheck, title: '安全会话', description: '短期访问令牌、刷新令牌轮转与即时吊销。' },
];

export function LoginPage(): JSX.Element {
  const navigate = useNavigate();
  const [searchParams] = useSearchParams();
  const setSession = useAuthStore((state) => state.setSession);
  const [formError, setFormError] = useState<string | null>(() => {
    const code = searchParams.get('ssoError');
    return code ? (SSO_ERROR_MESSAGES[code] ?? '单点登录失败，请重试') : null;
  });
  const [selection, setSelection] = useState<{
    token: string;
    tenants: TenantOption[];
  } | null>(null);
  const [rememberEmail, setRememberEmail] = useState(() =>
    Boolean(localStorage.getItem(LAST_EMAIL_KEY)),
  );
  const [selectError, setSelectError] = useState<string | null>(null);
  const [selectingId, setSelectingId] = useState<string | null>(null);

  const storedEmail = localStorage.getItem(LAST_EMAIL_KEY) ?? '';
  const {
    register,
    handleSubmit,
    formState: { errors },
  } = useForm<LoginFormValues>({
    resolver: zodResolver(loginSchema),
    defaultValues: { email: storedEmail, password: '', tenantCode: '' },
  });

  const loginMutation = useMutation({
    mutationFn: (payload: LoginRequest) => loginRequest(payload),
  });

  const ssoProvidersQuery = useQuery({
    queryKey: ['sso', 'providers'],
    queryFn: async () => {
      const response = await listSsoProviders();
      return response.data?.providers ?? [];
    },
    retry: false,
    staleTime: 60_000,
  });

  const ssoStartMutation = useMutation({
    mutationFn: async (providerCode: string) => {
      const response = await startSsoLogin(providerCode);
      return response.data?.authorizationUrl ?? null;
    },
  });

  const onSsoLogin = async (providerCode: string) => {
    setFormError(null);
    setSelectError(null);
    try {
      const authorizationUrl = await ssoStartMutation.mutateAsync(providerCode);
      if (!authorizationUrl) {
        setFormError('单点登录响应缺少跳转地址，请稍后重试');
        return;
      }
      window.location.assign(authorizationUrl);
    } catch (error) {
      setFormError(resolveApiError(error, '单点登录暂不可用，请稍后重试'));
    }
  };

  const ssoProviders = ssoProvidersQuery.data ?? [];
  const ssoStartingCode = ssoStartMutation.isPending ? ssoStartMutation.variables : null;

  const selectMutation = useMutation({
    mutationFn: ({
      membershipId,
      selectionToken,
    }: {
      membershipId: string;
      selectionToken: string;
    }) =>
      selectTenantRequest(
        { membershipId },
        { headers: { Authorization: `Bearer ${selectionToken}` } },
      ),
  });

  const onSubmit = handleSubmit(async (values) => {
    setFormError(null);
    setSelectError(null);
    try {
      const result = await loginMutation.mutateAsync({
        email: values.email.trim(),
        password: values.password,
        tenantCode: values.tenantCode.trim() || undefined,
      });
      const loginResult = result.data;
      if (!loginResult) {
        setFormError('登录响应为空，请稍后重试');
        return;
      }

      if (rememberEmail) {
        localStorage.setItem(LAST_EMAIL_KEY, values.email.trim());
      } else {
        localStorage.removeItem(LAST_EMAIL_KEY);
      }

      if (loginResult.requiresTenantSelection) {
        if (!loginResult.selectionToken || !loginResult.tenants?.length) {
          setFormError('当前账号需要选择租户，但未返回可选租户列表');
          return;
        }
        setSelection({ token: loginResult.selectionToken, tenants: loginResult.tenants });
        return;
      }

      if (!loginResult.accessToken || !loginResult.me) {
        setFormError('登录响应缺少会话信息，请稍后重试');
        return;
      }

      setSession({ accessToken: loginResult.accessToken, me: loginResult.me });
      toast.success(`欢迎回来，${loginResult.me.user.displayName || loginResult.me.user.email}`);
      navigate('/workspace', { replace: true });
    } catch (error) {
      setFormError(resolveApiError(error, '登录失败，请检查账号、密码或租户代码'));
    }
  });

  const onSelectTenant = async (tenant: TenantOption) => {
    if (!selection) return;
    setSelectError(null);
    setSelectingId(tenant.membershipId);
    try {
      const result = await selectMutation.mutateAsync({
        membershipId: tenant.membershipId,
        selectionToken: selection.token,
      });
      const session = result.data;
      if (!session?.accessToken || !session.me) {
        setSelectError('租户选择响应缺少会话信息，请重新登录');
        return;
      }
      setSelection(null);
      setSession({ accessToken: session.accessToken, me: session.me });
      toast.success(`已进入 ${tenant.tenantName || tenant.tenantCode}`);
      navigate('/workspace', { replace: true });
    } catch (error) {
      const message = resolveApiError(error, '租户选择失败，请重新登录');
      setSelectError(message);
      if (message.includes('选择凭证已失效')) {
        setSelection(null);
        setFormError('选择凭证已失效，请重新登录');
      }
    } finally {
      setSelectingId(null);
    }
  };

  return (
    <div className="grid min-h-screen bg-background lg:grid-cols-[1.05fr_1fr]">
      <aside className="relative hidden overflow-hidden bg-ink text-slate-100 lg:flex lg:flex-col lg:justify-between lg:p-12">
        <div
          aria-hidden
          className="pointer-events-none absolute -right-32 -top-32 h-96 w-96 rounded-full bg-sky/20 blur-3xl"
        />
        <div
          aria-hidden
          className="pointer-events-none absolute -bottom-24 -left-16 h-80 w-80 rounded-full bg-amber/10 blur-3xl"
        />
        <div className="relative flex items-center gap-3">
          <span className="flex h-11 w-11 items-center justify-center rounded-xl bg-sky text-ink">
            <Plane className="h-6 w-6" aria-hidden />
          </span>
          <div>
            <p className="text-xl font-semibold tracking-tight">航筹 AeroTally</p>
            <p className="text-xs uppercase tracking-[0.2em] text-slate-400">Cloud Service</p>
          </div>
        </div>

        <div className="relative max-w-lg space-y-8">
          <div className="space-y-3">
            <h1 className="text-3xl font-semibold leading-tight tracking-tight">
              计算机飞行计划，为每一次起飞算清航路与燃油。
            </h1>
            <p className="text-sm leading-relaxed text-slate-300">
              云服务端面向航司与签派团队，提供多租户隔离的计划工作台：五步向导创建与预览计算、
              计划库筛选与版本历史、OFP 导出及航空基础数据浏览。
            </p>
          </div>
          <ul className="space-y-5">
            {FEATURES.map(({ icon: Icon, title, description }) => (
              <li key={title} className="flex gap-3">
                <span className="mt-0.5 flex h-9 w-9 shrink-0 items-center justify-center rounded-lg bg-white/10 text-sky">
                  <Icon className="h-5 w-5" aria-hidden />
                </span>
                <div>
                  <p className="text-sm font-medium text-slate-100">{title}</p>
                  <p className="mt-1 text-sm text-slate-400">{description}</p>
                </div>
              </li>
            ))}
          </ul>
        </div>

        <p className="relative text-xs text-slate-500">
          演示系统 · 所有数据均为虚构演示数据，不作为实际飞行依据。
        </p>
      </aside>

      <main className="flex items-center justify-center px-4 py-10 sm:px-8">
        <div className="w-full max-w-md space-y-6">
          <div className="flex items-center gap-3 lg:hidden">
            <span className="flex h-10 w-10 items-center justify-center rounded-xl bg-primary text-primary-foreground">
              <Plane className="h-5 w-5" aria-hidden />
            </span>
            <div>
              <p className="text-lg font-semibold tracking-tight">航筹 AeroTally</p>
              <p className="text-xs text-muted-foreground">云服务登录</p>
            </div>
          </div>

          {selection ? (
            <Card>
              <CardHeader>
                <CardTitle className="flex items-center gap-2">
                  <Building2 className="h-5 w-5 text-muted-foreground" aria-hidden />
                  选择租户
                </CardTitle>
                <CardDescription>
                  该账号关联了多个租户，请选择本次登录要进入的租户。
                </CardDescription>
              </CardHeader>
              <CardContent className="space-y-4">
                {selectError ? <Alert variant="destructive">{selectError}</Alert> : null}
                <div className="space-y-2">
                  {selection.tenants.map((tenant) => (
                    <button
                      key={tenant.membershipId}
                      type="button"
                      disabled={selectMutation.isPending}
                      onClick={() => void onSelectTenant(tenant)}
                      className="flex w-full items-center justify-between rounded-md border border-border bg-card px-4 py-3 text-left transition-colors hover:border-ring hover:bg-secondary/50 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring disabled:cursor-not-allowed disabled:opacity-60"
                    >
                      <span>
                        <span className="block text-sm font-medium text-foreground">
                          {tenant.tenantName || tenant.tenantCode}
                        </span>
                        <span className="mt-0.5 block text-xs text-muted-foreground">
                          {tenant.tenantCode} · {tenant.roleCode}
                        </span>
                      </span>
                      {selectingId === tenant.membershipId ? (
                        <Loader2
                          className="h-4 w-4 animate-spin text-muted-foreground"
                          aria-hidden
                        />
                      ) : (
                        <ArrowRight className="h-4 w-4 text-muted-foreground" aria-hidden />
                      )}
                    </button>
                  ))}
                </div>
                <Button
                  variant="ghost"
                  className="w-full"
                  disabled={selectMutation.isPending}
                  onClick={() => {
                    setSelection(null);
                    setSelectError(null);
                  }}
                >
                  <ArrowLeft className="h-4 w-4" aria-hidden />
                  返回重新登录
                </Button>
              </CardContent>
            </Card>
          ) : (
            <Card>
              <CardHeader>
                <CardTitle>登录云服务</CardTitle>
                <CardDescription>使用航筹账号登录，继续进入签派工作台。</CardDescription>
              </CardHeader>
              <CardContent>
                <form className="space-y-4" onSubmit={onSubmit} noValidate>
                  {formError ? <Alert variant="destructive">{formError}</Alert> : null}

                  <div className="space-y-2">
                    <Label htmlFor="email">邮箱</Label>
                    <div className="relative">
                      <Mail
                        className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-muted-foreground"
                        aria-hidden
                      />
                      <Input
                        id="email"
                        type="email"
                        autoComplete="username"
                        placeholder="name@airline.com"
                        className="pl-9"
                        aria-invalid={Boolean(errors.email)}
                        {...register('email')}
                      />
                    </div>
                    {errors.email ? (
                      <p className="text-xs text-destructive">{errors.email.message}</p>
                    ) : null}
                  </div>

                  <div className="space-y-2">
                    <Label htmlFor="password">密码</Label>
                    <div className="relative">
                      <Lock
                        className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-muted-foreground"
                        aria-hidden
                      />
                      <Input
                        id="password"
                        type="password"
                        autoComplete="current-password"
                        placeholder="请输入密码"
                        className="pl-9"
                        aria-invalid={Boolean(errors.password)}
                        {...register('password')}
                      />
                    </div>
                    {errors.password ? (
                      <p className="text-xs text-destructive">{errors.password.message}</p>
                    ) : null}
                  </div>

                  <div className="space-y-2">
                    <Label htmlFor="tenantCode">
                      租户代码{' '}
                      <span className="text-xs font-normal text-muted-foreground">（可选）</span>
                    </Label>
                    <Input
                      id="tenantCode"
                      autoComplete="organization"
                      placeholder="例如 demo"
                      aria-invalid={Boolean(errors.tenantCode)}
                      {...register('tenantCode')}
                    />
                    {errors.tenantCode ? (
                      <p className="text-xs text-destructive">{errors.tenantCode.message}</p>
                    ) : (
                      <p className="text-xs text-muted-foreground">
                        未填写时，单租户账号直接进入，多租户账号将进入租户选择。
                      </p>
                    )}
                  </div>

                  <label className="flex cursor-pointer items-center gap-2 text-sm text-muted-foreground">
                    <input
                      type="checkbox"
                      className="h-4 w-4 rounded border-input accent-primary"
                      checked={rememberEmail}
                      onChange={(event) => setRememberEmail(event.target.checked)}
                    />
                    记住邮箱
                  </label>

                  <Button
                    type="submit"
                    className="w-full"
                    size="lg"
                    disabled={loginMutation.isPending}
                  >
                    {loginMutation.isPending ? (
                      <>
                        <Loader2 className="h-4 w-4 animate-spin" aria-hidden />
                        登录中…
                      </>
                    ) : (
                      '登录'
                    )}
                  </Button>

                  {ssoProviders.length > 0 ? (
                    <div className="space-y-3 pt-1">
                      <div className="flex items-center gap-3 text-xs text-muted-foreground">
                        <span className="h-px flex-1 bg-border" />
                        或使用企业单点登录
                        <span className="h-px flex-1 bg-border" />
                      </div>
                      <div className="space-y-2">
                        {ssoProviders.map((provider) => {
                          const pending = ssoStartingCode === provider.code;
                          return (
                            <Button
                              key={provider.code}
                              type="button"
                              variant="outline"
                              className="w-full"
                              disabled={ssoStartMutation.isPending || loginMutation.isPending}
                              onClick={() => void onSsoLogin(provider.code)}
                            >
                              {pending ? (
                                <Loader2 className="h-4 w-4 animate-spin" aria-hidden />
                              ) : (
                                <KeyRound className="h-4 w-4" aria-hidden />
                              )}
                              {pending ? '正在跳转…' : provider.name}
                            </Button>
                          );
                        })}
                      </div>
                    </div>
                  ) : null}

                  <p className="text-center text-xs leading-relaxed text-muted-foreground">
                    演示账号见{' '}
                    <code className="rounded bg-secondary px-1 py-0.5 font-mono">
                      fixtures/auth/demo-accounts.json
                    </code>
                    ，所有数据均为虚构演示数据。
                  </p>
                </form>
              </CardContent>
            </Card>
          )}
        </div>
      </main>
    </div>
  );
}
