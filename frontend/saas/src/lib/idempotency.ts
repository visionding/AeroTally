export function newIdempotencyKey(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID();
  }
  return `idem-${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 10)}`;
}

export function idempotencyHeaders(key: string): Record<string, string> {
  return {
    'Content-Type': 'application/json',
    'Idempotency-Key': key,
  };
}
