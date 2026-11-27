<script setup>
import { ref, reactive, onMounted, computed, provide } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { me } from '../api/auth'
import {
  Odometer, Box, Pointer, SetUp, Delete, Notebook,
  TrendCharts, Bell, User, UserFilled, Menu, Search, Moon, Sunny, DataLine,
  Grid, Document, MagicStick
} from '@element-plus/icons-vue'
import LedgerMark from '../components/LedgerMark.vue'
import NotificationBell from '../components/NotificationBell.vue'
import CommandPalette from '../components/CommandPalette.vue'
import AiAskDialog from '../components/AiAskDialog.vue'
import ProcessBand from '../components/ProcessBand.vue'

const router = useRouter()
const route = useRoute()
const user = ref(null)
const menus = ref([])
/* 引导与反例墙按「当前账号可见功能」决定取数范围，避免无权限账号发无效请求 */
provide('appMenus', menus)

/* 菜单图标与英文微标注：账本页眉的配饰 */
const ICONS = {
  '/dashboard': Odometer,
  '/screen': DataLine,
  '/asset/info': Box,
  '/asset/borrow': Pointer,
  '/asset/repair': SetUp,
  '/asset/scrap': Delete,
  '/asset/check': Notebook,
  '/asset/report': TrendCharts,
  '/biz/notice': Bell,
  '/asset/dict': Grid,
  '/system/user': User,
  '/system/role': UserFilled,
  '/system/menu': Menu,
  '/system/operlog': Document
}
const TAGS = {
  '/dashboard': 'HOME',
  '/screen': 'LIVE',
  '/asset/info': 'LEDGER',
  '/asset/borrow': 'FLOW',
  '/asset/repair': 'FIX',
  '/asset/scrap': 'END',
  '/asset/check': 'AUDIT',
  '/asset/report': 'REPORT',
  '/asset/dict': 'DATA',
  '/system/user': 'SYS',
  '/system/role': 'SYS',
  '/system/menu': 'SYS',
  '/system/operlog': 'LOG',
  '/biz/notice': 'NOTICE'
}

const paletteOpen = ref(false)
const aiAskOpen = ref(false)
const isDark = ref(localStorage.getItem('theme') === 'dark')

function toggleTheme() {
  isDark.value = !isDark.value
  document.documentElement.classList.toggle('dark', isDark.value)
  localStorage.setItem('theme', isDark.value ? 'dark' : 'light')
  window.dispatchEvent(new Event('asset-theme'))
}

const currentTitle = computed(() => {
  const hit = [];
  (function walk(list) {
    for (const m of list) {
      if (m.path && route.path.startsWith(m.path)) hit.push(m.menuName)
      if (m.children) walk(m.children)
    }
  })(menus.value)
  return hit[hit.length - 1] || ''
})

onMounted(async () => {
  window.addEventListener('keydown', e => {
    if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'k') {
      e.preventDefault()
      paletteOpen.value = true
    }
  })
  if (!sessionStorage.getItem('token')) {
    router.replace('/login')
    return
  }
  try {
    const data = await me()
    user.value = data.user
    menus.value = data.menus
  } catch (e) {
    router.replace('/login')
  }
})

function logout() {
  sessionStorage.removeItem('token')
  router.replace('/login')
}

/* H3 自助修改密码 */
import { ElMessage } from 'element-plus'
import { changePassword } from '../api/asset'
const pwdDialog = ref(false)
const pwdForm = reactive({ oldPassword: '', newPassword: '', confirm: '' })
const pwdRef = ref()

/* A4 表单校验：旧密码/新密码必填，新密码 ≥6 位，确认密码须一致 */
const pwdRules = {
  oldPassword: [{ required: true, message: '请输入旧密码', trigger: 'blur' }],
  newPassword: [
    { required: true, message: '请输入新密码', trigger: 'blur' },
    { min: 6, max: 64, message: '新密码长度 6 ~ 64 位', trigger: 'blur' }
  ],
  confirm: [
    { required: true, message: '请再次输入新密码', trigger: 'blur' },
    {
      validator: (rule, value, callback) =>
        value === pwdForm.newPassword ? callback() : callback(new Error('两次输入的新密码不一致')),
      trigger: 'blur'
    }
  ]
}

