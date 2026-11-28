import { test, expect } from '@playwright/test'
import { ADMIN, API_BASE, login, attachWatchers, apiToken, apiList, cleanup, TAG } from './_shared.js'

/* 盘盈闭环：POST /asset/check/detail 录入账外资产 → 结算补建台账 → surplusCount 计数 */

function scannedId() {
  return 900000 + Math.floor(Math.random() * 90000)
}

async function createCheck(request, admin, checkName) {
  const resp = await request.post(`${API_BASE}/asset/check`, {
    headers: { Authorization: `Bearer ${admin}` },
    data: { checkName, checkTime: '2026-11-28' }
  })
  expect((await resp.json()).code).toBe(0)
  const list = await apiList(admin, '/asset/check', checkName)
  return list[0]
}

test('C17 盘盈：录入账外资产、重复录入被拒、结算补建台账', async ({ request }) => {
  const admin = await apiToken()
  const checkName = `盘盈验证${TAG()}`
  const code = scannedId()
  let check = null
  try {
    check = await createCheck(request, admin, checkName)
    const checkId = check.checkId

    // 生成明细（账实相符），应盘数 > 0
    const gen = await request.post(`${API_BASE}/asset/check/${checkId}/generate`, {
      headers: { Authorization: `Bearer ${admin}` }
    })
    expect((await gen.json()).code).toBe(0)

    // 录入盘点范围外资产
    const add = await request.post(`${API_BASE}/asset/check/detail`, {
      headers: { Authorization: `Bearer ${admin}` },
      data: { checkId, assetId: code, remark: 'e2e 库房角落发现' }
    })
    expect((await add.json()).code).toBe(0)

    // 同一实盘编号重复录入 → 4209
    const dup = await request.post(`${API_BASE}/asset/check/detail`, {
      headers: { Authorization: `Bearer ${admin}` },
      data: { checkId, assetId: code }
    })
    expect((await dup.json()).code).toBe(4209)

    // 明细里出现「未入账」的账外资产
    const details = await (await request.get(`${API_BASE}/asset/check/${checkId}/details`, {
      headers: { Authorization: `Bearer ${admin}` }
    })).json()
    const surplusRow = details.data.find(d => d.assetId === code)
    expect(surplusRow).toBeTruthy()
    expect(surplusRow.expectedStatus).toBe('未入账')
    expect(surplusRow.result).toBe('正常')

    // 结算：盘盈计数 1，台账补建 PY<盘点单ID>-<实盘编号>
    const fin = await request.put(`${API_BASE}/asset/check/${checkId}/finish`, {
      headers: { Authorization: `Bearer ${admin}` }
    })
    const finished = (await fin.json()).data
    expect(finished.surplusCount).toBe(1)

    const pyCode = `PY${checkId}-${code}`
    const created = await apiList(admin, '/asset/info', pyCode)
    expect(created.length).toBe(1)
    expect(created[0].category).toBe('未分类')
    expect(created[0].status).toBe('0')
    expect(created[0].purchasePrice).toBe(0)

    // 结算后盘点单锁定，不能再录入账外资产
    const locked = await request.post(`${API_BASE}/asset/check/detail`, {
      headers: { Authorization: `Bearer ${admin}` },
      data: { checkId, assetId: scannedId() }
    })
    expect((await locked.json()).code).toBe(4202)
  } finally {
    if (check) {
      const pyCode = `PY${check.checkId}-`
      await cleanup(admin, '/asset/info', 'assetId', await apiList(admin, '/asset/info', pyCode))
      await cleanup(admin, '/asset/check', 'checkId', [{ checkId: check.checkId }])
    }
  }
})

test('C18 盘盈：执行盘点弹窗可录入账外资产', async ({ page, request }) => {
  const issues = []
  attachWatchers(page, issues)
  const admin = await apiToken()
  const checkName = `盘盈界面${TAG()}`
  const code = scannedId()
  const check = await createCheck(request, admin, checkName)
  try {
    await login(page, ADMIN)
    await page.goto('/#/asset/check')
    const row = page.getByRole('row', { name: new RegExp(checkName) })
    await row.getByRole('button', { name: '执行盘点' }).click()

    // totalCount=0 时弹窗内自动生成明细
    await expect(page.getByText(/已生成 \d+ 条盘点明细/)).toBeVisible()

    await page.getByRole('button', { name: '录入账外资产（盘盈）' }).click()
    await page.getByPlaceholder('离线标签上的编号，如 990002').fill(String(code))
    await page.getByRole('button', { name: '录入', exact: true }).click()
    await expect(page.getByText(`账外 ${code}`)).toBeVisible()

    // 明细服务端已落库
    const details = await (await request.get(`${API_BASE}/asset/check/${check.checkId}/details`, {
      headers: { Authorization: `Bearer ${admin}` }
    })).json()
    expect(details.data.some(d => d.assetId === code)).toBe(true)
    expect(issues, issues.join('\n')).toEqual([])
  } finally {
    await cleanup(admin, '/asset/check', 'checkId', [{ checkId: check.checkId }])
  }
})
