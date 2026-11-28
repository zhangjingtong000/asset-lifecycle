import { test, expect } from '@playwright/test'

const ADMIN = { username: 'admin', password: 'admin123' }
const USER = { username: 'zhangsan', password: '123456' }
const API_BASE = process.env.BASE_URL || 'http://localhost:8080'

async function login(page, account) {
  await page.goto('/#/login')
  await page.getByPlaceholder('用户名').fill(account.username)
  await page.getByPlaceholder('密码').fill(account.password)
  await page.getByRole('button', { name: '登 录' }).click()
  await page.waitForURL(/#\/dashboard/)
  await page.getByText('资产管理').first().waitFor()
}

function attachWatchers(page, issues) {
  page.on('console', msg => {
    if (msg.type() === 'error') issues.push(`console: ${msg.text()}`)
  })
  page.on('pageerror', err => issues.push(`pageerror: ${err.message}`))
  page.on('requestfailed', req => {
    const url = req.url()
    if (!url.includes('favicon')) issues.push(`requestfailed: ${url}`)
  })
  page.on('response', resp => {
    if (resp.status() >= 400) issues.push(`http${resp.status()}: ${resp.url()}`)
  })
}

async function apiToken(account = ADMIN) {
  const resp = await fetch(`${API_BASE}/auth/login`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(account)
  })
  const body = await resp.json()
  return body.data.token
}

async function apiList(token, path, keyword) {
  const resp = await fetch(`${API_BASE}${path}/list?size=50&keyword=${encodeURIComponent(keyword)}`, {
    headers: { Authorization: `Bearer ${token}` }
  })
  const body = await resp.json()
  if (!body.data) {
    console.warn(`[apiList DEBUG] ${path} status=${resp.status} body=${JSON.stringify(body).slice(0, 200)}`)
  }
  return body.data.records
}

/** 测试自清理：测试绝不污染种子数据 */
async function cleanup(token, path, idField, records) {
  const ids = records.map(r => r[idField])
  if (ids.length) {
    await fetch(`${API_BASE}${path}/${ids.join(',')}`, {
      method: 'DELETE',
      headers: { Authorization: `Bearer ${token}` }
    })
  }
}

test('数据看板：统计卡与图表渲染', async ({ page }) => {
  const issues = []
  attachWatchers(page, issues)
  await login(page, ADMIN)
  await page.goto('/#/dashboard')
  await page.locator('.stat-value').first().waitFor()

  // 4 个统计卡都有值
  const stats = page.locator('.stat-value')
  await expect(stats).toHaveCount(4)
  for (let i = 0; i < 4; i++) {
    await expect(stats.nth(i)).not.toHaveText('')
  }
  // 4 个 ECharts 图表都已初始化出画布
  await expect(page.locator('#statusChart canvas')).toBeVisible()
  await expect(page.locator('#categoryChart canvas')).toBeVisible()
  await expect(page.locator('#repairChart canvas')).toBeVisible()
  await expect(page.locator('#depreChart canvas')).toBeVisible()

  // 深色面板坐标断言：落款必须在面板内、面板不得侵入下一排（回归防护：等高失效曾致遮挡）
  const panelBox = await page.locator('.dark-panel').boundingBox()
  const footBox = await page.locator('.dark-foot').boundingBox()
  const nextRow = await page.locator('#statusChart').boundingBox()
  expect(footBox.y + footBox.height).toBeLessThanOrEqual(panelBox.y + panelBox.height + 1)
  expect(panelBox.y + panelBox.height).toBeLessThanOrEqual(nextRow.y + 2)

  await page.screenshot({ path: 'report/c1-dashboard.png', fullPage: true })

  expect(issues, issues.join('\n')).toEqual([])
})

