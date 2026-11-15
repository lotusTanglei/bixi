import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import { createHash } from 'node:crypto';
import { cp, link, lstat, mkdir, mkdtemp, readFile, readdir, readlink, realpath, rm, symlink, writeFile } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import test from 'node:test';

import { validateTemplateContribution } from './validate-template-contribution.mjs';

const root = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const validator = join(root, 'scripts/validate-template-contribution.mjs');
const example = join(root, 'examples/template-contribution');
const digest = (bytes) => createHash('sha256').update(bytes).digest('hex');

async function fixture(t) {
  const base = await mkdtemp(join(tmpdir(), 'bixi-template-contribution-'));
  const directory = join(base, 'package');
  await cp(example, directory, { recursive: true });
  t.after(() => rm(base, { recursive: true, force: true }));
  return { base, directory };
}

async function json(directory, name) {
  return JSON.parse(await readFile(join(directory, name), 'utf8'));
}

async function writeJson(directory, name, value) {
  await writeFile(join(directory, name), `${JSON.stringify(value, null, 2)}\n`);
}

async function changeSidecar(directory, mutate) {
  const sidecar = await json(directory, 'contribution.json');
  mutate(sidecar);
  await writeJson(directory, 'contribution.json', sidecar);
}

async function pinManifest(directory) {
  const sidecar = await json(directory, 'contribution.json');
  sidecar.source.manifestSha256 = digest(await readFile(join(directory, sidecar.source.manifestPath)));
  await writeJson(directory, 'contribution.json', sidecar);
}

async function changeManifest(directory, mutate) {
  const sidecar = await json(directory, 'contribution.json');
  const manifest = await json(directory, sidecar.source.manifestPath);
  mutate(manifest);
  await writeJson(directory, sidecar.source.manifestPath, manifest);
  await pinManifest(directory);
}

async function changeTemplate(directory, bytes) {
  const sidecar = await json(directory, 'contribution.json');
  const manifest = await json(directory, sidecar.source.manifestPath);
  const entry = manifest.templates[0];
  await writeFile(join(directory, entry.sourcePath), bytes);
  entry.size = bytes.length;
  entry.sha256 = digest(bytes);
  await writeJson(directory, sidecar.source.manifestPath, manifest);
  await pinManifest(directory);
}

async function inventory(directory) {
  const result = [];
  async function visit(path, relative) {
    const stat = await lstat(path);
    if (stat.isSymbolicLink()) {
      result.push([relative, 'symlink', await readlink(path)]);
    } else if (stat.isDirectory()) {
      result.push([relative, 'directory']);
      for (const name of (await readdir(path)).sort()) {
        await visit(join(path, name), relative ? `${relative}/${name}` : name);
      }
    } else {
      result.push([relative, 'file', stat.mode, digest(await readFile(path))]);
    }
  }
  await visit(directory, '');
  return result;
}

function run(directory, cwd = root, prefix = []) {
  const result = spawnSync(process.execPath, [...prefix, validator, directory], {
    cwd,
    encoding: 'utf8',
    timeout: 10_000,
    maxBuffer: 256 * 1024,
  });
  assert.equal(result.error, undefined, `validator process failed: ${result.error?.message}`);
  assert.equal(result.signal, null, `validator terminated with ${result.signal}`);
  return result;
}

async function rejected(context, field) {
  const before = await inventory(context.base);
  const result = run(context.directory, context.base);
  assert.equal(result.status, 1, `expected rejection; stdout=${result.stdout}, stderr=${result.stderr}`);
  assert.equal(result.stdout, '', 'failed validation must not emit a partial success result');
  assert.match(result.stderr, field, 'diagnostic must identify the offending field or file');
  assert.deepEqual(await inventory(context.base), before, 'validation must not create or modify files');
  return result;
}

test('valid contribution produces identical output twice without changing any files', async (t) => {
  const context = await fixture(t);
  const before = await inventory(context.base);
  const first = run(context.directory, context.base);
  const second = run(context.directory, context.base);
  assert.equal(first.status, 0, first.stderr);
  assert.equal(second.status, 0, second.stderr);
  assert.equal(first.stdout, second.stdout);
  assert.equal(first.stderr, '');
  assert.equal(second.stderr, '');
  const output = JSON.parse(first.stdout);
  assert.equal(output.revision, (await json(context.directory, 'contribution.json')).source.revision);
  assert.deepEqual(await inventory(context.base), before);
});

