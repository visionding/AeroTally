import { describe, expect, it } from 'vitest';
import {
  createApiKeySchema,
  createWebhookSchemaValidator,
  isAllowedPublicWebhookUrl,
  WEBHOOK_EVENT_OPTIONS,
} from './developer-schema';

describe('developer-schema', () => {
  it('validates API key input', () => {
    expect(
      createApiKeySchema.safeParse({ name: '签派集成', scopes: ['flightplan:read'], expiresAt: '' })
        .success,
    ).toBe(true);
    expect(createApiKeySchema.safeParse({ name: '', scopes: ['flightplan:read'], expiresAt: '' }).success).toBe(
      false,
    );
    expect(createApiKeySchema.safeParse({ name: 'A', scopes: [], expiresAt: '' }).success).toBe(false);
    expect(
      createApiKeySchema.safeParse({ name: 'x'.repeat(51), scopes: ['fleet:read'], expiresAt: '' }).success,
    ).toBe(false);
  });

  it('validates webhook input and blocks internal destinations', () => {
    expect(
      createWebhookSchemaValidator.safeParse({
        url: 'https://hooks.example.com/aerotally',
        events: ['at-plan-calculated'],
      }).success,
    ).toBe(true);
    expect(
      createWebhookSchemaValidator.safeParse({
        url: 'https://hooks.example.com/aerotally',
        events: [],
      }).success,
    ).toBe(false);
    expect(WEBHOOK_EVENT_OPTIONS.map((item) => item.value)).toEqual([
      'at-plan-calculated',
      'at-calc-finished',
    ]);
  });

  it('rejects private, loopback and credential-bearing webhook URLs', () => {
    expect(isAllowedPublicWebhookUrl('https://hooks.example.com/ok')).toBe(true);
    expect(isAllowedPublicWebhookUrl('http://example.com/hook')).toBe(true);
    expect(isAllowedPublicWebhookUrl('ftp://example.com/hook')).toBe(false);
    expect(isAllowedPublicWebhookUrl('http://localhost:8080/hook')).toBe(false);
    expect(isAllowedPublicWebhookUrl('http://127.0.0.1/hook')).toBe(false);
    expect(isAllowedPublicWebhookUrl('http://10.0.0.5/hook')).toBe(false);
    expect(isAllowedPublicWebhookUrl('http://192.168.1.10/hook')).toBe(false);
    expect(isAllowedPublicWebhookUrl('http://172.16.0.1/hook')).toBe(false);
    expect(isAllowedPublicWebhookUrl('http://169.254.169.254/latest')).toBe(false);
    expect(isAllowedPublicWebhookUrl('https://user:pass@example.com/hook')).toBe(false);
    expect(isAllowedPublicWebhookUrl('https://service.internal/hook')).toBe(false);
    expect(isAllowedPublicWebhookUrl('not a url')).toBe(false);
  });
});