test('盘点执行流（生成明细 → 核录盘亏 → 完成汇总）', async ({ page }) => {
  const issues = []
  attachWatchers(page, issues)
  const marker = `盘点验证${Date.now()}`
  const token = await apiToken()
  let checkId = null
  try {
    // 建单 + 生成明细
    const created = await fetch(`${API_BASE}/asset/check`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` },
      body: JSON.stringify({ checkName: marker, checkTime: '2026-09-04' })
    })
    const list = await apiList(token, '/asset/check', marker)
    checkId = list[0].checkId
    const genResp = await fetch(`${API_BASE}/asset/check/${checkId}/generate`, {
      method: 'POST', headers: { Authorization: `Bearer ${token}` }
    })
    const genBody = await genResp.json()
    const activeCount = (await apiList(token, '/asset/info', '')).filter(a => a.status !== '3').length
    expect(genBody.data.generated).toBe(activeCount) // 明细 = 当前全部未报废资产

    // 核录差异：1 条缺失（盘亏）、1 条实盘"正常"（判相符）、1 条实盘与账面状态不符（状态异常）
    let details = await (await fetch(`${API_BASE}/asset/check/${checkId}/details`, {
      headers: { Authorization: `Bearer ${token}` }
    })).json()
    async function record(detailId, actualStatus) {
      const resp = await fetch(`${API_BASE}/asset/check/detail`, {
        method: 'PUT',
        headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` },
        body: JSON.stringify({ detailId, actualStatus, remark: '流水线核录' })
      })
      expect((await resp.json()).code).toBe(0)
    }
    await record(details.data[0].detailId, '缺失')
    await record(details.data[1].detailId, '正常')
    await record(details.data[2].detailId, '借出') // 账面"在用"实盘"借出" → 状态异常

    // 完成盘点 → 差异统计（对账：分类之和 == 总数）
    const finResp = await fetch(`${API_BASE}/asset/check/${checkId}/finish`, {
      method: 'PUT', headers: { Authorization: `Bearer ${token}` }
    })
    const finished = (await finResp.json()).data
    expect(finished.totalCount).toBe(activeCount)
    expect(finished.matchedCount).toBe(activeCount - 2) // 其余全部未动 + 1 条"正常"
    expect(finished.missingCount).toBe(1)
    expect(finished.abnormalCount).toBe(1)
    expect(finished.matchedCount + finished.missingCount + finished.abnormalCount)
      .toBe(finished.totalCount)
    expect(finished.status).toBe('1')

    // UI：报告可打开
    await login(page, ADMIN)
    await page.goto('/#/asset/check')
    await page.locator('.el-table__row').first().waitFor()
    const row = page.getByRole('row', { name: new RegExp(marker) })
    await expect(row).toBeVisible()
    await row.getByRole('button', { name: '盘点报告' }).click()
    // 动态对账：并行用例可能临时增减资产，以生成时的 activeCount 为基准
    await expect(page.getByRole('dialog')).toContainText(`账实相符 ${activeCount - 2}`)
    await expect(page.getByRole('dialog')).toContainText('状态异常 1')
    await page.screenshot({ path: 'report/c2-check.png', fullPage: true })
  } finally {
    if (checkId) {
      await fetch(`${API_BASE}/asset/check/${checkId}`, {
        method: 'DELETE', headers: { Authorization: `Bearer ${token}` }
      })
    }
  }

  expect(issues, issues.join('\n')).toEqual([])
})

test('折旧汇总报表与 Excel 导出', async ({ page }) => {
  const issues = []
  attachWatchers(page, issues)
  await login(page, ADMIN)
  await page.goto('/#/asset/report')
  await page.locator('.el-table__row').first().waitFor()
  // 台账至少 12 项种子资产（并行用例可能临时多建，动态容忍）
  const rowCount = await page.locator('.el-table__row').count()
  expect(rowCount).toBeGreaterThanOrEqual(12)
  await expect(page.locator('.sum-cards').first()).toContainText('¥')

  const downloadPromise = page.waitForEvent('download')
  await page.getByRole('button', { name: '导出折旧汇总 Excel' }).click()
  const download = await downloadPromise
  expect(download.suggestedFilename()).toMatch(/折旧汇总报表_\d{4}-\d{2}-\d{2}\.xlsx$/)
  await page.screenshot({ path: 'report/c3-report.png', fullPage: true })

  expect(issues, issues.join('\n')).toEqual([])
})

