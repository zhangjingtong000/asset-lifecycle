<script setup>
/**
 * 规则反例墙（仪表盘底部区块，不新增菜单、不改权限种子）。
 *
 * 设计依据（docs/onboarding-spec.md）：
 *   方案 6「规则反例墙」——教用户"系统会拒绝什么"，点一下打**真实**接口，回显**真实**错误码。
 *   硬约束：只触发必然失败的请求 → 参数取自库里已存在的对象并故意违反一条规则，
 *   校验在写库之前拦截，因此不会新增/修改任何业务数据；
 *   失败请求的留痕统一标注"演示触发"，与正常误操作区分。
 *
 * 计数与对象全部实时查询，无写死值；按可见菜单决定是否查询，无权限时不发请求。
 */
import { reactive, ref, computed, onMounted, watch } from 'vue'
import { inject } from 'vue'
import axios from 'axios'

const props = defineProps({})

/* 菜单随布局层 provide 下来，用于判断当前账号能不能碰盘点 */
const appMenus = inject('appMenus', ref([]))
const can = computed(() => {
  const set = new Set()
  ;(function walk(list) {
    for (const m of list || []) {
      if (m.path) set.add(m.path)
      if (m.children) walk(m.children)
    }
  })(appMenus.value)
  return set
})

/* 裸 axios：反例墙要拿到原始错误码自行展示，不经过全局提示、不弹 toast */
const raw = axios.create({
  baseURL: import.meta.env.DEV ? '/api' : '',
  timeout: 10000
})
raw.interceptors.request.use(cfg => {
  const token = sessionStorage.getItem('token')
  if (token) cfg.headers.Authorization = 'Bearer ' + token
  return cfg
})

async function call(method, url, { data, params } = {}) {
  try {
    const resp = await raw.request({ method, url, data, params })
    return resp.data || { code: -1, message: '无响应' }
  } catch (e) {
    return e.response?.data || { code: -1, message: '网络异常' }
  }
}

const MARK = '演示触发（规则反例墙）'

const rules = reactive([
  {
    key: 'borrow-again', idx: '壹',
    name: '借出中，再借一次',
    sub: '资产在外时，状态机只放行【在用】发起借用。',
    hint: '库里还没有「借出中」的资产。先去「借用管理」登记一次借用，再回来试。',
    obj: '',
    ready: false,
    run: null
  },
  {
    key: 'del-category', idx: '贰',
    name: '删掉被台账引用的分类',
    sub: '分类以名称被资产引用，删掉会让历史台账断链。',
    hint: '没有找到被台账引用的分类。先给某台资产填上分类，再回来试。',
    obj: '',
    ready: false,
    run: null
  },
  {
    key: 'check-locked', idx: '叁',
    name: '盘点结算后，再改核录',
    sub: '盘点单一经完成即锁定，账不能倒回去改。',
    hint: '还没有「已完成」的盘点单。先去「资产盘点」执行并完成一次盘点。',
    obj: '',
    ready: false,
    run: null
  },
  {
    key: 'dup-code', idx: '肆',
    name: '用已存在的编号入账',
    sub: '资产编号是台账主键，一台机器只能有一条账。',
    hint: '台账里还没有资产。先在「资产台账」入账一台，再回来试。',
    obj: '',
    ready: false,
    run: null
  }
])

const byKey = k => rules.find(r => r.key === k)
const prepared = ref(false)

