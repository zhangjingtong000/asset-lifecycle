#!/usr/bin/env node
/**
 * 扫描 web 层控制器：找出「一次请求写多张表」的写端点，并标注事务归属。
 *
 * 判定规则（保守）：
 *   1. 方法必须有 @PostMapping / @PutMapping / @DeleteMapping / @PatchMapping；
 *   2. 方法体内直接调用 Mapper（形如 xxxMapper.method(...)）；
 *   3. 方法名属于写操作白名单前缀（insert/update/delete/set/add/save/mark/batch/remove）；
 *   4. 写调用涉及 >= 2 个不同的 Mapper 变量 = 直接多表写（必须自带事务）。
 *
 * 另列出两类「事务由 Service 承担」的路径：Controller 调用 Service 的写方法，
 * 以及单表写端点（同样给出调用点，便于人工判断是否需要事务）。
 *
 * 用法：node scripts/scan-multi-write-endpoints.mjs [--json]
 */
import { readdirSync, readFileSync } from 'node:fs';
import { join, dirname } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');
const webDir = join(root, 'server', 'src', 'main', 'java', 'com', 'yuanhang', 'asset', 'web');
const serviceDirs = [
  join(root, 'server', 'src', 'main', 'java', 'com', 'yuanhang', 'asset', 'asset', 'service'),
  join(root, 'server', 'src', 'main', 'java', 'com', 'yuanhang', 'asset', 'system'),
  join(root, 'server', 'src', 'main', 'java', 'com', 'yuanhang', 'asset', 'common', 'ai'),
];

const WRITE_PREFIX = /^(insert|update|delete|set|add|save|mark|batch|remove|increment|create|reset)/i;

/** 从 start 起找到方法体左大括号，跳过字符串/字符字面量（注解路径里的 "{id}" 会误导）。 */
function findBodyBrace(src, start) {
  let quote = null;
  for (let i = start; i < src.length; i++) {
    const ch = src[i];
    if (quote) {
      if (ch === '\\') i++;
      else if (ch === quote) quote = null;
      continue;
    }
    if (ch === '"' || ch === "'") { quote = ch; continue; }
    if (ch === '{') return i;
    if (ch === ';') return -1;
  }
  return -1;
}

/** 从方法体左大括号配平取方法体源码。 */
function sliceBody(src, braceIdx) {
  let depth = 0;
  for (let j = braceIdx; j < src.length; j++) {
    const ch = src[j];
    if (ch === '{') depth++;
    else if (ch === '}') {
      depth--;
      if (depth === 0) return { body: src.slice(braceIdx + 1, j) };
    }
  }
  return null;
}

