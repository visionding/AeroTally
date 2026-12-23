import { useState, type FormEvent } from 'react';
import { useNavigate } from 'react-router-dom';
import { useMutation } from '@tanstack/react-query';
import { Banner, Button, Card, Input, Typography } from '@douyinfe/semi-ui';
import { login, selectTenant, type LoginRequest, type TenantOption } from '@aerotally/api-client';
import { applySession } from '@/app/auth';
import { resolveApiError } from '@/lib/api-error';

const { Title, Text } = Typography;

interface PendingSelection {
  selectionToken: string;
  tenants: TenantOption[];
}

export function LoginPage(): JSX.Element {
  const navigate = useNavigate();
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [tenantCode, setTenantCode] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [pending, setPending] = useState<PendingSelection | null>(null);
  const [selecting, setSelecting] = useState(false);

  const loginMutation = useMutation({
    mutationFn: (request: LoginRequest) => login(request),
  });
  const selectMutation = useMutation({
    mutationFn: ({
      membershipId,
      selectionToken,
    }: {
      membershipId: string;
      selectionToken: string;
    }) =>
      selectTenant({ membershipId }, { headers: { Authorization: `Bearer ${selectionToken}` } }),
  });

  const handleSubmit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    setError(null);
    if (!email.trim() || !password) {
      setError('请输入邮箱和密码');
      return;
    }
    try {
      const result = await loginMutation.mutateAsync({
        email: email.trim(),
        password,
        ...(tenantCode.trim() ? { tenantCode: tenantCode.trim() } : {}),
      });
      if (result.data.requiresTenantSelection) {
        setPending({
          selectionToken: result.data.selectionToken ?? '',
          tenants: result.data.tenants ?? [],
        });
        return;
      }
      if (!result.data.accessToken || !result.data.me) {
        setError('登录响应缺少会话信息，请稍后重试');
        return;
      }
      applySession(result.data.accessToken, result.data.me);
      navigate('/dashboard', { replace: true });
    } catch (err) {
      setError(resolveApiError(err));
    }
  };

  const handleSelectTenant = async (membershipId: string) => {
    if (!pending) return;
    setError(null);
    setSelecting(true);
    try {
      const result = await selectMutation.mutateAsync({
        membershipId,
        selectionToken: pending.selectionToken,
      });
      if (!result.data.accessToken || !result.data.me) {
        setError('租户选择响应缺少会话信息，请重新登录');
        return;
      }
      applySession(result.data.accessToken, result.data.me);
      navigate('/dashboard', { replace: true });
    } catch (err) {
      setError(resolveApiError(err));
    } finally {
      setSelecting(false);
    }
  };

  return (
    <main className="auth-page">
      <Card className="auth-card" bodyStyle={{ padding: 28 }}>
        <div className="auth-title">
          <span className="auth-brand-mark">A</span>
          <Title heading={4} style={{ margin: 0 }}>
            航筹 AeroTally
          </Title>
        </div>
        <Text className="auth-subtitle" type="tertiary">
          系统管理后台 · 平台运营登录
        </Text>

        {error ? (
          <Banner type="danger" description={error} closeIcon={null} style={{ marginBottom: 16 }} />
        ) : null}

        {pending ? (
          <section aria-label="选择租户">
            <Text strong>请选择要进入的租户</Text>
            <div style={{ display: 'grid', gap: 10, marginTop: 12 }}>
              {pending.tenants.map((tenant) => (
                <button
                  key={tenant.membershipId}
                  type="button"
                  className="tenant-option"
                  disabled={selecting}
                  onClick={() => void handleSelectTenant(tenant.membershipId)}
                >
                  <span>
                    <strong>{tenant.tenantName}</strong>
                    <Text type="tertiary" style={{ marginLeft: 8 }}>
                      {tenant.tenantCode}
                    </Text>
                  </span>
                  <Text type="tertiary">{tenant.roleCode}</Text>
                </button>
              ))}
            </div>
            <Button
              theme="borderless"
              style={{ marginTop: 14 }}
              onClick={() => setPending(null)}
              disabled={selecting}
            >
              返回重新登录
            </Button>
          </section>
        ) : (
          <form onSubmit={handleSubmit} noValidate>
            <div className="auth-field">
              <label className="auth-field-label" htmlFor="admin-email">
                邮箱
              </label>
              <Input
                id="admin-email"
                value={email}
                onChange={setEmail}
                placeholder="admin@aerotally.dev"
                autoComplete="username"
                size="large"
              />
            </div>
            <div className="auth-field">
              <label className="auth-field-label" htmlFor="admin-password">
                密码
              </label>
              <Input
                id="admin-password"
                mode="password"
                value={password}
                onChange={setPassword}
                placeholder="请输入密码"
                autoComplete="current-password"
                size="large"
              />
            </div>
            <div className="auth-field">
              <label className="auth-field-label" htmlFor="admin-tenant-code">
                租户代码（可选）
              </label>
              <Input
                id="admin-tenant-code"
                value={tenantCode}
                onChange={setTenantCode}
                placeholder="多租户账户可填写，例如 demo"
                autoComplete="organization"
                size="large"
              />
            </div>
            <Button
              htmlType="submit"
              theme="solid"
              type="primary"
              size="large"
              className="auth-submit"
              loading={loginMutation.isPending}
            >
              登录
            </Button>
          </form>
        )}
      </Card>
    </main>
  );
}
