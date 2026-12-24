import { z } from 'zod';
import { ApiKeyScope, WebhookEvent } from '@aerotally/api-client';

export const API_KEY_SCOPE_OPTIONS: ReadonlyArray<{
  value: ApiKeyScope;
  label: string;
  description: string;
}> = [
  { value: 'flightplan:read', label: '读取飞行计划', description: '查询计划列表、详情与版本' },
  { value: 'flightplan:create', label: '创建飞行计划', description: '新建并计算、预览飞行计划' },
  { value: 'flightplan:update', label: '修改飞行计划', description: '编辑草稿、重算计划' },
  { value: 'flightplan:delete', label: '删除 / 归档计划', description: '删除草稿或归档已计算计划' },
  { value: 'flightplan:export', label: '导出 OFP', description: '导出飞行计划 OFP（HTML/PDF）' },
  { value: 'fleet:read', label: '读取机队', description: '查询机队与机型性能' },
  { value: 'fleet:write', label: '管理机队', description: '新增、编辑与停用机号' },
  { value: 'navdata:read', label: '读取基础数据', description: '查询机场、航路、航路点与 AIRAC' },
];

export const WEBHOOK_EVENT_OPTIONS: ReadonlyArray<{
  value: WebhookEvent;
  label: string;
  description: string;
}> = [
  {
    value: 'at-plan-calculated',
    label: 'at-plan-calculated',
    description: '飞行计划计算或重算版本生成后推送',
  },
  {
    value: 'at-calc-finished',
    label: 'at-calc-finished',
    description: '批量计算任务完成时推送（预留）',
  },
];

const SCOPE_VALUES = API_KEY_SCOPE_OPTIONS.map((option) => option.value) as [
  ApiKeyScope,
  ...ApiKeyScope[],
];
const EVENT_VALUES = WEBHOOK_EVENT_OPTIONS.map((option) => option.value) as [
  WebhookEvent,
  ...WebhookEvent[],
];

export function isAllowedPublicWebhookUrl(raw: string): boolean {
  let parsed: URL;
  try {
    parsed = new URL(raw.trim());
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
    host === '0.0.0.0' ||
    host === '::1' ||
    host === '[::1]' ||
    /^127\./.test(host) ||
    /^10\./.test(host) ||
    /^192\.168\./.test(host) ||
    /^169\.254\./.test(host) ||
    /^172\.(1[6-9]|2\d|3[01])\./.test(host)
  ) {
    return false;
  }
  return true;
}

export const createApiKeySchema = z.object({
  name: z
    .string()
    .trim()
    .min(1, '请输入名称')
    .max(50, '名称不能超过 50 个字符'),
  scopes: z
    .array(z.enum(SCOPE_VALUES))
    .min(1, '至少选择一个权限范围')
    .max(8, '权限范围不能超过 8 个'),
  expiresAt: z.string().trim(),
});

export type CreateApiKeyFormValues = z.infer<typeof createApiKeySchema>;

export const defaultCreateApiKeyValues: CreateApiKeyFormValues = {
  name: '',
  scopes: ['flightplan:read'],
  expiresAt: '',
};

export function createWebhookSchema() {
  return z.object({
    url: z
      .string()
      .trim()
      .min(1, '请输入 Webhook URL')
      .max(500, 'URL 不能超过 500 个字符')
      .refine(isAllowedPublicWebhookUrl, '请输入公网 http(s) URL，不支持内网或本机地址'),
    events: z
      .array(z.enum(EVENT_VALUES))
      .min(1, '至少订阅一个事件'),
  });
}

export const createWebhookSchemaValidator = createWebhookSchema();
export const updateWebhookSchemaValidator = createWebhookSchema();

export type WebhookFormValues = z.infer<typeof createWebhookSchemaValidator>;

export const defaultWebhookValues: WebhookFormValues = {
  url: '',
  events: ['at-plan-calculated'],
};