function openPwd() {
  Object.assign(pwdForm, { oldPassword: '', newPassword: '', confirm: '' })
  pwdDialog.value = true
}

async function savePwd() {
  try {
    await pwdRef.value.validate()
  } catch (e) {
    return
  }
  await changePassword({ oldPassword: pwdForm.oldPassword, newPassword: pwdForm.newPassword })
  pwdDialog.value = false
  ElMessage.success('密码已修改')
}

function onUserCommand(cmd) {
  if (cmd === 'logout') logout()
  else if (cmd === 'pwd') openPwd()
}
</script>

<template>
  <el-container style="height: 100vh">
    <el-aside width="232px" class="aside">
      <div class="brand">
        <LedgerMark :size="38" />
        <div>
          <div class="brand-name serif-title">资产管理系统</div>
          <div class="eyebrow brand-eyebrow">Asset Ledger</div>
        </div>
      </div>
      <el-menu
        router
        :default-active="route.path"
        background-color="transparent"
        text-color="#b8c4d8"
        active-text-color="#f2e6c4"
        class="side-menu"
      >
        <template v-for="m in menus" :key="m.id">
          <!-- F 型为按钮级权限行，只参与鉴权不进导航 -->
          <el-sub-menu v-if="m.children && m.children.some(c => c.menuType !== 'F')" :index="m.path || String(m.id)">
            <template #title>
              <el-icon v-if="ICONS[m.path]"><component :is="ICONS[m.path]" /></el-icon>
              <span>{{ m.menuName }}</span>
            </template>
            <el-menu-item v-for="c in m.children.filter(c => c.menuType !== 'F' && c.path)" :key="c.id" :index="c.path">
              <span class="mi-row">
                <span>{{ c.menuName }}</span>
                <span v-if="TAGS[c.path]" class="mi-tag mono">{{ TAGS[c.path] }}</span>
              </span>
            </el-menu-item>
          </el-sub-menu>
          <el-menu-item v-else :index="m.path">
            <el-icon v-if="ICONS[m.path]"><component :is="ICONS[m.path]" /></el-icon>
            <span class="mi-row">
              <span>{{ m.menuName }}</span>
              <span v-if="TAGS[m.path]" class="mi-tag mono">{{ TAGS[m.path] }}</span>
            </span>
          </el-menu-item>
        </template>
      </el-menu>
    </el-aside>
    <el-container>
      <el-header class="header">
        <div class="header-left">
          <span class="eyebrow">Asset Lifecycle</span>
          <span class="header-title serif-title">{{ currentTitle }}</span>
        </div>
        <div class="header-tools">
          <!-- span 而非 button：避免与页面内「查询」按钮的可访问名子串冲突（同用户下拉触发器模式） -->
          <span class="cp-trigger" title="智能查询" data-testid="ai-ask-trigger" @click="aiAskOpen = true">
            <el-icon><MagicStick /></el-icon>
            <span>智能查询</span>
          </span>
          <button class="cp-trigger" @click="paletteOpen = true">
            <el-icon><Search /></el-icon>
            <span class="cp-k mono">Ctrl K</span>
          </button>
          <NotificationBell />
          <button class="theme-btn" @click="toggleTheme">
            <el-icon><Moon v-if="!isDark" /><Sunny v-else /></el-icon>
          </button>
          <el-dropdown @command="onUserCommand">
          <span class="user">
            <span class="user-dot"></span>{{ user?.nickname || '用户' }}
          </span>
          <template #dropdown>
            <el-dropdown-item command="pwd">修改密码</el-dropdown-item>
            <el-dropdown-item command="logout" divided>退出登录</el-dropdown-item>
          </template>
        </el-dropdown>
        </div>
      </el-header>
      <!-- 业务主干流程带：顶栏之下、内容区之上，常驻且不覆盖任何可操作区域 -->
      <ProcessBand :menus="menus" />
      <el-main class="main">
        <router-view />
      </el-main>
    </el-container>

    <CommandPalette v-model="paletteOpen" />
    <AiAskDialog v-model="aiAskOpen" />

    <el-dialog v-model="pwdDialog" title="修改密码" width="380px">
      <el-form ref="pwdRef" :model="pwdForm" :rules="pwdRules" label-width="80px">
        <el-form-item label="旧密码" prop="oldPassword" :rules="pwdRules.oldPassword">
          <el-input v-model="pwdForm.oldPassword" type="password" show-password />
        </el-form-item>
        <el-form-item label="新密码" prop="newPassword" :rules="pwdRules.newPassword">
          <el-input v-model="pwdForm.newPassword" type="password" show-password placeholder="至少 6 位" />
        </el-form-item>
        <el-form-item label="确认新密码" prop="confirm" :rules="pwdRules.confirm">
          <el-input v-model="pwdForm.confirm" type="password" show-password />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-space>
          <el-button @click="pwdDialog = false">取消</el-button>
          <el-button type="primary" @click="savePwd">保存</el-button>
        </el-space>
      </template>
    </el-dialog>
  </el-container>
