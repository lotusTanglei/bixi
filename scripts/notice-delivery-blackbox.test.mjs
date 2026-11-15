import test from 'node:test';
import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';

test('black-box probe is read-only and records blocked runtime prerequisites', async () => {
  const source = await readFile(new URL('./notice-delivery-blackbox.mjs', import.meta.url), 'utf8');
  assert.match(source, /status: 'blocked'/);
  assert.match(source, /never creates notices, calls a provider, or mutates a database/);
  assert.match(source, /BIXI_ACCESS_TOKEN/);
  assert.match(source, /deliveryPath = '\/admin\/notice\/delivery'/);
  assert.match(source, /deliveryPath.*metrics/s);
  assert.match(source, /invalid pagination was not rejected/);
  assert.match(source, /BIXI_FOREIGN_EVENT_ID/);
  assert.match(source, /BIXI_LOW_PRIVILEGE_TOKEN/);
  assert.match(source, /recipientHash/);
  assert.match(source, /const isApiSuccess = response => response\.status === 200 && response\.body\?\.code === 0/);
  assert.match(source, /const isApiRejected = response =>/);
  assert.match(source, /Number\.isInteger\(response\.body\?\.code\)/);
});