test('the API validates while fetch is unavailable and does not render template directives', async (t) => {
  const context = await fixture(t);
  await changeTemplate(context.directory, Buffer.from('#evaluate("must-not-run")\n${className}\n', 'utf8'));
  const before = await inventory(context.base);
  const original = globalThis.fetch;
  globalThis.fetch = () => { throw new Error('network is unavailable'); };
  try {
    await validateTemplateContribution(context.directory);
  } finally {
    globalThis.fetch = original;
  }
  assert.deepEqual(await inventory(context.base), before);
});

test('offline validation succeeds with filesystem writes and child processes denied', async (t) => {
  const context = await fixture(t);
  const before = await inventory(context.base);
  const result = run(context.directory, context.base,
    ['--experimental-permission', '--allow-fs-read=*']);
  assert.equal(result.status, 0, result.stderr);
  JSON.parse(result.stdout);
  assert.deepEqual(await inventory(context.base), before);
});

test('missing arguments and unsupported installation options fail without output artifacts', async (t) => {
  const context = await fixture(t);
  const before = await inventory(context.base);
  for (const args of [[], [context.directory, '--install']]) {
    const result = spawnSync(process.execPath, [validator, ...args], {
      cwd: context.base, encoding: 'utf8', timeout: 10_000,
    });
    assert.notEqual(result.status, 0);
    assert.equal(result.stdout, '');
    assert.match(result.stderr, /usage|argument|option/i);
  }
  assert.deepEqual(await inventory(context.base), before);
});

for (const revision of ['main', 'a'.repeat(39), 'A'.repeat(40), `${'a'.repeat(40)}\n`]) {
  test(`rejects non-fixed source revision ${revision}`, async (t) => {
    const context = await fixture(t);
    await changeSidecar(context.directory, (sidecar) => { sidecar.source.revision = revision; });
    await rejected(context, /revision/);
  });
}

test('rejects a fixed revision that differs between sidecar and Manifest', async (t) => {
  const context = await fixture(t);
  await changeManifest(context.directory, (manifest) => { manifest.revision = 'a'.repeat(40); });
  await rejected(context, /revision/);
});

test('rejects an incorrect Manifest digest', async (t) => {
  const context = await fixture(t);
  await changeSidecar(context.directory, (sidecar) => { sidecar.source.manifestSha256 = '0'.repeat(64); });
  await rejected(context, /manifestSha256|manifest.*SHA|manifest.*digest/i);
});

test('rejects an incorrect template digest after the Manifest pin is updated', async (t) => {
  const context = await fixture(t);
  await changeManifest(context.directory, (manifest) => { manifest.templates[0].sha256 = '0'.repeat(64); });
  await rejected(context, /sha256|SHA-256|digest/);
});

test('rejects an incorrect declared template byte size', async (t) => {
  const context = await fixture(t);
  await changeManifest(context.directory, (manifest) => { manifest.templates[0].size += 1; });
  await rejected(context, /size/);
});

test('rejects noncanonical digest text', async (t) => {
  const context = await fixture(t);
  await changeManifest(context.directory, (manifest) => { manifest.templates[0].sha256 = 'A'.repeat(64); });
  await rejected(context, /sha256|SHA-256|digest/);
});

for (const field of ['manifestSha256', 'templateSha256', 'licenseSha256']) {
  test(`rejects ${field} followed by a newline`, async (t) => {
    const context = await fixture(t);
    if (field === 'templateSha256') {
      await changeManifest(context.directory, (manifest) => { manifest.templates[0].sha256 += '\n'; });
    } else {
      await changeSidecar(context.directory, (sidecar) => {
        if (field === 'manifestSha256') sidecar.source.manifestSha256 += '\n';
        else sidecar.license.sha256 += '\n';
      });
    }
    await rejected(context, /sha256|SHA-256|digest/i);
  });
}

