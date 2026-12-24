import { useMemo, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { toast } from 'sonner';
import {
  Check,
  Copy,
  KeyRound,
  Loader2,
  Power,
  PowerOff,
  RefreshCw,
  ShieldAlert,
  ShieldCheck,
  UserPlus,
  Users,
} from 'lucide-react';
import {
  listRoles,
  listTeamMembers,
  updateTeamMember,
  type AddTeamMemberResponse,
  type TeamMember,
  type UpdateTeamMemberRequest,
} from '@aerotally/api-client';
import { AddMemberDialog } from '@/components/team/AddMemberDialog';
import { ConfirmDialog } from '@/components/ConfirmDialog';
import { Pill } from '@/components/StatusBadge';
import { Alert } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { Select } from '@/components/ui/select';
import { extractApiError, resolveApiError } from '@/lib/api-error';
import { formatDateUtc, formatUtc } from '@/lib/format';
import { usePermission } from '@/lib/permissions';
import { cn } from '@/lib/utils';
import { useAuthStore } from '@/store/auth';
import { TEAM_ROLE_LABELS, type TeamRoleCode } from '@/pages/team-schema';

function roleLabel(code: string, fallback?: string): string {
  return TEAM_ROLE_LABELS[code as TeamRoleCode] ?? fallback ?? code;
}

export function TeamPage(): JSX.Element {
  const me = useAuthStore((state) => state.me);
  const canManage = usePermission('team:manage');
  const queryClient = useQueryClient();
  const [addOpen, setAddOpen] = useState(false);
  const [created, setCreated] = useState<AddTeamMemberResponse | null>(null);
  const [copied, setCopied] = useState(false);
  const [disableTarget, setDisableTarget] = useState<TeamMember | null>(null);
  const [pendingMemberId, setPendingMemberId] = useState<string | null>(null);

  const membersQuery = useQuery({
    queryKey: ['team', 'members'],
    queryFn: async () => {
      const response = await listTeamMembers();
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

  const members = useMemo(() => membersQuery.data ?? [], [membersQuery.data]);
  const roles = rolesQuery.data ?? [];
  const roleOptions = roles.length > 0
    ? roles.map((role) => ({ code: role.code, name: role.name }))
    : Object.entries(TEAM_ROLE_LABELS).map(([code, name]) => ({ code, name }));

  const activeMembers = members.filter((member) => member.status === 'ACTIVE');
  const activeAdminCount = activeMembers.filter(
    (member) => member.roleCode === 'TENANT_ADMIN',
  ).length;
  const disabledCount = members.length - activeMembers.length;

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
          <Button className="h-10 shrink-0 px-4" onClick={() => setAddOpen(true)}>
            <UserPlus className="h-4 w-4" aria-hidden />
            添加成员
          </Button>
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

      <Alert className="flex items-start gap-2 border-border bg-secondary/40 text-xs text-muted-foreground">
        <KeyRound className="mt-0.5 h-4 w-4 shrink-0" aria-hidden />
        <span>
          演示环境不发送邮件邀请：新增成员时一次性展示初始密码；停用或变更角色会立即使该成员已有会话失效。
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
    </div>
  );
}
