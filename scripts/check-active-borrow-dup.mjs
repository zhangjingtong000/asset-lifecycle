#!/usr/bin/env node
/**
 * 诊断 / 清洗「同一资产多条在借记录」脏数据 —— `V2__borrow_active_unique.sql` 的升级前置检查。
 *
 * 为什么需要它：V2 迁移给 asset_borrow 加条件生成列 active_asset_id（在借行 = asset_id，
 * 已归还行 = NULL）并建唯一索引 uk_borrow_active。若库里已经存在同一资产的两条 status='0'
 * 记录，建唯一索引会失败、迁移抛错、启动中止。本脚本就是上线前用来确认「库里够不够干净」，
 * 以及（显式加 --fix 时）把重复的在借记录收敛成一条。
 *
 * 两档处理（默认只读）：
 *   1. 只报告（默认）：列出哪些 asset_id 有多条在借记录、分别是哪几个 borrow_id；有重复时退出码 1。
 *   2. `--fix`：对每个重复资产保留一条（borrow_time 最早、borrow_id 最小的那条），
 *      其余置为「已归还」——只改状态字段，绝不物理删除；逐条打印被改动的 borrow_id。
 *      改完会重新查一遍库确认已收敛。
 *
 * 手工脚本，不接入启动流程：迁移期静默改写历史数据比启动失败更危险，改与不改必须由人决定。
 * 也刻意不依赖 active_asset_id（迁移前的库没有这一列），只用 status 判定。
 *
 * 用法：
 *   node scripts/check-active-borrow-dup.mjs                 # 默认 H2 文件库 server/data/assetmgmt
 *   node scripts/check-active-borrow-dup.mjs --fix           # 报告 + 收敛（改状态为已归还）
 *   node scripts/check-active-borrow-dup.mjs --url "jdbc:h2:file:D:/data/assetmgmt;MODE=MySQL"
 *   node scripts/check-active-borrow-dup.mjs --mysql         # 走 mysql 客户端（读 MYSQL_* 环境变量）
 *   node scripts/check-active-borrow-dup.mjs --h2-jar C:/path/h2-2.4.240.jar
 *
 * H2 模式需要 JDBC 驱动 jar（默认在 ~/.m2 里找；找不到时用 H2_JAR 或 --h2-jar 指定）。
 * H2 文件库是单进程独占的：脚本运行前请先停掉应用（scripts/stop.sh），否则会因文件锁失败。
 * MySQL 模式读 MYSQL_HOST / MYSQL_PORT / MYSQL_USER(NAME) / MYSQL_PASSWORD / MYSQL_DB(ATABASE)，
 * 口令通过 MYSQL_PWD 传给客户端，不出现在命令行与日志里。
 */

