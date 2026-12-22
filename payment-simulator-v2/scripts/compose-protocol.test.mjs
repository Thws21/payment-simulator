import { test } from 'node:test';
import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';
const root = fileURLToPath(new URL('../', import.meta.url));
function config(http = false) {
  const args = [
    'compose',
    '--project-name',
    'acq-v2',
    '--env-file',
    root + '.env.example',
    '-f',
    root + 'infra/compose.v2.yaml'
  ];
  if (http) args.push('-f', root + 'infra/compose.http.yaml');
  args.push('config', '--format', 'json');
  const result = spawnSync('docker', args, {
    encoding: 'utf8',
    env: {
      ...process.env,
      V2_DB_PASSWORD: 'test-db-only',
      V2_CARD_KEY: 'test-key-only',
      V2_MANAGEMENT_SECRET: 'test-management-only',
      V2_ADMIN_PASSWORD: 'TestAdmin!1',
      V2_TESTER_PASSWORD: 'TestTester!1',
      V2_WEB_BIND: '127.0.0.1',
      V2_WEB_PORT: '8443',
      V2_WS_ALLOWED_ORIGINS: 'https://localhost:8443',
      V2_HTTP_BIND: '0.0.0.0',
      V2_HTTP_PORT: '8084',
      V2_HTTP_ALLOWED_ORIGINS: 'http://localhost:8084,http://10.0.0.10:8084'
    }
  });
  assert.equal(result.status, 0, result.stderr);
  return JSON.parse(result.stdout);
}
test('HTTP replaces HTTPS ports, TLS mount and healthcheck while retaining the isolated database', () => {
  const https = config(),
    http = config(true);
  assert.equal(https.services.frontend.ports[0].target, 443);
  assert.equal(https.services.backend.environment.V2_COOKIE_SECURE, 'true');
  assert.equal(http.services.frontend.ports.length, 1);
  const port = http.services.frontend.ports[0];
  assert.equal(port.target, 80);
  assert.equal(String(port.published), '8084');
  assert.equal(port.host_ip, '0.0.0.0');
  assert.equal(http.services.backend.environment.V2_COOKIE_SECURE, 'false');
  assert.equal(http.services.backend.environment.SERVER_SERVLET_SESSION_COOKIE_NAME, 'ACQV2HTTPSESSION');
  assert.equal(
    http.services.backend.environment.V2_WS_ALLOWED_ORIGINS,
    'http://localhost:8084,http://10.0.0.10:8084'
  );
  assert.ok(!http.services.frontend.volumes.some((v) => v.target === '/etc/nginx/tls'));
  assert.ok(http.services.frontend.healthcheck.test.join(' ').includes('http://127.0.0.1/healthz'));
  assert.equal(http.volumes.postgres_data.name, https.volumes.postgres_data.name);
  assert.equal(http.volumes.postgres_data.name, 'acq-v2_postgres_data');
  assert.deepEqual(http.services.postgres, https.services.postgres);
  assert.deepEqual(http.services.backend.ports, https.services.backend.ports);
});
