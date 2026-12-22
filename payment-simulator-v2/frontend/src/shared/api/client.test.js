import { beforeEach, it, expect, vi } from 'vitest';
import { apiRequest, resetApiSession, setApiLanguage, onSessionExpired } from './client.js';
const response = (status, data) => ({ ok: status < 400, status, json: async () => data });
beforeEach(() => {
  resetApiSession();
  setApiLanguage('vi');
});
it('keeps CSRF only in memory and sends credentials and current language for mutations', async () => {
  vi.stubGlobal(
    'fetch',
    vi.fn(async (url) =>
      response(
        200,
        url.endsWith('/csrf') ? { data: { token: 'secret-token' } } : { code: 'SAVED', data: null }
      )
    )
  );
  setApiLanguage('en');
  await apiRequest('/users/id', { method: 'PATCH', body: { displayName: 'Name' } });
  const [url, options] = fetch.mock.calls[1];
  expect(url).toBe('/api/v1/users/id');
  expect(options.headers['X-CSRF-TOKEN']).toBe('secret-token');
  expect(options.headers['Accept-Language']).toBe('en');
  expect(options.cache).toBe('no-store');
  expect(options.credentials).toBe('include');
  expect(localStorage.length).toBe(0);
});
it('never retries a mutation on CSRF failure and fetches a fresh token only on a new user request', async () => {
  vi.stubGlobal(
    'fetch',
    vi.fn(async (url) =>
      response(
        url.endsWith('/csrf') ? 200 : 403,
        url.endsWith('/csrf') ? { data: { token: 'token' } } : { code: 'CSRF_INVALID' }
      )
    )
  );
  await expect(apiRequest('/users', { method: 'POST', body: {} })).rejects.toMatchObject({
    code: 'CSRF_INVALID'
  });
  expect(fetch.mock.calls.length).toBe(2);
  await expect(apiRequest('/users', { method: 'POST', body: {} })).rejects.toMatchObject({
    code: 'CSRF_INVALID'
  });
  expect(fetch.mock.calls.length).toBe(4);
});
it('invalidates an expired session but not LOGIN_FAILED, and rejects external URLs', async () => {
  const expired = vi.fn();
  const off = onSessionExpired(expired);
  vi.stubGlobal(
    'fetch',
    vi.fn(async (url) =>
      response(
        url.endsWith('/csrf') ? 200 : 401,
        url.endsWith('/csrf')
          ? { data: { token: 'token' } }
          : { code: url.endsWith('/login') ? 'LOGIN_FAILED' : 'AUTHENTICATION_REQUIRED' }
      )
    )
  );
  try {
    await expect(apiRequest('/auth/login', { method: 'POST', body: {} })).rejects.toMatchObject({
      code: 'LOGIN_FAILED'
    });
    expect(expired).not.toHaveBeenCalled();
    await expect(apiRequest('/users')).rejects.toMatchObject({ code: 'AUTHENTICATION_REQUIRED' });
    expect(expired).toHaveBeenCalledOnce();
    await expect(apiRequest('https://external.invalid')).rejects.toMatchObject({ code: 'INVALID_REQUEST' });
  } finally {
    off();
  }
});
it('bounds an unresponsive HTTP request without retrying it', async () => {
  vi.stubGlobal(
    'fetch',
    vi.fn(() => new Promise(() => {}))
  );
  await expect(apiRequest('/transactions', { timeoutMs: 20 })).rejects.toMatchObject({
    code: 'REQUEST_TIMEOUT'
  });
  expect(fetch).toHaveBeenCalledOnce();
}, 1000);
it('allows a manual retry to obtain a new CSRF token after the preflight timed out', async () => {
  let tokens = 0;
  vi.stubGlobal(
    'fetch',
    vi.fn(async (url) => {
      if (url.endsWith('/csrf')) {
        if (++tokens === 1) return new Promise(() => {});
        return response(200, { data: { token: 'fresh' } });
      }
      return response(200, { code: 'ACCEPTED', data: { transactionId: 'tx' } });
    })
  );
  await expect(
    apiRequest('/transactions', { method: 'POST', body: {}, timeoutMs: 20 })
  ).rejects.toMatchObject({ code: 'REQUEST_TIMEOUT' });
  expect((await apiRequest('/transactions', { method: 'POST', body: {}, timeoutMs: 100 })).code).toBe(
    'ACCEPTED'
  );
  expect(fetch.mock.calls.filter(([url]) => url.endsWith('/transactions'))).toHaveLength(1);
});
