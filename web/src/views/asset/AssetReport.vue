<script setup>
import { ref, computed, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import * as XLSX from 'xlsx'
import { listAssets, movementStats } from '../../api/asset'

const records = ref([])
const loading = ref(false)
const movement = ref(null)

onMounted(() => {
  movementStats().then(v => { movement.value = v }).catch(() => {})
})
const METHOD = { '1': '直线法', '2': '双倍余额递减法' }
const STATUS = { '0': '在用', '1': '借出', '2': '维修中', '3': '已报废' }

const summary = computed(() => {
  const total = records.value.reduce((s, a) => s + Number(a.purchasePrice || 0), 0)
  const net = records.value.reduce((s, a) => s + Number(a.netValue || 0), 0)
  const monthly = records.value.reduce((s, a) => s + Number(a.monthlyDepre || 0), 0)
  return {
    count: records.value.length,
    total: total.toFixed(2),
    net: net.toFixed(2),
    monthly: monthly.toFixed(2),
    yearly: (monthly * 12).toFixed(2)
  }
})

function sumRow({ columns, data }) {
  return columns.map((col, i) => {
    if (i === 0) return '合计'
    if (['purchasePrice', 'monthlyDepre', 'netValue'].includes(col.property)) {
      const sum = data.reduce((s, r) => s + Number(r[col.property] || 0), 0)
      return sum.toFixed(2)
    }
    return ''
  })
}

onMounted(async () => {
  loading.value = true
  try {
    const data = await listAssets({ page: 1, size: 1000 })
    records.value = data.records
  } finally {
    loading.value = false
  }
})

/* N2 增减表独立导出（与折旧汇总分开两个文件） */
function exportMovement() {
  const m = movement.value
  if (!m) return
  const mvRows = [{ 统计月份: m.month, 本期新增: m.added, 本期报废: m.scrapped, 本期调拨: m.transferred, 本期维修完结: m.repaired }]
  const mvBook = XLSX.utils.book_new()
  XLSX.utils.book_append_sheet(mvBook, XLSX.utils.json_to_sheet(mvRows), '本期增减')
  XLSX.writeFile(mvBook, `资产增减表_${m.month}.xlsx`)
}

function exportExcel() {
  const rows = records.value.map((a, i) => ({
    序号: i + 1,
    资产编号: a.assetCode,
    资产名称: a.assetName,
    分类: a.category,
    型号: a.model,
    购置日期: a.purchaseDate,
    原值: Number(a.purchasePrice),
    使用年限: `${a.usefulLife}个月`,
    折旧方法: METHOD[a.depreciationMethod] || a.depreciationMethod,
    月折旧额: Number(a.monthlyDepre),
    当前净值: Number(a.netValue),
    状态: STATUS[a.status] || a.status,
    存放位置: a.location
  }))
  const sheet = XLSX.utils.json_to_sheet(rows)
  const book = XLSX.utils.book_new()
  XLSX.utils.book_append_sheet(book, sheet, '折旧汇总')
  XLSX.writeFile(book, `折旧汇总报表_${new Date().toISOString().slice(0, 10)}.xlsx`)
  ElMessage.success('已导出')
}
</script>

<template>
  <el-card>
    <div class="toolbar">
      <span class="title">折旧汇总报表</span>
      <div>
        <el-button @click="exportMovement">导出增减表</el-button>
        <el-button type="primary" @click="exportExcel">导出折旧汇总 Excel</el-button>
      </div>
    </div>

    <el-row v-if="movement" :gutter="14" class="mv-cards">
      <el-col :span="6"><el-card shadow="never"><div class="s-label">本期新增（{{ movement.month }}）</div><div class="s-value">{{ movement.added }} 项</div></el-card></el-col>
      <el-col :span="6"><el-card shadow="never"><div class="s-label">本期报废</div><div class="s-value">{{ movement.scrapped }} 项</div></el-card></el-col>
      <el-col :span="6"><el-card shadow="never"><div class="s-label">本期调拨</div><div class="s-value">{{ movement.transferred }} 次</div></el-card></el-col>
      <el-col :span="6"><el-card shadow="never"><div class="s-label">本期维修完结</div><div class="s-value">{{ movement.repaired }} 次</div></el-card></el-col>
    </el-row>

    <el-row :gutter="14" class="sum-cards">
      <el-col :span="5"><el-card shadow="never"><div class="s-label">资产笔数</div><div class="s-value">{{ summary.count }}</div></el-card></el-col>
      <el-col :span="5"><el-card shadow="never"><div class="s-label">原值合计</div><div class="s-value">¥{{ summary.total }}</div></el-card></el-col>
      <el-col :span="5"><el-card shadow="never"><div class="s-label">净值合计</div><div class="s-value">¥{{ summary.net }}</div></el-card></el-col>
      <el-col :span="5"><el-card shadow="never"><div class="s-label">月折旧合计</div><div class="s-value">¥{{ summary.monthly }}</div></el-card></el-col>
      <el-col :span="4"><el-card shadow="never"><div class="s-label">年折旧合计</div><div class="s-value">¥{{ summary.yearly }}</div></el-card></el-col>
    </el-row>

    <el-table :data="records" v-loading="loading" stripe show-summary :summary-method="sumRow">
      <el-table-column type="index" label="#" width="50" />
      <el-table-column prop="assetCode" label="资产编号" width="130" />
      <el-table-column prop="assetName" label="资产名称" min-width="150" />
      <el-table-column prop="category" label="分类" width="100" />
      <el-table-column prop="purchaseDate" label="购置日期" width="110" />
      <el-table-column prop="purchasePrice" label="原值" width="100" align="right" />
      <el-table-column prop="usefulLife" label="年限(月)" width="85" align="right" />
      <el-table-column label="折旧方法" width="130">
        <template #default="{ row }">{{ METHOD[row.depreciationMethod] || row.depreciationMethod }}</template>
      </el-table-column>
      <el-table-column prop="monthlyDepre" label="月折旧额" width="100" align="right" />
      <el-table-column prop="netValue" label="当前净值" width="110" align="right" />
      <el-table-column label="状态" width="90">
        <template #default="{ row }">
          <el-tag size="small" :type="row.status === '3' ? 'info' : 'success'">{{ STATUS[row.status] }}</el-tag>
        </template>
      </el-table-column>
    </el-table>
  </el-card>
</template>

<style scoped>
.toolbar { display: flex; justify-content: space-between; align-items: center; margin-bottom: 12px; }
.title { font-weight: 600; font-size: 15px; }
.sum-cards { margin-bottom: 14px; }
.s-label { color: #909399; font-size: 12px; }
.s-value { font-size: 18px; font-weight: 700; color: #303133; margin-top: 4px; }
</style>
