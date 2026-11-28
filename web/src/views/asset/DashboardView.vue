<script setup>
import { ref, onMounted, onBeforeUnmount, computed, inject, watch } from 'vue'
import * as echarts from 'echarts'
import CountUp from '../../components/CountUp.vue'
import SkeletonBlocks from '../../components/SkeletonBlocks.vue'
import http from '../../api/request'
import { listBorrows, listRepairs } from '../../api/asset'
import { useRouter } from 'vue-router'
const router = useRouter()

const overview = ref({ totalAssets: 0, inUse: 0, totalValue: 0, totalNet: 0, yearlyDepre: 0 })
const reminders = ref({ overdue: [], pendingScrapCount: 0, maintenanceOverdue: [], maintenanceSoon: [] })
const updatedAt = ref('')
const streams = ref([])
const loaded = ref(false)
const charts = []
let pollTimer = null

const inUseRate = ref(0)

/* 当前账号可见菜单：首页「最近流转」按权限取数，没有借用/维修权限就不发请求 */
const appMenus = inject('appMenus', ref([]))
const visiblePaths = computed(() => {
  const set = new Set()
  ;(function walk(list) {
    for (const m of list || []) {
      if (m.path) set.add(m.path)
      if (m.children) walk(m.children)
    }
  })(appMenus.value)
  return set
})

/* 图表配色跟随主题：切换深色时读到的就是夜色账本的色板 */
function palette() {
  const dark = document.documentElement.classList.contains('dark')
  return {
    bar: dark ? '#6f92c4' : '#1f3a61',
    brass: dark ? '#d4af5a' : '#b8933d',
    brassSoft: dark ? 'rgba(212,175,90,0.85)' : 'rgba(184,147,61,0.85)',
    navySoft: dark ? 'rgba(111,146,196,0.92)' : 'rgba(31,58,97,0.92)',
    green: dark ? '#4d9b73' : '#2f855a',
    slate: '#8d96a5',
    red: dark ? '#d97a6a' : '#b54334',
    axis: dark ? '#3a4557' : '#d9d5c3',
    split: dark ? '#232c3c' : '#e9e6d8',
    title: dark ? '#e8ecf3' : '#1c2a3f'
  }
}

const STATUS_TEXT = { '0': '在用', '1': '借出', '2': '维修中', '3': '已报废' }
const STATUS_COLOR = { '0': '#2f855a', '1': '#b7791f', '2': '#b54334', '3': '#8d96a5' }

function render(id, option) {
  const el = document.getElementById(id)
  if (!el) return
  const chart = echarts.init(el)
  chart.setOption(option)
  charts.push(chart)
}

