import { create } from 'zustand';
import { logout, refreshSession, setAccessToken, type MeResponse } from '@aerotally/api-client';

export type AuthStatus = 'loading' | 'anonymous' | 'authenticated';

interface AuthState {
  status: AuthStatus;
  me: MeResponse | null;
  signIn: (me: MeResponse) => void;
  markAnonymous: () => void;
}

export const useAuthStore = create<AuthState>((set) => ({
  status: 'loading',
  me: null,
  signIn: (me) => set({ status: 'authenticated', me }),
  markAnonymous: () => set({ status: 'anonymous', me: null }),
}));

export function applySession(accessToken: string, me: MeResponse): void {
  setAccessToken(accessToken);
  useAuthStore.getState().signIn(me);
}

export function clearSession(): void {
  setAccessToken(null);
  useAuthStore.getState().markAnonymous();
}

export async function restoreSession(): Promise<void> {
  try {
    const response = await refreshSession();
    applySession(response.data.accessToken, response.data.me);
  } catch {
    clearSession();
  }
}

export async function signOut(): Promise<void> {
  try {
    await logout();
  } catch {
    // The local session must still be cleared when the server session already expired.
  } finally {
    clearSession();
  }
}
