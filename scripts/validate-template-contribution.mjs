#!/usr/bin/env node

import { createHash } from 'node:crypto';
import { constants } from 'node:fs';
import { lstat, open, readFile, readdir, realpath } from 'node:fs/promises';
import { dirname, isAbsolute, relative, resolve, sep } from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';

const repository = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const remote = 'bixi-module/bixi-generator/src/main/java/com/lotus/bixi/generator/template/remote/';
// Static author preflight, not another runtime loader. Any upstream policy change
// must be reviewed together with this checker and the real Loader parity test.
const policySources = {
  [`${remote}TemplateUpdatePackageLoader.java`]: '25afb2ddde868480bd613e13ad5a9af482a320d8c683717d8719df921369968d',
  [`${remote}TemplateUpdateManifest.java`]: 'f522fea33e65ee977986ca8c09fde2b379d2dad355ca5b15a1874a00ad527bf4',
};
const MAX_MANIFEST_BYTES = 65536;
const MAX_FILE_BYTES = 1048576;
const SIDECAR = 'contribution.json';
const sha256 = (bytes) => createHash('sha256').update(bytes).digest('hex');
const matches = (pattern, value) => typeof value === 'string' && pattern.exec(value)?.[0] === value;
const fail = (field, message) => { throw new Error(`${field}: ${message}`); };
const requireThat = (condition, field, message) => { if (!condition) fail(field, message); };
// Java 17 String.isBlank / Character.isWhitespace, including U+001C..U+001F.
const isBlank = (value) => typeof value !== 'string'
  || /^[\u0009-\u000d\u001c-\u0020\u1680\u2000-\u2006\u2008-\u200a\u2028\u2029\u205f\u3000]*$/u.test(value);
