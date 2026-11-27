import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

export default defineConfig({
  plugins: [vue()],
  server: {
    port: 5173,
    proxy: {
      '/api': {
        target: 'http://localhost:8080',
        changeOrigin: true,
        rewrite: p => p.replace(/^\/api/, '')
      },
      // 健康检查端点直读裸 JSON，dev 下同源代理（生产由 jar 同源提供）
      '/health': { target: 'http://localhost:8080', changeOrigin: true }
    }
  }
})