test('资产标签（扫码页 + 公开接口）', async ({ page, context }) => {
  const issues = []
  attachWatchers(page, issues)
  await login(page, ADMIN)
  await page.goto('/#/asset/info')
  await page.locator('.asset-card').first().waitFor()

  // 点卡片"标签" → 新窗口打开标签页，含二维码
  const popupPromise = context.waitForEvent('page')
  await page.locator('.asset-card').first().getByRole('button', { name: '标签' }).click()
  const labelPage = await popupPromise
  await labelPage.waitForURL(/#\/label\//)
  await expect(labelPage.locator('.label-card')).toBeVisible()
  await expect(labelPage.locator('img.qr')).toBeVisible()
  await expect(labelPage.locator('.asset-name')).not.toBeEmpty()
  await labelPage.screenshot({ path: 'report/c4-label.png', fullPage: true })
  await labelPage.close()

  // 公开接口无需登录可访问，且未登录时系统接口仍被拦截
  const anon = await fetch(`${API_BASE}/asset/info/code/ZC-2024-001`)
  expect(anon.status).toBe(200)
  const anonBody = await anon.json()
  expect(anonBody.data.assetName).toContain('ThinkPad')
  // 只暴露标签展示字段：价格、净值、折旧、内部 ID 一律不得出现在公开响应里
  expect(Object.keys(anonBody.data).sort()).toEqual(
    ['assetCode', 'assetName', 'category', 'custodianName', 'location', 'status'])
  for (const leaked of ['purchasePrice', 'netValue', 'monthlyDepre', 'assetId', 'custodianId', 'departmentId']) {
    expect(anonBody.data[leaked], `公开扫码接口不应返回 ${leaked}`).toBeUndefined()
  }
  const guarded = await fetch(`${API_BASE}/asset/info/list`)
  expect(guarded.status).toBe(401)

  expect(issues, issues.join('\n')).toEqual([])
})

test('维修完工结果落库 + 状态机校验', async ({ page }) => {
  const issues = []
  attachWatchers(page, issues)
  const marker = `维修验证${Date.now()}`
  const token = await apiToken()
  try {
    // 在用资产报修
    const assets = await apiList(token, '/asset/info', '碎纸机')
    const asset = assets[0]
    const resp = await fetch(`${API_BASE}/asset/repair`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` },
      body: JSON.stringify({ assetId: asset.assetId, faultDesc: marker, cost: 88 })
    })
    expect((await resp.json()).code).toBe(0)
    let assetNow = (await apiList(token, '/asset/info', '碎纸机'))[0]
    expect(assetNow.status).toBe('2') // 维修中

    // 完工：结果必须落库
    const repairs = await apiList(token, '/asset/repair', marker)
    const done = await fetch(`${API_BASE}/asset/repair/${repairs[0].repairId}/complete`, {
      method: 'PUT',
      headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` },
      body: JSON.stringify({ result: '更换刀组，恢复正常' })
    })
    expect((await done.json()).code).toBe(0)
    const after = await apiList(token, '/asset/repair', marker)
    expect(after[0].result).toBe('更换刀组，恢复正常') // 回归点：结果不再丢失
    expect(after[0].status).toBe('1')
    assetNow = (await apiList(token, '/asset/info', '碎纸机'))[0]
    expect(assetNow.status).toBe('0')

    // 状态机：对已借出资产报修必须被拒
    const borrowed = await apiList(token, '/asset/info', '笔记本')
    await fetch(`${API_BASE}/asset/borrow`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` },
      body: JSON.stringify({ assetId: borrowed[0].assetId, userId: 3, purpose: marker })
    })
    const rejectResp = await fetch(`${API_BASE}/asset/repair`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` },
      body: JSON.stringify({ assetId: borrowed[0].assetId, faultDesc: '不应被受理' })
    })
    const rejectBody = await rejectResp.json()
    expect(rejectBody.code).toBe(400)
    expect(rejectBody.message).toContain('借出')
    await page.screenshot({ path: 'report/c5-repair.png', fullPage: true })
  } finally {
    await cleanup(token, '/asset/repair', 'repairId', await apiList(token, '/asset/repair', marker))
    await cleanup(token, '/asset/borrow', 'borrowId', await apiList(token, '/asset/borrow', marker))
  }

  expect(issues, issues.join('\n')).toEqual([])
})