for (const codepoint of [0x1c, 0x1d, 0x1e, 0x1f]) {
  for (const field of ['groupName', 'templateName', 'generatorPath']) {
    test(`rejects Java-only blank U+${codepoint.toString(16).toUpperCase().padStart(4, '0')} in ${field}`, async (t) => {
      const context = await fixture(t);
      await changeManifest(context.directory, (manifest) => {
        if (field === 'groupName') manifest[field] = String.fromCodePoint(codepoint);
        else manifest.templates[0][field] = String.fromCodePoint(codepoint);
      });
      await rejected(context, new RegExp(field));
    });
  }
}

for (const [field, value] of [
  ['bixiVersion', '99.0.0'], ['bixiVersion', '>=1.0.0'], ['javaVersion', 99],
  ['templateEngine', 'unknown'], ['templateEngineVersion', '99.0.0'],
]) {
  test(`rejects unsupported compatibility.${field}=${value}`, async (t) => {
    const context = await fixture(t);
    await changeSidecar(context.directory, (sidecar) => { sidecar.compatibility[field] = value; });
    await rejected(context, new RegExp(field));
  });
}

test('rejects an unknown sidecar schema version', async (t) => {
  const context = await fixture(t);
  await changeSidecar(context.directory, (sidecar) => { sidecar.schemaVersion = 2; });
  await rejected(context, /schemaVersion/);
});

test('rejects an unknown Manifest schema version', async (t) => {
  const context = await fixture(t);
  await changeManifest(context.directory, (manifest) => { manifest.schemaVersion = 2; });
  await rejected(context, /schemaVersion/);
});

test('does not coerce a string Manifest schema version to an integer', async (t) => {
  const context = await fixture(t);
  await changeManifest(context.directory, (manifest) => { manifest.schemaVersion = '1'; });
  await rejected(context, /schemaVersion/);
});

test('rejects missing license metadata', async (t) => {
  const context = await fixture(t);
  await changeSidecar(context.directory, (sidecar) => { delete sidecar.license; });
  await rejected(context, /license/);
});

test('rejects a missing license file', async (t) => {
  const context = await fixture(t);
  await rm(join(context.directory, 'LICENSE'));
  await rejected(context, /LICENSE|license/);
});

test('rejects an unsupported SPDX identifier', async (t) => {
  const context = await fixture(t);
  await changeSidecar(context.directory, (sidecar) => { sidecar.license.spdxId = 'Unknown-License'; });
  await rejected(context, /spdxId|license/);
});

test('rejects a license digest mismatch', async (t) => {
  const context = await fixture(t);
  await changeSidecar(context.directory, (sidecar) => { sidecar.license.sha256 = '0'.repeat(64); });
  await rejected(context, /license|LICENSE/);
});

test('rejects nonlicense content even when its declared digest is correct', async (t) => {
  const context = await fixture(t);
  const bytes = Buffer.from('This file does not grant any license.\n');
  await writeFile(join(context.directory, 'LICENSE'), bytes);
  await changeSidecar(context.directory, (sidecar) => { sidecar.license.sha256 = digest(bytes); });
  await rejected(context, /license|LICENSE|MIT/);
});

test('rejects restrictive terms inserted into MIT content even with a matching digest', async (t) => {
  const context = await fixture(t);
  const original = await readFile(join(context.directory, 'LICENSE'), 'utf8');
  const bytes = Buffer.from(original.replace('Permission is hereby granted',
    'Commercial use is prohibited.\n\nPermission is hereby granted'));
  await writeFile(join(context.directory, 'LICENSE'), bytes);
  await changeSidecar(context.directory, (sidecar) => { sidecar.license.sha256 = digest(bytes); });
  await rejected(context, /license|LICENSE|MIT/);
});

for (const sourcePath of ['../outside.vm', '/tmp/outside.vm', 'templates//example.vm',
  'templates/./example.vm', 'templates/a..b.vm', 'templates\\example.vm', 'templates/%2e%2e/outside.vm']) {
  test(`rejects source path boundary violation ${sourcePath}`, async (t) => {
    const context = await fixture(t);
    await changeManifest(context.directory, (manifest) => { manifest.templates[0].sourcePath = sourcePath; });
    await rejected(context, /sourcePath|path/);
  });
}

