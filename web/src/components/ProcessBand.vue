<script setup>
/**
 * 业务主干流程带（布局层常驻）。
 *
 * 形态依据（docs/onboarding-spec.md §1 三参数）：
 *   实体形态 = 单实体 + 状态机 → 画一台资产的"一生"，不是审批链；
 *   认知难点 = 状态与算法 → 主干上标明「借用 / 维修」是分出去又回来的回环，
 *              「报废」是单向出口（终态不再回流）。回环是本产品的结构特征。
 *
 * 计数全部实时取自接口，无写死值；按当前账号可见菜单决定请求范围，
 * 不可见的功能段不发请求（避免无权限账号产生 4xx）。
 */
import { ref, reactive, computed, onMounted, onBeforeUnmount, watch } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import http from '../api/request'
import { listChecks } from '../api/asset'

const props = defineProps({
  menus: { type: Array, default: () => [] }
})

const router = useRouter()
const route = useRoute()

/* 账本序数：壹贰叁肆伍陆 —— 与业务无关的版式语言，不做成通用步骤条 */
const SEGS = [
  { key: 'ledger', no: '壹', name: '入账', tone: 'navy', unit: '台', to: '/asset/info', q: {} },
  { key: 'borrow', no: '贰', name: '借用', tone: 'brass', unit: '台', to: '/asset/borrow', q: { status: '0' }, loop: '归还入账' },
  { key: 'repair', no: '叁', name: '维修', tone: 'bronze', unit: '台', to: '/asset/repair', q: { status: '0' }, loop: '完工复账' },
  { key: 'scrap', no: '肆', name: '报废', tone: 'red', unit: '单', to: '/asset/scrap', q: { status: '0' }, exit: '终态' },
  { key: 'check', no: '伍', name: '盘点', tone: 'slate', unit: '单', to: '/asset/check', q: {} },
  { key: 'report', no: '陆', name: '报表', tone: 'green', unit: '笔', to: '/asset/report', q: {} }
]

const segs = SEGS.map(s => ({
  ...s,
  href: router.resolve({ path: s.to, query: s.q }).href
}))

const brief = reactive({ ledger: '—', borrow: '—', repair: '—', scrap: '—', check: '—', report: '—' })
const collapsed = ref(localStorage.getItem('asset-band') === 'off')
let timer = null

/* 当前账号可见路径（菜单表驱动，与侧边导航同源） */
const visible = computed(() => {
  const set = new Set()
  ;(function walk(list) {
    for (const m of list || []) {
      if (m.path) set.add(m.path)
      if (m.children) walk(m.children)
    }
  })(props.menus)
  return set
})

function toggle() {
  collapsed.value = !collapsed.value
  localStorage.setItem('asset-band', collapsed.value ? 'off' : 'on')
}

function isHere(s) {
  return route.path === s.to
}

function go(s) {
  router.push({ path: s.to, query: s.q })
}

function distOf(list, k) {
  const hit = (list || []).find(x => String(x.k) === k)
  return hit ? hit.v : 0
}

async function load() {
  const can = visible.value

  if (can.has('/asset/info')) {
    try {
      const d = await http.get('/asset/stats/dashboard')
      brief.ledger = d.overview?.totalAssets ?? 0
      brief.borrow = distOf(d.statusDist, '1')
      brief.repair = distOf(d.statusDist, '2')
      brief.scrap = d.reminders?.pendingScrapCount ?? 0
    } catch (e) {
      /* 静默：计数取不到不影响业务 */
    }
  }

  if (can.has('/asset/report')) {
    try {
      const m = await http.get('/asset/stats/movement')
      brief.report = Number(m.added || 0) + Number(m.scrapped || 0)
    } catch (e) { /* 静默 */ }
  }

  if (can.has('/asset/check')) {
    try {
      const c = await listChecks({ page: 1, size: 1 })
      brief.check = c?.total ?? 0
    } catch (e) { /* 静默 */ }
  }
}

