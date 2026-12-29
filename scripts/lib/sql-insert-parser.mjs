/**
 * 迁移 SQL 的极简 INSERT 解析器（零依赖）。
 *
 * 只服务于防漂移检查脚本：把 `V*.sql` 里的 `INSERT [IGNORE] INTO t (cols) VALUES (...)...`
 * 解析成结构化行，供权限、菜单、表数等断言使用。不追求完整 SQL 语法，遇到
 * `DELIMITER`、存储过程、`UPDATE`/`DELETE` 一律忽略。
 *
 * 值保留原始字面量（去掉引号），`NULL` 表示为 null，函数调用（如 CURRENT_TIMESTAMP）
 * 原样保留字符串，由调用方决定如何比较。
 */

/**
 * @param {string} text SQL 文本
 * @returns {Array<{table: string, columns: string[], rows: Array<Record<string, string|null>>}>}
 */
export function parseInserts(text) {
	const inserts = [];
	const head = /INSERT\s+(?:IGNORE\s+)?INTO\s+`?([A-Za-z0-9_]+)`?\s*\(([^)]*)\)\s*VALUES\s*/gi;
	let match;
	while ((match = head.exec(text))) {
		const columns = match[2]
			.split(',')
			.map((column) => column.trim().replace(/`/g, ''))
			.filter(Boolean);
		const { tuples, end } = parseTuples(text, head.lastIndex);
		inserts.push({
			table: match[1],
			columns,
			rows: tuples.map((tuple) => {
				const row = {};
				columns.forEach((column, index) => {
					row[column] = tuple[index] === undefined ? null : tuple[index];
				});
				return row;
			}),
		});
		head.lastIndex = end;
	}
	return inserts;
}

/** 把某张表的所有 INSERT 展开成行数组，列缺失时补 null。 */
export function rowsOf(inserts, table) {
	return inserts.filter((insert) => insert.table === table).flatMap((insert) => insert.rows);
}

function parseTuples(text, start) {
	const tuples = [];
	let index = start;
	while (index < text.length) {
		const char = text[index];
		if (char === ';') {
			index += 1;
			break;
		}
		if (char === ',' || /\s/.test(char)) {
			index += 1;
			continue;
		}
		if (char !== '(') break;
		const tuple = parseTuple(text, index + 1);
		tuples.push(tuple.values);
		index = tuple.end;
	}
	return { tuples, end: index };
}

function parseTuple(text, start) {
	const values = [];
	let current = '';
	let quoted = false;
	let depth = 0;
	let index = start;
	while (index < text.length) {
		const char = text[index];
		if (quoted) {
			if (char === '\\') {
				current += text[index + 1];
				index += 2;
				continue;
			}
			if (char === "'") {
				if (text[index + 1] === "'") {
					current += "'";
					index += 2;
					continue;
				}
				quoted = false;
				index += 1;
				continue;
			}
			current += char;
			index += 1;
			continue;
		}
		if (char === "'") {
			quoted = true;
			index += 1;
			continue;
		}
		if (char === '(') {
			depth += 1;
			current += char;
			index += 1;
			continue;
		}
		if (char === ')') {
			if (depth > 0) {
				depth -= 1;
				current += char;
				index += 1;
				continue;
			}
			values.push(normalize(current));
			return { values, end: index + 1 };
		}
		if (char === ',' && depth === 0) {
			values.push(normalize(current));
			current = '';
			index += 1;
			continue;
		}
		current += char;
		index += 1;
	}
	throw new Error(`未闭合的 VALUES 元组（偏移 ${start}）`);
}

function normalize(raw) {
	const value = raw.trim();
	if (!value) return null;
	if (/^NULL$/i.test(value)) return null;
	return value;
}
