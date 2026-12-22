import { it, expect } from 'vitest';
import { createIdempotencyKey } from './createIdempotencyKey.js';

it('generates a UUID v4 with secure random bytes when randomUUID is unavailable on HTTP LAN', () => {
  const provider = {
    getRandomValues(bytes) {
      bytes.fill(255);
      return bytes;
    }
  };
  expect(createIdempotencyKey(provider)).toBe('ffffffff-ffff-4fff-bfff-ffffffffffff');
});
it('uses the native UUID generator in secure contexts', () => {
  expect(createIdempotencyKey({ randomUUID: () => '11111111-1111-4111-8111-111111111111' })).toBe(
    '11111111-1111-4111-8111-111111111111'
  );
});
it('fails rather than using weak randomness if no cryptographic generator exists', () => {
  expect(() => createIdempotencyKey({})).toThrow('CRYPTO_UNAVAILABLE');
});
