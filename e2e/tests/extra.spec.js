import { test, expect } from '@playwright/test'
import { ADMIN, login, attachWatchers, apiToken, apiList, cleanup, TAG } from './_shared.js'

/* 第二批新增用例（透镜扫描修复批次）：B5 / A7 —— C8-C11 在 accept.spec.js 尾部 */

test('B5 批量导入：CSV 上传 → 台账出现新行', async ({ page }) => {
  const issues = []
  attachWatchers(page, issues)
  const token = await apiToken()
  const code = `ZC-IMP-${TAG()}`
  const name = `导入测试仪${TAG()}`

  await login(page, ADMIN)
  await page.goto('/#/asset/info')
  await page.getByRole('button', { name: '批量导入' }).click()
  await page.setInputFiles('input[type=file]', {
    name: 'import.csv',
    mimeType: 'text/csv',
    buffer: Buffer.from(
      '资产编号,资产名称,分类,型号,规格,购置日期,购置价格,使用年限(月),折旧方法,数量,存放位置,备注\n' +
      `${code},${name},办公设备,TestModel,Std,2026-01-10,2500,60,直线,2,综合办公室,E2E 导入\n` +
      `ZC-BAD-${TAG()},坏行,不存在的分类,X,X,,abc,60,直线,1,,分类非法应失败`,
      'utf-8'
    )
  })
  await expect(page.locator('.el-alert').filter({ hasText: '导入完成' })).toContainText('成功 2 行')
  await expect(page.locator('.el-alert').filter({ hasText: '导入完成' })).toContainText('失败 1 行')

  // 按台拆件：编号 -01 / -02
  await page.getByRole('button', { name: '关闭', exact: true }).click()
  await page.locator('input[placeholder="资产名称 / 编号"]').first().fill(code)
  await page.getByRole('button', { name: '查询' }).click()
  await expect(page.locator('.asset-card', { hasText: `${code}-01` })).toBeVisible()
  await expect(page.locator('.asset-card', { hasText: `${code}-02` })).toBeVisible()
  await page.screenshot({ path: 'report/b5-import.png', fullPage: true })
  // 测试自清理：导入的两台资产不污染后续用例的种子状态
  const created = await apiList(token, '/asset/info', code)
  await cleanup(token, '/asset/info', 'assetId', created)
})

test('A7 操作日志：写操作留痕可见', async ({ page }) => {
  const issues = []
  attachWatchers(page, issues)
  await login(page, ADMIN)
  await page.getByRole('menuitem', { name: '系统管理' }).click()
  await page.getByRole('menuitem', { name: '操作日志' }).click()
  await expect(page.locator('.el-table__row').first()).toBeVisible()
  await expect(page.locator('.el-table__row', { hasText: '登录' }).first()).toBeVisible()
  await page.screenshot({ path: 'report/a7-operlog.png', fullPage: true })
  expect(issues, issues.join('\n')).toEqual([])
})


test('B6 数据大屏：资产数据雕塑 + 账面口径与多类图表渲染', async ({ page }) => {
  const issues = []
  attachWatchers(page, issues)
  await login(page, ADMIN)
  await page.goto('/#/screen')

  await expect(page.getByRole('heading', { name: '固定资产运营监控台' })).toBeVisible()

  // 账面口径：原值大字 + 净值/累计折旧/月折旧/年化 四项
  await expect(page.locator('.vm-num')).toBeVisible()
  await expect(page.locator('.value-split b')).toHaveCount(4)

  // 在册状态卡（按实际状态种类渲染）
  await expect.poll(async () => page.locator('.card').count()).toBeGreaterThanOrEqual(2) // 状态种类随种子数据变化（在用/维修中/借出/报废），至少 2 类

  // 多类画布：维修费用柱图 + 分类环形 + 3D 数据雕塑（Three.js）
  await expect.poll(async () => page.locator('canvas').count(), { timeout: 15000 }).toBeGreaterThanOrEqual(3)

  // 排行与待办提醒
  await expect.poll(async () => page.locator('.rank li').count(), { timeout: 15000 }).toBeGreaterThanOrEqual(3)
  await expect(page.locator('.alerts li')).toHaveCount(4)

  // 大屏背景素材（资产语义底图）
  const bg = await page.locator('.stage').evaluate(el => getComputedStyle(el).backgroundImage)
  expect(bg).toContain('screen-bg.jpg')

  await page.screenshot({ path: 'report/b6-screen.png', fullPage: false })
  expect(issues, issues.join('\n')).toEqual([])
})