async function prepare() {
  prepared.value = false

  /* 重复调用（菜单到达后补查）时先把上一轮的空结果清掉，避免残留旧对象 */
  for (const r of rules) {
    r.obj = ''
    r.ready = false
    r.run = null
    r.result = null
  }

  /* ① 台账：找一台借出中的资产、一个真实编号 */
  if (can.value.has('/asset/info')) {
    const list = await call('get', '/asset/info/list', { params: { page: 1, size: 20 } })
    const rows = list?.data?.records || []

    const lent = rows.find(a => String(a.status) === '1')
    if (lent) {
      const r = byKey('borrow-again')
      r.obj = `${lent.assetCode} ${lent.assetName}（借出中）`
      r.ready = true
      r.run = async () => call('post', '/asset/borrow', {
        data: { assetId: lent.assetId, userId: 1, purpose: MARK }
      })
    }

    const first = rows[0]
    if (first) {
      const r = byKey('dup-code')
      r.obj = `编号 ${first.assetCode}（已存在）`
      r.ready = true
      r.run = async () => call('post', '/asset/info', {
        data: {
          assetCode: first.assetCode,
          assetName: '重复编号尝试',
          category: first.category,
          purchasePrice: 100,
          usefulLife: 60,
          depreciationMethod: '1'
        }
      })
    }

    /* ② 分类：必须挑一个确实被上面资产引用的分类，删它才必然被拒 */
    if (first?.category) {
      const dict = await call('get', '/asset/dict/category')
      const hit = (dict?.data || []).find(d => d.itemName === first.category)
      if (hit) {
        const r = byKey('del-category')
        r.obj = `分类「${hit.itemName}」（被 ${first.assetCode} 引用）`
        r.ready = true
        r.run = async () => call('delete', `/asset/dict/category/${hit.id}`)
      }
    }
  }

  /* ③ 盘点：找一张已完成的盘点单，再改它的核录 → 终态锁定 */
  if (can.value.has('/asset/check')) {
    const list = await call('get', '/asset/check/list', { params: { page: 1, size: 20 } })
    const rows = list?.data?.records || []
    const done = rows.find(c => String(c.status) === '1')
    if (done) {
      const det = await call('get', `/asset/check/${done.checkId}/details`)
      const d = (det?.data || [])[0]
      if (d) {
        const r = byKey('check-locked')
        r.obj = `「${done.checkName}」（已完成，明细 ${d.assetCode || d.assetId}）`
        r.ready = true
        r.run = async () => call('put', '/asset/check/detail', {
          data: { detailId: d.detailId, actualStatus: '缺失', remark: MARK }
        })
      }
    }
  }

  prepared.value = true
}

onMounted(() => {
  /*
   * 可见菜单由布局层异步取回（me 接口）。首次挂载时可见集还是空的，
   * 若此刻就去查库，四条规则会全部选不到对象、且再也没有机会补查。
   * 因此等可见集就绪后再查一次，且只补查一次。
   */
  let stop = null
  stop = watch(
    () => appMenus.value,
    v => {
      if (v && v.length) {
        prepare()
        if (stop) stop()
      }
    },
    { deep: true, immediate: true }
  )
})

async function tryRule(r) {
  if (!r.ready || r.busy) return
  r.busy = true
  r.result = null
  try {
    const body = await r.run()
    const code = body?.code
    const rejected = code !== 0
    r.result = {
      code: code === -1 ? 'ERR' : String(code),
      message: body?.message || '无返回信息',
      rejected
    }
  } finally {
    r.busy = false
  }
}
</script>

<template>
  <el-card class="rule-wall" data-testid="rule-wall" shadow="never">
    <div class="wall-head">
      <span class="serif-title wall-title">系统会拒绝什么</span>
      <span class="eyebrow">Rules That Say No</span>
      <span class="wall-note">
        下面四条都是<strong>必然失败</strong>的操作：点「试一下」会真的请求后端，回显真实错误码；
        校验发生在写库之前，账本不会因此多一条记录。
      </span>
    </div>

    <div class="wall-grid">
      <div
        v-for="r in rules"
        :key="r.key"
        class="rule"
        :class="{ 'is-done': r.result }"
        :data-testid="`rule-${r.key}`"
      >
        <div class="rule-top">
          <span class="rule-idx mono">{{ r.idx }}</span>
          <span class="rule-name">{{ r.name }}</span>
        </div>
        <p class="rule-sub">{{ r.sub }}</p>
        <p class="rule-obj">
          <span class="rule-obj-k">对象</span>
          <b v-if="r.obj">{{ r.obj }}</b>
          <i v-else-if="!prepared" class="rule-empty">读取中…</i>
          <i v-else class="rule-empty">{{ r.hint }}</i>
        </p>
        <div class="rule-foot">
          <button
            class="rule-try"
            type="button"
            :disabled="!r.ready || r.busy"
            :data-testid="`try-${r.key}`"
            @click="tryRule(r)"
          >
            {{ r.busy ? '请求中…' : '试一下' }}
          </button>
          <span v-if="r.result" class="rule-out" :class="r.result.rejected ? 'ok' : 'bad'">
            <i class="mono">{{ r.result.code }}</i>
            <em>{{ r.result.rejected ? '已拒绝' : '意外通过' }}</em>
          </span>
          <span v-else-if="!r.ready" class="rule-out idle">未就绪</span>
          <span v-else class="rule-out idle">待试</span>
        </div>
        <p v-if="r.result" class="rule-msg">{{ r.result.message }}</p>
      </div>
    </div>
  </el-card>
