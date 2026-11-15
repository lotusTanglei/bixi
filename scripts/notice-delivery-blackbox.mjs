#!/usr/bin/env node

/**
 * Provider-neutral notification operations black-box probe.
 *
 * The probe talks only to an already running, isolated Bixi HTTP endpoint.
 * It never creates notices, calls a provider, or mutates a database. Missing
 * runtime credentials/configuration is reported as BLOCKED with exit code 2.
 */
import process from 'node:process';

const mode = process.env.BIXI_MODE || 'single';
if (!['cloud', 'single'].includes(mode)) {
  console.error(JSON.stringify({ status: 'blocked', reason: 'BIXI_MODE must be cloud or single' }));
  process.exit(2);
}
const base = (process.env.BIXI_API_BASE_URL || '').replace(/\/$/, '');
const token = process.env.BIXI_ACCESS_TOKEN;
const eventId = process.env.BIXI_NOTICE_EVENT_ID;
const lowPrivilegeToken = process.env.BIXI_LOW_PRIVILEGE_TOKEN;
const foreignEventId = process.env.BIXI_FOREIGN_EVENT_ID;
const evidence = {
  mode,
  baseUrlConfigured: Boolean(base),
  tokenConfigured: Boolean(token),
  lowPrivilegeTokenConfigured: Boolean(lowPrivilegeToken),
  checks: [],
};
if (!base || !token) {
  evidence.status = 'blocked';
  evidence.reason = 'set BIXI_API_BASE_URL and BIXI_ACCESS_TOKEN for an isolated running app';
  console.error(JSON.stringify(evidence));
  process.exit(2);
}

const request = async (path, options = {}) => {
  const response = await fetch(`${base}${path}`, {
    ...options,
    headers: { Authorization: `Bearer ${token}`, Accept: 'application/json', ...(options.headers || {}) },
  });
  const text = await response.text();
  let body;
  try { body = JSON.parse(text); } catch { body = {}; }
  return { status: response.status, body };
};
const deliveryPath = '/admin/notice/delivery';
const isApiSuccess = response => response.status === 200 && response.body?.code === 0;
const isApiRejected = response => (response.status >= 400 && response.status < 500)
  || (response.status === 200 && Number.isInteger(response.body?.code) && response.body.code !== 0);
const assertSafe = (body, label) => {
  const serialized = JSON.stringify(body);
  for (const marker of ['recipientHash', 'payloadSha256', 'lastError', 'signature', 'secret', 'authorization']) {
    if (serialized.toLowerCase().includes(marker.toLowerCase())) {
      throw new Error(`${label} exposed sensitive field ${marker}`);
    }
  }
};

try {
  const page = await request(`${deliveryPath}/page?current=1&size=20`);
  if (!isApiSuccess(page)) throw new Error(`page was rejected (HTTP ${page.status}, code ${page.body?.code})`);
  assertSafe(page.body, 'page');
  evidence.checks.push({ name: 'tenant-scoped paged summary', status: 'passed', httpStatus: page.status });

  const metrics = await request(`${deliveryPath}/metrics?size=20`);
  if (!isApiSuccess(metrics)) throw new Error(`metrics was rejected (HTTP ${metrics.status}, code ${metrics.body?.code})`);
  assertSafe(metrics.body, 'metrics');
  evidence.checks.push({ name: 'provider-neutral metrics', status: 'passed', httpStatus: metrics.status });

  const unresolved = await request(`${deliveryPath}/unresolved`);
  if (!isApiSuccess(unresolved)) throw new Error(`unresolved was rejected (HTTP ${unresolved.status}, code ${unresolved.body?.code})`);
  assertSafe(unresolved.body, 'unresolved');
  evidence.checks.push({ name: 'unresolved summary', status: 'passed', httpStatus: unresolved.status });

  const invalidPage = await request(`${deliveryPath}/page?current=0&size=101`);
  if (invalidPage.status < 400 || invalidPage.status >= 500) {
    throw new Error(`invalid pagination was not rejected (HTTP ${invalidPage.status})`);
  }
  evidence.checks.push({ name: 'invalid pagination rejected', status: 'passed', httpStatus: invalidPage.status });

  if (eventId) {
    const event = await request(`${deliveryPath}/${encodeURIComponent(eventId)}`);
    if (!isApiSuccess(event)) throw new Error(`event was rejected (HTTP ${event.status}, code ${event.body?.code})`);
    assertSafe(event.body, 'event');
    evidence.checks.push({ name: 'event summary', status: 'passed', httpStatus: event.status });
  } else {
    evidence.checks.push({ name: 'event summary', status: 'skipped', reason: 'BIXI_NOTICE_EVENT_ID not set' });
  }
  if (foreignEventId) {
    const foreign = await request(`${deliveryPath}/${encodeURIComponent(foreignEventId)}`);
    if (!isApiRejected(foreign)) {
      throw new Error(`foreign event was enumerable (HTTP ${foreign.status}, code ${foreign.body?.code})`);
    }
    evidence.checks.push({ name: 'cross-tenant event hidden', status: 'passed', httpStatus: foreign.status });
  } else {
    evidence.checks.push({ name: 'cross-tenant event hidden', status: 'skipped', reason: 'BIXI_FOREIGN_EVENT_ID not set' });
  }
  if (lowPrivilegeToken) {
    const low = await fetch(`${base}${deliveryPath}/metrics`, {
      headers: { Authorization: `Bearer ${lowPrivilegeToken}`, Accept: 'application/json' },
    });
    if (low.status !== 401 && low.status !== 403) throw new Error(`low privilege query was accepted (HTTP ${low.status})`);
    evidence.checks.push({ name: 'low privilege query rejected', status: 'passed', httpStatus: low.status });
  } else {
    evidence.checks.push({ name: 'low privilege query rejected', status: 'skipped', reason: 'BIXI_LOW_PRIVILEGE_TOKEN not set' });
  }
  evidence.status = 'passed';
  console.log(JSON.stringify(evidence, null, 2));
} catch (error) {
  evidence.status = 'failed';
  evidence.reason = error.message;
  console.error(JSON.stringify(evidence, null, 2));
  process.exit(1);
}
