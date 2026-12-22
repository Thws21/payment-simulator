import { test } from 'node:test';
import assert from 'node:assert/strict';
import { mkdtemp, mkdir, copyFile, readFile, rm } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { spawnSync } from 'node:child_process';
test('configuration initialization is separate, generates distinct secrets and never overwrites existing config', async () => {
  const root = await mkdtemp(join(tmpdir(), 'acq-v2-config-test-'));
  try {
    await mkdir(join(root, 'scripts'));
    await copyFile(new URL('./start-app.ps1', import.meta.url), join(root, 'scripts/start-app.ps1'));
    await mkdir(join(root, '.runtime/tls'), { recursive: true });
    const { writeFile } = await import('node:fs/promises');
    await writeFile(join(root, '.runtime/tls/localhost.crt'), 'test certificate');
    await writeFile(join(root, '.runtime/tls/localhost.key'), 'test key');
    const run = () =>
      spawnSync(
        'pwsh',
        ['-NoProfile', '-File', join(root, 'scripts/start-app.ps1'), '-Initialize', '-ConfigureOnly'],
        { encoding: 'utf8' }
      );
    const first = run();
    assert.equal(first.status, 0, first.stderr);
    const text = await readFile(join(root, '.env'), 'utf8');
    const values = Object.fromEntries(
      text
        .trim()
        .split(/\r?\n/)
        .map((line) => {
          const i = line.indexOf('=');
          return [line.slice(0, i), line.slice(i + 1)];
        })
    );
    assert.equal(values.V2_NAPAS_AUTO_CONNECT, 'false');
    assert.equal(values.V2_NAPAS_HOST, '');
    assert.equal(Buffer.from(values.V2_CARD_KEY, 'base64').length, 32);
    assert.match(values.V2_ADMIN_PASSWORD, /^[!-~]{8,128}$/);
    assert.notEqual(values.V2_ADMIN_PASSWORD, values.V2_TESTER_PASSWORD);
    assert.ok(!first.stdout.includes(values.V2_ADMIN_PASSWORD));
    assert.ok(!first.stdout.includes(values.V2_CARD_KEY));
    assert.equal(run().status, 0);
    assert.equal(await readFile(join(root, '.env'), 'utf8'), text);
  } finally {
    await rm(root, { recursive: true, force: true });
  }
});
test('HTTP configuration does not require or generate TLS certificates', async () => {
  const root = await mkdtemp(join(tmpdir(), 'acq-v2-http-config-test-'));
  try {
    await mkdir(join(root, 'scripts'));
    await copyFile(new URL('./start-app.ps1', import.meta.url), join(root, 'scripts/start-app.ps1'));
    const result = spawnSync(
      'pwsh',
      [
        '-NoProfile',
        '-File',
        join(root, 'scripts/start-app.ps1'),
        '-Initialize',
        '-ConfigureOnly',
        '-Protocol',
        'http'
      ],
      { encoding: 'utf8' }
    );
    assert.equal(result.status, 0, result.stderr);
    const text = await readFile(join(root, '.env'), 'utf8');
    assert.ok(text.includes('V2_HTTP_PORT=8084'));
    assert.ok(text.includes('V2_WEB_PORT=8443'));
    await assert.rejects(readFile(join(root, '.runtime/tls/localhost.key')), { code: 'ENOENT' });
  } finally {
    await rm(root, { recursive: true, force: true });
  }
});