onMounted(() => {
  /* 与首页一致的刷新节奏：计数反映台账当前状态，不写死 */
  timer = setInterval(load, 60000)

  /*
   * 菜单由布局层异步取回（me 接口），首次挂载时可见路径还是空的；
   * 必须等它就绪再取数——否则会对着空可见集发请求或一个请求都不发，
   * 计数就会永远停在占位符。
   */
  let stop = null
  stop = watch(
    () => props.menus,
    v => {
      if (v && v.length) {
        load()
        if (stop) stop()
      }
    },
    { deep: true, immediate: true }
  )
})

onBeforeUnmount(() => {
  if (timer) clearInterval(timer)
})
</script>

<template>
  <div class="band" :class="{ collapsed }" data-testid="process-band">
    <div class="band-head">
      <span class="band-mark"></span>
      <span class="serif-title band-title">业务主干</span>
      <span class="eyebrow band-eyebrow">Asset Lifecycle</span>
      <span class="band-hint">一台资产的账本：借用与维修是出去的环，报废是单向出口</span>
      <button class="band-toggle" type="button" data-testid="band-collapse" @click="toggle">
        {{ collapsed ? '展开' : '收起' }}
        <i>{{ collapsed ? '▾' : '▴' }}</i>
      </button>
    </div>

    <div v-show="!collapsed" class="track" data-testid="band-track">
      <template v-for="(s, i) in segs" :key="s.key">
        <span v-if="i" class="link" aria-hidden="true"><i></i></span>
        <a
          class="seg"
          :class="[`seg-${s.tone}`, { 'is-here': isHere(s), 'has-tail': s.loop || s.exit }]"
          :href="s.href"
          :data-testid="`seg-${s.key}`"
          @click.prevent="go(s)"
        >
          <span class="seg-top">
            <span class="seg-no mono">{{ s.no }}</span>
            <span class="seg-name">{{ s.name }}</span>
          </span>
          <span class="seg-val">
            <b class="mono">{{ brief[s.key] }}</b>
            <i class="seg-unit">{{ s.unit }}</i>
          </span>

          <span v-if="s.loop" class="tail loop" :data-testid="`loop-${s.key}`">
            <em>{{ s.loop }}</em>
          </span>
          <span v-if="s.exit" class="tail exit" :data-testid="`exit-${s.key}`">
            <em>{{ s.exit }}</em>
          </span>
        </a>
      </template>
    </div>
  </div>
</template>

<style scoped>
.band {
  background: linear-gradient(180deg, var(--c-card) 0%, var(--c-paper) 100%);
  border-bottom: 3px double rgba(31, 58, 97, 0.22);
  padding: 7px 16px 9px;
  flex: none;
}
.band.collapsed { padding-bottom: 6px; }

.band-head {
  display: flex;
  align-items: center;
  gap: 10px;
  min-height: 20px;
}
.band-mark {
  width: 3px;
  height: 15px;
  background: var(--c-brass);
  border-radius: 1px;
}
.band-title { font-size: 0.92rem; color: var(--c-ink); }
.band-eyebrow { color: var(--c-hint); }
.band-hint {
  color: var(--c-hint);
  font-size: 0.68rem;
  margin-left: 2px;
}
.band-toggle {
  margin-left: auto;
  border: 1px solid var(--c-line);
  background: transparent;
  color: var(--c-hint);
  border-radius: 999px;
  padding: 2px 10px;
  font-size: 0.66rem;
  cursor: pointer;
  display: flex;
  align-items: center;
  gap: 4px;
}
.band-toggle:hover { border-color: var(--c-brass); color: var(--c-navy); }
.band-toggle i { font-style: normal; font-size: 0.6rem; }

/* ── 主干 ── */
.track {
  display: flex;
  align-items: stretch;
  margin-top: 7px;
}
.link {
  width: 18px;
  flex: none;
  display: flex;
  align-items: center;
  justify-content: center;
  position: relative;
}
.link i {
  display: block;
  width: 100%;
  height: 1px;
  background: var(--c-line);
  position: relative;
}
.link i::after {
  content: '';
  position: absolute;
  right: -1px;
  top: -3px;
  border-left: 5px solid var(--c-line);
  border-top: 3.5px solid transparent;
  border-bottom: 3.5px solid transparent;
}

