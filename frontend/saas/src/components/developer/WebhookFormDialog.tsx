import { useEffect, useState } from 'react';
import { Controller, useForm } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { toast } from 'sonner';
import { Loader2, Webhook as WebhookIcon, X } from 'lucide-react';
import {
  createWebhook,
  updateWebhook,
  type CreateWebhookResponse,
  type Webhook,
} from '@aerotally/api-client';
import { Alert } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { extractApiError } from '@/lib/api-error';
import {
  createWebhookSchemaValidator,
  defaultWebhookValues,
  WEBHOOK_EVENT_OPTIONS,
  type WebhookFormValues,
} from '@/pages/developer-schema';

export function WebhookFormDialog({
  webhook,
  onClose,
  onCreated,
  onUpdated,
}: {
  webhook?: Webhook;
  onClose: () => void;
  onCreated?: (result: CreateWebhookResponse) => void;
  onUpdated?: (result: Webhook) => void;
}): JSX.Element {
  const queryClient = useQueryClient();
  const [formError, setFormError] = useState<string | null>(null);
  const editing = Boolean(webhook);
  const {
    register,
    control,
    handleSubmit,
    setError,
    clearErrors,
    formState: { errors },
  } = useForm<WebhookFormValues>({
    resolver: zodResolver(createWebhookSchemaValidator),
    defaultValues: webhook
      ? { url: webhook.url, events: webhook.events }
      : defaultWebhookValues,
    mode: 'onBlur',
  });

  const saveMutation = useMutation({
    mutationFn: async (values: WebhookFormValues) => {
      if (webhook) {
        const response = await updateWebhook(webhook.id, {
          url: values.url.trim(),
          events: values.events,
        });
        return { kind: 'updated' as const, response };
      }
      const response = await createWebhook({
        url: values.url.trim(),
        events: values.events,
      });
      return { kind: 'created' as const, response };
    },
    onSuccess: async (result) => {
      await queryClient.invalidateQueries({ queryKey: ['developer', 'webhooks'] });
      if (result.kind === 'updated') {
        const data = result.response.data;
        if (!data) {
          toast.error('更新响应不完整，请刷新列表确认');
          onClose();
          return;
        }
        toast.success('Webhook 已更新');
        onUpdated?.(data);
      } else {
        const data = result.response.data;
        if (!data?.webhook || !data.secret) {
          toast.error('创建响应不完整，请刷新列表确认');
          onClose();
          return;
        }
        toast.success('Webhook 已创建');
        onCreated?.(data);
      }
    },
    onError: (error) => {
      const parsed = extractApiError(error, editing ? '更新 Webhook 失败' : '创建 Webhook 失败');
      if (parsed.details.some((issue) => issue.field === 'url')) {
        setError('url', {
          type: 'server',
          message: parsed.details.find((issue) => issue.field === 'url')?.message ?? parsed.message,
        });
      } else {
        setFormError(parsed.message);
      }
      toast.error(parsed.message);
    },
  });

  const pending = saveMutation.isPending;

  useEffect(() => {
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape' && !pending) onClose();
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [onClose, pending]);

  const onSubmit = handleSubmit(
    (values) => {
      setFormError(null);
      clearErrors();
      saveMutation.mutate(values);
    },
    () => toast.error('请检查并修正标红的表单字段'),
  );

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center bg-ink/40 p-4"
      onMouseDown={(event) => {
        if (event.target === event.currentTarget && !pending) onClose();
      }}
    >
      <div
        role="dialog"
        aria-modal="true"
        aria-labelledby="webhook-dialog-title"
        className="flex max-h-[90vh] w-full max-w-lg flex-col rounded-lg border border-border bg-card shadow-xl"
      >
        <div className="flex items-start justify-between gap-4 border-b border-border px-6 py-4">
          <div className="flex items-start gap-3">
            <span className="mt-0.5 flex h-9 w-9 shrink-0 items-center justify-center rounded-md bg-secondary text-secondary-foreground">
              <WebhookIcon className="h-4 w-4" aria-hidden />
            </span>
            <div>
              <h2 id="webhook-dialog-title" className="text-base font-semibold">
                {editing ? '编辑 Webhook' : '新建 Webhook'}
              </h2>
              <p className="mt-0.5 text-xs text-muted-foreground">
                事件名与消息 Topic 一致；仅支持公网 http(s) 回调地址。
              </p>
            </div>
          </div>
          <button
            type="button"
            aria-label="关闭弹窗"
            disabled={pending}
            className="rounded p-1 text-muted-foreground transition-colors hover:bg-secondary hover:text-foreground disabled:opacity-50"
            onClick={onClose}
          >
            <X className="h-4 w-4" aria-hidden />
          </button>
        </div>

        <form onSubmit={onSubmit} noValidate className="flex min-h-0 flex-1 flex-col">
          <div className="space-y-4 overflow-y-auto px-6 py-5">
            {formError ? <Alert variant="destructive">{formError}</Alert> : null}
            <div className="space-y-1.5">
              <Label htmlFor="webhook-url" className="text-xs font-medium">
                回调 URL<span className="ml-0.5 text-destructive">*</span>
              </Label>
              <Input
                id="webhook-url"
                type="url"
                maxLength={500}
                placeholder="https://hooks.example.com/aerotally"
                autoComplete="off"
                autoFocus
                disabled={pending}
                aria-invalid={Boolean(errors.url) || undefined}
                aria-describedby={errors.url ? 'webhook-url-error' : 'webhook-url-hint'}
                {...register('url')}
              />
              {errors.url ? (
                <p id="webhook-url-error" role="alert" className="text-xs text-destructive">
                  {errors.url.message}
                </p>
              ) : (
                <p id="webhook-url-hint" className="text-[11px] text-muted-foreground">
                  出于安全考虑，localhost、内网与链路本地地址将被拒绝；不会跟随重定向。
                </p>
              )}
            </div>

            <div className="space-y-1.5">
              <Label className="text-xs font-medium">
                订阅事件<span className="ml-0.5 text-destructive">*</span>
              </Label>
              <Controller
                control={control}
                name="events"
                render={({ field, fieldState }) => (
                  <div role="group" aria-label="订阅事件" className="space-y-2">
                    {WEBHOOK_EVENT_OPTIONS.map((option) => {
                      const checked = field.value.includes(option.value);
                      return (
                        <label
                          key={option.value}
                          className="flex cursor-pointer items-start gap-2 rounded-md border border-border px-3 py-2 text-xs transition-colors hover:bg-secondary/30"
                        >
                          <input
                            type="checkbox"
                            className="mt-0.5 h-4 w-4 accent-primary"
                            checked={checked}
                            disabled={pending}
                            onChange={(event) => {
                              const next = event.target.checked
                                ? [...field.value, option.value]
                                : field.value.filter((item) => item !== option.value);
                              field.onChange(next);
                            }}
                          />
                          <span className="min-w-0">
                            <span className="block font-mono text-[11px] font-medium text-foreground">
                              {option.value}
                            </span>
                            <span className="mt-0.5 block text-[11px] text-muted-foreground">
                              {option.description}
                            </span>
                          </span>
                        </label>
                      );
                    })}
                    {fieldState.error ? (
                      <p role="alert" className="text-xs text-destructive">
                        {fieldState.error.message}
                      </p>
                    ) : null}
                  </div>
                )}
              />
            </div>
          </div>

          <div className="flex justify-end gap-2 border-t border-border px-6 py-4">
            <Button type="button" variant="outline" onClick={onClose} disabled={pending}>
              取消
            </Button>
            <Button type="submit" disabled={pending}>
              {pending ? <Loader2 className="h-4 w-4 animate-spin" aria-hidden /> : null}
              {editing ? '保存修改' : '创建 Webhook'}
            </Button>
          </div>
        </form>
      </div>
    </div>
  );
}
