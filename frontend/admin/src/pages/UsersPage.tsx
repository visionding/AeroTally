import { useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  Banner,
  Button,
  Card,
  Input,
  Layout,
  Modal,
  Popconfirm,
  Select,
  Table,
  Tag,
  Toast,
  Typography,
} from '@douyinfe/semi-ui';
import type { ColumnProps } from '@douyinfe/semi-ui/lib/es/table/interface';
import {
  createPlatformUser,
  listPlatformUsers,
  listRoles,
  resetPlatformUserPassword,
  updatePlatformUser,
  type PlatformUser,
  type Role,
  type UpdatePlatformUserRequest,
} from '@aerotally/api-client';
import { clearSession, useAuthStore } from '@/app/auth';
import { AdminHeader } from '@/components/AdminHeader';
import { resolveApiError } from '@/lib/api-error';
import { copyText, formatUtc } from '@/lib/format';

const { Content } = Layout;
const { Title, Text } = Typography;

const PERMISSION_LABELS: Record<string, string> = {
  'audit:read': '查看审计日志',
  'monitor:read': '查看运行监控',
  'navdata:read': '浏览航空数据',
  'navdata:write': '管理航空数据',
  'setting:manage': '管理系统配置',
  'tenant:manage': '管理租户与套餐',
};

const roleColumns: ColumnProps<Role>[] = [
  {
    title: '角色',
    dataIndex: 'name',
    width: 220,
    render: (_value, record) => (
      <span>
        <div>{record.name}</div>
        <Text type="tertiary" size="small">
          {record.code}
        </Text>
      </span>
    ),
  },
  {
    title: '范围',
    dataIndex: 'scope',
    width: 100,
    render: (value) => (value === 'PLATFORM' ? '平台' : '租户'),
  },
  {
    title: '权限',
    dataIndex: 'permissions',
    render: (value) => {
      const permissions = Array.isArray(value) ? (value as string[]) : [];
      if (permissions.length === 0) return '—';
      return (
        <span style={{ display: 'inline-flex', flexWrap: 'wrap', gap: '6px 10px' }}>
          {permissions.map((code) => (
            <span key={code} style={{ display: 'inline-flex', alignItems: 'center', gap: 4 }}>
              <Tag size="small">{PERMISSION_LABELS[code] ?? code}</Tag>
              <Text type="tertiary" size="small">
                {code}
              </Text>
            </span>
          ))}
        </span>
      );
    },
  },
];

