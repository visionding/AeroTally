import axios, { type AxiosRequestConfig } from 'axios';

let accessToken: string | null = null;

const PUBLIC_AUTH_PATHS = [
  '/api/v1/auth/login',
  '/api/v1/auth/refresh',
  '/api/v1/auth/select-tenant',
  '/api/v1/auth/sso',
];

export function setAccessToken(token: string | null): void {
  accessToken = token;
}

export function getAccessToken(): string | null {
  return accessToken;
}

const fallbackBaseUrl = import.meta.env?.VITE_API_BASE_URL || 'http://localhost:8080';

export const apiHttp = axios.create({
  baseURL: fallbackBaseUrl,
  withCredentials: true,
  headers: { 'Content-Type': 'application/json' },
});

apiHttp.interceptors.request.use((config) => {
  const url = config.url ?? '';
  const isPublicAuth = PUBLIC_AUTH_PATHS.some((path) => url.startsWith(path));
  if (accessToken && !isPublicAuth) {
    config.headers.Authorization = `Bearer ${accessToken}`;
  }
  return config;
});

export const customInstance = async <T>(
  config: AxiosRequestConfig,
  options?: AxiosRequestConfig,
): Promise<T> => {
  const response = await apiHttp.request<T>({ ...config, ...options });
  return response.data;
};
