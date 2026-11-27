<template>
  <div class="viewport">
   <div class="stage" :style="{ transform: `scale(${scale})` }">
    <div class="ambient" />

    <!-- 顶栏 -->
    <header class="hud">
      <button class="hud-back" @click="router.push('/dashboard')">
        <svg viewBox="0 0 24 24" width="13" height="13"><path d="M15 5l-7 7 7 7" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"/></svg>
        返回控制台
      </button>
      <div class="hud-title">
        <span class="side-line" />
        <div class="tt">
          <h1 class="t1">固定资产运营监控台</h1>
          <span class="t2">FIXED ASSET OPERATIONS · 折旧口径 年限平均 / 双倍余额递减</span>
        </div>
        <span class="side-line" />
      </div>
      <div class="hud-clock">
        <span class="time">{{ clock }}</span>
        <span class="date">{{ dateText }}</span>
      </div>
    </header>

    <main class="board">
      <!-- 左栏 -->
      <section class="col">
        <!-- ① 资产总值 -->
        <div class="panel value-panel">
          <h4><i class="tab" />资产总值 · 账面口径</h4>
          <div class="value-main">
            <span class="vm-label">资产原值</span>
            <span class="vm-num"><i>¥</i>{{ money(overview.totalValue) }}</span>
          </div>
          <div class="value-split">
            <div><span>资产净值</span><b>¥ {{ money(overview.totalNet) }}</b></div>
            <div><span>累计折旧</span><b class="warn">¥ {{ money(accDepre) }}</b></div>
            <div><span>月折旧额</span><b>¥ {{ money(overview.monthlyDepre) }}</b></div>
            <div><span>年化折旧</span><b>¥ {{ money(overview.yearlyDepre) }}</b></div>
          </div>
          <div class="value-bar">
            <i class="kept" :style="{ width: netPct + '%' }" />
            <span class="vb-note">净值率 {{ netPct }}% · 已折旧 {{ 100 - netPct }}%</span>
          </div>
        </div>

        <!-- ② 状态指标卡 -->
        <div class="panel cards-panel">
          <h4><i class="tab" />在册状态</h4>
          <div class="cards">
            <div v-for="s in statusCards" :key="s.k" class="card" :style="{ '--rc': s.color }">
              <div class="c-top"><span class="c-dot" />{{ s.text }}</div>
              <div class="c-val"><b>{{ s.v }}</b><small>台</small></div>
              <div class="c-bar"><i :style="{ width: s.pct + '%' }" /></div>
            </div>
          </div>
        </div>

        <!-- ③ 近 6 月维修费用 -->
        <div class="panel grow">
          <h4><i class="tab" />近 6 月维修费用</h4>
          <div ref="repairRef" class="chart" />
        </div>
      </section>

      <!-- 中栏 -->
      <section class="col center">
        <div class="deck-head">
          <h4><i class="tab gold" />资产数据雕塑 · 分类原值</h4>
          <span class="deck-note">{{ categoryDist.length }} 类 · {{ overview.totalAssets }} 台在册 · 拖拽旋转</span>
        </div>
        <div class="sculpt-wrap">
          <AssetSculpture3D :bars="sculptBars" />
          <ul class="sculpt-legend">
            <li v-for="b in sculptBars" :key="b.label">
              <i :style="{ background: b.color }" />
              <span class="sl-name">{{ b.label }}</span>
              <span class="sl-pct">{{ b.pct }}%</span>
              <b>¥{{ money(b.value) }}</b>
              <small>{{ b.count }} 台</small>
              <em class="sl-bar"><i :style="{ width: b.pct + '%', background: b.color }" /></em>
            </li>
          </ul>
        </div>

        <div class="duo">
          <div class="panel half">
            <h4><i class="tab" />分类原值排行</h4>
            <ul class="rank">
              <li v-for="r in catRank" :key="r.label">
                <span class="r-name">{{ r.label }}</span>
                <span class="r-track"><i :style="{ width: r.pct + '%', background: r.color }" /></span>
                <span class="r-val">{{ r.count }}</span>
              </li>
              <li v-if="!catRank.length" class="none">暂无数据</li>
            </ul>
          </div>
          <div class="panel half">
            <h4><i class="tab" />月折旧 Top 5</h4>
            <ul class="rank gold">
              <li v-for="d in depreTop" :key="d.k">
                <span class="r-name wide" :title="d.k">{{ d.k }}</span>
                <span class="r-track"><i :style="{ width: d.pct + '%' }" /></span>
                <span class="r-val">¥{{ money(d.v) }}</span>
              </li>
              <li v-if="!depreTop.length" class="none">暂无数据</li>
            </ul>
          </div>
        </div>
      </section>

      <!-- 右栏 -->
      <section class="col">
        <div class="panel pie-panel">
          <h4><i class="tab" />分类构成（台数）</h4>
          <div ref="pieRef" class="chart" />
        </div>

        <div class="panel">
          <h4><i class="tab" />状态分布</h4>
          <div class="stack-wrap">
            <div class="stack">
              <i v-for="s in statusCards" :key="s.k" :style="{ width: s.pct + '%', background: s.color }" :title="`${s.text} ${s.v}`" />
            </div>
            <ul class="stack-legend">
              <li v-for="s in statusCards" :key="s.k">
                <i :style="{ background: s.color }" />{{ s.text }}<b>{{ s.v }}</b><small>{{ s.pct }}%</small>
              </li>
            </ul>
          </div>
        </div>

        <!-- 提醒 / 待办 -->
        <div class="panel alert-panel">
          <h4><i class="tab" />待办与风险提醒</h4>
          <ul class="alerts">
            <li v-for="a in alerts" :key="a.label" :class="{ hot: a.value > 0 }" :style="{ '--rc': a.color }">
              <span class="a-dot" />
              <span class="a-label">{{ a.label }}</span>
              <b>{{ a.value }}</b>
              <small>{{ a.unit }}</small>
            </li>
          </ul>
          <div class="alert-list" v-if="overdueList.length">
            <div class="al-head">
              借用逾期明细
              <span class="al-sum">在借 {{ borrowedCount }} 台 · 逾期 {{ overdueStat.count }} 台 · 最长 {{ overdueStat.maxDays }} 天</span>
            </div>
            <div class="al-row" v-for="o in overdueList" :key="o.key">
              <span class="al-code">{{ o.code }}</span>
              <span class="al-name">{{ o.name }}</span>
              <span class="al-days">逾期 {{ o.days }} 天</span>
            </div>
          </div>

          <div class="alert-list" v-if="repairList.length">
            <div class="al-head">最近维修记录<span class="al-sum">近 {{ repairList.length }} 条</span></div>
            <div class="al-row" v-for="r in repairList" :key="r.key">
              <span class="al-code date">{{ r.date }}</span>
              <span class="al-name">{{ r.name }}</span>
              <span class="al-days rest">¥{{ r.cost }}</span>
            </div>
          </div>
          <div class="alert-list" v-else>
            <div class="al-head">最近维修记录<span class="al-sum">暂无</span></div>
          </div>
        </div>
      </section>
    </main>

    <footer class="hud-foot">
      <span class="src">{{ tickerText }}</span>
      <span class="law">账实相符 · 折旧全程可溯 · 盘点差异闭环</span>
      <span class="src">每 60s 自动刷新</span>
    </footer>
   </div>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import * as echarts from 'echarts'
