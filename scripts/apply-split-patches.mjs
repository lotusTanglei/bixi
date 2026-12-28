#!/usr/bin/env node
/**
 * 逐文件应用外部 patch（用于把基于旧文档树 `.docs/` + `bixi-project-documents/sql/` 的补丁
 * 合入当前仓库 `docs/` + 根 `sql/` + Flyway 的结构）。
 *
 * 为什么不用 `git am -3`：外部 patch 的 `index` 行指向本仓库不存在的 blob，3-way 无法建立
 * 基线，`git am` 会在第一个文件就停下。这里按 `^diff --git` 拆分，逐段改写路径后 `git apply`。
 *
 * 用法：
 *   node scripts/apply-split-patches.mjs <patch>... [--dry-run]
 *
 * 行为：
 * - `.docs/<x>` → `docs/<x>`；`.docs/modules/bixi-project-documents/sql/README.md` → `sql/README.md`
 * - `bixi-project-documents/sql/migrations/README.md` → `sql/migrations/README.md`
 * - `bixi-project-documents/sql/**` 一律跳过（基线固化在 `sql/migrations/V1–V4`，
 *   `undo_log` 由 `V5__seata_undo_log.sql` 前滚，禁止重放含 `DROP TABLE` 的旧脚本）
 * - 其余路径原样应用；先 `git apply --recount`，失败再试 `-3`，仍失败则报告为冲突并退出 1
 *
 * 输出：逐文件结果表 + 汇总；冲突文件不会被自动改写，需按 `docs/plans/INTEGRATION.md` 手工合并。
 */
import { execFileSync } from 'node:child_process';
import { mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';

const args = process.argv.slice(2);
const dryRun = args.includes('--dry-run');
const patches = args.filter((arg) => !arg.startsWith('--'));
if (!patches.length) {
	console.error('用法：node scripts/apply-split-patches.mjs <patch>... [--dry-run]');
	process.exit(2);
}

/** 旧路径 → 当前仓库路径；返回 null 表示跳过。 */
function mapPath(path) {
	if (path.startsWith('.docs/')) {
		const rest = path.slice('.docs/'.length);
		return rest === 'modules/bixi-project-documents/sql/README.md' ? 'sql/README.md' : `docs/${rest}`;
	}
	if (path.startsWith('bixi-project-documents/sql/migrations/README.md')) return 'sql/migrations/README.md';
	if (path.startsWith('bixi-project-documents/sql/')) return null;
	return path;
}

function split(text) {
	const starts = [...text.matchAll(/^diff --git /gm)].map((match) => match.index);
	return starts.map((start, index) => ({
		chunk: text.slice(start, index + 1 < starts.length ? starts[index + 1] : text.length),
	}));
}

const scratch = mkdtempSync(join(tmpdir(), 'split-patch-'));
const rows = [];
let failed = 0;

for (const patch of patches) {
	for (const { chunk } of split(readFileSync(patch, 'utf8'))) {
		const header = chunk.split('\n', 1)[0];
		const match = header.match(/^diff --git a\/(.+?) b\/(.+)$/);
		if (!match) {
			rows.push([patch, header, 'SKIP', '无法解析 diff 头']);
			continue;
		}
		const oldPath = match[1];
		const target = mapPath(oldPath);
		if (!target) {
			rows.push([patch, oldPath, 'SKIP', '旧 SQL 脚本：基线已固化为 V1–V4，undo_log 走 V5']);
			continue;
		}
		let body = chunk;
		if (target !== oldPath) {
			for (const line of [
				`diff --git a/${oldPath} b/${oldPath}`,
				`--- a/${oldPath}`,
				`+++ b/${oldPath}`,
			]) {
				body = body.split(line).join(line.replaceAll(oldPath, target));
			}
		}
		const file = join(scratch, `${rows.length}.patch`);
		writeFileSync(file, body);
		const attempts = dryRun
			? [['apply', '--recount', '--check', file]]
			: [
					['apply', '--recount', file],
					['apply', '-3', '--recount', file],
				];
		let status = 'CONFLICT';
		let detail = '';
		for (const attempt of attempts) {
			try {
				execFileSync('git', attempt, { stdio: 'pipe' });
				status = attempt.includes('-3') ? 'APPLIED-3WAY' : 'APPLIED';
				break;
			} catch (error) {
				detail = String(error.stderr ?? error.message).trim().split('\n')[0];
			}
		}
		if (status === 'CONFLICT') failed += 1;
		rows.push([patch.split('/').pop(), oldPath, status, target === oldPath ? detail : `→ ${target}`]);
	}
}

rmSync(scratch, { recursive: true, force: true });

for (const [patch, path, status, detail] of rows) {
	console.log(`${status.padEnd(13)} ${patch.padEnd(28)} ${path}${detail ? `  ${detail}` : ''}`);
}
const counts = rows.reduce((total, row) => ({ ...total, [row[2]]: (total[row[2]] ?? 0) + 1 }), {});
console.log(
	`\n${rows.length} 段：${Object.entries(counts)
		.map(([key, value]) => `${key} ${value}`)
		.join('、')}${dryRun ? '（dry-run）' : ''}`,
);
if (failed) {
	console.error('存在冲突：按 docs/plans/INTEGRATION.md §4 手工合并后重新运行 `git apply --check`。');
	process.exit(1);
}