async function load() {
  const pal = palette()
  const data = await http.get('/asset/stats/dashboard')
  overview.value = data.overview
  reminders.value = data.reminders
  updatedAt.value = new Date().toLocaleString('zh-CN', { hour12: false })
  loaded.value = true

  const inUse = data.statusDist.find(s => s.k === '0')
  inUseRate.value = overview.value.totalAssets ? Math.round((inUse.v / overview.value.totalAssets) * 100) : 0

  /* 等骨架让位、容器有尺寸后再画 */
  requestAnimationFrame(() => {
    charts.forEach(c => c.dispose())
    charts.length = 0

    render('categoryChart', {
      title: { text: '各分类资产数量与原值', left: 10, top: 6, textStyle: { fontSize: 13, fontFamily: 'KaiTi, STKaiti, serif' }, color: pal.title },
      tooltip: {
        trigger: 'axis',
        formatter: params => {
          const p = params[0]
          return `${p.name}<br/>数量：${p.value} 项<br/>原值：¥${data.categoryDist[p.dataIndex].totalValue}`
        }
      },
      grid: { left: 46, right: 24, top: 40, bottom: 34 },
      xAxis: { type: 'category', data: data.categoryDist.map(m => m.k), axisLine: { lineStyle: { color: pal.axis } }, axisLabel: { color: pal.title } },
      yAxis: { type: 'value', splitLine: { lineStyle: { color: pal.split } }, axisLabel: { color: pal.title } },
      series: [{
        name: '数量',
        type: 'bar',
        data: data.categoryDist.map(m => m.v),
        barWidth: 34,
        itemStyle: { color: pal.bar, borderRadius: [3, 3, 0, 0], opacity: 0.92 },
        label: {
          show: true,
          position: 'top',
          color: pal.brass,
          fontFamily: 'Consolas, monospace',
          fontSize: 11,
          formatter: p => '¥' + (Number(data.categoryDist[p.dataIndex].totalValue) / 10000).toFixed(1) + '万'
        }
      }]
    })

    render('statusChart', {
      title: { text: '资产状态分布', left: 10, top: 6, textStyle: { fontSize: 13, fontFamily: 'KaiTi, STKaiti, serif' }, color: pal.title },
      tooltip: { trigger: 'item' },
      legend: { bottom: 0, itemWidth: 14, itemHeight: 8, textStyle: { color: pal.title, fontSize: 11 } },
      series: [{
        type: 'pie',
        radius: ['42%', '64%'],
        center: ['50%', '46%'],
        itemStyle: { borderColor: '#fffdf6', borderWidth: 2 },
        label: { show: false },
        data: data.statusDist.map(m => ({
          name: m.text || STATUS_TEXT[m.k] || m.k, value: m.v,
          itemStyle: { color: STATUS_COLOR[String(m.k)] }
        }))
      }]
    })

    render('repairChart', {
      title: { text: '近 6 个月维修费用', left: 10, top: 6, textStyle: { fontSize: 13, fontFamily: 'KaiTi, STKaiti, serif' }, color: pal.title },
      tooltip: { trigger: 'axis' },
      grid: { left: 46, right: 14, top: 40, bottom: 30 },
      xAxis: { type: 'category', data: data.repairMonthly.map(m => m.ym), axisLine: { lineStyle: { color: pal.axis } }, axisLabel: { color: pal.title } },
      yAxis: { type: 'value', splitLine: { lineStyle: { color: pal.split } }, axisLabel: { color: pal.title } },
      series: [{
        type: 'bar',
        data: data.repairMonthly.map(m => m.cost),
        barWidth: 22,
        itemStyle: { color: pal.brassSoft, borderRadius: [3, 3, 0, 0] }
      }]
    })

    render('depreChart', {
      title: { text: '月折旧额 TOP5', left: 10, top: 6, textStyle: { fontSize: 13, fontFamily: 'KaiTi, STKaiti, serif' }, color: pal.title },
      tooltip: { trigger: 'axis' },
      grid: { left: 130, right: 30, top: 40, bottom: 30 },
      xAxis: { type: 'value', splitLine: { lineStyle: { color: pal.split } }, axisLabel: { color: pal.title } },
      yAxis: { type: 'category', data: data.depreTop.map(m => m.k).reverse(), axisLine: { lineStyle: { color: pal.axis } }, axisLabel: { color: pal.title } },
      series: [{
        type: 'bar',
        data: data.depreTop.map(m => m.v).reverse(),
        barWidth: 14,
        itemStyle: { color: pal.bar, borderRadius: [0, 3, 3, 0], opacity: 0.92 }
      }]
    })
  })

  /* 最近流转流（按当前账号权限取数，无权限的段不请求） */
  await loadStreams()
}

/**
 * 最近流转：只请求当前账号确实有权限的列表。
 * 普通员工没有借用/维修菜单，若照旧请求会拿到 403 并弹出错误提示，
 * 而这些数据本来就不该给他看。
 */