import http from '../../api/request'
import { listBorrows, listRepairs } from '../../api/asset'
import AssetSculpture3D from '../../components/AssetSculpture3D.vue'

const router = useRouter()
const clock = ref('')
const dateText = ref('')
const scale = ref(1)

const overview = ref({ totalAssets: 0, inUse: 0, totalValue: 0, totalNet: 0, monthlyDepre: 0, yearlyDepre: 0 })
const categoryDist = ref([])
const statusDist = ref([])
const depreTopRaw = ref([])
const repairMonthly = ref([])
const reminders = ref({ overdue: [], pendingScrapCount: 0, maintenanceOverdue: [], maintenanceSoon: [] })
const streams = ref([])
const repairRows = ref([])

const repairRef = ref(null), pieRef = ref(null)
let repairChart = null, pieChart = null
let firstPaint = true
let lastSig = ''
let pollTimer = null, clockTimer = null

const STATUS_TEXT = { '0': '在用', '1': '借出', '2': '维修中', '3': '已报废' }
const STATUS_COLOR = { '0': '#4d9b73', '1': '#d4af5a', '2': '#d97a6a', '3': '#8d96a5' }
// 分类配色：铜金系色阶（与危化品的分类色相区分）
const CAT_COLORS = ['#C9A15A', '#8FB8D9', '#7FA88C', '#B98A6B', '#9C9AB8', '#C97F7F']
const AXIS = { color: '#93A3B8', fontSize: 11 }
const TIP = { backgroundColor: 'rgba(10,16,26,.94)', borderColor: 'rgba(201,161,90,.4)', textStyle: { color: '#EAF1F8', fontSize: 12 } }
const WEEK = ['日', '一', '二', '三', '四', '五', '六']

