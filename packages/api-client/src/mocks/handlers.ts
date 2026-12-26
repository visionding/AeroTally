import { http, HttpResponse } from 'msw';
import demoData from '../../../../fixtures/auth/demo-accounts.json';
import type {
  AdminTenant,
  ApiUsageRow,
  CalcFailure,
  CalcStats,
  DashboardKpis,
  DashboardSummary,
  MonitorApiUsage,
  MonitorCalcTasks,
  MonitorCycle,
  MonitorJobList,
  MonitorOverview,
  ServiceHealth,
  SyncJob,
  AuthSession,
  AuthSessionResult,
  ErrorResponse,
  LoginRequest,
  LoginResult,
  MeResponse,
  MeResult,
  MessageResult,
  Notification,
  PlatformUser,
  SsoProviderListResult,
  SsoStartResult,
  SubscriptionOrder,
  SubscriptionOrderListResult,
  SubscriptionOrderResult,
  SubscriptionPlan,
  SubscriptionPlanListResult,
  SubscriptionPlanResult,
  SubscriptionRecord,
  SubscriptionRecordPageResult,
  SystemSettings,
  TeamInvitation,
  TeamInvitationRoleCode,
  TeamInvitationStatus,
  SelectTenantRequest,
  TenantOption,
  TenantRef,
  UserSummary,
  ApiKey,
  ApiKeyScope,
  AuditLogEntry,
  AuditLogPageResult,
  AuditLogResult,
  AuditLogSearchRequest,
  Webhook,
  WebhookEvent,
} from '../generated/model';
import type {
  BatchCreateFlightPlanRequest,
  CalcJob,
  CalculationResultView,
  CreateFleetAircraftRequest,
  CreateFlightPlanRequest,
  FleetAircraft,
  FleetAircraftList,
  FlightPlanDetail,
  FlightPlanInput,
  FlightPlanListItem,
  CompareMetric,
  CompareLegDiff,
  CompareAlternateDiff,
  FlightPlanCompare,
  PlanVersionDetail,
  PlanVersionSummary,
  UpdateFleetAircraftRequest,
  UpdateFlightPlanRequest,
} from '../generated/flightplan-model';
import type {
  AircraftTypeUpsertRequest,
  AirwayDetail,
  AirwayUpsertRequest,
  AiracCycleSummary,
  AiracImportError,
  AiracImportJob,
  AirportDetail,
  AirportSummary,
  AirportUpsertRequest,
  FuelPolicyUpsertRequest,
  Waypoint,
  WaypointUpsertRequest,
} from '../generated/navdata-model';
import type { Sigmet } from '../generated/aero-info-model';
import {
  MOCK_AIRCRAFT_TYPES,
  MOCK_AIRPORTS,
  MOCK_AIRWAYS,
  MOCK_FUEL_POLICIES,
  MOCK_NAVDATA_CYCLE,
  MOCK_WAYPOINTS,
} from './navdata-fixtures';
import {
  buildMockCalculation,
  validatePlanInput,
  type MockValidationIssue,
} from './mock-calculation';
import { MOCK_FLEET_AIRCRAFT, type MockFleetAircraft } from './fleet-fixtures';

interface DemoMembership {
  membershipId: string;
  accessToken: string;
  tenant: TenantRef;
  roleCode: string;
  permissions: string[];
}

interface DemoAccount {
  email: string;
  password: string;
  accessToken: string | null;
  user: UserSummary;
  tenant: TenantRef | null;
  roles: string[];
  permissions: string[];
  memberships: DemoMembership[];
}

const accounts = demoData.accounts as DemoAccount[];
const TRACE_ID = 'mock-trace-id-0001';
const SELECTION_TOKEN = 'mock-selection-token:usr_5';

const REFRESH_STORAGE_KEY = 'aerotally.mock.refresh';

let refreshAccount: DemoAccount | null = null;
let refreshMembershipId: string | null = null;

const mockAuditLogs: AuditLogEntry[] = [
  {
    id: 'aud_5',
    tenantId: 'tn_1',
    tenantCode: 'demo',
    tenantName: '云途航空',
    actorId: 'usr_2',
    actorEmail: 'admin@demo.aero',
    actorName: '张运营',
    action: 'team.invitation.created',
    resourceType: 'team_invitation',
    resourceId: 'inv_1',
    result: 'SUCCESS',
    traceId: TRACE_ID,
    detail: { email: 'invitee@demo.aero', roleCode: 'DISPATCHER', emailDelivery: 'DISABLED' },
    createdAt: '2026-12-24T02:42:00Z',
  },
  {
    id: 'aud_4',
    tenantId: 'tn_1',
    tenantCode: 'demo',
    tenantName: '云途航空',
    actorId: 'usr_2',
    actorEmail: 'admin@demo.aero',
    actorName: '张运营',
    action: 'login.success',
    resourceType: 'user',
    resourceId: 'usr_2',
    result: 'SUCCESS',
    traceId: TRACE_ID,
    detail: {
      email: 'admin@demo.aero',
      tenantCode: 'demo',
      clientIp: '127.0.0.1',
      platformAdmin: false,
    },
    createdAt: '2026-12-24T02:30:00Z',
  },
  {
    id: 'aud_3',
    tenantId: 'tn_1',
    tenantCode: 'demo',
    tenantName: '云途航空',
    actorId: 'usr_3',
    actorEmail: 'dispatcher@demo.aero',
    actorName: '李签派',
    action: 'login.failure',
    resourceType: 'user',
    resourceId: 'usr_3',
    result: 'FAILURE',
    traceId: TRACE_ID,
    detail: {
      email: 'dispatcher@demo.aero',
      clientIp: '10.20.30.40',
      reason: 'INVALID_CREDENTIALS',
    },
    createdAt: '2026-12-23T15:12:00Z',
  },
  {
    id: 'aud_2',
    tenantId: 'tn_2',
    tenantCode: 'north',
    tenantName: '北域通航',
    actorId: 'usr_5',
    actorEmail: 'admin@north.aero',
    actorName: '王管理',
    action: 'login.success',
    resourceType: 'user',
    resourceId: 'usr_5',
    result: 'SUCCESS',
    traceId: TRACE_ID,
    detail: {
      email: 'admin@north.aero',
      tenantCode: 'north',
      clientIp: '10.20.30.41',
      platformAdmin: false,
    },
    createdAt: '2026-12-23T08:10:00Z',
  },
  {
    id: 'aud_1',
    actorId: 'usr_1',
    actorEmail: 'admin@aerotally.dev',
    actorName: '平台管理员',
    action: 'login.success',
    resourceType: 'user',
    resourceId: 'usr_1',
    result: 'SUCCESS',
    traceId: TRACE_ID,
    detail: { email: 'admin@aerotally.dev', clientIp: '127.0.0.1', platformAdmin: true },
    createdAt: '2026-12-22T01:00:00Z',
  },
];

