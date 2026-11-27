<script setup>
import { ref, computed, watch, nextTick } from 'vue'
import { useRouter } from 'vue-router'

const props = defineProps({ modelValue: Boolean })
const emit = defineEmits(['update:modelValue'])
const router = useRouter()

const q = ref('')
const cursor = ref(0)
const inputEl = ref(null)
const assets = ref([])

const MENUS = [
  { name: '首页', path: '/dashboard' },
  { name: '资产台账', path: '/asset/info' },
  { name: '借用管理', path: '/asset/borrow' },
  { name: '维修记录', path: '/asset/repair' },
  { name: '报废管理', path: '/asset/scrap' },
  { name: '资产盘点', path: '/asset/check' },
  { name: '折旧汇总报表', path: '/asset/report' },
  { name: '通知公告', path: '/biz/notice' },
  { name: '用户管理', path: '/system/user' },
  { name: '角色管理', path: '/system/role' }
]

const menuHits = computed(() =>
  q.value ? MENUS.filter(m => m.name.toLowerCase().includes(q.value.toLowerCase())) : MENUS.slice(0, 5)
)
const assetHits = computed(() => (q.value ? assets.value : []))
const flat = computed(() => [
  ...menuHits.value.map(m => ({ kind: 'menu', label: m.name, path: m.path })),
  ...assetHits.value.map(a => ({ kind: 'asset', label: `${a.assetName}（${a.assetCode}）`, path: '/asset/info', code: a.assetCode }))
])

let debounce = null
watch(q, v => {
  clearTimeout(debounce)
  debounce = setTimeout(async () => {
    if (!v) { assets.value = []; return }
    try {
      const token = sessionStorage.getItem('token')
      const res = await fetch('/asset/info/list?size=6&keyword=' + encodeURIComponent(v), {
        headers: { Authorization: 'Bearer ' + token }
      })
      const body = await res.json()
      if (body.code === 0) assets.value = body.data.records
    } catch (e) { /* 静默 */ }
  }, 180)
})

watch(() => props.modelValue, async v => {
  if (v) {
    q.value = ''
    cursor.value = 0
    await nextTick()
    inputEl.value && inputEl.value.focus()
  }
})

function close() { emit('update:modelValue', false) }

function pick(item) {
  close()
  if (item.kind === 'menu') router.push(item.path)
  else router.push('/asset/info')
}

function onKeydown(e) {
  if (e.key === 'Escape') return close()
  if (e.key === 'ArrowDown') { cursor.value = Math.min(cursor.value + 1, flat.value.length - 1); e.preventDefault() }
  else if (e.key === 'ArrowUp') { cursor.value = Math.max(cursor.value - 1, 0); e.preventDefault() }
  else if (e.key === 'Enter' && flat.value[cursor.value]) pick(flat.value[cursor.value])
}
</script>

<template>
  <teleport to="body">
    <div v-if="modelValue" class="cp-mask" @click.self="close">
      <div class="cp-panel">
        <input
          ref="inputEl"
          v-model="q"
          class="cp-input"
          placeholder="搜索菜单、资产…（↑↓ 选择，回车跳转）"
          @keydown="onKeydown"
        />
        <div class="cp-list">
          <template v-if="menuHits.length">
            <div class="cp-group">页面</div>
            <div
              v-for="(m, i) in menuHits.map(m => ({ kind: 'menu', label: m.name, path: m.path }))"
              :key="'m' + m.path"
              class="cp-item"
              :class="{ active: i === cursor }"
              @click="pick(m); close()"
              @mousemove="cursor = i"
            >
              <span>⌘</span>{{ m.label }}
            </div>
          </template>
          <template v-if="assetHits.length">
            <div class="cp-group">资产</div>
            <div
              v-for="(a, i) in flat.filter(f => f.kind === 'asset')"
              :key="'a' + a.label"
              class="cp-item"
              :class="{ active: menuHits.length + i === cursor }"
              @click="pick(a); close()"
              @mousemove="cursor = menuHits.length + i"
            >
              <span>▣</span>{{ a.label }}
            </div>
          </template>
          <div v-if="flat.length === 0" class="cp-empty">没有匹配的结果</div>
        </div>
        <div class="cp-foot"><span>Esc 关闭</span><span>↑↓ 选择 · Enter 跳转</span></div>
      </div>
    </div>
  </teleport>
</template>

<style scoped>
.cp-mask {
  position: fixed;
  inset: 0;
  background: rgba(10, 16, 26, 0.45);
  z-index: 2000;
  display: flex;
  justify-content: center;
  align-items: flex-start;
  padding-top: 12vh;
}
.cp-panel {
  width: 560px;
  background: var(--c-card);
  border: 1px solid var(--c-line);
  border-radius: 12px;
  box-shadow: 0 24px 70px rgba(0, 0, 0, 0.35);
  overflow: hidden;
}
.cp-input {
  width: 100%;
  border: none;
  outline: none;
  background: transparent;
  padding: 16px 20px;
  font-size: 0.95rem;
  color: var(--c-ink);
  border-bottom: 1px solid var(--c-line);
}
.cp-list { max-height: 46vh; overflow-y: auto; padding: 8px; }
.cp-group { font-size: 0.65rem; color: var(--c-hint); letter-spacing: 0.14em; padding: 6px 10px 4px; }
.cp-item {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 9px 12px;
  border-radius: 6px;
  font-size: 0.85rem;
  color: var(--c-text);
  cursor: pointer;
}
.cp-item.active { background: var(--c-primary-light, rgba(31,58,97,.08)); color: var(--c-navy); }
.cp-empty { padding: 20px; text-align: center; color: var(--c-hint); font-size: 0.8rem; }
.cp-foot {
  display: flex;
  justify-content: space-between;
  padding: 8px 16px;
  border-top: 1px solid var(--c-line);
  color: var(--c-hint);
  font-size: 0.65rem;
}
</style>