function fit() { scale.value = Math.min(window.innerWidth / 1920, window.innerHeight / 1080) }

function money(n) {
  return Number(n || 0).toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
}

const accDepre = computed(() => Math.max(0, (overview.value.totalValue || 0) - (overview.value.totalNet || 0)))
const netPct = computed(() => {
  const tv = Number(overview.value.totalValue || 0)
  return tv > 0 ? Math.round(Number(overview.value.totalNet || 0) / tv * 100) : 0
})

/* 状态卡：数量 + 占比 */
const statusCards = computed(() => {
  const rows = statusDist.value.map(s => ({ k: String(s.k), text: s.text || STATUS_TEXT[s.k] || '未知', v: Number(s.v || 0) }))
  const total = Math.max(1, rows.reduce((n, r) => n + r.v, 0))
  return rows.map((r, i) => ({ ...r, color: STATUS_COLOR[r.k] || CAT_COLORS[i % CAT_COLORS.length], pct: Math.round(r.v / total * 100) }))
})

/* 3D 雕塑：分类原值（含占总额比） */
const sculptBars = computed(() => {
  const rows = categoryDist.value.map((c, i) => ({
    label: c.k, value: Number(c.totalValue || 0), count: Number(c.v || 0),
    color: CAT_COLORS[i % CAT_COLORS.length]
  }))
  const tv = Math.max(1, rows.reduce((n, r) => n + r.value, 0))
  return rows.sort((a, b) => b.value - a.value)
    .map(r => ({ ...r, pct: Math.round(r.value / tv * 100) }))
})

/* 分类原值排行 */
const catRank = computed(() => {
  const rows = [...categoryDist.value].map((c, i) => ({
    label: c.k, count: Number(c.v || 0), value: Number(c.totalValue || 0),
    color: CAT_COLORS[i % CAT_COLORS.length]
  })).sort((a, b) => b.value - a.value)
  const max = Math.max(1, ...rows.map(r => r.value))
  return rows.map(r => ({ ...r, pct: Math.round(r.value / max * 100) }))
})

/* 月折旧 Top5 */
const depreTop = computed(() => {
  const rows = depreTopRaw.value.map(d => ({ k: d.k, v: Number(d.v || 0) }))
  const max = Math.max(1, ...rows.map(r => r.v))
  return rows.map(r => ({ ...r, pct: Math.round(r.v / max * 100) }))
})

/* 待办与风险 */
const alerts = computed(() => [
  { label: '借用逾期未还', value: reminders.value.overdue?.length || 0, unit: '台', color: '#d97a6a' },
  { label: '待审批报废', value: reminders.value.pendingScrapCount || 0, unit: '单', color: '#d4af5a' },
  { label: '保养已到期', value: reminders.value.maintenanceOverdue?.length || 0, unit: '台', color: '#C9A15A' },
  { label: '保养临期(7日)', value: reminders.value.maintenanceSoon?.length || 0, unit: '台', color: '#8FB8D9' }
])

/* 逾期明细（取前 4） */
function daysBetween(a, b) { return Math.max(1, Math.round((b - a) / 864e5)) }
const overdueList = computed(() => {
  const now = new Date()
  return (reminders.value.overdue || []).slice(0, 4).map((o, i) => ({
    key: o.borrowId || o.id || i,
    code: o.assetCode || o.code || '—',
    name: o.assetName || o.name || '—',
    days: o.expectReturn ? daysBetween(new Date(String(o.expectReturn).replace(' ', 'T')), now) : '—'
  }))
})

