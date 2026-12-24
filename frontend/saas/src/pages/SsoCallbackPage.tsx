import { useEffect, useRef, useState } from 'react';
import { useMutation } from '@tanstack/react-query';
import { Link, useNavigate, useSearchParams } from 'react-router-dom';
import { toast } from 'sonner';
import { ArrowLeft, ArrowRight, Building2, Loader2, Plane, ShieldAlert } from 'lucide-react';
import {
  exchangeSsoSession,
  selectTenant as selectTenantRequest,
  type TenantOption,
} from '@aerotally/api-client';
import { Alert } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { resolveApiError } from '@/lib/api-error';
import { useAuthStore } from '@/store/auth';

const SSO_ERROR_MESSAGES: Record<string, string> = {
  UNAUTHORIZED: '单点登录未完成或身份校验失败，请重新登录',
  FORBIDDEN: '单点登录账号未开通或已停用，请联系管理员',
  TENANT_DISABLED: '单点登录账号的租户不可用，请联系管理员',
  SERVICE_UNAVAILABLE: '单点登录服务暂不可用，请稍后重试',
};

function ssoErrorMessage(code: string): string {
  return SSO_ERROR_MESSAGES[code] ?? '单点登录失败，请重新登录';
}

export function SsoCallbackPage(): JSX.Element {
  const navigate = useNavigate();
  const [searchParams] = useSearchParams();
  const setSession = useAuthStore((state) => state.setSession);
  const ssoError = searchParams.get('ssoError');
  const startedRef = useRef(false);
  const [loading, setLoading] = useState(!ssoError);
  const [error, setError] = useState<string | null>(() =>
    ssoError ? ssoErrorMessage(ssoError) : null,
  );
  const [selection, setSelection] = useState<{
    token: string;
    tenants: TenantOption[];
  } | null>(null);
  const [selectError, setSelectError] = useState<string | null>(null);
  const [selectingId, setSelectingId] = useState<string | null>(null);

  useEffect(() => {
    if (ssoError || startedRef.current) return;
    startedRef.current = true;
    let active = true;
    const complete = async () => {
      try {
        const response = await exchangeSsoSession();
        const result = response.data;
        if (!active) return;
        if (!result) {
          setError('单点登录响应为空，请稍后重试');
          return;
        }
        if (result.requiresTenantSelection) {
          if (!result.selectionToken || !result.tenants?.length) {
            setError('单点登录需要选择租户，但未返回可选租户列表');
            return;
          }
          setSelection({ token: result.selectionToken, tenants: result.tenants });
          return;
        }
        if (!result.accessToken || !result.me) {
          setError('单点登录响应缺少会话信息，请稍后重试');
          return;
        }
        setSession({ accessToken: result.accessToken, me: result.me });
        toast.success(`欢迎回来，${result.me.user.displayName || result.me.user.email}`);
        navigate('/workspace', { replace: true });
      } catch (err) {
        if (active) setError(resolveApiError(err, '单点登录失败，请重新登录'));
      } finally {
        if (active) setLoading(false);
      }
    };
    void complete();
    return () => {
      active = false;
    };
  }, [navigate, setSession, ssoError]);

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
    } catch (err) {
      setSelectError(resolveApiError(err, '租户选择失败，请重新登录'));
    } finally {
      setSelectingId(null);
    }
  };

  return (
    <div className="flex min-h-screen flex-col items-center justify-center bg-background px-4 py-10">
      <div className="w-full max-w-md space-y-6">
        <div className="flex items-center justify-center gap-3">
          <span className="flex h-11 w-11 items-center justify-center rounded-xl bg-primary text-primary-foreground">
            <Plane className="h-6 w-6" aria-hidden />
          </span>
          <div>
            <p className="text-lg font-semibold tracking-tight">航筹 AeroTally</p>
            <p className="text-xs text-muted-foreground">企业单点登录</p>
          </div>
        </div>

        {error ? (
          <Card>
            <CardHeader>
              <CardTitle className="flex items-center gap-2">
                <ShieldAlert className="h-5 w-5 text-destructive" aria-hidden />
                单点登录未完成
              </CardTitle>
              <CardDescription>请重新发起登录，或使用账号密码登录。</CardDescription>
            </CardHeader>
            <CardContent className="space-y-4">
              <Alert variant="destructive">{error}</Alert>
              <Link
                to="/login"
                className="inline-flex h-10 w-full items-center justify-center rounded-md bg-primary px-4 text-sm font-medium text-primary-foreground transition-colors hover:bg-primary/90"
              >
                返回登录
                <ArrowRight className="ml-1 h-4 w-4" aria-hidden />
              </Link>
            </CardContent>
          </Card>
        ) : selection ? (
          <Card>
            <CardHeader>
              <CardTitle className="flex items-center gap-2">
                <Building2 className="h-5 w-5 text-muted-foreground" aria-hidden />
                选择租户
              </CardTitle>
              <CardDescription>该账号关联了多个租户，请选择本次登录要进入的租户。</CardDescription>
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
                      <Loader2 className="h-4 w-4 animate-spin text-muted-foreground" aria-hidden />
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
                onClick={() => navigate('/login', { replace: true })}
              >
                <ArrowLeft className="h-4 w-4" aria-hidden />
                返回登录
              </Button>
            </CardContent>
          </Card>
        ) : (
          <Card>
            <CardContent className="flex flex-col items-center gap-3 py-12 text-center">
              {loading ? <Loader2 className="h-6 w-6 animate-spin text-primary" aria-hidden /> : null}
              <p className="text-sm text-muted-foreground">正在完成单点登录并建立会话…</p>
            </CardContent>
          </Card>
        )}
      </div>
    </div>
  );
}
