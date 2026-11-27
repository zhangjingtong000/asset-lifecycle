/* 共享辅助：被 accept.spec.js 与 extra.spec.js 共同引用（复制注入） */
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

async function cleanup(token, path, idField, records) {
  const ids = records.map(r => r[idField])
  if (ids.length) {
    await fetch(`${API_BASE}${path}/${ids.join(',')}`, {
      method: 'DELETE',
      headers: { Authorization: `Bearer ${token}` }
    })
  }
}

function TAG() {
  return `T${Date.now().toString(36)}${Math.floor(Math.random() * 1000)}`
}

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

export { ADMIN, USER, API_BASE, login, attachWatchers, apiToken, apiList, cleanup, TAG, apiAddAsset }