async function loadStreams() {
  const can = visiblePaths.value
  if (!can.size) return
  const wantBorrow = can.has('/asset/borrow')
  const wantRepair = can.has('/asset/repair')
  if (!wantBorrow && !wantRepair) {
    streams.value = []
    return
  }
  try {
    const [borrows, repairs] = await Promise.all([
      wantBorrow ? listBorrows({ page: 1, size: 4 }) : Promise.resolve({ records: [] }),
      wantRepair ? listRepairs({ page: 1, size: 4 }) : Promise.resolve({ records: [] })
    ])
    streams.value = [
      ...borrows.records.map(b => ({
        key: 'b' + b.borrowId,
        type: b.status === '0' ? '借出' : '归还',
        cls: b.status === '0' ? 'warn' : 'ok',
        text: `「${b.assetName}」${b.status === '0' ? '被借出' : '已归还'} · ${b.purpose || '日常借用'}`,
        time: String(b.borrowTime || '').replace('T', ' ').slice(0, 16)
      })),
      ...repairs.records.map(r => ({
        key: 'r' + r.repairId,
        type: r.status === '0' ? '报修' : '修复',
        cls: r.status === '0' ? 'bad' : 'ok',
        text: `「${r.assetName}」${r.faultDesc}`,
        time: String(r.createTime || '').replace('T', ' ').slice(0, 16)
      }))
    ].sort((a, b) => (a.time < b.time ? 1 : -1)).slice(0, 6)
  } catch (e) {
    /* 静默：最近流转取不到不影响看板其余区块 */
  }
}

function startPolling() {
  clearInterval(pollTimer)
  pollTimer = setInterval(() => {
    if (!document.hidden) load()
  }, 30000)
}

function onVisibility() {
  if (!document.hidden) load()
}

function onThemeChange() {
  if (loaded.value) load()
}

onMounted(() => {
  load()
  startPolling()
  document.addEventListener('visibilitychange', onVisibility)
  window.addEventListener('asset-theme', onThemeChange)

  /*
   * 菜单由布局层异步取回，首次 load 时可见集还是空的，流转取数会被跳过。
   * 等可见集就绪后补取一次，且只补一次。
   */
  let stop = null
  stop = watch(
    () => appMenus.value,
    v => {
      if (v && v.length) {
        loadStreams()
        if (stop) stop()
      }
    },
    { deep: true, immediate: true }
  )
})
onBeforeUnmount(() => {
  charts.forEach(c => c.dispose())
  clearInterval(pollTimer)
  document.removeEventListener('visibilitychange', onVisibility)
  window.removeEventListener('asset-theme', onThemeChange)
})
</script>

