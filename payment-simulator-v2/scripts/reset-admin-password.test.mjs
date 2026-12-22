import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createServer } from 'node:http';
import { mkdtemp, writeFile, rm } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join, resolve } from 'node:path';
import { spawn } from 'node:child_process';
const secret = 'synthetic-management-secret-for-tests';
const password = 'Recovery$!#=123';
function invoke(file, url) {
  return new Promise((resolveResult) => {
    const child = spawn('powershell.exe', [
      '-NoProfile',
      '-File',
      resolve('scripts/reset-admin-password.ps1'),
      '-EnvFile',
      file,
      '-BaseUri',
      url
    ]);
    let output = '';
    child.stdout.on('data', (d) => (output += d));
    child.stderr.on('data', (d) => (output += d));
    child.on('close', (code) => resolveResult({ code, output }));
  });
}
test(
  'recovery reads env without shell expansion, sends only loopback and never prints secrets',
  { timeout: 30000 },
  async () => {
    const dir = await mkdtemp(join(tmpdir(), 'acq-admin-reset-'));
    const file = join(dir, '.env');
    await writeFile(file, `V2_MANAGEMENT_SECRET=${secret}\nV2_ADMIN_PASSWORD=${password}\n`);
    let received;
    const server = createServer(async (req, res) => {
      let body = '';
      for await (const chunk of req) body += chunk;
      received = { url: req.url, key: req.headers['x-acq-management-key'], body: JSON.parse(body) };
      res.end(JSON.stringify({ code: 'ADMIN_PASSWORD_RECOVERED' }));
    });
    await new Promise((r) => server.listen(0, '127.0.0.1', r));
    const url = `http://127.0.0.1:${server.address().port}`;
    try {
      const result = await invoke(file, url);
      assert.equal(result.code, 0, result.output);
      assert.deepEqual(received, {
        url: '/internal/v1/admin-password/recover',
        key: secret,
        body: { password }
      });
      assert.ok(!result.output.includes(password));
      assert.ok(!result.output.includes(secret));
      assert.notEqual((await invoke(file, 'http://example.invalid:18082')).code, 0);
    } finally {
      server.closeAllConnections();
      await new Promise((r) => server.close(r));
      await rm(dir, { recursive: true, force: true });
    }
  }
);
test('redirects and errors do not print or forward credentials', { timeout: 30000 }, async () => {
  const dir = await mkdtemp(join(tmpdir(), 'acq-admin-reset-'));
  const file = join(dir, '.env');
  await writeFile(file, `V2_MANAGEMENT_SECRET=${secret}\nV2_ADMIN_PASSWORD=${password}\n`);
  let forwarded = 0;
  const target = createServer((req, res) => {
    forwarded++;
    res.end('{}');
  });
  await new Promise((r) => target.listen(0, '127.0.0.1', r));
  const server = createServer((req, res) => {
    res.writeHead(302, { Location: `http://127.0.0.1:${target.address().port}` });
    res.end(password + secret);
  });
  await new Promise((r) => server.listen(0, '127.0.0.1', r));
  try {
    const result = await invoke(file, `http://127.0.0.1:${server.address().port}`);
    assert.notEqual(result.code, 0);
    assert.equal(forwarded, 0);
    assert.ok(!result.output.includes(password));
    assert.ok(!result.output.includes(secret));
  } finally {
    for (const instance of [server, target]) {
      instance.closeAllConnections();
      await new Promise((r) => instance.close(r));
    }
    await rm(dir, { recursive: true, force: true });
  }
});