/** 方法名：注解之后、方法体之前的最后一段标识符。 */
function methodName(src, start, braceIdx) {
  const head = src.slice(start, braceIdx);
  const sig = head.match(/\b(?:public|private|protected|static|final|\s)+[\w<>\[\],.?\s]+?\s+([A-Za-z_$][\w$]*)\s*\(/g);
  if (sig && sig.length) {
    const last = sig[sig.length - 1].match(/([A-Za-z_$][\w$]*)\s*\($/);
    if (last) return last[1];
  }
  return '(?)';
}

/** Service 类 → { 方法名: 是否带 @Transactional } */
function scanServiceTx() {
  const map = new Map();
  for (const dir of serviceDirs) {
    let files = [];
    try { files = readdirSync(dir).filter((f) => f.endsWith('Service.java') || f.endsWith('.java')); }
    catch { continue; }
    for (const file of files) {
      const src = readFileSync(join(dir, file), 'utf8');
      const cls = (src.match(/class\s+(\w+)/) || [, file.replace('.java', '')])[1];
      const methods = new Map();
      const re = /@Transactional\b[^\n]*\n([\s\S]{0,300}?)\b(?:public|protected)\s+[\w<>\[\],.?\s]+\s+(\w+)\s*\(/g;
      let m;
      while ((m = re.exec(src))) {
        methods.set(m[2], true);
      }
      map.set(cls, methods);
    }
  }
  return map;
}

const serviceTx = scanServiceTx();
const rows = [];
for (const file of readdirSync(webDir).filter((f) => f.endsWith('Controller.java'))) {
  const src = readFileSync(join(webDir, file), 'utf8');
  const classTx = /@Transactional\b[\s\S]{0,200}?public\s+class/.test(src);
  const re = /@(?:Post|Put|Delete|Patch)Mapping\b[^\n]*/g;
  let m;
  while ((m = re.exec(src))) {
    const start = m.index;
    const braceIdx = findBodyBrace(src, start);
    if (braceIdx < 0) continue;
    const sliced = sliceBody(src, braceIdx);
    if (!sliced) continue;
    const { body } = sliced;
    const name = methodName(src, start, braceIdx);
    const path = (m[0].match(/["']([^"']*)["']/) || [, ''])[1];

    const calls = [...body.matchAll(/\b([a-z]\w*Mapper)\.(\w+)\s*\(/g)].map((c) => ({
      mapper: c[1], method: c[2],
    }));
    const writes = calls.filter((c) => WRITE_PREFIX.test(c.method));
    const directMappers = [...new Set(writes.map((w) => w.mapper))];

    const svcCalls = [...body.matchAll(/\b([a-z]\w*Service)\.(\w+)\s*\(/g)].map((c) => {
      const wanted = c[1].charAt(0).toUpperCase() + c[1].slice(1);
      const key = [...serviceTx.keys()].find((k) => k === wanted || k.endsWith(wanted));
      const tx = key && serviceTx.get(key) ? serviceTx.get(key).get(c[2]) === true : null;
      return { service: c[1], method: c[2], tx };
    }).filter((c) => c.service !== 'tokenService'
      && /^(insert|update|delete|set|add|save|mark|batch|remove|increment|create|reset|register|giveBack|approve|transfer|complete|report|import|dispatch|changePassword|generate|finish|settle)/i.test(c.method));

    // 方法/类上的 @Transactional
    const methodTx = /@Transactional\b[^\n]*\n\s*(?:@[^\n]*\n\s*)*(?:public|private|protected)/.test(
      src.slice(start, braceIdx),
    ) || classTx;

    if (directMappers.length >= 2) {
      rows.push({
        kind: 'direct-multi-table', file, method: name, route: path,
        mappers: directMappers, writes: writes.map((w) => `${w.mapper}.${w.method}`),
        tx: methodTx, line: src.slice(0, start).split('\n').length,
      });
    } else if (svcCalls.length) {
      rows.push({
        kind: 'via-service', file, method: name, route: path,
        serviceCalls: svcCalls, tx: methodTx, line: src.slice(0, start).split('\n').length,
      });
    } else if (writes.length) {
      rows.push({
        kind: 'single-table-write', file, method: name, route: path,
        mappers: directMappers, writes: writes.map((w) => `${w.mapper}.${w.method}`),
        tx: methodTx, line: src.slice(0, start).split('\n').length,
      });
    }
  }
}

rows.sort((a, b) => (a.file + a.method < b.file + b.method ? -1 : 1));

if (process.argv.includes('--json')) {
  console.log(JSON.stringify(rows, null, 2));
  process.exit(0);
}

const direct = rows.filter((r) => r.kind === 'direct-multi-table');
const viaSvc = rows.filter((r) => r.kind === 'via-service');
const single = rows.filter((r) => r.kind === 'single-table-write');

console.log(`一、Controller 直接写多表（>=2 个不同 Mapper 的写调用）：${direct.length} 个`);
for (const r of direct) {
  console.log(`  - ${r.file.replace('Controller.java', '')}.${r.method} [${r.route}] L${r.line} ` +
    `@Transactional=${r.tx ? '有' : '缺'}`);
  console.log(`      ${r.writes.join(' , ')}`);
}
if (!direct.length) console.log('  （无：多表写已全部收敛到带事务的 Service）');

console.log(`\n二、经 Service 的写路径（事务看 Service 方法）：${viaSvc.length} 个`);
for (const r of viaSvc) {
  const calls = r.serviceCalls.map((c) => `${c.service}.${c.method}[${c.tx === true ? '事务' : c.tx === false ? '无事务' : '未解析'}]`);
  console.log(`  - ${r.file.replace('Controller.java', '')}.${r.method} [${r.route}] -> ${calls.join(' , ')}`);
}

console.log(`\n三、Controller 直接单表写端点：${single.length} 个`);
for (const r of single) {
  console.log(`  - ${r.file.replace('Controller.java', '')}.${r.method} [${r.route}] ` +
    `${r.writes.join(' , ')} @Transactional=${r.tx ? '有' : '无'}`);
}
console.log(`\n合计写端点：${rows.length} 个；直接多表写 ${direct.length} 个；经 Service ${viaSvc.length} 个；单表直写 ${single.length} 个。`);
