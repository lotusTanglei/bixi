import test from 'node:test';
import assert from 'node:assert/strict';
import { createHmac } from 'node:crypto';
import { mkdtemp, readFile, writeFile, mkdir, rm } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { request as httpRequest } from 'node:http';
import { spawnSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';
import { createWebhookReceiver, closeWebhookReceiver, verifyWebhook, MAX_BODY_BYTES } from './receiver.mjs';

const secret = 'bixi-webhook-test-secret-0123456789';
const eventId = 'bixi-notice-v1-7-99-22';
const timestamp = 1700000000;
const body = '{"tenantId":7,"noticeId":99,"recipientId":22,"userNoticeId":55,"title":"通知","content":"body","channel":"WEBHOOK"}';
const signature = 'sha256=9906868c42c71c4da62d8b31f58995cb7f0c33a6145d48a7b795674ed5a6b128';

function signedHeaders(rawBody = body, { id = eventId, seconds = timestamp, key = secret } = {}) {
  const time = String(seconds);
  const digest = createHmac('sha256', key).update(`${time}.${id}.`, 'utf8').update(rawBody).digest('hex');
  return { 'Content-Type': 'application/json', 'X-Bixi-Webhook-Id': id,
    'X-Bixi-Webhook-Timestamp': time, 'X-Bixi-Webhook-Signature': `sha256=${digest}` };
}

async function listen(server) {
  await new Promise((accept, reject) => {
    server.once('error', reject);
    server.listen(0, '127.0.0.1', accept);
  });
}

async function fixture(t, options = {}) {
  const directory = await mkdtemp(join(tmpdir(), 'bixi-webhook-'));
  const stateFile = join(directory, 'events.json');
  let now = timestamp;
  const configuration = { secret, stateFile, nowSeconds: () => now, ...options };
  const servers = [];
  async function start() {
    const server = await createWebhookReceiver(configuration);
    servers.push(server);
    await listen(server);
    return server;
  }
  const server = await start();
  t.after(async () => {
    await Promise.all(servers.map(closeWebhookReceiver));
    await rm(directory, { recursive: true, force: true });
  });
  return { server, stateFile, directory, start, setNow: (value) => { now = value; } };
}

function post(server, rawBody = body, headers = signedHeaders(rawBody)) {
  return fetch(`http://127.0.0.1:${server.address().port}/webhook`,
    { method: 'POST', headers, body: rawBody });
}

async function entries(stateFile) {
  try {
    return JSON.parse(await readFile(stateFile, 'utf8')).events;
  } catch (error) {
    if (error.code === 'ENOENT') return [];
    throw error;
  }
}

test('Java and Node share the fixed UTF-8 signature vector', () => {
  assert.equal(signedHeaders()['X-Bixi-Webhook-Signature'], signature);
  const verified = verifyWebhook({ secret, rawBody: Buffer.from(body), nowSeconds: timestamp,
    headers: { 'x-bixi-webhook-id': eventId, 'x-bixi-webhook-timestamp': String(timestamp),
      'x-bixi-webhook-signature': signature } });
  assert.deepEqual(verified, { valid: true, eventId, timestamp });
});

test('valid signature succeeds and commits only one durable accepted-event side effect', async (t) => {
  const { server, stateFile } = await fixture(t);
  assert.equal((await post(server)).status, 204);
  const stored = await entries(stateFile);
  assert.equal(stored.length, 1);
  assert.equal(stored[0].eventId, eventId);
  assert.equal(stored[0].acceptedAt, timestamp);
  assert.match(stored[0].bodySha256, /^[0-9a-f]{64}$/);
  const state = await readFile(stateFile, 'utf8');
  for (const sensitive of [secret, signature, '通知', '"content"']) assert.ok(!state.includes(sensitive));
});

test('body tampering is rejected before side effects', async (t) => {
  const { server, stateFile } = await fixture(t);
  const response = await post(server, body.replace('body', 'tampered'), signedHeaders(body));
  assert.equal(response.status, 401);
  assert.deepEqual(await entries(stateFile), []);
});

test('signature, event ID and timestamp tampering are rejected', async (t) => {
  const { server, stateFile } = await fixture(t);
  for (const headers of [
    { ...signedHeaders(), 'X-Bixi-Webhook-Signature': `sha256=${'0'.repeat(64)}` },
    { ...signedHeaders(), 'X-Bixi-Webhook-Id': 'bixi-notice-v1-7-99-23' },
    { ...signedHeaders(), 'X-Bixi-Webhook-Timestamp': String(timestamp - 1) },
    signedHeaders(body, { key: 'wrong-secret' }),
  ]) assert.equal((await post(server, body, headers)).status, 401);
  assert.deepEqual(await entries(stateFile), []);
});

test('expired and all future timestamps are rejected', async (t) => {
  const { server, stateFile } = await fixture(t);
  for (const seconds of [timestamp - 301, timestamp + 1, timestamp + 86400]) {
    assert.equal((await post(server, body, signedHeaders(body, { seconds }))).status, 401);
  }
  assert.deepEqual(await entries(stateFile), []);
});

test('window boundary is inclusive and the receiver controls its configured window', async (t) => {
  const { server, stateFile } = await fixture(t, { maxAgeSeconds: 30 });
  assert.equal((await post(server, body, signedHeaders(body, { seconds: timestamp - 31 }))).status, 401);
  assert.equal((await post(server, body, signedHeaders(body, { seconds: timestamp - 30 }))).status, 204);
  assert.equal((await entries(stateFile)).length, 1);
});

test('freshness is checked again at the effect boundary after waiting in the queue', async (t) => {
  for (const commitTime of [timestamp + 301, timestamp - 1, NaN]) {
    let calls = 0;
    const { server, stateFile } = await fixture(t, {
      nowSeconds: () => ++calls === 1 ? timestamp : commitTime,
    });
    const response = await post(server);
    assert.equal(response.status, 401);
    assert.deepEqual(await response.json(), { code: 'INVALID_TIMESTAMP' });
    assert.deepEqual(await entries(stateFile), []);
    assert.equal(calls, 2);
  }
});

test('retries with fresh signatures cannot repeat the same event side effect', async (t) => {
  const { server, stateFile, setNow } = await fixture(t);
  assert.equal((await post(server)).status, 204);
  assert.equal((await post(server)).status, 409);
  setNow(timestamp + 10000);
  assert.equal((await post(server, body, signedHeaders(body, { seconds: timestamp + 10000 }))).status, 409);
  const changed = body.replace('body', 'new body');
  assert.equal((await post(server, changed,
    signedHeaders(changed, { seconds: timestamp + 10000 }))).status, 409);
  assert.equal((await entries(stateFile)).length, 1);
});

test('concurrent duplicate requests have one winner and one side effect', async (t) => {
  const { server, stateFile } = await fixture(t);
  const responses = await Promise.all(Array.from({ length: 12 }, () => post(server)));
  assert.equal(responses.filter((response) => response.status === 204).length, 1);
  assert.equal(responses.filter((response) => response.status === 409).length, 11);
  assert.equal((await entries(stateFile)).length, 1);
});

test('deduplication survives a graceful receiver restart', async (t) => {
  const context = await fixture(t);
  assert.equal((await post(context.server)).status, 204);
  await closeWebhookReceiver(context.server);
  const restarted = await context.start();
  assert.equal((await post(restarted)).status, 409);
  assert.equal((await entries(context.stateFile)).length, 1);
});

test('different stable event IDs each have their own effect', async (t) => {
  const { server, stateFile } = await fixture(t);
  assert.equal((await post(server)).status, 204);
  assert.equal((await post(server, body, signedHeaders(body, { id: 'bixi-notice-v1-7-99-23' }))).status, 204);
  assert.equal((await entries(stateFile)).length, 2);
});

test('missing, malformed, noncanonical and array signature headers fail closed', async (t) => {
  const { server, stateFile } = await fixture(t);
  const good = signedHeaders();
  const variants = [
    {}, { ...good, 'X-Bixi-Webhook-Signature': signature.toUpperCase() },
    { ...good, 'X-Bixi-Webhook-Signature': 'sha256=00' },
    { ...good, 'X-Bixi-Webhook-Signature': `${signature},${signature}` },
    { ...good, 'X-Bixi-Webhook-Timestamp': '01700000000' },
    { ...good, 'X-Bixi-Webhook-Timestamp': '1.7e9' },
    { ...good, 'X-Bixi-Webhook-Timestamp': '-1' },
    { ...good, 'X-Bixi-Webhook-Timestamp': '9007199254740992' },
    { ...good, 'X-Bixi-Webhook-Id': 'bixi-notice-v1-0-99-22' },
    { ...good, 'X-Bixi-Webhook-Id': 'arbitrary-event' },
    { ...good, 'X-Bixi-Webhook-Id': `bixi-notice-v1-${'1'.repeat(200)}-99-22` },
  ];
  for (const headers of variants) assert.equal((await post(server, body, headers)).status, 401);
  assert.deepEqual(await entries(stateFile), []);
});

test('actual repeated HTTP signature headers are rejected', async (t) => {
  const { server, stateFile } = await fixture(t);
  const headers = { ...signedHeaders(), 'X-Bixi-Webhook-Signature': [signature, signature] };
  const status = await new Promise((accept, reject) => {
    const request = httpRequest({ host: '127.0.0.1', port: server.address().port,
      path: '/webhook', method: 'POST', headers }, (response) => {
      response.resume();
      response.on('end', () => accept(response.statusCode));
    });
    request.once('error', reject);
    request.end(body);
  });
  assert.equal(status, 401);
  assert.deepEqual(await entries(stateFile), []);
});

test('oversized and invalid JSON bodies never produce effects', async (t) => {
  const { server, stateFile } = await fixture(t);
  const oversized = 'x'.repeat(MAX_BODY_BYTES + 1);
  assert.equal((await post(server, oversized)).status, 413);
  for (const invalid of ['{', 'null', '[]', '"string"']) {
    assert.equal((await post(server, invalid)).status, 400);
  }
  assert.deepEqual(await entries(stateFile), []);
});

test('literal UTF-8 key material preserves leading and trailing spaces', async (t) => {
  const literalKey = ` ${secret} `;
  const { server } = await fixture(t, { secret: literalKey });
  assert.equal((await post(server, body, signedHeaders(body))).status, 401);
  assert.equal((await post(server, body, signedHeaders(body, { key: literalKey }))).status, 204);
});

test('invalid secrets and windows are rejected without exposing configuration', async () => {
  for (const configuration of [
    { secret: '' }, { secret: '  ' }, { secret: undefined },
    { secret, maxAgeSeconds: 0 }, { secret, maxAgeSeconds: 86401 },
    { secret, maxAgeSeconds: 1.5 }, { secret, maxAgeSeconds: NaN },
  ]) {
    await assert.rejects(createWebhookReceiver({ stateFile: 'unused.json', ...configuration }),
      { message: 'Invalid webhook receiver configuration' });
  }
});

test('corrupt or unavailable durable state fails closed and releases its startup lock', async (t) => {
  const directory = await mkdtemp(join(tmpdir(), 'bixi-webhook-corrupt-'));
  t.after(() => rm(directory, { recursive: true, force: true }));
  const stateFile = join(directory, 'events.json');
  for (const state of ['{', '{}', '{"version":1,"events":[{}]}',
    JSON.stringify({ version: 1, events: [
      { eventId, acceptedAt: timestamp, bodySha256: '0'.repeat(64) },
      { eventId, acceptedAt: timestamp, bodySha256: '0'.repeat(64) },
    ] })]) {
    await writeFile(stateFile, state);
    await assert.rejects(createWebhookReceiver({ secret, stateFile }),
      { message: 'Webhook state is unavailable or already owned' });
    await assert.rejects(readFile(`${stateFile}.lock`), { code: 'ENOENT' });
  }
  await rm(stateFile);
  await mkdir(stateFile);
  await assert.rejects(createWebhookReceiver({ secret, stateFile }),
    { message: 'Webhook state is unavailable or already owned' });
});

test('a second receiver cannot concurrently own the same ledger', async (t) => {
  const { stateFile } = await fixture(t);
  await assert.rejects(createWebhookReceiver({ secret, stateFile }),
    { message: 'Webhook state is unavailable or already owned' });
});

test('a failed ledger commit poisons the receiver instead of accepting uncertain retries', async (t) => {
  const { server, stateFile } = await fixture(t);
  await mkdir(stateFile);
  assert.equal((await post(server)).status, 503);
  await rm(stateFile, { recursive: true });
  assert.equal((await post(server)).status, 503);
  assert.equal((await post(server, body, signedHeaders(body, { id: 'bixi-notice-v1-7-99-23' }))).status, 503);
  assert.deepEqual(await entries(stateFile), []);
});

test('receiver errors do not log keys, full signatures or request body data', async (t) => {
  const captured = [];
  const original = { info: console.info, error: console.error, warn: console.warn, log: console.log };
  for (const key of Object.keys(original)) console[key] = (...args) => captured.push(args.join(' '));
  t.after(() => { Object.assign(console, original); });
  const { server, stateFile } = await fixture(t);
  assert.equal((await post(server, body.replace('body', 'private-body'), signedHeaders(body))).status, 401);
  await mkdir(stateFile);
  assert.equal((await post(server)).status, 503);
  const output = captured.join('\n');
  for (const sensitive of [secret, signature, body, 'private-body']) assert.ok(!output.includes(sensitive));
  assert.equal(output, '');
});

test('CLI configuration errors emit only a static safe message', () => {
  const result = spawnSync(process.execPath, [fileURLToPath(new URL('./receiver.mjs', import.meta.url))], {
    env: { ...process.env, BIXI_WEBHOOK_SIGNING_SECRET: `${secret}${signature}${body}`,
      BIXI_WEBHOOK_MAX_AGE_SECONDS: '0' }, encoding: 'utf8',
  });
  assert.equal(result.status, 1);
  assert.equal(result.stdout, '');
  assert.equal(result.stderr.trim(), 'Webhook receiver configuration or state unavailable');
  for (const sensitive of [secret, signature, body]) assert.ok(!result.stderr.includes(sensitive));
});