</template>

<style scoped>
.aside {
  background: linear-gradient(180deg, var(--c-navy) 0%, var(--c-navy-deep) 100%);
  overflow-x: hidden;
  display: flex;
  flex-direction: column;
}
.brand {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 18px 16px 16px;
  border-bottom: 1px solid rgba(240, 230, 200, 0.12);
}
.brand-name { color: #f5efdd; font-size: 1rem; line-height: 1.2; }
.brand-eyebrow { color: rgba(240, 230, 200, 0.55); margin-top: 2px; }

.side-menu { border-right: none; flex: 1; }
.side-menu :deep(.el-menu-item.is-active) {
  border-left: 3px solid var(--c-brass);
  background: rgba(240, 230, 200, 0.08);
}
.side-menu :deep(.el-menu-item:hover),
.side-menu :deep(.el-sub-menu__title:hover) {
  background: rgba(240, 230, 200, 0.06);
}
.mi-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  width: 100%;
}
.mi-tag {
  font-size: 0.58rem;
  color: rgba(240, 230, 200, 0.4);
  letter-spacing: 0.16em;
}

.header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  background: var(--c-card);
  border-bottom: 3px double rgba(31, 58, 97, 0.25);
}
.header-left { display: flex; align-items: baseline; gap: 12px; }
.header-title { font-size: 1.05rem; }
.header-tools { display: flex; align-items: center; gap: 10px; }
.cp-trigger {
  display: flex; align-items: center; gap: 8px;
  border: 1px solid var(--c-line);
  background: var(--c-paper);
  color: var(--c-hint);
  border-radius: 999px;
  padding: 5px 10px;
  cursor: pointer;
  font-size: 0.7rem;
}
.cp-trigger:hover { border-color: var(--c-brass); color: var(--c-navy); }
span.cp-trigger { cursor: pointer; }
.cp-k { border: 1px solid var(--c-line); border-radius: 4px; padding: 0 5px; }
.theme-btn {
  border: none; background: transparent;
  color: var(--c-text); cursor: pointer;
  padding: 6px; border-radius: 8px;
  display: flex; align-items: center;
}
.theme-btn:hover { background: var(--c-primary-soft, rgba(31,58,97,.08)); }
.user { cursor: pointer; color: var(--c-text); display: flex; align-items: center; gap: 6px; }
.user-dot { width: 7px; height: 7px; border-radius: 50%; background: var(--c-green); }
.main { background: var(--c-paper); }
</style>