import { spawnSync } from 'node:child_process'
import { existsSync, readFileSync, readdirSync, rmSync, writeFileSync } from 'node:fs'
import { homedir, tmpdir } from 'node:os'
import { dirname, join, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'

const REPO_ROOT = resolve(dirname(fileURLToPath(import.meta.url)), '..')
const ACTIVE = '0'
const RETURNED = '1'
const MARK = 'check-active-borrow-dup'

// 只取数字与时间戳列：无自由文本，CSV/TSV 分隔符不会被内容破坏
const COLUMNS = 'borrow_id, asset_id, user_id, borrow_time'
const ACTIVE_ORDER = 'ORDER BY asset_id, borrow_time, borrow_id'

function usage() {
  return `用法: node scripts/check-active-borrow-dup.mjs [选项]

  默认              报告模式（只读）：列出有多条在借记录的 asset_id 及其 borrow_id
  --fix             收敛模式：每个重复资产保留一条（最早的），其余标记为已归还（不删除）
  --url <jdbcUrl>   H2 连接串，默认 jdbc:h2:file:<repo>/server/data/assetmgmt;MODE=MySQL;CASE_INSENSITIVE_IDENTIFIERS=TRUE
  --h2-jar <path>   H2 JDBC 驱动 jar（默认在 ~/.m2 里找，也认环境变量 H2_JAR）
  --h2-user <u>     H2 用户名，默认 sa
  --h2-password <p> H2 口令，默认空
  --mysql           走 mysql 客户端（MYSQL_HOST/MYSQL_PORT/MYSQL_USERNAME/MYSQL_PASSWORD/MYSQL_DATABASE）
  -h, --help        显示本帮助`
}

function parseArgs(argv) {
  const opts = {
    fix: false,
    mysql: false,
    url: null,
    h2Jar: null,
    h2User: process.env.H2_USER || 'sa',
    h2Password: process.env.H2_PASSWORD || '',
    help: false,
  }
  for (let i = 0; i < argv.length; i++) {
    const arg = argv[i]
    switch (arg) {
      case '--fix':
        opts.fix = true
        break
      case '--mysql':
        opts.mysql = true
        break
      case '--url':
        opts.url = argv[++i]
        break
      case '--h2-jar':
        opts.h2Jar = argv[++i]
        break
      case '--h2-user':
        opts.h2User = argv[++i]
        break
      case '--h2-password':
        opts.h2Password = argv[++i]
        break
      case '-h':
      case '--help':
        opts.help = true
        break
      default:
        fail(`未知参数：${arg}`)
    }
  }
  if (opts.url && /^jdbc:mysql/i.test(opts.url)) {
    fail('本脚本的 --url 只接受 H2 连接串；MySQL 请用 --mysql，连接参数走 MYSQL_* 环境变量。')
  }
  return opts
}

function fail(message) {
  console.error(`[check-active-borrow-dup] ${message}`)
  process.exit(2)
}

function info(message) {
  console.log(`[check-active-borrow-dup] ${message}`)
}

// ── H2：java + org.h2.tools.RunScript，查询结果走 CSVWRITE 落临时文件再读回 ──

function findH2Jar(explicit) {
  if (explicit) {
    return existsSync(explicit) ? explicit : fail(`指定的 H2 jar 不存在：${explicit}`)
  }
  if (process.env.H2_JAR && existsSync(process.env.H2_JAR)) {
    return process.env.H2_JAR
  }
  const root = join(homedir(), '.m2', 'repository', 'com', 'h2database', 'h2')
  if (!existsSync(root)) {
    return null
  }
  const versions = readdirSync(root).filter((v) => /^\d/.test(v))
  versions.sort((a, b) => {
    const pa = a.split('.').map(Number)
    const pb = b.split('.').map(Number)
    for (let i = 0; i < Math.max(pa.length, pb.length); i++) {
      const d = (pa[i] || 0) - (pb[i] || 0)
      if (d !== 0) return d
    }
    return 0
  })
  for (let i = versions.length - 1; i >= 0; i--) {
    const jar = join(root, versions[i], `h2-${versions[i]}.jar`)
    if (existsSync(jar)) {
      return jar
    }
  }
  return null
}

function defaultH2Url() {
  const dbDir = join(REPO_ROOT, 'server', 'data', 'assetmgmt').split('\\').join('/')
  return `jdbc:h2:file:${dbDir};MODE=MySQL;CASE_INSENSITIVE_IDENTIFIERS=TRUE`
}

function h2FilePath(url) {
  const m = /^jdbc:h2:(?:file|mem):([^;]+)/i.exec(url)
  return m ? m[1] : null
}

function runH2Script(sql, opts) {
  const h2Jar = findH2Jar(opts.h2Jar)
  if (!h2Jar) {
    fail(
      '未找到 H2 JDBC 驱动（~/.m2/repository/com/h2database/h2/**/h2-*.jar）。\n' +
        '  用 --h2-jar <path> 或环境变量 H2_JAR 指定；或在 server 下执行 mvn -q package 后重试。\n' +
        '  库在 MySQL 上时改用 --mysql。'
    )
  }
  const script = join(tmpdir(), `dup-check-${process.pid}-${Date.now()}.sql`)
  writeFileSync(script, sql, 'utf8')
  const result = spawnSync(
    'java',
    ['-cp', h2Jar, 'org.h2.tools.RunScript', '-url', opts.url, '-user', opts.h2User,
      '-password', opts.h2Password, '-script', script],
    { encoding: 'utf8' }
  )
  rmSync(script, { force: true })
  if (result.error) {
    fail(`调用 java 失败：${result.error.message}（H2 模式需要 JDK/JRE 17+）`)
  }
  const stderr = (result.stderr || '').trim()
  if (result.status !== 0) {
    if (/Database may be already in use|locked by another process|Unable to open|Timeout trying to lock/i.test(stderr)) {
      fail('H2 文件库被占用：先停掉应用（scripts/stop.sh）再跑本脚本，H2 同一库不允许两个进程同时打开。')
    }
    fail(`执行 SQL 失败（exit ${result.status}）：\n${stderr}`)
  }
  return stderr
}

function queryH2(selectSql, opts) {
  const csv = join(tmpdir(), `dup-check-${process.pid}-${Date.now()}.csv`).split('\\').join('/')
  const inner = selectSql.replace(/'/g, "''")
  const wrapper = `CALL CSVWRITE('${csv}', '${inner}', 'charset=UTF-8 fieldSeparator=,');`
  runH2Script(wrapper, opts)
  const text = existsSync(csv) ? readFileSync(csv, 'utf8').trim() : ''
  rmSync(csv, { force: true })
  return text
}

// ── MySQL：mysql 客户端 + --batch（TSV），口令走 MYSQL_PWD ──

function mysqlConfig() {
  const env = process.env
  return {
    host: env.MYSQL_HOST || 'localhost',
    port: env.MYSQL_PORT || '3306',
    user: env.MYSQL_USERNAME || env.MYSQL_USER || 'asset',
    password: env.MYSQL_PASSWORD || '',
    database: env.MYSQL_DATABASE || env.MYSQL_DB || 'asset_mgmt',
  }
}

function queryMysql(selectSql) {
  const cfg = mysqlConfig()
  const result = spawnSync(
    'mysql',
    ['-h', cfg.host, '-P', cfg.port, '-u', cfg.user, '--default-character-set=utf8mb4',
      '--batch', '--raw', '--skip-column-names', cfg.database, '-e', selectSql],
    { encoding: 'utf8', env: { ...process.env, MYSQL_PWD: cfg.password } }
  )
  if (result.error) {
    fail(`调用 mysql 客户端失败：${result.error.message}。也可用 mysql CLI 手工执行本脚本注释里的查询。`)
  }
  if (result.status !== 0) {
    fail(`查询失败（exit ${result.status}）：\n${(result.stderr || '').trim()}`)
  }
  return (result.stdout || '').trim()
}

function runMysqlStatements(sql) {
  const cfg = mysqlConfig()
  const result = spawnSync(
    'mysql',
    ['-h', cfg.host, '-P', cfg.port, '-u', cfg.user, '--default-character-set=utf8mb4',
      '--batch', cfg.database, '-e', sql],
    { encoding: 'utf8', env: { ...process.env, MYSQL_PWD: cfg.password } }
  )
  if (result.error) {
    fail(`调用 mysql 客户端失败：${result.error.message}`)
  }
  if (result.status !== 0) {
    fail(`更新失败（exit ${result.status}）：\n${(result.stderr || '').trim()}`)
  }
}

// ── 通用 ──

/** 把 CSV/TSV 文本切成单元格；支持 H2 CSVWRITE 的双引号包裹与 "" 转义。 */
function toCells(text) {
  if (!text) {
    return []
  }
  const lines = text.split(/\r?\n/).filter((line) => line.length > 0)
  const parseLine = (line) => {
    const cells = []
    let cell = ''
    let quoted = false
    for (let i = 0; i < line.length; i++) {
      const ch = line[i]
      if (quoted) {
        if (ch === '"' && line[i + 1] === '"') {
          cell += '"'
          i++
        } else if (ch === '"') {
          quoted = false
        } else {
          cell += ch
        }
      } else if (ch === '"') {
        quoted = true
      } else if (ch === ',' || ch === '\t') {
        cells.push(cell.trim())
        cell = ''
      } else {
        cell += ch
      }
    }
    cells.push(cell.trim())
    return cells
  }
  const rows = lines.map(parseLine)
  // H2 的 CSVWRITE 会先写一行列名；MySQL 侧用 --skip-column-names 不带表头
  if (rows.length > 0 && /^(borrow_id|asset_id)/i.test(rows[0][0] || '')) {
    rows.shift()
  }
  return rows
}

function toRows(cells) {
  return cells.map((columns) => {
    if (columns.length < 4) {
      fail(`无法解析查询结果行：${columns.join(',')}`)
    }
    return { borrowId: columns[0], assetId: columns[1], userId: columns[2], borrowTime: columns[3] }
  })
}

function buildBackend(opts) {
  if (opts.mysql) {
    const cfg = mysqlConfig()
    return {
      name: 'MySQL',
      target: `${cfg.host}:${cfg.port}/${cfg.database}（用户 ${cfg.user}）`,
      query: (sql) => toCells(queryMysql(sql)),
      exec: (sql) => runMysqlStatements(sql),
    }
  }
  const url = opts.url || defaultH2Url()
  const filePath = h2FilePath(url)
  if (filePath && !existsSync(`${filePath}.mv.db`)) {
    fail(`H2 库文件不存在：${filePath}.mv.db。确认路径，或先让应用启动一次建库。`)
  }
  return {
    name: 'H2',
    target: url,
    query: (sql) => toCells(queryH2(sql, { ...opts, url })),
    exec: (sql) => runH2Script(sql, { ...opts, url }),
  }
}

function groupDuplicates(rows) {
  const byAsset = new Map()
  for (const row of rows) {
    if (!byAsset.has(row.assetId)) {
      byAsset.set(row.assetId, [])
    }
    byAsset.get(row.assetId).push(row)
  }
  // 查询已按 (asset_id, borrow_time, borrow_id) 排序：每组第一条即最早的那条
  const dups = []
  for (const [assetId, group] of byAsset) {
    if (group.length > 1) {
      dups.push({ assetId, keep: group[0], extras: group.slice(1) })
    }
  }
  dups.sort((a, b) => Number(a.assetId) - Number(b.assetId))
  return dups
}

function main() {
  const opts = parseArgs(process.argv.slice(2))
  if (opts.help) {
    console.log(usage())
    return 0
  }
  const backend = buildBackend(opts)
  info(`目标库：${backend.name} ${backend.target}`)
  info(opts.fix ? '模式：--fix（多余在借记录标记为已归还，不物理删除）' : '模式：只报告（默认，不写库）')

  const selectSql = `SELECT ${COLUMNS} FROM asset_borrow WHERE status = '${ACTIVE}' ${ACTIVE_ORDER}`
  const rows = toRows(backend.query(selectSql))
  const dups = groupDuplicates(rows)

  if (rows.length === 0) {
    info('asset_borrow 里没有在借记录（status=0），无需清洗。')
    return 0
  }
  info(`在借记录共 ${rows.length} 条，涉及资产 ${new Set(rows.map((r) => r.assetId)).size} 个。`)

  if (dups.length === 0) {
    info('未发现同一资产多条在借记录：V2__borrow_active_unique.sql 的唯一索引可以正常建立。')
    return 0
  }

  console.log('')
  console.log(`发现 ${dups.length} 个资产存在多条在借记录：`)
  for (const dup of dups) {
    const list = [dup.keep, ...dup.extras]
      .map((row) => `borrow_id=${row.borrowId}(user_id=${row.userId}, borrow_time=${row.borrowTime})`)
      .join('，')
    console.log(`  asset_id=${dup.assetId}：在借 ${dup.extras.length + 1} 条 → ${list}`)
  }
  console.log('')

  if (!opts.fix) {
    info('只报告模式：未修改任何数据。确认后加 --fix 收敛（保留每个资产最早的一条，其余标记为已归还）。')
    info('跳过清洗直接升级会因 uk_borrow_active 唯一索引冲突而失败，并中止启动。')
    return 1
  }

  const demoted = dups.flatMap((dup) => dup.extras)
  // 逐条改，条件里带 status='0'：重复执行安全，跑完一遍后残留的重复会自己消失
  const statements = demoted
    .map(
      (row) =>
        `UPDATE asset_borrow SET status = '${RETURNED}', ` +
        'actual_return = COALESCE(actual_return, CURRENT_TIMESTAMP), ' +
        `update_time = CURRENT_TIMESTAMP, update_by = '${MARK}' ` +
        `WHERE borrow_id = ${Number(row.borrowId)} AND status = '${ACTIVE}';`
    )
    .join('\n')
  backend.exec(statements)

  info(`发出 ${demoted.length} 条 UPDATE（status='${ACTIVE}' → '${RETURNED}'）。`)

  // 回读确认：被改的这几条确实是已归还，且库里不再有重复在借
  const ids = demoted.map((row) => Number(row.borrowId)).join(',')
  const after = toRows(backend.query(selectSql))
  const remaining = groupDuplicates(after)
  const check = backend.query(`SELECT borrow_id, status FROM asset_borrow WHERE borrow_id IN (${ids})`)
  const returnedIds = new Set(
    check.filter((cells) => cells.length >= 2 && cells[1] === RETURNED).map((cells) => cells[0])
  )

  console.log('')
  for (const row of demoted) {
    const ok = returnedIds.has(row.borrowId) ? 'status=1 已确认' : '未确认，请复查'
    console.log(`  已置为已归还：borrow_id=${row.borrowId} asset_id=${row.assetId} user_id=${row.userId}（${ok}）`)
  }
  console.log('')

  if (remaining.length > 0) {
    fail(`仍有 ${remaining.length} 个资产的在借记录多于 1 条，请复查后重跑 --fix。`)
  }
  info('清洗完成：现在每个资产至多一条在借记录，可以执行 V2__borrow_active_unique.sql。')
  info('注意：本次只改了 asset_borrow.status，未动 asset_info.status（每个资产仍保留一条在借，资产仍为借出态）。')
  return 0
}

process.exitCode = main()