for (const generatorPath of ['../outside.java', '/tmp/outside.java', '\\outside.java',
  'src\\outside.java', 'C:/outside.java', 'src/\0outside.java', 'a'.repeat(256)]) {
  test(`rejects generator path boundary violation ${JSON.stringify(generatorPath)}`, async (t) => {
    const context = await fixture(t);
    await changeManifest(context.directory, (manifest) => { manifest.templates[0].generatorPath = generatorPath; });
    await rejected(context, /generatorPath|path/);
  });
}

test('rejects a Manifest path outside the package', async (t) => {
  const context = await fixture(t);
  await changeSidecar(context.directory, (sidecar) => { sidecar.source.manifestPath = '../manifest.json'; });
  await rejected(context, /manifestPath|path/);
});

test('rejects a license path outside the package', async (t) => {
  const context = await fixture(t);
  await changeSidecar(context.directory, (sidecar) => { sidecar.license.file = '../LICENSE'; });
  await rejected(context, /license|path/);
});

test('rejects a symlinked template file without touching its outside target', async (t) => {
  const context = await fixture(t);
  const manifest = await json(context.directory, 'manifest.json');
  const file = join(context.directory, manifest.templates[0].sourcePath);
  const outside = join(context.base, 'outside.vm');
  await writeFile(outside, await readFile(file));
  await rm(file);
  await symlink(outside, file);
  await rejected(context, /symlink|symbolic|sourcePath|example\.java\.vm/i);
});

test('rejects a hardlinked template file without touching its outside alias', async (t) => {
  const context = await fixture(t);
  const manifest = await json(context.directory, 'manifest.json');
  const file = join(context.directory, manifest.templates[0].sourcePath);
  await link(file, join(context.base, 'outside.vm'));
  await rejected(context, /hard.?link|sourcePath|example\.java\.vm/i);
});

test('rejects a symlinked package directory', async (t) => {
  const context = await fixture(t);
  const alias = join(context.base, 'alias');
  await symlink(context.directory, alias, 'dir');
  await rejected({ ...context, directory: alias }, /symlink|symbolic|package|directory/i);
});

test('rejects a symlinked source directory', async (t) => {
  const context = await fixture(t);
  const outside = join(context.base, 'outside');
  await cp(join(context.directory, 'templates'), outside, { recursive: true });
  await rm(join(context.directory, 'templates'), { recursive: true });
  await symlink(outside, join(context.directory, 'templates'), 'dir');
  await rejected(context, /symlink|symbolic|templates|path/i);
});

for (const [name, directory] of [['unlisted.vm', false], ['unlisted', true]]) {
  test(`rejects undeclared package ${directory ? 'directory' : 'file'} ${name}`, async (t) => {
    const context = await fixture(t);
    if (directory) await mkdir(join(context.directory, name));
    else await writeFile(join(context.directory, name), 'unlisted');
    await rejected(context, /unlisted|undeclared|unexpected/i);
  });
}

test('rejects a missing declared template and names the file', async (t) => {
  const context = await fixture(t);
  const manifest = await json(context.directory, 'manifest.json');
  await rm(join(context.directory, manifest.templates[0].sourcePath));
  await rejected(context, /example\.java\.vm|sourcePath/);
});

test('rejects a directory used in place of a declared template', async (t) => {
  const context = await fixture(t);
  const manifest = await json(context.directory, 'manifest.json');
  const path = join(context.directory, manifest.templates[0].sourcePath);
  await rm(path);
  await mkdir(path);
  await rejected(context, /example\.java\.vm|sourcePath|file/i);
});

test('rejects invalid UTF-8 in a template even with matching size and digest', async (t) => {
  const context = await fixture(t);
  await changeTemplate(context.directory, Buffer.from([0xc3, 0x28]));
  await rejected(context, /UTF-8|UTF8|utf8|example\.java\.vm/);
});

for (const size of [0, 1048577]) {
  test(`rejects template size ${size}`, async (t) => {
    const context = await fixture(t);
    await changeTemplate(context.directory, Buffer.alloc(size, 0x61));
    await rejected(context, /size|limit|example\.java\.vm/i);
  });
}

test('rejects more than the Loader maximum of 64 templates', async (t) => {
  const context = await fixture(t);
  await changeManifest(context.directory, (manifest) => {
    manifest.templates = Array.from({ length: 65 }, () => ({ ...manifest.templates[0] }));
  });
  await rejected(context, /templates|64|count/i);
});

