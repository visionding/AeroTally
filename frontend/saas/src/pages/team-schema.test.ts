import { describe, expect, it } from 'vitest';
import { acceptInvitationSchema } from './team-schema';

describe('acceptInvitationSchema', () => {
  it('accepts a password with letters and digits and a matching confirmation', () => {
    const result = acceptInvitationSchema.safeParse({
      password: 'StrongPass1',
      confirmPassword: 'StrongPass1',
    });
    expect(result.success).toBe(true);
  });

  it('rejects weak passwords and mismatched confirmation', () => {
    const weak = acceptInvitationSchema.safeParse({
      password: 'onlyletters',
      confirmPassword: 'onlyletters',
    });
    expect(weak.success).toBe(false);

    const mismatch = acceptInvitationSchema.safeParse({
      password: 'StrongPass1',
      confirmPassword: 'StrongPass2',
    });
    expect(mismatch.success).toBe(false);
    if (!mismatch.success) {
      expect(mismatch.error.issues[0]?.path).toEqual(['confirmPassword']);
    }
  });
});