test('状态机：重复借用与非法报废审批被拒', async ({ page }) => {
  const issues = []
  attachWatchers(page, issues)
  const marker = `状态机验证${Date.now()}`
  const token = await apiToken()
  try {
    const assets = await apiList(token, '/asset/info', '投影仪')
    const assetId = assets[0].assetId

    // 第一次借用成功，第二次必须被拒
    const first = await fetch(`${API_BASE}/asset/borrow`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` },
      body: JSON.stringify({ assetId, userId: 3, purpose: marker })
    })
    expect((await first.json()).code).toBe(0)
    const second = await fetch(`${API_BASE}/asset/borrow`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` },
      body: JSON.stringify({ assetId, userId: 2, purpose: marker })
    })
    const secondBody = await second.json()
    expect(secondBody.code).toBe(400)
    expect(secondBody.message).toContain('借出')

    // 借出状态下批准报废必须被拒（先提交报废申请）
    await fetch(`${API_BASE}/asset/scrap`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` },
      body: JSON.stringify({ assetId, scrapReason: marker })
    })
    const scraps = await apiList(token, '/asset/scrap', marker)
    const approve = await fetch(`${API_BASE}/asset/scrap/${scraps[0].scrapId}/approve`, {
      method: 'PUT', headers: { Authorization: `Bearer ${token}` }
    })
    const approveBody = await approve.json()
    expect(approveBody.code).toBe(400)
    expect(approveBody.message).toContain('借出')

    // 资产状态未被非法流转污染
    const after = await apiList(token, '/asset/info', '投影仪')
    expect(after[0].status).toBe('1')
    await page.screenshot({ path: 'report/c6-state-machine.png', fullPage: true })
  } finally {
    await cleanup(token, '/asset/scrap', 'scrapId', await apiList(token, '/asset/scrap', marker))
    await cleanup(token, '/asset/borrow', 'borrowId', await apiList(token, '/asset/borrow', marker))
  }

  const remaining = issues.filter(i => !i.startsWith('http400'))
  expect(remaining, remaining.join('\n')).toEqual([])
})

test('盘点核录 UI 判定与后端规则一致（走真实下拉交互）', async ({ page }) => {
  const issues = []
  attachWatchers(page, issues)
  const marker = `UI核录${Date.now()}`
  const token = await apiToken()
  let checkId = null
  try {
    // 准备：API 建单并生成明细
    await fetch(`${API_BASE}/asset/check`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` },
      body: JSON.stringify({ checkName: marker, checkTime: '2026-09-04' })
    })
    checkId = (await apiList(token, '/asset/check', marker))[0].checkId
    await fetch(`${API_BASE}/asset/check/${checkId}/generate`, {
      method: 'POST', headers: { Authorization: `Bearer ${token}` }
    })

    // UI：打开执行盘点，第一行（账面"在用"）下拉选"正常（与账面一致）"
    await login(page, ADMIN)
    await page.goto('/#/asset/check')
    const listRow = page.getByRole('row', { name: new RegExp(marker) })
    await expect(listRow).toBeVisible()
    await listRow.getByRole('button', { name: '执行盘点' }).click()
    const dlg = page.getByRole('dialog')
    const detailRow = dlg.locator('.el-table__row').first()
    await detailRow.waitFor()

    await detailRow.locator('.el-select').click()
    await page.locator('.el-select-dropdown:visible .el-select-dropdown__item:visible', { hasText: '正常（与账面一致）' }).click()
    // 该行判定必须显示"正常"而非"状态异常"（钉死同谋残留）
    await expect(detailRow.locator('.el-tag')).toHaveText('正常')
    // 等核录请求往返、表格重渲染稳定后再操作下一行
    await page.waitForTimeout(600)

    // 第二行选"缺失" → 盘亏
    const secondRow = dlg.locator('.el-table__row').nth(1)
    const recResp = page.waitForResponse(
      r => r.url().includes('/asset/check/detail') && r.request().method() === 'PUT'
    )
    await secondRow.locator('.el-select').click()
    await page.locator('.el-select-dropdown:visible .el-select-dropdown__item:visible', { hasText: /^缺失$/ }).click()
    await recResp
    await expect(secondRow.locator('.el-tag')).toHaveText('盘亏')

    // 实时统计联动：相符 11（10 条默认 + 1 条正常）、盘亏 1
    await expect(dlg).toContainText('账实相符 11')
    await expect(dlg).toContainText('盘亏 1')
    await page.screenshot({ path: 'report/c7-ui-record.png', fullPage: true })
  } finally {
    if (checkId) {
      await fetch(`${API_BASE}/asset/check/${checkId}`, {
        method: 'DELETE', headers: { Authorization: `Bearer ${token}` }
      })
    }
  }

  expect(issues, issues.join('\n')).toEqual([])
})

test('登录页渲染与登录', async ({ page }) => {
  const issues = []
  attachWatchers(page, issues)

  await page.goto('/#/login')
  await page.getByPlaceholder('用户名').waitFor()
  await page.screenshot({ path: 'report/a1-login.png', fullPage: true })

  await login(page, ADMIN)
  await page.getByRole('menuitem', { name: '系统管理' }).click()
  await expect(page.getByRole('menuitem', { name: '用户管理' })).toBeVisible()
  await page.screenshot({ path: 'report/a1-home.png', fullPage: true })

  expect(issues, issues.join('\n')).toEqual([])
})

test('全路由遍历（管理员视角）', async ({ page }) => {
  const issues = []
  attachWatchers(page, issues)
  await login(page, ADMIN)

  const routes = [
    '/dashboard',
    '/asset/info', '/asset/borrow', '/asset/repair', '/asset/scrap', '/asset/check',
    '/asset/dict',
    '/biz/notice', '/system/user', '/system/role', '/system/menu', '/system/operlog'
  ]
  for (const route of routes) {
    await page.goto(`/#${route}`)
    await page.waitForTimeout(600)
    await expect(page.locator('.el-table, .asset-card, .chart').first()).toBeVisible()
    await page.screenshot({ path: `report/a2-${route.replaceAll('/', '-')}.png`, fullPage: true })
  }

  expect(issues, issues.join('\n')).toEqual([])
})

