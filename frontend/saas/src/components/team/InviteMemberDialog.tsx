import { useEffect, useState } from 'react';
import { Controller, useForm } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { toast } from 'sonner';
import { Loader2, MailPlus, X } from 'lucide-react';
import {
  createTeamInvitation,
  type CreateTeamInvitationResponse,
} from '@aerotally/api-client';
import { Alert } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { Select } from '@/components/ui/select';
import { extractApiError } from '@/lib/api-error';
import {
  addTeamMemberSchema,
  defaultAddTeamMemberValues,
  TEAM_ROLE_DESCRIPTIONS,
  TEAM_ROLE_LABELS,
  TEAM_ROLE_CODES,
  type AddTeamMemberFormValues,
} from '@/pages/team-schema';

const FIELD_NAMES: ReadonlyArray<keyof AddTeamMemberFormValues> = [
  'email',
  'displayName',
  'roleCode',
];

function isTeamField(value: string): value is keyof AddTeamMemberFormValues {
  return (FIELD_NAMES as ReadonlyArray<string>).includes(value);
}

export function InviteMemberDialog({
  onClose,
  onCreated,
}: {
  onClose: () => void;
  onCreated: (result: CreateTeamInvitationResponse) => void;
}): JSX.Element {
  const queryClient = useQueryClient();
  const [formError, setFormError] = useState<string | null>(null);
  const {
    register,
    control,
    handleSubmit,
    watch,
    setError,
    clearErrors,
    formState: { errors },
  } = useForm<AddTeamMemberFormValues>({
    resolver: zodResolver(addTeamMemberSchema),
    defaultValues: defaultAddTeamMemberValues,
    mode: 'onBlur',
  });

  const inviteMutation = useMutation({
    mutationFn: (values: AddTeamMemberFormValues) =>
      createTeamInvitation({
        email: values.email.trim().toLowerCase(),
        displayName: values.displayName.trim(),
        roleCode: values.roleCode,
      }),
    onSuccess: async (response) => {
      await queryClient.invalidateQueries({ queryKey: ['team', 'invitations'] });
      const data = response.data;
      if (!data?.invitation || !data.inviteToken) {
        toast.error('创建邀请响应不完整，请刷新列表确认');
        onClose();
        return;
      }
      if (data.emailDelivery === 'SENT') {
        toast.success('邀请已创建，邀请邮件已发送');
      } else if (data.emailDelivery === 'FAILED') {
        toast.warning('邀请已创建，但邀请邮件发送失败');
      } else {
        toast.success('邀请已创建');
      }
      onCreated(data);
    },
    onError: (error) => {
      const parsed = extractApiError(error, '创建邀请失败');
      let mapped = 0;
      for (const issue of parsed.details) {
        if (isTeamField(issue.field)) {
          setError(issue.field, { type: 'server', message: issue.message });
          mapped += 1;
        }
      }
      if (mapped === 0) setFormError(parsed.message);
      toast.error(parsed.message);
    },
  });

  const pending = inviteMutation.isPending;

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
      inviteMutation.mutate(values);
    },
    () => toast.error('请检查并修正标红的表单字段'),
  );

  const roleValue = watch('roleCode');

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
        aria-labelledby="invite-member-title"
        className="w-full max-w-lg rounded-lg border border-border bg-card shadow-xl"
      >
        <div className="flex items-start justify-between gap-4 border-b border-border px-6 py-4">
          <div className="flex items-start gap-3">
            <span className="mt-0.5 flex h-9 w-9 shrink-0 items-center justify-center rounded-md bg-secondary text-secondary-foreground">
              <MailPlus className="h-4 w-4" aria-hidden />
            </span>
            <div>
              <h2 id="invite-member-title" className="text-base font-semibold">
                邀请团队成员
              </h2>
              <p className="mt-0.5 text-xs text-muted-foreground">
                创建 7 天有效的一次性邀请链接，由受邀人自行设置登录密码。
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

        <form onSubmit={onSubmit} noValidate className="space-y-4 px-6 py-5">
          {formError ? <Alert variant="destructive">{formError}</Alert> : null}
          <Alert className="border-border bg-secondary/40 text-xs text-muted-foreground">
            创建后会生成 7 天有效的一次性邀请链接。若当前环境已启用 SMTP 邮件，系统会同时自动发送邀请邮件；否则请复制链接并通过安全渠道转交受邀人。
          </Alert>

          <div className="space-y-1.5">
            <Label htmlFor="invite-email" className="text-xs font-medium">
              邮箱<span className="ml-0.5 text-destructive">*</span>
            </Label>
            <Input
              id="invite-email"
              type="email"
              maxLength={254}
              placeholder="name@example.com"
              autoComplete="off"
              autoFocus
              disabled={pending}
              aria-invalid={Boolean(errors.email) || undefined}
              aria-describedby={errors.email ? 'invite-email-error' : undefined}
              {...register('email')}
            />
            {errors.email ? (
              <p id="invite-email-error" role="alert" className="text-xs text-destructive">
                {errors.email.message}
              </p>
            ) : null}
          </div>

          <div className="space-y-1.5">
            <Label htmlFor="invite-display-name" className="text-xs font-medium">
              姓名<span className="ml-0.5 text-destructive">*</span>
            </Label>
            <Input
              id="invite-display-name"
              maxLength={100}
              placeholder="例如：陈签派"
              autoComplete="off"
              disabled={pending}
              aria-invalid={Boolean(errors.displayName) || undefined}
              aria-describedby={errors.displayName ? 'invite-display-name-error' : undefined}
              {...register('displayName')}
            />
            {errors.displayName ? (
              <p id="invite-display-name-error" role="alert" className="text-xs text-destructive">
                {errors.displayName.message}
              </p>
            ) : null}
          </div>

          <div className="space-y-1.5">
            <Label htmlFor="invite-role" className="text-xs font-medium">
              角色<span className="ml-0.5 text-destructive">*</span>
            </Label>
            <Controller
              control={control}
              name="roleCode"
              render={({ field }) => (
                <Select
                  id="invite-role"
                  value={field.value}
                  onChange={field.onChange}
                  onBlur={field.onBlur}
                  disabled={pending}
                  aria-invalid={Boolean(errors.roleCode) || undefined}
                >
                  {TEAM_ROLE_CODES.map((code) => (
                    <option key={code} value={code}>
                      {TEAM_ROLE_LABELS[code]}（{code}）
                    </option>
                  ))}
                </Select>
              )}
            />
            <p className="text-xs text-muted-foreground">
              {TEAM_ROLE_DESCRIPTIONS[roleValue ?? 'DISPATCHER']}
            </p>
            {errors.roleCode ? (
              <p role="alert" className="text-xs text-destructive">
                {errors.roleCode.message}
              </p>
            ) : null}
          </div>

          <div className="flex justify-end gap-2 pt-2">
            <Button type="button" variant="outline" onClick={onClose} disabled={pending}>
              取消
            </Button>
            <Button type="submit" disabled={pending}>
              {pending ? <Loader2 className="h-4 w-4 animate-spin" aria-hidden /> : null}
              {pending ? '创建中…' : '创建邀请'}
            </Button>
          </div>
        </form>
      </div>
    </div>
  );
}