test('rejects an empty template contribution', async (t) => {
  const context = await fixture(t);
  await changeManifest(context.directory, (manifest) => { manifest.templates = []; });
  await rejected(context, /templates/);
});

test('rejects an oversized Manifest before parsing it', async (t) => {
  const context = await fixture(t);
  await writeFile(join(context.directory, 'manifest.json'), ' '.repeat(65537));
  await pinManifest(context.directory);
  await rejected(context, /manifest|size|limit/i);
});

test('rejects an oversized sidecar before parsing it', async (t) => {
  const context = await fixture(t);
  await writeFile(join(context.directory, 'contribution.json'), ' '.repeat(65537));
  await rejected(context, /contribution|size|limit/i);
});

test('rejects invalid UTF-8 in Manifest bytes', async (t) => {
  const context = await fixture(t);
  await writeFile(join(context.directory, 'manifest.json'), Buffer.from([0xc3, 0x28]));
  await pinManifest(context.directory);
  await rejected(context, /manifest|UTF-8|UTF8/i);
});

test('rejects duplicate template identities and output paths', async (t) => {
  const context = await fixture(t);
  await changeManifest(context.directory, (manifest) => { manifest.templates.push({ ...manifest.templates[0] }); });
  await rejected(context, /duplicate|templateName|sourcePath|generatorPath/i);
});

test('rejects compatibility metadata injected into the strict runtime Manifest', async (t) => {
  const context = await fixture(t);
  await changeManifest(context.directory, (manifest) => { manifest.compatibility = { bixiVersion: '1.0.0' }; });
  await rejected(context, /compatibility|unknown/i);
});

test('rejects an unknown Manifest entry property', async (t) => {
  const context = await fixture(t);
  await changeManifest(context.directory, (manifest) => { manifest.templates[0].license = 'MIT'; });
  await rejected(context, /license|unknown/i);
});

test('rejects an unknown sidecar property', async (t) => {
  const context = await fixture(t);
  await changeSidecar(context.directory, (sidecar) => { sidecar.install = true; });
  await rejected(context, /install|unknown/i);
});

for (const kind of ['unknown field', 'undeclared filename']) {
  test(`visibly escapes diagnostic controls in an ${kind}`, async (t) => {
    const context = await fixture(t);
    const name = 'unlisted\n\u001b[31m';
    if (kind === 'unknown field') {
      await changeSidecar(context.directory, (sidecar) => { sidecar[name] = true; });
    } else {
      await writeFile(join(context.directory, name), 'undeclared');
    }
    const result = await rejected(context, /unknown|undeclared/i);
    assert.doesNotMatch(result.stderr.replace(/\n$/, ''), /[\u0000-\u001f\u007f]/u,
      'diagnostics must not contain raw terminal control characters');
    assert.match(result.stderr, /\\u000a/i, 'the filename or field newline must be visibly escaped');
    assert.match(result.stderr, /\\u001b/i, 'the filename or field ESC must be visibly escaped');
  });
}

for (const value of ['{', 'null', '[]', '{} {}']) {
  test(`rejects illegal Manifest JSON ${value}`, async (t) => {
    const context = await fixture(t);
    await writeFile(join(context.directory, 'manifest.json'), value);
    await pinManifest(context.directory);
    await rejected(context, /manifest|JSON/i);
  });
}

test('rejects duplicate escaped JSON keys in the Manifest', async (t) => {
  const context = await fixture(t);
  const manifest = await json(context.directory, 'manifest.json');
  const raw = JSON.stringify(manifest).replace('"schemaVersion":1', '"schemaVersion":1,"\\u0073chemaVersion":1');
  await writeFile(join(context.directory, 'manifest.json'), raw);
  await pinManifest(context.directory);
  await rejected(context, /schemaVersion|duplicate/i);
});

test('rejects duplicate JSON keys inside Manifest template entries', async (t) => {
  const context = await fixture(t);
  const manifest = await json(context.directory, 'manifest.json');
  const raw = JSON.stringify(manifest).replace('"templates":[{',
    `"templates":[{"sourcePath":${JSON.stringify(manifest.templates[0].sourcePath)},`);
  await writeFile(join(context.directory, 'manifest.json'), raw);
  await pinManifest(context.directory);
  await rejected(context, /sourcePath|duplicate/i);
});