<template>
  <div class="dash">
    <div class="dash-head">
      <div>
        <div class="eyebrow">Asset Admin · 固定资产管理</div>
        <h1 class="serif-title dash-title">资产运营总览</h1>
        <p class="dash-sub">当前台账的汇总数据，随登记实时更新。</p>
      </div>
      <div class="dash-meta">
        <span class="mono meta-time">更新 {{ updatedAt }}</span>
        <button class="btn-capsule" @click="load">刷新数据</button>
        <button class="btn-capsule screen-btn" @click="router.push('/screen')">大屏放映</button>
      </div>
    </div>

    <!-- 统计卡：count-up 数字滚动 -->
    <el-row :gutter="14">
      <el-col v-for="(s, i) in [
        { label: '资产总数', value: overview.totalAssets, sub: `在用 ${overview.inUse} 项`, pre: '', dec: 0 },
        { label: '资产原值合计', value: overview.totalValue, sub: '按购置价格统计', pre: '¥', dec: 0 },
        { label: '净值合计', value: overview.totalNet, sub: '原值 − 已计提折旧', pre: '¥', dec: 0 },
        { label: '年折旧额（估）', value: overview.yearlyDepre, sub: '当前月折旧 × 12', pre: '¥', dec: 0 }
      ]" :key="i" :span="6">
        <el-card class="ticket-card lift stat">
          <div class="stat-label micro-label">{{ s.label }}</div>
          <div class="stat-value mono">{{ s.pre }}<CountUp :value="Number(s.value)" :decimals="s.dec" /></div>
          <div class="stat-sub">{{ s.sub }}</div>
        </el-card>
      </el-col>
    </el-row>

    <!-- 主图 + 深色特写面板 -->
    <el-row :gutter="14" style="margin-top: 14px">
      <el-col :span="16" class="col-flex">
        <el-card class="chart-card">
          <SkeletonBlocks v-if="!loaded" type="chart" />
          <div v-show="loaded" id="categoryChart" class="chart-wide" />
        </el-card>
      </el-col>
      <el-col :span="8" class="col-flex">
        <div class="dark-panel">
          <div class="dark-head">
            <div class="ring" :style="{ background: `conic-gradient(#b8933d ${inUseRate * 3.6}deg, #2a3f5f 0deg)` }">
              <div class="ring-inner"><b class="mono">{{ inUseRate }}%</b><span>在用率</span></div>
            </div>
            <div class="dark-title">
              <div class="eyebrow" style="color: rgba(240,230,200,.6)">Health of Ledger</div>
              <div class="serif-title" style="color: #f5efdd; font-size: 1.1rem">账面健康度</div>
            </div>
          </div>
          <div class="dark-body">
            <div class="dark-item">
              <span>待审批报废</span><b class="mono">{{ reminders.pendingScrapCount }} 件</b>
            </div>
            <div class="dark-item">
              <span>超期未还</span><b class="mono">{{ reminders.overdue.length }} 笔</b>
            </div>
            <div v-for="(o, i) in reminders.overdue" :key="'o' + i" class="dark-sub">
              「{{ o.assetName }}」逾期 · {{ String(o.expectReturn).slice(5, 10) }} 应还
            </div>
            <div class="dark-item">
              <span>保养到期（7 日内）</span><b class="mono">{{ reminders.maintenanceOverdue.length + reminders.maintenanceSoon.length }} 台</b>
            </div>
            <div v-for="(m, i) in reminders.maintenanceOverdue" :key="'mo' + i" class="dark-sub warn-text">
              「{{ m.assetName }}」保养已过期 · {{ String(m.nextMaintenance).slice(5, 10) }}
            </div>
            <div v-for="(m, i) in reminders.maintenanceSoon" :key="'ms' + i" class="dark-sub">
              「{{ m.assetName }}」{{ String(m.nextMaintenance).slice(5, 10) }} 保养
            </div>
          </div>
          <div class="dark-foot">统计口径：净值 = 购置原值 − 已计提折旧。</div>
        </div>
      </el-col>
    </el-row>

    <!-- 三图一排 -->
    <el-row :gutter="14" style="margin-top: 14px">
      <el-col :span="8">
        <el-card>
          <SkeletonBlocks v-if="!loaded" type="chart" />
          <div v-show="loaded" id="statusChart" class="chart" />
        </el-card>
      </el-col>
      <el-col :span="8">
        <el-card>
          <SkeletonBlocks v-if="!loaded" type="chart" />
          <div v-show="loaded" id="repairChart" class="chart" />
        </el-card>
      </el-col>
      <el-col :span="8">
        <el-card>
          <SkeletonBlocks v-if="!loaded" type="chart" />
          <div v-show="loaded" id="depreChart" class="chart" />
        </el-card>
      </el-col>
    </el-row>

    <!-- 最近流转流 -->
    <el-card style="margin-top: 14px">
      <div class="stream-head">
        <span class="serif-title" style="font-size: 1rem">最近流转</span>
        <span class="micro-label">Recent Records</span>
        <span class="stream-live"><span class="live-dot"></span>30s 自动刷新</span>
      </div>
      <div v-for="(s, i) in streams" :key="s.key" class="stream-item" :style="{ animationDelay: i * 60 + 'ms' }">
        <el-tag size="small" effect="plain" :type="s.cls === 'ok' ? 'success' : s.cls === 'warn' ? 'warning' : 'danger'">
          {{ s.type }}
        </el-tag>
        <span class="stream-text">{{ s.text }}</span>
        <span class="mono stream-time">{{ s.time }}</span>
      </div>
      <el-empty v-if="loaded && streams.length === 0" description="暂无流转记录" :image-size="60" />
    </el-card>
  </div>
