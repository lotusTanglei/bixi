#!/usr/bin/env node

/**
 * Isolated notification-ledger archive/restore rehearsal.
 *
 * This script intentionally operates on JSON fixtures. It never connects to
 * MySQL, starts an application, or deletes a live table. A production job can
 * use the same manifest and digest contract after a maintenance-window backup.
 */
import { createHash } from 'node:crypto';
import { mkdir, readFile, writeFile, access } from 'node:fs/promises';
import { join, resolve } from 'node:path';

const usage = () => {
  console.error('usage: node scripts/notice-delivery-archive.mjs --input DIR --output DIR [--restore]');
  process.exitCode = 2;
};

const args = process.argv.slice(2);
const value = (name) => {
  const index = args.indexOf(name);
  return index < 0 ? null : args[index + 1];
};
const input = value('--input');
const output = value('--output');
const restore = args.includes('--restore');
if (!input || !output || (args.includes('--input') && !value('--input')) || (args.includes('--output') && !value('--output'))) {
  usage();
  process.exit(2);
}

const digest = (bytes) => createHash('sha256').update(bytes).digest('hex');
const readJson = async (file) => JSON.parse(await readFile(file, 'utf8'));
const ARCHIVE_FORMAT = 'bixi-notice-ledger-archive-v1';
const ARCHIVE_FILES = ['ledger.json', 'transitions.json', 'notification-sentinel.json'];
const ARCHIVE_RESTORE_POLICY = 'same digest is idempotent; conflicting destination is rejected';
const writeJson = async (file, value) => {
  const bytes = Buffer.from(`${JSON.stringify(value, null, 2)}\n`, 'utf8');
  try {
    const existing = await readFile(file);
    if (digest(existing) !== digest(bytes)) throw new Error(`archive conflict for ${file}`);
    return digest(bytes);
  } catch (error) {
    if (error.code !== 'ENOENT') throw error;
  }
  await writeFile(file, bytes, { flag: 'wx' });
  return digest(bytes);
};
const ensureArray = (name, value) => {
  if (!Array.isArray(value)) throw new Error(`${name} must be an array`);
  return value;
};
const ensureSha256 = (name, value) => {
  if (typeof value !== 'string' || !/^[0-9a-f]{64}$/i.test(value)) {
    throw new Error(`${name} must be a SHA-256 hex digest`);
  }
  return value.toLowerCase();
};
const ensureSafe = (name, rows) => {
  const forbidden = /(body|content|payload|secret|signature|token|password|address|phone|email)/i;
  const scan = (value, path) => {
    if (!value || typeof value !== 'object') return;
    for (const [key, nested] of Object.entries(value)) {
      if (forbidden.test(key)) throw new Error(`${path}.${key} contains a forbidden field`);
      scan(nested, `${path}.${key}`);
    }
  };
  for (const [index, row] of rows.entries()) {
    if (!row || typeof row !== 'object' || Array.isArray(row)) throw new Error(`${name}[${index}] must be an object`);
    scan(row, `${name}[${index}]`);
    if (typeof row.eventId === 'string' && !/^[A-Za-z0-9._:-]{1,128}$/.test(row.eventId)) {
      throw new Error(`${name}[${index}].eventId is invalid`);
    }
  }
};
const ensureSentinel = (sentinel) => {
  if (!sentinel || typeof sentinel !== 'object' || Array.isArray(sentinel)) {
    throw new Error('notification-sentinel must be an object');
  }
  ensureSafe('notification-sentinel', [sentinel]);
  ensureSha256('notification-sentinel.sha256', sentinel.sha256);
  if (sentinel.rows !== undefined
      && (!Number.isInteger(sentinel.rows) || sentinel.rows < 0)) {
    throw new Error('notification-sentinel.rows must be a non-negative integer');
  }
};
const ensureManifest = (manifest) => {
  if (!manifest || typeof manifest !== 'object' || Array.isArray(manifest)) {
    throw new Error('archive manifest must be an object');
  }
  if (manifest.format !== ARCHIVE_FORMAT) throw new Error('unsupported archive format');
  if (manifest.restorePolicy !== ARCHIVE_RESTORE_POLICY) {
    throw new Error('unsupported archive restore policy');
  }
  if (!manifest.rows || typeof manifest.rows !== 'object' || Array.isArray(manifest.rows)
      || !Number.isInteger(manifest.rows.ledger) || manifest.rows.ledger < 0
      || !Number.isInteger(manifest.rows.transitions) || manifest.rows.transitions < 0
      || Object.keys(manifest.rows).some(key => !['ledger', 'transitions'].includes(key))) {
    throw new Error('archive manifest rows are invalid');
  }
  if (!manifest.files || typeof manifest.files !== 'object' || Array.isArray(manifest.files)
      || Object.keys(manifest.files).length !== ARCHIVE_FILES.length
      || Object.keys(manifest.files).some(file => !ARCHIVE_FILES.includes(file))) {
    throw new Error('archive manifest files are invalid');
  }
  for (const file of ARCHIVE_FILES) {
    manifest.files[file] = ensureSha256(`archive manifest.files.${file}`, manifest.files[file]);
  }
};