const repairList = computed(() => repairRows.value.slice(0, 5).map((r, i) => ({
  key: r.repairId || r.id || i,
  date: String(r.repairDate || r.createTime || '').slice(5, 10),
  name: r.assetName || r.assetCode || '—',
  cost: Number(r.repairCost ?? r.cost ?? 0).toLocaleString('zh-CN', { minimumFractionDigits: 0, maximumFractionDigits: 0 })
})))

const borrowedCount = computed(() => (statusDist.value.find(s => String(s.k) === '1')?.v) || 0)
const overdueStat = computed(() => {
  const list = reminders.value.overdue || []
  const now = new Date()
  const days = list.map(o => o.expectReturn
    ? daysBetween(new Date(String(o.expectReturn).replace(' ', 'T')), now) : 0)
  return { count: list.length, maxDays: days.length ? Math.max(...days) : 0 }
})

const tickerText = computed(() =>
  streams.value.length
    ? streams.value.map(s => `${s.time}　${s.text}`).join('　　　·　　')
    : '暂无流转记录')

function tick() {
  const d = new Date()
  clock.value = d.toLocaleTimeString('zh-CN', { hour12: false })
  dateText.value = `${d.getFullYear()} 年 ${d.getMonth() + 1} 月 ${d.getDate()} 日 · 星期${WEEK[d.getDay()]}`
}

/* ── 图表：实例持久化 + 静默更新（不重播入场动画、不重建 canvas） ── */
function render() {
  const animate = firstPaint
  firstPaint = false

  // 维修费用柱图（近 6 月）
  if (repairRef.value) {
    const rows = repairMonthly.value || []
    if (!repairChart) repairChart = echarts.init(repairRef.value)
    const c1 = repairChart
    c1.setOption({
      animation: animate,
      tooltip: { ...TIP, trigger: 'axis', formatter: p => `${p[0].axisValue}<br/>维修费用 ¥${Number(p[0].value || 0).toLocaleString()}` },
      grid: { left: 52, right: 14, top: 16, bottom: 22 },
      xAxis: { type: 'category', data: rows.map(r => String(r.ym).slice(2)), axisLabel: AXIS, axisLine: { lineStyle: { color: 'rgba(201,161,90,.3)' } } },
      yAxis: { type: 'value', splitLine: { lineStyle: { color: 'rgba(201,161,90,.10)' } }, axisLabel: AXIS },
      series: [{
        type: 'bar', barWidth: 16, data: rows.map(r => Number(r.cost || 0)),
        itemStyle: {
          borderRadius: [3, 3, 0, 0],
          color: new echarts.graphic.LinearGradient(0, 0, 0, 1, [
            { offset: 0, color: 'rgba(201,161,90,.95)' }, { offset: 1, color: 'rgba(201,161,90,.22)' }
          ])
        },
        label: { show: false }
      }]
    }, { notMerge: true })
  }

  // 分类构成环形
  if (pieRef.value) {
    const rows = categoryDist.value
    const total = rows.reduce((n, r) => n + Number(r.v || 0), 0)
    if (!pieChart) pieChart = echarts.init(pieRef.value)
    const c2 = pieChart
    c2.setOption({
      animation: animate,
      tooltip: { ...TIP, trigger: 'item', formatter: p => `${p.name}<br/>${p.value} 台 (${p.percent}%)` },
      legend: { bottom: 0, icon: 'circle', itemWidth: 9, itemHeight: 9, textStyle: { color: '#93A3B8', fontSize: 11 } },
      graphic: [
        { type: 'text', left: 'center', top: '34%', style: { text: String(total), fill: '#C9A15A', fontSize: 26, fontWeight: 700, fontFamily: 'Consolas, monospace' } },
        { type: 'text', left: 'center', top: '46%', style: { text: '台在册', fill: '#93A3B8', fontSize: 11 } }
      ],
      series: [{
        type: 'pie', radius: ['46%', '68%'], center: ['50%', '40%'],
        itemStyle: { borderColor: 'rgba(8,12,20,.8)', borderWidth: 2 },
        label: { show: false }, emphasis: { scale: true, scaleSize: 6 },
        data: rows.map((r, i) => ({ name: r.k, value: Number(r.v || 0), itemStyle: { color: CAT_COLORS[i % CAT_COLORS.length] } }))
      }]
    }, { notMerge: true })
  }
}

