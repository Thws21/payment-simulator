import https from 'node:https';
import http from 'node:http';
import { readFile } from 'node:fs/promises';
import { randomBytes } from 'node:crypto';
import assert from 'node:assert/strict';
const root = new URL('../', import.meta.url);
const env = Object.fromEntries(
  (await readFile(new URL('.env', root), 'utf8'))
    .split(/\r?\n/)
    .filter((line) => line && !line.startsWith('#'))
    .map((line) => {
      const i = line.indexOf('=');
      return [line.slice(0, i), line.slice(i + 1)];
    })
);
const origin = new URL(process.argv[2] || `https://localhost:${env.V2_WEB_PORT || 8443}`);
const secure = origin.protocol === 'https:';
const configuredOrigins =
  (secure ? env.V2_WS_ALLOWED_ORIGINS : env.V2_HTTP_ALLOWED_ORIGINS) ||
  (secure ? 'https://localhost:8443,https://127.0.0.1:8443' : 'http://localhost:8084,http://127.0.0.1:8084');
const allowedOrigins = new Set(configuredOrigins.split(',').map((value) => value.trim()));
if (
  !['https:', 'http:'].includes(origin.protocol) ||
  !allowedOrigins.has(origin.origin) ||
  origin.pathname !== '/' ||
  origin.search ||
  origin.hash ||
  origin.username ||
  origin.password
)
  throw new Error('Verification requires a v2 origin explicitly configured in .env');
const transport = secure ? https : http;
const ca = secure ? await readFile(new URL('.runtime/tls/localhost.crt', root)) : undefined;
function assertSessionCookies(values = []) {
  const expected = secure ? 'ACQV2SESSION' : 'ACQV2HTTPSESSION';
  for (const value of values) {
    assert.ok(value.startsWith(expected + '='), 'Unexpected session cookie name');
    assert.ok(value.includes('HttpOnly'));
    assert.equal(value.includes('Secure'), secure);
  }
}
function browser() {
  return { cookies: new Map() };
}
function request(client, path, { method = 'GET', body, csrf } = {}) {
  return new Promise((resolve, reject) => {
    const headers = {
      Accept: 'application/json',
      'Accept-Language': 'en',
      Cookie: [...client.cookies].map(([k, v]) => k + '=' + v).join(';')
    };
    if (body !== undefined) headers['Content-Type'] = 'application/json';
    if (csrf) headers['X-CSRF-TOKEN'] = csrf;
    const req = transport.request(new URL(path, origin), { method, headers, ca, timeout: 10000 }, (res) => {
      try {
        assertSessionCookies(res.headers['set-cookie']);
      } catch (error) {
        res.resume();
        reject(error);
        return;
      }
      for (const cookie of res.headers['set-cookie'] || []) {
        const value = cookie.split(';')[0];
        const i = value.indexOf('=');
        client.cookies.set(value.slice(0, i), value.slice(i + 1));
      }
      let text = '';
      res.setEncoding('utf8');
      res.on('data', (chunk) => (text += chunk));
      res.on('end', () =>
        resolve({ status: res.statusCode, headers: res.headers, text, json: () => JSON.parse(text) })
      );
    });
    req.on('error', () => reject(new Error('V2 verification request failed')));
    req.on('timeout', () => req.destroy());
    req.end(body === undefined ? undefined : JSON.stringify(body));
  });
}
async function token(client) {
  return (await request(client, '/api/v1/auth/csrf')).json().data.token;
}
async function login(client, role) {
  const result = await request(client, '/api/v1/auth/login', {
    method: 'POST',
    csrf: await token(client),
    body: {
      username: env[role === 'ADMIN' ? 'V2_ADMIN_USERNAME' : 'V2_TESTER_USERNAME'],
      password:
        role === 'ADMIN'
          ? process.env.V2_VERIFY_ADMIN_PASSWORD || env.V2_ADMIN_PASSWORD
          : env.V2_TESTER_PASSWORD
    }
  });
  assert.equal(result.status, 200, 'Login failed');
  assert.equal(result.json().data.user.role, role);
  assert.ok(result.headers['set-cookie']?.length);
  assertSessionCookies(result.headers['set-cookie']);
}
async function websocket(client, originHeader) {
  return new Promise((resolve, reject) => {
    const req = transport.request(
      new URL('/ws', origin),
      {
        ca,
        timeout: 10000,
        headers: {
          Origin: originHeader,
          Connection: 'Upgrade',
          Upgrade: 'websocket',
          'Sec-WebSocket-Version': '13',
          'Sec-WebSocket-Key': randomBytes(16).toString('base64'),
          Cookie: [...client.cookies].map(([k, v]) => k + '=' + v).join(';')
        }
      },
      (res) => {
        res.resume();
        resolve(res.statusCode);
      }
    );
    req.on('upgrade', (res, socket) => {
      socket.destroy();
      resolve(res.statusCode);
    });
    req.on('error', () => reject(new Error('WebSocket verification failed')));
    req.on('timeout', () => req.destroy());
    req.end();
  });
}
const first = browser(),
  second = browser(),
  tester = browser();
try {
  assert.equal((await request(first, '/healthz')).status, 200);
  for (const path of [
    '/',
    '/login',
    '/pos',
    '/atm',
    '/transactions',
    '/admin/users',
    '/admin/terminals',
    '/admin/cards',
    '/admin/napas'
  ]) {
    const result = await request(first, path);
    assert.equal(result.status, 200);
    assert.ok(result.headers['content-type'].includes('text/html'));
  }
  assert.equal((await request(first, '/api/v1/auth/me')).status, 401);
  assert.equal((await request(first, '/internal/v1/napas-connection')).status, 404);
  await login(first, 'ADMIN');
  await login(second, 'ADMIN');
  await login(tester, 'TESTER');
  assert.equal((await request(first, '/api/v1/users')).status, 200);
  assert.equal((await request(tester, '/api/v1/users')).status, 403);
  assert.equal((await request(tester, '/api/v1/system/napas-connection')).status, 403);
  assert.equal((await request(first, '/api/v1/transactions')).status, 200);
  assert.equal((await request(tester, '/api/v1/transactions')).status, 200);
  const status = await request(first, '/api/v1/system/napas-connection');
  assert.equal(status.status, 200);
  assert.ok(status.json().data.runtimeId);
  assert.equal(await websocket(first, origin.origin), 101);
  assert.equal(await websocket(first, 'https://untrusted.invalid'), 403);
  assert.equal((await request(first, '/api/v1/auth/logout', { method: 'POST' })).status, 403);
  assert.equal(
    (await request(first, '/api/v1/auth/logout', { method: 'POST', csrf: await token(first) })).status,
    200
  );
  assert.equal((await request(first, '/api/v1/auth/me')).status, 401);
  assert.equal((await request(second, '/api/v1/auth/me')).status, 200);
  console.log(
    `PASS: ${secure ? 'HTTPS/Secure' : 'HTTP LAN/non-Secure'}, HttpOnly cookies, SPA routes, API isolation, independent sessions, CSRF, ADMIN/TESTER access, history and authenticated WebSocket/Origin. No financial commands or catalog mutations sent.`
  );
} finally {
  for (const client of [first, second, tester]) {
    try {
      await request(client, '/api/v1/auth/logout', { method: 'POST', csrf: await token(client) });
    } catch {}
  }
}