.seg {
  --tone: var(--c-navy);
  flex: 1 1 0;
  min-width: 0;
  position: relative;
  display: flex;
  flex-direction: column;
  gap: 2px;
  padding: 5px 8px 6px 10px;
  background: var(--c-card);
  border: 1px solid var(--c-line-light);
  border-left: 3px solid var(--tone);
  border-radius: var(--r-sm);
  text-decoration: none;
  color: inherit;
  transition: border-color 0.15s, box-shadow 0.15s, transform 0.15s;
}
.seg:hover {
  border-color: var(--c-brass);
  border-left-color: var(--tone);
  box-shadow: 0 2px 8px rgba(31, 58, 97, 0.1);
  transform: translateY(-1px);
}
.seg.is-here {
  background: var(--c-brass-light);
  border-color: var(--c-brass);
  box-shadow: inset 0 -2px 0 var(--c-brass);
}
.seg.has-tail { padding-bottom: 31px; }

.seg-top { display: flex; align-items: baseline; gap: 6px; }
.seg-no {
  font-size: 0.62rem;
  color: var(--tone);
  opacity: 0.75;
}
.seg-name {
  font-size: 0.78rem;
  color: var(--c-ink);
  letter-spacing: 0.02em;
}
.seg-val { display: flex; align-items: baseline; gap: 3px; }
.seg-val b {
  font-size: 1.02rem;
  color: var(--tone);
  line-height: 1.1;
}
.seg-unit { font-size: 0.62rem; color: var(--c-hint); font-style: normal; }

/* 分色调 */
.seg-brass { --tone: var(--c-brass-deep); }
.seg-bronze { --tone: #a9743f; }
.seg-red { --tone: var(--c-red); }
.seg-slate { --tone: #6b7688; }
.seg-green { --tone: var(--c-green); }

/* ── 回环（借用 / 维修：出去还回来） ── */
.tail {
  position: absolute;
  bottom: 3px;
  height: 22px;
  pointer-events: none;
}
.loop {
  /* 居中的小 U 形，只占段宽的一半以内，读起来才是"绕一圈回来"而不是装饰边框 */
  left: 50%;
  right: auto;
  width: 82px;
  transform: translateX(-50%);
  border: 2px dashed var(--tone);
  border-top: 0;
  border-radius: 0 0 11px 11px;
  opacity: 0.82;
}
.loop::before,
.loop::after {
  content: '';
  position: absolute;
  top: -1px;
  width: 0;
  height: 0;
  border-bottom: 6px solid var(--tone);
  border-left: 3.5px solid transparent;
  border-right: 3.5px solid transparent;
}
.loop::before { left: -5px; }
.loop::after { right: -5px; }
.tail em {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  font-style: normal;
  font-size: 0.58rem;
  color: var(--tone);
  opacity: 0.9;
  letter-spacing: 0.04em;
}

/* ── 单向出口（报废：终态不再回流） ── */
.exit {
  left: 50%;
  right: auto;
  width: 1.5px;
  height: 22px;
  transform: translateX(-50%);
  background: var(--c-red);
  opacity: 0.75;
}
.exit::after {
  content: '';
  position: absolute;
  left: -3.5px;
  bottom: -1px;
  border-top: 6px solid var(--c-red);
  border-left: 4px solid transparent;
  border-right: 4px solid transparent;
}
.exit em {
  position: absolute;
  left: 9px;
  top: 50%;
  transform: translateY(-50%);
  white-space: nowrap;
  font-size: 0.57rem;
  color: var(--c-red);
  opacity: 0.95;
}

/* 窄屏：只留主线与计数，回环文字收起（结构仍可见） */
@media (max-width: 1280px) {
  .band { padding: 8px 12px 10px; }
  .band-hint { display: none; }
  .seg { padding: 5px 7px 6px 8px; }
  .seg.has-tail { padding-bottom: 28px; }
  .loop { width: 66px; }
  .seg-name { font-size: 0.72rem; }
  .seg-val b { font-size: 0.92rem; }
  .link { width: 10px; }
  .tail em { display: none; }
}
@media (max-width: 1100px) {
  .seg-no { display: none; }
  .band-eyebrow { display: none; }
}
</style>
