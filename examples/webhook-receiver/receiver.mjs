import { createHmac, createHash, randomUUID, timingSafeEqual } from 'node:crypto';
import { createServer } from 'node:http';
import { mkdir, open, readFile, rename, unlink } from 'node:fs/promises';
import { dirname, resolve } from 'node:path';
import { pathToFileURL } from 'node:url';

export const DEFAULT_MAX_AGE_SECONDS = 300;
export const MAX_BODY_BYTES = 1024 * 1024;
const eventIdPattern = /^bixi-notice-v1-[1-9]\d*-[1-9]\d*-[1-9]\d*$/;
const receivers = new WeakMap();

function validateConfiguration(secret, maxAgeSeconds) {
  if (typeof secret !== 'string' || !secret.trim()
      || !Number.isSafeInteger(maxAgeSeconds) || maxAgeSeconds < 1 || maxAgeSeconds > 86400) {
    throw new Error('Invalid webhook receiver configuration');
  }
}

function rejection(code, status = 401) {
  return { valid: false, status, code };
}

/** Verify exact body bytes before parsing JSON or recording a side effect. */
export function verifyWebhook({ headers, rawBody, secret,
  maxAgeSeconds = DEFAULT_MAX_AGE_SECONDS, nowSeconds = Math.floor(Date.now() / 1000) }) {
  validateConfiguration(secret, maxAgeSeconds);
  const eventId = headers['x-bixi-webhook-id'];
  const timestamp = headers['x-bixi-webhook-timestamp'];
  const signature = headers['x-bixi-webhook-signature'];
  if (typeof eventId !== 'string' || eventId.length > 200 || !eventIdPattern.test(eventId)
      || typeof timestamp !== 'string' || !/^(0|[1-9]\d*)$/.test(timestamp)
      || typeof signature !== 'string' || !/^sha256=[0-9a-f]{64}$/.test(signature)
      || !Buffer.isBuffer(rawBody) || rawBody.length > MAX_BODY_BYTES) {
    return rejection('INVALID_SIGNATURE');
  }
  const seconds = Number(timestamp);
  if (!Number.isSafeInteger(seconds) || !Number.isSafeInteger(nowSeconds)
      || seconds > nowSeconds || nowSeconds - seconds > maxAgeSeconds) {
    return rejection('INVALID_TIMESTAMP');
  }
  const expected = createHmac('sha256', secret).update(`${timestamp}.${eventId}.`, 'utf8')
    .update(rawBody).digest();
  if (!timingSafeEqual(expected, Buffer.from(signature.slice(7), 'hex'))) {
    return rejection('INVALID_SIGNATURE');
  }
  return { valid: true, eventId, timestamp: seconds };
}

function validEventId(value) {
  return typeof value === 'string' && value.length <= 200 && eventIdPattern.test(value);
}

async function loadLedger(stateFile) {
  let ledger;
  try {
    ledger = JSON.parse(await readFile(stateFile, 'utf8'));
  } catch (error) {
    if (error.code === 'ENOENT') return [];
    throw new Error('Webhook state is unavailable');
  }
  if (ledger?.version !== 1 || !Array.isArray(ledger.events)) {
    throw new Error('Webhook state is unavailable');
  }
  const ids = new Set();
  for (const entry of ledger.events) {
    if (!validEventId(entry?.eventId) || ids.has(entry.eventId)
        || !Number.isSafeInteger(entry.acceptedAt) || entry.acceptedAt < 0
        || typeof entry.bodySha256 !== 'string' || !/^[0-9a-f]{64}$/.test(entry.bodySha256)) {
      throw new Error('Webhook state is unavailable');
    }
    ids.add(entry.eventId);
  }
  return ledger.events;
}

async function persistLedger(stateFile, events) {
  const temporary = `${stateFile}.${randomUUID()}.tmp`;
  let file;
  try {
    file = await open(temporary, 'wx', 0o600);
    await file.writeFile(JSON.stringify({ version: 1, events }), 'utf8');
    await file.sync();
    await file.close();
    file = undefined;
    await rename(temporary, stateFile);
    const directory = await open(dirname(stateFile), 'r');
    try {
      await directory.sync();
    } finally {
      await directory.close();
    }
  } finally {
    await file?.close().catch(() => {});
    await unlink(temporary).catch(() => {});
  }
}

function readBody(request) {
  return new Promise((accept, reject) => {
    const chunks = [];
    let size = 0;
    let tooLarge = false;
    request.on('data', (chunk) => {
      size += chunk.length;
      if (size > MAX_BODY_BYTES) {
        tooLarge = true;
        chunks.length = 0;
        accept(null);
      } else if (!tooLarge) {
        chunks.push(chunk);
      }
    });
    request.on('end', () => accept(tooLarge ? null : Buffer.concat(chunks)));
    request.on('error', () => reject(new Error('Invalid webhook request')));
    request.on('aborted', () => reject(new Error('Invalid webhook request')));
  });
}

function reply(response, status, code) {
  response.writeHead(status, { 'Content-Type': 'application/json', 'Cache-Control': 'no-store' });
  response.end(JSON.stringify({ code }));
}

/**
 * A local, single-owner example. The durable accepted-event record is the entire
 * simulated side effect; it is not a transaction around arbitrary external work.
 */
