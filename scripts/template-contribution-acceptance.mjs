#!/usr/bin/env node

import { createHash } from 'node:crypto';
import { cp, mkdtemp, readdir, readFile, stat, writeFile } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { dirname, join, relative, resolve } from 'node:path';
import { spawn } from 'node:child_process';
import process from 'node:process';
import { fileURLToPath, pathToFileURL } from 'node:url';

import { validateTemplateContribution } from './validate-template-contribution.mjs';

const root = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const example = resolve(root, 'examples/template-contribution');
const modes = new Set(['cloud', 'single']);
const maxLogBytes = 512 * 1024;
const processTimeoutMs = 180_000;
const digest = (bytes) => createHash('sha256').update(bytes).digest('hex');

if (process.argv[1] && import.meta.url === pathToFileURL(resolve(process.argv[1])).href) {
  try {
    const args = parseArgs(process.argv.slice(2));
    const result = await run(args);
    process.stdout.write(`${JSON.stringify(result, null, 2)}\n`);
  } catch (error) {
    process.stderr.write(`Template contribution acceptance failed: ${escapeDiagnostic(error.message)}\n`);
    process.exitCode = error.exitCode ?? 1;
  }
}

export async function run({ mode, offline }) {
  if (!offline) fail('the --offline flag is required; this acceptance never permits network access', 2);
  if (!modes.has(mode)) fail(`mode must be cloud or single, received ${JSON.stringify(mode)}`, 2);

  const evidenceRoot = await mkdtemp(join(tmpdir(), `bixi-template-contribution-${mode}-`));
  const inputRoot = join(evidenceRoot, 'input');
  const outputRoot = join(evidenceRoot, 'output');
  await cp(example, inputRoot, { recursive: true, errorOnExist: true });
  await stat(inputRoot);
  await validateTemplateContribution(inputRoot);

  // Exercise the same B1 gate before any formal output is allowed: a byte-level
  // corruption must be rejected while the isolated output remains empty.
  const corruptRoot = join(evidenceRoot, 'corrupt-input');
  await cp(inputRoot, corruptRoot, { recursive: true, errorOnExist: true });
  const corruptManifest = JSON.parse(await readFile(join(corruptRoot, 'manifest.json'), 'utf8'));
  const corruptTemplate = join(corruptRoot, corruptManifest.templates[0].sourcePath);
  const corruptBytes = await readFile(corruptTemplate);
  corruptBytes[0] ^= 0x01;
  await writeFile(corruptTemplate, corruptBytes);
  let corruptionRejected = false;
  try {
    await validateTemplateContribution(corruptRoot);
  } catch {
    corruptionRejected = true;
  }
  requireThat(corruptionRejected, 'corrupted contribution unexpectedly passed validation');
  requireThat((await fileInventory(outputRoot, { allowMissing: true })).length === 0,
    'corrupted contribution created formal output');

  const input = await fileInventory(inputRoot);
  const testNames = mode === 'cloud'
    ? ['com.lotus.bixi.generator.template.OfflineTemplateContributionRenderTest']
    : [
      'com.lotus.bixi.generator.template.OfflineTemplateContributionRenderTest',
      'com.lotus.bixi.OfflineTemplateSingleAssemblyTest',
    ];
  const selector = testNames.map((name) => name.split('.').at(-1)).join(',');
  const module = mode === 'cloud' ? 'bixi-module/bixi-generator' : 'bixi-single';
  const command = [
    'mvn', '-o', `-P${mode}`, '-pl', module, '-am',
    `-Dtest=${selector}`,
    '-Dsurefire.failIfNoSpecifiedTests=false',
    `-Dbixi.template.contribution.root=${inputRoot}`,
    `-Dbixi.template.contribution.output=${outputRoot}`,
    'test',
  ];
  const logPath = join(evidenceRoot, `maven-${mode}.log`);
  const invocationStartedAt = Date.now();
  const processResult = await runProcess(command, root, logPath);
  const output = await fileInventory(outputRoot, { allowMissing: true });
  const report = await verifyTestExecution(mode, testNames, processResult, invocationStartedAt);
  requireThat(output.some((entry) => entry.path.endsWith('.java')), 'no generated Java source was written to the isolated output directory');
  requireThat(output.some((entry) => entry.path.endsWith('.class')), 'no compiled generated class was written to the isolated output directory');
  for (const entry of output.filter((item) => item.path.endsWith('.java'))) {
    const bytes = await readFile(join(outputRoot, entry.path));
    requireThat(!bytes.toString('utf8').includes('${'), `generated source retains a template variable: ${entry.path}`);
  }

  const evidence = {
    mode,
    offline: true,
    command,
    tests: report,
    input: { root: inputRoot, files: input },
    output: { root: outputRoot, files: output },
    log: logPath,
  };
  const evidencePath = join(evidenceRoot, 'acceptance.json');
  await writeFile(evidencePath, `${JSON.stringify(evidence, null, 2)}\n`, 'utf8');
  return { ...evidence, evidence: evidencePath };
}

