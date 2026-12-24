import { useEffect, useState } from 'react';
import { useForm } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
import { useMutation } from '@tanstack/react-query';
import { Link, useLocation, useNavigate } from 'react-router-dom';
import { toast } from 'sonner';
import {
  ArrowRight,
  KeyRound,
  Loader2,
  Lock,
  Plane,
  ShieldAlert,
} from 'lucide-react';
import { acceptInvitation } from '@aerotally/api-client';
import { Alert } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { extractApiError } from '@/lib/api-error';
import { useAuthStore } from '@/store/auth';
import {
  acceptInvitationSchema,
  defaultAcceptInvitationValues,
  type AcceptInvitationFormValues,
} from './team-schema';

const LAST_EMAIL_KEY = 'aerotally.saas.lastEmail';

function readTokenFromHash(hash: string): string {
  if (!hash) return '';
  return (new URLSearchParams(hash.replace(/^#/, '')).get('token') ?? '').trim();
}

export function AcceptInvitationPage(): JSX.Element {
  const location = useLocation();
  const navigate = useNavigate();
  // The one-time token lives in the URL fragment so it is never sent to servers or in Referer headers.
  const [token] = useState(() => readTokenFromHash(window.location.hash));
  const tokenValid = token.length >= 16 && token.length <= 200;

  useEffect(() => {
    if (window.location.hash) {
      navigate(`${location.pathname}${location.search}`, { replace: true });
    }
  }, [location.pathname, location.search, navigate]);
  const [formError, setFormError] = useState<string | null>(null);
  const [invalidMessage, setInvalidMessage] = useState<string | null>(
    tokenValid ? null : '邀请链接缺少有效令牌，请联系租户管理员重新邀请。',
  );

  const {
    register,
    handleSubmit,
    setError,
    clearErrors,
    formState: { errors },
  } = useForm<AcceptInvitationFormValues>({
    resolver: zodResolver(acceptInvitationSchema),
    defaultValues: defaultAcceptInvitationValues,
    mode: 'onBlur',
  });

  const acceptMutation = useMutation({
    mutationFn: (values: AcceptInvitationFormValues) =>
      acceptInvitation({ token, password: values.password }),
    onSuccess: (response) => {
      const data = response.data;
      if (!data) {
        setFormError('接受邀请响应为空，请稍后重试');
        return;
      }
      try {
        localStorage.setItem(LAST_EMAIL_KEY, data.email);
      } catch {
        // Local storage may be unavailable; login still works with manual email input.
      }
      useAuthStore.getState().markAnonymous();
      toast.success(`邀请已接受，请使用新密码登录 ${data.email}`);
      navigate('/login', { replace: true });
    },
    onError: (error) => {
      const parsed = extractApiError(error, '接受邀请失败，请稍后重试');
      if (parsed.status === 404 || parsed.status === 409) {
        setInvalidMessage(parsed.message);
        return;
      }
      let mapped = 0;
      for (const issue of parsed.details) {
        if (issue.field === 'password') {
          setError('password', { type: 'server', message: issue.message });
          mapped += 1;
        }
      }
      if (mapped === 0) setFormError(parsed.message);
      toast.error(parsed.message);
    },
  });

  const pending = acceptMutation.isPending;

  const onSubmit = handleSubmit(
    (values) => {
      setFormError(null);
      clearErrors();
      acceptMutation.mutate(values);
    },
    () => toast.error('请检查并修正标红的表单字段'),
  );

  return (
    <div className="flex min-h-screen flex-col items-center justify-center bg-background px-4 py-10">
      <div className="w-full max-w-md space-y-6">
        <div className="flex items-center justify-center gap-3">
          <span className="flex h-11 w-11 items-center justify-center rounded-xl bg-primary text-primary-foreground">
            <Plane className="h-6 w-6" aria-hidden />
          </span>
          <div>
            <p className="text-lg font-semibold tracking-tight">航筹 AeroTally</p>
            <p className="text-xs text-muted-foreground">接受团队邀请</p>
          </div>
        </div>

        {invalidMessage ? (
          <Card>
            <CardHeader>
              <CardTitle className="flex items-center gap-2">
                <ShieldAlert className="h-5 w-5 text-destructive" aria-hidden />
                邀请链接不可用
              </CardTitle>
              <CardDescription>
                邀请链接可能已过期、被撤销、已被使用，或格式不正确。
              </CardDescription>
            </CardHeader>
            <CardContent className="space-y-4">
              <Alert variant="destructive">{invalidMessage}</Alert>
              <p className="text-sm leading-relaxed text-muted-foreground">
                请联系租户管理员重新发送邀请，或直接登录已有账号。
              </p>
              <Link
                to="/login"
                className="inline-flex h-10 w-full items-center justify-center rounded-md bg-primary px-4 text-sm font-medium text-primary-foreground transition-colors hover:bg-primary/90"
              >
                前往登录
                <ArrowRight className="ml-1 h-4 w-4" aria-hidden />
              </Link>
            </CardContent>
          </Card>
        ) : (
          <Card>
            <CardHeader>
              <CardTitle className="flex items-center gap-2">
                <KeyRound className="h-5 w-5 text-muted-foreground" aria-hidden />
                设置登录密码
              </CardTitle>
              <CardDescription>
                接受邀请后账号将加入租户并立即生效，请设置仅本人知晓的登录密码。
              </CardDescription>
            </CardHeader>
            <CardContent>
              <form className="space-y-4" onSubmit={onSubmit} noValidate>
                {formError ? <Alert variant="destructive">{formError}</Alert> : null}

                <div className="space-y-2">
                  <Label htmlFor="accept-password">新密码</Label>
                  <div className="relative">
                    <Lock
                      className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-muted-foreground"
                      aria-hidden
                    />
                    <Input
                      id="accept-password"
                      type="password"
                      autoComplete="new-password"
                      placeholder="至少 8 位，包含字母与数字"
                      className="pl-9"
                      autoFocus
                      disabled={pending}
                      aria-invalid={Boolean(errors.password) || undefined}
                      aria-describedby={errors.password ? 'accept-password-error' : undefined}
                      {...register('password')}
                    />
                  </div>
                  {errors.password ? (
                    <p id="accept-password-error" role="alert" className="text-xs text-destructive">
                      {errors.password.message}
                    </p>
                  ) : (
                    <p className="text-xs text-muted-foreground">
                      密码需为 8–128 个字符，同时包含字母与数字。
                    </p>
                  )}
                </div>

                <div className="space-y-2">
                  <Label htmlFor="accept-confirm-password">确认密码</Label>
                  <div className="relative">
                    <Lock
                      className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-muted-foreground"
                      aria-hidden
                    />
                    <Input
                      id="accept-confirm-password"
                      type="password"
                      autoComplete="new-password"
                      placeholder="再次输入新密码"
                      className="pl-9"
                      disabled={pending}
                      aria-invalid={Boolean(errors.confirmPassword) || undefined}
                      aria-describedby={
                        errors.confirmPassword ? 'accept-confirm-password-error' : undefined
                      }
                      {...register('confirmPassword')}
                    />
                  </div>
                  {errors.confirmPassword ? (
                    <p
                      id="accept-confirm-password-error"
                      role="alert"
                      className="text-xs text-destructive"
                    >
                      {errors.confirmPassword.message}
                    </p>
                  ) : null}
                </div>

                <Button type="submit" className="w-full" disabled={pending}>
                  {pending ? <Loader2 className="h-4 w-4 animate-spin" aria-hidden /> : null}
                  {pending ? '正在接受邀请…' : '接受邀请并加入'}
                </Button>

                <p className="pt-1 text-center text-xs text-muted-foreground">
                  <Link to="/login" className="font-medium text-foreground underline-offset-4 hover:underline">
                    已有账号？返回登录
                  </Link>
                </p>
              </form>
            </CardContent>
          </Card>
        )}

        <p className="text-center text-xs text-muted-foreground">
          演示系统 · 所有数据均为虚构演示数据，不作为实际飞行依据。
        </p>
      </div>
    </div>
  );
}