export async function createWebhookReceiver({ secret, stateFile,
  maxAgeSeconds = DEFAULT_MAX_AGE_SECONDS, nowSeconds = () => Math.floor(Date.now() / 1000) }) {
  validateConfiguration(secret, maxAgeSeconds);
  if (typeof stateFile !== 'string' || !stateFile.trim() || typeof nowSeconds !== 'function') {
    throw new Error('Invalid webhook receiver configuration');
  }
  const path = resolve(stateFile);
  const lockPath = `${path}.lock`;
  let lock;
  let events;
  try {
    await mkdir(dirname(path), { recursive: true });
    lock = await open(lockPath, 'wx', 0o600);
    events = await loadLedger(path);
  } catch {
    if (lock) {
      await lock.close().catch(() => {});
      await unlink(lockPath).catch(() => {});
    }
    throw new Error('Webhook state is unavailable or already owned');
  }
  const acceptedIds = new Set(events.map((entry) => entry.eventId));
  let queue = Promise.resolve();
  let poisoned = false;
  let closing = false;
  const server = createServer(async (request, response) => {
    try {
      if (request.url !== '/webhook') return reply(response, 404, 'NOT_FOUND');
      if (request.method !== 'POST') return reply(response, 405, 'METHOD_NOT_ALLOWED');
      if (closing) return reply(response, 503, 'STATE_UNAVAILABLE');
      const rawBody = await readBody(request);
      if (rawBody === null) return reply(response, 413, 'BODY_TOO_LARGE');
      const verified = verifyWebhook({ headers: request.headers, rawBody, secret, maxAgeSeconds,
        nowSeconds: nowSeconds() });
      if (!verified.valid) return reply(response, verified.status, verified.code);
      let payload;
      try {
        payload = JSON.parse(rawBody.toString('utf8'));
      } catch {
        return reply(response, 400, 'INVALID_BODY');
      }
      if (payload === null || typeof payload !== 'object' || Array.isArray(payload)) {
        return reply(response, 400, 'INVALID_BODY');
      }
      const outcome = queue.then(async () => {
        if (poisoned) return { status: 503, code: 'STATE_UNAVAILABLE' };
        const acceptedAt = nowSeconds();
        if (!Number.isSafeInteger(acceptedAt) || verified.timestamp > acceptedAt
            || acceptedAt - verified.timestamp > maxAgeSeconds) {
          return { status: 401, code: 'INVALID_TIMESTAMP' };
        }
        if (acceptedIds.has(verified.eventId)) return { status: 409, code: 'DUPLICATE_EVENT' };
        const updated = [...events, { eventId: verified.eventId, acceptedAt,
          bodySha256: createHash('sha256').update(rawBody).digest('hex') }];
        try {
          await persistLedger(path, updated);
          events = updated;
          acceptedIds.add(verified.eventId);
          return { status: 204 };
        } catch {
          // The disk commit may be uncertain. Reject further work until restart.
          poisoned = true;
          return { status: 503, code: 'STATE_UNAVAILABLE' };
        }
      });
      queue = outcome.then(() => {}, () => {});
      const result = await outcome;
      if (result.status === 204) {
        response.writeHead(204);
        response.end();
      } else {
        reply(response, result.status, result.code);
      }
    } catch {
      // Never expose raw exception messages, keys, signatures, headers or bodies.
      if (!response.headersSent) reply(response, 400, 'INVALID_REQUEST');
      else response.end();
    }
  });
  let release;
  const releaseState = () => {
    closing = true;
    release ??= queue.then(async () => {
      await lock.close();
      await unlink(lockPath);
    });
    return release;
  };
  server.on('close', () => { releaseState().catch(() => {}); });
  receivers.set(server, releaseState);
  return server;
}

/** Close the server and wait until its durable state ownership is released. */
export async function closeWebhookReceiver(server) {
  if (server.listening) {
    await new Promise((accept, reject) => server.close((error) => error ? reject(error) : accept()));
  }
  await receivers.get(server)?.();
}

if (process.argv[1] && import.meta.url === pathToFileURL(resolve(process.argv[1])).href) {
  try {
    const server = await createWebhookReceiver({
      secret: process.env.BIXI_WEBHOOK_SIGNING_SECRET,
      stateFile: process.env.BIXI_WEBHOOK_STATE_FILE || './webhook-events.json',
      maxAgeSeconds: process.env.BIXI_WEBHOOK_MAX_AGE_SECONDS === undefined
        ? DEFAULT_MAX_AGE_SECONDS : Number(process.env.BIXI_WEBHOOK_MAX_AGE_SECONDS),
    });
    const port = Number(process.env.PORT || '8787');
    if (!Number.isInteger(port) || port < 1 || port > 65535) {
      await closeWebhookReceiver(server);
      throw new Error('Invalid receiver configuration');
    }
    server.once('error', async () => {
      console.error('Webhook receiver could not start');
      await closeWebhookReceiver(server).catch(() => {});
      process.exitCode = 1;
    });
    server.listen(port, '127.0.0.1', () => console.info('Webhook receiver listening on loopback'));
    for (const signal of ['SIGINT', 'SIGTERM']) {
      process.once(signal, () => closeWebhookReceiver(server).catch(() => { process.exitCode = 1; }));
    }
  } catch {
    console.error('Webhook receiver configuration or state unavailable');
    process.exitCode = 1;
  }
}