function auditCsvCell(value: string): string {
  let text = value;
  if (text && ['=', '+', '-', '@', '\t', '\r'].includes(text.charAt(0))) {
    text = `'${text}`;
  }
  if (/[",\n\r]/.test(text)) return `"${text.replace(/"/g, '""')}"`;
  return text;
}

function filterMockAuditLogs(request: AuditLogSearchRequest): AuditLogEntry[] {
  const actionPrefix = (request.actionPrefix ?? '').trim();
  const resourceType = (request.resourceType ?? '').trim();
  const actor = (request.actor ?? '').trim().toLowerCase();
  const q = (request.q ?? '').trim().toLowerCase();
  const from = request.from ? new Date(request.from).getTime() : null;
  const to = request.to ? new Date(request.to).getTime() : null;
  return mockAuditLogs
    .filter((entry) => {
      if (request.tenantId && entry.tenantId !== request.tenantId) return false;
      if (actionPrefix && !entry.action.startsWith(actionPrefix)) return false;
      if (resourceType && entry.resourceType !== resourceType) return false;
      if (actor && (entry.actorEmail ?? '').toLowerCase() !== actor) return false;
      const created = new Date(entry.createdAt).getTime();
      if (from !== null && created < from) return false;
      if (to !== null && created > to) return false;
      if (q) {
        const haystack = [
          entry.action,
          entry.resourceType,
          entry.resourceId,
          entry.traceId,
          entry.actorEmail,
          entry.actorName,
          entry.tenantCode,
          entry.tenantName,
          JSON.stringify(entry.detail),
        ]
          .filter(Boolean)
          .join(' ')
          .toLowerCase();
        if (!haystack.includes(q)) return false;
      }
      return true;
    })
    .sort((a, b) => b.createdAt.localeCompare(a.createdAt) || b.id.localeCompare(a.id));
}

function authenticateAudit(request: Request): { me: MeResponse } | Response {
  const found = findByAccessToken(bearer(request));
  if (!found) {
    return error(401, 'UNAUTHORIZED', '未认证或登录已失效');
  }
  const me = meFor(found.account, found.membership);
  if (!me.permissions.includes('audit:read')) {
    return error(403, 'FORBIDDEN', '缺少 audit:read 权限');
  }
  return { me };
}

function readStoredRefresh(): { email: string; membershipId: string | null } | null {
  if (typeof sessionStorage === 'undefined') return null;
  try {
    const raw = sessionStorage.getItem(REFRESH_STORAGE_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw) as { email?: unknown; membershipId?: unknown };
    if (typeof parsed.email !== 'string') return null;
    return {
      email: parsed.email,
      membershipId: typeof parsed.membershipId === 'string' ? parsed.membershipId : null,
    };
  } catch {
    return null;
  }
}

function restoreRefresh(): void {
  const stored = readStoredRefresh();
  if (!stored) return;
  const account = accounts.find((item) => item.email === stored.email);
  if (!account) return;
  refreshAccount = account;
  refreshMembershipId = stored.membershipId;
}

function clearRefresh(): void {
  refreshAccount = null;
  refreshMembershipId = null;
  if (typeof sessionStorage === 'undefined') return;
  try {
    sessionStorage.removeItem(REFRESH_STORAGE_KEY);
  } catch {
    // ignore storage failures (private mode etc.)
  }
}

function ok<T>(data: T): { code: string; message: string; data: T; traceId: string } {
  return { code: 'OK', message: 'success', data, traceId: TRACE_ID };
}

function error(
  status: number,
  code: string,
  message: string,
  details: ErrorResponse['details'] = [],
) {
  const body: ErrorResponse = { code, message, details, traceId: TRACE_ID };
  return HttpResponse.json(body, { status });
}

function meFor(account: DemoAccount, membership?: DemoMembership): MeResponse {
  const membershipTenant = membership?.tenant ?? account.tenant ?? undefined;
  return {
    user: account.user,
    ...(membershipTenant ? { tenant: membershipTenant } : {}),
    roles: membership ? [membership.roleCode] : account.roles,
    permissions: membership ? membership.permissions : account.permissions,
  };
}

function sessionFor(account: DemoAccount, membership?: DemoMembership): AuthSession {
  const accessToken = membership?.accessToken ?? account.accessToken ?? '';
  return {
    accessToken,
    tokenType: 'Bearer',
    expiresIn: 900,
    me: meFor(account, membership),
  };
}

function sessionResult(session: AuthSession): AuthSessionResult {
  return ok(session);
}

function rememberRefresh(account: DemoAccount, membership?: DemoMembership): void {
  refreshAccount = account;
  refreshMembershipId = membership?.membershipId ?? null;
  if (typeof sessionStorage === 'undefined') return;
  try {
    sessionStorage.setItem(
      REFRESH_STORAGE_KEY,
      JSON.stringify({ email: account.email, membershipId: refreshMembershipId }),
    );
  } catch {
    // ignore storage failures (private mode etc.)
  }
}

function findByAccessToken(
  token: string | null,
): { account: DemoAccount; membership?: DemoMembership } | null {
  if (!token) return null;
  for (const account of accounts) {
    if (account.accessToken === token) return { account };
    for (const membership of account.memberships) {
      if (membership.accessToken === token) return { account, membership };
    }
  }
  return null;
}

function bearer(request: Request): string | null {
  const header = request.headers.get('Authorization');
  if (!header?.startsWith('Bearer ')) return null;
  return header.slice('Bearer '.length);
}

interface MockActor {
  me: MeResponse;
  tenantCode: string;
  userId: string;
}

function isActor(value: MockActor | ReturnType<typeof error>): value is MockActor {
  return !(value instanceof Response);
}

function authenticate(request: Request, permission?: string): MockActor | ReturnType<typeof error> {
  const found = findByAccessToken(bearer(request));
  if (!found) {
    return error(401, 'UNAUTHORIZED', '未认证或登录已失效');
  }
  const me = meFor(found.account, found.membership);
  const tenantCode = me.tenant?.code ?? '';
  if (!tenantCode) {
    return error(403, 'FORBIDDEN', '请先选择租户');
  }
  if (permission && !me.permissions.includes(permission)) {
    return error(403, 'FORBIDDEN', `缺少 ${permission} 权限`);
  }
  return { me, tenantCode, userId: me.user.id };
}

function validationError(issues: MockValidationIssue[]) {
  return error(
    400,
    'VALIDATION_ERROR',
    '请求参数校验失败',
    issues.map((issue) => ({ field: issue.field, message: issue.message })),
  );
}

interface MockTeamMember {
  id: string;
  tenantCode: string;
  userId: string;
  email: string;
  displayName: string;
  roleCode: string;
  roleName: string;
  status: 'ACTIVE' | 'DISABLED';
  joinedAt: string;
}

const TENANT_ROLES = [
  {
    code: 'TENANT_ADMIN',
    name: '租户管理员',
    scope: 'TENANT',
    permissions: [
      'developer:manage',
      'fleet:read',
      'fleet:write',
      'flightplan:create',
      'flightplan:delete',
      'flightplan:export',
      'flightplan:read',
      'flightplan:update',
      'navdata:read',
      'subscription:manage',
      'subscription:read',
      'team:manage',
      'team:read',
    ],
  },
  {
    code: 'DISPATCHER',
    name: '签派员',
    scope: 'TENANT',
    permissions: [
      'fleet:read',
      'flightplan:create',
      'flightplan:delete',
      'flightplan:export',
      'flightplan:read',
      'flightplan:update',
      'navdata:read',
    ],
  },
  {
    code: 'VIEWER',
    name: '只读成员',
    scope: 'TENANT',
    permissions: ['fleet:read', 'flightplan:read', 'navdata:read'],
  },
];

const PLATFORM_ROLES = [
  {
    code: 'PLATFORM_ADMIN',
    name: '平台管理员',
    scope: 'PLATFORM',
    permissions: [
      'audit:read',
      'monitor:read',
      'navdata:read',
      'navdata:write',
      'setting:manage',
      'tenant:manage',
    ],
  },
];

const mockTeamMembers: MockTeamMember[] = [
  {
    id: 'tm_1',
    tenantCode: 'demo',
    userId: 'usr_2',
    email: 'admin@demo.aero',
    displayName: '张运营',
    roleCode: 'TENANT_ADMIN',
    roleName: '租户管理员',
    status: 'ACTIVE',
    joinedAt: '2026-11-20T02:00:00Z',
  },
  {
    id: 'tm_2',
    tenantCode: 'demo',
    userId: 'usr_3',
    email: 'dispatcher@demo.aero',
    displayName: '李签派',
    roleCode: 'DISPATCHER',
    roleName: '签派员',
    status: 'ACTIVE',
    joinedAt: '2026-11-21T03:15:00Z',
  },
  {
    id: 'tm_3',
    tenantCode: 'demo',
    userId: 'usr_4',
    email: 'viewer@demo.aero',
    displayName: '王观察',
    roleCode: 'VIEWER',
    roleName: '只读成员',
    status: 'ACTIVE',
    joinedAt: '2026-11-22T06:30:00Z',
  },
  {
    id: 'tm_4',
    tenantCode: 'demo',
    userId: 'usr_5',
    email: 'multi@demo.aero',
    displayName: '赵多租户',
    roleCode: 'DISPATCHER',
    roleName: '签派员',
    status: 'ACTIVE',
    joinedAt: '2026-11-23T08:45:00Z',
  },
  {
    id: 'tm_5',
    tenantCode: 'north',
    userId: 'usr_5',
    email: 'multi@demo.aero',
    displayName: '赵多租户',
    roleCode: 'VIEWER',
    roleName: '只读成员',
    status: 'ACTIVE',
    joinedAt: '2026-11-24T09:00:00Z',
  },
];
let mockTeamMemberCounter = 5;

interface MockTeamInvitation {
  id: string;
  tenantCode: string;
  email: string;
  displayName: string;
  roleCode: TeamInvitationRoleCode;
  roleName: string;
  status: TeamInvitationStatus;
  expiresAt: string;
  acceptedAt: string | null;
  createdAt: string;
  /** Mock-only plaintext token so the accept handler can match links; the real backend stores only a hash. */
  token: string;
}

const mockTeamInvitations: MockTeamInvitation[] = [];
let mockTeamInvitationCounter = 0;
let mockInviteTokenSequence = 0;

const MOCK_TENANTS: Record<string, TenantRef> = {
  demo: { id: 'tn_1', code: 'demo', name: '云途航空', status: 'ACTIVE' },
  north: { id: 'tn_2', code: 'north', name: '北域通航', status: 'ACTIVE' },
};

function generateMockInviteToken(): string {
  mockInviteTokenSequence += 1;
  return `atl_inv_${mockInviteTokenSequence}_${crypto.randomUUID().replace(/-/g, '')}`;
}

function effectiveInvitationStatus(item: MockTeamInvitation): TeamInvitationStatus {
  if (item.status === 'PENDING' && new Date(item.expiresAt).getTime() <= Date.now()) {
    return 'EXPIRED';
  }
  return item.status;
}

function toMockInvitation(item: MockTeamInvitation): TeamInvitation {
  return {
    id: item.id,
    email: item.email,
    displayName: item.displayName,
    roleCode: item.roleCode,
    roleName: item.roleName,
    status: effectiveInvitationStatus(item),
    expiresAt: item.expiresAt,
    createdAt: item.createdAt,
    acceptedAt: item.acceptedAt,
  };
}

function findMockAccountByEmail(email: string): DemoAccount | undefined {
  return accounts.find((item) => item.email.toLowerCase() === email.toLowerCase());
}

interface MockNotification extends Notification {
  tenantCode: string;
  userId: string;
}

const mockNotifications: MockNotification[] = [
  {
    id: 'ntf_1',
    tenantCode: 'demo',
    userId: 'usr_2',
    type: 'PLAN_CALCULATED',
    title: '飞行计划计算完成',
    body: '计划 FP-20261223-001（ZSPD → ZBAA） 第 1 版计算完成',
    resourceType: 'flight_plan',
    resourceId: 'fp_1',
    read: false,
    createdAt: '2026-12-23T08:30:00Z',
  },
];
let mockNotificationCounter = 1;

function stripNotification(item: MockNotification): Notification {
  const rest: Partial<MockNotification> = { ...item };
  delete rest.tenantCode;
  delete rest.userId;
  return rest as Notification;
}

function notifyPlanCalculated(
  tenantCode: string,
  plan: { id: string; planNo: string; input: { origin: string; destination: string } },
  version: number,
): void {
  const createdAt = new Date().toISOString();
  for (const member of mockTeamMembers) {
    if (member.tenantCode !== tenantCode || member.status !== 'ACTIVE') continue;
    mockNotificationCounter += 1;
    mockNotifications.unshift({
      id: `ntf_${mockNotificationCounter}`,
      tenantCode,
      userId: member.userId,
      type: 'PLAN_CALCULATED',
      title: '飞行计划计算完成',
      body: `计划 ${plan.planNo}（${plan.input.origin} → ${plan.input.destination}） 第 ${version} 版计算完成`,
      resourceType: 'flight_plan',
      resourceId: plan.id,
      read: false,
      createdAt,
    });
  }
}

interface MockApiKey extends ApiKey {
  tenantCode: string;
}

interface MockWebhook extends Webhook {
  tenantCode: string;
}

const ALLOWED_API_KEY_SCOPES: ApiKeyScope[] = [
  'flightplan:read',
  'flightplan:create',
  'flightplan:update',
  'flightplan:delete',
  'flightplan:export',
  'fleet:read',
  'fleet:write',
  'navdata:read',
];
const ALLOWED_WEBHOOK_EVENTS: WebhookEvent[] = ['at-plan-calculated', 'at-calc-finished'];

const mockApiKeys: MockApiKey[] = [
  {
    id: 'ak_1',
    tenantCode: 'demo',
    name: '签派系统集成（演示）',
    prefix: 'atk_demo1234',
    scopes: ['flightplan:read', 'flightplan:create', 'fleet:read'],
    expiresAt: '2027-06-30T00:00:00Z',
    lastUsedAt: '2026-12-23T09:12:00Z',
    status: 'ACTIVE',
    createdAt: '2026-11-25T04:00:00Z',
  },
];
let mockApiKeyCounter = 1;

const mockWebhooks: MockWebhook[] = [
  {
    id: 'wh_1',
    tenantCode: 'demo',
    url: 'https://hooks.example.com/aerotally/plan-calculated',
    events: ['at-plan-calculated'],
    status: 'ACTIVE',
    createdAt: '2026-11-26T06:20:00Z',
    updatedAt: '2026-11-26T06:20:00Z',
  },
];
let mockWebhookCounter = 1;

function stripTenant<T extends { tenantCode: string }>(item: T): Omit<T, 'tenantCode'> {
  const rest: Partial<T> = { ...item };
  delete rest.tenantCode;
  return rest as Omit<T, 'tenantCode'>;
}

function randomHex(bytes: number): string {
  const values = new Uint8Array(bytes);
  for (let index = 0; index < bytes; index += 1) {
    values[index] = Math.floor(Math.random() * 256);
  }
  return Array.from(values, (value) => value.toString(16).padStart(2, '0')).join('');
}

function generateSecret(prefix: string): string {
  return `${prefix}${randomHex(24)}`;
}

function isAllowedWebhookUrl(rawUrl: string): boolean {
  let parsed: URL;
  try {
    parsed = new URL(rawUrl);
  } catch {
    return false;
  }
  if (parsed.protocol !== 'http:' && parsed.protocol !== 'https:') return false;
  if (parsed.username || parsed.password) return false;
  const host = parsed.hostname.toLowerCase();
  if (
    host === 'localhost' ||
    host.endsWith('.localhost') ||
    host.endsWith('.local') ||
    host.endsWith('.internal') ||
    /^127\./.test(host) ||
    /^10\./.test(host) ||
    /^192\.168\./.test(host) ||
    /^169\.254\./.test(host) ||
    /^172\.(1[6-9]|2\d|3[01])\./.test(host) ||
    host === '0.0.0.0' ||
    host === '[::1]' ||
    host === '::1'
  ) {
    return false;
  }
  return true;
}

interface MockSubscriptionState {
  tenantCode: string;
  planCode: string;
  planName: string;
  status: string;
  startsAt: string;
  endsAt: string | null;
  calcQuotaMonthly: number;
  calcUsed: number;
  quotaOverride?: number | null;
  features: Record<string, boolean>;
}

interface MockUsageRecord {
  tenantCode: string;
  id: string;
  occurredAt: string;
  action: string;
  target: string;
  units: number;
  status: 'SUCCEEDED' | 'REFUNDED';
}

function buildMockUsage(
  tenantCode: string,
  count: number,
): { used: number; records: MockUsageRecord[] } {
  const records: MockUsageRecord[] = [];
  const now = Date.now();
  for (let i = 0; i < count; i += 1) {
    const refunded = i % 28 === 0;
    const occurredAt = new Date(now - i * 5 * 60 * 60 * 1000).toISOString();
    records.push({
      tenantCode,
      id: `${tenantCode}-usage-${String(i + 1).padStart(4, '0')}`,
      occurredAt,
      action: i % 4 === 0 ? 'RECALCULATE' : 'CREATE',
      target: `${tenantCode.toUpperCase()}-JOB-${String(1000 + i)}`,
      units: 1,
      status: refunded ? 'REFUNDED' : 'SUCCEEDED',
    });
  }
  return { used: records.filter((item) => item.status === 'SUCCEEDED').length, records };
}

const demoUsage = buildMockUsage('demo', 84);
const northUsage = buildMockUsage('north', 4);
const mockUsageRecords: MockUsageRecord[] = [...demoUsage.records, ...northUsage.records];

const mockSubscriptions: Record<string, MockSubscriptionState> = {
  demo: {
    tenantCode: 'demo',
    planCode: 'starter',
    planName: '入门版',
    status: 'ACTIVE',
    startsAt: '2026-12-01T00:00:00Z',
    endsAt: '2027-01-01T00:00:00Z',
    calcQuotaMonthly: 100,
    calcUsed: demoUsage.used,
    features: { fleet: true, baselineData: true },
  },
  north: {
    tenantCode: 'north',
    planCode: 'starter',
    planName: '入门版',
    status: 'ACTIVE',
    startsAt: '2026-12-01T00:00:00Z',
    endsAt: '2027-01-01T00:00:00Z',
    calcQuotaMonthly: 100,
    calcUsed: northUsage.used,
    features: { fleet: true, baselineData: true },
  },
};

const mockSubscriptionPlans: SubscriptionPlan[] = [
  {
    id: 'pl_1',
    code: 'starter',
    name: '入门版',
    description: '适合小型航司试用水算，含基础机队与航行数据。',
    priceCents: 0,
    calcQuotaMonthly: 100,
    features: { fleet: true, baselineData: true },
    status: 'ACTIVE',
  },
  {
    id: 'pl_2',
    code: 'pro',
    name: '专业版',
    description: '面向签派团队的日常生产套餐。',
    priceCents: 29900,
    calcQuotaMonthly: 1000,
    features: { fleet: true, baselineData: true, apiKeys: true },
    status: 'ACTIVE',
  },
  {
    id: 'pl_3',
    code: 'enterprise',
    name: '企业版',
    description: '含 Webhook、审计日志与优先支持。',
    priceCents: 99900,
    calcQuotaMonthly: 10000,
    features: {
      fleet: true,
      baselineData: true,
      apiKeys: true,
      webhooks: true,
      auditLog: true,
      prioritySupport: true,
    },
    status: 'ACTIVE',
  },
];

interface MockAdminTenantState {
  id: string;
  code: string;
  name: string;
  status: AdminTenant['status'];
  createdAt: string;
}

const mockAdminTenants: MockAdminTenantState[] = [
  {
    id: 'tn_1',
    code: 'demo',
    name: '云途航空',
    status: 'ACTIVE',
    createdAt: '2026-11-01T00:00:00Z',
  },
  {
    id: 'tn_2',
    code: 'north',
    name: '北域通航',
    status: 'ACTIVE',
    createdAt: '2026-11-05T00:00:00Z',
  },
];

const mockPlatformUsers: PlatformUser[] = [
  {
    id: 'usr_1',
    email: 'admin@aerotally.dev',
    displayName: '平台管理员',
    roles: ['PLATFORM_ADMIN'],
    status: 'ACTIVE',
    createdAt: '2026-11-01T00:00:00Z',
  },
];

let mockTenantCounter = 2;
let mockSubscriptionPlanCounter = 3;
let mockPlatformUserCounter = 1;

interface MockSubscriptionOrderState {
  orderNo: string;
  tenantCode: string;
  planCode: string;
  planName: string;
  amountCents: number;
  currency: string;
  status: SubscriptionOrder['status'];
  paymentProvider: 'DEMO';
  createdAt: string;
  paidAt: string | null;
}

const mockSubscriptionOrders: MockSubscriptionOrderState[] = [];

function toMockSubscriptionOrder(order: MockSubscriptionOrderState): SubscriptionOrder {
  return {
    orderNo: order.orderNo,
    planCode: order.planCode,
    planName: order.planName,
    amountCents: order.amountCents,
    currency: order.currency,
    status: order.status,
    paymentProvider: order.paymentProvider,
    createdAt: order.createdAt,
    ...(order.paidAt ? { paidAt: order.paidAt } : {}),
  };
}

function nextMockOrderNo(): string {
  const stamp = new Date()
    .toISOString()
    .replace(/[-:TZ.]/g, '')
    .slice(0, 14);
  const suffix = Math.random().toString(16).slice(2, 8).padEnd(6, '0').toUpperCase();
  return `ORD-${stamp}-${suffix}`;
}

function toMockTeamMember(member: MockTeamMember) {
  return {
    id: member.id,
    userId: member.userId,
    email: member.email,
    displayName: member.displayName,
    roleCode: member.roleCode,
    roleName: member.roleName,
    status: member.status,
    joinedAt: member.joinedAt,
  };
}

function generateInitialPassword(): string {
  const pools = ['ABCDEFGHJKLMNPQRSTUVWXYZ', 'abcdefghijkmnopqrstuvwxyz', '23456789', '!@#$%^&*'];
  const all = pools.join('');
  const chars: string[] = pools.map((pool) => pool[Math.floor(Math.random() * pool.length)]);
  while (chars.length < 12) {
    chars.push(all[Math.floor(Math.random() * all.length)]);
  }
  for (let i = chars.length - 1; i > 0; i -= 1) {
    const j = Math.floor(Math.random() * (i + 1));
    [chars[i], chars[j]] = [chars[j], chars[i]];
  }
  return chars.join('');
}

function authenticatePlatformAdmin(request: Request): MockActor | ReturnType<typeof error> {
  const found = findByAccessToken(bearer(request));
  if (!found) {
    return error(401, 'UNAUTHORIZED', '未认证或登录已失效');
  }
  const me = meFor(found.account, found.membership);
  if (!me.permissions.includes('tenant:manage')) {
    return error(403, 'FORBIDDEN', '缺少 tenant:manage 权限');
  }
  return { me, tenantCode: me.tenant?.code ?? '', userId: me.user.id };
}

function authenticateSettings(request: Request): MockActor | ReturnType<typeof error> {
  const found = findByAccessToken(bearer(request));
  if (!found) {
    return error(401, 'UNAUTHORIZED', '未认证或登录已失效');
  }
  const me = meFor(found.account, found.membership);
  if (!me.permissions.includes('setting:manage')) {
    return error(403, 'FORBIDDEN', '缺少 setting:manage 权限');
  }
  return { me, tenantCode: me.tenant?.code ?? '', userId: me.user.id };
}

let mockSystemSettings: SystemSettings = {
  defaultAlternateRadiusNm: 200,
  announcement: '',
  demoBannerEnabled: true,
  updatedBy: 'usr_1',
  updatedAt: '2026-12-20T08:00:00Z',
};

function parseAdminPage(url: URL): { page: number; size: number } | ReturnType<typeof error> {
  const page = Number.parseInt(url.searchParams.get('page') ?? '1', 10);
  const size = Number.parseInt(url.searchParams.get('size') ?? '20', 10);
  if (!Number.isInteger(page) || page < 1 || page > 10000) {
    return error(400, 'VALIDATION_ERROR', '请求参数校验失败', [
      { field: 'page', message: 'page 必须为 1–10000 的整数' },
    ]);
  }
  if (!Number.isInteger(size) || size < 1 || size > 100) {
    return error(400, 'VALIDATION_ERROR', '请求参数校验失败', [
      { field: 'size', message: 'size 必须为 1–100 的整数' },
    ]);
  }
  return { page, size };
}

function toAdminTenant(tenant: MockAdminTenantState): AdminTenant {
  const subscription = mockSubscriptions[tenant.code];
  const used = subscription?.calcUsed ?? 0;
  const quota = subscription?.calcQuotaMonthly ?? 0;
  const plan = subscription
    ? mockSubscriptionPlans.find((item) => item.code === subscription.planCode)
    : undefined;
  return {
    id: tenant.id,
    code: tenant.code,
    name: tenant.name,
    status: tenant.status,
    planCode: subscription?.planCode ?? plan?.code ?? null,
    planName: subscription?.planName ?? plan?.name ?? null,
    calcQuotaMonthly: quota,
    calcUsed: used,
    remaining: Math.max(0, quota - used),
    quotaOverride: subscription?.quotaOverride ?? null,
    startsAt: subscription?.startsAt ?? null,
    endsAt: subscription?.endsAt ?? null,
    memberCount: mockTeamMembers.filter((member) => member.tenantCode === tenant.code).length,
    createdAt: tenant.createdAt,
  };
}

function toSubscriptionRecord(tenant: MockAdminTenantState): SubscriptionRecord | null {
  const subscription = mockSubscriptions[tenant.code];
  if (!subscription) return null;
  return {
    tenantId: tenant.id,
    tenantCode: tenant.code,
    tenantName: tenant.name,
    planCode: subscription.planCode,
    planName: subscription.planName,
    status: subscription.status === 'ACTIVE' ? 'ACTIVE' : 'EXPIRED',
    calcQuotaMonthly: subscription.calcQuotaMonthly,
    calcUsed: subscription.calcUsed,
    startsAt: subscription.startsAt,
    endsAt: subscription.endsAt,
  };
}

function authenticateMonitor(request: Request): MockActor | ReturnType<typeof error> {
  const found = findByAccessToken(bearer(request));
  if (!found) {
    return error(401, 'UNAUTHORIZED', '未认证或登录已失效');
  }
  const me = meFor(found.account, found.membership);
  if (!me.permissions.includes('monitor:read')) {
    return error(403, 'FORBIDDEN', '缺少 monitor:read 权限');
  }
  return { me, tenantCode: me.tenant?.code ?? '', userId: me.user.id };
}

function mockMonitorCycle(): MonitorCycle {
  return {
    airacCode: MOCK_NAVDATA_CYCLE.airacCode,
    effectiveFrom: MOCK_NAVDATA_CYCLE.effectiveFrom,
    effectiveTo: MOCK_NAVDATA_CYCLE.effectiveTo,
    status: MOCK_NAVDATA_CYCLE.status,
    publishedAt: MOCK_NAVDATA_CYCLE.publishedAt,
    counts: {
      airports: MOCK_AIRPORTS.length,
      runways: MOCK_AIRPORTS.reduce((sum, airport) => sum + (airport.runways?.length ?? 0), 0),
      waypoints: MOCK_WAYPOINTS.length,
      airways: MOCK_AIRWAYS.length,
      aircraftTypes: MOCK_AIRCRAFT_TYPES.length,
      fuelPolicies: MOCK_FUEL_POLICIES.length,
    },
  };
}

function mockMonitorServices(): ServiceHealth[] {
  const checkedAt = new Date().toISOString();
  return [
    { name: 'gateway-service', status: 'UP', latencyMs: 4, checkedAt },
    { name: 'iam-service', status: 'UP', latencyMs: 6, checkedAt },
    { name: 'navdata-service', status: 'UP', latencyMs: 8, checkedAt },
    { name: 'aero-info-service', status: 'UP', latencyMs: 9, checkedAt },
    { name: 'flightplan-service', status: 'UP', latencyMs: 11, checkedAt },
  ];
}

function mockSyncJobs(now = new Date()): SyncJob[] {
  const iso = (offsetMs: number) => new Date(now.getTime() - offsetMs).toISOString();
  return [
    {
      id: 'sr_2',
      dataset: 'WEATHER',
      provider: 'MOCK',
      status: 'SUCCESS',
      lastSuccessAt: iso(60_000),
      startedAt: iso(61_000),
      finishedAt: iso(60_000),
      durationMs: 1000,
      fetched: 12,
      upserted: 0,
      failed: 0,
    },
    {
      id: 'sr_1',
      dataset: 'NOTAM',
      provider: 'MOCK',
      status: 'SUCCESS',
      lastSuccessAt: iso(180_000),
      startedAt: iso(181_200),
      finishedAt: iso(180_000),
      durationMs: 1200,
      fetched: 5,
      upserted: 0,
      failed: 0,
    },
  ];
}

function mockCalcFailures(now = new Date()): CalcFailure[] {
  return [
    {
      planId: 'fp_failed_1',
      planNo: 'FP-20261224-0901',
      errorCode: 'VALIDATION_ERROR',
      message: '航路 A593 在航路点 WHA 后缺少连续航段',
      traceId: TRACE_ID,
      occurredAt: new Date(now.getTime() - 3_600_000).toISOString(),
    },
  ];
}

function mockCalcStats(from: Date, to: Date): CalcStats {
  return {
    from: from.toISOString(),
    to: to.toISOString(),
    succeeded: 14,
    failed: 1,
    failureRate: 0.0667,
    p95DurationMs: 640,
  };
}

function mockMonitorUsage(calc: CalcStats): DashboardKpis & { utilizationPct: number } {
  const activeSubscriptions = Object.values(mockSubscriptions).filter(
    (subscription) => subscription.status === 'ACTIVE',
  );
  const calcUsedThisMonth = activeSubscriptions.reduce(
    (sum, subscription) => sum + subscription.calcUsed,
    0,
  );
  const calcQuotaThisMonth = activeSubscriptions.reduce(
    (sum, subscription) => sum + subscription.calcQuotaMonthly,
    0,
  );
  const usersActive = new Set(
    mockTeamMembers.filter((member) => member.status === 'ACTIVE').map((member) => member.userId),
  ).size;
  return {
    tenantsTotal: mockAdminTenants.length,
    tenantsActive: mockAdminTenants.filter((tenant) => tenant.status === 'ACTIVE').length,
    usersActive,
    calcUsedThisMonth,
    calcQuotaThisMonth,
    calcSucceeded24h: calc.succeeded,
    calcFailed24h: calc.failed,
    calcFailureRate24h: calc.failureRate,
    calcP95DurationMs24h: calc.p95DurationMs,
    utilizationPct:
      calcQuotaThisMonth > 0 ? Math.round((calcUsedThisMonth * 1000) / calcQuotaThisMonth) / 10 : 0,
  };
}

function parseMonitorRange(
  url: URL,
  defaultDays: number,
): { from: Date; to: Date } | ReturnType<typeof validationError> {
  const toRaw = url.searchParams.get('to');
  const fromRaw = url.searchParams.get('from');
  const to = toRaw ? new Date(toRaw) : new Date();
  if (Number.isNaN(to.getTime())) {
    return validationError([{ field: 'to', message: '结束时间格式无效' }]);
  }
  const from = fromRaw ? new Date(fromRaw) : new Date(to.getTime() - defaultDays * 86_400_000);
  if (Number.isNaN(from.getTime())) {
    return validationError([{ field: 'from', message: '开始时间格式无效' }]);
  }
  if (from.getTime() >= to.getTime()) {
    return validationError([{ field: 'from', message: '开始时间必须早于结束时间' }]);
  }
  if (to.getTime() - from.getTime() > 366 * 86_400_000) {
    return validationError([{ field: 'from', message: '时间范围不能超过 366 天' }]);
  }
  return { from, to };
}

function toMockSubscriptionPlan(plan: SubscriptionPlan): SubscriptionPlan {
  return {
    id: plan.id,
    code: plan.code,
    name: plan.name,
    ...(plan.description ? { description: plan.description } : {}),
    priceCents: plan.priceCents,
    calcQuotaMonthly: plan.calcQuotaMonthly,
    features: { ...plan.features },
    status: plan.status,
  };
}

function mockTenantUsageSummary(tenantCode: string) {
  const subscription = mockSubscriptions[tenantCode] ?? mockSubscriptions.demo;
  const quota = subscription.calcQuotaMonthly;
  const used = subscription.calcUsed;
  const notices = [
    '当前为演示环境（DEMO_DATA_NOT_FOR_DISPATCH），所有数据均为虚构演示数据，不作为实际飞行或签派依据。',
  ];
  if (quota > 0 && used >= quota) {
    notices.push('本月计算配额已用尽，请联系租户管理员升级套餐。');
  } else if (quota > 0 && used * 5 >= quota * 4) {
    notices.push(`本月计算配额已使用 ${Math.round((used * 100) / quota)}%，请留意剩余额度。`);
  }
  return { subscription, quota, used, notices };
}

const mockFleet: MockFleetAircraft[] = MOCK_FLEET_AIRCRAFT.map((item) => ({ ...item }));
let mockFleetCounter = MOCK_FLEET_AIRCRAFT.length;
const REGISTRATION_PATTERN = /^[A-Z0-9-]{2,10}$/;

function toFleetAircraft(item: MockFleetAircraft): FleetAircraft {
  return {
    id: item.id,
    registration: item.registration,
    aircraftTypeId: item.aircraftTypeId,
    status: item.status,
    createdAt: item.createdAt,
    updatedAt: item.updatedAt,
  };
}

function validateFleetRegistration(
  input: FlightPlanInput,
  tenantCode: string,
): MockValidationIssue[] {
  const registration = input.registration?.trim().toUpperCase();
  if (!registration) return [];
  const aircraft = mockFleet.find(
    (item) =>
      item.tenantCode === tenantCode &&
      item.registration === registration &&
      item.status === 'ACTIVE',
  );
  if (!aircraft) {
    return [{ field: 'registration', message: '机号不存在、未启用或不属于当前租户' }];
  }
  if (aircraft.aircraftTypeId.toUpperCase() !== (input.aircraftType ?? '').trim().toUpperCase()) {
    return [{ field: 'registration', message: '机号与所选机型不匹配' }];
  }
  return [];
}

function validateInputForTenant(input: FlightPlanInput, tenantCode: string): MockValidationIssue[] {
  return [...validatePlanInput(input), ...validateFleetRegistration(input, tenantCode)];
}

function normalizeInput(input: FlightPlanInput): FlightPlanInput {
  const next: FlightPlanInput = {
    ...input,
    origin: (input.origin ?? '').trim().toUpperCase(),
    destination: (input.destination ?? '').trim().toUpperCase(),
    routeMode: input.routeMode ?? 'AIRWAY',
    aircraftType: (input.aircraftType ?? '').trim(),
    fuelPolicyId: (input.fuelPolicyId ?? '').trim(),
    etopsMinutes: input.etopsMinutes ?? 0,
  };
  if (input.routeMode === 'AIRWAY') {
    next.routeText = (input.routeText ?? '').trim().toUpperCase();
  } else {
    delete next.routeText;
  }
  const registration = input.registration?.trim().toUpperCase();
  if (registration) next.registration = registration;
  else delete next.registration;
  const alternate = input.alternateIcao?.trim().toUpperCase();
  if (alternate) next.alternateIcao = alternate;
  else delete next.alternateIcao;
  return next;
}

function hashValue(value: string): string {
  let hash = 0x811c9dc5;
  for (let index = 0; index < value.length; index += 1) {
    hash ^= value.charCodeAt(index);
    hash = Math.imul(hash, 0x01000193);
  }
  return (hash >>> 0).toString(16).padStart(8, '0');
}

type StoredVersion = PlanVersionDetail;

interface StoredPlan {
  id: string;
  planNo: string;
  tenantCode: string;
  status: 'DRAFT' | 'CALCULATED' | 'ARCHIVED';
  version: number;
  input: FlightPlanInput;
  result: CalculationResultView | null;
  createdBy: string;
  createdAt: string;
  updatedAt: string;
  versions: StoredVersion[];
  deleted?: boolean;
}

const mockPlans: StoredPlan[] = [];
const idempotencyLedger = new Map<string, { hash: string; response: FlightPlanDetail }>();
let mockPlanCounter = 0;

function nextPlanId(): string {
  mockPlanCounter += 1;
  return `fp_${mockPlanCounter}`;
}

function newPlanNo(now: Date): string {
  const date = now.toISOString().slice(0, 10).replace(/-/g, '');
  mockPlanCounter += 1;
  const suffix = `${mockPlanCounter.toString(16)}${Math.floor(Math.random() * 0xfffff)
    .toString(16)
    .padStart(5, '0')}`
    .toUpperCase()
    .padStart(6, '0')
    .slice(-6);
  return `FP-${date}-${suffix}`;
}

interface MockCalcJob {
  id: string;
  tenantCode: string;
  userId: string;
  input: FlightPlanInput;
  createdAtMs: number;
  queuedMs: number;
  runningMs: number;
  status: 'QUEUED' | 'RUNNING' | 'SUCCEEDED' | 'FAILED';
  planId?: string;
  errorCode?: string;
  errorMessage?: string;
  startedAt?: string;
  finishedAt?: string;
}

const mockCalcJobs: MockCalcJob[] = [];
let mockCalcJobCounter = 0;

function nextCalcJobId(): string {
  mockCalcJobCounter += 1;
  return `cj_${mockCalcJobCounter}`;
}

function advanceMockCalcJob(job: MockCalcJob, nowMs = Date.now()): CalcJob {
  if (job.status === 'QUEUED' && nowMs >= job.createdAtMs + job.queuedMs) {
    job.status = 'RUNNING';
    job.startedAt = new Date(job.createdAtMs + job.queuedMs).toISOString();
  }
  if (job.status === 'RUNNING' && nowMs >= job.createdAtMs + job.queuedMs + job.runningMs) {
    const finished = new Date(job.createdAtMs + job.queuedMs + job.runningMs);
    const finishedIso = finished.toISOString();
    const result = buildMockCalculation(job.input, {
      version: 1,
      calculatedAt: finishedIso,
      weatherSnapshotAt: finishedIso,
    });
    if (!result) {
      job.status = 'FAILED';
      job.errorCode = 'INTERNAL_ERROR';
      job.errorMessage = '计算失败';
      job.finishedAt = finishedIso;
    } else {
      const plan: StoredPlan = {
        id: nextPlanId(),
        planNo: newPlanNo(finished),
        tenantCode: job.tenantCode,
        status: 'CALCULATED',
        version: 1,
        input: job.input,
        result,
        createdBy: job.userId,
        createdAt: finishedIso,
        updatedAt: finishedIso,
        versions: [
          {
            version: 1,
            calculatedAt: finishedIso,
            triggeredBy: job.userId,
            triggerAction: 'CREATE',
            navdataCycle: MOCK_NAVDATA_CYCLE.airacCode,
            weatherSnapshotAt: finishedIso,
            input: job.input,
            result,
          },
        ],
      };
      mockPlans.push(plan);
      notifyPlanCalculated(job.tenantCode, plan, 1);
      job.status = 'SUCCEEDED';
      job.planId = plan.id;
      job.finishedAt = finishedIso;
    }
  }
  return {
    id: job.id,
    status: job.status,
    planId: job.planId ?? null,
    errorCode: job.errorCode ?? null,
    errorMessage: job.errorMessage ?? null,
    createdAt: new Date(job.createdAtMs).toISOString(),
    startedAt: job.startedAt ?? null,
    finishedAt: job.finishedAt ?? null,
  };
}

function toListItem(plan: StoredPlan): FlightPlanListItem {
  return {
    id: plan.id,
    planNo: plan.planNo,
    origin: plan.input.origin,
    destination: plan.input.destination,
    aircraftType: plan.input.aircraftType,
    registration: plan.input.registration ?? null,
    etdUtc: plan.input.etdUtc,
    status: plan.status,
    version: plan.version,
    createdBy: plan.createdBy,
    createdAt: plan.createdAt,
  };
}

function toDetail(plan: StoredPlan): FlightPlanDetail {
  return {
    id: plan.id,
    planNo: plan.planNo,
    status: plan.status,
    version: plan.version,
    input: plan.input,
    result: plan.result,
    createdBy: plan.createdBy,
    createdAt: plan.createdAt,
    updatedAt: plan.updatedAt,
  };
}

function toVersionSummary(version: StoredVersion): PlanVersionSummary {
  return {
    version: version.version,
    calculatedAt: version.calculatedAt,
    triggeredBy: version.triggeredBy,
    triggerAction: version.triggerAction,
    navdataCycle: version.navdataCycle,
    weatherSnapshotAt: version.weatherSnapshotAt,
  };
}

function findPlan(tenantCode: string, id: string): StoredPlan | undefined {
  return mockPlans.find(
    (plan) => plan.tenantCode === tenantCode && plan.id === id && !plan.deleted,
  );
}

function readIdempotencyKey(
  request: Request,
): { key: string | null } | { response: ReturnType<typeof error> } {
  const raw = request.headers.get('Idempotency-Key');
  const key = raw?.trim() ?? '';
  if (!key) return { key: null };
  if (key.length > 128) {
    return {
      response: error(400, 'VALIDATION_ERROR', 'Idempotency-Key 最长为 128 字符', [
        { field: 'Idempotency-Key', message: 'Idempotency-Key 最长为 128 字符' },
      ]),
    };
  }
  return { key };
}

function seedPlan(seed: {
  suffix: string;
  status: StoredPlan['status'];
  version: number;
  input: FlightPlanInput;
  createdBy: string;
  createdHoursAgo: number;
}): void {
  const input = normalizeInput(seed.input);
  const createdMs = Date.now() - seed.createdHoursAgo * 60 * 60 * 1000;
  const createdAt = new Date(createdMs).toISOString();
  const versions: StoredVersion[] = [];
  let result: CalculationResultView | null = null;
  if (seed.status !== 'DRAFT') {
    for (let versionNumber = 1; versionNumber <= seed.version; versionNumber += 1) {
      const calculatedAt = new Date(createdMs + versionNumber * 20 * 60 * 1000).toISOString();
      const calc = buildMockCalculation(input, {
        version: versionNumber,
        calculatedAt,
        weatherSnapshotAt: calculatedAt,
      });
      if (!calc) continue;
      versions.push({
        version: versionNumber,
        calculatedAt,
        triggeredBy: seed.createdBy,
        triggerAction: versionNumber === 1 ? 'CREATE' : 'RECALCULATE',
        navdataCycle: MOCK_NAVDATA_CYCLE.airacCode,
        weatherSnapshotAt: calculatedAt,
        input,
        result: calc,
      });
      result = calc;
    }
  }
  const updatedAt = versions.length > 0 ? versions[versions.length - 1].calculatedAt : createdAt;
  mockPlanCounter += 1;
  mockPlans.push({
    id: `fp_${mockPlanCounter}`,
    planNo: `FP-${createdAt.slice(0, 10).replace(/-/g, '')}-${seed.suffix}`,
    tenantCode: 'demo',
    status: seed.status,
    version: seed.status === 'DRAFT' ? 0 : versions.length || seed.version,
    input,
    result,
    createdBy: seed.createdBy,
    createdAt,
    updatedAt,
    versions,
  });
}

function etdOffset(hoursFromNow: number): string {
  return new Date(Date.now() + hoursFromNow * 60 * 60 * 1000).toISOString();
}

seedPlan({
  suffix: 'A1B2C3',
  status: 'CALCULATED',
  version: 2,
  createdBy: 'usr_2',
  createdHoursAgo: 18,
  input: {
    origin: 'ZSPD',
    destination: 'ZBAA',
    etdUtc: etdOffset(20),
    routeMode: 'AIRWAY',
    routeText: 'ZSPD A593 PUD ZBAA',
    aircraftType: 'A320',
    registration: 'B-1001',
    payloadKg: 12000,
    costIndex: 30,
    cruiseAltitudeFt: 33000,
    fuelPolicyId: 'standard-jet',
    extraFuelKg: 0,
    alternateIcao: 'ZBTJ',
    alternateRadiusNm: 200,
  },
});
seedPlan({
  suffix: 'B2C3D4',
  status: 'CALCULATED',
  version: 1,
  createdBy: 'usr_3',
  createdHoursAgo: 30,
  input: {
    origin: 'ZGGG',
    destination: 'ZBAD',
    etdUtc: etdOffset(40),
    routeMode: 'AIRWAY',
    routeText: 'ZGGG A461 BEMTA ZBAD',
    aircraftType: 'B738',
    registration: 'B-2001',
    payloadKg: 14000,
    costIndex: 25,
    cruiseAltitudeFt: 35000,
    fuelPolicyId: 'standard-jet',
    extraFuelKg: 0,
    alternateRadiusNm: 200,
  },
});
seedPlan({
  suffix: 'C3D4E5',
  status: 'CALCULATED',
  version: 1,
  createdBy: 'usr_2',
  createdHoursAgo: 6,
  input: {
    origin: 'ZUUU',
    destination: 'ZSPD',
    etdUtc: etdOffset(12),
    routeMode: 'AIRWAY',
    routeText: 'ZUUU B213 WHA ZSPD',
    aircraftType: 'A359',
    registration: 'B-3001',
    payloadKg: 30000,
    costIndex: 35,
    cruiseAltitudeFt: 35000,
    fuelPolicyId: 'conservative',
    extraFuelKg: 500,
    alternateIcao: 'ZSHC',
    alternateRadiusNm: 200,
  },
});
seedPlan({
  suffix: 'D4E5F6',
  status: 'DRAFT',
  version: 0,
  createdBy: 'usr_3',
  createdHoursAgo: 4,
  input: {
    origin: 'ZSPD',
    destination: 'ZGSZ',
    etdUtc: etdOffset(26),
    routeMode: 'AIRWAY',
    routeText: 'ZSPD A599 JTN ZGSZ',
    aircraftType: 'C919',
    payloadKg: 8000,
    costIndex: 30,
    cruiseAltitudeFt: 31000,
    fuelPolicyId: 'standard-jet',
    extraFuelKg: 0,
    alternateRadiusNm: 200,
  },
});
seedPlan({
  suffix: 'E5F6A7',
  status: 'DRAFT',
  version: 0,
  createdBy: 'usr_2',
  createdHoursAgo: 2,
  input: {
    origin: 'ZBAA',
    destination: 'ZSPD',
    etdUtc: etdOffset(8),
    routeMode: 'AIRWAY',
    routeText: 'ZBAA A593 PUD ZSPD',
    aircraftType: 'B738',
    registration: 'B-2001',
    payloadKg: 15000,
    costIndex: 30,
    cruiseAltitudeFt: 33000,
    fuelPolicyId: 'short-haul',
    extraFuelKg: 0,
    alternateIcao: 'ZSNJ',
    alternateRadiusNm: 200,
  },
});
seedPlan({
  suffix: 'F6A7B8',
  status: 'ARCHIVED',
  version: 1,
  createdBy: 'usr_2',
  createdHoursAgo: 120,
  input: {
    origin: 'ZSHC',
    destination: 'ZGGG',
    etdUtc: etdOffset(-72),
    routeMode: 'AIRWAY',
    routeText: 'ZSHC A599 GYA ZGGG',
    aircraftType: 'A320',
    registration: 'B-1001',
    payloadKg: 11000,
    costIndex: 30,
    cruiseAltitudeFt: 33000,
    fuelPolicyId: 'standard-jet',
    extraFuelKg: 0,
    alternateRadiusNm: 200,
  },
});
seedPlan({
  suffix: 'A7B8C9',
  status: 'CALCULATED',
  version: 1,
  createdBy: 'usr_3',
  createdHoursAgo: 12,
  input: {
    origin: 'ZLXY',
    destination: 'ZSPD',
    etdUtc: etdOffset(28),
    routeMode: 'AIRWAY',
    routeText: 'ZLXY A461 WHA ZSPD',
    aircraftType: 'B738',
    registration: 'B-2001',
    payloadKg: 13000,
    costIndex: 30,
    cruiseAltitudeFt: 35000,
    fuelPolicyId: 'standard-jet',
    extraFuelKg: 0,
    alternateIcao: 'ZSNJ',
    alternateRadiusNm: 200,
  },
});
seedPlan({
  suffix: 'B8C9D0',
  status: 'CALCULATED',
  version: 1,
  createdBy: 'usr_2',
  createdHoursAgo: 48,
  input: {
    origin: 'ZPPP',
    destination: 'ZGGG',
    etdUtc: etdOffset(50),
    routeMode: 'GREAT_CIRCLE',
    aircraftType: 'A359',
    registration: 'B-3001',
    payloadKg: 28000,
    costIndex: 40,
    cruiseAltitudeFt: 37000,
    fuelPolicyId: 'conservative',
    extraFuelKg: 0,
    alternateRadiusNm: 200,
  },
});

function toAirportSummary(airport: AirportDetail): AirportSummary {
  return {
    icao: airport.icao,
    ...(airport.iata ? { iata: airport.iata } : {}),
    name: airport.name,
    city: airport.city,
    country: airport.country,
    lat: airport.lat,
    lon: airport.lon,
    elevationFt: airport.elevationFt,
    ...(airport.tz ? { tz: airport.tz } : {}),
    ...(airport.status ? { status: airport.status } : {}),
  };
}

function escapeHtml(value: string): string {
  return value
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;');
}

function buildOfpHtml(plan: StoredPlan, snapshot: StoredVersion): string {
  const input = snapshot.input;
  const result = snapshot.result;
  const legs = result.legs
    .map(
      (leg) =>
        `<tr><td>${leg.seq}</td><td>${escapeHtml(leg.from)}</td><td>${escapeHtml(
          leg.to,
        )}</td><td>${escapeHtml(leg.airway ?? 'DCT')}</td><td>${leg.distanceNm.toFixed(
          1,
        )}</td><td>${leg.timeMin.toFixed(1)}</td><td>${Math.round(leg.fuelKg)}</td><td>${Math.round(
          leg.altitudeFt,
        )}</td></tr>`,
    )
    .join('');
  const warnings = result.warnings
    .map(
      (warning) =>
        `<li><strong>${escapeHtml(warning.code)}</strong> [${escapeHtml(
          warning.severity,
        )}] ${escapeHtml(warning.message)}</li>`,
    )
    .join('');
  return `<!doctype html>
<html lang="zh-CN">
<head>
<meta charset="utf-8" />
<title>OFP ${escapeHtml(plan.planNo)} v${snapshot.version}</title>
<style>
body{font-family:-apple-system,BlinkMacSystemFont,"Segoe UI","PingFang SC",sans-serif;margin:32px;color:#0B1220;}
h1{font-size:22px;margin:0 0 4px;}h2{font-size:15px;margin:24px 0 8px;border-bottom:1px solid #d9dee8;padding-bottom:4px;}
.meta{color:#475569;font-size:12px;line-height:1.7;}.demo{margin:16px 0;padding:10px 12px;border:1px solid #F59E0B;background:#FFFBEB;border-radius:6px;font-size:12px;}
table{border-collapse:collapse;width:100%;font-size:12px;}th,td{border:1px solid #d9dee8;padding:6px 8px;text-align:left;}th{background:#F1F5F9;}
.grid{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:8px 20px;font-size:12px;}
</style>
</head>
<body>
<h1>计算机飞行计划 OFP · ${escapeHtml(plan.planNo)}</h1>
<div class="meta">版本 v${snapshot.version} · 状态 ${plan.status} · 触发动作 ${snapshot.triggerAction} · 计算时间 ${escapeHtml(
    snapshot.calculatedAt,
  )}<br/>AIRAC ${escapeHtml(snapshot.navdataCycle)} · 天气快照 ${escapeHtml(
    snapshot.weatherSnapshotAt,
  )} · 计划创建人 ${escapeHtml(plan.createdBy)}</div>
<div class="demo"><strong>DEMO_DATA_NOT_FOR_DISPATCH</strong> · 演示数据，不作为实际飞行或签派依据。</div>
<h2>计划输入</h2>
<div class="grid">
<div>航线：${escapeHtml(input.origin)} → ${escapeHtml(input.destination)}</div>
<div>机型 / 机号：${escapeHtml(input.aircraftType)} / ${escapeHtml(input.registration ?? '—')}</div>
<div>ETD（UTC）：${escapeHtml(input.etdUtc)}</div>
<div>航路模式：${escapeHtml(input.routeMode)}</div>
<div>航路：${escapeHtml(input.routeText ?? '大圆直飞')}</div>
<div>业载：${Math.round(input.payloadKg).toLocaleString('en-US')} kg</div>
<div>成本指数：${input.costIndex}</div>
<div>巡航高度：${Math.round(input.cruiseAltitudeFt).toLocaleString('en-US')} ft</div>
<div>燃油政策：${escapeHtml(input.fuelPolicyId)}</div>
<div>额外油量：${Math.round(input.extraFuelKg ?? 0).toLocaleString('en-US')} kg</div>
<div>备降：${escapeHtml(input.alternateIcao ?? '自动推荐')}（半径 ${input.alternateRadiusNm ?? 200} NM）</div>
</div>
<h2>摘要</h2>
<div class="grid">
<div>总距离：${result.summary.distanceNm.toFixed(1)} NM</div>
<div>空中时间：${result.summary.flightTimeMin.toFixed(1)} min</div>
<div>Block 时间：${result.summary.blockTimeMin.toFixed(1)} min</div>
<div>起飞油量：${result.summary.takeoffFuelKg.toLocaleString('en-US')} kg</div>
<div>着陆剩余油量：${result.summary.landingFuelKg.toLocaleString('en-US')} kg</div>
<div>起飞重量：${result.weight.towKg.toLocaleString('en-US')} kg</div>
</div>
<h2>航路分段</h2>
<table><thead><tr><th>#</th><th>起点</th><th>终点</th><th>航路</th><th>距离 (NM)</th><th>时间 (min)</th><th>油耗 (kg)</th><th>高度 (ft)</th></tr></thead><tbody>${legs}</tbody></table>
<h2>燃油与重量</h2>
<div class="grid">
<div>滑行油：${result.fuel.taxiKg} kg</div>
<div>航程油：${result.fuel.tripKg} kg</div>
<div>应急油：${result.fuel.contingencyKg} kg</div>
<div>备降油：${result.fuel.alternateKg} kg</div>
<div>最终储备：${result.fuel.finalReserveKg} kg</div>
<div>额外油：${result.fuel.extraKg} kg</div>
<div>ZFW：${result.weight.zfwKg.toLocaleString('en-US')} kg（MZFW ${result.weight.mzfwKg.toLocaleString('en-US')} kg）</div>
<div>TOW：${result.weight.towKg.toLocaleString('en-US')} kg（MTOW ${result.weight.mtowKg.toLocaleString('en-US')} kg）</div>
<div>LW：${result.weight.lwKg.toLocaleString('en-US')} kg（MLW ${result.weight.mlwKg.toLocaleString('en-US')} kg）</div>
<div>重心：${result.weight.cgStatus === 'NOT_COMPUTED' ? '未计算' : result.weight.cgStatus}</div>
<div>限制因素：${escapeHtml(result.weight.limitingFactor ?? '—')}</div>
<div>限制检查：${result.weight.limitsOk ? '通过' : '存在超限'}</div>
</div>
<h2>告警</h2>
<ul class="meta">${warnings}</ul>
</body>
</html>`;
}

function buildMinimalPdf(lines: string[]): Blob {
  const ascii = lines.map((line) => line.replace(/[^\x20-\x7E]/g, '?'));
  const content = `BT /F1 10 Tf 40 790 Td 14 TL ${ascii
    .map(
      (line) =>
        `(${line.replace(/\\/g, '\\\\').replace(/\(/g, '\\(').replace(/\)/g, '\\)')}) Tj T*`,
    )
    .join(' ')} ET`;
  const objects = [
    '<< /Type /Catalog /Pages 2 0 R >>',
    '<< /Type /Pages /Kids [3 0 R] /Count 1 >>',
    '<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Resources << /Font << /F1 4 0 R >> >> /Contents 5 0 R >>',
    '<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>',
    `<< /Length ${content.length} >>\nstream\n${content}\nendstream`,
  ];
  let pdf = '%PDF-1.4\n';
  const offsets: number[] = [];
  objects.forEach((object, index) => {
    offsets.push(pdf.length);
    pdf += `${index + 1} 0 obj\n${object}\nendobj\n`;
  });
  const xref = pdf.length;
  pdf += `xref\n0 ${objects.length + 1}\n0000000000 65535 f \n`;
  for (const offset of offsets) {
    pdf += `${String(offset).padStart(10, '0')} 00000 n \n`;
  }
  pdf += `trailer\n<< /Size ${objects.length + 1} /Root 1 0 R >>\nstartxref\n${xref}\n%%EOF`;
  return new Blob([pdf], { type: 'application/pdf' });
}

let mockFuelPolicyCounter = 1;

function validateAircraftTypeRequest(payload: AircraftTypeUpsertRequest): MockValidationIssue[] {
  const issues: MockValidationIssue[] = [];
  if (typeof payload.icaoCode !== 'string' || !/^[A-Z0-9]{2,8}$/.test(payload.icaoCode)) {
    issues.push({ field: 'icaoCode', message: '机型代码必须为 2–8 位大写字母或数字' });
  }
  if (typeof payload.name !== 'string' || !payload.name.trim() || payload.name.length > 128) {
    issues.push({ field: 'name', message: '机型名称必填且不超过 128 个字符' });
  }
  if (
    typeof payload.category !== 'string' ||
    !payload.category.trim() ||
    payload.category.length > 32
  ) {
    issues.push({ field: 'category', message: '机型类别必填且不超过 32 个字符' });
  }
  if (
    typeof payload.tasKt !== 'number' ||
    !Number.isFinite(payload.tasKt) ||
    payload.tasKt < 1 ||
    payload.tasKt > 2000
  ) {
    issues.push({ field: 'tasKt', message: '巡航真空速必须在 1–2000 kt 之间' });
  }
  if (
    typeof payload.fuelFlowKgH !== 'number' ||
    !Number.isFinite(payload.fuelFlowKgH) ||
    payload.fuelFlowKgH < 1 ||
    payload.fuelFlowKgH > 100000
  ) {
    issues.push({ field: 'fuelFlowKgH', message: '燃油流量必须在 1–100000 kg/h 之间' });
  }
  const weights: Array<[keyof AircraftTypeUpsertRequest, number]> = [
    ['mtowKg', 1],
    ['mlwKg', 1],
    ['mzfwKg', 1],
    ['dowKg', 1],
    ['maxFuelKg', 0],
  ];
  weights.forEach(([field, min]) => {
    const value = payload[field];
    if (
      typeof value !== 'number' ||
      !Number.isInteger(value) ||
      value < min ||
      value > 9_999_999_999
    ) {
      issues.push({ field: String(field), message: `${String(field)} 必须为有效整数` });
    }
  });
  if (
    typeof payload.runwayLenM !== 'number' ||
    !Number.isInteger(payload.runwayLenM) ||
    payload.runwayLenM < 0 ||
    payload.runwayLenM > 10000
  ) {
    issues.push({ field: 'runwayLenM', message: '所需跑道长度必须在 0–10000 米之间' });
  }
  if (
    typeof payload.dowKg === 'number' &&
    typeof payload.mzfwKg === 'number' &&
    payload.dowKg > payload.mzfwKg
  ) {
    issues.push({ field: 'mzfwKg', message: '最大无油重量不能小于使用空重' });
  }
  if (
    typeof payload.mzfwKg === 'number' &&
    typeof payload.mlwKg === 'number' &&
    payload.mzfwKg > payload.mlwKg
  ) {
    issues.push({ field: 'mlwKg', message: '最大着陆重量不能小于最大无油重量' });
  }
  if (
    typeof payload.mlwKg === 'number' &&
    typeof payload.mtowKg === 'number' &&
    payload.mlwKg > payload.mtowKg
  ) {
    issues.push({ field: 'mtowKg', message: '最大起飞重量不能小于最大着陆重量' });
  }
  return issues;
}

function applyAircraftTypePayload(payload: AircraftTypeUpsertRequest, id: string) {
  const detail = {
    id,
    icaoCode: payload.icaoCode.trim().toUpperCase(),
    name: payload.name.trim(),
    category: payload.category.trim().toUpperCase(),
    tasKt: payload.tasKt,
    fuelFlowKgH: payload.fuelFlowKgH,
    mtowKg: payload.mtowKg,
    mlwKg: payload.mlwKg,
    mzfwKg: payload.mzfwKg,
    dowKg: payload.dowKg,
    maxFuelKg: payload.maxFuelKg,
    runwayLenM: payload.runwayLenM,
  };
  const index = MOCK_AIRCRAFT_TYPES.findIndex((item) => item.id === id);
  if (index >= 0) {
    MOCK_AIRCRAFT_TYPES[index] = detail;
  } else {
    MOCK_AIRCRAFT_TYPES.push(detail);
  }
  return detail;
}

function validateFuelPolicyRequest(payload: FuelPolicyUpsertRequest): MockValidationIssue[] {
  const issues: MockValidationIssue[] = [];
  if (typeof payload.name !== 'string' || !payload.name.trim() || payload.name.length > 128) {
    issues.push({ field: 'name', message: '政策名称必填且不超过 128 个字符' });
  }
  if (
    typeof payload.contingencyPct !== 'number' ||
    !Number.isFinite(payload.contingencyPct) ||
    payload.contingencyPct < 0 ||
    payload.contingencyPct > 100
  ) {
    issues.push({ field: 'contingencyPct', message: '备用油比例必须在 0–100% 之间' });
  }
  if (
    typeof payload.finalReserveMin !== 'number' ||
    !Number.isInteger(payload.finalReserveMin) ||
    payload.finalReserveMin < 15 ||
    payload.finalReserveMin > 120
  ) {
    issues.push({ field: 'finalReserveMin', message: '最终储备时间必须在 15–120 分钟之间' });
  }
  if (
    typeof payload.holdingFlowKgH !== 'number' ||
    !Number.isFinite(payload.holdingFlowKgH) ||
    payload.holdingFlowKgH <= 0 ||
    payload.holdingFlowKgH > 100000
  ) {
    issues.push({
      field: 'holdingFlowKgH',
      message: '等待燃油流量必须大于 0 且不超过 100000 kg/h',
    });
  }
  if (
    typeof payload.taxiKg !== 'number' ||
    !Number.isFinite(payload.taxiKg) ||
    payload.taxiKg < 0 ||
    payload.taxiKg > 100000
  ) {
    issues.push({ field: 'taxiKg', message: '滑行燃油不能为负数且不超过 100000 kg' });
  }
  const taxiMin = payload.taxiMin ?? 15;
  if (typeof taxiMin !== 'number' || !Number.isInteger(taxiMin) || taxiMin < 0 || taxiMin > 240) {
    issues.push({ field: 'taxiMin', message: '滑行时间必须在 0–240 分钟之间' });
  }
  if (typeof payload.tankeringEnabled !== 'boolean') {
    issues.push({ field: 'tankeringEnabled', message: 'tankeringEnabled 必须为布尔值' });
  }
  return issues;
}

function applyFuelPolicyPayload(payload: FuelPolicyUpsertRequest, id: string) {
  const detail = {
    id,
    name: payload.name.trim(),
    contingencyPct: payload.contingencyPct,
    finalReserveMin: payload.finalReserveMin,
    holdingFlowKgH: payload.holdingFlowKgH,
    taxiKg: payload.taxiKg,
    taxiMin: payload.taxiMin ?? 15,
    tankeringEnabled: Boolean(payload.tankeringEnabled),
  };
  const index = MOCK_FUEL_POLICIES.findIndex((item) => item.id === id);
  if (index >= 0) {
    MOCK_FUEL_POLICIES[index] = detail;
  } else {
    MOCK_FUEL_POLICIES.push(detail);
  }
  return detail;
}

function authenticateNavdata(
  request: Request,
  permission: string,
): MockActor | ReturnType<typeof error> {
  const found = findByAccessToken(bearer(request));
  if (!found) {
    return error(401, 'UNAUTHORIZED', '未认证或登录已失效');
  }
  const me = meFor(found.account, found.membership);
  if (!me.permissions.includes(permission)) {
    return error(403, 'FORBIDDEN', `缺少 ${permission} 权限`);
  }
  return { me, tenantCode: me.tenant?.code ?? '', userId: me.user.id };
}

interface NavdataStagedPayload {
  airports: AirportUpsertRequest[];
  waypoints: WaypointUpsertRequest[];
  airways: AirwayUpsertRequest[];
}

const mockNavdataAirports: AirportDetail[] = MOCK_AIRPORTS.map((item) => ({
  ...item,
  runways: item.runways.map((runway) => ({ ...runway })),
}));
const mockNavdataWaypoints: Waypoint[] = MOCK_WAYPOINTS.map((item) => ({ ...item }));
const mockNavdataAirways: AirwayDetail[] = MOCK_AIRWAYS.map((item) => ({
  ...item,
  segments: item.segments.map((segment) => ({ ...segment })),
}));
const mockNavdataCycles: AiracCycleSummary[] = [
  {
    id: 'cy_1',
    airacCode: MOCK_NAVDATA_CYCLE.airacCode,
    effectiveFrom: MOCK_NAVDATA_CYCLE.effectiveFrom,
    effectiveTo: MOCK_NAVDATA_CYCLE.effectiveTo,
    status: 'ACTIVE',
    publishedAt: MOCK_NAVDATA_CYCLE.publishedAt,
    airports: mockNavdataAirports.length,
    airways: mockNavdataAirways.length,
    waypoints: mockNavdataWaypoints.length,
  },
  {
    id: 'cy_2',
    airacCode: 'DEMO-2601',
    effectiveFrom: '2026-10-01T00:00:00Z',
    effectiveTo: '2026-11-30T23:59:59Z',
    status: 'EXPIRED',
    publishedAt: '2026-09-25T00:00:00Z',
    airports: 27,
    airways: 78,
    waypoints: 294,
  },
];
const mockAiracJobs = new Map<string, AiracImportJob>();
const mockAiracStaged = new Map<string, NavdataStagedPayload>();
let mockNavdataAirwayCounter = 100;
let mockNavdataCycleCounter = 3;
let mockAiracJobCounter = 1;

async function readJsonBody<T>(request: Request): Promise<T | Response> {
  try {
    const body: unknown = await request.json();
    if (!body || typeof body !== 'object' || Array.isArray(body)) {
      return error(400, 'VALIDATION_ERROR', '请求体必须为 JSON 对象');
    }
    return body as T;
  } catch {
    return error(400, 'VALIDATION_ERROR', '请求体不是有效的 JSON');
  }
}

function validateAirportRequest(
  payload: AirportUpsertRequest,
  requireIcao: boolean,
): MockValidationIssue[] {
  const issues: MockValidationIssue[] = [];
  if (requireIcao || payload.icao !== undefined) {
    if (typeof payload.icao !== 'string' || !/^[A-Z]{4}$/.test(payload.icao)) {
      issues.push({ field: 'icao', message: 'ICAO 代码必须为 4 位大写字母' });
    }
  }
  if (payload.iata !== undefined && payload.iata !== null && payload.iata !== '') {
    if (typeof payload.iata !== 'string' || !/^[A-Z]{3}$/.test(payload.iata)) {
      issues.push({ field: 'iata', message: 'IATA 代码必须为 3 位大写字母' });
    }
  }
  if (typeof payload.name !== 'string' || !payload.name.trim() || payload.name.length > 128) {
    issues.push({ field: 'name', message: '名称必填且不超过 128 个字符' });
  }
  if (typeof payload.city !== 'string' || !payload.city.trim() || payload.city.length > 64) {
    issues.push({ field: 'city', message: '城市必填且不超过 64 个字符' });
  }
  if (
    typeof payload.country !== 'string' ||
    !payload.country.trim() ||
    payload.country.length > 64
  ) {
    issues.push({ field: 'country', message: '国家必填且不超过 64 个字符' });
  }
  if (
    typeof payload.lat !== 'number' ||
    !Number.isFinite(payload.lat) ||
    payload.lat < -90 ||
    payload.lat > 90
  ) {
    issues.push({ field: 'lat', message: '纬度必须在 -90 到 90 之间' });
  }
  if (
    typeof payload.lon !== 'number' ||
    !Number.isFinite(payload.lon) ||
    payload.lon < -180 ||
    payload.lon > 180
  ) {
    issues.push({ field: 'lon', message: '经度必须在 -180 到 180 之间' });
  }
  if (
    typeof payload.elevationFt !== 'number' ||
    !Number.isFinite(payload.elevationFt) ||
    payload.elevationFt < -1000 ||
    payload.elevationFt > 20000
  ) {
    issues.push({ field: 'elevationFt', message: '标高必须在 -1000 到 20000 英尺之间' });
  }
  if (payload.tz !== undefined && payload.tz !== null && payload.tz.length > 64) {
    issues.push({ field: 'tz', message: '时区不超过 64 个字符' });
  }
  if (payload.runways !== undefined) {
    if (!Array.isArray(payload.runways) || payload.runways.length > 20) {
      issues.push({ field: 'runways', message: '跑道数量必须在 0 到 20 条之间' });
    } else {
      const seen = new Set<string>();
      payload.runways.forEach((runway, index) => {
        const prefix = `runways[${index}]`;
        if (typeof runway.designator !== 'string' || !/^[0-9A-Z/]{1,8}$/.test(runway.designator)) {
          issues.push({
            field: `${prefix}.designator`,
            message: '跑道编号必须为 1–8 位大写字母、数字或斜杠',
          });
        } else if (seen.has(runway.designator)) {
          issues.push({ field: `${prefix}.designator`, message: '跑道编号不能重复' });
        } else {
          seen.add(runway.designator);
        }
        if (
          typeof runway.lengthM !== 'number' ||
          !Number.isFinite(runway.lengthM) ||
          runway.lengthM < 500 ||
          runway.lengthM > 6000
        ) {
          issues.push({ field: `${prefix}.lengthM`, message: '跑道长度必须在 500 到 6000 米之间' });
        }
        if (
          runway.headingDeg !== undefined &&
          (typeof runway.headingDeg !== 'number' ||
            !Number.isFinite(runway.headingDeg) ||
            runway.headingDeg < 0 ||
            runway.headingDeg > 360)
        ) {
          issues.push({ field: `${prefix}.headingDeg`, message: '跑道航向必须在 0 到 360 度之间' });
        }
        if (runway.surface !== undefined && runway.surface.length > 32) {
          issues.push({ field: `${prefix}.surface`, message: '道面不超过 32 个字符' });
        }
      });
    }
  }
  return issues;
}

function normalizeAirwaySegment(
  segment: AirwayUpsertRequest['segments'][number],
): AirwayDetail['segments'][number] {
  return {
    seq: segment.seq,
    fromIdent: segment.fromIdent.trim().toUpperCase(),
    toIdent: segment.toIdent.trim().toUpperCase(),
    distanceNm: segment.distanceNm,
    ...(segment.routeType?.trim() ? { routeType: segment.routeType.trim() } : {}),
  };
}

function applyAirportPayload(payload: AirportUpsertRequest, icao: string): AirportDetail {
  const detail: AirportDetail = {
    icao,
    ...(payload.iata?.trim() ? { iata: payload.iata.trim().toUpperCase() } : {}),
    name: payload.name.trim(),
    city: payload.city.trim(),
    country: payload.country.trim(),
    lat: payload.lat,
    lon: payload.lon,
    elevationFt: payload.elevationFt,
    ...(payload.tz?.trim() ? { tz: payload.tz.trim() } : {}),
    status: 'ACTIVE',
    runways: (payload.runways ?? []).map((runway) => ({
      designator: runway.designator.trim().toUpperCase(),
      lengthM: runway.lengthM,
      ...(runway.headingDeg !== undefined && runway.headingDeg !== null
        ? { headingDeg: runway.headingDeg }
        : {}),
      ...(runway.surface?.trim() ? { surface: runway.surface.trim() } : {}),
      ils: Boolean(runway.ils),
    })),
  };
  const index = mockNavdataAirports.findIndex((item) => item.icao === icao);
  if (index >= 0) {
    mockNavdataAirports[index] = detail;
  } else {
    mockNavdataAirports.push(detail);
  }
  return detail;
}

function validateWaypointRequest(
  payload: WaypointUpsertRequest,
  requireIdent: boolean,
): MockValidationIssue[] {
  const issues: MockValidationIssue[] = [];
  if (requireIdent || payload.ident !== undefined) {
    if (typeof payload.ident !== 'string' || !/^[A-Z0-9]{1,5}$/.test(payload.ident)) {
      issues.push({ field: 'ident', message: '航路点标识必须为 1–5 位大写字母或数字' });
    }
  }
  if (
    typeof payload.lat !== 'number' ||
    !Number.isFinite(payload.lat) ||
    payload.lat < -90 ||
    payload.lat > 90
  ) {
    issues.push({ field: 'lat', message: '纬度必须在 -90 到 90 之间' });
  }
  if (
    typeof payload.lon !== 'number' ||
    !Number.isFinite(payload.lon) ||
    payload.lon < -180 ||
    payload.lon > 180
  ) {
    issues.push({ field: 'lon', message: '经度必须在 -180 到 180 之间' });
  }
  if (
    payload.type !== undefined &&
    (typeof payload.type !== 'string' || payload.type.length > 16)
  ) {
    issues.push({ field: 'type', message: '类型不超过 16 个字符' });
  }
  if (payload.region !== undefined && payload.region !== null && payload.region.length > 32) {
    issues.push({ field: 'region', message: '区域不超过 32 个字符' });
  }
  return issues;
}

function applyWaypointPayload(payload: WaypointUpsertRequest, ident: string): Waypoint {
  const waypoint: Waypoint = {
    ident,
    lat: payload.lat,
    lon: payload.lon,
    type: payload.type?.trim() || 'FIX',
    ...(payload.region?.trim() ? { region: payload.region.trim() } : {}),
  };
  const index = mockNavdataWaypoints.findIndex((item) => item.ident === ident);
  if (index >= 0) {
    mockNavdataWaypoints[index] = waypoint;
  } else {
    mockNavdataWaypoints.push(waypoint);
  }
  return waypoint;
}

function validateAirwayRequest(payload: AirwayUpsertRequest): MockValidationIssue[] {
  const issues: MockValidationIssue[] = [];
  if (typeof payload.designator !== 'string' || !/^[A-Z0-9]{1,8}$/.test(payload.designator)) {
    issues.push({ field: 'designator', message: '航路代号必须为 1–8 位大写字母或数字' });
  }
  if (
    payload.type !== undefined &&
    (typeof payload.type !== 'string' || payload.type.length > 16)
  ) {
    issues.push({ field: 'type', message: '类型不超过 16 个字符' });
  }
  if (
    payload.lowerFt !== undefined &&
    payload.lowerFt !== null &&
    (typeof payload.lowerFt !== 'number' ||
      !Number.isFinite(payload.lowerFt) ||
      payload.lowerFt < 0)
  ) {
    issues.push({ field: 'lowerFt', message: '下限高度必须大于等于 0' });
  }
  if (
    payload.upperFt !== undefined &&
    payload.upperFt !== null &&
    (typeof payload.upperFt !== 'number' ||
      !Number.isFinite(payload.upperFt) ||
      payload.upperFt < 0)
  ) {
    issues.push({ field: 'upperFt', message: '上限高度必须大于等于 0' });
  }
  if (
    typeof payload.lowerFt === 'number' &&
    typeof payload.upperFt === 'number' &&
    payload.lowerFt > payload.upperFt
  ) {
    issues.push({ field: 'upperFt', message: '上限高度不能低于下限高度' });
  }
  if (
    !Array.isArray(payload.segments) ||
    payload.segments.length < 1 ||
    payload.segments.length > 500
  ) {
    issues.push({ field: 'segments', message: '航段数量必须在 1 到 500 之间' });
    return issues;
  }
  const seenSeq = new Set<number>();
  payload.segments.forEach((segment, index) => {
    const prefix = `segments[${index}]`;
    if (typeof segment.seq !== 'number' || !Number.isInteger(segment.seq) || segment.seq < 1) {
      issues.push({ field: `${prefix}.seq`, message: '序号必须为大于等于 1 的整数' });
    } else if (seenSeq.has(segment.seq)) {
      issues.push({ field: `${prefix}.seq`, message: '航段序号不能重复' });
    } else {
      seenSeq.add(segment.seq);
    }
    if (typeof segment.fromIdent !== 'string' || !segment.fromIdent.trim()) {
      issues.push({ field: `${prefix}.fromIdent`, message: '起点标识必填' });
    }
    if (typeof segment.toIdent !== 'string' || !segment.toIdent.trim()) {
      issues.push({ field: `${prefix}.toIdent`, message: '终点标识必填' });
    }
    if (
      typeof segment.distanceNm !== 'number' ||
      !Number.isFinite(segment.distanceNm) ||
      segment.distanceNm <= 0
    ) {
      issues.push({ field: `${prefix}.distanceNm`, message: '航段距离必须大于 0' });
    }
    if (segment.routeType !== undefined && segment.routeType.length > 16) {
      issues.push({ field: `${prefix}.routeType`, message: '航路类型不超过 16 个字符' });
    }
  });
  return issues;
}

function applyAirwayPayload(payload: AirwayUpsertRequest, id: string): AirwayDetail {
  const airway: AirwayDetail = {
    id,
    designator: payload.designator.trim().toUpperCase(),
    type: payload.type?.trim() || 'RNAV',
    ...(payload.lowerFt !== undefined && payload.lowerFt !== null
      ? { lowerFt: payload.lowerFt }
      : {}),
    ...(payload.upperFt !== undefined && payload.upperFt !== null
      ? { upperFt: payload.upperFt }
      : {}),
    segments: [...payload.segments]
      .sort((a, b) => a.seq - b.seq)
      .map((segment) => normalizeAirwaySegment(segment)),
  };
  const index = mockNavdataAirways.findIndex((item) => item.id === id);
  if (index >= 0) {
    mockNavdataAirways[index] = airway;
  } else {
    mockNavdataAirways.push(airway);
  }
  return airway;
}

interface ParsedAiracContent {
  payload?: NavdataStagedPayload;
  errors: AiracImportError[];
  processed: number;
  failed: number;
}

const AIRPORT_CSV_COLUMNS = ['icao', 'iata', 'name', 'city', 'country', 'lat', 'lon', 'elevationFt', 'tz'];
const AIRPORT_CSV_REQUIRED = ['icao', 'name', 'city', 'country', 'lat', 'lon', 'elevationFt'];
const RUNWAY_CSV_COLUMNS = ['airportIcao', 'designator', 'lengthM', 'headingDeg', 'surface', 'ils'];
const RUNWAY_CSV_REQUIRED = ['airportIcao', 'designator', 'lengthM'];
const WAYPOINT_CSV_COLUMNS = ['ident', 'lat', 'lon', 'type', 'region'];
const WAYPOINT_CSV_REQUIRED = ['ident', 'lat', 'lon'];
const AIRWAY_CSV_COLUMNS = ['designator', 'type', 'lowerFt', 'upperFt'];
const AIRWAY_CSV_REQUIRED = ['designator'];
const SEGMENT_CSV_COLUMNS = ['airwayDesignator', 'seq', 'fromIdent', 'toIdent', 'distanceNm', 'routeType'];
const SEGMENT_CSV_REQUIRED = ['airwayDesignator', 'seq', 'fromIdent', 'toIdent', 'distanceNm'];
const CSV_FILE_NAMES = ['airports.csv', 'runways.csv', 'waypoints.csv', 'airways.csv', 'airway_segments.csv'];

function parseAiracJson(text: string): ParsedAiracContent {
  let parsed: unknown;
  try {
    parsed = JSON.parse(text);
  } catch {
    return {
      errors: [{ row: 0, field: 'file', message: '文件不是有效的 JSON' }],
      processed: 0,
      failed: 1,
    };
  }
  if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
    return {
      errors: [{ row: 0, field: 'file', message: 'JSON 顶层必须为对象' }],
      processed: 0,
      failed: 1,
    };
  }
  const root = parsed as Record<string, unknown>;
  const payload: NavdataStagedPayload = { airports: [], waypoints: [], airways: [] };
  const errors: AiracImportError[] = [];
  const pushError = (row: number, field: string, message: string) => {
    if (errors.length < 20) {
      errors.push({ row, field, message });
    }
  };
  let processed = 0;
  let failed = 0;

  const airports = root.airports;
  if (airports !== undefined) {
    if (!Array.isArray(airports)) {
      failed += 1;
      pushError(0, 'airports', 'airports 必须为数组');
    } else {
      airports.forEach((entry, index) => {
        processed += 1;
        if (!entry || typeof entry !== 'object' || Array.isArray(entry)) {
          failed += 1;
          pushError(index + 1, `airports[${index}]`, '机场条目必须为对象');
          return;
        }
        const issues = validateAirportRequest(entry as AirportUpsertRequest, true);
        if (issues.length > 0) {
          failed += 1;
          issues.forEach((issue) =>
            pushError(index + 1, `airports[${index}].${issue.field}`, issue.message),
          );
        } else {
          payload.airports.push(entry as AirportUpsertRequest);
        }
      });
    }
  }

  const waypoints = root.waypoints;
  if (waypoints !== undefined) {
    if (!Array.isArray(waypoints)) {
      failed += 1;
      pushError(0, 'waypoints', 'waypoints 必须为数组');
    } else {
      waypoints.forEach((entry, index) => {
        processed += 1;
        if (!entry || typeof entry !== 'object' || Array.isArray(entry)) {
          failed += 1;
          pushError(index + 1, `waypoints[${index}]`, '航路点条目必须为对象');
          return;
        }
        const issues = validateWaypointRequest(entry as WaypointUpsertRequest, true);
        if (issues.length > 0) {
          failed += 1;
          issues.forEach((issue) =>
            pushError(index + 1, `waypoints[${index}].${issue.field}`, issue.message),
          );
        } else {
          payload.waypoints.push(entry as WaypointUpsertRequest);
        }
      });
    }
  }

  const airways = root.airways;
  if (airways !== undefined) {
    if (!Array.isArray(airways)) {
      failed += 1;
      pushError(0, 'airways', 'airways 必须为数组');
    } else {
      airways.forEach((entry, index) => {
        processed += 1;
        if (!entry || typeof entry !== 'object' || Array.isArray(entry)) {
          failed += 1;
          pushError(index + 1, `airways[${index}]`, '航路条目必须为对象');
          return;
        }
        const issues = validateAirwayRequest(entry as AirwayUpsertRequest);
        if (issues.length > 0) {
          failed += 1;
          issues.forEach((issue) =>
            pushError(index + 1, `airways[${index}].${issue.field}`, issue.message),
          );
        } else {
          payload.airways.push(entry as AirwayUpsertRequest);
        }
      });
    }
  }

  if (processed === 0 && errors.length === 0) {
    failed = 1;
    pushError(0, 'file', '至少需要包含 airports、waypoints 或 airways 中的一项');
  }
  if (failed > 0) {
    return { errors, processed, failed };
  }
  return { payload, errors: [], processed, failed: 0 };
}

interface MockCsvRecord {
  row: number;
  data: Record<string, string>;
}

interface MockCsvLine {
  number: number;
  cells: string[];
}

function parseCsvText(text: string): MockCsvLine[] {
  const lines: MockCsvLine[] = [];
  let cells: string[] = [];
  let cell = '';
  let inQuotes = false;
  let rowStarted = false;
  let rowNumber = 1;
  let index = 0;
  while (index < text.length) {
    const ch = text.charAt(index);
    if (inQuotes) {
      if (ch === '"') {
        if (text.charAt(index + 1) === '"') {
          cell += '"';
          index += 2;
        } else {
          inQuotes = false;
          index += 1;
        }
      } else {
        cell += ch;
        index += 1;
      }
    } else if (ch === '"' && cell.length === 0) {
      inQuotes = true;
      rowStarted = true;
      index += 1;
    } else if (ch === ',') {
      cells.push(cell);
      cell = '';
      rowStarted = true;
      index += 1;
    } else if (ch === '\r' || ch === '\n') {
      if (ch === '\r' && text.charAt(index + 1) === '\n') {
        index += 1;
      }
      index += 1;
      if (rowStarted || cells.length > 0 || cell.length > 0) {
        cells.push(cell);
        lines.push({ number: rowNumber, cells });
      }
      cells = [];
      cell = '';
      rowStarted = false;
      rowNumber += 1;
    } else {
      cell += ch;
      rowStarted = true;
      index += 1;
    }
  }
  if (inQuotes) {
    throw new Error(`CSV 引号未闭合（第 ${rowNumber} 行）`);
  }
  if (rowStarted || cells.length > 0 || cell.length > 0) {
    cells.push(cell);
    lines.push({ number: rowNumber, cells });
  }
  return lines;
}

function readMockCsv(
  content: Uint8Array,
  fileName: string,
  columns: string[],
  required: string[],
  pushError: (row: number, field: string, message: string) => void,
): MockCsvRecord[] | null {
  let text = new TextDecoder().decode(content);
  if (text.charCodeAt(0) === 0xfeff) {
    text = text.slice(1);
  }
  let lines: MockCsvLine[];
  try {
    lines = parseCsvText(text);
  } catch (error) {
    pushError(1, fileName, error instanceof Error ? error.message : 'CSV 解析失败');
    return null;
  }
  if (lines.length === 0) {
    pushError(1, fileName, 'CSV 文件为空');
    return null;
  }
  const header = lines[0];
  const canonicalByLower = new Map(columns.map((column) => [column.toLowerCase(), column]));
  const indexByField = new Map<string, number>();
  const unknown: string[] = [];
  header.cells.forEach((rawHeader, index) => {
    const trimmed = rawHeader.trim();
    if (!trimmed) return;
    const canonical = canonicalByLower.get(trimmed.toLowerCase());
    if (!canonical) {
      unknown.push(trimmed);
    } else if (indexByField.has(canonical)) {
      pushError(header.number, `${fileName}.${canonical}`, `列重复：${canonical}`);
    } else {
      indexByField.set(canonical, index);
    }
  });
  if (unknown.length > 0) {
    pushError(header.number, fileName, `存在未知列：${unknown.join('、')}`);
    return null;
  }
  const missing = required.filter((field) => !indexByField.has(field));
  if (missing.length > 0) {
    pushError(header.number, fileName, `缺少必需列：${missing.join('、')}`);
    return null;
  }
  const records: MockCsvRecord[] = [];
  for (let i = 1; i < lines.length; i += 1) {
    const line = lines[i];
    if (line.cells.every((value) => value.trim() === '')) continue;
    const data: Record<string, string> = {};
    indexByField.forEach((columnIndex, field) => {
      data[field] = (line.cells[columnIndex] ?? '').trim();
    });
    records.push({ row: line.number, data });
  }
  return records;
}

function parseAirportCsvFields(data: Record<string, string>): AirportUpsertRequest {
  const toNumber = (value: string | undefined): number => {
    if (value === undefined || value === '') return Number.NaN;
    return Number(value);
  };
  return {
    icao: data.icao ?? '',
    ...(data.iata ? { iata: data.iata } : {}),
    name: data.name ?? '',
    city: data.city ?? '',
    country: data.country ?? '',
    lat: toNumber(data.lat),
    lon: toNumber(data.lon),
    elevationFt: toNumber(data.elevationFt),
    ...(data.tz ? { tz: data.tz } : {}),
    runways: [],
  };
}

function parseAiracCsv(files: Map<string, Uint8Array>): ParsedAiracContent {
  const errors: AiracImportError[] = [];
  const pushError = (row: number, field: string, message: string) => {
    if (errors.length < 20) {
      errors.push({ row, field, message });
    }
  };
  let processed = 0;
  let failed = 0;
  const toNumber = (value: string | undefined): number => {
    if (value === undefined || value === '') return Number.NaN;
    return Number(value);
  };
  const toOptionalNumber = (value: string | undefined): number | undefined => {
    if (value === undefined || value === '') return undefined;
    return Number(value);
  };
  const toOptionalBool = (value: string | undefined): boolean | undefined => {
    if (!value) return undefined;
    if (value.toLowerCase() === 'true') return true;
    if (value.toLowerCase() === 'false') return false;
    return undefined;
  };

  const airports = new Map<string, AirportUpsertRequest>();
  const airportCsv = files.get('airports.csv');
  if (airportCsv) {
    const records = readMockCsv(
      airportCsv,
      'airports.csv',
      [...AIRPORT_CSV_COLUMNS],
      AIRPORT_CSV_REQUIRED,
      pushError,
    );
    if (!records) {
      failed += 1;
    } else {
      const seen = new Set<string>();
      for (const record of records) {
        processed += 1;
        const request = parseAirportCsvFields(record.data);
        const issues = validateAirportRequest(request, true);
        if (request.icao && seen.has(request.icao)) {
          issues.push({ field: 'icao', message: `机场 ICAO 在文件中重复：${request.icao}` });
        } else if (request.icao) {
          seen.add(request.icao);
        }
        if (issues.length > 0) {
          failed += 1;
          issues.forEach((issue) =>
            pushError(record.row, `airports.csv[${record.row}].${issue.field}`, issue.message),
          );
        } else if (request.icao) {
          airports.set(request.icao, request);
        }
      }
    }
  }

  const runwaysCsv = files.get('runways.csv');
  if (runwaysCsv) {
    if (!airportCsv) {
      failed += 1;
      pushError(1, 'runways.csv', 'runways.csv 需要与 airports.csv 一起提供');
    } else {
      const records = readMockCsv(
        runwaysCsv,
        'runways.csv',
        [...RUNWAY_CSV_COLUMNS],
        RUNWAY_CSV_REQUIRED,
        pushError,
      );
      if (!records) {
        failed += 1;
      } else {
        for (const record of records) {
          processed += 1;
          const data = record.data;
          const airport = airports.get((data.airportIcao ?? '').trim().toUpperCase());
          if (!airport) {
            failed += 1;
            pushError(
              record.row,
              `runways.csv[${record.row}].airportIcao`,
              `机场不存在于 airports.csv：${data.airportIcao ?? ''}`,
            );
            continue;
          }
          const ils = toOptionalBool(data.ils);
          const runway = {
            designator: (data.designator ?? '').trim(),
            lengthM: toNumber(data.lengthM),
            ...(data.headingDeg ? { headingDeg: toOptionalNumber(data.headingDeg) as number } : {}),
            ...(data.surface ? { surface: data.surface } : {}),
            ils: ils ?? false,
          };
          const probe: AirportUpsertRequest = {
            icao: airport.icao,
            name: 'probe',
            city: 'probe',
            country: 'probe',
            lat: 0,
            lon: 0,
            elevationFt: 0,
            runways: [runway],
          };
          const issues = validateAirportRequest(probe, false).filter((issue) =>
            issue.field.startsWith('runways'),
          );
          const existing = airport.runways ?? [];
          if (existing.length >= 20) {
            issues.push({ field: 'runways', message: '同一机场跑道数量不能超过 20' });
          }
          if (existing.some((item) => item.designator === runway.designator)) {
            issues.push({
              field: 'runways[0].designator',
              message: `跑道编号不能重复：${runway.designator}`,
            });
          }
          if (issues.length > 0) {
            failed += 1;
            issues.forEach((issue) =>
              pushError(
                record.row,
                `runways.csv[${record.row}].${issue.field.replace(/^runways\[0\]\./, '')}`,
                issue.message,
              ),
            );
          } else {
            airport.runways = [...existing, runway];
          }
        }
      }
    }
  }

  const waypoints: WaypointUpsertRequest[] = [];
  const waypointsCsv = files.get('waypoints.csv');
  if (waypointsCsv) {
    const records = readMockCsv(
      waypointsCsv,
      'waypoints.csv',
      [...WAYPOINT_CSV_COLUMNS],
      WAYPOINT_CSV_REQUIRED,
      pushError,
    );
    if (!records) {
      failed += 1;
    } else {
      const seen = new Set<string>();
      for (const record of records) {
        processed += 1;
        const data = record.data;
        const request: WaypointUpsertRequest = {
          ident: data.ident ?? '',
          lat: toNumber(data.lat),
          lon: toNumber(data.lon),
          ...(data.type ? { type: data.type } : {}),
          ...(data.region ? { region: data.region } : {}),
        };
        const issues = validateWaypointRequest(request, true);
        if (request.ident && seen.has(request.ident)) {
          issues.push({ field: 'ident', message: `航路点识别码在文件中重复：${request.ident}` });
        } else if (request.ident) {
          seen.add(request.ident);
        }
        if (issues.length > 0) {
          failed += 1;
          issues.forEach((issue) =>
            pushError(record.row, `waypoints.csv[${record.row}].${issue.field}`, issue.message),
          );
        } else {
          waypoints.push(request);
        }
      }
    }
  }

  type AirwayDraft = { row: number; request: AirwayUpsertRequest; valid: boolean };
  const airways = new Map<string, AirwayDraft>();
  const airwaysCsv = files.get('airways.csv');
  if (airwaysCsv) {
    const records = readMockCsv(
      airwaysCsv,
      'airways.csv',
      [...AIRWAY_CSV_COLUMNS],
      AIRWAY_CSV_REQUIRED,
      pushError,
    );
    if (!records) {
      failed += 1;
    } else {
      for (const record of records) {
        processed += 1;
        const data = record.data;
        const lowerFt = data.lowerFt ? toOptionalNumber(data.lowerFt) : undefined;
        const upperFt = data.upperFt ? toOptionalNumber(data.upperFt) : undefined;
        const request: AirwayUpsertRequest = {
          designator: (data.designator ?? '').trim(),
          ...(data.type ? { type: data.type } : {}),
          ...(lowerFt !== undefined ? { lowerFt } : {}),
          ...(upperFt !== undefined ? { upperFt } : {}),
          segments: [],
        };
        const issues = validateAirwayRequest({
          ...request,
          segments: [{ seq: 1, fromIdent: 'AA', toIdent: 'BB', distanceNm: 1 }],
        }).filter((issue) => !issue.field.startsWith('segments'));
        if (request.designator && airways.has(request.designator)) {
          issues.push({ field: 'designator', message: `航路代号在文件中重复：${request.designator}` });
        }
        if (issues.length > 0) {
          failed += 1;
          issues.forEach((issue) =>
            pushError(record.row, `airways.csv[${record.row}].${issue.field}`, issue.message),
          );
        }
        if (request.designator && !airways.has(request.designator)) {
          airways.set(request.designator, { row: record.row, request, valid: issues.length === 0 });
        }
      }
    }
  }

  const segmentsCsv = files.get('airway_segments.csv');
  if (segmentsCsv) {
    if (!airwaysCsv) {
      failed += 1;
      pushError(1, 'airway_segments.csv', 'airway_segments.csv 需要与 airways.csv 一起提供');
    } else {
      const records = readMockCsv(
        segmentsCsv,
        'airway_segments.csv',
        [...SEGMENT_CSV_COLUMNS],
        SEGMENT_CSV_REQUIRED,
        pushError,
      );
      if (!records) {
        failed += 1;
      } else {
        const seqsByAirway = new Map<string, Set<number>>();
        for (const record of records) {
          processed += 1;
          const data = record.data;
          const designator = (data.airwayDesignator ?? '').trim();
          const draft = airways.get(designator);
          const issues: MockValidationIssue[] = [];
          if (!draft) {
            issues.push({
              field: 'airwayDesignator',
              message: `航路不存在于 airways.csv：${designator}`,
            });
          }
          const seq = toNumber(data.seq);
          const routeType = data.routeType;
          const segment = {
            seq,
            fromIdent: (data.fromIdent ?? '').trim(),
            toIdent: (data.toIdent ?? '').trim(),
            distanceNm: toNumber(data.distanceNm),
            ...(routeType ? { routeType } : {}),
          };
          const segmentIssues = validateAirwayRequest({
            designator: /^[A-Z0-9]{1,8}$/.test(designator) ? designator : 'TMP1',
            segments: [segment],
          })
            .filter((issue) => issue.field.startsWith('segments[0].'))
            .map((issue) => ({
              field: issue.field.replace(/^segments\[0\]\./, ''),
              message: issue.message,
            }));
          issues.push(...segmentIssues);
          if (designator) {
            const seenSeqs = seqsByAirway.get(designator) ?? new Set<number>();
            if (Number.isInteger(seq)) {
              if (seenSeqs.has(seq)) {
                issues.push({ field: 'seq', message: `航段序号不能重复：${seq}` });
              } else {
                seenSeqs.add(seq);
              }
            }
            seqsByAirway.set(designator, seenSeqs);
          }
          if (draft && draft.request.segments.length >= 500) {
            issues.push({
              field: 'seq',
              message: `航路 ${designator} 的航段数量不能超过 500`,
            });
          }
          if (issues.length > 0) {
            failed += 1;
            issues.forEach((issue) =>
              pushError(
                record.row,
                `airway_segments.csv[${record.row}].${issue.field}`,
                issue.message,
              ),
            );
          } else if (draft) {
            draft.request.segments.push(segment);
          }
        }
      }
    }
  }

  const airwayPayload: AirwayUpsertRequest[] = [];
  for (const draft of airways.values()) {
    if (!draft.valid) continue;
    if (draft.request.segments.length === 0) {
      failed += 1;
      pushError(draft.row, `airways.csv[${draft.row}].segments`, '航路至少需要一个航段');
      continue;
    }
    airwayPayload.push({
      ...draft.request,
      segments: [...draft.request.segments].sort((a, b) => a.seq - b.seq),
    });
  }

  if (failed === 0 && processed === 0) {
    failed = 1;
    pushError(0, 'file', '至少需要包含 airports、waypoints、airways 之一且非空');
  }
  if (failed > 0) {
    return { errors, processed, failed };
  }
  return {
    payload: { airports: [...airports.values()], waypoints, airways: airwayPayload },
    errors: [],
    processed,
    failed: 0,
  };
}

async function inflateZipEntry(data: Uint8Array): Promise<Uint8Array> {
  const Stream = (
    globalThis as unknown as {
      DecompressionStream?: new (format: string) => TransformStream<Uint8Array, Uint8Array>;
    }
  ).DecompressionStream;
  if (!Stream) {
    throw new Error('当前环境不支持解压 ZIP');
  }
  const stream = new Blob([data as BlobPart]).stream().pipeThrough(new Stream('deflate-raw'));
  return new Uint8Array(await new Response(stream).arrayBuffer());
}

async function unzipAirac(bytes: Uint8Array): Promise<Map<string, Uint8Array>> {
  const view = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
  let eocd = -1;
  const minOffset = Math.max(0, bytes.length - 65557);
  for (let i = bytes.length - 22; i >= minOffset; i -= 1) {
    if (view.getUint32(i, true) === 0x06054b50) {
      eocd = i;
      break;
    }
  }
  if (eocd < 0) {
    throw new Error('ZIP 解析失败：不是有效的 ZIP 文件');
  }
  const entryCount = view.getUint16(eocd + 10, true);
  if (entryCount > 64) {
    throw new Error('ZIP 文件条目数量不能超过 64');
  }
  let offset = view.getUint32(eocd + 16, true);
  const decoder = new TextDecoder();
  const files = new Map<string, Uint8Array>();
  let totalBytes = 0;
  for (let i = 0; i < entryCount; i += 1) {
    if (view.getUint32(offset, true) !== 0x02014b50) {
      throw new Error('ZIP 解析失败：中央目录损坏');
    }
    const method = view.getUint16(offset + 10, true);
    const compressedSize = view.getUint32(offset + 20, true);
    const uncompressedSize = view.getUint32(offset + 24, true);
    const nameLen = view.getUint16(offset + 28, true);
    const extraLen = view.getUint16(offset + 30, true);
    const commentLen = view.getUint16(offset + 32, true);
    const localOffset = view.getUint32(offset + 42, true);
    const name = decoder.decode(bytes.subarray(offset + 46, offset + 46 + nameLen));
    offset += 46 + nameLen + extraLen + commentLen;
    const normalized = name.replace(/\\/g, '/');
    if (normalized.endsWith('/')) continue;
    const lowerPath = normalized.toLowerCase();
    if (lowerPath.includes('__macosx/')) continue;
    const baseName = lowerPath.slice(lowerPath.lastIndexOf('/') + 1);
    if (!baseName || baseName === '.ds_store') continue;
    if (!baseName.endsWith('.json') && !baseName.endsWith('.csv')) continue;
    if (normalized.startsWith('/') || normalized.split('/').includes('..')) {
      throw new Error(`ZIP 包含非法路径：${name}`);
    }
    if (view.getUint32(localOffset, true) !== 0x04034b50) {
      throw new Error('ZIP 解析失败：本地文件头损坏');
    }
    const localNameLen = view.getUint16(localOffset + 26, true);
    const localExtraLen = view.getUint16(localOffset + 28, true);
    const dataStart = localOffset + 30 + localNameLen + localExtraLen;
    const compressed = bytes.subarray(dataStart, dataStart + compressedSize);
    let content: Uint8Array;
    if (method === 0) {
      content = compressed;
    } else if (method === 8) {
      content = await inflateZipEntry(compressed);
    } else {
      throw new Error('ZIP 使用了不支持的压缩方式');
    }
    totalBytes += content.length;
    if (totalBytes > 20 * 1024 * 1024 || uncompressedSize > 20 * 1024 * 1024) {
      throw new Error('ZIP 解压后总大小不能超过 20MB');
    }
    if (files.has(baseName)) {
      throw new Error(`ZIP 中存在重复文件：${baseName}`);
    }
    files.set(baseName, content);
  }
  return files;
}

async function parseAiracZip(bytes: Uint8Array): Promise<ParsedAiracContent> {
  const fail = (message: string): ParsedAiracContent => ({
    errors: [{ row: 0, field: 'file', message }],
    processed: 0,
    failed: 1,
  });
  let files: Map<string, Uint8Array>;
  try {
    files = await unzipAirac(bytes);
  } catch (error) {
    return fail(error instanceof Error ? error.message : 'ZIP 解析失败');
  }
  if (files.size === 0) {
    return fail('ZIP 至少需要包含 data.json 或 CSV 数据文件之一');
  }
  const hasJson = files.has('data.json');
  const hasCsv = CSV_FILE_NAMES.some((name) => files.has(name));
  if (hasJson && hasCsv) {
    return fail('ZIP 不能同时包含 data.json 与 CSV 数据文件');
  }
  if (hasJson) {
    return parseAiracJson(new TextDecoder().decode(files.get('data.json')));
  }
  if (!hasCsv) {
    return fail('ZIP 至少需要包含 data.json 或 CSV 数据文件之一');
  }
  return parseAiracCsv(files);
}

const DEFAULT_SIGMET_FIRS = ['ZSHA', 'ZBPE', 'ZGZU'] as const;

function mockSigmetPhenomenon(fir: string): string {
  if (fir === 'ZSHA') return 'TURB';
  if (fir === 'ZBPE') return 'TS';
  if (fir === 'ZGZU') return 'ICE';
  let hash = 0;
  for (const char of fir) {
    hash = (hash * 31 + char.charCodeAt(0)) >>> 0;
  }
  return ['TURB', 'TS', 'ICE'][hash % 3] ?? 'TURB';
}

function mockSigmetText(fir: string, phenomenon: string): string {
  if (phenomenon === 'TS') {
    return `DEMO SIGMET ${fir} 1: EMBD TS FCST WITH GRADUAL INTENSIFICATION. NOT FOR OPERATIONAL USE.`;
  }
  if (phenomenon === 'ICE') {
    return `DEMO SIGMET ${fir} 1: MOD ICE FCST BETWEEN FL100 AND FL200. NOT FOR OPERATIONAL USE.`;
  }
  return `DEMO SIGMET ${fir} 1: MOD TURB FCST BETWEEN FL280 AND FL380. NOT FOR OPERATIONAL USE.`;
}

function mockSigmets(fir: string | null, validAt: Date): Sigmet[] {
  const base = new Date(validAt);
  base.setUTCMinutes(0, 0, 0);
  const validFrom = new Date(base.getTime() - 3600_000).toISOString();
  const validTo = new Date(base.getTime() + 6 * 3600_000).toISOString();
  const firs: readonly string[] = fir ? [fir] : DEFAULT_SIGMET_FIRS;
  return firs.map((item) => {
    const phenomenon = mockSigmetPhenomenon(item);
    return {
      id: `DEMO-${item}-SIGMET-1`,
      fir: item,
      phenomenon,
      validFrom,
      validTo,
      text: mockSigmetText(item, phenomenon),
      source: 'MOCK',
      stale: false,
    };
  });
}

export const handlers = [
  http.post('*/api/v1/auth/login', async ({ request }) => {
    const body = (await request.json()) as LoginRequest;
    const email = body.email.trim().toLowerCase();
    const account = accounts.find((item) => item.email === email);
    if (!account || account.password !== body.password) {
      return error(401, 'INVALID_CREDENTIALS', '邮箱或密码错误');
    }

    if (body.tenantCode) {
      const membership = account.memberships.find(
        (item) => item.tenant.code.toLowerCase() === body.tenantCode?.trim().toLowerCase(),
      );
      if (!membership) {
        return error(403, 'TENANT_DISABLED', '租户不可用，请联系管理员');
      }
      rememberRefresh(account, membership);
      return HttpResponse.json<LoginResult>(
        ok({
          requiresTenantSelection: false,
          ...sessionFor(account, membership),
        }),
      );
    }

    if (account.memberships.length > 1) {
      const tenants: TenantOption[] = account.memberships.map((membership) => ({
        membershipId: membership.membershipId,
        tenantCode: membership.tenant.code,
        tenantName: membership.tenant.name,
        roleCode: membership.roleCode,
      }));
      return HttpResponse.json<LoginResult>(
        ok({
          requiresTenantSelection: true,
          selectionToken: SELECTION_TOKEN,
          tenants,
        }),
      );
    }

    const membership = account.memberships[0];
    rememberRefresh(account, membership);
    return HttpResponse.json<LoginResult>(
      ok({
        requiresTenantSelection: false,
        ...sessionFor(account, membership),
      }),
    );
  }),

  http.post('*/api/v1/auth/select-tenant', async ({ request }) => {
    const token = bearer(request);
    if (token !== SELECTION_TOKEN) {
      return error(401, 'UNAUTHORIZED', '选择凭证无效或已过期，请重新登录');
    }
    const body = (await request.json()) as SelectTenantRequest;
    for (const account of accounts) {
      const membership = account.memberships.find(
        (item) => item.membershipId === body.membershipId,
      );
      if (membership) {
        rememberRefresh(account, membership);
        return HttpResponse.json<AuthSessionResult>(sessionResult(sessionFor(account, membership)));
      }
    }
    return error(401, 'UNAUTHORIZED', '选择凭证无效或已过期，请重新登录');
  }),

  http.post('*/api/v1/auth/refresh', ({ request }) => {
    if (!refreshAccount) restoreRefresh();
    if (!refreshAccount) {
      return error(401, 'UNAUTHORIZED', '登录已失效，请重新登录');
    }
    const membership = refreshMembershipId
      ? refreshAccount.memberships.find((item) => item.membershipId === refreshMembershipId)
      : undefined;
    if (refreshMembershipId && !membership) {
      return error(401, 'UNAUTHORIZED', '登录已失效，请重新登录');
    }
    if (bearer(request) !== null) {
      return error(400, 'VALIDATION_ERROR', '刷新请求不应携带 Authorization');
    }
    return HttpResponse.json<AuthSessionResult>(
      sessionResult(sessionFor(refreshAccount, membership)),
    );
  }),

  http.post('*/api/v1/auth/logout', () => {
    clearRefresh();
    return HttpResponse.json<MessageResult>(ok({ message: '已退出登录' }));
  }),

  http.get('*/api/v1/auth/sso/providers', () => {
    return HttpResponse.json<SsoProviderListResult>(
      ok({ providers: [{ code: 'mock', name: '演示企业单点登录' }] }),
    );
  }),

  http.get('*/api/v1/auth/sso/:providerCode/start', ({ params }) => {
    if (params.providerCode !== 'mock') {
      return error(404, 'NOT_FOUND', '单点登录提供商不存在或未启用');
    }
    return HttpResponse.json<SsoStartResult>(ok({ authorizationUrl: '/sso/callback?mock=1' }));
  }),

  http.post('*/api/v1/auth/sso/exchange', () => {
    const account =
      accounts.find((item) => item.email === 'admin@demo.aero') ??
      accounts.find((item) => Boolean(item.tenant));
    if (!account) {
      return error(403, 'FORBIDDEN', '单点登录账号未开通或已停用，请联系管理员');
    }
    rememberRefresh(account);
    return HttpResponse.json<LoginResult>(
      ok({
        requiresTenantSelection: false,
        ...sessionFor(account),
      }),
    );
  }),

  http.post('*/api/v1/auth/accept-invitation', async ({ request }) => {
    const body = (await request.json().catch(() => null)) as {
      token?: string;
      password?: string;
    } | null;
    const token = (body?.token ?? '').trim();
    const password = body?.password ?? '';
    const issues: MockValidationIssue[] = [];
    if (token.length < 16 || token.length > 200) {
      issues.push({ field: 'token', message: '邀请令牌无效' });
    }
    if (password.length < 8 || password.length > 128) {
      issues.push({ field: 'password', message: '密码长度需为 8–128 个字符' });
    } else if (!/[A-Za-z]/.test(password) || !/\d/.test(password)) {
      issues.push({ field: 'password', message: '密码需同时包含字母与数字' });
    }
    if (issues.length > 0) return validationError(issues);
    const invitation = mockTeamInvitations.find((item) => item.token === token);
    if (!invitation) return error(404, 'NOT_FOUND', '邀请不存在或已失效');
    const effective = effectiveInvitationStatus(invitation);
    if (effective !== 'PENDING') {
      if (effective === 'EXPIRED' && invitation.status === 'PENDING') {
        invitation.status = 'EXPIRED';
      }
      if (effective === 'ACCEPTED') return error(409, 'CONFLICT', '邀请已被使用');
      if (effective === 'REVOKED') return error(409, 'CONFLICT', '邀请已被撤销');
      return error(409, 'CONFLICT', '邀请已过期');
    }
    if (
      findMockAccountByEmail(invitation.email) ||
      mockTeamMembers.some((item) => item.email.toLowerCase() === invitation.email.toLowerCase())
    ) {
      return error(409, 'CONFLICT', '该邮箱已被使用', [
        { field: 'email', message: '该邮箱已被使用' },
      ]);
    }
    const role = TENANT_ROLES.find((item) => item.code === invitation.roleCode) ?? TENANT_ROLES[2]!;
    const tenant = MOCK_TENANTS[invitation.tenantCode] ?? MOCK_TENANTS.demo!;
    const acceptedAt = new Date().toISOString();
    mockTeamMemberCounter += 1;
    const sequence = mockTeamMemberCounter;
    const userId = `usr_${100 + sequence}`;
    mockTeamMembers.push({
      id: `tm_${sequence}`,
      tenantCode: invitation.tenantCode,
      userId,
      email: invitation.email,
      displayName: invitation.displayName,
      roleCode: role.code,
      roleName: role.name,
      status: 'ACTIVE',
      joinedAt: acceptedAt,
    });
    accounts.push({
      email: invitation.email,
      password,
      accessToken: `mock-access-${userId}`,
      user: {
        id: userId,
        email: invitation.email,
        displayName: invitation.displayName,
        platformAdmin: false,
      },
      tenant,
      roles: [role.code],
      permissions: role.permissions,
      memberships: [],
    });
    invitation.status = 'ACCEPTED';
    invitation.acceptedAt = acceptedAt;
    return HttpResponse.json(
      ok({
        email: invitation.email,
        tenantCode: invitation.tenantCode,
        message: '邀请已接受，请使用新密码登录',
      }),
    );
  }),

  http.get('*/api/v1/me', ({ request }) => {
    const found = findByAccessToken(bearer(request));
    if (!found) {
      return error(401, 'UNAUTHORIZED', '未认证或登录已失效');
    }
    return HttpResponse.json<MeResult>(ok(meFor(found.account, found.membership)));
  }),

  http.get('*/api/v1/roles', ({ request }) => {
    const found = findByAccessToken(bearer(request));
    if (!found) return error(401, 'UNAUTHORIZED', '未认证或登录已失效');
    const url = new URL(request.url);
    const scope = (url.searchParams.get('scope') ?? 'tenant').trim().toLowerCase();
    if (scope !== 'tenant' && scope !== 'platform') {
      return error(400, 'VALIDATION_ERROR', '请求参数校验失败', [
        { field: 'scope', message: 'scope 仅支持 tenant 或 platform' },
      ]);
    }
    if (scope === 'platform' && !meFor(found.account, found.membership).user.platformAdmin) {
      return error(403, 'FORBIDDEN', '仅平台管理员可查看平台角色');
    }
    return HttpResponse.json(ok({ items: scope === 'tenant' ? TENANT_ROLES : PLATFORM_ROLES }));
  }),

  http.get('*/api/v1/team/members', ({ request }) => {
    const auth = authenticate(request, 'team:read');
    if (!isActor(auth)) return auth;
    const items = mockTeamMembers
      .filter((member) => member.tenantCode === auth.tenantCode)
      .map(toMockTeamMember);
    return HttpResponse.json(ok({ items }));
  }),

  http.post('*/api/v1/team/members', async ({ request }) => {
    const auth = authenticate(request, 'team:manage');
    if (!isActor(auth)) return auth;
    const body = (await request.json().catch(() => null)) as {
      email?: string;
      displayName?: string;
      roleCode?: string;
    } | null;
    if (!body) {
      return error(400, 'VALIDATION_ERROR', '请求参数校验失败', [
        { field: 'request', message: '请求体不能为空' },
      ]);
    }
    const email = (body.email ?? '').trim().toLowerCase();
    const displayName = (body.displayName ?? '').trim();
    const roleCode = (body.roleCode ?? '').trim().toUpperCase();
    const issues: MockValidationIssue[] = [];
    if (!email || !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)) {
      issues.push({ field: 'email', message: '邮箱格式无效' });
    }
    if (!displayName || displayName.length > 100) {
      issues.push({ field: 'displayName', message: '姓名必填且不超过 100 个字符' });
    }
    const role = TENANT_ROLES.find((item) => item.code === roleCode);
    if (!role) {
      issues.push({ field: 'roleCode', message: '角色不存在' });
    }
    if (issues.length > 0) return validationError(issues);
    if (mockTeamMembers.some((member) => member.email.toLowerCase() === email)) {
      return error(409, 'CONFLICT', '该邮箱已被使用', [
        { field: 'email', message: '该邮箱已被使用' },
      ]);
    }
    mockTeamMemberCounter += 1;
    const member: MockTeamMember = {
      id: `tm_${mockTeamMemberCounter}`,
      tenantCode: auth.tenantCode,
      userId: `usr_${100 + mockTeamMemberCounter}`,
      email,
      displayName,
      roleCode: roleCode,
      roleName: role!.name,
      status: 'ACTIVE',
      joinedAt: new Date().toISOString(),
    };
    mockTeamMembers.push(member);
    return HttpResponse.json(
      ok({ member: toMockTeamMember(member), initialPassword: generateInitialPassword() }),
    );
  }),

  http.patch('*/api/v1/team/members/:id', async ({ request, params }) => {
    const auth = authenticate(request, 'team:manage');
    if (!isActor(auth)) return auth;
    const id = String(params.id ?? '');
    const member = mockTeamMembers.find(
      (item) => item.tenantCode === auth.tenantCode && item.id === id,
    );
    if (!member) return error(404, 'NOT_FOUND', '成员不存在');
    const body = (await request.json().catch(() => null)) as {
      roleCode?: string;
      status?: string;
    } | null;
    if (!body || (body.roleCode === undefined && body.status === undefined)) {
      return error(400, 'VALIDATION_ERROR', '请求参数校验失败', [
        { field: 'request', message: '至少提供 roleCode 或 status 之一' },
      ]);
    }
    const crossRole = body.roleCode === undefined;
    const newRoleCode = crossRole ? member.roleCode : (body.roleCode ?? '').trim().toUpperCase();
    const role = TENANT_ROLES.find((item) => item.code === newRoleCode);
    if (!role) {
      return error(400, 'VALIDATION_ERROR', '请求参数校验失败', [
        { field: 'roleCode', message: '角色不存在' },
      ]);
    }
    let newStatus: 'ACTIVE' | 'DISABLED' = member.status;
    if (body.status !== undefined) {
      const status = String(body.status).trim().toUpperCase();
      if (status !== 'ACTIVE' && status !== 'DISABLED') {
        return error(400, 'VALIDATION_ERROR', '请求参数校验失败', [
          { field: 'status', message: 'status 仅支持 ACTIVE 或 DISABLED' },
        ]);
      }
      newStatus = status;
    }
    const roleChanged = newRoleCode !== member.roleCode;
    const statusChanged = newStatus !== member.status;
    if (!roleChanged && !statusChanged) {
      return HttpResponse.json(ok(toMockTeamMember(member)));
    }
    if (member.userId === auth.userId) {
      if (newStatus === 'DISABLED') return error(409, 'CONFLICT', '不能禁用自己的账号');
      if (roleChanged) return error(409, 'CONFLICT', '不能修改自己的角色');
    }
    const losesActiveAdmin =
      member.roleCode === 'TENANT_ADMIN' &&
      member.status === 'ACTIVE' &&
      (newRoleCode !== 'TENANT_ADMIN' || newStatus !== 'ACTIVE');
    if (losesActiveAdmin) {
      const otherAdmins = mockTeamMembers.filter(
        (item) =>
          item.tenantCode === auth.tenantCode &&
          item.id !== member.id &&
          item.roleCode === 'TENANT_ADMIN' &&
          item.status === 'ACTIVE',
      );
      if (otherAdmins.length === 0) {
        return error(409, 'LAST_TENANT_ADMIN', '租户至少保留一名启用中的租户管理员');
      }
    }
    member.roleCode = newRoleCode;
    member.roleName = role.name;
    member.status = newStatus;
    return HttpResponse.json(ok(toMockTeamMember(member)));
  }),

  http.get('*/api/v1/team/invitations', ({ request }) => {
    const auth = authenticate(request, 'team:read');
    if (!isActor(auth)) return auth;
    const items = mockTeamInvitations
      .filter((item) => item.tenantCode === auth.tenantCode)
      .sort((a, b) => {
        if (a.createdAt !== b.createdAt) return b.createdAt.localeCompare(a.createdAt);
        return Number(b.id.slice(4)) - Number(a.id.slice(4));
      })
      .map(toMockInvitation);
    return HttpResponse.json(ok({ items }));
  }),

  http.post('*/api/v1/team/invitations', async ({ request }) => {
    const auth = authenticate(request, 'team:manage');
    if (!isActor(auth)) return auth;
    const body = (await request.json().catch(() => null)) as {
      email?: string;
      displayName?: string;
      roleCode?: string;
    } | null;
    if (!body) {
      return error(400, 'VALIDATION_ERROR', '请求参数校验失败', [
        { field: 'request', message: '请求体不能为空' },
      ]);
    }
    const email = (body.email ?? '').trim().toLowerCase();
    const displayName = (body.displayName ?? '').trim();
    const roleCode = (body.roleCode ?? '').trim().toUpperCase();
    const issues: MockValidationIssue[] = [];
    if (!email || email.length > 254 || !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)) {
      issues.push({ field: 'email', message: '邮箱格式无效' });
    }
    if (!displayName || displayName.length > 100) {
      issues.push({ field: 'displayName', message: '姓名必填且不超过 100 个字符' });
    }
    const role = TENANT_ROLES.find((item) => item.code === roleCode);
    if (!role) {
      issues.push({ field: 'roleCode', message: '角色不存在' });
    }
    if (issues.length > 0) return validationError(issues);
    if (
      findMockAccountByEmail(email) ||
      mockTeamMembers.some((item) => item.email.toLowerCase() === email)
    ) {
      return error(409, 'CONFLICT', '该邮箱已被使用', [
        { field: 'email', message: '该邮箱已被使用' },
      ]);
    }
    if (
      mockTeamInvitations.some(
        (item) =>
          item.tenantCode === auth.tenantCode &&
          item.email === email &&
          effectiveInvitationStatus(item) === 'PENDING',
      )
    ) {
      return error(409, 'CONFLICT', '该邮箱已有待接受的邀请', [
        { field: 'email', message: '该邮箱已有待接受的邀请' },
      ]);
    }
    const now = new Date();
    const createdAt = now.toISOString();
    const expiresAt = new Date(now.getTime() + 7 * 24 * 60 * 60 * 1000).toISOString();
    mockTeamInvitationCounter += 1;
    const token = generateMockInviteToken();
    const invitation: MockTeamInvitation = {
      id: `inv_${mockTeamInvitationCounter}`,
      tenantCode: auth.tenantCode,
      email,
      displayName,
      roleCode: role!.code as TeamInvitationRoleCode,
      roleName: role!.name,
      status: 'PENDING',
      expiresAt,
      acceptedAt: null,
      createdAt,
      token,
    };
    mockTeamInvitations.push(invitation);
    return HttpResponse.json(
      ok({
        invitation: toMockInvitation(invitation),
        inviteToken: token,
        emailDelivery: 'DISABLED',
      }),
    );
  }),

  http.post('*/api/v1/team/invitations/:id/revoke', ({ request, params }) => {
    const auth = authenticate(request, 'team:manage');
    if (!isActor(auth)) return auth;
    const id = String(params.id ?? '');
    const invitation = mockTeamInvitations.find(
      (item) => item.tenantCode === auth.tenantCode && item.id === id,
    );
    if (!invitation) return error(404, 'NOT_FOUND', '邀请不存在');
    const effective = effectiveInvitationStatus(invitation);
    if (effective === 'EXPIRED') {
      invitation.status = 'EXPIRED';
      return error(409, 'CONFLICT', '邀请已过期');
    }
    if (effective !== 'PENDING') return error(409, 'CONFLICT', '仅待接受的邀请可以撤销');
    invitation.status = 'REVOKED';
    return HttpResponse.json(ok(toMockInvitation(invitation)));
  }),

  http.post('*/api/v1/audit-logs/search', async ({ request }) => {
    const auth = authenticateAudit(request);
    if (auth instanceof Response) return auth;
    const body = (await request.json().catch(() => null)) as AuditLogSearchRequest | null;
    if (!body) {
      return validationError([{ field: 'request', message: '请求体不能为空' }]);
    }
    if (body.from && body.to && new Date(body.from).getTime() > new Date(body.to).getTime()) {
      return validationError([{ field: 'from', message: '开始时间不能晚于结束时间' }]);
    }
    const page = body.page ?? 1;
    const size = body.size ?? 20;
    if (!Number.isInteger(page) || page < 1 || page > 10000) {
      return validationError([{ field: 'page', message: 'page 必须为 1–10000 的整数' }]);
    }
    if (!Number.isInteger(size) || size < 1 || size > 100) {
      return validationError([{ field: 'size', message: 'size 必须为 1–100 的整数' }]);
    }
    let rows = filterMockAuditLogs(body);
    if (!auth.me.user.platformAdmin) {
      const ownTenant = auth.me.tenant?.id;
      if (!ownTenant) return error(403, 'FORBIDDEN', '当前会话未绑定租户');
      if (body.tenantId && body.tenantId !== ownTenant) {
        return error(403, 'FORBIDDEN', '无权查看其他租户审计日志');
      }
      rows = rows.filter((entry) => entry.tenantId === ownTenant);
    }
    const items = rows.slice((page - 1) * size, page * size);
    return HttpResponse.json<AuditLogPageResult>(ok({ items, page, size, total: rows.length }));
  }),

  http.post('*/api/v1/audit-logs/export', async ({ request }) => {
    const auth = authenticateAudit(request);
    if (auth instanceof Response) return auth;
    const body = (await request.json().catch(() => null)) as AuditLogSearchRequest | null;
    if (!body) {
      return validationError([{ field: 'request', message: '请求体不能为空' }]);
    }
    let rows = filterMockAuditLogs(body);
    if (!auth.me.user.platformAdmin) {
      const ownTenant = auth.me.tenant?.id;
      if (!ownTenant) return error(403, 'FORBIDDEN', '当前会话未绑定租户');
      if (body.tenantId && body.tenantId !== ownTenant) {
        return error(403, 'FORBIDDEN', '无权查看其他租户审计日志');
      }
      rows = rows.filter((entry) => entry.tenantId === ownTenant);
    }
    const lines = [
      '时间(UTC),租户标识,租户标识码,租户名称,操作人邮箱,操作人姓名,动作,资源类型,资源ID,结果,traceId,详情',
      ...rows.map((entry) =>
        [
          entry.createdAt,
          entry.tenantId ?? '',
          entry.tenantCode ?? '',
          entry.tenantName ?? '',
          entry.actorEmail ?? '',
          entry.actorName ?? '',
          entry.action,
          entry.resourceType ?? '',
          entry.resourceId ?? '',
          entry.result,
          entry.traceId ?? '',
          JSON.stringify(entry.detail),
        ]
          .map((cell) => auditCsvCell(String(cell)))
          .join(','),
      ),
    ];
    const csv = `\uFEFF${lines.join('\r\n')}\r\n`;
    return new HttpResponse(csv, {
      status: 200,
      headers: {
        'Content-Type': 'text/csv;charset=UTF-8',
        'Content-Disposition': 'attachment; filename="audit-logs-mock.csv"',
      },
    });
  }),

  http.get('*/api/v1/audit-logs/:id', ({ request, params }) => {
    const auth = authenticateAudit(request);
    if (auth instanceof Response) return auth;
    const id = String(params.id ?? '');
    if (!/^aud_[1-9][0-9]*$/.test(id)) {
      return validationError([{ field: 'id', message: '审计日志标识格式无效' }]);
    }
    const entry = mockAuditLogs.find((item) => item.id === id);
    if (!entry) return error(404, 'NOT_FOUND', '审计日志不存在');
    if (!auth.me.user.platformAdmin && entry.tenantId !== auth.me.tenant?.id) {
      return error(404, 'NOT_FOUND', '审计日志不存在');
    }
    return HttpResponse.json<AuditLogResult>(ok(entry));
  }),

  http.get('*/api/v1/subscription', ({ request }) => {
    const auth = authenticate(request, 'subscription:read');
    if (!isActor(auth)) return auth;
    const subscription = mockSubscriptions[auth.tenantCode];
    if (!subscription) return error(404, 'NOT_FOUND', '当前租户暂无订阅信息');
    return HttpResponse.json(
      ok({
        planCode: subscription.planCode,
        planName: subscription.planName,
        status: subscription.status,
        startsAt: subscription.startsAt,
        ...(subscription.endsAt ? { endsAt: subscription.endsAt } : {}),
        calcQuotaMonthly: subscription.calcQuotaMonthly,
        calcUsed: subscription.calcUsed,
        remaining: Math.max(0, subscription.calcQuotaMonthly - subscription.calcUsed),
        features: subscription.features,
      }),
    );
  }),

  http.get('*/api/v1/subscription/usage', ({ request }) => {
    const auth = authenticate(request, 'subscription:read');
    if (!isActor(auth)) return auth;
    const url = new URL(request.url);
    const page = Number.parseInt(url.searchParams.get('page') ?? '1', 10);
    const size = Number.parseInt(url.searchParams.get('size') ?? '20', 10);
    if (!Number.isInteger(page) || page < 1 || page > 10000) {
      return error(400, 'VALIDATION_ERROR', '请求参数校验失败', [
        { field: 'page', message: 'page 必须为 1–10000 的整数' },
      ]);
    }
    if (!Number.isInteger(size) || size < 1 || size > 100) {
      return error(400, 'VALIDATION_ERROR', '请求参数校验失败', [
        { field: 'size', message: 'size 必须为 1–100 的整数' },
      ]);
    }
    const today = new Date().toISOString().slice(0, 10);
    const to = url.searchParams.get('to') ?? today;
    const from = url.searchParams.get('from') ?? `${to.slice(0, 7)}-01`;
    if (from > to) {
      return error(400, 'VALIDATION_ERROR', '请求参数校验失败', [
        { field: 'from', message: 'from 不能晚于 to' },
      ]);
    }
    const filtered = mockUsageRecords
      .filter((record) => {
        if (record.tenantCode !== auth.tenantCode) return false;
        const date = record.occurredAt.slice(0, 10);
        return date >= from && date <= to;
      })
      .sort((a, b) => b.occurredAt.localeCompare(a.occurredAt) || b.id.localeCompare(a.id));
    const total = filtered.length;
    const start = (page - 1) * size;
    const items = filtered.slice(start, start + size).map((record) => ({
      id: record.id,
      occurredAt: record.occurredAt,
      action: record.action,
      target: record.target,
      units: record.units,
      status: record.status,
    }));
    return HttpResponse.json(ok({ items, page, size, total }));
  }),

  http.get('*/api/v1/subscription-plans', ({ request }) => {
    const found = findByAccessToken(bearer(request));
    if (!found) return error(401, 'UNAUTHORIZED', '未认证或登录已失效');
    const me = meFor(found.account, found.membership);
    const canRead = me.permissions.includes('subscription:read');
    const canManage = me.permissions.includes('tenant:manage');
    if (!canRead && !canManage) {
      return error(403, 'FORBIDDEN', '缺少 subscription:read 或 tenant:manage 权限');
    }
    const items = canManage
      ? mockSubscriptionPlans
      : mockSubscriptionPlans.filter((plan) => plan.status === 'ACTIVE');
    return HttpResponse.json<SubscriptionPlanListResult>(
      ok({ items: items.map(toMockSubscriptionPlan) }),
    );
  }),

  http.get('*/api/v1/subscription/orders', ({ request }) => {
    const auth = authenticate(request, 'subscription:read');
    if (!isActor(auth)) return auth;
    const items = mockSubscriptionOrders
      .filter((order) => order.tenantCode === auth.tenantCode)
      .slice()
      .sort((a, b) => b.createdAt.localeCompare(a.createdAt))
      .slice(0, 20)
      .map(toMockSubscriptionOrder);
    return HttpResponse.json<SubscriptionOrderListResult>(ok({ items }));
  }),

  http.post('*/api/v1/subscription/orders', async ({ request }) => {
    const auth = authenticate(request, 'subscription:manage');
    if (!isActor(auth)) return auth;
    const body = (await request.json().catch(() => null)) as { planCode?: string } | null;
    const planCode = (body?.planCode ?? '').trim().toLowerCase();
    if (!/^[a-z0-9-]{1,32}$/.test(planCode)) {
      return error(400, 'VALIDATION_ERROR', '请求参数校验失败', [
        { field: 'planCode', message: '套餐代码格式无效' },
      ]);
    }
    const plan = mockSubscriptionPlans.find(
      (item) => item.code === planCode && item.status === 'ACTIVE',
    );
    if (!plan) return error(404, 'NOT_FOUND', '套餐不存在或已停用');
    const order: MockSubscriptionOrderState = {
      orderNo: nextMockOrderNo(),
      tenantCode: auth.tenantCode,
      planCode: plan.code,
      planName: plan.name,
      amountCents: plan.priceCents,
      currency: 'CNY',
      status: 'PENDING',
      paymentProvider: 'DEMO',
      createdAt: new Date().toISOString(),
      paidAt: null,
    };
    mockSubscriptionOrders.unshift(order);
    return HttpResponse.json<SubscriptionOrderResult>(ok(toMockSubscriptionOrder(order)));
  }),

  http.post('*/api/v1/subscription/orders/:orderNo/pay', ({ request, params }) => {
    const auth = authenticate(request, 'subscription:manage');
    if (!isActor(auth)) return auth;
    const orderNo = String(params.orderNo ?? '');
    const order = mockSubscriptionOrders.find(
      (item) => item.tenantCode === auth.tenantCode && item.orderNo === orderNo,
    );
    if (!order) return error(404, 'NOT_FOUND', '订单不存在');
    if (order.status === 'CANCELLED') {
      return error(409, 'CONFLICT', '订单状态不允许支付');
    }
    if (order.status === 'PENDING') {
      const paidAt = new Date();
      const endsAt = new Date(paidAt);
      endsAt.setMonth(endsAt.getMonth() + 1);
      order.status = 'PAID';
      order.paidAt = paidAt.toISOString();
      const subscription = mockSubscriptions[order.tenantCode];
      const plan = mockSubscriptionPlans.find((item) => item.code === order.planCode);
      if (subscription && plan) {
        subscription.planCode = plan.code;
        subscription.planName = plan.name;
        subscription.status = 'ACTIVE';
        subscription.startsAt = paidAt.toISOString();
        subscription.endsAt = endsAt.toISOString();
        subscription.quotaOverride = null;
        subscription.calcQuotaMonthly = plan.calcQuotaMonthly;
        subscription.features = { ...plan.features };
      }
    }
    return HttpResponse.json<SubscriptionOrderResult>(ok(toMockSubscriptionOrder(order)));
  }),

  http.get('*/api/v1/tenants', ({ request }) => {
    const auth = authenticatePlatformAdmin(request);
    if (!isActor(auth)) return auth;
    const url = new URL(request.url);
    const paging = parseAdminPage(url);
    if (paging instanceof Response) return paging;
    const q = (url.searchParams.get('q') ?? '').trim().toLowerCase();
    const status = (url.searchParams.get('status') ?? 'ALL').trim().toUpperCase();
    if (status !== 'ALL' && status !== 'ACTIVE' && status !== 'SUSPENDED') {
      return error(400, 'VALIDATION_ERROR', '请求参数校验失败', [
        { field: 'status', message: 'status 仅支持 ALL、ACTIVE 或 SUSPENDED' },
      ]);
    }
    const planCode = (url.searchParams.get('planCode') ?? '').trim().toLowerCase();
    const filtered = mockAdminTenants
      .map(toAdminTenant)
      .filter((tenant) => {
        if (q && !`${tenant.code} ${tenant.name}`.toLowerCase().includes(q)) return false;
        if (status !== 'ALL' && tenant.status !== status) return false;
        if (planCode && tenant.planCode !== planCode) return false;
        return true;
      })
      .sort((a, b) => Number(b.id.replace('tn_', '')) - Number(a.id.replace('tn_', '')));
    const start = (paging.page - 1) * paging.size;
    return HttpResponse.json(
      ok({
        items: filtered.slice(start, start + paging.size),
        page: paging.page,
        size: paging.size,
        total: filtered.length,
      }),
    );
  }),

  http.post('*/api/v1/tenants', async ({ request }) => {
    const auth = authenticatePlatformAdmin(request);
    if (!isActor(auth)) return auth;
    const body = (await request.json().catch(() => null)) as {
      code?: string;
      name?: string;
      adminEmail?: string;
      adminDisplayName?: string;
      planCode?: string;
    } | null;
    if (!body) {
      return error(400, 'VALIDATION_ERROR', '请求参数校验失败', [
        { field: 'request', message: '请求体不能为空' },
      ]);
    }
    const code = (body.code ?? '').trim().toLowerCase();
    const name = (body.name ?? '').trim();
    const adminEmail = (body.adminEmail ?? '').trim().toLowerCase();
    const adminDisplayName = (body.adminDisplayName ?? '').trim();
    const planCode = (body.planCode ?? '').trim().toLowerCase();
    const issues: MockValidationIssue[] = [];
    if (!/^[a-z0-9-]{3,32}$/.test(code)) {
      issues.push({ field: 'code', message: '租户代码须为 3–32 位小写字母、数字或连字符' });
    }
    if (!name || name.length > 128) {
      issues.push({ field: 'name', message: '租户名称必填且不超过 128 个字符' });
    }
    if (!adminEmail || !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(adminEmail)) {
      issues.push({ field: 'adminEmail', message: '管理员邮箱格式无效' });
    }
    if (!adminDisplayName || adminDisplayName.length > 100) {
      issues.push({ field: 'adminDisplayName', message: '管理员姓名必填且不超过 100 个字符' });
    }
    if (issues.length > 0) return validationError(issues);
    const plan = mockSubscriptionPlans.find(
      (item) => item.code === planCode && item.status === 'ACTIVE',
    );
    if (!plan) return error(404, 'NOT_FOUND', '套餐不存在或已停用');
    if (mockAdminTenants.some((item) => item.code === code)) {
      return error(409, 'CONFLICT', '租户代码已存在', [
        { field: 'code', message: '租户代码已存在' },
      ]);
    }
    if (
      mockTeamMembers.some((member) => member.email.toLowerCase() === adminEmail) ||
      mockPlatformUsers.some((user) => user.email.toLowerCase() === adminEmail)
    ) {
      return error(409, 'CONFLICT', '管理员邮箱已被使用', [
        { field: 'adminEmail', message: '管理员邮箱已被使用' },
      ]);
    }
    mockTenantCounter += 1;
    const tenant: MockAdminTenantState = {
      id: `tn_${mockTenantCounter}`,
      code,
      name,
      status: 'ACTIVE',
      createdAt: new Date().toISOString(),
    };
    mockAdminTenants.push(tenant);
    mockSubscriptions[code] = {
      tenantCode: code,
      planCode: plan.code,
      planName: plan.name,
      status: 'ACTIVE',
      startsAt: tenant.createdAt,
      endsAt: null,
      calcQuotaMonthly: plan.calcQuotaMonthly,
      calcUsed: 0,
      quotaOverride: null,
      features: { ...plan.features },
    };
    mockTeamMemberCounter += 1;
    mockTeamMembers.push({
      id: `tm_${mockTeamMemberCounter}`,
      tenantCode: code,
      userId: `usr_${100 + mockTeamMemberCounter}`,
      email: adminEmail,
      displayName: adminDisplayName,
      roleCode: 'TENANT_ADMIN',
      roleName: '租户管理员',
      status: 'ACTIVE',
      joinedAt: tenant.createdAt,
    });
    return HttpResponse.json(
      ok({ tenant: toAdminTenant(tenant), initialPassword: generateInitialPassword() }),
    );
  }),

  http.get('*/api/v1/tenants/:id', ({ request, params }) => {
    const auth = authenticatePlatformAdmin(request);
    if (!isActor(auth)) return auth;
    const tenant = mockAdminTenants.find((item) => item.id === String(params.id ?? ''));
    if (!tenant) return error(404, 'NOT_FOUND', '租户不存在');
    return HttpResponse.json(ok(toAdminTenant(tenant)));
  }),

  http.patch('*/api/v1/tenants/:id', async ({ request, params }) => {
    const auth = authenticatePlatformAdmin(request);
    if (!isActor(auth)) return auth;
    const tenant = mockAdminTenants.find((item) => item.id === String(params.id ?? ''));
    if (!tenant) return error(404, 'NOT_FOUND', '租户不存在');
    const body = (await request.json().catch(() => null)) as {
      name?: string;
      status?: string;
    } | null;
    if (!body || (body.name === undefined && body.status === undefined)) {
      return error(400, 'VALIDATION_ERROR', '请求参数校验失败', [
        { field: 'request', message: '至少提供 name 或 status 之一' },
      ]);
    }
    if (body.name !== undefined) {
      const name = body.name.trim();
      if (!name || name.length > 128) {
        return error(400, 'VALIDATION_ERROR', '请求参数校验失败', [
          { field: 'name', message: '租户名称必填且不超过 128 个字符' },
        ]);
      }
      tenant.name = name;
    }
    if (body.status !== undefined) {
      const status = body.status.trim().toUpperCase();
      if (status !== 'ACTIVE' && status !== 'SUSPENDED') {
        return error(400, 'VALIDATION_ERROR', '请求参数校验失败', [
          { field: 'status', message: 'status 仅支持 ACTIVE 或 SUSPENDED' },
        ]);
      }
      tenant.status = status;
    }
    return HttpResponse.json(ok(toAdminTenant(tenant)));
  }),

  http.put('*/api/v1/tenants/:id/subscription', async ({ request, params }) => {
    const auth = authenticatePlatformAdmin(request);
    if (!isActor(auth)) return auth;
    const tenant = mockAdminTenants.find((item) => item.id === String(params.id ?? ''));
    if (!tenant) return error(404, 'NOT_FOUND', '租户不存在');
    const body = (await request.json().catch(() => null)) as {
      planCode?: string;
      quotaOverride?: number | null;
      endsAt?: string | null;
    } | null;
    if (!body || !body.planCode?.trim()) {
      return error(400, 'VALIDATION_ERROR', '请求参数校验失败', [
        { field: 'planCode', message: 'planCode 为必填' },
      ]);
    }
    const plan = mockSubscriptionPlans.find(
      (item) => item.code === body.planCode?.trim().toLowerCase() && item.status === 'ACTIVE',
    );
    if (!plan) return error(404, 'NOT_FOUND', '套餐不存在或已停用');
    if (body.quotaOverride !== undefined && body.quotaOverride !== null) {
      if (!Number.isInteger(body.quotaOverride) || body.quotaOverride < 0) {
        return error(400, 'VALIDATION_ERROR', '请求参数校验失败', [
          { field: 'quotaOverride', message: 'quotaOverride 不能为负数' },
        ]);
      }
    }
    const existing = mockSubscriptions[tenant.code];
    const quotaOverride =
      body.quotaOverride === undefined || body.quotaOverride === null ? null : body.quotaOverride;
    const endsAt = body.endsAt === undefined ? (existing?.endsAt ?? null) : body.endsAt;
    const subscription: MockSubscriptionState = {
      tenantCode: tenant.code,
      planCode: plan.code,
      planName: plan.name,
      status: 'ACTIVE',
      startsAt: existing?.startsAt ?? new Date().toISOString(),
      endsAt,
      calcQuotaMonthly: quotaOverride ?? plan.calcQuotaMonthly,
      calcUsed: existing?.calcUsed ?? 0,
      quotaOverride,
      features: { ...plan.features },
    };
    mockSubscriptions[tenant.code] = subscription;
    return HttpResponse.json(
      ok({
        planCode: subscription.planCode,
        planName: subscription.planName,
        status: subscription.status,
        startsAt: subscription.startsAt,
        ...(subscription.endsAt ? { endsAt: subscription.endsAt } : {}),
        calcQuotaMonthly: subscription.calcQuotaMonthly,
        calcUsed: subscription.calcUsed,
        remaining: Math.max(0, subscription.calcQuotaMonthly - subscription.calcUsed),
        features: subscription.features,
      }),
    );
  }),

  http.get('*/api/v1/tenants/:id/members', ({ request, params }) => {
    const auth = authenticatePlatformAdmin(request);
    if (!isActor(auth)) return auth;
    const tenant = mockAdminTenants.find((item) => item.id === String(params.id ?? ''));
    if (!tenant) return error(404, 'NOT_FOUND', '租户不存在');
    const items = mockTeamMembers
      .filter((member) => member.tenantCode === tenant.code)
      .map(toMockTeamMember);
    return HttpResponse.json(ok({ items }));
  }),

  http.get('*/api/v1/users', ({ request }) => {
    const auth = authenticatePlatformAdmin(request);
    if (!isActor(auth)) return auth;
    const url = new URL(request.url);
    const paging = parseAdminPage(url);
    if (paging instanceof Response) return paging;
    const q = (url.searchParams.get('q') ?? '').trim().toLowerCase();
    const status = (url.searchParams.get('status') ?? 'ALL').trim().toUpperCase();
    if (status !== 'ALL' && status !== 'ACTIVE' && status !== 'DISABLED') {
      return error(400, 'VALIDATION_ERROR', '请求参数校验失败', [
        { field: 'status', message: 'status 仅支持 ALL、ACTIVE 或 DISABLED' },
      ]);
    }
    const filtered = mockPlatformUsers.filter((user) => {
      if (q && !`${user.email} ${user.displayName}`.toLowerCase().includes(q)) return false;
      if (status !== 'ALL' && user.status !== status) return false;
      return true;
    });
    const start = (paging.page - 1) * paging.size;
    return HttpResponse.json(
      ok({
        items: filtered.slice(start, start + paging.size),
        page: paging.page,
        size: paging.size,
        total: filtered.length,
      }),
    );
  }),

  http.post('*/api/v1/users', async ({ request }) => {
    const auth = authenticatePlatformAdmin(request);
    if (!isActor(auth)) return auth;
    const body = (await request.json().catch(() => null)) as {
      email?: string;
      displayName?: string;
    } | null;
    if (!body) {
      return error(400, 'VALIDATION_ERROR', '请求参数校验失败', [
        { field: 'request', message: '请求体不能为空' },
      ]);
    }
    const email = (body.email ?? '').trim().toLowerCase();
    const displayName = (body.displayName ?? '').trim();
    const issues: MockValidationIssue[] = [];
    if (!email || !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)) {
      issues.push({ field: 'email', message: '邮箱格式无效' });
    }
    if (!displayName || displayName.length > 100) {
      issues.push({ field: 'displayName', message: '姓名必填且不超过 100 个字符' });
    }
    if (issues.length > 0) return validationError(issues);
    if (
      mockPlatformUsers.some((user) => user.email.toLowerCase() === email) ||
      mockTeamMembers.some((member) => member.email.toLowerCase() === email)
    ) {
      return error(409, 'CONFLICT', '该邮箱已被使用', [
        { field: 'email', message: '该邮箱已被使用' },
      ]);
    }
    mockPlatformUserCounter += 1;
    const user: PlatformUser = {
      id: `usr_${mockPlatformUserCounter}`,
      email,
      displayName,
      roles: ['PLATFORM_ADMIN'],
      status: 'ACTIVE',
      createdAt: new Date().toISOString(),
    };
    mockPlatformUsers.push(user);
    return HttpResponse.json(ok({ user, initialPassword: generateInitialPassword() }));
  }),

  http.patch('*/api/v1/users/:id', async ({ request, params }) => {
    const auth = authenticatePlatformAdmin(request);
    if (!isActor(auth)) return auth;
    const user = mockPlatformUsers.find((item) => item.id === String(params.id ?? ''));
    if (!user) return error(404, 'NOT_FOUND', '平台用户不存在');
    const body = (await request.json().catch(() => null)) as {
      displayName?: string;
      status?: string;
    } | null;
    if (!body || (body.displayName === undefined && body.status === undefined)) {
      return error(400, 'VALIDATION_ERROR', '请求参数校验失败', [
        { field: 'request', message: '至少提供 displayName 或 status 之一' },
      ]);
    }
    if (body.displayName !== undefined) {
      const displayName = body.displayName.trim();
      if (!displayName || displayName.length > 100) {
        return error(400, 'VALIDATION_ERROR', '请求参数校验失败', [
          { field: 'displayName', message: '姓名必填且不超过 100 个字符' },
        ]);
      }
      user.displayName = displayName;
    }
    if (body.status !== undefined) {
      const status = body.status.trim().toUpperCase();
      if (status !== 'ACTIVE' && status !== 'DISABLED') {
        return error(400, 'VALIDATION_ERROR', '请求参数校验失败', [
          { field: 'status', message: 'status 仅支持 ACTIVE 或 DISABLED' },
        ]);
      }
      if (user.id === auth.userId && status === 'DISABLED') {
        return error(409, 'CONFLICT', '不能禁用当前登录账号');
      }
      user.status = status;
    }
    return HttpResponse.json(ok(user));
  }),

  http.post('*/api/v1/users/:id/reset-password', ({ request, params }) => {
    const auth = authenticatePlatformAdmin(request);
    if (!isActor(auth)) return auth;
    const user = mockPlatformUsers.find((item) => item.id === String(params.id ?? ''));
    if (!user) return error(404, 'NOT_FOUND', '平台用户不存在');
    return HttpResponse.json(ok({ user, initialPassword: generateInitialPassword() }));
  }),

  http.post('*/api/v1/subscription-plans', async ({ request }) => {
    const auth = authenticatePlatformAdmin(request);
    if (!isActor(auth)) return auth;
    const body = (await request.json().catch(() => null)) as {
      code?: string;
      name?: string;
      description?: string;
      priceCents?: number;
      calcQuotaMonthly?: number;
      features?: Record<string, boolean>;
      status?: string;
    } | null;
    if (!body) {
      return error(400, 'VALIDATION_ERROR', '请求参数校验失败', [
        { field: 'request', message: '请求体不能为空' },
      ]);
    }
    const code = (body.code ?? '').trim().toLowerCase();
    const name = (body.name ?? '').trim();
    const description = (body.description ?? '').trim();
    const issues: MockValidationIssue[] = [];
    if (!/^[a-z0-9-]{1,32}$/.test(code)) {
      issues.push({ field: 'code', message: '套餐代码须为 1–32 位小写字母、数字或连字符' });
    }
    if (!name || name.length > 128) {
      issues.push({ field: 'name', message: '套餐名称必填且不超过 128 个字符' });
    }
    if (description.length > 500) {
      issues.push({ field: 'description', message: 'description 不得超过 500 个字符' });
    }
    if (!Number.isInteger(body.priceCents) || (body.priceCents ?? -1) < 0) {
      issues.push({ field: 'priceCents', message: 'priceCents 不能为负数' });
    }
    if (!Number.isInteger(body.calcQuotaMonthly) || (body.calcQuotaMonthly ?? 0) < 1) {
      issues.push({ field: 'calcQuotaMonthly', message: 'calcQuotaMonthly 必须大于等于 1' });
    }
    const status = (body.status ?? '').trim().toUpperCase();
    if (status !== 'ACTIVE' && status !== 'INACTIVE') {
      issues.push({ field: 'status', message: 'status 仅支持 ACTIVE 或 INACTIVE' });
    }
    if (issues.length > 0) return validationError(issues);
    if (mockSubscriptionPlans.some((plan) => plan.code === code)) {
      return error(409, 'CONFLICT', '套餐代码已存在', [
        { field: 'code', message: '套餐代码已存在' },
      ]);
    }
    mockSubscriptionPlanCounter += 1;
    const plan: SubscriptionPlan = {
      id: `pl_${mockSubscriptionPlanCounter}`,
      code,
      name,
      ...(description ? { description } : {}),
      priceCents: body.priceCents ?? 0,
      calcQuotaMonthly: body.calcQuotaMonthly ?? 1,
      features: { ...(body.features ?? {}) },
      status: status as SubscriptionPlan['status'],
    };
    mockSubscriptionPlans.push(plan);
    return HttpResponse.json<SubscriptionPlanResult>(ok(toMockSubscriptionPlan(plan)));
  }),

  http.patch('*/api/v1/subscription-plans/:id', async ({ request, params }) => {
    const auth = authenticatePlatformAdmin(request);
    if (!isActor(auth)) return auth;
    const plan = mockSubscriptionPlans.find((item) => item.id === String(params.id ?? ''));
    if (!plan) return error(404, 'NOT_FOUND', '套餐不存在');
    const body = (await request.json().catch(() => null)) as {
      name?: string;
      description?: string;
      priceCents?: number;
      calcQuotaMonthly?: number;
      features?: Record<string, boolean>;
      status?: string;
    } | null;
    if (!body) {
      return error(400, 'VALIDATION_ERROR', '请求参数校验失败', [
        { field: 'request', message: '请求体不能为空' },
      ]);
    }
    const issues: MockValidationIssue[] = [];
    if (body.name !== undefined && (!body.name.trim() || body.name.trim().length > 128)) {
      issues.push({ field: 'name', message: '套餐名称必填且不超过 128 个字符' });
    }
    if (body.description !== undefined && body.description.trim().length > 500) {
      issues.push({ field: 'description', message: 'description 不得超过 500 个字符' });
    }
    if (
      body.priceCents !== undefined &&
      (!Number.isInteger(body.priceCents) || body.priceCents < 0)
    ) {
      issues.push({ field: 'priceCents', message: 'priceCents 不能为负数' });
    }
    if (
      body.calcQuotaMonthly !== undefined &&
      (!Number.isInteger(body.calcQuotaMonthly) || body.calcQuotaMonthly < 1)
    ) {
      issues.push({ field: 'calcQuotaMonthly', message: 'calcQuotaMonthly 必须大于等于 1' });
    }
    if (
      body.status !== undefined &&
      body.status.trim().toUpperCase() !== 'ACTIVE' &&
      body.status.trim().toUpperCase() !== 'INACTIVE'
    ) {
      issues.push({ field: 'status', message: 'status 仅支持 ACTIVE 或 INACTIVE' });
    }
    if (issues.length > 0) return validationError(issues);
    if (body.name !== undefined) plan.name = body.name.trim();
    if (body.description !== undefined) {
      const description = body.description.trim();
      if (description) {
        plan.description = description;
      } else {
        delete plan.description;
      }
    }
    if (body.priceCents !== undefined) plan.priceCents = body.priceCents;
    if (body.calcQuotaMonthly !== undefined) plan.calcQuotaMonthly = body.calcQuotaMonthly;
    if (body.features !== undefined) plan.features = { ...body.features };
    if (body.status !== undefined) {
      plan.status = body.status.trim().toUpperCase() as SubscriptionPlan['status'];
    }
    for (const subscription of Object.values(mockSubscriptions)) {
      if (subscription.planCode !== plan.code) continue;
      subscription.planName = plan.name;
      subscription.calcQuotaMonthly = subscription.quotaOverride ?? plan.calcQuotaMonthly;
      subscription.features = { ...plan.features };
    }
    return HttpResponse.json<SubscriptionPlanResult>(ok(toMockSubscriptionPlan(plan)));
  }),

  http.get('*/api/v1/subscriptions', ({ request }) => {
    const auth = authenticatePlatformAdmin(request);
    if (!isActor(auth)) return auth;
    const url = new URL(request.url);
    const paging = parseAdminPage(url);
    if (paging instanceof Response) return paging;
    const tenantId = (url.searchParams.get('tenantId') ?? '').trim();
    if (tenantId && !/^tn_[0-9]+$/.test(tenantId)) {
      return error(400, 'VALIDATION_ERROR', '请求参数校验失败', [
        { field: 'tenantId', message: '租户标识格式无效' },
      ]);
    }
    const status = (url.searchParams.get('status') ?? '').trim().toUpperCase();
    if (status && status !== 'ACTIVE' && status !== 'EXPIRED') {
      return error(400, 'VALIDATION_ERROR', '请求参数校验失败', [
        { field: 'status', message: 'status 仅支持 ACTIVE 或 EXPIRED' },
      ]);
    }
    const filtered = mockAdminTenants
      .filter((tenant) => !tenantId || tenant.id === tenantId)
      .map(toSubscriptionRecord)
      .filter((record): record is SubscriptionRecord => record !== null)
      .filter((record) => !status || record.status === status);
    const start = (paging.page - 1) * paging.size;
    return HttpResponse.json<SubscriptionRecordPageResult>(
      ok({
        items: filtered.slice(start, start + paging.size),
        page: paging.page,
        size: paging.size,
        total: filtered.length,
      }),
    );
  }),

  http.get('*/api/v1/workspace/summary', ({ request }) => {
    const auth = authenticate(request);
    if (!isActor(auth)) return auth;
    const { quota, used, notices } = mockTenantUsageSummary(auth.tenantCode);
    const tenantPlans = mockPlans.filter(
      (plan) => plan.tenantCode === auth.tenantCode && !plan.deleted,
    );
    const draft = tenantPlans.filter((plan) => plan.status === 'DRAFT').length;
    const calculated = tenantPlans.filter((plan) => plan.status === 'CALCULATED').length;
    const recentPlans = [...tenantPlans]
      .sort((a, b) => b.createdAt.localeCompare(a.createdAt))
      .slice(0, 5)
      .map((plan) => ({
        id: plan.id,
        planNo: plan.planNo,
        origin: plan.input.origin,
        destination: plan.input.destination,
        etdUtc: plan.input.etdUtc,
        status: plan.status,
        createdAt: plan.createdAt,
      }));
    const now = new Date();
    const period = `${now.getUTCFullYear()}-${String(now.getUTCMonth() + 1).padStart(2, '0')}`;
    return HttpResponse.json(
      ok({
        usage: { period, calcUsed: used, calcQuota: quota, remaining: Math.max(0, quota - used) },
        counts: { draft, calculated },
        recentPlans,
        notices,
      }),
    );
  }),

  http.get('*/api/v1/weather/sigmets', ({ request }) => {
    const auth = authenticate(request, 'navdata:read');
    if (!isActor(auth)) return auth;
    const url = new URL(request.url);
    const fir = url.searchParams.get('fir');
    if (fir !== null && !/^[A-Z]{4}$/.test(fir)) {
      return error(400, 'VALIDATION_ERROR', '请求参数校验失败', [
        { field: 'fir', message: 'FIR 必须为 4 位大写字母代码' },
      ]);
    }
    const validAtRaw = url.searchParams.get('validAt');
    let validAt = new Date();
    if (validAtRaw) {
      validAt = new Date(validAtRaw);
      if (Number.isNaN(validAt.getTime())) {
        return error(400, 'VALIDATION_ERROR', '请求参数校验失败', [
          { field: 'validAt', message: 'validAt 必须为 ISO 8601 时间' },
        ]);
      }
    }
    return HttpResponse.json(ok({ items: mockSigmets(fir, validAt) }));
  }),

  http.get('*/api/v1/navdata/cycle', ({ request }) => {
    const auth = authenticateNavdata(request, 'navdata:read');
    if (!isActor(auth)) return auth;
    return HttpResponse.json(ok(MOCK_NAVDATA_CYCLE));
  }),

  http.get('*/api/v1/airports', ({ request }) => {
    const auth = authenticateNavdata(request, 'navdata:read');
    if (!isActor(auth)) return auth;
    const url = new URL(request.url);
    const page = Number.parseInt(url.searchParams.get('page') ?? '1', 10);
    const size = Number.parseInt(url.searchParams.get('size') ?? '20', 10);
    if (!Number.isInteger(page) || page < 1) {
      return error(400, 'VALIDATION_ERROR', '参数校验失败', [
        { field: 'page', message: 'page 必须为大于等于 1 的整数' },
      ]);
    }
    if (!Number.isInteger(size) || size < 1 || size > 100) {
      return error(400, 'VALIDATION_ERROR', '参数校验失败', [
        { field: 'size', message: 'size 必须为 1–100 的整数' },
      ]);
    }
    const q = (url.searchParams.get('q') ?? '').trim().toUpperCase();
    const filtered = mockNavdataAirports.filter((airport) => {
      if (!q) return true;
      return [airport.icao, airport.iata ?? '', airport.name, airport.city]
        .map((value) => value.toUpperCase())
        .some((value) => value.includes(q));
    });
    const total = filtered.length;
    const start = (page - 1) * size;
    const items = filtered.slice(start, start + size).map(toAirportSummary);
    return HttpResponse.json(ok({ items, page, size, total }));
  }),

  http.get('*/api/v1/airports/:icao', ({ request, params }) => {
    const auth = authenticateNavdata(request, 'navdata:read');
    if (!isActor(auth)) return auth;
    const icao = String(params.icao ?? '').toUpperCase();
    const airport = mockNavdataAirports.find((item) => item.icao === icao);
    if (!airport) {
      return error(404, 'NOT_FOUND', '机场不存在');
    }
    return HttpResponse.json(ok(airport));
  }),

  http.get('*/api/v1/airways', ({ request }) => {
    const auth = authenticateNavdata(request, 'navdata:read');
    if (!isActor(auth)) return auth;
    const url = new URL(request.url);
    const page = Number.parseInt(url.searchParams.get('page') ?? '1', 10);
    const size = Number.parseInt(url.searchParams.get('size') ?? '20', 10);
    if (!Number.isInteger(page) || page < 1) {
      return error(400, 'VALIDATION_ERROR', '参数校验失败', [
        { field: 'page', message: 'page 必须为大于等于 1 的整数' },
      ]);
    }
    if (!Number.isInteger(size) || size < 1 || size > 100) {
      return error(400, 'VALIDATION_ERROR', '参数校验失败', [
        { field: 'size', message: 'size 必须为 1–100 的整数' },
      ]);
    }
    const q = (url.searchParams.get('q') ?? '').trim().toUpperCase();
    const filtered = mockNavdataAirways.filter(
      (airway) => !q || airway.designator.toUpperCase().includes(q),
    );
    const start = (page - 1) * size;
    const items = filtered.slice(start, start + size).map((airway) => ({
      id: airway.id,
      designator: airway.designator,
      type: airway.type,
      ...(airway.lowerFt != null ? { lowerFt: airway.lowerFt } : {}),
      ...(airway.upperFt != null ? { upperFt: airway.upperFt } : {}),
      segmentCount: airway.segments.length,
    }));
    return HttpResponse.json(ok({ items, page, size, total: filtered.length }));
  }),

  http.get('*/api/v1/airways/:id', ({ request, params }) => {
    const auth = authenticateNavdata(request, 'navdata:read');
    if (!isActor(auth)) return auth;
    const id = String(params.id ?? '');
    if (!/^aw_[1-9][0-9]*$/.test(id)) {
      return error(400, 'VALIDATION_ERROR', '参数校验失败', [
        { field: 'id', message: '航路标识格式无效' },
      ]);
    }
    const airway = mockNavdataAirways.find((item) => item.id === id);
    if (!airway) return error(404, 'NOT_FOUND', '航路不存在');
    return HttpResponse.json(ok(airway));
  }),

  http.get('*/api/v1/waypoints', ({ request }) => {
    const auth = authenticateNavdata(request, 'navdata:read');
    if (!isActor(auth)) return auth;
    const url = new URL(request.url);
    const page = Number.parseInt(url.searchParams.get('page') ?? '1', 10);
    const size = Number.parseInt(url.searchParams.get('size') ?? '20', 10);
    if (!Number.isInteger(page) || page < 1) {
      return error(400, 'VALIDATION_ERROR', '参数校验失败', [
        { field: 'page', message: 'page 必须为大于等于 1 的整数' },
      ]);
    }
    if (!Number.isInteger(size) || size < 1 || size > 100) {
      return error(400, 'VALIDATION_ERROR', '参数校验失败', [
        { field: 'size', message: 'size 必须为 1–100 的整数' },
      ]);
    }
    const q = (url.searchParams.get('q') ?? '').trim().toUpperCase();
    const filtered = mockNavdataWaypoints.filter(
      (waypoint) =>
        !q ||
        [waypoint.ident, waypoint.type, waypoint.region ?? '']
          .map((value) => value.toUpperCase())
          .some((value) => value.includes(q)),
    );
    const start = (page - 1) * size;
    const items = filtered.slice(start, start + size);
    return HttpResponse.json(ok({ items, page, size, total: filtered.length }));
  }),

  http.post('*/api/v1/airports', async ({ request }) => {
    const auth = authenticateNavdata(request, 'navdata:write');
    if (!isActor(auth)) return auth;
    const body = await readJsonBody<AirportUpsertRequest>(request);
    if (body instanceof Response) return body;
    const issues = validateAirportRequest(body, true);
    if (issues.length > 0) return validationError(issues);
    const icao = body.icao!.trim().toUpperCase();
    if (mockNavdataAirports.some((item) => item.icao === icao)) {
      return error(409, 'CONFLICT', `机场 ${icao} 已存在`);
    }
    return HttpResponse.json(ok(applyAirportPayload(body, icao)), { status: 201 });
  }),

  http.put('*/api/v1/airports/:icao', async ({ request, params }) => {
    const auth = authenticateNavdata(request, 'navdata:write');
    if (!isActor(auth)) return auth;
    const icao = String(params.icao ?? '').toUpperCase();
    if (!/^[A-Z]{4}$/.test(icao)) {
      return error(400, 'VALIDATION_ERROR', 'ICAO 代码必须为 4 位大写字母');
    }
    const body = await readJsonBody<AirportUpsertRequest>(request);
    if (body instanceof Response) return body;
    if (!mockNavdataAirports.some((item) => item.icao === icao)) {
      return error(404, 'NOT_FOUND', '机场不存在');
    }
    if (body.icao !== undefined && body.icao !== icao) {
      return error(400, 'VALIDATION_ERROR', '请求体 ICAO 代码与路径不一致');
    }
    const issues = validateAirportRequest(body, false);
    if (issues.length > 0) return validationError(issues);
    return HttpResponse.json(ok(applyAirportPayload(body, icao)));
  }),

  http.get('*/api/v1/airac/cycles', ({ request }) => {
    const auth = authenticateNavdata(request, 'navdata:read');
    if (!isActor(auth)) return auth;
    const items = [...mockNavdataCycles].sort((a, b) =>
      b.effectiveFrom.localeCompare(a.effectiveFrom),
    );
    return HttpResponse.json(ok({ items }));
  }),

  http.post('*/api/v1/airac/imports', async ({ request }) => {
    const auth = authenticateNavdata(request, 'navdata:write');
    if (!isActor(auth)) return auth;
    let form: FormData;
    try {
      form = await request.formData();
    } catch {
      return error(400, 'VALIDATION_ERROR', '请求必须为 multipart/form-data');
    }
    const airacCode = String(form.get('airacCode') ?? '').trim();
    const effectiveFrom = String(form.get('effectiveFrom') ?? '').trim();
    const effectiveTo = String(form.get('effectiveTo') ?? '').trim();
    if (!/^[0-9]{4}$/.test(airacCode)) {
      return error(400, 'VALIDATION_ERROR', 'AIRAC 代码必须为 4 位数字');
    }
    const fromTime = Date.parse(effectiveFrom);
    const toTime = Date.parse(effectiveTo);
    if (Number.isNaN(fromTime) || Number.isNaN(toTime) || fromTime >= toTime) {
      return error(400, 'VALIDATION_ERROR', '生效时间无效或开始时间不早于结束时间');
    }
    const existing = mockNavdataCycles.find((cycle) => cycle.airacCode === airacCode);
    if (existing && existing.status !== 'DRAFT') {
      return error(409, 'CONFLICT', `AIRAC 周期 ${airacCode} 已发布，不能重复导入`);
    }
    const file = form.get('file');
    if (!file || typeof file === 'string') {
      return error(400, 'VALIDATION_ERROR', '缺少上传文件');
    }
    const lowerFileName = file.name.toLowerCase();
    if (!lowerFileName.endsWith('.json') && !lowerFileName.endsWith('.zip')) {
      return error(400, 'VALIDATION_ERROR', '仅支持 .json 或 .zip 文件');
    }
    if (file.size > 20 * 1024 * 1024) {
      return error(400, 'VALIDATION_ERROR', '上传文件过大');
    }
    const parsedContent = lowerFileName.endsWith('.json')
      ? parseAiracJson(await file.text())
      : await parseAiracZip(new Uint8Array(await file.arrayBuffer()));
    const createdAt = new Date().toISOString();
    const jobId = `imp_${mockAiracJobCounter++}`;
    if (!parsedContent.payload) {
      const job: AiracImportJob = {
        id: jobId,
        airacCode,
        effectiveFrom: new Date(fromTime).toISOString(),
        effectiveTo: new Date(toTime).toISOString(),
        status: 'FAILED',
        processed: parsedContent.processed,
        failed: parsedContent.failed,
        errors: parsedContent.errors,
        createdAt,
      };
      mockAiracJobs.set(job.id, job);
      return HttpResponse.json(ok(job));
    }
    const payload = parsedContent.payload;
    const counts = {
      airports: payload.airports.length,
      airways: payload.airways.length,
      waypoints: payload.waypoints.length,
    };
    if (existing) {
      existing.effectiveFrom = new Date(fromTime).toISOString();
      existing.effectiveTo = new Date(toTime).toISOString();
      existing.airports = counts.airports;
      existing.airways = counts.airways;
      existing.waypoints = counts.waypoints;
    } else {
      mockNavdataCycles.push({
        id: `cy_${mockNavdataCycleCounter++}`,
        airacCode,
        effectiveFrom: new Date(fromTime).toISOString(),
        effectiveTo: new Date(toTime).toISOString(),
        status: 'DRAFT',
        ...counts,
      });
    }
    mockAiracStaged.set(airacCode, payload);
    const job: AiracImportJob = {
      id: jobId,
      airacCode,
      effectiveFrom: new Date(fromTime).toISOString(),
      effectiveTo: new Date(toTime).toISOString(),
      status: 'COMPLETED',
      processed: parsedContent.processed,
      failed: 0,
      errors: [],
      createdAt,
    };
    mockAiracJobs.set(job.id, job);
    return HttpResponse.json(ok(job));
  }),

  http.get('*/api/v1/airac/imports/:id', ({ request, params }) => {
    const auth = authenticateNavdata(request, 'navdata:write');
    if (!isActor(auth)) return auth;
    const id = String(params.id ?? '');
    if (!/^imp_[1-9][0-9]*$/.test(id)) {
      return error(400, 'VALIDATION_ERROR', '导入任务标识格式无效');
    }
    const job = mockAiracJobs.get(id);
    if (!job) return error(404, 'NOT_FOUND', '导入任务不存在');
    return HttpResponse.json(ok(job));
  }),

  http.post('*/api/v1/airac/cycles/:id/publish', ({ request, params }) => {
    const auth = authenticateNavdata(request, 'navdata:write');
    if (!isActor(auth)) return auth;
    const id = String(params.id ?? '');
    if (!/^cy_[1-9][0-9]*$/.test(id)) {
      return error(400, 'VALIDATION_ERROR', 'AIRAC 周期标识格式无效');
    }
    const cycle = mockNavdataCycles.find((item) => item.id === id);
    if (!cycle) return error(404, 'NOT_FOUND', 'AIRAC 周期不存在');
    if (cycle.status !== 'DRAFT') {
      return error(409, 'CONFLICT', '仅 DRAFT 状态的周期可以发布');
    }
    const staged = mockAiracStaged.get(cycle.airacCode);
    if (!staged) {
      return error(409, 'CONFLICT', '该周期没有待发布的暂存数据');
    }
    staged.airports.forEach((airport) =>
      applyAirportPayload(airport, airport.icao!.trim().toUpperCase()),
    );
    staged.waypoints.forEach((waypoint) =>
      applyWaypointPayload(waypoint, waypoint.ident!.trim().toUpperCase()),
    );
    staged.airways.forEach((airway) => {
      const designator = airway.designator.trim().toUpperCase();
      const existingAirway = mockNavdataAirways.find(
        (item) => item.designator.toUpperCase() === designator,
      );
      applyAirwayPayload(airway, existingAirway?.id ?? `aw_${mockNavdataAirwayCounter++}`);
    });
    mockNavdataCycles.forEach((item) => {
      if (item !== cycle && item.status === 'ACTIVE') item.status = 'EXPIRED';
    });
    cycle.status = 'ACTIVE';
    cycle.publishedAt = new Date().toISOString();
    cycle.airports = mockNavdataAirports.length;
    cycle.airways = mockNavdataAirways.length;
    cycle.waypoints = mockNavdataWaypoints.length;
    mockAiracStaged.delete(cycle.airacCode);
    return HttpResponse.json(ok(cycle));
  }),

  http.post('*/api/v1/waypoints', async ({ request }) => {
    const auth = authenticateNavdata(request, 'navdata:write');
    if (!isActor(auth)) return auth;
    const body = await readJsonBody<WaypointUpsertRequest>(request);
    if (body instanceof Response) return body;
    const issues = validateWaypointRequest(body, true);
    if (issues.length > 0) return validationError(issues);
    const ident = body.ident!.trim().toUpperCase();
    if (mockNavdataWaypoints.some((item) => item.ident === ident)) {
      return error(409, 'CONFLICT', `航路点 ${ident} 已存在`);
    }
    return HttpResponse.json(ok(applyWaypointPayload(body, ident)), { status: 201 });
  }),

  http.put('*/api/v1/waypoints/:ident', async ({ request, params }) => {
    const auth = authenticateNavdata(request, 'navdata:write');
    if (!isActor(auth)) return auth;
    const ident = String(params.ident ?? '').toUpperCase();
    if (!/^[A-Z0-9]{1,5}$/.test(ident)) {
      return error(400, 'VALIDATION_ERROR', '航路点标识必须为 1–5 位大写字母或数字');
    }
    const body = await readJsonBody<WaypointUpsertRequest>(request);
    if (body instanceof Response) return body;
    if (!mockNavdataWaypoints.some((item) => item.ident === ident)) {
      return error(404, 'NOT_FOUND', '航路点不存在');
    }
    if (body.ident !== undefined && body.ident !== ident) {
      return error(400, 'VALIDATION_ERROR', '请求体标识与路径不一致');
    }
    const issues = validateWaypointRequest(body, false);
    if (issues.length > 0) return validationError(issues);
    return HttpResponse.json(ok(applyWaypointPayload(body, ident)));
  }),

  http.post('*/api/v1/airways', async ({ request }) => {
    const auth = authenticateNavdata(request, 'navdata:write');
    if (!isActor(auth)) return auth;
    const body = await readJsonBody<AirwayUpsertRequest>(request);
    if (body instanceof Response) return body;
    const issues = validateAirwayRequest(body);
    if (issues.length > 0) return validationError(issues);
    const designator = body.designator.trim().toUpperCase();
    if (mockNavdataAirways.some((item) => item.designator.toUpperCase() === designator)) {
      return error(409, 'CONFLICT', `航路 ${designator} 已存在`);
    }
    const id = `aw_${mockNavdataAirwayCounter++}`;
    return HttpResponse.json(ok(applyAirwayPayload(body, id)), { status: 201 });
  }),

  http.put('*/api/v1/airways/:id', async ({ request, params }) => {
    const auth = authenticateNavdata(request, 'navdata:write');
    if (!isActor(auth)) return auth;
    const id = String(params.id ?? '');
    if (!/^aw_[1-9][0-9]*$/.test(id)) {
      return error(400, 'VALIDATION_ERROR', '航路标识格式无效');
    }
    const body = await readJsonBody<AirwayUpsertRequest>(request);
    if (body instanceof Response) return body;
    if (!mockNavdataAirways.some((item) => item.id === id)) {
      return error(404, 'NOT_FOUND', '航路不存在');
    }
    const issues = validateAirwayRequest(body);
    if (issues.length > 0) return validationError(issues);
    const designator = body.designator.trim().toUpperCase();
    if (
      mockNavdataAirways.some(
        (item) => item.id !== id && item.designator.toUpperCase() === designator,
      )
    ) {
      return error(409, 'CONFLICT', `航路 ${designator} 已存在`);
    }
    return HttpResponse.json(ok(applyAirwayPayload(body, id)));
  }),

  http.get('*/api/v1/aircraft-types', ({ request }) => {
    const auth = authenticateNavdata(request, 'navdata:read');
    if (!isActor(auth)) return auth;
    return HttpResponse.json(ok({ items: MOCK_AIRCRAFT_TYPES }));
  }),

  http.get('*/api/v1/fuel-policies', ({ request }) => {
    const auth = authenticateNavdata(request, 'navdata:read');
    if (!isActor(auth)) return auth;
    return HttpResponse.json(ok({ items: MOCK_FUEL_POLICIES }));
  }),

  http.post('*/api/v1/aircraft-types', async ({ request }) => {
    const auth = authenticateNavdata(request, 'navdata:write');
    if (!isActor(auth)) return auth;
    const body = await readJsonBody<AircraftTypeUpsertRequest>(request);
    if (body instanceof Response) return body;
    const issues = validateAircraftTypeRequest(body);
    if (issues.length > 0) return validationError(issues);
    const icaoCode = body.icaoCode.trim().toUpperCase();
    if (
      MOCK_AIRCRAFT_TYPES.some(
        (item) => item.id.toUpperCase() === icaoCode || item.icaoCode.toUpperCase() === icaoCode,
      )
    ) {
      return error(409, 'CONFLICT', `机型代码 ${icaoCode} 已存在`);
    }
    return HttpResponse.json(ok(applyAircraftTypePayload(body, icaoCode)), { status: 201 });
  }),

  http.put('*/api/v1/aircraft-types/:id', async ({ request, params }) => {
    const auth = authenticateNavdata(request, 'navdata:write');
    if (!isActor(auth)) return auth;
    const id = String(params.id ?? '');
    if (!/^[A-Za-z0-9_-]{1,16}$/.test(id)) {
      return error(400, 'VALIDATION_ERROR', '机型模板标识格式无效');
    }
    const body = await readJsonBody<AircraftTypeUpsertRequest>(request);
    if (body instanceof Response) return body;
    if (!MOCK_AIRCRAFT_TYPES.some((item) => item.id === id)) {
      return error(404, 'NOT_FOUND', '机型模板不存在');
    }
    const issues = validateAircraftTypeRequest(body);
    if (issues.length > 0) return validationError(issues);
    const icaoCode = body.icaoCode.trim().toUpperCase();
    if (
      MOCK_AIRCRAFT_TYPES.some((item) => item.id !== id && item.icaoCode.toUpperCase() === icaoCode)
    ) {
      return error(409, 'CONFLICT', `机型代码 ${icaoCode} 已存在`);
    }
    return HttpResponse.json(ok(applyAircraftTypePayload(body, id)));
  }),

  http.post('*/api/v1/fuel-policies', async ({ request }) => {
    const auth = authenticateNavdata(request, 'navdata:write');
    if (!isActor(auth)) return auth;
    const body = await readJsonBody<FuelPolicyUpsertRequest>(request);
    if (body instanceof Response) return body;
    const issues = validateFuelPolicyRequest(body);
    if (issues.length > 0) return validationError(issues);
    const id = `fp_mock${String(mockFuelPolicyCounter++).padStart(6, '0')}`;
    return HttpResponse.json(ok(applyFuelPolicyPayload(body, id)), { status: 201 });
  }),

  http.put('*/api/v1/fuel-policies/:id', async ({ request, params }) => {
    const auth = authenticateNavdata(request, 'navdata:write');
    if (!isActor(auth)) return auth;
    const id = String(params.id ?? '');
    if (!/^[A-Za-z0-9_-]{1,32}$/.test(id)) {
      return error(400, 'VALIDATION_ERROR', '燃油政策模板标识格式无效');
    }
    const body = await readJsonBody<FuelPolicyUpsertRequest>(request);
    if (body instanceof Response) return body;
    if (!MOCK_FUEL_POLICIES.some((item) => item.id === id)) {
      return error(404, 'NOT_FOUND', '燃油政策模板不存在');
    }
    const issues = validateFuelPolicyRequest(body);
    if (issues.length > 0) return validationError(issues);
    return HttpResponse.json(ok(applyFuelPolicyPayload(body, id)));
  }),

  http.get('*/api/v1/fleet/aircraft', ({ request }) => {
    const auth = authenticate(request, 'fleet:read');
    if (!isActor(auth)) return auth;
    const url = new URL(request.url);
    const typeFilter = (url.searchParams.get('aircraftTypeId') ?? '').trim().toUpperCase();
    const statusParam = (url.searchParams.get('status') ?? '').trim().toUpperCase();
    if (statusParam && statusParam !== 'ACTIVE' && statusParam !== 'INACTIVE') {
      return error(400, 'VALIDATION_ERROR', '请求参数校验失败', [
        { field: 'status', message: '状态必须为 ACTIVE 或 INACTIVE' },
      ]);
    }
    const items = mockFleet
      .filter((item) => item.tenantCode === auth.tenantCode)
      .filter((item) => !typeFilter || item.aircraftTypeId.toUpperCase() === typeFilter)
      .filter((item) => !statusParam || item.status === statusParam)
      .sort((a, b) => a.registration.localeCompare(b.registration))
      .map(toFleetAircraft);
    return HttpResponse.json(ok<FleetAircraftList>({ items }));
  }),

  http.post('*/api/v1/fleet/aircraft', async ({ request }) => {
    const auth = authenticate(request, 'fleet:write');
    if (!isActor(auth)) return auth;
    const body = (await request.json().catch(() => null)) as CreateFleetAircraftRequest | null;
    const issues: MockValidationIssue[] = [];
    const registration = (body?.registration ?? '').trim().toUpperCase();
    if (!REGISTRATION_PATTERN.test(registration)) {
      issues.push({
        field: 'registration',
        message: '注册号必须为 2–10 位大写字母、数字或连字符',
      });
    }
    const aircraftTypeId = (body?.aircraftTypeId ?? '').trim().toUpperCase();
    const aircraftType = MOCK_AIRCRAFT_TYPES.find(
      (item) => item.id.toUpperCase() === aircraftTypeId,
    );
    if (!aircraftTypeId || !aircraftType) {
      issues.push({ field: 'aircraftTypeId', message: '机型不存在' });
    }
    const status = (body?.status ?? 'ACTIVE').toUpperCase();
    if (status !== 'ACTIVE' && status !== 'INACTIVE') {
      issues.push({ field: 'status', message: '状态必须为 ACTIVE 或 INACTIVE' });
    }
    if (issues.length > 0) return validationError(issues);
    if (
      mockFleet.some(
        (item) => item.tenantCode === auth.tenantCode && item.registration === registration,
      )
    ) {
      return error(409, 'CONFLICT', '机号已存在');
    }
    mockFleetCounter += 1;
    const now = new Date().toISOString();
    const created: MockFleetAircraft = {
      id: `ac_${mockFleetCounter}`,
      tenantCode: auth.tenantCode,
      registration,
      aircraftTypeId,
      status: status as FleetAircraft['status'],
      createdAt: now,
      updatedAt: now,
    };
    mockFleet.push(created);
    return HttpResponse.json(ok(toFleetAircraft(created)));
  }),

  http.patch('*/api/v1/fleet/aircraft/:id', async ({ request, params }) => {
    const auth = authenticate(request, 'fleet:write');
    if (!isActor(auth)) return auth;
    const target = mockFleet.find(
      (item) => item.tenantCode === auth.tenantCode && item.id === String(params.id ?? ''),
    );
    if (!target) return error(404, 'NOT_FOUND', '机号不存在');
    const body = (await request.json().catch(() => null)) as UpdateFleetAircraftRequest | null;
    if (!body) {
      return error(400, 'VALIDATION_ERROR', '请求参数校验失败', [
        { field: 'request', message: '请求参数不能为空' },
      ]);
    }
    const issues: MockValidationIssue[] = [];
    let registration = target.registration;
    if (body.registration !== undefined) {
      registration = body.registration.trim().toUpperCase();
      if (!REGISTRATION_PATTERN.test(registration)) {
        issues.push({
          field: 'registration',
          message: '注册号必须为 2–10 位大写字母、数字或连字符',
        });
      }
    }
    let aircraftTypeId = target.aircraftTypeId;
    if (body.aircraftTypeId !== undefined) {
      aircraftTypeId = body.aircraftTypeId.trim().toUpperCase();
      const aircraftType = MOCK_AIRCRAFT_TYPES.find(
        (item) => item.id.toUpperCase() === aircraftTypeId,
      );
      if (!aircraftTypeId || !aircraftType) {
        issues.push({ field: 'aircraftTypeId', message: '机型不存在' });
      }
    }
    let status = target.status;
    if (body.status !== undefined) {
      const nextStatus = body.status.toUpperCase();
      if (nextStatus !== 'ACTIVE' && nextStatus !== 'INACTIVE') {
        issues.push({ field: 'status', message: '状态必须为 ACTIVE 或 INACTIVE' });
      } else {
        status = nextStatus as FleetAircraft['status'];
      }
    }
    if (issues.length > 0) return validationError(issues);
    if (
      mockFleet.some(
        (item) =>
          item.tenantCode === auth.tenantCode &&
          item.id !== target.id &&
          item.registration === registration,
      )
    ) {
      return error(409, 'CONFLICT', '机号已存在');
    }
    target.registration = registration;
    target.aircraftTypeId = aircraftTypeId;
    target.status = status;
    target.updatedAt = new Date().toISOString();
    return HttpResponse.json(ok(toFleetAircraft(target)));
  }),

  http.delete('*/api/v1/fleet/aircraft/:id', ({ request, params }) => {
    const auth = authenticate(request, 'fleet:write');
    if (!isActor(auth)) return auth;
    const target = mockFleet.find(
      (item) => item.tenantCode === auth.tenantCode && item.id === String(params.id ?? ''),
    );
    if (!target) return error(404, 'NOT_FOUND', '机号不存在');
    if (target.status !== 'INACTIVE') {
      target.status = 'INACTIVE';
      target.updatedAt = new Date().toISOString();
    }
    return HttpResponse.json(ok({ message: '机号已停用' }));
  }),

  http.post('*/api/v1/flight-plans/calculate', async ({ request }) => {
    const auth = authenticate(request, 'flightplan:create');
    if (!isActor(auth)) return auth;
    const body = (await request.json().catch(() => null)) as { input?: FlightPlanInput } | null;
    if (!body?.input) {
      return error(400, 'VALIDATION_ERROR', '请求参数校验失败', [
        { field: 'input', message: '缺少 input' },
      ]);
    }
    const input = normalizeInput(body.input);
    const invalid = validateInputForTenant(input, auth.tenantCode);
    if (invalid.length > 0) return validationError(invalid);
    const now = new Date().toISOString();
    const result = buildMockCalculation(input, {
      version: null,
      calculatedAt: now,
      weatherSnapshotAt: now,
    });
    if (!result) {
      return error(500, 'INTERNAL_ERROR', '计算失败');
    }
    return HttpResponse.json(ok({ input, result }));
  }),

  http.post('*/api/v1/flight-plans', async ({ request }) => {
    const auth = authenticate(request, 'flightplan:create');
    if (!isActor(auth)) return auth;
    const body = (await request.json().catch(() => null)) as CreateFlightPlanRequest | null;
    if (!body?.input) {
      return error(400, 'VALIDATION_ERROR', '请求参数校验失败', [
        { field: 'input', message: '缺少 input' },
      ]);
    }
    const input = normalizeInput(body.input);
    const invalid = validateInputForTenant(input, auth.tenantCode);
    if (invalid.length > 0) return validationError(invalid);
    const keyResult = readIdempotencyKey(request);
    if ('response' in keyResult) return keyResult.response;
    const key = keyResult.key;
    const shouldCalculate = body.draft !== true && body.calculate !== false;
    const requestHash = hashValue(
      JSON.stringify({ input, draft: !shouldCalculate, calculate: shouldCalculate }),
    );
    const ledgerKey = key ? `${auth.tenantCode}:CREATE:${key}` : null;
    if (ledgerKey) {
      const existing = idempotencyLedger.get(ledgerKey);
      if (existing) {
        if (existing.hash !== requestHash) {
          return error(409, 'CONFLICT', '幂等键已被使用且请求内容不一致');
        }
        return HttpResponse.json(ok(existing.response));
      }
    }

    const nowDate = new Date();
    const now = nowDate.toISOString();
    const plan: StoredPlan = {
      id: nextPlanId(),
      planNo: newPlanNo(nowDate),
      tenantCode: auth.tenantCode,
      status: shouldCalculate ? 'CALCULATED' : 'DRAFT',
      version: shouldCalculate ? 1 : 0,
      input,
      result: null,
      createdBy: auth.userId,
      createdAt: now,
      updatedAt: now,
      versions: [],
    };
    if (shouldCalculate) {
      const result = buildMockCalculation(input, {
        version: 1,
        calculatedAt: now,
        weatherSnapshotAt: now,
      });
      if (!result) return error(500, 'INTERNAL_ERROR', '计算失败');
      plan.result = result;
      plan.versions.push({
        version: 1,
        calculatedAt: now,
        triggeredBy: auth.userId,
        triggerAction: 'CREATE',
        navdataCycle: MOCK_NAVDATA_CYCLE.airacCode,
        weatherSnapshotAt: now,
        input,
        result,
      });
    }
    mockPlans.push(plan);
    if (shouldCalculate) {
      notifyPlanCalculated(auth.tenantCode, plan, 1);
    }
    const detail = toDetail(plan);
    if (ledgerKey) {
      idempotencyLedger.set(ledgerKey, {
        hash: requestHash,
        response: JSON.parse(JSON.stringify(detail)) as FlightPlanDetail,
      });
    }
    return HttpResponse.json(ok(detail));
  }),

  http.get('*/api/v1/flight-plans', ({ request }) => {
    const auth = authenticate(request, 'flightplan:read');
    if (!isActor(auth)) return auth;
    const url = new URL(request.url);
    const page = Number.parseInt(url.searchParams.get('page') ?? '1', 10);
    const size = Number.parseInt(url.searchParams.get('size') ?? '20', 10);
    if (!Number.isInteger(page) || page < 1 || page > 10000) {
      return error(400, 'VALIDATION_ERROR', '参数校验失败', [
        { field: 'page', message: 'page 必须为 1–10000 的整数' },
      ]);
    }
    if (!Number.isInteger(size) || size < 1 || size > 100) {
      return error(400, 'VALIDATION_ERROR', '参数校验失败', [
        { field: 'size', message: 'size 必须为 1–100 的整数' },
      ]);
    }
    const status = url.searchParams.get('status') ?? 'ALL';
    if (!['ALL', 'DRAFT', 'CALCULATED', 'ARCHIVED'].includes(status)) {
      return error(400, 'VALIDATION_ERROR', '参数校验失败', [
        { field: 'status', message: 'status 取值不合法' },
      ]);
    }
    const sort = url.searchParams.get('sort') ?? 'createdAtDesc';
    if (sort !== 'createdAtDesc' && sort !== 'etdAsc') {
      return error(400, 'VALIDATION_ERROR', '参数校验失败', [
        { field: 'sort', message: 'sort 取值不合法' },
      ]);
    }
    const q = (url.searchParams.get('q') ?? '').trim().toUpperCase();
    const from = url.searchParams.get('from') ?? '';
    const to = url.searchParams.get('to') ?? '';

    const filtered = mockPlans.filter((plan) => {
      if (plan.tenantCode !== auth.tenantCode || plan.deleted) return false;
      if (status !== 'ALL' && plan.status !== status) return false;
      const createdDate = plan.createdAt.slice(0, 10);
      if (from && createdDate < from) return false;
      if (to && createdDate > to) return false;
      if (q) {
        const haystack =
          `${plan.planNo} ${plan.input.origin} ${plan.input.destination} ${plan.input.origin}${plan.input.destination}`.toUpperCase();
        if (!haystack.includes(q)) return false;
      }
      return true;
    });
    filtered.sort((a, b) => {
      if (sort === 'etdAsc') return a.input.etdUtc.localeCompare(b.input.etdUtc);
      return b.createdAt.localeCompare(a.createdAt);
    });
    const total = filtered.length;
    const start = (page - 1) * size;
    const items = filtered.slice(start, start + size).map(toListItem);
    return HttpResponse.json(ok({ items, page, size, total }));
  }),

  http.get('*/api/v1/flight-plans/:id', ({ request, params }) => {
    const auth = authenticate(request, 'flightplan:read');
    if (!isActor(auth)) return auth;
    const plan = findPlan(auth.tenantCode, String(params.id ?? ''));
    if (!plan) return error(404, 'NOT_FOUND', '计划不存在或无权访问');
    return HttpResponse.json(ok(toDetail(plan)));
  }),

  http.patch('*/api/v1/flight-plans/:id', async ({ request, params }) => {
    const auth = authenticate(request, 'flightplan:update');
    if (!isActor(auth)) return auth;
    const plan = findPlan(auth.tenantCode, String(params.id ?? ''));
    if (!plan) return error(404, 'NOT_FOUND', '计划不存在或无权访问');
    if (plan.status !== 'DRAFT') {
      return error(409, 'CONFLICT', '仅草稿状态可编辑');
    }
    const body = (await request.json().catch(() => null)) as UpdateFlightPlanRequest | null;
    if (!body?.input) {
      return error(400, 'VALIDATION_ERROR', '请求参数校验失败', [
        { field: 'input', message: '缺少 input' },
      ]);
    }
    const input = normalizeInput(body.input);
    const invalid = validateInputForTenant(input, auth.tenantCode);
    if (invalid.length > 0) return validationError(invalid);
    plan.input = input;
    plan.updatedAt = new Date().toISOString();
    return HttpResponse.json(ok(toDetail(plan)));
  }),

  http.delete('*/api/v1/flight-plans/:id', ({ request, params }) => {
    const auth = authenticate(request, 'flightplan:delete');
    if (!isActor(auth)) return auth;
    const plan = findPlan(auth.tenantCode, String(params.id ?? ''));
    if (!plan) return error(404, 'NOT_FOUND', '计划不存在或无权访问');
    if (plan.status === 'DRAFT') {
      plan.deleted = true;
      return HttpResponse.json(ok({ message: '草稿已删除' }));
    }
    if (plan.status === 'CALCULATED') {
      plan.status = 'ARCHIVED';
      plan.updatedAt = new Date().toISOString();
      return HttpResponse.json(ok({ message: '计划已归档' }));
    }
    return error(409, 'CONFLICT', '已归档计划不可再次删除');
  }),

  http.post('*/api/v1/flight-plans/:id/recalculate', ({ request, params }) => {
    const auth = authenticate(request, 'flightplan:update');
    if (!isActor(auth)) return auth;
    const plan = findPlan(auth.tenantCode, String(params.id ?? ''));
    if (!plan) return error(404, 'NOT_FOUND', '计划不存在或无权访问');
    if (plan.status === 'ARCHIVED') {
      return error(409, 'CONFLICT', '已归档计划不可重算');
    }
    const invalid = validateInputForTenant(plan.input, auth.tenantCode);
    if (invalid.length > 0) return validationError(invalid);
    const keyResult = readIdempotencyKey(request);
    if ('response' in keyResult) return keyResult.response;
    const key = keyResult.key;
    const requestHash = hashValue(plan.id);
    const ledgerKey = key ? `${auth.tenantCode}:RECALCULATE:${key}` : null;
    if (ledgerKey) {
      const existing = idempotencyLedger.get(ledgerKey);
      if (existing) {
        if (existing.hash !== requestHash) {
          return error(409, 'CONFLICT', '幂等键已被使用且请求内容不一致');
        }
        return HttpResponse.json(ok(existing.response));
      }
    }

    const wasDraft = plan.status === 'DRAFT';
    const nextVersion = wasDraft ? 1 : plan.version + 1;
    const now = new Date().toISOString();
    const result = buildMockCalculation(plan.input, {
      version: nextVersion,
      calculatedAt: now,
      weatherSnapshotAt: now,
    });
    if (!result) return error(500, 'INTERNAL_ERROR', '计算失败');
    plan.status = 'CALCULATED';
    plan.version = nextVersion;
    plan.result = result;
    plan.updatedAt = now;
    plan.versions.push({
      version: nextVersion,
      calculatedAt: now,
      triggeredBy: auth.userId,
      triggerAction: wasDraft ? 'CREATE' : 'RECALCULATE',
      navdataCycle: MOCK_NAVDATA_CYCLE.airacCode,
      weatherSnapshotAt: now,
      input: plan.input,
      result,
    });
    notifyPlanCalculated(auth.tenantCode, plan, nextVersion);
    const detail = toDetail(plan);
    if (ledgerKey) {
      idempotencyLedger.set(ledgerKey, {
        hash: requestHash,
        response: JSON.parse(JSON.stringify(detail)) as FlightPlanDetail,
      });
    }
    return HttpResponse.json(ok(detail));
  }),

  http.get('*/api/v1/flight-plans/:id/versions', ({ request, params }) => {
    const auth = authenticate(request, 'flightplan:read');
    if (!isActor(auth)) return auth;
    const plan = findPlan(auth.tenantCode, String(params.id ?? ''));
    if (!plan) return error(404, 'NOT_FOUND', '计划不存在或无权访问');
    const items = [...plan.versions].sort((a, b) => b.version - a.version).map(toVersionSummary);
    return HttpResponse.json(ok({ items }));
  }),

  http.get('*/api/v1/flight-plans/:id/versions/:version', ({ request, params }) => {
    const auth = authenticate(request, 'flightplan:read');
    if (!isActor(auth)) return auth;
    const plan = findPlan(auth.tenantCode, String(params.id ?? ''));
    if (!plan) return error(404, 'NOT_FOUND', '计划不存在或无权访问');
    const versionNumber = Number.parseInt(String(params.version ?? ''), 10);
    const snapshot = plan.versions.find((item) => item.version === versionNumber);
    if (!snapshot) return error(404, 'NOT_FOUND', '版本不存在');
    return HttpResponse.json(ok(snapshot));
  }),

  http.get('*/api/v1/flight-plans/:id/ofp', ({ request, params }) => {
    const auth = authenticate(request, 'flightplan:export');
    if (!isActor(auth)) return auth;
    const plan = findPlan(auth.tenantCode, String(params.id ?? ''));
    if (!plan) return error(404, 'NOT_FOUND', '计划不存在或无权访问');
    const url = new URL(request.url);
    const formatParam = url.searchParams.get('format') ?? 'html';
    if (formatParam !== 'html' && formatParam !== 'pdf') {
      return error(400, 'VALIDATION_ERROR', '参数校验失败', [
        { field: 'format', message: 'format 仅支持 html 或 pdf' },
      ]);
    }
    const versionParam = url.searchParams.get('version');
    let snapshot: StoredVersion | undefined;
    if (versionParam != null && versionParam !== '') {
      const versionNumber = Number.parseInt(versionParam, 10);
      if (!Number.isInteger(versionNumber) || versionNumber < 1) {
        return error(400, 'VALIDATION_ERROR', '参数校验失败', [
          { field: 'version', message: 'version 必须为大于等于 1 的整数' },
        ]);
      }
      snapshot = plan.versions.find((item) => item.version === versionNumber);
      if (!snapshot) return error(404, 'NOT_FOUND', '版本不存在');
    } else {
      snapshot = plan.versions.find((item) => item.version === plan.version);
    }
    if (plan.status === 'DRAFT' || !plan.result || !snapshot) {
      return error(409, 'CONFLICT', '计划尚未计算，无 OFP 可导出');
    }
    const filename = `OFP-${plan.planNo}-v${snapshot.version}`;
    if (formatParam === 'pdf') {
      const result = snapshot.result;
      const pdf = buildMinimalPdf([
        'AeroTally OFP (DEMO DATA - NOT FOR DISPATCH)',
        `Plan: ${plan.planNo}   Version: v${snapshot.version}   Status: ${plan.status}`,
        `Route: ${snapshot.input.origin} -> ${snapshot.input.destination}   Aircraft: ${snapshot.input.aircraftType} ${snapshot.input.registration ?? ''}`,
        `ETD (UTC): ${snapshot.input.etdUtc}`,
        `Calculated At: ${snapshot.calculatedAt}   AIRAC: ${snapshot.navdataCycle}`,
        `Distance: ${result.summary.distanceNm.toFixed(1)} NM   Flight Time: ${result.summary.flightTimeMin.toFixed(1)} min   Block Time: ${result.summary.blockTimeMin.toFixed(1)} min`,
        `Takeoff Fuel: ${result.summary.takeoffFuelKg} kg   Landing Fuel: ${result.summary.landingFuelKg} kg`,
        `ZFW: ${result.weight.zfwKg} kg   TOW: ${result.weight.towKg} kg   LW: ${result.weight.lwKg} kg`,
        `Limits OK: ${result.weight.limitsOk ? 'YES' : 'NO'}   Limiting Factor: ${result.weight.limitingFactor ?? 'NONE'}`,
        'DEMO_DATA_NOT_FOR_DISPATCH - NOT FOR ACTUAL FLIGHT OR DISPATCH',
      ]);
      return new HttpResponse(pdf, {
        status: 200,
        headers: {
          'Content-Type': 'application/pdf',
          'Content-Disposition': `attachment; filename="${filename}.pdf"`,
        },
      });
    }
    return new HttpResponse(buildOfpHtml(plan, snapshot), {
      status: 200,
      headers: {
        'Content-Type': 'text/html; charset=utf-8',
        'Content-Disposition': `inline; filename="${filename}.html"`,
      },
    });
  }),
  http.post('*/api/v1/flight-plans/compare', async ({ request }) => {
    const auth = authenticate(request, 'flightplan:read');
    if (!isActor(auth)) return auth;
    const body = (await request.json().catch(() => null)) as {
      left?: { planId?: string; version?: number | null };
      right?: { planId?: string; version?: number | null };
    } | null;
    if (!body?.left?.planId || !body?.right?.planId) {
      return error(400, 'VALIDATION_ERROR', '请求参数校验失败', [
        { field: 'left', message: 'left 与 right 均需提供 planId' },
      ]);
    }
    const resolveSide = (
      ref: { planId?: string; version?: number | null },
      field: string,
    ): { plan: StoredPlan; snapshot: StoredVersion } | ReturnType<typeof error> => {
      const planId = String(ref.planId ?? '');
      if (!/^fp_[1-9][0-9]*$/.test(planId)) {
        return error(400, 'VALIDATION_ERROR', '请求参数校验失败', [
          { field: `${field}.planId`, message: 'planId 格式无效' },
        ]);
      }
      if (ref.version != null && (!Number.isInteger(ref.version) || ref.version < 1)) {
        return error(400, 'VALIDATION_ERROR', '请求参数校验失败', [
          { field: `${field}.version`, message: 'version 必须为大于等于 1 的整数' },
        ]);
      }
      const plan = findPlan(auth.tenantCode, planId);
      if (!plan) return error(404, 'NOT_FOUND', '计划不存在或无权访问');
      const targetVersion = ref.version ?? plan.version;
      if (plan.status === 'DRAFT' || plan.versions.length === 0 || targetVersion < 1) {
        return error(409, 'CONFLICT', '计划尚未计算，无法对比');
      }
      const snapshot = plan.versions.find((item) => item.version === targetVersion);
      if (!snapshot) return error(404, 'NOT_FOUND', '版本不存在');
      return { plan, snapshot };
    };
    const leftResolved = resolveSide(body.left, 'left');
    if ('status' in leftResolved) return leftResolved;
    const rightResolved = resolveSide(body.right, 'right');
    if ('status' in rightResolved) return rightResolved;

    const metric = (key: string, left: number, right: number): CompareMetric => {
      const delta = Math.round((right - left) * 1e6) / 1e6;
      return { key, left, right, delta: delta === 0 ? 0 : delta };
    };
    const summarize = (
      left: Record<string, number>,
      right: Record<string, number>,
      keys: string[],
    ): CompareMetric[] => keys.map((key) => metric(key, left[key] ?? 0, right[key] ?? 0));
    const summaryKeys = [
      'distanceNm',
      'flightTimeMin',
      'blockTimeMin',
      'takeoffFuelKg',
      'tripFuelKg',
      'landingFuelKg',
    ];
    const fuelKeys = [
      'taxiKg',
      'tripKg',
      'contingencyKg',
      'alternateKg',
      'finalReserveKg',
      'extraKg',
      'tankeringKg',
      'takeoffFuelKg',
      'landingFuelKg',
    ];
    const weightKeys = [
      'dowKg',
      'zfwKg',
      'towKg',
      'lwKg',
      'mtowKg',
      'mlwKg',
      'mzfwKg',
      'maxFuelKg',
      'maxPayloadKg',
    ];
    const legLeft = leftResolved.snapshot.result.legs;
    const legRight = rightResolved.snapshot.result.legs;
    const legFields: Array<keyof (typeof legLeft)[number]> = [
      'from',
      'to',
      'airway',
      'distanceNm',
      'trueCourseDeg',
      'windDirDeg',
      'windKt',
      'groundSpeedKt',
      'timeMin',
      'fuelKg',
      'altitudeFt',
    ];
    const legs: CompareLegDiff[] = [];
    const legCount = Math.max(legLeft.length, legRight.length);
    for (let index = 0; index < legCount; index += 1) {
      const left = legLeft[index];
      const right = legRight[index];
      if (!left && right) {
        legs.push({ status: 'ADDED', changedFields: [], right });
      } else if (left && !right) {
        legs.push({ status: 'REMOVED', changedFields: [], left });
      } else if (left && right) {
        const changedFields = legFields.filter((field) => left[field] !== right[field]);
        legs.push({
          status: changedFields.length > 0 ? 'CHANGED' : 'UNCHANGED',
          changedFields,
          left,
          right,
        });
      }
    }
    const leftAlts = new Map(
      leftResolved.snapshot.result.alternates.map((item) => [item.icao, item]),
    );
    const rightAlts = new Map(
      rightResolved.snapshot.result.alternates.map((item) => [item.icao, item]),
    );
    const altIcaos = [
      ...leftAlts.keys(),
      ...[...rightAlts.keys()].filter((icao) => !leftAlts.has(icao)),
    ];
    const altFields: Array<keyof (typeof leftResolved.snapshot.result.alternates)[number]> = [
      'rank',
      'name',
      'distanceNm',
      'weatherOk',
      'score',
      'reason',
    ];
    const alternates: CompareAlternateDiff[] = [];
    for (const icao of altIcaos) {
      const left = leftAlts.get(icao);
      const right = rightAlts.get(icao);
      if (!left && right) {
        alternates.push({ icao, status: 'ADDED', changedFields: [], right });
      } else if (left && !right) {
        alternates.push({ icao, status: 'REMOVED', changedFields: [], left });
      } else if (left && right) {
        const changedFields = altFields.filter((field) => left[field] !== right[field]);
        alternates.push({
          icao,
          status: changedFields.length > 0 ? 'CHANGED' : 'UNCHANGED',
          changedFields,
          left,
          right,
        });
      }
    }
    const leftResult = leftResolved.snapshot.result;
    const rightResult = rightResolved.snapshot.result;
    const side = (plan: StoredPlan, snapshot: StoredVersion) => ({
      planId: plan.id,
      planNo: plan.planNo,
      version: snapshot.version,
      origin: snapshot.input.origin,
      destination: snapshot.input.destination,
      aircraftType: snapshot.input.aircraftType,
      registration: snapshot.input.registration ?? null,
      etdUtc: snapshot.input.etdUtc,
      calculatedAt: snapshot.calculatedAt,
      navdataCycle: snapshot.navdataCycle,
    });
    const compare: FlightPlanCompare = {
      left: side(leftResolved.plan, leftResolved.snapshot),
      right: side(rightResolved.plan, rightResolved.snapshot),
      summary: summarize(
        leftResult.summary as unknown as Record<string, number>,
        rightResult.summary as unknown as Record<string, number>,
        summaryKeys,
      ),
      legs,
      fuel: summarize(
        leftResult.fuel as unknown as Record<string, number>,
        rightResult.fuel as unknown as Record<string, number>,
        fuelKeys,
      ),
      weight: {
        items: summarize(
          leftResult.weight as unknown as Record<string, number>,
          rightResult.weight as unknown as Record<string, number>,
          weightKeys,
        ),
        leftLimitsOk: leftResult.weight.limitsOk,
        rightLimitsOk: rightResult.weight.limitsOk,
        leftLimitingFactor: leftResult.weight.limitingFactor ?? null,
        rightLimitingFactor: rightResult.weight.limitingFactor ?? null,
      },
      alternates,
    };
    return HttpResponse.json(ok(compare));
  }),

  http.get('*/api/v1/notifications', ({ request }) => {
    const auth = authenticate(request);
    if (!isActor(auth)) return auth;
    const url = new URL(request.url);
    const page = Number.parseInt(url.searchParams.get('page') ?? '1', 10);
    const size = Number.parseInt(url.searchParams.get('size') ?? '20', 10);
    const unreadOnly = url.searchParams.get('unreadOnly') === 'true';
    if (!Number.isInteger(page) || page < 1 || page > 10000) {
      return error(400, 'VALIDATION_ERROR', '参数校验失败', [
        { field: 'page', message: 'page 必须为 1–10000 的整数' },
      ]);
    }
    if (!Number.isInteger(size) || size < 1 || size > 100) {
      return error(400, 'VALIDATION_ERROR', '参数校验失败', [
        { field: 'size', message: 'size 必须为 1–100 的整数' },
      ]);
    }
    const owned = mockNotifications
      .filter((item) => item.tenantCode === auth.tenantCode && item.userId === auth.userId)
      .sort((a, b) => {
        if (a.createdAt !== b.createdAt) return b.createdAt.localeCompare(a.createdAt);
        return Number(b.id.slice(4)) - Number(a.id.slice(4));
      });
    const unreadCount = owned.filter((item) => !item.read).length;
    const filtered = unreadOnly ? owned.filter((item) => !item.read) : owned;
    const start = (page - 1) * size;
    const items = filtered.slice(start, start + size).map(stripNotification);
    return HttpResponse.json(ok({ items, page, size, total: filtered.length, unreadCount }));
  }),

  http.post('*/api/v1/notifications/read-all', ({ request }) => {
    const auth = authenticate(request);
    if (!isActor(auth)) return auth;
    let updated = 0;
    for (const item of mockNotifications) {
      if (item.tenantCode === auth.tenantCode && item.userId === auth.userId && !item.read) {
        item.read = true;
        updated += 1;
      }
    }
    return HttpResponse.json(ok({ updated }));
  }),

  http.patch('*/api/v1/notifications/:id/read', ({ request, params }) => {
    const auth = authenticate(request);
    if (!isActor(auth)) return auth;
    const item = mockNotifications.find(
      (entry) =>
        entry.tenantCode === auth.tenantCode &&
        entry.userId === auth.userId &&
        entry.id === String(params.id ?? ''),
    );
    if (!item) return error(404, 'NOT_FOUND', '通知不存在');
    item.read = true;
    return HttpResponse.json(ok(stripNotification(item)));
  }),

  http.get('*/api/v1/api-keys', ({ request }) => {
    const auth = authenticate(request, 'developer:manage');
    if (!isActor(auth)) return auth;
    const items = mockApiKeys
      .filter((item) => item.tenantCode === auth.tenantCode)
      .map((item) => stripTenant(item));
    return HttpResponse.json(ok({ items }));
  }),

  http.post('*/api/v1/api-keys', async ({ request }) => {
    const auth = authenticate(request, 'developer:manage');
    if (!isActor(auth)) return auth;
    const body = (await request.json().catch(() => null)) as {
      name?: string;
      scopes?: ApiKeyScope[];
      expiresAt?: string | null;
    } | null;
    const issues: MockValidationIssue[] = [];
    const name = (body?.name ?? '').trim();
    if (!name || name.length > 50) {
      issues.push({ field: 'name', message: '名称必填且不超过 50 个字符' });
    }
    const scopes = Array.isArray(body?.scopes) ? body.scopes : [];
    if (scopes.length === 0) {
      issues.push({ field: 'scopes', message: '至少选择一个权限范围' });
    } else if (scopes.some((scope) => !ALLOWED_API_KEY_SCOPES.includes(scope))) {
      issues.push({ field: 'scopes', message: '包含不支持的权限范围' });
    }
    let expiresAt: string | null = null;
    if (body?.expiresAt) {
      const parsed = new Date(body.expiresAt);
      if (Number.isNaN(parsed.getTime()) || parsed.getTime() <= Date.now()) {
        issues.push({ field: 'expiresAt', message: '过期时间必须晚于当前时间' });
      } else {
        expiresAt = parsed.toISOString();
      }
    }
    if (issues.length > 0) return validationError(issues);
    mockApiKeyCounter += 1;
    const prefix = `atk_${randomHex(4)}`;
    const secret = `${prefix}_${generateSecret('')}`;
    const apiKey: MockApiKey = {
      id: `ak_${mockApiKeyCounter}`,
      tenantCode: auth.tenantCode,
      name,
      prefix,
      scopes: [...new Set(scopes)],
      expiresAt,
      lastUsedAt: null,
      status: 'ACTIVE',
      createdAt: new Date().toISOString(),
    };
    mockApiKeys.push(apiKey);
    return HttpResponse.json(ok({ apiKey: stripTenant(apiKey), secret }));
  }),

  http.delete('*/api/v1/api-keys/:id', ({ request, params }) => {
    const auth = authenticate(request, 'developer:manage');
    if (!isActor(auth)) return auth;
    const item = mockApiKeys.find(
      (key) => key.tenantCode === auth.tenantCode && key.id === String(params.id ?? ''),
    );
    if (!item) return error(404, 'NOT_FOUND', 'API Key 不存在');
    if (item.status !== 'REVOKED') item.status = 'REVOKED';
    return HttpResponse.json(ok({ message: 'API Key 已吊销' }));
  }),

  http.get('*/api/v1/webhooks', ({ request }) => {
    const auth = authenticate(request, 'developer:manage');
    if (!isActor(auth)) return auth;
    const items = mockWebhooks
      .filter((item) => item.tenantCode === auth.tenantCode)
      .map((item) => stripTenant(item));
    return HttpResponse.json(ok({ items }));
  }),

  http.post('*/api/v1/webhooks', async ({ request }) => {
    const auth = authenticate(request, 'developer:manage');
    if (!isActor(auth)) return auth;
    const body = (await request.json().catch(() => null)) as {
      url?: string;
      events?: WebhookEvent[];
    } | null;
    const issues: MockValidationIssue[] = [];
    const url = (body?.url ?? '').trim();
    if (!url || url.length > 500 || !isAllowedWebhookUrl(url)) {
      issues.push({ field: 'url', message: 'Webhook URL 无效，仅支持公网 http(s) 地址' });
    }
    const events = Array.isArray(body?.events) ? body.events : [];
    if (events.length === 0) {
      issues.push({ field: 'events', message: '至少订阅一个事件' });
    } else if (events.some((event) => !ALLOWED_WEBHOOK_EVENTS.includes(event))) {
      issues.push({ field: 'events', message: '包含不支持的事件' });
    }
    if (issues.length > 0) return validationError(issues);
    const now = new Date().toISOString();
    mockWebhookCounter += 1;
    const webhook: MockWebhook = {
      id: `wh_${mockWebhookCounter}`,
      tenantCode: auth.tenantCode,
      url,
      events: [...new Set(events)],
      status: 'ACTIVE',
      createdAt: now,
      updatedAt: now,
    };
    mockWebhooks.push(webhook);
    const secret = generateSecret('whsec_');
    return HttpResponse.json(ok({ webhook: stripTenant(webhook), secret }));
  }),

  http.patch('*/api/v1/webhooks/:id', async ({ request, params }) => {
    const auth = authenticate(request, 'developer:manage');
    if (!isActor(auth)) return auth;
    const webhook = mockWebhooks.find(
      (item) => item.tenantCode === auth.tenantCode && item.id === String(params.id ?? ''),
    );
    if (!webhook) return error(404, 'NOT_FOUND', 'Webhook 不存在');
    const body = (await request.json().catch(() => null)) as {
      url?: string;
      events?: WebhookEvent[];
      status?: 'ACTIVE' | 'DISABLED';
    } | null;
    if (
      !body ||
      (body.url === undefined && body.events === undefined && body.status === undefined)
    ) {
      return error(400, 'VALIDATION_ERROR', '请求参数校验失败', [
        { field: 'request', message: '至少提供 url、events 或 status 之一' },
      ]);
    }
    const issues: MockValidationIssue[] = [];
    if (body.url !== undefined) {
      const url = String(body.url).trim();
      if (!url || url.length > 500 || !isAllowedWebhookUrl(url)) {
        issues.push({ field: 'url', message: 'Webhook URL 无效，仅支持公网 http(s) 地址' });
      }
    }
    if (body.events !== undefined) {
      const events = Array.isArray(body.events) ? body.events : [];
      if (events.length === 0) {
        issues.push({ field: 'events', message: '至少订阅一个事件' });
      } else if (events.some((event) => !ALLOWED_WEBHOOK_EVENTS.includes(event))) {
        issues.push({ field: 'events', message: '包含不支持的事件' });
      }
    }
    if (body.status !== undefined && body.status !== 'ACTIVE' && body.status !== 'DISABLED') {
      issues.push({ field: 'status', message: 'status 仅支持 ACTIVE 或 DISABLED' });
    }
    if (issues.length > 0) return validationError(issues);
    if (body.url !== undefined) webhook.url = String(body.url).trim();
    if (body.events !== undefined) webhook.events = [...new Set(body.events)];
    if (body.status !== undefined) webhook.status = body.status;
    webhook.updatedAt = new Date().toISOString();
    return HttpResponse.json(ok(stripTenant(webhook)));
  }),

  http.post('*/api/v1/webhooks/:id/test', ({ request, params }) => {
    const auth = authenticate(request, 'developer:manage');
    if (!isActor(auth)) return auth;
    const webhook = mockWebhooks.find(
      (item) => item.tenantCode === auth.tenantCode && item.id === String(params.id ?? ''),
    );
    if (!webhook) return error(404, 'NOT_FOUND', 'Webhook 不存在');
    return HttpResponse.json(
      ok({
        delivered: true,
        event: 'webhook.test',
        deliveryId: `test-${randomHex(8)}`,
        httpStatus: 200,
        message: '测试事件已送达',
      }),
    );
  }),

  http.delete('*/api/v1/webhooks/:id', ({ request, params }) => {
    const auth = authenticate(request, 'developer:manage');
    if (!isActor(auth)) return auth;
    const index = mockWebhooks.findIndex(
      (item) => item.tenantCode === auth.tenantCode && item.id === String(params.id ?? ''),
    );
    if (index < 0) return error(404, 'NOT_FOUND', 'Webhook 不存在');
    mockWebhooks.splice(index, 1);
    return HttpResponse.json(ok({ message: 'Webhook 已删除' }));
  }),

  http.get('*/api/v1/admin/dashboard/summary', ({ request }) => {
    const auth = authenticateMonitor(request);
    if (!isActor(auth)) return auth;
    const now = new Date();
    const calc = mockCalcStats(new Date(now.getTime() - 86_400_000), now);
    const usage = mockMonitorUsage(calc);
    const kpis: DashboardKpis = {
      tenantsTotal: usage.tenantsTotal,
      tenantsActive: usage.tenantsActive,
      usersActive: usage.usersActive,
      calcUsedThisMonth: usage.calcUsedThisMonth,
      calcQuotaThisMonth: usage.calcQuotaThisMonth,
      calcSucceeded24h: usage.calcSucceeded24h,
      calcFailed24h: usage.calcFailed24h,
      calcFailureRate24h: usage.calcFailureRate24h,
      calcP95DurationMs24h: usage.calcP95DurationMs24h,
    };
    const data: DashboardSummary = {
      generatedAt: now.toISOString(),
      kpis,
      services: mockMonitorServices(),
      recentJobs: mockSyncJobs(now).slice(0, 5),
      recentAudit: [...mockAuditLogs]
        .sort((a, b) => b.createdAt.localeCompare(a.createdAt))
        .slice(0, 5),
      activeCycle: mockMonitorCycle(),
      degradedSections: [],
    };
    return HttpResponse.json(ok(data));
  }),

  http.get('*/api/v1/monitor/overview', ({ request }) => {
    const auth = authenticateMonitor(request);
    if (!isActor(auth)) return auth;
    const now = new Date();
    const calc24h = mockCalcStats(new Date(now.getTime() - 86_400_000), now);
    const monthStart = new Date(Date.UTC(now.getUTCFullYear(), now.getUTCMonth(), 1));
    const calcThisMonth = mockCalcStats(monthStart, now);
    const usage = mockMonitorUsage(calc24h);
    const data: MonitorOverview = {
      generatedAt: now.toISOString(),
      calc24h,
      calcThisMonth,
      usage: {
        calcUsedThisMonth: usage.calcUsedThisMonth,
        calcQuotaThisMonth: usage.calcQuotaThisMonth,
        utilizationPct: usage.utilizationPct,
        tenantsActive: usage.tenantsActive,
        usersActive: usage.usersActive,
      },
      services: mockMonitorServices(),
      activeCycle: mockMonitorCycle(),
      degradedSections: [],
    };
    return HttpResponse.json(ok(data));
  }),

  http.get('*/api/v1/monitor/services', ({ request }) => {
    const auth = authenticateMonitor(request);
    if (!isActor(auth)) return auth;
    return HttpResponse.json(
      ok({ generatedAt: new Date().toISOString(), items: mockMonitorServices() }),
    );
  }),

  http.get('*/api/v1/monitor/jobs', ({ request }) => {
    const auth = authenticateMonitor(request);
    if (!isActor(auth)) return auth;
    const url = new URL(request.url);
    const rawLimit = url.searchParams.get('limit');
    const limit = rawLimit == null ? 20 : Number.parseInt(rawLimit, 10);
    if (!Number.isInteger(limit) || limit < 1 || limit > 50) {
      return validationError([{ field: 'limit', message: 'limit 必须在 1..50 之间' }]);
    }
    const now = new Date();
    const data: MonitorJobList = {
      generatedAt: now.toISOString(),
      items: mockSyncJobs(now).slice(0, limit),
      degraded: false,
    };
    return HttpResponse.json(ok(data));
  }),

  http.get('*/api/v1/monitor/calc-tasks', ({ request }) => {
    const auth = authenticateMonitor(request);
    if (!isActor(auth)) return auth;
    const range = parseMonitorRange(new URL(request.url), 1);
    if (range instanceof Response) return range;
    const calc = mockCalcStats(range.from, range.to);
    const data: MonitorCalcTasks = {
      from: calc.from,
      to: calc.to,
      queued: 0,
      running: 0,
      succeeded: calc.succeeded,
      failed: calc.failed,
      failureRate: calc.failureRate,
      p95DurationMs: calc.p95DurationMs,
      failures: mockCalcFailures(new Date()),
      degraded: false,
    };
    return HttpResponse.json(ok(data));
  }),

  http.get('*/api/v1/monitor/api-usage', ({ request }) => {
    const auth = authenticateMonitor(request);
    if (!isActor(auth)) return auth;
    const url = new URL(request.url);
    const range = parseMonitorRange(url, 7);
    if (range instanceof Response) return range;
    const groupByRaw = (url.searchParams.get('groupBy') ?? 'TENANT').trim().toUpperCase();
    if (groupByRaw !== 'TENANT' && groupByRaw !== 'DAY') {
      return validationError([{ field: 'groupBy', message: 'groupBy 必须为 TENANT 或 DAY' }]);
    }
    const groupBy = groupByRaw as MonitorApiUsage['groupBy'];
    const fromMs = range.from.getTime();
    const toMs = range.to.getTime();
    const rows = mockAuditLogs.filter((entry) => {
      const created = new Date(entry.createdAt).getTime();
      return created >= fromMs && created <= toMs;
    });
    const items: ApiUsageRow[] = [];
    if (groupBy === 'TENANT') {
      const grouped = new Map<string, ApiUsageRow>();
      for (const entry of rows) {
        const key = entry.tenantId ?? 'system';
        const existing = grouped.get(key);
        if (existing) {
          existing.count += 1;
        } else {
          grouped.set(key, {
            key,
            label: entry.tenantName ?? '平台',
            ...(entry.tenantId ? { tenantId: entry.tenantId } : {}),
            count: 1,
          });
        }
      }
      items.push(...[...grouped.values()].sort((a, b) => b.count - a.count));
    } else {
      const grouped = new Map<string, ApiUsageRow>();
      for (const entry of rows) {
        const date = entry.createdAt.slice(0, 10);
        const existing = grouped.get(date);
        if (existing) {
          existing.count += 1;
        } else {
          grouped.set(date, { key: date, label: date, date, count: 1 });
        }
      }
      items.push(...[...grouped.values()].sort((a, b) => a.key.localeCompare(b.key)));
    }
    const data: MonitorApiUsage = {
      from: range.from.toISOString(),
      to: range.to.toISOString(),
      groupBy,
      total: rows.length,
      items,
    };
    return HttpResponse.json(ok(data));
  }),
  http.get('*/api/v1/settings', ({ request }) => {
    const auth = authenticateSettings(request);
    if (!isActor(auth)) return auth;
    return HttpResponse.json(ok({ ...mockSystemSettings }));
  }),

  http.put('*/api/v1/settings', async ({ request }) => {
    const auth = authenticateSettings(request);
    if (!isActor(auth)) return auth;
    const body = (await request.json().catch(() => null)) as {
      defaultAlternateRadiusNm?: number;
      announcement?: string;
      demoBannerEnabled?: boolean;
    } | null;
    const issues: MockValidationIssue[] = [];
    if (
      typeof body?.defaultAlternateRadiusNm !== 'number' ||
      !Number.isInteger(body.defaultAlternateRadiusNm) ||
      body.defaultAlternateRadiusNm < 50 ||
      body.defaultAlternateRadiusNm > 500
    ) {
      issues.push({
        field: 'defaultAlternateRadiusNm',
        message: '默认备降半径必须在 50..500 NM 之间',
      });
    }
    if (typeof body?.announcement !== 'string') {
      issues.push({ field: 'announcement', message: '公告文案不能为空' });
    } else if (body.announcement.trim().length > 500) {
      issues.push({ field: 'announcement', message: '公告文案不能超过 500 个字符' });
    }
    if (typeof body?.demoBannerEnabled !== 'boolean') {
      issues.push({ field: 'demoBannerEnabled', message: '演示横幅开关不能为空' });
    }
    if (issues.length > 0) return validationError(issues);
    mockSystemSettings = {
      defaultAlternateRadiusNm: body!.defaultAlternateRadiusNm!,
      announcement: body!.announcement!.trim(),
      demoBannerEnabled: body!.demoBannerEnabled!,
      updatedBy: auth.userId,
      updatedAt: new Date().toISOString(),
    };
    return HttpResponse.json(ok({ ...mockSystemSettings }));
  }),

  http.post('*/api/v1/flight-plans/batch', async ({ request }) => {
    const auth = authenticate(request, 'flightplan:create');
    if (!isActor(auth)) return auth;
    const body = (await request.json().catch(() => null)) as BatchCreateFlightPlanRequest | null;
    const rawItems = Array.isArray(body?.items) ? body.items : [];
    if (rawItems.length < 1 || rawItems.length > 20) {
      return validationError([
        { field: 'items', message: 'items 数量须为 1–20 项' },
      ]);
    }
    const normalized: FlightPlanInput[] = [];
    const issues: MockValidationIssue[] = [];
    rawItems.forEach((rawItem, index) => {
      if (typeof rawItem !== 'object' || rawItem === null) {
        issues.push({ field: `items[${index}]`, message: '输入须为对象' });
        return;
      }
      const input = normalizeInput(rawItem);
      const itemIssues = validateInputForTenant(input, auth.tenantCode);
      for (const issue of itemIssues) {
        issues.push({
          field: `items[${index}].${issue.field}`,
          message: issue.message,
        });
      }
      normalized.push(input);
    });
    if (issues.length > 0) return validationError(issues);

    const nowMs = Date.now();
    const jobIds: string[] = [];
    normalized.forEach((input, index) => {
      const job: MockCalcJob = {
        id: nextCalcJobId(),
        tenantCode: auth.tenantCode,
        userId: auth.userId,
        input,
        createdAtMs: nowMs,
        queuedMs: 800 + index * 300,
        runningMs: 1200,
        status: 'QUEUED',
      };
      mockCalcJobs.push(job);
      jobIds.push(job.id);
    });
    return HttpResponse.json(ok({ jobIds }), { status: 202 });
  }),

  http.get('*/api/v1/calc-jobs/:jobId', ({ request, params }) => {
    const auth = authenticate(request, 'flightplan:read');
    if (!isActor(auth)) return auth;
    const jobId = String(params.jobId ?? '');
    if (!/^cj_[1-9][0-9]*$/.test(jobId)) {
      return validationError([{ field: 'jobId', message: '任务编号格式不正确' }]);
    }
    const job = mockCalcJobs.find(
      (item) => item.tenantCode === auth.tenantCode && item.id === jobId,
    );
    if (!job) return error(404, 'NOT_FOUND', '计算任务不存在或无权访问');
    return HttpResponse.json(ok(advanceMockCalcJob(job)));
  }),
];
