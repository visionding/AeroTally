import { useMemo, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { toast } from 'sonner';
import {
  Ban,
  Check,
  Copy,
  KeyRound,
  Link2,
  Loader2,
  MailPlus,
  Power,
  PowerOff,
  RefreshCw,
  ShieldAlert,
  ShieldCheck,
  UserPlus,
  Users,
  X,
} from 'lucide-react';
import {
  listRoles,
  listTeamInvitations,
  listTeamMembers,
  revokeTeamInvitation,
  updateTeamMember,
  type AddTeamMemberResponse,
  type CreateTeamInvitationResponse,
  type TeamInvitation,
  type TeamMember,
  type UpdateTeamMemberRequest,
} from '@aerotally/api-client';
import { AddMemberDialog } from '@/components/team/AddMemberDialog';
import { InviteMemberDialog } from '@/components/team/InviteMemberDialog';
import { ConfirmDialog } from '@/components/ConfirmDialog';
import { Pill } from '@/components/StatusBadge';
import { Alert } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { Select } from '@/components/ui/select';
import { extractApiError, resolveApiError } from '@/lib/api-error';
import { formatDateUtc, useFormatUtc } from '@/lib/format';
import { usePermission } from '@/lib/permissions';
import { cn } from '@/lib/utils';
import { useAuthStore } from '@/store/auth';
import { TEAM_ROLE_LABELS, type TeamRoleCode } from '@/pages/team-schema';

function roleLabel(code: string, fallback?: string): string {
  return TEAM_ROLE_LABELS[code as TeamRoleCode] ?? fallback ?? code;
}

const INVITATION_STATUS_META: Record<
  TeamInvitation['status'],
  { label: string; tone: 'warning' | 'success' | 'neutral' | 'danger' }
> = {
  PENDING: { label: '待接受', tone: 'warning' },
  ACCEPTED: { label: '已接受', tone: 'success' },
  REVOKED: { label: '已撤销', tone: 'neutral' },
  EXPIRED: { label: '已过期', tone: 'neutral' },
};

export function TeamPage(): JSX.Element {
  const formatUtc = useFormatUtc();
  const me = useAuthStore((state) => state.me);
  const canManage = usePermission('team:manage');
  const queryClient = useQueryClient();
  const [addOpen, setAddOpen] = useState(false);
  const [created, setCreated] = useState<AddTeamMemberResponse | null>(null);
  const [copied, setCopied] = useState(false);
  const [inviteOpen, setInviteOpen] = useState(false);
  const [inviteCreated, setInviteCreated] = useState<CreateTeamInvitationResponse | null>(null);
  const [inviteCopied, setInviteCopied] = useState(false);
  const [revokeTarget, setRevokeTarget] = useState<TeamInvitation | null>(null);
  const [disableTarget, setDisableTarget] = useState<TeamMember | null>(null);
  const [pendingMemberId, setPendingMemberId] = useState<string | null>(null);

  const membersQuery = useQuery({
    queryKey: ['team', 'members'],
    queryFn: async () => {
      const response = await listTeamMembers();
      return response.data?.items ?? [];
    },
  });

  const invitationsQuery = useQuery({
    queryKey: ['team', 'invitations'],
    queryFn: async () => {
      const response = await listTeamInvitations();
      return response.data?.items ?? [];
    },
  });

  const rolesQuery = useQuery({
    queryKey: ['roles', 'tenant'],
    queryFn: async () => {
      const response = await listRoles({ scope: 'tenant' });
      return response.data?.items ?? [];
    },
    staleTime: 60_000,
  });

  const updateMutation = useMutation({
    mutationFn: ({ id, body }: { id: string; body: UpdateTeamMemberRequest }) =>
      updateTeamMember(id, body),
    onMutate: ({ id }) => setPendingMemberId(id),
    onSuccess: async (response) => {
      await queryClient.invalidateQueries({ queryKey: ['team', 'members'] });
      const updated = response.data;
      toast.success(
        updated?.status === 'DISABLED' ? '成员已停用，其登录会话已失效' : '成员状态已更新',
      );
      setDisableTarget(null);
    },
    onError: (error) => {
      toast.error(extractApiError(error, '更新成员失败').message);
      setDisableTarget(null);
    },
    onSettled: () => setPendingMemberId(null),
  });

  const revokeMutation = useMutation({
    mutationFn: (id: string) => revokeTeamInvitation(id),
    onSuccess: async () => {
      await queryClient.invalidateQueries({ queryKey: ['team', 'invitations'] });
      toast.success('邀请已撤销，链接立即失效');
      setRevokeTarget(null);
    },
    onError: async (error) => {
      toast.error(extractApiError(error, '撤销邀请失败').message);
      setRevokeTarget(null);
      await queryClient.invalidateQueries({ queryKey: ['team', 'invitations'] });
    },
  });

  const members = useMemo(() => membersQuery.data ?? [], [membersQuery.data]);
  const invitations = useMemo(
    () => invitationsQuery.data ?? [],
    [invitationsQuery.data],
  );
  const roles = rolesQuery.data ?? [];
  const roleOptions = roles.length > 0
    ? roles.map((role) => ({ code: role.code, name: role.name }))
    : Object.entries(TEAM_ROLE_LABELS).map(([code, name]) => ({ code, name }));

  const activeMembers = members.filter((member) => member.status === 'ACTIVE');
  const activeAdminCount = activeMembers.filter(
    (member) => member.roleCode === 'TENANT_ADMIN',
  ).length;
  const disabledCount = members.length - activeMembers.length;

  const inviteLink = inviteCreated?.inviteToken
    ? `${window.location.origin}/accept-invite#token=${encodeURIComponent(inviteCreated.inviteToken)}`
    : '';

  const copyPassword = async () => {
    if (!created?.initialPassword) return;
    try {
      await navigator.clipboard.writeText(created.initialPassword);
      setCopied(true);
      toast.success('初始密码已复制到剪贴板');
      window.setTimeout(() => setCopied(false), 2000);
    } catch {
      toast.error('复制失败，请手动选择并复制密码');
    }
  };

  const copyInviteLink = async () => {
    if (!inviteLink) return;
    try {
      await navigator.clipboard.writeText(inviteLink);
      setInviteCopied(true);
      toast.success('邀请链接已复制到剪贴板');
      window.setTimeout(() => setInviteCopied(false), 2000);
    } catch {
      toast.error('复制失败，请手动选择并复制邀请链接');
    }
  };

  const changeRole = (member: TeamMember, roleCode: string) => {
    if (roleCode === member.roleCode) return;
    updateMutation.mutate({ id: member.id, body: { roleCode: roleCode as TeamRoleCode } });
  };

  const stats = [
    { label: '成员总数', value: members.length, icon: Users, tone: 'text-foreground' },
    { label: '启用中', value: activeMembers.length, icon: ShieldCheck, tone: 'text-success' },
    { label: '停用', value: disabledCount, icon: PowerOff, tone: 'text-muted-foreground' },
    { label: '租户管理员', value: activeAdminCount, icon: ShieldAlert, tone: 'text-warning' },
  ];

  return (
    <div className="w-full space-y-5">
      <section className="flex w-full flex-col gap-4 rounded-lg border border-border bg-card p-5 shadow-sm sm:flex-row sm:items-center sm:justify-between">
        <div className="min-w-0 space-y-1.5">
          <p className="text-xs uppercase tracking-[0.16em] text-muted-foreground">团队与权限</p>
          <h1 className="text-2xl font-semibold tracking-tight">团队成员</h1>
          <p className="text-sm text-muted-foreground">
            管理当前租户的成员、角色与账号启停；角色变更或停用后成员需重新登录。
          </p>
        </div>
        {canManage ? (
          <div className="flex shrink-0 flex-wrap items-center gap-2">
            <Button
              variant="outline"
              className="h-10 shrink-0 px-4"
              onClick={() => setAddOpen(true)}
            >
              <UserPlus className="h-4 w-4" aria-hidden />
              添加成员
            </Button>
            <Button
              className="h-10 shrink-0 px-4"
              onClick={() => {
                setInviteCopied(false);
                setInviteOpen(true);
              }}
            >
              <MailPlus className="h-4 w-4" aria-hidden />
              邀请成员
            </Button>
          </div>
        ) : (
          <Pill>仅可查看</Pill>
        )}
      </section>

      <div className="grid w-full grid-cols-2 gap-3 xl:grid-cols-4">
        {stats.map(({ label, value, icon: Icon, tone }) => (
          <div key={label} className="rounded-lg border border-border bg-card p-4 shadow-sm">
            <div className="flex items-center justify-between gap-2 text-xs text-muted-foreground">
              <span>{label}</span>
              <Icon className={cn('h-4 w-4', tone)} aria-hidden />
            </div>
            <p className="mt-2 text-2xl font-semibold tabular-nums tracking-tight">
              {membersQuery.isLoading ? (
                <Loader2 className="h-5 w-5 animate-spin text-muted-foreground" aria-hidden />
              ) : membersQuery.isError ? (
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
            <CardTitle className="text-base">成员列表</CardTitle>
            <CardDescription className="mt-1 text-xs">
              共 {members.length} 名成员；租户至少保留一名启用中的租户管理员。
            </CardDescription>
          </div>
          {membersQuery.isFetching ? (
            <Loader2 className="h-4 w-4 animate-spin text-muted-foreground" aria-hidden />
          ) : null}
        </CardHeader>
        <CardContent className="p-0">
          {membersQuery.isLoading ? (
            <div className="space-y-2 px-5 pb-5">
              {Array.from({ length: 4 }).map((_, index) => (
                <div key={index} className="h-12 animate-pulse rounded-md bg-secondary/60" />
              ))}
            </div>
          ) : membersQuery.isError ? (
            <div className="flex flex-col items-start gap-3 px-5 pb-5">
              <p className="text-sm text-destructive">
                {resolveApiError(membersQuery.error, '加载团队成员失败')}
              </p>
              <Button variant="outline" size="sm" onClick={() => void membersQuery.refetch()}>
                <RefreshCw className="h-3.5 w-3.5" aria-hidden />
                重试
              </Button>
            </div>
          ) : members.length === 0 ? (
            <div className="flex flex-col items-center gap-3 px-5 py-12 text-center">
              <Users className="h-8 w-8 text-muted-foreground/60" aria-hidden />
              <div>
                <p className="text-sm font-medium">暂无团队成员</p>
                <p className="mt-1 text-xs text-muted-foreground">添加第一名成员开始协作。</p>
              </div>
              {canManage ? (
                <Button size="sm" onClick={() => setAddOpen(true)}>
                  <UserPlus className="h-4 w-4" aria-hidden />
                  添加成员
                </Button>
              ) : null}
            </div>
          ) : (
            <div className="w-full overflow-x-auto">
              <table className="w-full min-w-[900px] text-sm">
                <thead className="bg-secondary/50 text-left text-xs text-muted-foreground">
                  <tr>
                    <th className="whitespace-nowrap px-5 py-2.5 font-medium">成员</th>
                    <th className="whitespace-nowrap px-4 py-2.5 font-medium">角色</th>
                    <th className="whitespace-nowrap px-4 py-2.5 font-medium">状态</th>
                    <th className="whitespace-nowrap px-4 py-2.5 font-medium">加入日期</th>
                    <th className="whitespace-nowrap px-5 py-2.5 text-right font-medium">操作</th>
                  </tr>
                </thead>
                <tbody>
                  {members.map((member) => {
                    const isSelf = member.userId === me?.user.id;
                    const isLastActiveAdmin =
                      member.roleCode === 'TENANT_ADMIN' &&
                      member.status === 'ACTIVE' &&
                      activeAdminCount <= 1;
                    const busy = pendingMemberId === member.id;
                    const roleSelectDisabled =
                      !canManage || isSelf || busy || isLastActiveAdmin;
                    return (
                      <tr
                        key={member.id}
                        className="border-t border-border/70 align-middle transition-colors hover:bg-secondary/20"
                      >
                        <td className="px-5 py-3">
                          <div className="flex items-center gap-2.5">
                            <span className="flex h-8 w-8 shrink-0 items-center justify-center rounded-full bg-secondary text-xs font-semibold text-secondary-foreground">
                              {(member.displayName || member.email).slice(0, 1).toUpperCase()}
                            </span>
                            <div className="min-w-0">
                              <div className="flex items-center gap-1.5">
                                <span className="truncate font-medium">{member.displayName}</span>
                                {isSelf ? <Pill tone="info">当前账号</Pill> : null}
                              </div>
                              <p className="truncate text-xs text-muted-foreground">{member.email}</p>
                            </div>
                          </div>
                        </td>
                        <td className="px-4 py-3">
                          {canManage ? (
                            <Select
                              aria-label={`修改 ${member.displayName} 的角色`}
                              value={member.roleCode}
                              disabled={roleSelectDisabled}
                              className="h-9 w-[160px] text-xs"
                              onChange={(event) => changeRole(member, event.target.value)}
                            >
                              {roleOptions.map((option) => (
                                <option key={option.code} value={option.code}>
                                  {option.name}
                                </option>
                              ))}
                              {!roleOptions.some((option) => option.code === member.roleCode) ? (
                                <option value={member.roleCode}>{roleLabel(member.roleCode)}</option>
                              ) : null}
                            </Select>
                          ) : (
                            <Pill tone={member.roleCode === 'TENANT_ADMIN' ? 'info' : 'neutral'}>
                              {roleLabel(member.roleCode, member.roleName)}
                            </Pill>
                          )}
                        </td>
                        <td className="px-4 py-3">
                          <Pill tone={member.status === 'ACTIVE' ? 'success' : 'neutral'}>
                            {member.status === 'ACTIVE' ? '启用' : '停用'}
                          </Pill>
                        </td>
                        <td className="whitespace-nowrap px-4 py-3 text-xs tabular-nums text-muted-foreground">
                          {formatDateUtc(member.joinedAt)}
                          <span className="ml-1.5 hidden text-[11px] opacity-70 lg:inline">
                            {formatUtc(member.joinedAt)}
                          </span>
                        </td>
                        <td className="whitespace-nowrap px-5 py-3 text-right">
                          {canManage ? (
                            <div className="inline-flex items-center justify-end gap-1">
                              {busy ? (
                                <Loader2 className="mr-1 h-3.5 w-3.5 animate-spin text-muted-foreground" aria-hidden />
                              ) : null}
                              {member.status === 'ACTIVE' ? (
                                <Button
                                  variant="outline"
                                  size="sm"
                                  className="h-8 text-xs"
                                  disabled={isSelf || isLastActiveAdmin || busy}
                                  title={
                                    isSelf
                                      ? '不能停用自己的账号'
                                      : isLastActiveAdmin
                                        ? '租户至少保留一名启用中的租户管理员'
                                        : undefined
                                  }
                                  onClick={() => setDisableTarget(member)}
                                >
                                  <PowerOff className="h-3.5 w-3.5" aria-hidden />
                                  停用
                                </Button>
                              ) : (
                                <Button
                                  variant="outline"
                                  size="sm"
                                  className="h-8 text-xs"
                                  disabled={busy}
                                  onClick={() =>
                                    updateMutation.mutate({
                                      id: member.id,
                                      body: { status: 'ACTIVE' },
                                    })
                                  }
                                >
                                  <Power className="h-3.5 w-3.5" aria-hidden />
                                  启用
                                </Button>
                              )}
                            </div>
                          ) : (
                            <span className="text-xs text-muted-foreground">—</span>
                          )}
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
            <CardTitle className="text-base">成员邀请</CardTitle>
            <CardDescription className="mt-1 text-xs">
              共 {invitations.length} 条邀请；邀请链接 7 天有效，受邀人设置密码后自动加入租户。
            </CardDescription>
          </div>
          {invitationsQuery.isFetching ? (
            <Loader2 className="h-4 w-4 animate-spin text-muted-foreground" aria-hidden />
          ) : null}
        </CardHeader>
        <CardContent className="p-0">
          {invitationsQuery.isLoading ? (
            <div className="space-y-2 px-5 pb-5">
              {Array.from({ length: 2 }).map((_, index) => (
                <div key={index} className="h-12 animate-pulse rounded-md bg-secondary/60" />
              ))}
            </div>
          ) : invitationsQuery.isError ? (
            <div className="flex flex-col items-start gap-3 px-5 pb-5">
              <p className="text-sm text-destructive">
                {resolveApiError(invitationsQuery.error, '加载成员邀请失败')}
              </p>
              <Button variant="outline" size="sm" onClick={() => void invitationsQuery.refetch()}>
                <RefreshCw className="h-3.5 w-3.5" aria-hidden />
                重试
              </Button>
            </div>
          ) : invitations.length === 0 ? (
            <div className="flex flex-col items-center gap-3 px-5 py-10 text-center">
              <MailPlus className="h-8 w-8 text-muted-foreground/60" aria-hidden />
              <div>
                <p className="text-sm font-medium">暂无成员邀请</p>
                <p className="mt-1 text-xs text-muted-foreground">
                  邀请成员后会生成一次性邀请链接，并在此展示接受状态。
                </p>
              </div>
              {canManage ? (
                <Button
                  size="sm"
                  onClick={() => {
                    setInviteCopied(false);
                    setInviteOpen(true);
                  }}
                >
                  <MailPlus className="h-4 w-4" aria-hidden />
                  邀请成员
                </Button>
              ) : null}
            </div>
          ) : (
            <div className="w-full overflow-x-auto">
              <table className="w-full min-w-[860px] text-sm">
                <thead className="bg-secondary/50 text-left text-xs text-muted-foreground">
                  <tr>
                    <th className="whitespace-nowrap px-5 py-2.5 font-medium">受邀人</th>
                    <th className="whitespace-nowrap px-4 py-2.5 font-medium">角色</th>
                    <th className="whitespace-nowrap px-4 py-2.5 font-medium">状态</th>
                    <th className="whitespace-nowrap px-4 py-2.5 font-medium">过期时间</th>
                    <th className="whitespace-nowrap px-4 py-2.5 font-medium">创建时间</th>
                    <th className="whitespace-nowrap px-5 py-2.5 text-right font-medium">操作</th>
                  </tr>
                </thead>
                <tbody>
                  {invitations.map((invitation) => {
                    const statusMeta = INVITATION_STATUS_META[invitation.status];
                    const canRevoke = canManage && invitation.status === 'PENDING';
                    return (
                      <tr
                        key={invitation.id}
                        className="border-t border-border/70 align-middle transition-colors hover:bg-secondary/20"
                      >
                        <td className="px-5 py-3">
                          <div className="min-w-0">
                            <div className="truncate font-medium">{invitation.displayName}</div>
                            <p className="truncate text-xs text-muted-foreground">
                              {invitation.email}
                            </p>
                          </div>
                        </td>
                        <td className="px-4 py-3">
                          <Pill tone={invitation.roleCode === 'TENANT_ADMIN' ? 'info' : 'neutral'}>
                            {roleLabel(invitation.roleCode, invitation.roleName)}
                          </Pill>
                        </td>
                        <td className="px-4 py-3">
                          <Pill tone={statusMeta.tone}>{statusMeta.label}</Pill>
                        </td>
                        <td className="whitespace-nowrap px-4 py-3 text-xs tabular-nums text-muted-foreground">
                          {formatDateUtc(invitation.expiresAt)}
                          <span className="ml-1.5 hidden text-[11px] opacity-70 lg:inline">
                            {formatUtc(invitation.expiresAt)}
                          </span>
                        </td>
                        <td className="whitespace-nowrap px-4 py-3 text-xs tabular-nums text-muted-foreground">
                          {formatDateUtc(invitation.createdAt)}
                          <span className="ml-1.5 hidden text-[11px] opacity-70 lg:inline">
                            {formatUtc(invitation.createdAt)}
                          </span>
                        </td>
                        <td className="whitespace-nowrap px-5 py-3 text-right">
                          {canRevoke ? (
                            <Button
                              variant="outline"
                              size="sm"
                              className="h-8 text-xs"
                              disabled={revokeMutation.isPending}
                              onClick={() => setRevokeTarget(invitation)}
                            >
                              <Ban className="h-3.5 w-3.5" aria-hidden />
                              撤销
                            </Button>
                          ) : (
                            <span className="text-xs text-muted-foreground">—</span>
                          )}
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
        <KeyRound className="mt-0.5 h-4 w-4 shrink-0" aria-hidden />
        <span>
          邮件邀请会生成一次性邀请链接（7 天有效）；服务端启用邮件后会自动发送邀请邮件，否则请复制链接通过安全渠道转交受邀人。也可直接添加成员并一次性展示初始密码。停用或变更角色会立即使该成员已有会话失效。
        </span>
      </Alert>

      {addOpen ? (
        <AddMemberDialog
          onClose={() => setAddOpen(false)}
          onCreated={(result) => {
            setAddOpen(false);
            setCopied(false);
            setCreated(result);
          }}
        />
      ) : null}

      {inviteOpen ? (
        <InviteMemberDialog
          onClose={() => setInviteOpen(false)}
          onCreated={(result) => {
            setInviteOpen(false);
            setInviteCopied(false);
            setInviteCreated(result);
          }}
        />
      ) : null}

      {inviteCreated?.invitation ? (
        <div
          className="fixed inset-0 z-50 flex items-center justify-center bg-ink/40 p-4"
          onMouseDown={(event) => {
            if (event.target === event.currentTarget) setInviteCreated(null);
          }}
        >
          <div
            role="dialog"
            aria-modal="true"
            aria-labelledby="invite-created-title"
            className="w-full max-w-lg rounded-lg border border-border bg-card shadow-xl"
          >
            <div className="flex items-start justify-between gap-4 border-b border-border px-6 py-4">
              <div className="flex items-start gap-3">
                <span className="mt-0.5 flex h-9 w-9 shrink-0 items-center justify-center rounded-md bg-success/10 text-success">
                  <Link2 className="h-4 w-4" aria-hidden />
                </span>
                <div>
                  <h2 id="invite-created-title" className="text-base font-semibold">
                    邀请已创建 · 邀请链接仅显示一次
                  </h2>
                  <p className="mt-0.5 text-xs text-muted-foreground">
                    {inviteCreated.invitation.displayName}（{inviteCreated.invitation.email}）·{' '}
                    {roleLabel(
                      inviteCreated.invitation.roleCode,
                      inviteCreated.invitation.roleName,
                    )}{' '}
                    · 有效期至 {formatUtc(inviteCreated.invitation.expiresAt)}
                  </p>
                </div>
              </div>
              <button
                type="button"
                aria-label="关闭弹窗"
                className="rounded p-1 text-muted-foreground transition-colors hover:bg-secondary hover:text-foreground"
                onClick={() => setInviteCreated(null)}
              >
                <X className="h-4 w-4" aria-hidden />
              </button>
            </div>
            <div className="space-y-4 px-6 py-5">
              {inviteCreated.emailDelivery === 'SENT' ? (
                <Alert variant="success">
                  邀请邮件已发送至 {inviteCreated.invitation.email}。邀请链接仅显示一次，也可复制下方链接作为备用。
                </Alert>
              ) : inviteCreated.emailDelivery === 'FAILED' ? (
                <Alert variant="warning">
                  邀请已创建，但邀请邮件发送失败。请立即复制下方链接并通过安全渠道发送给受邀人；关闭本窗口后将无法再次查看该链接。
                </Alert>
              ) : (
                <Alert variant="warning">
                  当前环境未启用邮件发送，请立即复制邀请链接并通过安全渠道发送给受邀人。关闭本窗口后将无法再次查看该链接；如需重新生成，请撤销当前邀请后重新创建。
                </Alert>
              )}
              <div className="space-y-1.5">
                <p className="text-xs font-medium text-muted-foreground">邀请链接</p>
                <div className="flex items-center gap-2 rounded-md border border-border bg-secondary/40 p-2">
                  <code
                    data-testid="invite-link"
                    className="min-w-0 flex-1 select-all break-all px-2 font-mono text-xs"
                  >
                    {inviteLink}
                  </code>
                  <Button
                    type="button"
                    variant="outline"
                    size="sm"
                    className="shrink-0"
                    onClick={() => void copyInviteLink()}
                  >
                    {inviteCopied ? (
                      <Check className="h-3.5 w-3.5 text-success" aria-hidden />
                    ) : (
                      <Copy className="h-3.5 w-3.5" aria-hidden />
                    )}
                    {inviteCopied ? '已复制' : '复制链接'}
                  </Button>
                </div>
              </div>
              <div className="flex justify-end">
                <Button onClick={() => setInviteCreated(null)}>我已复制，关闭</Button>
              </div>
            </div>
          </div>
        </div>
      ) : null}

      {created?.member && created.initialPassword ? (
        <div
          className="fixed inset-0 z-50 flex items-center justify-center bg-ink/40 p-4"
          onMouseDown={(event) => {
            if (event.target === event.currentTarget) setCreated(null);
          }}
        >
          <div
            role="dialog"
            aria-modal="true"
            aria-labelledby="member-created-title"
            className="w-full max-w-lg rounded-lg border border-border bg-card shadow-xl"
          >
            <div className="flex items-start gap-3 border-b border-border px-6 py-4">
              <span className="mt-0.5 flex h-9 w-9 shrink-0 items-center justify-center rounded-md bg-success/10 text-success">
                <KeyRound className="h-4 w-4" aria-hidden />
              </span>
              <div>
                <h2 id="member-created-title" className="text-base font-semibold">
                  成员已添加 · 初始密码仅显示一次
                </h2>
                <p className="mt-0.5 text-xs text-muted-foreground">
                  {created.member.displayName}（{created.member.email}）·{' '}
                  {roleLabel(created.member.roleCode, created.member.roleName)}
                </p>
              </div>
            </div>
            <div className="space-y-4 px-6 py-5">
              <Alert variant="warning">
                请立即复制并通过安全渠道告知成员本人。关闭本窗口后将无法再次查看该初始密码。
              </Alert>
              <div className="space-y-1.5">
                <p className="text-xs font-medium text-muted-foreground">初始密码</p>
                <div className="flex items-center gap-2 rounded-md border border-border bg-secondary/40 p-2">
                  <code
                    data-testid="initial-password"
                    className="min-w-0 flex-1 select-all break-all px-2 font-mono text-base font-semibold tracking-wide"
                  >
                    {created.initialPassword}
                  </code>
                  <Button type="button" variant="outline" size="sm" onClick={() => void copyPassword()}>
                    {copied ? (
                      <Check className="h-3.5 w-3.5 text-success" aria-hidden />
                    ) : (
                      <Copy className="h-3.5 w-3.5" aria-hidden />
                    )}
                    {copied ? '已复制' : '复制密码'}
                  </Button>
                </div>
              </div>
              <div className="flex justify-end">
                <Button onClick={() => setCreated(null)}>我已保存，关闭</Button>
              </div>
            </div>
          </div>
        </div>
      ) : null}

      <ConfirmDialog
        open={disableTarget !== null}
        title="停用成员"
        description={
          disableTarget
            ? `停用 ${disableTarget.displayName}（${disableTarget.email}）后，其 refresh token 将被立即吊销，现有访问令牌也会失效；可稍后重新启用。`
            : ''
        }
        confirmLabel="确认停用"
        tone="destructive"
        busy={updateMutation.isPending}
        onConfirm={() => {
          if (!disableTarget) return;
          updateMutation.mutate({ id: disableTarget.id, body: { status: 'DISABLED' } });
        }}
        onCancel={() => setDisableTarget(null)}
      />

      <ConfirmDialog
        open={revokeTarget !== null}
        title="撤销邀请"
        description={
          revokeTarget
            ? `撤销对 ${revokeTarget.displayName}（${revokeTarget.email}）的邀请后，该邀请链接将立即失效，无法再用于加入租户。`
            : ''
        }
        confirmLabel="确认撤销"
        tone="destructive"
        busy={revokeMutation.isPending}
        onConfirm={() => {
          if (!revokeTarget) return;
          revokeMutation.mutate(revokeTarget.id);
        }}
        onCancel={() => setRevokeTarget(null)}
      />
    </div>
  );
}