/* ── 数据加载 ── */
async function load() {
  const data = await http.get('/asset/stats/dashboard')
  const sig = JSON.stringify([data.overview, data.categoryDist, data.statusDist,
    data.depreTop, data.repairMonthly, (data.reminders?.overdue || []).length,
    data.reminders?.pendingScrapCount, (data.reminders?.maintenanceOverdue || []).length,
    (data.reminders?.maintenanceSoon || []).length])
  overview.value = data.overview || overview.value
  categoryDist.value = data.categoryDist || []
  statusDist.value = data.statusDist || []
  depreTopRaw.value = data.depreTop || []
  repairMonthly.value = data.repairMonthly || []
  reminders.value = data.reminders || reminders.value
  if (sig === lastSig && !firstPaint) return   // 数据未变：不重绘，避免闪动
  lastSig = sig
  render()
}

/* 页脚流转 ticker：最近借用与维修记录 */
async function loadStreams() {
  try {
    const [b, r] = await Promise.all([
      listBorrows({ page: 1, size: 3 }), listRepairs({ page: 1, size: 3 })
    ])
    const items = []
    ;(b?.records || []).forEach(x => items.push({
      time: String(x.borrowTime || x.borrowDate || x.createTime || '').slice(5, 16),
      text: `借用 ${x.assetName || x.assetCode || ''}${x.borrower ? ' · ' + x.borrower : ''}`
    }))
    repairRows.value = r?.records || []
    repairRows.value.forEach(x => items.push({
      time: String(x.repairDate || x.createTime || '').slice(5, 16),
      text: `维修 ${x.assetName || x.assetCode || ''}`
    }))
    streams.value = items.filter(i => i.time).sort((a, b2) => b2.time.localeCompare(a.time)).slice(0, 5)
  } catch (e) { /* ticker 失败不影响主数据 */ }
}

function onResize() { repairChart?.resize(); pieChart?.resize() }

onMounted(async () => {
  fit()
  window.addEventListener('resize', fit)
  window.addEventListener('resize', onResize)
  tick()
  await load()
  loadStreams()
  clockTimer = setInterval(tick, 1000)
  pollTimer = setInterval(() => { load(); loadStreams() }, 60000)
})

onBeforeUnmount(() => {
  window.removeEventListener('resize', fit)
  window.removeEventListener('resize', onResize)
  clearInterval(clockTimer)
  clearInterval(pollTimer)
  repairChart?.dispose(); pieChart?.dispose()
})
</script>

