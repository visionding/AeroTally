import { afterEach, describe, expect, it } from 'vitest';
import { getAccessToken } from '@aerotally/api-client';
import type { MeResponse } from '@aerotally/api-client';
import { applySession, clearSession, useAuthStore } from './auth';
import { resolveApiError } from '@/lib/api-error';

const me: MeResponse = {
  user: {
    id: 'usr_admin',
    email: 'admin@aerotally.dev',
    displayName: '平台管理员',
    platformAdmin: true,
  },
  roles: ['PLATFORM_ADMIN'],
  permissions: ['platform:manage'],
};

afterEach(() => {
  clearSession();
});

describe('admin auth session', () => {
  it('applies an access token together with the current user', () => {
    applySession('access-token-1', me);
    expect(getAccessToken()).toBe('access-token-1');
    expect(useAuthStore.getState().status).toBe('authenticated');
    expect(useAuthStore.getState().me?.user.email).toBe('admin@aerotally.dev');
  });

  it('clears the in-memory token and marks the session anonymous', () => {
    applySession('access-token-2', me);
    clearSession();
    expect(getAccessToken()).toBeNull();
    expect(useAuthStore.getState().status).toBe('anonymous');
    expect(useAuthStore.getState().me).toBeNull();
  });
});

describe('resolveApiError', () => {
  it('prefers the backend error message from an axios-like error response', () => {
    const error = {
      response: { data: { code: 'ACCOUNT_LOCKED', message: '账号已锁定，请 12 分钟后再试' } },
    };
    expect(resolveApiError(error)).toBe('账号已锁定，请 12 分钟后再试');
  });

  it('falls back to the thrown error message, then the provided fallback', () => {
    expect(resolveApiError(new Error('网络异常'), '登录失败')).toBe('网络异常');
    expect(resolveApiError(undefined, '登录失败')).toBe('登录失败');
  });
});