test('新增公告后列表立即出现新行', async ({ page }) => {
  const issues = []
  attachWatchers(page, issues)
  const marker = `验收公告${Date.now()}`
  const token = await apiToken()
  try {
    await login(page, ADMIN)
    await page.goto('/#/biz/notice')
    await page.locator('.el-table').waitFor()

    await page.getByRole('button', { name: '新增公告' }).click()
    const dlg = page.getByRole('dialog')
    await dlg.locator('input').first().fill(marker)
    await dlg.locator('textarea').fill('自动验收写入')
    await dlg.getByRole('button', { name: '保存' }).click()
    await page.getByText('已保存').waitFor()
    await expect(page.getByRole('row', { name: new RegExp(marker) })).toBeVisible()
  } finally {
    await cleanup(token, '/biz/notice', 'id', await apiList(token, '/biz/notice', marker))
  }

  expect(issues, issues.join('\n')).toEqual([])
})

test('编辑弹窗回填原值（公告）', async ({ page }) => {
  const issues = []
  attachWatchers(page, issues)
  const marker = `验收公告${Date.now()}`
  const token = await apiToken()
  try {
    await login(page, ADMIN)
    await page.goto('/#/biz/notice')
    await page.locator('.el-table').waitFor()

    await page.getByRole('button', { name: '新增公告' }).click()
    const dlg = page.getByRole('dialog')
    await dlg.locator('input').first().fill(marker)
    await dlg.getByRole('button', { name: '保存' }).click()
    const row = page.getByRole('row', { name: new RegExp(marker) })
    await expect(row).toBeVisible()

    await row.getByRole('button', { name: '编辑' }).click()
    await expect(dlg.locator('input').first()).toHaveValue(marker)
    await dlg.getByRole('button', { name: '取消' }).click()
  } finally {
    await cleanup(token, '/biz/notice', 'id', await apiList(token, '/biz/notice', marker))
  }

  expect(issues, issues.join('\n')).toEqual([])
})

test('删除有确认框且删除后行消失（公告）', async ({ page }) => {
  const issues = []
  attachWatchers(page, issues)
  const marker = `验收公告${Date.now()}`
  const token = await apiToken()
  try {
    await login(page, ADMIN)
    await page.goto('/#/biz/notice')
    await page.locator('.el-table').waitFor()

    await page.getByRole('button', { name: '新增公告' }).click()
    const dlg = page.getByRole('dialog')
    await dlg.locator('input').first().fill(marker)
    await dlg.getByRole('button', { name: '保存' }).click()
    const row = page.getByRole('row', { name: new RegExp(marker) })
    await expect(row).toBeVisible()

    await row.getByRole('button', { name: '删除' }).click()
    await expect(page.locator('.el-message-box')).toBeVisible()
    await page.locator('.el-message-box').getByRole('button', { name: '确定' }).click()
    await expect(page.getByRole('row', { name: new RegExp(marker) })).toHaveCount(0)
  } finally {
    await cleanup(token, '/biz/notice', 'id', await apiList(token, '/biz/notice', marker))
  }

  expect(issues, issues.join('\n')).toEqual([])
})