<style scoped>
.viewport { position: fixed; inset: 0; overflow: hidden; display: flex; align-items: center; justify-content: center; background: #05080F; }
.stage {
  position: relative; flex: none; width: 1920px; height: 1080px;
  transform-origin: center center; padding: 22px 24px 14px;
  display: flex; flex-direction: column; gap: 12px;
  color: #C6D3E0;
  background: url(/screen-bg.jpg) center / 100% 100% no-repeat, #05080F;
}
.ambient { position: absolute; inset: 0; pointer-events: none; background: linear-gradient(180deg, transparent 62%, rgba(4, 7, 13, 0.5)); }

.hud { position: relative; z-index: 3; height: 74px; display: grid; grid-template-columns: 1fr auto 1fr; align-items: center; }
.hud-back {
  justify-self: start; display: inline-flex; align-items: center; gap: 6px; padding: 7px 16px; cursor: pointer;
  font-size: 13px; letter-spacing: 0.08em; color: #D9BC7E;
  background: rgba(24, 20, 12, 0.6); border: 1px solid rgba(201, 161, 90, 0.32);
  transition: background 0.2s, border-color 0.2s;
}
.hud-back:hover { background: rgba(201, 161, 90, 0.14); border-color: rgba(201, 161, 90, 0.6); }
.hud-title { display: flex; align-items: center; gap: 22px; }
.side-line { position: relative; width: 150px; height: 1px; background: linear-gradient(90deg, transparent, rgba(201, 161, 90, 0.7)); }
.side-line::after { content: ''; position: absolute; right: -4px; top: -2.5px; width: 6px; height: 6px; transform: rotate(45deg); background: rgba(217, 188, 126, 0.8); }
.hud-title .side-line:last-child { background: linear-gradient(270deg, transparent, rgba(201, 161, 90, 0.7)); }
.hud-title .side-line:last-child::after { right: auto; left: -4px; }
.tt { display: flex; flex-direction: column; align-items: center; gap: 5px; }
.hud-title .t1 {
  margin: 0; font-size: 33px; font-weight: 700; letter-spacing: 0.14em; color: #F5EBD8;
  text-shadow: 0 0 22px rgba(217, 188, 126, 0.5), 0 0 54px rgba(201, 161, 90, 0.26), 0 2px 0 rgba(0, 0, 0, 0.45);
}
.hud-title .t2 { font-size: 11px; letter-spacing: 0.3em; color: rgba(217, 188, 126, 0.55); }
.hud-clock { justify-self: end; display: flex; flex-direction: column; align-items: flex-end; gap: 2px; }
.hud-clock .time { font-family: var(--f-mono); font-size: 31px; color: #D9BC7E; text-shadow: 0 0 16px rgba(217, 188, 126, 0.6); }
.hud-clock .date { font-size: 12px; letter-spacing: 0.1em; color: rgba(150, 165, 185, 0.85); }

.board { position: relative; z-index: 3; flex: 1; display: grid; grid-template-columns: 440px 952px 440px; gap: 18px; min-height: 0; }
.col { display: flex; flex-direction: column; gap: 12px; min-height: 0; }
.panel {
  position: relative; display: flex; flex-direction: column; padding: 12px 16px 14px;
  background: linear-gradient(180deg, rgba(26, 32, 46, 0.42), rgba(8, 12, 20, 0.36));
  backdrop-filter: blur(12px) saturate(1.15);
  border: 1px solid rgba(201, 161, 90, 0.2);
  box-shadow: inset 0 1px 0 rgba(245, 235, 216, 0.08), inset 0 0 46px rgba(150, 110, 50, 0.07), 0 10px 32px rgba(0, 0, 0, 0.4);
}
.panel::before, .panel::after { content: ''; position: absolute; width: 18px; height: 18px; pointer-events: none; }
.panel::before { top: -1px; left: -1px; border-top: 2px solid rgba(217, 188, 126, 0.6); border-left: 2px solid rgba(217, 188, 126, 0.6); }
.panel::after { bottom: -1px; right: -1px; border-bottom: 2px solid rgba(217, 188, 126, 0.32); border-right: 2px solid rgba(217, 188, 126, 0.32); }
.panel.grow { flex: 1; }
.panel.pie-panel { height: 236px; flex: none; }
.panel h4 { display: flex; align-items: center; gap: 8px; margin: 0 0 8px; font-size: 13.5px; font-weight: 600; letter-spacing: 0.1em; color: #E3D2AE; }
.panel h4 .tab { width: 3px; height: 12px; background: linear-gradient(180deg, #C9A15A, transparent); }
.panel h4 .tab.gold { background: linear-gradient(180deg, #E8C87A, transparent); }
.chart { flex: 1; min-height: 0; height: 100%; }
.none { margin: auto; color: rgba(150, 165, 185, 0.6); font-size: 12.5px; }

/* ① 总值 */
.value-panel { height: 258px; flex: none; }
.value-main { display: flex; flex-direction: column; gap: 4px; padding: 2px 0 8px; }
.vm-label { font-size: 12px; letter-spacing: 0.16em; color: rgba(217, 188, 126, 0.75); }
.vm-num {
  font-family: var(--f-mono); font-size: 44px; font-weight: 700; line-height: 1; color: #F5EBD8;
  text-shadow: 0 0 24px rgba(217, 188, 126, 0.45);
}
.vm-num i { font-style: normal; font-size: 22px; margin-right: 6px; color: #C9A15A; }
.value-split { display: grid; grid-template-columns: 1fr 1fr; gap: 6px 14px; padding-bottom: 10px; }
.value-split div { display: flex; align-items: baseline; justify-content: space-between; gap: 8px; border-bottom: 1px dashed rgba(201, 161, 90, 0.16); padding-bottom: 4px; }
.value-split span { font-size: 11.5px; color: rgba(150, 165, 185, 0.9); }
.value-split b { font-family: var(--f-mono); font-size: 13px; color: #E3D2AE; }
.value-split b.warn { color: #D9885F; }
.value-bar { position: relative; height: 12px; background: rgba(217, 188, 126, 0.12); overflow: hidden; margin-top: auto; }
.value-bar .kept { display: block; height: 100%; background: linear-gradient(90deg, rgba(201, 161, 90, 0.35), #E8C87A); box-shadow: 0 0 14px rgba(217, 188, 126, 0.5); transition: width 0.8s ease; }
.vb-note { position: absolute; right: 0; top: -18px; font-family: var(--f-mono); font-size: 11px; color: rgba(217, 188, 126, 0.8); }

/* ② 状态卡 */
.cards-panel { height: 196px; flex: none; }
.cards { flex: 1; display: grid; grid-template-columns: 1fr 1fr; grid-template-rows: 1fr 1fr; gap: 8px; }
.card {
  display: flex; flex-direction: column; justify-content: center; gap: 4px;
  padding: 6px 12px; border: 1px solid rgba(201, 161, 90, 0.18);
  background: linear-gradient(135deg, rgba(34, 40, 56, 0.5), rgba(8, 12, 20, 0.34));
}
.c-top { display: flex; align-items: center; gap: 6px; font-size: 12px; color: #C6D3E0; }
.c-dot { width: 6px; height: 6px; border-radius: 50%; background: var(--rc); box-shadow: 0 0 8px var(--rc); }
.c-val { display: flex; align-items: baseline; gap: 3px; }
.c-val b { font-family: var(--f-mono); font-size: 25px; line-height: 1; color: var(--rc); text-shadow: 0 0 14px color-mix(in srgb, var(--rc) 45%, transparent); }
.c-val small { font-size: 11px; color: rgba(150, 165, 185, 0.8); }
.c-bar { height: 3px; background: rgba(201, 161, 90, 0.12); overflow: hidden; }
.c-bar i { display: block; height: 100%; background: linear-gradient(90deg, transparent, var(--rc)); transition: width 0.7s ease; }

/* ③ 雕塑区 */
.deck-head { height: 28px; display: flex; align-items: center; justify-content: space-between; }
.deck-head h4 { display: flex; align-items: center; gap: 8px; margin: 0; font-size: 14.5px; letter-spacing: 0.1em; color: #E3D2AE; }
.deck-note { font-size: 12px; color: rgba(150, 165, 185, 0.9); font-family: var(--f-mono); }
.sculpt-wrap {
  position: relative; flex: 1; display: grid; grid-template-columns: 1fr 260px; gap: 12px;
  padding: 6px 10px 12px; min-height: 0;
  background: radial-gradient(70% 60% at 38% 42%, rgba(150, 110, 50, 0.13), transparent 72%);
}
.sculpt-legend { list-style: none; margin: 0; padding: 8px 0; display: flex; flex-direction: column; justify-content: center; gap: 16px; }
.sculpt-legend li { position: relative; display: grid; grid-template-columns: 9px 1fr auto auto auto; align-items: center; gap: 8px; padding: 6px 0 8px; border-bottom: 1px dashed rgba(201, 161, 90, 0.16); }
.sculpt-legend .sl-pct { font-family: var(--f-mono); font-size: 12.5px; color: #C9A15A; }
.sculpt-legend .sl-bar { position: absolute; left: 17px; right: 0; bottom: 2px; height: 3px; background: rgba(201, 161, 90, 0.12); }
.sculpt-legend .sl-bar i { display: block; height: 100%; transition: width 0.7s ease; }
.sculpt-legend i { width: 9px; height: 9px; border-radius: 2px; flex: none; }
.sl-name { flex: 1; font-size: 12.5px; color: #C6D3E0; }
.sculpt-legend b { font-family: var(--f-mono); font-size: 12.5px; color: #E3D2AE; }
.sculpt-legend small { font-family: var(--f-mono); font-size: 11px; color: rgba(150, 165, 185, 0.8); width: 38px; text-align: right; }

/* ④ 底部两栏 */
.duo { height: 250px; flex: none; display: grid; grid-template-columns: 1fr 1fr; gap: 18px; }
.panel.half { height: 100%; }
.rank { flex: 1; list-style: none; margin: 0; padding: 2px 0; display: flex; flex-direction: column; justify-content: space-evenly; }
.rank li { display: flex; align-items: center; gap: 10px; }
.rank .r-name { width: 76px; flex: none; font-size: 12px; color: #C6D3E0; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.rank .r-name.wide { width: 104px; }
.rank .r-track { flex: 1; height: 13px; background: rgba(201, 161, 90, 0.1); overflow: hidden; }
.rank .r-track i { display: block; height: 100%; transition: width 0.7s ease; }
.rank .r-val { width: 46px; text-align: right; font-family: var(--f-mono); font-size: 12.5px; color: #E3D2AE; }
.rank.gold .r-track i { background: linear-gradient(90deg, rgba(201, 161, 90, 0.3), #E8C87A); box-shadow: 0 0 12px rgba(217, 188, 126, 0.4); }
.rank.gold .r-val { width: 76px; }

/* ⑤ 状态堆叠 */
.stack-wrap { flex: 1; display: flex; flex-direction: column; justify-content: center; gap: 16px; }
.stack { display: flex; height: 20px; border: 1px solid rgba(201, 161, 90, 0.18); overflow: hidden; }
.stack i { height: 100%; transition: width 0.7s ease; }
.stack-legend { list-style: none; margin: 0; padding: 0; display: grid; grid-template-columns: 1fr 1fr; gap: 5px 12px; }
.stack-legend li { display: flex; align-items: center; gap: 6px; font-size: 12px; color: #C6D3E0; }
.stack-legend i { width: 9px; height: 9px; border-radius: 2px; }
.stack-legend b { margin-left: auto; font-family: var(--f-mono); color: #F5EBD8; }
.stack-legend small { font-family: var(--f-mono); font-size: 10.5px; color: rgba(150, 165, 185, 0.75); width: 34px; text-align: right; }

/* ⑥ 待办提醒 */
.alert-panel { flex: 1; min-height: 0; overflow: hidden; }
.alerts { list-style: none; margin: 0 0 8px; padding: 0; }
.alerts li { display: flex; align-items: baseline; gap: 8px; padding: 5px 0; border-bottom: 1px dashed rgba(201, 161, 90, 0.14); }
.alerts .a-dot { width: 6px; height: 6px; border-radius: 50%; background: rgba(150, 165, 185, 0.4); transform: translateY(-2px); }
.alerts li.hot .a-dot { background: var(--rc); box-shadow: 0 0 9px var(--rc); }
.alerts .a-label { flex: 1; font-size: 12.5px; color: #C6D3E0; }
.alerts b { font-family: var(--f-mono); font-size: 17px; color: rgba(150, 165, 185, 0.7); }
.alerts li.hot b { color: var(--rc); text-shadow: 0 0 12px color-mix(in srgb, var(--rc) 45%, transparent); }
.alerts small { font-size: 10.5px; color: rgba(150, 165, 185, 0.7); }
.alert-list { border-top: 1px solid rgba(201, 161, 90, 0.16); padding-top: 7px; margin-top: 4px; }
.al-head { display: flex; justify-content: space-between; align-items: baseline; gap: 8px; font-size: 11px; letter-spacing: 0.1em; color: rgba(217, 188, 126, 0.7); margin-bottom: 6px; }
.al-sum { font-family: var(--f-mono); font-size: 11px; letter-spacing: 0; color: rgba(150, 165, 185, 0.9); }
.al-row { display: flex; align-items: center; gap: 8px; padding: 3px 0; font-size: 11.5px; }
.al-code { font-family: var(--f-mono); color: #8FB8D9; width: 96px; flex: none; }
.al-name { flex: 1; color: #C6D3E0; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.al-days { font-family: var(--f-mono); color: #D97A6A; }
.al-code.date { color: rgba(150, 165, 185, 0.9); width: 52px; }
.al-days.rest { color: #C9A15A; }

/* 页脚 */
.hud-foot {
  position: relative; z-index: 3; height: 28px;
  display: flex; justify-content: space-between; align-items: center; gap: 16px;
  border-top: 1px solid rgba(201, 161, 90, 0.14);
  font-size: 12px; color: rgba(150, 165, 185, 0.78); letter-spacing: 0.04em;
}
.hud-foot .law { color: rgba(217, 188, 126, 0.65); letter-spacing: 0.16em; }
.hud-foot .src { font-family: var(--f-mono); font-size: 11.5px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; max-width: 760px; }

@media (prefers-reduced-motion: reduce) {
  .value-bar .kept, .stack i, .rank .r-track i { transition: none; }
}
</style>
