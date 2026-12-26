import { useMemo, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Link } from 'react-router-dom';
import { toast } from 'sonner';
import {
  BookOpen,
  ExternalLink,
  KeyRound,
  Loader2,
  Plus,
  Power,
  PowerOff,
  RefreshCw,
  Send,
  ShieldAlert,
  Trash2,
  Webhook as WebhookIcon,
  Pencil,
} from 'lucide-react';
import {
  deleteWebhook,
  listApiKeys,
  listWebhooks,
  revokeApiKey,
  testWebhook,
  updateWebhook,
  type ApiKey,
  type CreateApiKeyResponse,
  type CreateWebhookResponse,
  type Webhook,
} from '@aerotally/api-client';
import { ApiKeyCreateDialog } from '@/components/developer/ApiKeyCreateDialog';
import { SecretDialog } from '@/components/developer/SecretDialog';
import { WebhookFormDialog } from '@/components/developer/WebhookFormDialog';
import { ConfirmDialog } from '@/components/ConfirmDialog';
import { Pill } from '@/components/StatusBadge';
import { Alert } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { resolveApiError } from '@/lib/api-error';
import { useFormatUtc } from '@/lib/format';
import { useTimeZoneLabel } from '@/store/timezone';
import { usePermission } from '@/lib/permissions';
import { cn } from '@/lib/utils';

interface SecretState {
  title: string;
  description: string;
  secret: string;
  testId: string;
}

function keyStatusTone(status: ApiKey['status']): 'success' | 'neutral' | 'warning' {
  if (status === 'ACTIVE') return 'success';
  if (status === 'EXPIRED') return 'warning';
  return 'neutral';
}

function keyStatusLabel(status: ApiKey['status']): string {
  if (status === 'ACTIVE') return '启用';
  if (status === 'EXPIRED') return '已过期';
  return '已吊销';
}