function parseArgs(argv) {
  let mode;
  let offline = false;
  for (let index = 0; index < argv.length; index++) {
    const argument = argv[index];
    if (argument === '--offline') { offline = true; continue; }
    if (argument === '--mode') {
      mode = argv[++index];
      if (!mode) fail('missing value for --mode', 2);
      continue;
    }
    if (argument === '--help') {
      process.stdout.write('Usage: node scripts/template-contribution-acceptance.mjs --mode <cloud|single> --offline\n');
      process.exit(0);
    }
    fail(`unsupported argument ${JSON.stringify(argument)}`, 2);
  }
  return { mode, offline };
}

function fail(message, exitCode = 1) {
  const error = new Error(message);
  error.exitCode = exitCode;
  throw error;
}

function requireThat(condition, message) {
  if (!condition) fail(message);
}

async function fileInventory(directory, { allowMissing = false } = {}) {
  try { await stat(directory); } catch (error) {
    if (allowMissing && error.code === 'ENOENT') return [];
    throw error;
  }
  const files = [];
  async function visit(current) {
    for (const name of (await readdir(current, { withFileTypes: true })).sort((a, b) => a.name.localeCompare(b.name))) {
      const path = join(current, name.name);
      if (name.isDirectory()) await visit(path);
      else {
        requireThat(name.isFile(), `output contains a non-regular entry: ${path}`);
        const bytes = await readFile(path);
        files.push({ path: relative(directory, path), size: bytes.length, sha256: digest(bytes) });
      }
    }
  }
  await visit(directory);
  return files;
}

function runProcess(command, cwd, logPath) {
  return new Promise((resolveResult, reject) => {
    const child = spawn(command[0], command.slice(1), { cwd, env: { ...process.env, MAVEN_OPTS: `${process.env.MAVEN_OPTS ?? ''} -Djava.net.useSystemProxies=false` } });
    const timeout = setTimeout(() => child.kill('SIGTERM'), processTimeoutMs);
    let stdout = '';
    let stderr = '';
    const append = (target, chunk) => (target + chunk.toString('utf8')).slice(-maxLogBytes);
    child.stdout.on('data', (chunk) => { stdout = append(stdout, chunk); });
    child.stderr.on('data', (chunk) => { stderr = append(stderr, chunk); });
    child.on('error', reject);
    child.on('close', async (code, signal) => {
      clearTimeout(timeout);
      const log = `# command\n${command.map((part) => JSON.stringify(part)).join(' ')}\n# exit\n${code ?? `signal:${signal}`}\n# stdout\n${stdout}\n# stderr\n${stderr}\n`;
      await writeFile(logPath, log, 'utf8');
      resolveResult({ code: code ?? 1, signal, stdout, stderr });
    });
  });
}

async function verifyTestExecution(mode, testNames, processResult, startedAt) {
  requireThat(processResult.code === 0, `Maven exited ${processResult.code}; see acceptance log`);
  const reports = [];
  for (const name of testNames) {
    const reportPath = resolve(root, moduleReport(mode, name));
    let xml;
    try { xml = await readFile(reportPath, 'utf8'); } catch { fail(`missing Surefire report for ${name}`); }
    const attribute = (name) => new RegExp(`\\b${name}="(\\d+)"`).exec(xml)?.[1];
    const values = ['tests', 'failures', 'errors', 'skipped'].map(attribute);
    requireThat(values.every((value) => value !== undefined), `invalid Surefire report for ${name}`);
    const [tests, failures, errors, skipped] = values.map(Number);
    requireThat(tests > 0, `${name} report proves zero executed tests`);
    requireThat(failures === 0 && errors === 0 && skipped === 0, `${name} report contains failures, errors or skips`);
    const reportModifiedAfterStart = await modifiedAfter(reportPath, startedAt);
    requireThat(reportModifiedAfterStart, `${name} Surefire report was not rewritten during this invocation`);
    reports.push({ className: name, reportPath, tests, failures, errors, skipped, reportModifiedAfterStart });
  }
  return reports;
}

function moduleReport(mode, className) {
  const module = className.endsWith('OfflineTemplateSingleAssemblyTest')
    ? 'bixi-single'
    : 'bixi-module/bixi-generator';
  return `${module}/target/surefire-reports/TEST-${className}.xml`;
}

async function modifiedAfter(path, timestamp) {
  const metadata = await stat(path);
  // Report timestamps are supplementary evidence; Maven output and nonzero test count are authoritative.
  return metadata.mtimeMs >= timestamp - 1000;
}

function escapeDiagnostic(value) {
  return String(value).replace(/[\u0000-\u001f\u007f-\u009f\u2028\u2029]/gu,
    (character) => `\\u${character.charCodeAt(0).toString(16).padStart(4, '0')}`);
}