test('rejects duplicate JSON keys inside sidecar source', async (t) => {
  const context = await fixture(t);
  const sidecar = await json(context.directory, 'contribution.json');
  const raw = JSON.stringify(sidecar).replace('"source":{',
    `"source":{"revision":${JSON.stringify(sidecar.source.revision)},`);
  await writeFile(join(context.directory, 'contribution.json'), raw);
  await rejected(context, /revision|duplicate/i);
});

for (const baseUrl of ['http://templates.example.invalid/bixi',
  'https://user@templates.example.invalid/bixi', 'https://templates.example.invalid:444/bixi',
  'https://templates.example.invalid/bixi?', 'https://templates.example.invalid/bixi#fragment']) {
  test(`rejects an invalid fixed source URL ${baseUrl}`, async (t) => {
    const context = await fixture(t);
    await changeSidecar(context.directory, (sidecar) => { sidecar.source.baseUrl = baseUrl; });
    await rejected(context, /baseUrl|HTTPS|source/i);
  });
}

test('requires exact host membership rather than a suffix whitelist match', async (t) => {
  const context = await fixture(t);
  await changeSidecar(context.directory, (sidecar) => { sidecar.source.allowedHosts = ['example.invalid']; });
  await rejected(context, /allowedHosts|baseUrl|host/i);
});

test('rejects an empty source host allowlist', async (t) => {
  const context = await fixture(t);
  await changeSidecar(context.directory, (sidecar) => { sidecar.source.allowedHosts = []; });
  await rejected(context, /allowedHosts|host/i);
});

for (const host of ['-bad.example', 'bad-.example', 'foo..bar', 'example.1com']) {
  test(`rejects malformed DNS labels in ${host}`, async (t) => {
    const context = await fixture(t);
    await changeSidecar(context.directory, (sidecar) => {
      sidecar.source.baseUrl = `https://${host}/bixi`;
      sidecar.source.allowedHosts = [host];
    });
    await rejected(context, /baseUrl|allowedHosts|host/i);
  });
}

for (const host of ['127.1', '2130706433']) {
  test(`rejects IPv4 normalization of source host ${host}`, async (t) => {
    const context = await fixture(t);
    await changeSidecar(context.directory, (sidecar) => {
      sidecar.source.baseUrl = `https://${host}/bixi`;
      sidecar.source.allowedHosts = ['127.0.0.1'];
    });
    await rejected(context, /baseUrl|allowedHosts|host/i);
  });
}

test('rejects Loader policy drift using an isolated repository without changing real sources', async (t) => {
  const context = await fixture(t);
  const repository = join(context.base, 'repository');
  const remote = 'bixi-module/bixi-generator/src/main/java/com/lotus/bixi/generator/template/remote';
  for (const relative of ['scripts/validate-template-contribution.mjs', 'pom.xml', 'LICENSE',
    `${remote}/TemplateUpdatePackageLoader.java`, `${remote}/TemplateUpdateManifest.java`]) {
    const destination = join(repository, relative);
    await mkdir(dirname(destination), { recursive: true });
    await cp(join(root, relative), destination);
  }
  const manifestSource = join(repository, remote, 'TemplateUpdateManifest.java');
  await writeFile(manifestSource, `${await readFile(manifestSource, 'utf8')}\n// isolated policy drift\n`);
  const before = await inventory(context.base);
  const result = spawnSync(process.execPath,
    [await realpath(join(repository, 'scripts/validate-template-contribution.mjs')), context.directory], {
      cwd: context.base, encoding: 'utf8', timeout: 10_000, maxBuffer: 256 * 1024,
    });
  assert.equal(result.error, undefined);
  assert.equal(result.signal, null);
  assert.equal(result.status, 1, `expected policy rejection; stderr=${result.stderr}`);
  assert.equal(result.stdout, '', 'policy drift must not emit a partial success result');
  assert.match(result.stderr, /runtimePolicy.*TemplateUpdateManifest\.java/);
  assert.deepEqual(await inventory(context.base), before);
});
