import { defineConfig } from '@playwright/test'

// 被测服务默认跑在本机 8080；可用 BASE_URL 覆盖。
// 串行执行：用例之间共享同一份种子数据（新增/借用/盘点），并行会互相污染。
export default defineConfig({
  workers: 1,
  testDir: './tests',
  timeout: 60000,
  retries: 0,
  outputDir: './test-results',
  use: {
    baseURL: process.env.BASE_URL || 'http://localhost:8080',
    viewport: { width: 1440, height: 900 }
  },
  reporter: [['list']]
})
