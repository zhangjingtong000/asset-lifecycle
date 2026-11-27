<script setup>
import { ref, onMounted, onBeforeUnmount } from 'vue'
import { useRouter } from 'vue-router'

const router = useRouter()
const reminders = ref({ overdue: [], pendingScrapCount: 0 })
const visible = ref(false)
let timer = null

async function load() {
  try {
    const token = sessionStorage.getItem('token')
    if (!token) return
    const res = await fetch('/asset/stats/dashboard', { headers: { Authorization: 'Bearer ' + token } })
    if (!res.ok) return
    const body = await res.json()
    if (body.code === 0) reminders.value = body.data.reminders
  } catch (e) { /* 静默：通知中心不打扰 */ }
}

const total = () => reminders.value.overdue.length + reminders.value.pendingScrapCount

function go(where) {
  visible.value = false
  router.push(where)
}

onMounted(() => {
  load()
  timer = setInterval(load, 60000)
})
onBeforeUnmount(() => clearInterval(timer))
</script>

<template>
  <el-dropdown trigger="click" @visible-change="v => (visible = v)" @command="go">
    <span class="bell" title="待办提醒">
      <svg width="17" height="17" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">
        <path d="M18 8A6 6 0 0 0 6 8c0 7-3 9-3 9h18s-3-2-3-9" />
        <path d="M13.73 21a2 2 0 0 1-3.46 0" />
      </svg>
      <span v-if="total() > 0" class="badge">{{ total() }}</span>
    </span>
    <template #dropdown>
      <el-dropdown-menu class="bell-menu">
        <div class="menu-title">待办提醒</div>
        <el-dropdown-item v-if="reminders.pendingScrapCount > 0" :command="'/asset/scrap'">
          🔏 {{ reminders.pendingScrapCount }} 件报废申请待审批
        </el-dropdown-item>
        <el-dropdown-item v-for="(o, i) in reminders.overdue" :key="i" :command="'/asset/borrow'">
          ⏰ 「{{ o.assetName }}」超期未还
        </el-dropdown-item>
        <el-dropdown-item v-if="total() === 0" disabled>暂无待办，账面清爽</el-dropdown-item>
      </el-dropdown-menu>
    </template>
  </el-dropdown>
</template>

<style scoped>
.bell {
  position: relative;
  display: inline-flex;
  align-items: center;
  cursor: pointer;
  color: var(--c-text);
  padding: 6px;
  border-radius: 8px;
}
.bell:hover { background: var(--c-primary-soft, rgba(31,58,97,.08)); color: var(--c-navy); }
.badge {
  position: absolute;
  top: -2px; right: -4px;
  min-width: 15px; height: 15px;
  border-radius: 999px;
  background: var(--c-red, #b54334);
  color: #fff;
  font-size: 0.6rem;
  display: flex; align-items: center; justify-content: center;
  padding: 0 3px;
}
.menu-title { padding: 6px 16px; font-weight: 600; font-size: 0.8rem; color: var(--c-ink); }
</style>
