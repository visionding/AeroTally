import { describe, expect, it } from 'vitest';
import { loginSchema } from './login-schema';

describe('loginSchema', () => {
  it('accepts a valid email, password and optional tenant code', () => {
    const result = loginSchema.safeParse({
      email: ' multi@demo.aero ',
      password: 'Demo@1234',
      tenantCode: ' demo ',
    });
    expect(result.success).toBe(true);
  });

  it('rejects an invalid email and blank password', () => {
    const result = loginSchema.safeParse({ email: 'not-an-email', password: '', tenantCode: '' });
    expect(result.success).toBe(false);
    if (!result.success) {
      const fields = result.error.flatten().fieldErrors;
      expect(fields.email?.[0]).toBe('邮箱格式不正确');
      expect(fields.password?.[0]).toBe('请输入密码');
    }
  });

  it('rejects tenant codes longer than 32 characters', () => {
    const result = loginSchema.safeParse({
      email: 'admin@demo.aero',
      password: 'Demo@1234',
      tenantCode: 'x'.repeat(33),
    });
    expect(result.success).toBe(false);
  });
});
