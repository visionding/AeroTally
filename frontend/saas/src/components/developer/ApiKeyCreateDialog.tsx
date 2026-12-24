import { useEffect, useState } from 'react';
import { Controller, useForm } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { toast } from 'sonner';
import { KeyRound, Loader2, X } from 'lucide-react';
import { createApiKey, type CreateApiKeyResponse } from '@aerotally/api-client';
import { Alert } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { extractApiError } from '@/lib/api-error';
import { fromUtcInput } from '@/lib/format';
import {
  API_KEY_SCOPE_OPTIONS,
  createApiKeySchema,
  defaultCreateApiKeyValues,
  type CreateApiKeyFormValues,
} from '@/pages/developer-schema';

export function ApiKeyCreateDialog({
  onClose,
  onCreated,
}: {
  onClose: () => void;
  onCreated: (result: CreateApiKeyResponse) => void;
}): JSX.Element {
  const queryClient = useQueryClient();
  const [formError, setFormError] = useState<string | null>(null);
  const {
    register,
    control,
    handleSubmit,
    setError,
    clearErrors,
    formState: { errors },
  } = useForm<CreateApiKeyFormValues>({
    resolver: zodResolver(createApiKeySchema),
    defaultValues: defaultCreateApiKeyValues,
    mode: 'onBlur',
  });

  const createMutation = useMutation({
    mutationFn: (values: CreateApiKeyFormValues) =>
      createApiKey({
        name: values.name.trim(),
        scopes: values.scopes,
        expiresAt: values.expiresAt ? fromUtcInput(values.expiresAt) : null,
      }),
    onSuccess: async (response) => {
      await queryClient.invalidateQueries({ queryKey: ['developer', 'api-keys'] });
      const data = response.data;
      if (!data?.apiKey || !data.secret) {
        toast.error('创建响应不完整，请刷新列表确认');
        onClose();
        return;
      }
      toast.success('API Key 已创建');
      onCreated(data);
    },
    onError: (error) => {
      const parsed = extractApiError(error, '创建 API Key 失败');
      if (parsed.details.some((issue) => issue.field === 'name')) {
        setError('name', {
          type: 'server',
          message: parsed.details.find((issue) => issue.field === 'name')?.message ?? parsed.message,
        });
      } else if (parsed.details.some((issue) => issue.field === 'expiresAt')) {
        setError('expiresAt', {
          type: 'server',
          message: parsed.details.find((issue) => issue.field === 'expiresAt')?.message ?? parsed.message,
        });
      } else {
        setFormError(parsed.message);
      }
      toast.error(parsed.message);
    },
  });

  const pending = createMutation.isPending;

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
      if (values.expiresAt) {
        const parsed = new Date(fromUtcInput(values.expiresAt));
        if (Number.isNaN(parsed.getTime()) || parsed.getTime() <= Date.now()) {
          setError('expiresAt', { type: 'validate', message: '过期时间必须晚于当前时间' });
          return;
        }
      }
      createMutation.mutate(values);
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
        aria-labelledby="create-api-key-title"
        className="flex max-h-[90vh] w-full max-w-lg flex-col rounded-lg border border-border bg-card shadow-xl"
      >
        <div className="flex items-start justify-between gap-4 border-b border-border px-6 py-4">
          <div className="flex items-start gap-3">
            <span className="mt-0.5 flex h-9 w-9 shrink-0 items-center justify-center rounded-md bg-secondary text-secondary-foreground">
              <KeyRound className="h-4 w-4" aria-hidden />
            </span>
            <div>
              <h2 id="create-api-key-title" className="text-base font-semibold">
                创建 API Key
              </h2>
              <p className="mt-0.5 text-xs text-muted-foreground">
                API Key 仅可访问业务 API，权限受所选 scopes 限制。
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
              <Label htmlFor="api-key-name" className="text-xs font-medium">
                名称<span className="ml-0.5 text-destructive">*</span>
              </Label>
              <Input
                id="api-key-name"
                maxLength={50}
                placeholder="例如：签派系统集成"
                autoComplete="off"
                autoFocus
                disabled={pending}
                aria-invalid={Boolean(errors.name) || undefined}
                aria-describedby={errors.name ? 'api-key-name-error' : undefined}
                {...register('name')}
              />
              {errors.name ? (
                <p id="api-key-name-error" role="alert" className="text-xs text-destructive">
                  {errors.name.message}
                </p>
              ) : null}
            </div>

            <div className="space-y-1.5">
              <Label className="text-xs font-medium">
                权限范围（scopes）<span className="ml-0.5 text-destructive">*</span>
              </Label>
              <Controller
                control={control}
                name="scopes"
                render={({ field, fieldState }) => (
                  <div
                    role="group"
                    aria-label="权限范围"
                    className="grid gap-2 sm:grid-cols-2"
                  >
                    {API_KEY_SCOPE_OPTIONS.map((option) => {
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
                      <p role="alert" className="text-xs text-destructive sm:col-span-2">
                        {fieldState.error.message}
                      </p>
                    ) : null}
                  </div>
                )}
              />
            </div>

            <div className="space-y-1.5">
              <Label htmlFor="api-key-expires" className="text-xs font-medium">
                过期时间（UTC，可选）
              </Label>
              <Input
                id="api-key-expires"
                type="datetime-local"
                disabled={pending}
                aria-invalid={Boolean(errors.expiresAt) || undefined}
                aria-describedby={errors.expiresAt ? 'api-key-expires-error' : 'api-key-expires-hint'}
                {...register('expiresAt')}
              />
              {errors.expiresAt ? (
                <p id="api-key-expires-error" role="alert" className="text-xs text-destructive">
                  {errors.expiresAt.message}
                </p>
              ) : (
                <p id="api-key-expires-hint" className="text-[11px] text-muted-foreground">
                  留空表示永不过期；到期后 API Key 自动失效。
                </p>
              )}
            </div>
          </div>

          <div className="flex justify-end gap-2 border-t border-border px-6 py-4">
            <Button type="button" variant="outline" onClick={onClose} disabled={pending}>
              取消
            </Button>
            <Button type="submit" disabled={pending}>
              {pending ? <Loader2 className="h-4 w-4 animate-spin" aria-hidden /> : null}
              创建并生成密钥
            </Button>
          </div>
        </form>
      </div>
    </div>
  );
}
