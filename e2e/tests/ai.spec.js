import { test, expect } from '@playwright/test'
import { ADMIN, login } from './_shared.js'

/* 防御性 AI 层 E2E：智能查询种子问题 → 缓存回放（无 key 环境即验证降级/缓存链） */
test('C16 智能查询：种子问题缓存回放出正确结果', async ({ page }) => {
  await login(page, ADMIN)

  // 顶栏入口 → 弹窗
  await page.getByTitle('智能查询').click()
  const dialog = page.locator('.el-dialog').filter({ hasText: '智能查询' })
  await expect(dialog).toBeVisible()

  // 输入种子问题（与出厂预置问答一致）→ 命中 ai_qa_cache
  await dialog.getByPlaceholder('例如：维修中的设备有哪些？').fill('维修中的设备有哪些？')
  await dialog.getByRole('button', { name: '发送' }).click()

  // 徽标 = 缓存回放，summary 与结果行都指向种子数据中的维修中资产
  await expect(dialog.locator('.ai-badge')).toContainText('缓存回放')
  await expect(dialog.locator('.ai-summary')).toContainText('惠普激光打印机')
  await expect(dialog.locator('.el-table__row').filter({ hasText: '惠普激光打印机' })).toBeVisible()
  await expect(dialog.locator('.el-table__row').filter({ hasText: 'ZC-2024-003' })).toBeVisible()
})
