import type { ErrorResponse } from '@aerotally/api-client';

export function resolveApiError(error: unknown, fallback = '请求失败，请稍后重试'): string {
  if (typeof error === 'object' && error !== null && 'response' in error) {
    const response = (error as { response?: { data?: Partial<ErrorResponse> } }).response;
    if (response?.data?.message) {
      return response.data.message;
    }
  }
  if (error instanceof Error && error.message) {
    return error.message;
  }
  return fallback;
}
