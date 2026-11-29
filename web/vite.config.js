import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

export default defineConfig({
  plugins: [vue()],
  build: {
    // 全量 Element Plus + ECharts + Three.js 打进单 chunk 会到 3.3 MB，
    // 首屏一次下载、命中缓存粒度也粗。按库拆开：浏览器按需并行加载，改业务代码时
    // 三方库 chunk 的哈希不变，可长期命中缓存。
    rollupOptions: {
      output: {
        manualChunks(id) {
          if (!id.includes('node_modules')) return
          if (id.includes('echarts') || id.includes('zrender')) return 'vendor-echarts'
          if (id.includes('three')) return 'vendor-three'
          if (id.includes('element-plus') || id.includes('@element-plus')) return 'vendor-element'
          if (id.includes('/vue/') || id.includes('/@vue/') || id.includes('vue-router')) return 'vendor-vue'
          return 'vendor'
        }
      }
    },
    chunkSizeWarningLimit: 1200
  },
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