test('权限隔离（普通用户不可见系统管理数据）', async ({ page }) => {
  const issues = []
  attachWatchers(page, issues)

  await page.goto('/#/login')
  await page.getByPlaceholder('用户名').fill(USER.username)
  await page.getByPlaceholder('密码').fill(USER.password)
  await page.getByRole('button', { name: '登 录' }).click()
  await page.waitForURL(/#\/dashboard/)

  await page.getByRole('menuitem', { name: '资产管理' }).click()
  await expect(page.getByRole('menuitem', { name: '资产台账' })).toBeVisible()
  await expect(page.getByRole('menuitem', { name: '用户管理' })).toHaveCount(0)
  await page.screenshot({ path: 'report/a4-user-view.png', fullPage: true })

  await page.goto('/#/system/user')
  await page.waitForTimeout(800)
  await expect(page.getByText('系统管理员')).toHaveCount(0)
  await page.screenshot({ path: 'report/a4-user-forbidden.png', fullPage: true })

  const unexpected = issues.filter(
    i => !i.startsWith('http403') && !(i.startsWith('console:') && i.includes('403'))
  )
  expect(unexpected, unexpected.join('\n')).toEqual([])
})

test('资产卡片台账渲染与折旧明细', async ({ page }) => {
  const issues = []
  attachWatchers(page, issues)
  await login(page, ADMIN)
  await page.goto('/#/asset/info')
  await page.locator('.asset-card').first().waitFor()
  await page.screenshot({ path: 'report/b1-cards.png', fullPage: true })

  // 任一资产卡片的折旧明细可打开
  await page.locator('.asset-card').first().getByRole('button', { name: '折旧' }).click()
  await expect(page.getByRole('dialog')).toContainText('折旧方法')
  await page.keyboard.press('Escape')

  expect(issues, issues.join('\n')).toEqual([])
})

test('折旧试算器数值断言（10000 元 / 60 个月 / 直线法）', async ({ page }) => {
  const issues = []
  attachWatchers(page, issues)
  await login(page, ADMIN)
  await page.goto('/#/asset/info')
  await page.locator('.asset-card').first().waitFor()

  await page.getByRole('button', { name: '折旧试算器' }).click()
  const dlg = page.getByRole('dialog')
  await dlg.locator('.el-input-number input').first().fill('10000')
  await dlg.locator('.el-input-number input').nth(1).fill('60')
  await dlg.getByRole('button', { name: '开始试算' }).click()

  await expect(dlg).toContainText('直线法')
  await expect(dlg).toContainText('¥166.67')
  await expect(dlg).toContainText('当前净值¥10000')
  await page.screenshot({ path: 'report/b2-calculator.png', fullPage: true })

  expect(issues, issues.join('\n')).toEqual([])
})

test('资产新增/卡片出现/回填/删除', async ({ page }) => {
  const issues = []
  attachWatchers(page, issues)
  const marker = `验收资产${Date.now()}`
  const token = await apiToken()
  try {
    await login(page, ADMIN)
    await page.goto('/#/asset/info')
    await page.locator('.asset-card').first().waitFor()

    await page.getByRole('button', { name: '新增资产' }).click()
    const dlg = page.getByRole('dialog')
    await dlg.locator('input').first().fill(`YS-${marker}`)
    await dlg.locator('input').nth(1).fill(marker)
    await dlg.getByRole('button', { name: '保存' }).click()
    const card = page.locator('.asset-card', { hasText: marker })
    await expect(card).toBeVisible()

    await card.getByRole('button', { name: '编辑' }).click()
    await expect(dlg.locator('input').first()).toHaveValue(`YS-${marker}`)
    await dlg.getByRole('button', { name: '取消' }).click()

    await card.getByRole('button', { name: '删除' }).click()
    await expect(page.locator('.el-message-box')).toBeVisible()
    await page.locator('.el-message-box').getByRole('button', { name: '确定' }).click()
    await expect(page.locator('.asset-card', { hasText: marker })).toHaveCount(0)
  } finally {
    await cleanup(token, '/asset/info', 'assetId', await apiList(token, '/asset/info', marker))
  }

  expect(issues, issues.join('\n')).toEqual([])
})

test('借用流转（登记 → 在借 → 归还 → 资产恢复在用）', async ({ page }) => {
  const issues = []
  attachWatchers(page, issues)
  const marker = `流转验证${Date.now()}`
  const token = await apiToken()
  try {
    // 准备：通过 API 登记借用一台在用资产（投影仪）
    const assets = await apiList(token, '/asset/info', '投影仪')
    const asset = assets[0]
    const borrowResp = await fetch(`${API_BASE}/asset/borrow`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` },
      body: JSON.stringify({ assetId: asset.assetId, userId: 3, purpose: marker })
    })
    expect((await borrowResp.json()).code).toBe(0)

    await login(page, ADMIN)
    await page.goto('/#/asset/borrow')
    const row = page.getByRole('row', { name: new RegExp(marker) })
    await expect(row).toBeVisible()
    await expect(row).toContainText('在借')

    // 归还
    await row.getByRole('button', { name: '归还' }).click()
    await page.locator('.el-message-box').getByRole('button', { name: '确定' }).click()
    await expect(row).toContainText('已归还')

    // 资产状态恢复在用
    const after = await apiList(token, '/asset/info', '投影仪')
    expect(after[0].status).toBe('0')
    await page.screenshot({ path: 'report/b4-borrow.png', fullPage: true })
  } finally {
    await cleanup(token, '/asset/borrow', 'borrowId', await apiList(token, '/asset/borrow', marker))
  }

  const remaining = issues.filter(i => !i.includes('已归还'))
  expect(remaining, remaining.join('\n')).toEqual([])
})

/* ===================== 第二批：功能补充用例 ===================== */

const TAG = () => `T${Date.now().toString(36)}${Math.floor(Math.random() * 1000)}`

async function apiAddAsset(token, code, name, category = '办公设备', price = '1999') {
  const resp = await fetch(`${API_BASE}/asset/info`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` },
    body: JSON.stringify({
      assetCode: code, assetName: name, category, purchasePrice: price,
      usefulLife: 60, depreciationMethod: '1'
    })
  })
  const body = await resp.json()
  if (body.code !== 0) throw new Error(`新增资产失败: ${body.message}`)
}

test('基础数据：新增分类 → 台账下拉接字典 → 删除守卫', async ({ page }) => {
  const issues = []
  attachWatchers(page, issues)
  const token = await apiToken()
  const cat = `测试分类${TAG()}`
  async function cleanupCat() {
    const resp = await fetch(`${API_BASE}/asset/dict/category`, { headers: { Authorization: `Bearer ${token}` } })
    const items = (await resp.json()).data || []
    const hit = items.find(i => i.itemName === cat)
    if (hit) {
      await fetch(`${API_BASE}/asset/dict/category/${hit.id}`, {
        method: 'DELETE', headers: { Authorization: `Bearer ${token}` }
      })
    }
  }

  try {
  await login(page, ADMIN)
  await page.getByRole('menuitem', { name: '资产管理' }).click()
  await page.getByRole('menuitem', { name: '基础数据' }).click()

  // 新增分类
  await page.getByRole('button', { name: '新增资产分类' }).click()
  await page.getByLabel('名称').fill(cat)
  await page.getByRole('button', { name: '保存' }).click()
  await expect(page.locator('.el-table__row', { hasText: cat })).toBeVisible()

  // 台账新增表单的分类下拉来自字典
  await page.goto('/#/asset/info')
  await page.locator('.asset-card').first().waitFor()
  await page.getByRole('button', { name: '新增资产' }).click()
  const catInput = page.locator('.el-dialog .el-select').first()
  await catInput.click()
  await expect(page.locator('.el-select-dropdown__item:visible', { hasText: cat }).first()).toBeVisible()
  await page.keyboard.press('Escape')
  await page.getByRole('button', { name: '取消' }).click()

  // 删除守卫：被引用的"电子设备"不可删
  await page.goto('/#/asset/dict')
  const usedRow = page.locator('.el-table__row', { hasText: '电子设备' })
  await usedRow.getByRole('button', { name: '删除' }).click()
  await page.getByRole('button', { name: '确定' }).click()
  await expect(page.locator('.el-message').last()).toContainText('不能删除')

  await page.screenshot({ path: 'report/c8-dict.png', fullPage: true })
  // 故意触发的 400（删除守卫验证）属预期，仅在本用例内白名单
  const unexpected = issues.filter(i => !i.includes('{code: 400') && !i.includes('/asset/dict'))
  expect(unexpected, unexpected.join('\n')).toEqual([])  } finally {
    await cleanupCat()
  }
})

test('调拨流转：调拨后行更新 + 时间线出现调拨事件', async ({ page }) => {
  const issues = []
  attachWatchers(page, issues)
  const token = await apiToken()
  const code = `ZC-TEST-${TAG()}`
  const name = `调拨测试仪${TAG()}`
  await apiAddAsset(token, code, name)

  try {
    await login(page, ADMIN)
    await page.goto('/#/asset/info')
    await page.locator('input[placeholder="资产名称 / 编号"]').first().fill(code)
    await page.getByRole('button', { name: '查询' }).click()
    const card = page.locator('.asset-card', { hasText: name })
    await expect(card).toBeVisible()

    await card.getByRole('button', { name: '调拨' }).click()
    await page.locator('.el-dialog', { hasText: '资产调拨' }).getByLabel('新位置').click()
    await page.locator('.el-select-dropdown__item:visible', { hasText: '信息中心机房' }).first().click()
    await page.locator('.el-dialog', { hasText: '资产调拨' }).getByLabel('调拨原因').fill('E2E 调拨验证')
    await page.getByRole('button', { name: '确认调拨' }).click()
    await expect(page.locator('.el-message').last()).toContainText('已调拨')

    await expect(card).toContainText('信息中心机房')
    await card.locator('.asset-name').click()
    await expect(page.locator('.el-drawer')).toContainText('调拨')
    await expect(page.locator('.el-drawer')).toContainText('E2E 调拨验证')
    await page.screenshot({ path: 'report/c9-transfer.png', fullPage: true })
  } finally {
    const list = await apiList(token, '/asset/info', code)
    await cleanup(token, '/asset/info', 'assetId', list)
  }
  expect(issues, issues.join('\n')).toEqual([])
})

test('自助改密：改密 → 新密码登录 → 改回', async ({ page, request }) => {
  const issues = []
  attachWatchers(page, issues)

  await login(page, USER)
  await page.locator('.user').click()
  await page.getByRole('menuitem', { name: '修改密码' }).click()
  await page.getByLabel('旧密码').fill('123456')
  await page.getByLabel('新密码', { exact: true }).fill('newpass66')
  await page.getByLabel('确认新密码').fill('newpass66')
  await page.getByRole('button', { name: '保存' }).click()
  await expect(page.locator('.el-message').last()).toContainText('密码已修改')

  // 退出后用新密码登录
  await page.locator('.user').click()
  await page.getByRole('menuitem', { name: '退出登录' }).click()
  await page.waitForURL(/#\/login/)
  await page.getByPlaceholder('用户名').fill('zhangsan')
  await page.getByPlaceholder('密码').fill('newpass66')
  await page.getByRole('button', { name: '登 录' }).click()
  await page.waitForURL(/#\/dashboard/)

  // 旧密码必须失效
  const bad = await request.post(`${API_BASE}/auth/login`, {
    data: { username: 'zhangsan', password: '123456' }
  })
  expect((await bad.json()).code).toBe(401)

  // 改回，不影响其他用例
  const token = await apiToken({ username: 'zhangsan', password: 'newpass66' })
  const resp = await fetch(`${API_BASE}/auth/password`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` },
    body: JSON.stringify({ oldPassword: 'newpass66', newPassword: '123456' })
  })
  expect((await resp.json()).code).toBe(0)
  expect(issues, issues.join('\n')).toEqual([])
})

test('报修升级：等级 → 派工 → 完工时长与保养日期落库', async ({ page }) => {
  const issues = []
  attachWatchers(page, issues)
  const token = await apiToken()
  const code = `ZC-TEST-${TAG()}`
  const name = `报修测试仪${TAG()}`
  await apiAddAsset(token, code, name)

  try {
    await login(page, ADMIN)
    await page.goto('/#/asset/repair')
    await page.getByRole('button', { name: '登记报修' }).click()
    const rdlg = page.locator('.el-dialog:visible')
    await rdlg.getByLabel('资产', { exact: true }).click()
    await page.locator('.el-select-dropdown__item:visible', { hasText: code }).first().click()
    await rdlg.getByText('紧急', { exact: true }).click()
    await rdlg.getByLabel('故障描述', { exact: true }).fill('E2E 故障注入：风扇异响')
    await page.getByRole('button', { name: '保存' }).click()
    await expect(page.locator('.el-message').last()).toContainText('已登记')

    const row = page.locator('.el-table__row', { hasText: name })
    await expect(row).toBeVisible()
    await expect(row).toContainText('紧急')

    await row.getByRole('button', { name: '派工' }).click()
    await page.locator('.el-dialog:visible').getByLabel('维修人员', { exact: true }).fill('测试技师')
    await page.getByRole('button', { name: '确认派工' }).click()
    await expect(page.locator('.el-message').last()).toContainText('已派工')

    await row.getByRole('button', { name: '维修完成' }).click()
    const cdlg = page.locator('.el-dialog:visible')
    const dateInput = cdlg.getByLabel('下次保养', { exact: true })
    await dateInput.fill('2026-12-31')
    await cdlg.locator('.el-dialog__header').click() // 点标题区让日期面板失焦收起
    await page.waitForTimeout(300)
    await cdlg.getByRole('button', { name: '确认完结' }).click()
    // 成功 toast 可能被重复提交的错误 toast 顶掉，按成功类定位
    await expect(page.locator('.el-message--success', { hasText: '已完结' })).toBeVisible()

    await expect(row).toContainText('已完成') // 状态列不被操作列遮挡，可见即通过
    await expect(row).toContainText('2026-12-31')
    await page.screenshot({ path: 'report/c11-repair.png', fullPage: true })
  } finally {
    // 维修列表 keyword 只匹配资产名/故障描述，用编号查永远 0 条
    const list = await apiList(token, '/asset/repair', name)
    await cleanup(token, '/asset/repair', 'repairId', list)
    const assets = await apiList(token, '/asset/info', code)
    await cleanup(token, '/asset/info', 'assetId', assets)
  }
  expect(issues, issues.join('\n')).toEqual([])
})