</template>

<style scoped>
.dash-head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  margin-bottom: 16px;
}
.dash-title { font-size: 1.6rem; margin: 6px 0 4px; }
.dash-sub { color: var(--c-hint); font-size: 0.8rem; }
.dash-meta { display: flex; align-items: center; gap: 14px; }
.meta-time { color: var(--c-hint); font-size: 0.72rem; }
.screen-btn { background: var(--c-brass); color: #16294a; font-weight: 600; }
.screen-btn:hover { background: #d4af5a; }

.stat { padding: 16px; }
.stat :deep(.el-card__body) { padding: 16px; }
.stat-label { display: block; }
.stat-value {
  font-size: 1.55rem;
  font-weight: 700;
  color: var(--c-ink);
  margin: 8px 0 4px;
}
.stat-sub { color: var(--c-hint); font-size: 0.7rem; }

.chart { height: 280px; }

/* 等高双列：flex 拉伸，落款永不被下排遮挡（回归断言见 e2e 用例） */
.col-flex { display: flex; }
.col-flex > .el-card {
  flex: 1;
  display: flex;
  flex-direction: column;
}
.col-flex .el-card :deep(.el-card__body) {
  flex: 1;
  display: flex;
  flex-direction: column;
}
.chart-wide { flex: 1; min-height: 320px; }

.dark-panel {
  flex: 1;
  min-height: 352px;
  background: linear-gradient(160deg, #1f3a61 0%, #16294a 100%);
  border-radius: var(--r);
  padding: 18px 20px;
  display: flex;
  flex-direction: column;
  color: #d7deea;
}
html.dark .dark-panel { background: linear-gradient(160deg, #0e1826 0%, #101c30 100%); }
.dark-head { display: flex; align-items: center; gap: 16px; }
.ring {
  width: 96px; height: 96px;
  border-radius: 50%;
  display: flex; align-items: center; justify-content: center;
}
.ring-inner {
  width: 74px; height: 74px;
  border-radius: 50%;
  background: #1c3355;
  display: flex; flex-direction: column;
  align-items: center; justify-content: center;
}
.ring-inner b { font-size: 1.2rem; color: #f2e6c4; }
.ring-inner span { font-size: 0.62rem; color: #8fa2c0; }
.dark-title { line-height: 1.4; }
.dark-body { margin-top: 16px; flex: 1; }
.dark-item {
  display: flex; justify-content: space-between;
  padding: 9px 0;
  border-bottom: 1px dashed rgba(240, 230, 200, 0.15);
  font-size: 0.8rem;
}
.dark-item b { color: #f2e6c4; }
.dark-sub { color: #9db0cc; font-size: 0.7rem; padding: 5px 0 0; }
.dark-sub.warn-text { color: #e8b3a8; }
.dark-foot {
  border-top: 1px dashed rgba(240, 230, 200, 0.15);
  padding-top: 10px;
  font-size: 0.68rem;
  color: #8fa2c0;
  font-style: italic;
}

.stream-head { display: flex; align-items: baseline; gap: 10px; margin-bottom: 8px; }
.stream-live { margin-left: auto; display: flex; align-items: center; gap: 5px; color: var(--c-hint); font-size: 0.68rem; }
.live-dot { width: 6px; height: 6px; border-radius: 50%; background: var(--c-green); animation: livePulse 1.6s ease-in-out infinite; }
@keyframes livePulse { 0%, 100% { opacity: 1; } 50% { opacity: 0.25; } }
.stream-item {
  display: flex; align-items: center; gap: 10px;
  padding: 9px 2px;
  border-bottom: 1px dashed var(--c-line-light);
  font-size: 0.8rem;
  animation: cardIn 0.25s cubic-bezier(0.16, 1, 0.3, 1) both;
}
.stream-item:last-child { border-bottom: none; }
.stream-text { flex: 1; color: var(--c-text); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.stream-time { color: var(--c-hint); font-size: 0.7rem; }
</style>
