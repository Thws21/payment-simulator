import test from 'node:test';
import assert from 'node:assert/strict';
import http from 'node:http';
import { execFile } from 'node:child_process';
import { promisify } from 'node:util';
import { fileURLToPath } from 'node:url';
import { mkdtemp, writeFile, mkdir, copyFile, rm } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';

const run = promisify(execFile);
const script = fileURLToPath(new URL('./napas-connection.ps1', import.meta.url));
const secret = 'synthetic-management-key-for-script-tests';
async function server(handler) {
  const instance = http.createServer(handler);
  await new Promise(resolve => instance.listen(0, '127.0.0.1', resolve));
  return { url: `http://127.0.0.1:${instance.address().port}`, close: () => new Promise(resolve => instance.close(resolve)) };
}
async function invoke(action, baseUri, key = secret) {
  const directory = await mkdtemp(join(tmpdir(), 'acq-napas-script-'));
  const envFile = join(directory, '.env');
  await writeFile(envFile, `V2_MANAGEMENT_SECRET=${key}\n`);
  try {
    const value = await run(process.env.PWSH_PATH || 'pwsh', ['-NoLogo', '-NoProfile', '-File', script, '-Action', action, '-BaseUri', baseUri, '-EnvFile', envFile],
      { env: { ...process.env, V2_MANAGEMENT_SECRET: 'stale-environment-key-that-must-not-be-used' }, timeout: 20000 });
    return { ...value, code: 0 };
  } catch (error) { return { stdout: error.stdout || '', stderr: error.stderr || '', code: error.code }; }
  finally { await rm(directory, { recursive: true, force: true }); }
}

test('reads project .env relative to script from backend directory in PowerShell 5.1 and 7', { timeout: 30000 }, async () => {
  const directory = await mkdtemp(join(tmpdir(), 'acq-napas-project-'));
  const copiedScript = join(directory, 'scripts', 'napas-connection.ps1');
  const key = 'synthetic-management-key-with-$#=characters';
  await mkdir(join(directory, 'scripts'));await mkdir(join(directory, 'backend'));
  await copyFile(script, copiedScript);
  await writeFile(join(directory, '.env'), `# local fixture\nV2_MANAGEMENT_SECRET='${key}'\n`);
  const calls = [];
  const api = await server((req, res) => { calls.push(req.headers['x-acq-management-key']);res.end(JSON.stringify({ data: { status: 'DISCONNECTED' } })); });
  try {
    for (const shell of ['powershell.exe', process.env.PWSH_PATH || 'pwsh']) {
      const result = await run(shell, ['-NoProfile', '-File', copiedScript, 'connect', '-BaseUri', api.url], { cwd: join(directory, 'backend'), env: { ...process.env, V2_MANAGEMENT_SECRET: '' }, timeout: 20000 });
      assert.ok(!`${result.stdout}${result.stderr}`.includes(key));
    }
    assert.deepEqual(calls, [key, key]);
  } finally { await api.close();await rm(directory, { recursive: true, force: true }); }
});
test('status/connect/disconnect use the same internal API and header without printing the secret', { timeout: 30000 }, async () => {
  const calls = [];
  const api = await server((req, res) => {
    calls.push([req.method, req.url, req.headers['x-acq-management-key']]);
    res.setHeader('Content-Type', 'application/json');
    res.end(JSON.stringify({ code: 'NAPAS_CONTROL_NO_CHANGE', data: { status: 'DISCONNECTED' } }));
  });
  try {
    for (const action of ['status', 'connect', 'disconnect']) {
      const result = await invoke(action, api.url);
      assert.equal(result.code, 0, result.stderr);
      assert.equal(JSON.parse(result.stdout).data.status, 'DISCONNECTED');
      assert.ok(!`${result.stdout}${result.stderr}`.includes(secret));
    }
    assert.deepEqual(calls, [
      ['GET', '/internal/v1/napas-connection', secret],
      ['POST', '/internal/v1/napas-connection/connect', secret],
      ['POST', '/internal/v1/napas-connection/disconnect', secret],
    ]);
  } finally { await api.close(); }
});
test('missing key and non-loopback URLs fail before sending a request', { timeout: 30000 }, async () => {
  let count = 0;
  const api = await server((req, res) => { count++; res.end('{}'); });
  try {
    assert.notEqual((await invoke('status', api.url, '')).code, 0);
    assert.notEqual((await invoke('status', 'http://example.invalid:18082')).code, 0);
    assert.equal(count, 0);
  } finally { await api.close(); }
});

test('missing file, missing key and duplicate keys fail without requests or secret output', { timeout: 30000 }, async () => {
  const directory = await mkdtemp(join(tmpdir(), 'acq-napas-invalid-env-'));
  const envFile = join(directory, '.env');let count = 0;
  const api = await server((req, res) => { count++;res.end('{}'); });
  try {
    for (const content of [null, '# no management key\n', `V2_MANAGEMENT_SECRET=${secret}\nV2_MANAGEMENT_SECRET=${secret}\n`]) {
      if (content !== null) await writeFile(envFile, content);
      let result;
      try { await run(process.env.PWSH_PATH || 'pwsh', ['-NoProfile', '-File', script, 'status', '-BaseUri', api.url, '-EnvFile', envFile], { timeout: 20000 }); }
      catch (error) { result = error; }
      assert.ok(result);assert.ok(!`${result.stdout}${result.stderr}`.includes(secret));
    }
    assert.equal(count, 0);
  } finally { await api.close();await rm(directory, { recursive: true, force: true }); }
});
test('HTTP errors and redirects cannot print or forward the management key', { timeout: 30000 }, async () => {
  let forwarded = 0;
  const target = await server((req, res) => { forwarded++; res.end('{}'); });
  const redirect = await server((req, res) => { res.writeHead(302, { Location: target.url }); res.end(secret); });
  const failed = await server((req, res) => { res.writeHead(500); res.end(secret); });
  try {
    for (const api of [redirect, failed]) {
      const result = await invoke('connect', api.url);
      assert.notEqual(result.code, 0);
      assert.ok(!`${result.stdout}${result.stderr}`.includes(secret));
    }
    assert.equal(forwarded, 0);
  } finally { await redirect.close(); await failed.close(); await target.close(); }
});