export function DeveloperPage(): JSX.Element {
  const formatUtc = useFormatUtc();
  const tzLabel = useTimeZoneLabel();
  const canManage = usePermission('developer:manage');
  const queryClient = useQueryClient();
  const [apiKeyDialogOpen, setApiKeyDialogOpen] = useState(false);
  const [webhookDialog, setWebhookDialog] = useState<
    { mode: 'create' } | { mode: 'edit'; webhook: Webhook } | null
  >(null);
  const [secret, setSecret] = useState<SecretState | null>(null);
  const [revokeTarget, setRevokeTarget] = useState<ApiKey | null>(null);
  const [deleteTarget, setDeleteTarget] = useState<Webhook | null>(null);
  const [pendingKeyId, setPendingKeyId] = useState<string | null>(null);
  const [pendingWebhookId, setPendingWebhookId] = useState<string | null>(null);

  const apiKeysQuery = useQuery({
    queryKey: ['developer', 'api-keys'],
    queryFn: async () => {
      const response = await listApiKeys();
      return response.data?.items ?? [];
    },
  });

  const webhooksQuery = useQuery({
    queryKey: ['developer', 'webhooks'],
    queryFn: async () => {
      const response = await listWebhooks();
      return response.data?.items ?? [];
    },
  });

  const revokeMutation = useMutation({
    mutationFn: (id: string) => revokeApiKey(id),
    onMutate: (id) => setPendingKeyId(id),
    onSuccess: async () => {
      await queryClient.invalidateQueries({ queryKey: ['developer', 'api-keys'] });
      toast.success('API Key 已吊销，后续请求将立即失效');
      setRevokeTarget(null);
    },
    onError: (error) => {
      toast.error(resolveApiError(error, '吊销 API Key 失败'));
      setRevokeTarget(null);
    },
    onSettled: () => setPendingKeyId(null),
  });

  const toggleWebhookMutation = useMutation({
    mutationFn: (webhook: Webhook) =>
      updateWebhook(webhook.id, {
        status: webhook.status === 'ACTIVE' ? 'DISABLED' : 'ACTIVE',
      }),
    onMutate: (webhook) => setPendingWebhookId(webhook.id),
    onSuccess: async (response, webhook) => {
      await queryClient.invalidateQueries({ queryKey: ['developer', 'webhooks'] });
      toast.success(
        webhook.status === 'ACTIVE'
          ? 'Webhook 已停用，不再接收事件推送'
          : 'Webhook 已启用',
      );
      void response;
    },
    onError: (error) => toast.error(resolveApiError(error, '更新 Webhook 状态失败')),
    onSettled: () => setPendingWebhookId(null),
  });

  const testWebhookMutation = useMutation({
    mutationFn: (id: string) => testWebhook(id),
    onMutate: (id) => setPendingWebhookId(id),
    onSuccess: (response) => {
      const result = response.data;
      if (result?.delivered) {
        toast.success(`测试事件已送达（HTTP ${result.httpStatus ?? 200}）`);
      } else {
        toast.error(result?.message ?? '测试发送失败，请检查回调地址');
      }
    },
    onError: (error) => toast.error(resolveApiError(error, '测试发送失败')),
    onSettled: () => setPendingWebhookId(null),
  });

  const deleteMutation = useMutation({
    mutationFn: (id: string) => deleteWebhook(id),
    onMutate: (id) => setPendingWebhookId(id),
    onSuccess: async () => {
      await queryClient.invalidateQueries({ queryKey: ['developer', 'webhooks'] });
      toast.success('Webhook 已删除');
      setDeleteTarget(null);
    },
    onError: (error) => {
      toast.error(resolveApiError(error, '删除 Webhook 失败'));
      setDeleteTarget(null);
    },
    onSettled: () => setPendingWebhookId(null),
  });

  const apiKeys = useMemo(() => apiKeysQuery.data ?? [], [apiKeysQuery.data]);
  const webhooks = useMemo(() => webhooksQuery.data ?? [], [webhooksQuery.data]);
  const activeKeys = apiKeys.filter((item) => item.status === 'ACTIVE').length;
  const activeWebhooks = webhooks.filter((item) => item.status === 'ACTIVE').length;

  const stats = [
    { label: 'API Key 总数', value: apiKeys.length, icon: KeyRound, tone: 'text-foreground' },
    { label: '启用中 API Key', value: activeKeys, icon: ShieldAlert, tone: 'text-success' },
    { label: 'Webhook 总数', value: webhooks.length, icon: WebhookIcon, tone: 'text-foreground' },
    { label: '启用中 Webhook', value: activeWebhooks, icon: Power, tone: 'text-success' },
  ];

  if (!canManage) {
    return (
      <div className="flex w-full flex-col items-center justify-center gap-4 rounded-lg border border-border bg-card px-6 py-16 text-center">
        <ShieldAlert className="h-10 w-10 text-muted-foreground/60" aria-hidden />
        <div>
          <h1 className="text-lg font-semibold">无权访问开发者设置</h1>
          <p className="mt-1 text-sm text-muted-foreground">
            需要 <span className="font-mono text-xs">developer:manage</span> 权限，请联系租户管理员。
          </p>
        </div>
        <Link
          to="/workspace"
          className="inline-flex h-9 items-center justify-center rounded-md bg-primary px-4 text-sm font-medium text-primary-foreground transition-colors hover:bg-primary/90"
        >
          返回工作台
        </Link>
      </div>
    );
  }

  const secretDialog = secret ? (
    <SecretDialog
      title={secret.title}
      description={secret.description}
      secret={secret.secret}
      testId={secret.testId}
      onClose={() => setSecret(null)}
    />
  ) : null;

  return (
    <div className="w-full space-y-5">
      <section className="flex w-full flex-col gap-4 rounded-lg border border-border bg-card p-5 shadow-sm sm:flex-row sm:items-center sm:justify-between">
        <div className="min-w-0 space-y-1.5">
          <p className="text-xs uppercase tracking-[0.16em] text-muted-foreground">开发者</p>
          <h1 className="text-2xl font-semibold tracking-tight">API Key 与 Webhook</h1>
          <p className="text-sm text-muted-foreground">
            创建受限业务 API Key，订阅飞行计划计算事件；密钥仅在创建时明文展示一次。
          </p>
        </div>
        <a
          href="/api-docs"
          target="_blank"
          rel="noopener noreferrer"
          className="inline-flex h-10 shrink-0 items-center justify-center gap-2 rounded-md border border-input bg-background px-4 text-sm font-medium transition-colors hover:bg-secondary"
        >
          <BookOpen className="h-4 w-4" aria-hidden />
          OpenAPI 文档
          <ExternalLink className="h-3.5 w-3.5 text-muted-foreground" aria-hidden />
        </a>
      </section>

      <div className="grid w-full grid-cols-2 gap-3 xl:grid-cols-4">
        {stats.map(({ label, value, icon: Icon, tone }) => (
          <div key={label} className="rounded-lg border border-border bg-card p-4 shadow-sm">
            <div className="flex items-center justify-between gap-2 text-xs text-muted-foreground">
              <span>{label}</span>
              <Icon className={cn('h-4 w-4', tone)} aria-hidden />
            </div>
            <p className="mt-2 text-2xl font-semibold tabular-nums tracking-tight">
              {apiKeysQuery.isLoading || webhooksQuery.isLoading ? (
                <Loader2 className="h-5 w-5 animate-spin text-muted-foreground" aria-hidden />
              ) : apiKeysQuery.isError || webhooksQuery.isError ? (
                '—'
              ) : (
                value.toLocaleString('en-US')
              )}
            </p>
          </div>
        ))}
      </div>

      <Card className="w-full">
        <CardHeader className="flex-row items-center justify-between space-y-0 p-5 pb-3">
          <div>
            <CardTitle className="text-base">API Keys</CardTitle>
            <CardDescription className="mt-1 text-xs">
              通过 <span className="font-mono">X-API-Key</span> 请求头访问业务 API（
              <span className="font-mono">/api/v1/**</span>）；管理接口不可使用 API Key。每 Key 默认限流 60 次/分钟。
            </CardDescription>
          </div>
          <div className="flex shrink-0 items-center gap-2">
            {apiKeysQuery.isFetching ? (
              <Loader2 className="h-4 w-4 animate-spin text-muted-foreground" aria-hidden />
            ) : null}
            <Button className="h-9 px-3.5" onClick={() => setApiKeyDialogOpen(true)}>
              <Plus className="h-4 w-4" aria-hidden />
              创建 API Key
            </Button>
          </div>
        </CardHeader>
        <CardContent className="p-0">
          {apiKeysQuery.isLoading ? (
            <div className="space-y-2 px-5 pb-5">
              {Array.from({ length: 3 }).map((_, index) => (
                <div key={index} className="h-12 animate-pulse rounded-md bg-secondary/60" />
              ))}
            </div>
          ) : apiKeysQuery.isError ? (
            <div className="flex flex-col items-start gap-3 px-5 pb-5">
              <p className="text-sm text-destructive">
                {resolveApiError(apiKeysQuery.error, '加载 API Key 列表失败')}
              </p>
              <Button variant="outline" size="sm" onClick={() => void apiKeysQuery.refetch()}>
                <RefreshCw className="h-3.5 w-3.5" aria-hidden />
                重试
              </Button>
            </div>
          ) : apiKeys.length === 0 ? (
            <div className="flex flex-col items-center gap-3 px-5 py-12 text-center">
              <KeyRound className="h-8 w-8 text-muted-foreground/60" aria-hidden />
              <div>
                <p className="text-sm font-medium">暂无 API Key</p>
                <p className="mt-1 text-xs text-muted-foreground">
                  创建第一个 API Key，用于签派或运行系统集成。
                </p>
              </div>
              <Button size="sm" onClick={() => setApiKeyDialogOpen(true)}>
                <Plus className="h-4 w-4" aria-hidden />
                创建 API Key
              </Button>
            </div>
          ) : (
            <div className="w-full overflow-x-auto">
              <table className="w-full min-w-[1040px] text-sm">
                <thead className="bg-secondary/50 text-left text-xs text-muted-foreground">
                  <tr>
                    <th className="whitespace-nowrap px-5 py-2.5 font-medium">名称</th>
                    <th className="whitespace-nowrap px-4 py-2.5 font-medium">前缀</th>
                    <th className="whitespace-nowrap px-4 py-2.5 font-medium">权限范围（scopes）</th>
                    <th className="whitespace-nowrap px-4 py-2.5 font-medium">过期时间（{tzLabel}）</th>
                    <th className="whitespace-nowrap px-4 py-2.5 font-medium">最近使用（{tzLabel}）</th>
                    <th className="whitespace-nowrap px-4 py-2.5 font-medium">状态</th>
                    <th className="whitespace-nowrap px-5 py-2.5 text-right font-medium">操作</th>
                  </tr>
                </thead>
                <tbody>
                  {apiKeys.map((apiKey) => {
                    const busy = pendingKeyId === apiKey.id;
                    return (
                      <tr
                        key={apiKey.id}
                        className="border-t border-border/70 align-middle transition-colors hover:bg-secondary/20"
                      >
                        <td className="px-5 py-3">
                          <div className="font-medium">{apiKey.name}</div>
                          <div className="mt-0.5 font-mono text-[11px] text-muted-foreground">
                            {apiKey.id}
                          </div>
                        </td>
                        <td className="whitespace-nowrap px-4 py-3">
                          <code className="rounded bg-secondary px-1.5 py-0.5 font-mono text-xs">
                            {apiKey.prefix}…
                          </code>
                        </td>
                        <td className="px-4 py-3">
                          <div className="flex max-w-[360px] flex-wrap gap-1">
                            {apiKey.scopes.map((scope) => (
                              <span
                                key={scope}
                                className="rounded border border-border bg-secondary/50 px-1.5 py-0.5 font-mono text-[10px] text-secondary-foreground"
                              >
                                {scope}
                              </span>
                            ))}
                          </div>
                        </td>
                        <td className="whitespace-nowrap px-4 py-3 text-xs tabular-nums text-muted-foreground">
                          {apiKey.expiresAt ? formatUtc(apiKey.expiresAt) : '永不过期'}
                        </td>
                        <td className="whitespace-nowrap px-4 py-3 text-xs tabular-nums text-muted-foreground">
                          {apiKey.lastUsedAt ? formatUtc(apiKey.lastUsedAt) : '从未使用'}
                        </td>
                        <td className="px-4 py-3">
                          <Pill tone={keyStatusTone(apiKey.status)}>
                            {keyStatusLabel(apiKey.status)}
                          </Pill>
                        </td>
                        <td className="whitespace-nowrap px-5 py-3 text-right">
                          <div className="inline-flex items-center justify-end gap-1">
                            {busy ? (
                              <Loader2
                                className="mr-1 h-3.5 w-3.5 animate-spin text-muted-foreground"
                                aria-hidden
                              />
                            ) : null}
                            <Button
                              variant="outline"
                              size="sm"
                              className="h-8 text-xs text-destructive hover:text-destructive"
                              disabled={apiKey.status !== 'ACTIVE' || busy}
                              onClick={() => setRevokeTarget(apiKey)}
                            >
                              <Trash2 className="h-3.5 w-3.5" aria-hidden />
                              吊销
                            </Button>
                          </div>
                        </td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
            </div>
          )}
        </CardContent>
      </Card>

      <Card className="w-full">
        <CardHeader className="flex-row items-center justify-between space-y-0 p-5 pb-3">
          <div>
            <CardTitle className="text-base">Webhooks</CardTitle>
            <CardDescription className="mt-1 text-xs">
              事件以 JSON POST 推送，请求头包含 <span className="font-mono">X-AeroTally-Event</span>、
              <span className="font-mono">X-AeroTally-Delivery</span>、<span className="font-mono">X-AeroTally-Timestamp</span> 与{' '}
              <span className="font-mono">X-AeroTally-Signature</span>（v1=HMAC-SHA256，密钥为 SHA-256(secret) 原始字节，待签串为{' '}
              <span className="font-mono">timestamp.deliveryId.body</span>）。
            </CardDescription>
          </div>
          <div className="flex shrink-0 items-center gap-2">
            {webhooksQuery.isFetching ? (
              <Loader2 className="h-4 w-4 animate-spin text-muted-foreground" aria-hidden />
            ) : null}
            <Button className="h-9 px-3.5" onClick={() => setWebhookDialog({ mode: 'create' })}>
              <Plus className="h-4 w-4" aria-hidden />
              新建 Webhook
            </Button>
          </div>
        </CardHeader>
        <CardContent className="p-0">
          {webhooksQuery.isLoading ? (
            <div className="space-y-2 px-5 pb-5">
              {Array.from({ length: 3 }).map((_, index) => (
                <div key={index} className="h-12 animate-pulse rounded-md bg-secondary/60" />
              ))}
            </div>
          ) : webhooksQuery.isError ? (
            <div className="flex flex-col items-start gap-3 px-5 pb-5">
              <p className="text-sm text-destructive">
                {resolveApiError(webhooksQuery.error, '加载 Webhook 列表失败')}
              </p>
              <Button variant="outline" size="sm" onClick={() => void webhooksQuery.refetch()}>
                <RefreshCw className="h-3.5 w-3.5" aria-hidden />
                重试
              </Button>
            </div>
          ) : webhooks.length === 0 ? (
            <div className="flex flex-col items-center gap-3 px-5 py-12 text-center">
              <WebhookIcon className="h-8 w-8 text-muted-foreground/60" aria-hidden />
              <div>
                <p className="text-sm font-medium">暂无 Webhook</p>
                <p className="mt-1 text-xs text-muted-foreground">
                  订阅 <span className="font-mono">at-plan-calculated</span> 事件，计划计算完成后自动通知外部系统。
                </p>
              </div>
              <Button size="sm" onClick={() => setWebhookDialog({ mode: 'create' })}>
                <Plus className="h-4 w-4" aria-hidden />
                新建 Webhook
              </Button>
            </div>
          ) : (
            <div className="w-full overflow-x-auto">
              <table className="w-full min-w-[900px] text-sm">
                <thead className="bg-secondary/50 text-left text-xs text-muted-foreground">
                  <tr>
                    <th className="whitespace-nowrap px-5 py-2.5 font-medium">回调 URL</th>
                    <th className="whitespace-nowrap px-4 py-2.5 font-medium">订阅事件</th>
                    <th className="whitespace-nowrap px-4 py-2.5 font-medium">状态</th>
                    <th className="whitespace-nowrap px-4 py-2.5 font-medium">更新时间（{tzLabel}）</th>
                    <th className="whitespace-nowrap px-5 py-2.5 text-right font-medium">操作</th>
                  </tr>
                </thead>
                <tbody>
                  {webhooks.map((webhook) => {
                    const busy = pendingWebhookId === webhook.id;
                    const active = webhook.status === 'ACTIVE';
                    return (
                      <tr
                        key={webhook.id}
                        className="border-t border-border/70 align-middle transition-colors hover:bg-secondary/20"
                      >
                        <td className="max-w-[420px] px-5 py-3">
                          <div className="truncate font-mono text-xs" title={webhook.url}>
                            {webhook.url}
                          </div>
                          <div className="mt-0.5 font-mono text-[11px] text-muted-foreground">
                            {webhook.id}
                          </div>
                        </td>
                        <td className="px-4 py-3">
                          <div className="flex flex-wrap gap-1">
                            {webhook.events.map((event) => (
                              <span
                                key={event}
                                className="rounded border border-border bg-secondary/50 px-1.5 py-0.5 font-mono text-[10px] text-secondary-foreground"
                              >
                                {event}
                              </span>
                            ))}
                          </div>
                        </td>
                        <td className="px-4 py-3">
                          <Pill tone={active ? 'success' : 'neutral'}>
                            {active ? '启用' : '停用'}
                          </Pill>
                        </td>
                        <td className="whitespace-nowrap px-4 py-3 text-xs tabular-nums text-muted-foreground">
                          {formatUtc(webhook.updatedAt)}
                        </td>
                        <td className="whitespace-nowrap px-5 py-3 text-right">
                          <div className="inline-flex items-center justify-end gap-1">
                            {busy ? (
                              <Loader2
                                className="mr-1 h-3.5 w-3.5 animate-spin text-muted-foreground"
                                aria-hidden
                              />
                            ) : null}
                            <Button
                              variant="outline"
                              size="sm"
                              className="h-8 text-xs"
                              disabled={busy}
                              onClick={() => testWebhookMutation.mutate(webhook.id)}
                            >
                              <Send className="h-3.5 w-3.5" aria-hidden />
                              测试
                            </Button>
                            <Button
                              variant="outline"
                              size="sm"
                              className="h-8 text-xs"
                              disabled={busy}
                              onClick={() => setWebhookDialog({ mode: 'edit', webhook })}
                            >
                              <Pencil className="h-3.5 w-3.5" aria-hidden />
                              编辑
                            </Button>
                            <Button
                              variant="outline"
                              size="sm"
                              className="h-8 text-xs"
                              disabled={busy}
                              onClick={() => toggleWebhookMutation.mutate(webhook)}
                            >
                              {active ? (
                                <PowerOff className="h-3.5 w-3.5" aria-hidden />
                              ) : (
                                <Power className="h-3.5 w-3.5" aria-hidden />
                              )}
                              {active ? '停用' : '启用'}
                            </Button>
                            <Button
                              variant="outline"
                              size="sm"
                              className="h-8 text-xs text-destructive hover:text-destructive"
                              disabled={busy}
                              onClick={() => setDeleteTarget(webhook)}
                            >
                              <Trash2 className="h-3.5 w-3.5" aria-hidden />
                              删除
                            </Button>
                          </div>
                        </td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
            </div>
          )}
        </CardContent>
      </Card>

      <Alert className="flex items-start gap-2 border-border bg-secondary/40 text-xs text-muted-foreground">
        <ShieldAlert className="mt-0.5 h-4 w-4 shrink-0" aria-hidden />
        <span>
          安全提示：API Key 仅可用于业务 API（计划、机队、基础数据、气象/NOTAM），不能访问团队、订阅或开发者管理接口；
          Webhook 仅支持公网 http(s) 地址，不跟随重定向；每次投递均附带 HMAC-SHA256 签名与时间戳，请在接收端校验签名并拒绝过期时间戳。演示环境数据均为虚构演示数据，不作为实际运行依据。
        </span>
      </Alert>

      {apiKeyDialogOpen ? (
        <ApiKeyCreateDialog
          onClose={() => setApiKeyDialogOpen(false)}
          onCreated={(result: CreateApiKeyResponse) => {
            setApiKeyDialogOpen(false);
            setSecret({
              title: 'API Key 已创建',
              description: `请立即保存 ${result.apiKey.name} 的密钥，之后无法再次查看。`,
              secret: result.secret,
              testId: 'api-key-secret',
            });
          }}
        />
      ) : null}

      {webhookDialog ? (
        <WebhookFormDialog
          webhook={webhookDialog.mode === 'edit' ? webhookDialog.webhook : undefined}
          onClose={() => setWebhookDialog(null)}
          onCreated={(result: CreateWebhookResponse) => {
            setWebhookDialog(null);
            setSecret({
              title: 'Webhook 已创建',
              description: '请妥善保存 Webhook 签名密钥，之后无法再次查看。',
              secret: result.secret,
              testId: 'webhook-secret',
            });
          }}
          onUpdated={() => setWebhookDialog(null)}
        />
      ) : null}

      {secretDialog}

      <ConfirmDialog
        open={revokeTarget !== null}
        title="吊销 API Key"
        description={
          revokeTarget
            ? `确认吊销「${revokeTarget.name}」（${revokeTarget.prefix}…）？吊销后使用该 Key 的集成请求将立即失败，且不可恢复。`
            : ''
        }
        confirmLabel="确认吊销"
        tone="destructive"
        busy={revokeMutation.isPending}
        onConfirm={() => revokeTarget && revokeMutation.mutate(revokeTarget.id)}
        onCancel={() => setRevokeTarget(null)}
      />

      <ConfirmDialog
        open={deleteTarget !== null}
        title="删除 Webhook"
        description={
          deleteTarget
            ? `确认删除 ${deleteTarget.url}？删除后将不再推送任何订阅事件，且不可恢复。`
            : ''
        }
        confirmLabel="确认删除"
        tone="destructive"
        busy={deleteMutation.isPending}
        onConfirm={() => deleteTarget && deleteMutation.mutate(deleteTarget.id)}
        onCancel={() => setDeleteTarget(null)}
      />
    </div>
  );
}
