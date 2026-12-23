import type { ErrorResponse, FieldIssue } from '@aerotally/api-client';

export interface ParsedApiError {
  status?: number;
  code?: string;
  message: string;
  details: FieldIssue[];
  retryAfterSeconds?: number;
}

interface AxiosLikeError {
  response?: {
    status?: number;
    data?: Partial<ErrorResponse>;
    headers?: Record<string, string | number | undefined>;
  };
}

export function extractApiError(error: unknown, fallback = '请求失败，请稍后重试'): ParsedApiError {
  if (typeof error === 'object' && error !== null && 'response' in error) {
    const response = (error as AxiosLikeError).response;
    const data = response?.data;
    const retryAfterRaw = response?.headers?.['retry-after'];
    const retryAfter = retryAfterRaw != null ? Number(retryAfterRaw) : undefined;
    const details = Array.isArray(data?.details) ? data.details : [];
    const bodyMessage = typeof data?.message === 'string' ? data.message : undefined;
    const detailMessage = details[0]?.message;
    const message =
      bodyMessage && bodyMessage !== '请求参数校验失败'
        ? bodyMessage
        : detailMessage || bodyMessage || fallback;
    return {
      status: response?.status,
      code: typeof data?.code === 'string' ? data.code : undefined,
      message,
      details,
      ...(retryAfter != null && Number.isFinite(retryAfter) ? { retryAfterSeconds: retryAfter } : {}),
    };
  }
  if (error instanceof Error && error.message) {
    return { message: error.message, details: [] };
  }
  return { message: fallback, details: [] };
}

export function resolveApiError(error: unknown, fallback = '请求失败，请稍后重试'): string {
  return extractApiError(error, fallback).message;
}
