import { createApp } from 'vue'
import ElementPlus from 'element-plus'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import 'element-plus/dist/index.css'
import 'element-plus/theme-chalk/dark/css-vars.css'
import './styles/theme.css'
import App from './App.vue'
import router from './router'

// 主题恢复：账本亮/夜双面（必须在挂载前，图表与组件才取到正确配色）
if (localStorage.getItem('theme') === 'dark') {
  document.documentElement.classList.add('dark')
}

createApp(App).use(router).use(ElementPlus, { locale: zhCn }).mount('#app')