const hostname = (value) => {
  if (typeof value !== 'string' || value.length > 253) return false;
  const labels = value.split('.');
  if (!labels.every((label) => matches(/^[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?$/, label))) return false;
  const ipv4 = labels.length === 4 && labels.every((label) => matches(/^(?:0|[1-9][0-9]{0,2})$/, label)
    && Number(label) <= 255);
  // Java URI's RFC 2396 host grammar requires an alphabetic final DNS label.
  return labels.length === 1 || /^[A-Za-z]/.test(labels.at(-1)) || ipv4;
};
const diagnostic = (value) => String(value).replace(/[\u0000-\u001f\u007f-\u009f\u2028\u2029\u202a-\u202e\u2066-\u2069]/gu,
  (character) => `\\u${character.charCodeAt(0).toString(16).padStart(4, '0')}`);

function utf8(bytes, field) {
  try {
    return new TextDecoder('utf-8', { fatal: true, ignoreBOM: true }).decode(bytes);
  } catch {
    fail(field, 'must contain valid UTF-8 bytes');
  }
}

/** JSON.parse alone silently accepts duplicate keys, unlike the runtime Loader. */
function strictJson(bytes, field) {
  const text = utf8(bytes, field);
  let offset = 0;
  const space = () => { while (/[ \t\r\n]/.test(text[offset] ?? '\0')) offset++; };
  const string = () => {
    const start = offset++;
    while (offset < text.length) {
      const character = text[offset++];
      if (character === '\\') offset++;
      else if (character === '"') return JSON.parse(text.slice(start, offset));
    }
    throw new Error('unterminated string');
  };
  const value = (path, depth = 0) => {
    if (depth > 100) fail(path, 'JSON nesting exceeds 100 levels');
    space();
    const character = text[offset];
    if (character === '{') {
      offset++;
      space();
      const keys = new Set();
      if (text[offset] === '}') { offset++; return; }
      while (true) {
        space();
        if (text[offset] !== '"') throw new Error('expected object key');
        const key = string();
        requireThat(!keys.has(key), `${path}.${key}`, 'duplicate JSON field');
        keys.add(key);
        space();
        if (text[offset++] !== ':') throw new Error('expected colon');
        value(`${path}.${key}`, depth + 1);
        space();
        const next = text[offset++];
        if (next === '}') return;
        if (next !== ',') throw new Error('expected comma');
      }
    }
    if (character === '[') {
      offset++;
      space();
      if (text[offset] === ']') { offset++; return; }
      for (let index = 0; ; index++) {
        value(`${path}[${index}]`, depth + 1);
        space();
        const next = text[offset++];
        if (next === ']') return;
        if (next !== ',') throw new Error('expected comma');
      }
    }
    if (character === '"') { string(); return; }
    const token = /^(?:true|false|null|-?(?:0|[1-9]\d*)(?:\.\d+)?(?:[eE][+-]?\d+)?)/.exec(text.slice(offset));
    if (!token) throw new Error('invalid value');
    offset += token[0].length;
  };
  try {
    value(field);
    space();
    requireThat(offset === text.length, field, 'trailing JSON content');
    return JSON.parse(text);
  } catch (error) {
    if (error.message.startsWith(`${field}`)) throw error;
    fail(field, `invalid JSON near character ${offset}`);
  }
}

function fields(object, expected, field) {
  requireThat(object !== null && typeof object === 'object' && !Array.isArray(object), field, 'must be an object');
  for (const key of Object.keys(object)) requireThat(expected.includes(key), `${field}.${key}`, 'unknown field');
  for (const key of expected) requireThat(Object.hasOwn(object, key), `${field}.${key}`, 'required field is missing');
}

function text(value, maximum, field) {
  requireThat(!isBlank(value) && value.length <= maximum, field, `must be nonblank text of at most ${maximum} UTF-16 units`);
}

function digest(value, field) {
  requireThat(matches(/^[0-9a-f]{64}$/, value), field, 'must be 64 lowercase SHA-256 hex characters');
}

function sourcePath(value, field) {
  requireThat(matches(/^[A-Za-z0-9._/-]{1,256}$/, value)
    && !value.startsWith('/') && !value.includes('..') && !value.includes('//')
    && value.split('/').every((part) => part && part !== '.'), field, 'must be a canonical relative path inside the package');
}

function generatorPath(value, field) {
  text(value, 255, field);
  requireThat(!value.startsWith('/') && !value.includes('\\') && !value.includes('..')
    && !value.includes('\0') && !/^[A-Za-z]:/.test(value), field, 'generator path escapes the relative output boundary');
}

function sourcePolicy(source) {
  fields(source, ['baseUrl', 'allowedHosts', 'revision', 'manifestPath', 'manifestSha256'], 'source');
  requireThat(matches(/^[0-9a-f]{40}$/, source.revision),
    'source.revision', 'must be a fixed 40-character lowercase Git revision');
  digest(source.manifestSha256, 'source.manifestSha256');
  sourcePath(source.manifestPath, 'source.manifestPath');
  requireThat(Array.isArray(source.allowedHosts) && source.allowedHosts.length > 0 && source.allowedHosts.length <= 64,
    'source.allowedHosts', 'must declare 1..64 exact hostnames');
  const hosts = new Set();
  for (const [index, host] of source.allowedHosts.entries()) {
    requireThat(hostname(host),
      `source.allowedHosts[${index}]`, 'must be an exact hostname without wildcard, scheme or port');
    requireThat(!hosts.has(host.toLowerCase()), `source.allowedHosts[${index}]`, 'duplicate hostname');
    hosts.add(host.toLowerCase());
  }
  // A conservative author subset avoids WHATWG/Java URI normalization differences.
  requireThat(matches(/^https:\/\/[A-Za-z0-9.-]+(?::443)?(?:\/[A-Za-z0-9._/-]*)?$/i, source.baseUrl),
  'source.baseUrl', 'must use HTTPS port 443 without userinfo, query, fragment or encoded path');
  let url;
  try { url = new URL(source.baseUrl); } catch { fail('source.baseUrl', 'invalid HTTPS URL'); }
  const rawHost = /^https:\/\/([^/:]+)/i.exec(source.baseUrl)[1];
  requireThat(hostname(rawHost) && url.hostname.toLowerCase() === rawHost.toLowerCase(),
    'source.baseUrl', 'host must be a valid hostname or canonical IPv4 address without normalization');
  const rawPath = source.baseUrl.replace(/^https:\/\/[^/]+/i, '').replace(/^\//, '').replace(/\/$/, '');
  requireThat(!rawPath || rawPath.split('/').every((part) => part && part !== '.' && part !== '..'),
    'source.baseUrl', 'base path must be canonical');
  requireThat(hosts.has(url.hostname.toLowerCase()), 'source.allowedHosts', 'base URL host is not in the exact allowlist');
}

async function runtimePolicy() {
  for (const [file, expected] of Object.entries(policySources)) {
    requireThat(sha256(await readFile(resolve(repository, file))) === expected, 'runtimePolicy',
      `${file} changed; review the preflight rules and Loader parity test before updating its fingerprint`);
  }
  const pom = await readFile(resolve(repository, 'pom.xml'), 'utf8');
  const property = (name) => {
    const escaped = name.replaceAll('.', '\\.');
    const matches = [...pom.matchAll(new RegExp(`<${escaped}>([^<]+)</${escaped}>`, 'g'))];
    requireThat(matches.length === 1, `runtimePolicy.${name}`, 'cannot identify the current repository version');
    return matches[0][1];
  };
  return { bixiVersion: property('revision'), javaVersion: Number(property('maven.compiler.release')),
    templateEngine: 'velocity', templateEngineVersion: property('velocity.version') };
}

async function packageFile(root, name, maximum, field = name) {
  sourcePath(name, field);
  let file;
  try {
    let cursor = root;
    const parts = name.split('/');
    for (const [index, part] of parts.entries()) {
      cursor = resolve(cursor, part);
      const status = await lstat(cursor);
      requireThat(!status.isSymbolicLink(), field, `symlink is forbidden: ${name}`);
      requireThat(index === parts.length - 1 ? status.isFile() : status.isDirectory(), field, `not a regular package file: ${name}`);
    }
    const resolved = await realpath(cursor);
    const inside = relative(root, resolved);
    requireThat(inside && !inside.startsWith(`..${sep}`) && inside !== '..' && !isAbsolute(inside), field, 'file escapes package root');
    file = await open(cursor, constants.O_RDONLY | (constants.O_NOFOLLOW ?? 0));
    const before = await file.stat();
    requireThat(before.isFile() && before.nlink === 1, field, 'must be a regular file without hard links');
    requireThat(before.size > 0 && before.size <= maximum, field, `file size must be 1..${maximum} bytes`);
    const bytes = Buffer.alloc(before.size + 1);
    let count = 0;
    while (count < bytes.length) {
      const read = await file.read(bytes, count, bytes.length - count, count);
      if (read.bytesRead === 0) break;
      count += read.bytesRead;
    }
    const after = await file.stat();
    requireThat(count === before.size && before.size === after.size && before.mtimeMs === after.mtimeMs,
      field, 'file changed during validation');
    return bytes.subarray(0, count);
  } catch (error) {
    if (error.code) fail(field, `cannot read package file ${JSON.stringify(name)} (${error.code})`);
    throw error;
  } finally {
    await file?.close();
  }
}

async function inventory(root, files) {
  const directories = new Set(['']);
  for (const file of files) {
    const parts = file.split('/');
    for (let end = 1; end < parts.length; end++) directories.add(parts.slice(0, end).join('/'));
  }
  async function visit(directory) {
    for (const entry of (await readdir(resolve(root, directory))).sort()) {
      const name = directory ? `${directory}/${entry}` : entry;
      const status = await lstat(resolve(root, name));
      requireThat(!status.isSymbolicLink(), name, 'symlink is forbidden');
      if (status.isDirectory()) {
        requireThat(directories.has(name), name, 'undeclared directory');
        await visit(name);
      } else {
        requireThat(status.isFile() && files.has(name), name, 'undeclared or non-regular file');
      }
    }
  }
  await visit('');
}

export async function validateTemplateContribution(directory) {
  const knownCompatibility = await runtimePolicy();
  const requested = resolve(directory);
  let root;
  try {
    const status = await lstat(requested);
    requireThat(status.isDirectory() && !status.isSymbolicLink(), 'package', 'root must be a directory without symlink');
    root = await realpath(requested);
  } catch (error) {
    if (error.code) fail('package', `cannot read package directory (${error.code})`);
    throw error;
  }
  const sidecar = strictJson(await packageFile(root, SIDECAR, MAX_MANIFEST_BYTES), SIDECAR);
  fields(sidecar, ['schemaVersion', 'source', 'compatibility', 'license'], SIDECAR);
  requireThat(sidecar.schemaVersion === 1, `${SIDECAR}.schemaVersion`, 'unsupported sidecar version');
  sourcePolicy(sidecar.source);
  fields(sidecar.compatibility, Object.keys(knownCompatibility), 'compatibility');
  for (const [key, expected] of Object.entries(knownCompatibility)) {
    requireThat(sidecar.compatibility[key] === expected, `compatibility.${key}`,
      `unsupported version; current repository requires ${JSON.stringify(expected)} (ranges are not supported)`);
  }
  fields(sidecar.license, ['spdxId', 'file', 'sha256'], 'license');
  requireThat(sidecar.license.spdxId === 'MIT', 'license.spdxId', 'B1 supports the repository MIT license only');
  sourcePath(sidecar.license.file, 'license.file');
  digest(sidecar.license.sha256, 'license.sha256');
  const files = new Set([SIDECAR]);
  const addFile = (name, field) => {
    requireThat(!files.has(name), field, 'file roles overlap or source path is duplicated');
    files.add(name);
  };
  addFile(sidecar.source.manifestPath, 'source.manifestPath');
  addFile(sidecar.license.file, 'license.file');
  const licenseBytes = await packageFile(root, sidecar.license.file, MAX_MANIFEST_BYTES, 'license.file');
  requireThat(sha256(licenseBytes) === sidecar.license.sha256, 'license.sha256', `digest mismatch for ${sidecar.license.file}`);
  const licenseText = utf8(licenseBytes, 'license.file').replaceAll('\r\n', '\n').trim();
  const repositoryLicense = (await readFile(resolve(repository, 'LICENSE'), 'utf8')).replaceAll('\r\n', '\n').trim();
  const terms = repositoryLicense.slice(repositoryLicense.indexOf('Permission is hereby granted'));
  const notice = /^MIT License\n\nCopyright \(c\) [^\n]+\n\n/.exec(licenseText);
  requireThat(notice && licenseText.slice(notice[0].length) === terms,
  'license.file', 'must include the MIT copyright notice and unmodified permission/warranty terms');
  const manifestBytes = await packageFile(root, sidecar.source.manifestPath, MAX_MANIFEST_BYTES, 'source.manifestPath');
  requireThat(sha256(manifestBytes) === sidecar.source.manifestSha256, 'source.manifestSha256',
    `digest mismatch for ${sidecar.source.manifestPath}`);
  const manifest = strictJson(manifestBytes, sidecar.source.manifestPath);
  fields(manifest, ['schemaVersion', 'revision', 'groupName', 'templates'], 'manifest');
  requireThat(manifest.schemaVersion === 1, 'manifest.schemaVersion', 'unsupported Manifest version');
  requireThat(manifest.revision === sidecar.source.revision, 'manifest.revision', 'does not match source.revision');
  text(manifest.groupName, 64, 'manifest.groupName');
  requireThat(Array.isArray(manifest.templates) && manifest.templates.length > 0 && manifest.templates.length <= 64,
    'manifest.templates', 'must contain 1..64 templates');
  const names = new Set();
  const outputs = new Set();
  const templates = [];
  for (const [index, entry] of manifest.templates.entries()) {
    const field = `manifest.templates[${index}]`;
    fields(entry, ['templateName', 'sourcePath', 'generatorPath', 'sha256', 'size'], field);
    text(entry.templateName, 128, `${field}.templateName`);
    sourcePath(entry.sourcePath, `${field}.sourcePath`);
    generatorPath(entry.generatorPath, `${field}.generatorPath`);
    digest(entry.sha256, `${field}.sha256`);
    requireThat(Number.isSafeInteger(entry.size) && entry.size > 0 && entry.size <= MAX_FILE_BYTES,
      `${field}.size`, `must be an integer in 1..${MAX_FILE_BYTES}`);
    requireThat(!names.has(entry.templateName), `${field}.templateName`, 'duplicate template name');
    requireThat(!outputs.has(entry.generatorPath), `${field}.generatorPath`, 'duplicate generator path');
    names.add(entry.templateName);
    outputs.add(entry.generatorPath);
    addFile(entry.sourcePath, `${field}.sourcePath`);
    const bytes = await packageFile(root, entry.sourcePath, MAX_FILE_BYTES, `${field}.sourcePath`);
    requireThat(bytes.length === entry.size, `${field}.size`, `size mismatch for ${entry.sourcePath}`);
    requireThat(sha256(bytes) === entry.sha256, `${field}.sha256`, `digest mismatch for ${entry.sourcePath}`);
    utf8(bytes, entry.sourcePath);
    templates.push({ sourcePath: entry.sourcePath, size: entry.size, sha256: entry.sha256 });
  }
  await inventory(root, files);
  return { valid: true, revision: manifest.revision, manifestSha256: sidecar.source.manifestSha256,
    groupName: manifest.groupName, compatibility: sidecar.compatibility, license: sidecar.license, templates };
}

if (process.argv[1] && import.meta.url === pathToFileURL(resolve(process.argv[1])).href) {
  if (process.argv.length !== 3 || process.argv[2].startsWith('-')) {
    process.stderr.write('Usage: node scripts/validate-template-contribution.mjs <package-directory>\n');
    process.exitCode = 2;
  } else {
    try {
      const result = await validateTemplateContribution(process.argv[2]);
      process.stdout.write(`${JSON.stringify(result, null, 2)}\n`);
    } catch (error) {
      process.stderr.write(`Template contribution invalid: ${diagnostic(error.message)}\n`);
      process.exitCode = 1;
    }
  }
}