const validateArchiveSources = async (input, manifest) => {
  ensureManifest(manifest);
  const sources = new Map();
  for (const file of ARCHIVE_FILES) {
    const source = await readFile(join(input, file));
    const actualDigest = digest(source);
    if (actualDigest !== manifest.files[file]) {
      throw new Error(`archive integrity mismatch for ${file}`);
    }
    let parsed;
    try {
      parsed = JSON.parse(source.toString('utf8'));
    } catch (error) {
      throw new Error(`archive JSON is invalid for ${file}: ${error.message}`);
    }
    if (file === 'ledger.json' || file === 'transitions.json') {
      const rows = ensureArray(file.replace('.json', ''), parsed);
      ensureSafe(file.replace('.json', ''), rows);
      if (rows.length !== manifest.rows[file.replace('.json', '')]) {
        throw new Error(`archive row count mismatch for ${file}`);
      }
    } else {
      ensureSentinel(parsed);
    }
    sources.set(file, source);
  }
  return sources;
};

async function archive() {
  const ledger = ensureArray('ledger', await readJson(join(input, 'ledger.json')));
  const transitions = ensureArray('transitions', await readJson(join(input, 'transitions.json')));
  const sentinel = await readJson(join(input, 'notification-sentinel.json'));
  ensureSafe('ledger', ledger);
  ensureSafe('transitions', transitions);
  ensureSentinel(sentinel);
  await mkdir(output, { recursive: true });
  const files = {};
  files['ledger.json'] = await writeJson(join(output, 'ledger.json'), ledger);
  files['transitions.json'] = await writeJson(join(output, 'transitions.json'), transitions);
  files['notification-sentinel.json'] = await writeJson(join(output, 'notification-sentinel.json'), sentinel);
  const manifest = {
    format: ARCHIVE_FORMAT,
    rows: { ledger: ledger.length, transitions: transitions.length },
    files,
    restorePolicy: ARCHIVE_RESTORE_POLICY,
  };
  try {
    const existing = await readJson(join(output, 'manifest.json'));
    if (existing.format !== manifest.format
        || JSON.stringify(existing.rows) !== JSON.stringify(manifest.rows)
        || JSON.stringify(existing.files) !== JSON.stringify(manifest.files)) {
      throw new Error(`archive conflict for ${join(output, 'manifest.json')}`);
    }
  } catch (error) {
    if (error.code === 'ENOENT') await writeJson(join(output, 'manifest.json'), manifest);
    else throw error;
  }
  console.log(JSON.stringify({ operation: 'archive', status: 'passed', output: resolve(output), rows: { ledger: ledger.length, transitions: transitions.length }, files }, null, 2));
}

async function restoreArchive() {
  const manifest = await readJson(join(input, 'manifest.json'));
  const sources = await validateArchiveSources(input, manifest);
  const actions = [];
  for (const file of ARCHIVE_FILES) {
    const source = sources.get(file);
    const target = join(output, file);
    try {
      await access(target);
      const existing = await readFile(target);
      if (digest(existing) !== digest(source)) throw new Error(`restore conflict for ${file}`);
      actions.push({ file, action: 'idempotent' });
    } catch (error) {
      if (error.code === 'ENOENT') {
        actions.push({ file, action: 'created', source });
      } else throw error;
    }
  }
  await mkdir(output, { recursive: true });
  const restored = [];
  for (const action of actions) {
    if (action.action === 'created') {
      await writeFile(join(output, action.file), action.source, { flag: 'wx' });
    }
    restored.push({ file: action.file, action: action.action });
  }
  console.log(JSON.stringify({ operation: 'restore', status: 'passed', output: resolve(output), restored }, null, 2));
}

try {
  if (restore) await restoreArchive();
  else await archive();
} catch (error) {
  console.error(JSON.stringify({ operation: restore ? 'restore' : 'archive', status: 'failed', error: error.message }));
  process.exitCode = 1;
}