</template>

<style scoped>
.rule-wall {
  margin-bottom: 14px;
}
.rule-wall :deep(.el-card__body) { padding: 16px 18px 18px; }

.wall-head { display: flex; align-items: baseline; gap: 10px; flex-wrap: wrap; }
.wall-title { font-size: 1rem; color: var(--c-ink); }
.wall-note {
  color: var(--c-hint);
  font-size: 0.7rem;
  line-height: 1.5;
}

.wall-grid {
  margin-top: 12px;
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 12px;
}

.rule {
  border: 1px solid var(--c-line-light);
  border-left: 3px solid var(--c-navy);
  border-radius: var(--r-sm);
  padding: 10px 11px 11px;
  background: var(--c-paper);
  display: flex;
  flex-direction: column;
  min-height: 148px;
}
.rule.is-done { border-left-color: var(--c-brass); }

.rule-top { display: flex; align-items: baseline; gap: 7px; }
.rule-idx {
  font-size: 0.62rem;
  color: var(--c-brass-deep);
  border: 1px solid var(--c-line);
  border-radius: 3px;
  padding: 0 4px;
  line-height: 1.35;
}
.rule-name { font-size: 0.8rem; color: var(--c-ink); font-weight: 600; }

.rule-sub {
  margin: 7px 0 0;
  font-size: 0.68rem;
  color: var(--c-hint);
  line-height: 1.55;
  flex: 1;
}
.rule-obj {
  margin: 8px 0 0;
  font-size: 0.68rem;
  color: var(--c-text);
  line-height: 1.45;
}
.rule-obj-k {
  color: var(--c-hint);
  margin-right: 5px;
  font-size: 0.62rem;
}
.rule-obj b { font-weight: 500; word-break: break-all; }
.rule-empty {
  font-style: normal;
  color: var(--c-amber);
  font-size: 0.66rem;
  line-height: 1.5;
}

.rule-foot {
  margin-top: 9px;
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.rule-try {
  border: 1px solid var(--c-navy);
  background: transparent;
  color: var(--c-navy);
  border-radius: 999px;
  padding: 3px 12px;
  font-size: 0.7rem;
  cursor: pointer;
}
.rule-try:hover:not(:disabled) { background: var(--c-navy); color: #f5efdd; }
.rule-try:disabled { border-color: var(--c-line); color: var(--c-hint); cursor: not-allowed; }

.rule-out {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-size: 0.66rem;
}
.rule-out i { font-style: normal; }
.rule-out em { font-style: normal; }
.rule-out.ok { color: var(--c-green); }
.rule-out.bad { color: var(--c-red); font-weight: 700; }
.rule-out.idle { color: var(--c-hint); }

.rule-msg {
  margin: 6px 0 0;
  font-size: 0.64rem;
  line-height: 1.5;
  color: var(--c-text);
  border-top: 1px dashed var(--c-line-light);
  padding-top: 6px;
  word-break: break-all;
}

@media (max-width: 1400px) {
  .wall-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
}
@media (max-width: 900px) {
  .wall-grid { grid-template-columns: 1fr; }
}
</style>
