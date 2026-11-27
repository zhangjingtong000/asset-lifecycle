import { test, expect } from '@playwright/test'
import { ADMIN, USER, API_BASE, login, attachWatchers, apiToken, apiList, cleanup, TAG, apiAddAsset } from './_shared.js'

/* 复审修复批次的覆盖补强：三页零断言 + 权限写矩阵回归 */

test('C12 借用单打印页（一式两联 + 签字栏）', async ({ page }) => {
  const issues = []
  attachWatchers(page, issues)
  await login(page, ADMIN)
  // 种子借用单 #1：ThinkPad 在借
  await page.goto('/#/print/borrow/1')
  await expect(page.locator('.slip')).toHaveCount(2)
  await expect(page.locator('.slip-title').first()).toContainText('固定资产借用单')
  await expect(page.locator('.slip').first()).toContainText('第一联 · 资产管理留存')
  await expect(page.locator('.slip').nth(1)).toContainText('第二联 · 借用人留存')
  await expect(page.locator('.sign-row').first()).toContainText('借用人签字')
  await expect(page.locator('.sign-row').first()).toContainText('部门负责人签字')
  await page.screenshot({ path: 'report/c12-print.png', fullPage: true })
  expect(issues, issues.join('\n')).toEqual([])
})

test('C13 批量标签页（多台 + 二维码）', async ({ page }) => {
  const issues = []
  attachWatchers(page, issues)
  await login(page, ADMIN)
  await page.goto('/#/label/batch/1,2,3')
  await expect(page.locator('.label-card')).toHaveCount(3)
  await expect(page.locator('img.qr')).toHaveCount(3)
  await expect(page.locator('.asset-name').first()).not.toBeEmpty()
  await page.screenshot({ path: 'report/c13-labels.png', fullPage: true })
  expect(issues, issues.join('\n')).toEqual([])
})

test('C14 大屏放映（入口唯一 + 夜审总账渲染）', async ({ page }) => {
  const issues = []
  attachWatchers(page, issues)
  await login(page, ADMIN)
  // 导航里不得再出现"数据大屏"入口（P13 纪律：入口唯一）
  await expect(page.getByRole('menuitem', { name: /数据大屏/ })).toHaveCount(0)
  await page.getByRole('button', { name: '大屏放映' }).click()
  await page.waitForURL(/#\/screen/)
  await expect(page.getByRole('heading', { name: '固定资产运营监控台' })).toBeVisible()
  await expect(page.locator('.vm-num')).toBeVisible()          // 资产原值大字（账面口径）
  await expect(page.locator('.sculpt-wrap')).toBeVisible()     // 3D 数据雕塑区
  await expect(page.locator('.hud-foot')).toBeVisible()
  await page.screenshot({ path: 'report/c14-screen.png', fullPage: true })
  expect(issues, issues.join('\n')).toEqual([])
})

test('C15 权限矩阵：资产管理员可写、普通员工只读、PUT 不能改状态、引用中地点禁改名', async ({ request }) => {
  const admin = await apiToken()
  const keeper = await apiToken({ username: 'zhangsan', password: '123456' })
  const staff = await apiToken({ username: 'lisi', password: '123456' })
  const code = `ZC-PM-${TAG()}`
  const name = `权限矩阵仪${TAG()}`

  try {
    // 管理员造一台在用资产
    await apiAddAsset(admin, code, name)
    const assets = await apiList(admin, '/asset/info', code)
    const assetId = assets[0].assetId

    // 修复回归：资产管理员的写操作放行
    const borrow = await request.post(`${API_BASE}/asset/borrow`, {
      headers: { Authorization: `Bearer ${keeper}` },
      data: { assetId, userId: 2, purpose: 'C15 权限回归' }
    })
    expect((await borrow.json()).code).toBe(0)

    // 修复回归：PUT 直改 status 被剥离（借出状态不得被覆盖成已报废）
    await request.put(`${API_BASE}/asset/info`, {
      headers: { Authorization: `Bearer ${keeper}` },
      data: { assetId, status: '3' }
    })
    const after = await apiList(admin, '/asset/info', code)
    expect(after[0].status).toBe('1')

    // 修复回归：引用中的地点禁改名
    const locs = await (await fetch(`${API_BASE}/asset/dict/location`, {
      headers: { Authorization: `Bearer ${admin}` }
    })).json()
    const office = locs.data.find(l => l.itemName === '综合办公室')
    const rename = await request.put(`${API_BASE}/asset/dict/location`, {
      headers: { Authorization: `Bearer ${keeper}` },
      data: { id: office.id, itemName: `综合办公室${TAG()}` }
    })
    expect((await rename.json()).code).toBe(400)

    // 普通员工的写操作仍被拒
    const denied = await request.post(`${API_BASE}/asset/borrow`, {
      headers: { Authorization: `Bearer ${staff}` },
      data: { assetId, userId: 3, purpose: '越权尝试' }
    })
    expect((await denied.json()).code).toBe(403)
  } finally {
    const keeper = await apiToken({ username: 'zhangsan', password: '123456' })
    const borrows = await apiList(keeper, '/asset/borrow', 'C15 权限回归')
    for (const b of borrows) {
      await fetch(`${API_BASE}/asset/borrow/${b.borrowId}/return`, {
        method: 'PUT', headers: { Authorization: `Bearer ${keeper}` }
      })
    }
    await cleanup(keeper, '/asset/borrow', 'borrowId', borrows)
    await cleanup(admin, '/asset/info', 'assetId', await apiList(admin, '/asset/info', code))
  }
})