export function UsersPage(): JSX.Element {
  const queryClient = useQueryClient();
  const me = useAuthStore((state) => state.me);
  const canManage = me?.permissions.includes('tenant:manage') ?? false;
  const canViewPlatformRoles = canManage && (me?.user.platformAdmin ?? false);
  const currentUserId = me?.user.id ?? '';

  const [qInput, setQInput] = useState('');
  const [status, setStatus] = useState<'ALL' | 'ACTIVE' | 'DISABLED'>('ALL');
  const [applied, setApplied] = useState<{
    q: string;
    status: 'ALL' | 'ACTIVE' | 'DISABLED';
  }>({ q: '', status: 'ALL' });
  const [page, setPage] = useState(1);
  const [size, setSize] = useState(20);

  const [createVisible, setCreateVisible] = useState(false);
  const [createEmail, setCreateEmail] = useState('');
  const [createName, setCreateName] = useState('');
  const [createError, setCreateError] = useState<string | null>(null);

  const [editing, setEditing] = useState<PlatformUser | null>(null);
  const [editName, setEditName] = useState('');
  const [editError, setEditError] = useState<string | null>(null);

  const [issued, setIssued] = useState<{
    title: string;
    heading: string;
    email: string;
    password: string;
    self: boolean;
  } | null>(null);

  const query = useQuery({
    queryKey: ['admin', 'users', applied, page, size],
    queryFn: () =>
      listPlatformUsers({
        ...(applied.q ? { q: applied.q } : {}),
        status: applied.status,
        page,
        size,
      }),
    enabled: canManage,
  });

  const rolesQuery = useQuery({
    queryKey: ['admin', 'roles', 'platform'],
    queryFn: async () => {
      const response = await listRoles({ scope: 'platform' });
      return response.data?.items ?? [];
    },
    enabled: canViewPlatformRoles,
  });

  const refresh = () => {
    void queryClient.invalidateQueries({ queryKey: ['admin', 'users'] });
  };

  const createMutation = useMutation({
    mutationFn: () =>
      createPlatformUser({
        email: createEmail.trim().toLowerCase(),
        displayName: createName.trim(),
      }),
    onSuccess: (response) => {
      setCreateVisible(false);
      setIssued({
        title: '平台用户已创建',
        heading: '初始密码（仅显示一次）',
        email: response.data.user.email,
        password: response.data.initialPassword,
        self: false,
      });
      setCreateEmail('');
      setCreateName('');
      setCreateError(null);
      setPage(1);
      refresh();
    },
    onError: (error) => setCreateError(resolveApiError(error, '创建平台用户失败')),
  });

  const updateMutation = useMutation({
    mutationFn: ({ id, request }: { id: string; request: UpdatePlatformUserRequest }) =>
      updatePlatformUser(id, request),
    onSuccess: () => {
      Toast.success('平台用户已更新');
      setEditing(null);
      setEditError(null);
      refresh();
    },
    onError: (error) => setEditError(resolveApiError(error, '更新平台用户失败')),
  });

  const resetMutation = useMutation({
    mutationFn: (user: PlatformUser) => resetPlatformUserPassword(user.id),
    onSuccess: (response, user) => {
      const isSelf = user.id === currentUserId;
      setIssued({
        title: isSelf ? '当前账号密码已重置' : '平台用户密码已重置',
        heading: '新密码（仅显示一次）',
        email: response.data.user.email,
        password: response.data.initialPassword,
        self: isSelf,
      });
      if (!isSelf) {
        refresh();
      }
    },
    onError: (error) => Toast.error(resolveApiError(error, '重置密码失败')),
  });

  const statusMutation = useMutation({
    mutationFn: ({ id, next }: { id: string; next: 'ACTIVE' | 'DISABLED' }) =>
      updatePlatformUser(id, { status: next }),
    onSuccess: (_response, variables) => {
      Toast.success(variables.next === 'DISABLED' ? '已禁用该平台用户' : '已启用该平台用户');
      refresh();
    },
    onError: (error) => Toast.error(resolveApiError(error, '更新用户状态失败')),
  });

  const handleSearch = () => {
    setApplied({ q: qInput.trim(), status });
    setPage(1);
  };

  const handleCopyIssued = async () => {
    if (!issued) return;
    const ok = await copyText(issued.password);
    if (ok) {
      Toast.success(issued.self ? '新密码已复制' : '初始密码已复制');
      return;
    }
    Toast.success(issued.self ? '复制失败，请手动记录新密码' : '复制失败，请手动记录初始密码');
  };

  const handleCloseIssued = () => {
    const wasSelf = issued?.self ?? false;
    setIssued(null);
    if (wasSelf) {
      clearSession();
    }
  };

  const columns: ColumnProps<PlatformUser>[] = [
    {
      title: '平台用户',
      dataIndex: 'displayName',
      width: 240,
      render: (_value, record) => (
        <span>
          <div>
            {record.displayName}
            {record.id === currentUserId ? (
              <Tag size="small" color="blue" style={{ marginLeft: 6 }}>
                当前账号
              </Tag>
            ) : null}
          </div>
          <Text type="tertiary" size="small">
            {record.email}
          </Text>
        </span>
      ),
    },
    {
      title: '角色',
      dataIndex: 'roles',
      width: 180,
      render: (value) => {
        const roles = Array.isArray(value) ? value : [];
        return (
          <span style={{ display: 'inline-flex', gap: 4 }}>
            {roles.map((role) => (
              <Tag key={String(role)} size="small">
                {role === 'PLATFORM_ADMIN' ? '平台管理员' : String(role)}
              </Tag>
            ))}
          </span>
        );
      },
    },
    {
      title: '状态',
      dataIndex: 'status',
      width: 100,
      render: (value) =>
        value === 'DISABLED' ? <Tag color="red">已禁用</Tag> : <Tag color="green">正常</Tag>,
    },
    {
      title: '创建时间（UTC）',
      dataIndex: 'createdAt',
      width: 200,
      render: (value) => formatUtc(value as string),
    },
    {
      title: '操作',
      dataIndex: 'id',
      width: 290,
      fixed: 'right',
      render: (_value, record) => (
        <span style={{ display: 'inline-flex', gap: 8 }}>
          <Button
            size="small"
            onClick={() => {
              setEditing(record);
              setEditName(record.displayName);
              setEditError(null);
            }}
          >
            编辑
          </Button>
          <Popconfirm
            title={
              record.id === currentUserId
                ? '重置当前登录账号的密码？'
                : '重置该平台用户的密码？'
            }
            content={
              record.id === currentUserId
                ? '重置后将生成新的一次性密码，并立即撤销当前会话；关闭密码窗口后需使用新密码重新登录。'
                : '重置后将生成新的一次性密码，该用户现有会话将被撤销，需使用新密码重新登录。'
            }
            onConfirm={() => resetMutation.mutate(record)}
          >
            <Button
              size="small"
              loading={resetMutation.isPending && resetMutation.variables?.id === record.id}
            >
              重置密码
            </Button>
          </Popconfirm>
          {record.id === currentUserId ? (
            <Button size="small" disabled>
              禁用
            </Button>
          ) : (
            <Popconfirm
              title={record.status === 'ACTIVE' ? '禁用该平台用户？' : '启用该平台用户？'}
              content={
                record.status === 'ACTIVE'
                  ? '禁用后该用户的现有会话将被撤销，且无法重新登录。'
                  : '启用后该用户可重新登录管理后台。'
              }
              onConfirm={() =>
                statusMutation.mutate({
                  id: record.id,
                  next: record.status === 'ACTIVE' ? 'DISABLED' : 'ACTIVE',
                })
              }
            >
              <Button
                size="small"
                type={record.status === 'ACTIVE' ? 'danger' : 'primary'}
                loading={statusMutation.isPending && statusMutation.variables?.id === record.id}
              >
                {record.status === 'ACTIVE' ? '禁用' : '启用'}
              </Button>
            </Popconfirm>
          )}
        </span>
      ),
    },
  ];

  const rows = query.data?.data.items ?? [];
  const total = query.data?.data.total ?? 0;
  const roles = rolesQuery.data ?? [];

  return (
    <Layout>
      <AdminHeader active="users" />
      <Content className="dashboard-content page-content">
        <Banner
          className="demo-notice"
          type="info"
          description="演示数据，非签派依据。平台用户可登录系统管理后台，权限由平台管理员角色决定；新建用户或重置密码生成的一次性密码仅显示一次。"
          closeIcon={null}
        />
        {!canManage ? (
          <Banner
            type="warning"
            description="当前账号缺少 tenant:manage 权限，无法管理平台用户。"
            closeIcon={null}
          />
        ) : (
          <Card
            title="平台用户"
            headerExtraContent={
              <Button theme="solid" type="primary" onClick={() => setCreateVisible(true)}>
                新建平台用户
              </Button>
            }
          >
            <div className="toolbar">
              <div className="toolbar-field" style={{ flex: 1, minWidth: 220 }}>
                <label htmlFor="user-q">姓名或邮箱</label>
                <Input
                  id="user-q"
                  value={qInput}
                  onChange={setQInput}
                  placeholder="搜索平台用户"
                  onEnterPress={handleSearch}
                />
              </div>
              <div className="toolbar-field">
                <label htmlFor="user-status">状态</label>
                <Select
                  id="user-status"
                  value={status}
                  style={{ width: 150 }}
                  optionList={[
                    { value: 'ALL', label: '全部' },
                    { value: 'ACTIVE', label: '正常' },
                    { value: 'DISABLED', label: '已禁用' },
                  ]}
                  onChange={(value) => setStatus(value as 'ALL' | 'ACTIVE' | 'DISABLED')}
                />
              </div>
              <div className="toolbar-actions">
                <Button theme="solid" type="primary" onClick={handleSearch}>
                  查询
                </Button>
                <Button
                  onClick={() => {
                    setQInput('');
                    setStatus('ALL');
                    setApplied({ q: '', status: 'ALL' });
                    setPage(1);
                  }}
                >
                  重置
                </Button>
              </div>
            </div>

            {query.error ? (
              <Banner
                type="danger"
                description={resolveApiError(query.error, '平台用户加载失败')}
                closeIcon={null}
                style={{ marginBottom: 12 }}
              />
            ) : null}

            <Table<PlatformUser>
              rowKey="id"
              columns={columns}
              dataSource={rows}
              loading={query.isLoading || query.isFetching}
              empty="暂无符合条件的平台用户"
              scroll={{ x: 900 }}
              pagination={{
                currentPage: page,
                pageSize: size,
                total,
                onPageChange: (nextPage: number) => setPage(nextPage),
                onPageSizeChange: (nextSize: number) => {
                  setSize(nextSize);
                  setPage(1);
                },
              }}
            />
          </Card>
        )}

        {canViewPlatformRoles ? (
          <Card title="平台角色与权限" style={{ marginTop: 16 }}>
            {rolesQuery.error ? (
              <Banner
                type="danger"
                description={resolveApiError(rolesQuery.error, '平台角色加载失败')}
                closeIcon={null}
                style={{ marginBottom: 12 }}
              />
            ) : null}
            <Table<Role>
              rowKey="code"
              columns={roleColumns}
              dataSource={roles}
              loading={rolesQuery.isLoading || rolesQuery.isFetching}
              empty="暂无平台角色"
              pagination={false}
            />
            <Text type="tertiary" size="small" style={{ display: 'block', marginTop: 12 }}>
              平台用户固定授予 PLATFORM_ADMIN 角色；角色编辑为后续项。
            </Text>
          </Card>
        ) : null}

        <Modal
          visible={createVisible}
          title="新建平台用户"
          width={520}
          confirmLoading={createMutation.isPending}
          okText="创建用户"
          cancelText="取消"
          onCancel={() => {
            if (createMutation.isPending) return;
            setCreateVisible(false);
            setCreateError(null);
          }}
          onOk={() => {
            setCreateError(null);
            if (!createEmail.trim() || !createName.trim()) {
              setCreateError('请填写邮箱与姓名');
              return;
            }
            createMutation.mutate();
          }}
        >
          {createError ? (
            <Banner
              type="danger"
              description={createError}
              closeIcon={null}
              style={{ marginBottom: 12 }}
            />
          ) : null}
          <div className="form-grid">
            <div className="form-field form-field-full">
              <label htmlFor="new-user-email">邮箱</label>
              <Input
                id="new-user-email"
                value={createEmail}
                onChange={setCreateEmail}
                placeholder="ops@aerotally.dev"
              />
            </div>
            <div className="form-field form-field-full">
              <label htmlFor="new-user-name">姓名</label>
              <Input
                id="new-user-name"
                value={createName}
                onChange={setCreateName}
                placeholder="如 运维主管"
                maxLength={100}
              />
            </div>
          </div>
          <Text type="tertiary" size="small" style={{ display: 'block', marginTop: 12 }}>
            新用户将自动获得 PLATFORM_ADMIN 角色，并生成一次性初始密码。
          </Text>
        </Modal>

        <Modal
          visible={editing !== null}
          title="编辑平台用户"
          width={460}
          confirmLoading={updateMutation.isPending}
          okText="保存"
          cancelText="取消"
          onCancel={() => {
            if (updateMutation.isPending) return;
            setEditing(null);
            setEditError(null);
          }}
          onOk={() => {
            setEditError(null);
            if (!editing) return;
            if (!editName.trim()) {
              setEditError('姓名不能为空');
              return;
            }
            updateMutation.mutate({ id: editing.id, request: { displayName: editName.trim() } });
          }}
        >
          {editError ? (
            <Banner
              type="danger"
              description={editError}
              closeIcon={null}
              style={{ marginBottom: 12 }}
            />
          ) : null}
          <div className="form-field">
            <label htmlFor="edit-user-name">姓名</label>
            <Input id="edit-user-name" value={editName} onChange={setEditName} maxLength={100} />
          </div>
        </Modal>

        <Modal
          visible={issued !== null}
          title={issued?.title}
          width={520}
          onCancel={handleCloseIssued}
          footer={
            <div style={{ display: 'flex', justifyContent: 'flex-end', gap: 8 }}>
              <Button onClick={() => void handleCopyIssued()}>复制一次性密码</Button>
              <Button theme="solid" type="primary" onClick={handleCloseIssued}>
                我已记录
              </Button>
            </div>
          }
        >
          <Title heading={6} style={{ marginTop: 0 }}>
            {issued?.heading}
          </Title>
          <Text type="tertiary" size="small">
            登录账号：{issued?.email}
          </Text>
          <div className="secret-box" style={{ marginTop: 12 }}>
            <span className="secret-value">{issued?.password}</span>
            <Text type="warning" size="small">
              {issued?.self
                ? '当前登录会话已失效，请立即复制并保存新密码；关闭本窗口后需使用新密码重新登录。'
                : '请立即通过安全渠道转交用户；关闭本窗口后无法再次查看。'}
            </Text>
          </div>
        </Modal>
      </Content>
    </Layout>
  );
}
