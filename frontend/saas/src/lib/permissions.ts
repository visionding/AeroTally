import { useAuthStore } from '@/store/auth';

export function usePermission(permission: string): boolean {
  return useAuthStore((state) => Boolean(state.me?.permissions?.includes(permission)));
}
