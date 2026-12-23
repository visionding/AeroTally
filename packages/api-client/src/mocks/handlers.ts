import { http, HttpResponse } from 'msw';
import demoData from '../../../../fixtures/auth/demo-accounts.json';
import type {
  AuthSession,
  AuthSessionResult,
  ErrorResponse,
  LoginRequest,
  LoginResult,
  MeResponse,
  MeResult,
  MessageResult,
  SelectTenantRequest,
  TenantOption,
  TenantRef,
  UserSummary,
} from '../generated/model';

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

let refreshAccount: DemoAccount | null = null;
let refreshMembershipId: string | null = null;

function ok<T>(data: T): { code: string; message: string; data: T; traceId: string } {
  return { code: 'OK', message: 'success', data, traceId: TRACE_ID };
}

function error(status: number, code: string, message: string) {
  const body: ErrorResponse = { code, message, details: [], traceId: TRACE_ID };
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
    refreshAccount = null;
    refreshMembershipId = null;
    return HttpResponse.json<MessageResult>(ok({ message: '已退出登录' }));
  }),

  http.get('*/api/v1/me', ({ request }) => {
    const found = findByAccessToken(bearer(request));
    if (!found) {
      return error(401, 'UNAUTHORIZED', '未认证或登录已失效');
    }
    return HttpResponse.json<MeResult>(ok(meFor(found.account, found.membership)));
  }),
];
