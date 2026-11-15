import test from 'node:test';
import assert from 'node:assert/strict';
import { mkdtemp, mkdir, readFile, writeFile, rm, access } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join, resolve } from 'node:path';
import { execFile } from 'node:child_process';
import { promisify } from 'node:util';
import { createHash } from 'node:crypto';

const exec = promisify(execFile);
const root = resolve(new URL('..', import.meta.url).pathname);
const script = join(root, 'scripts/notice-delivery-archive.mjs');
const sha = (value) => createHash('sha256').update(value).digest('hex');

async function run(args) {
  return exec(process.execPath, [script, ...args], { cwd: root });
}

test('archive and restore are repeatable and preserve notification sentinel', async () => {
  const base = await mkdtemp(join(tmpdir(), 'bixi-a4-archive-'));
  const input = join(base, 'input');
  const archive = join(base, 'archive');
  const restore = join(base, 'restore');
  await mkdir(input);
  await writeFile(join(input, 'ledger.json'), JSON.stringify([{ eventId: 'evt-1', state: 'UNKNOWN', attemptCount: 1 }]));
  await writeFile(join(input, 'transitions.json'), JSON.stringify([{ eventId: 'evt-1', fromState: 'PENDING', toState: 'UNKNOWN' }]));
  await writeFile(join(input, 'notification-sentinel.json'), JSON.stringify({
    table: 'sys_notice/sys_user_notice', rows: 2, sha256: sha('legacy-notices')
  }));
  const first = await run(['--input', input, '--output', archive]);
  assert.match(first.stdout, /"status": "passed"/);
  const archiveRepeat = await run(['--input', input, '--output', archive]);
  assert.match(archiveRepeat.stdout, /"status": "passed"/);
  const second = await run(['--input', archive, '--output', restore, '--restore']);
  assert.match(second.stdout, /"status": "passed"/);
  const repeat = await run(['--input', archive, '--output', restore, '--restore']);
  assert.match(repeat.stdout, /idempotent/);
  assert.equal(JSON.parse(await readFile(join(restore, 'notification-sentinel.json'))).sha256, sha('legacy-notices'));
  await rm(base, { recursive: true, force: true });
});

test('archive rejects sensitive fields and restore rejects conflicting data', async () => {
  const base = await mkdtemp(join(tmpdir(), 'bixi-a4-archive-fail-'));
  const input = join(base, 'input');
  const archive = join(base, 'archive');
  const restore = join(base, 'restore');
  await mkdir(input);
  await writeFile(join(input, 'ledger.json'), JSON.stringify([{ eventId: 'evt-1', payload: 'secret body' }]));
  await writeFile(join(input, 'transitions.json'), '[]');
  await writeFile(join(input, 'notification-sentinel.json'), JSON.stringify({ sha256: sha('legacy') }));
  await assert.rejects(run(['--input', input, '--output', archive]), /failed|forbidden field/);
  await writeFile(join(input, 'ledger.json'), JSON.stringify([{ eventId: 'evt-1', state: 'SENT' }]));
  await run(['--input', input, '--output', archive]);
  await mkdir(restore);
  await writeFile(join(restore, 'ledger.json'), '[]');
  await assert.rejects(run(['--input', archive, '--output', restore, '--restore']), /failed|restore conflict/);
  await rm(base, { recursive: true, force: true });
});

test('archive rejects nested sensitive fields before writing output', async () => {
  const base = await mkdtemp(join(tmpdir(), 'bixi-a4-archive-nested-'));
  const input = join(base, 'input');
  const archive = join(base, 'archive');
  await mkdir(input);
  await writeFile(join(input, 'ledger.json'), JSON.stringify([{ eventId: 'evt-1', metadata: { body: 'secret' } }]));
  await writeFile(join(input, 'transitions.json'), '[]');
  await writeFile(join(input, 'notification-sentinel.json'), JSON.stringify({ sha256: sha('legacy') }));
  await assert.rejects(run(['--input', input, '--output', archive]), /failed|forbidden field/);
  await assert.rejects(readFile(join(archive, 'ledger.json')));
  await rm(base, { recursive: true, force: true });
});

test('restore rejects a tampered archive before creating any destination files', async () => {
  const base = await mkdtemp(join(tmpdir(), 'bixi-a4-archive-integrity-'));
  const input = join(base, 'input');
  const archive = join(base, 'archive');
  const restore = join(base, 'restore');
  await mkdir(input);
  await writeFile(join(input, 'ledger.json'), JSON.stringify([{ eventId: 'evt-1', state: 'SENT' }]));
  await writeFile(join(input, 'transitions.json'), JSON.stringify([{ eventId: 'evt-1', toState: 'SENT' }]));
  await writeFile(join(input, 'notification-sentinel.json'), JSON.stringify({ sha256: sha('legacy') }));
  await run(['--input', input, '--output', archive]);

  await writeFile(join(archive, 'ledger.json'), JSON.stringify([{ eventId: 'evt-1', state: 'FAILED' }]));
  await assert.rejects(run(['--input', archive, '--output', restore, '--restore']), /failed|integrity mismatch/);
  await assert.rejects(access(restore));
  await rm(base, { recursive: true, force: true });
});

test('restore rejects manifest digest and row-count tampering', async () => {
  const base = await mkdtemp(join(tmpdir(), 'bixi-a4-archive-manifest-'));
  const input = join(base, 'input');
  const archive = join(base, 'archive');
  const restore = join(base, 'restore');
  await mkdir(input);
  await writeFile(join(input, 'ledger.json'), JSON.stringify([{ eventId: 'evt-1', state: 'SENT' }]));
  await writeFile(join(input, 'transitions.json'), JSON.stringify([{ eventId: 'evt-1', toState: 'SENT' }]));
  await writeFile(join(input, 'notification-sentinel.json'), JSON.stringify({ sha256: sha('legacy') }));
  await run(['--input', input, '--output', archive]);

  const manifestPath = join(archive, 'manifest.json');
  const manifest = JSON.parse(await readFile(manifestPath, 'utf8'));
  manifest.files['ledger.json'] = '0'.repeat(64);
  await writeFile(manifestPath, `${JSON.stringify(manifest, null, 2)}\n`);
  await assert.rejects(run(['--input', archive, '--output', restore, '--restore']), /failed|integrity mismatch/);

  manifest.files['ledger.json'] = sha(await readFile(join(archive, 'ledger.json')));
  manifest.rows.ledger = 99;
  await writeFile(manifestPath, `${JSON.stringify(manifest, null, 2)}\n`);
  await assert.rejects(run(['--input', archive, '--output', restore, '--restore']), /failed|row count mismatch/);
  await rm(base, { recursive: true, force: true });
});
