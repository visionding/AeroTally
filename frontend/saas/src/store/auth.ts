import { create } from 'zustand';
import { logout, refreshSession, setAccessToken, type MeResponse } from '@aerotally/api-client';

export type AuthStatus = 'loading' | 'anonymous' | 'authenticated';

export interface SessionInput {
  accessToken: string;
  me: MeResponse;
}

export interface AuthState {
  status: AuthStatus;
  me: MeResponse | null;
  setSession: (session: SessionInput) => void;
  markAnonymous: () => void;
  restore: () => Promise<void>;
  signOut: () => Promise<void>;
}

let restorePromise: Promise<void> | null = null;

export const useAuthStore = create<AuthState>()((set) => ({
  status: 'loading',
  me: null,

  setSession: (session) => {
    setAccessToken(session.accessToken);
    set({ status: 'authenticated', me: session.me });
  },

  markAnonymous: () => {
    setAccessToken(null);
    set({ status: 'anonymous', me: null });
  },

  restore: () => {
    if (!restorePromise) {
      restorePromise = refreshSession()
        .then((result) => {
          const session = result.data;
          if (session?.accessToken && session.me) {
            useAuthStore.getState().setSession(session);
            return;
          }
          useAuthStore.getState().markAnonymous();
        })
        .catch(() => {
          useAuthStore.getState().markAnonymous();
        })
        .finally(() => {
          restorePromise = null;
        });
      return restorePromise;
    }
    return restorePromise;
  },

  signOut: async () => {
    try {
      await logout();
    } catch {
      // 登出接口失败时仍需清理本地会话
    } finally {
      useAuthStore.getState().markAnonymous();
    }
  },
}));
