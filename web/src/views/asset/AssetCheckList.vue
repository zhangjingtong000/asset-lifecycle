<script setup>
import { reactive, ref, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  listChecks, addCheck, updateCheck, removeChecks,
  generateCheckDetails, listCheckDetails, recordCheckDetail, finishCheck,
  addCheckSurplus, listDict
} from '../../api/asset'
import * as XLSX from 'xlsx'

const q = reactive({ keyword: '', page: 1, size: 10 })
const records = ref([])
const total = ref(0)
const loading = ref(false)
const dialog = ref(false)
const editing = ref(null)
const form = reactive({
  checkName: '', checkTime: '', totalCount: 0, matchedCount: 0,
  missingCount: 0, damagedCount: 0, surplusCount: 0,
  departmentId: null, scopeCategory: '', remark: ''
})
const formRef = ref()

/* A4 表单校验：盘点名称与盘点日期必填（明细快照的锚点），范围/备注可选 */
const rules = {
  checkName: [
    { required: true, message: '请输入盘点名称', trigger: 'blur' },
    { max: 100, message: '盘点名称不超过 100 个字符', trigger: 'blur' }
  ],
  checkTime: [{ required: true, message: '请选择盘点日期', trigger: 'change' }],
  departmentId: [],
  scopeCategory: [{ max: 30, message: '分类不超过 30 个字符', trigger: 'change' }],
  remark: [{ max: 500, message: '备注不超过 500 个字符', trigger: 'blur' }]
}
/* G7 盘点范围选项 */
const deptOptions = ref([])
const categoryOptions = ref([])
const scopeText = row => {
  const parts = []
  if (row.departmentId) {
    const d = deptOptions.value.find(x => x.id === row.departmentId)
    parts.push('部门：' + (d ? d.itemName : '#' + row.departmentId))
  }
  if (row.scopeCategory) parts.push('分类：' + row.scopeCategory)
  return parts.length ? parts.join(' / ') : '全部资产'
}
async function exportReport() {
  const head = [
    ['盘点名称', execCheck.value.checkName],
    ['盘点日期', execCheck.value.checkTime],
    ['盘点范围', scopeText(execCheck.value)],
    ['应盘总数', execCheck.value.totalCount],
    ['账实相符', execCheck.value.matchedCount],
    ['盘亏', execCheck.value.missingCount],
    ['毁损', execCheck.value.damagedCount],
    ['状态异常', execCheck.value.abnormalCount]
  ]
  const rows = details.value.map((d, i) => ({
    序号: i + 1, 资产编号: d.assetCode, 资产名称: d.assetName,
    账面状态: d.expectedStatus, 实盘状态: d.actualStatus,
    判定: d.result, 备注: d.remark || ''
  }))
  const book = XLSX.utils.book_new()
  XLSX.utils.book_append_sheet(book, XLSX.utils.aoa_to_sheet(head), '盘点汇总')
  XLSX.utils.book_append_sheet(book, XLSX.utils.json_to_sheet(rows), '盘点明细')
  XLSX.writeFile(book, `盘点报告_${execCheck.value.checkName}_${new Date().toISOString().slice(0, 10)}.xlsx`)
  ElMessage.success('盘点报告已导出')
}

/* ---- 执行盘点 ---- */
const execDialog = ref(false)
const execCheck = ref(null)
const details = ref([])
const detailsLoading = ref(false)

const liveStats = computed(() => {
  const s = { 正常: 0, 盘亏: 0, 毁损: 0, 状态异常: 0 }
  details.value.forEach(d => { s[d.result] = (s[d.result] || 0) + 1 })
  return s
})

async function load() {
  loading.value = true
  try {
    const data = await listChecks(q)
    records.value = data.records
    total.value = data.total
  } finally {
    loading.value = false
  }
}
onMounted(load)

function openAdd() {
  editing.value = null
  Object.assign(form, {
    checkName: '', checkTime: '', totalCount: 0, matchedCount: 0,
    missingCount: 0, damagedCount: 0, surplusCount: 0,
    departmentId: null, scopeCategory: '', remark: ''
  })
  dialog.value = true
}
onMounted(() => {
  listDict('dept').then(v => { deptOptions.value = v }).catch(() => {})
  listDict('category').then(v => { categoryOptions.value = v }).catch(() => {})
})

function openEdit(row) {
  editing.value = row
  Object.assign(form, {
    checkId: row.checkId, checkName: row.checkName, checkTime: row.checkTime,
    totalCount: row.totalCount, matchedCount: row.matchedCount,
    missingCount: row.missingCount, damagedCount: row.damagedCount,
    surplusCount: row.surplusCount,
    departmentId: row.departmentId, scopeCategory: row.scopeCategory || '',
    remark: row.remark
  })
  dialog.value = true
}

async function save() {
  try {
    await formRef.value.validate()
  } catch (e) {
    return
  }
  if (editing.value) {
    await updateCheck(form)
  } else {
    await addCheck(form)
  }
  dialog.value = false
  ElMessage.success('已保存')
  load()
}

async function del(row) {
  await ElMessageBox.confirm(`确认删除盘点单「${row.checkName}」？`, '提示', { type: 'warning' })
  await removeChecks(row.checkId)
  ElMessage.success('已删除')
  load()
}

async function openExec(row, readonly = false) {
  execCheck.value = { ...row, readonly }
  execDialog.value = true
  detailsLoading.value = true
  try {
    if (!readonly && row.status === '0' && row.totalCount === 0) {
      const out = await generateCheckDetails(row.checkId)
      ElMessage.success(`已生成 ${out.generated} 条盘点明细`)
    }
    details.value = await listCheckDetails(row.checkId)
  } finally {
    detailsLoading.value = false
  }
}

async function onActualChange(d) {
  await recordCheckDetail({ detailId: d.detailId, actualStatus: d.actualStatus, remark: d.remark || '' })
  // 判定规则与后端 CheckRules 保持同源语义
  d.result = d.actualStatus === '缺失' ? '盘亏'
    : d.actualStatus === '毁损' ? '毁损'
    : (d.actualStatus === '正常' || d.actualStatus === d.expectedStatus) ? '正常'
    : '状态异常'
}

async function finish() {
  await ElMessageBox.confirm('确认完成盘点？完成后将锁定明细并生成差异统计。', '完成盘点', { type: 'warning' })
  const result = await finishCheck(execCheck.value.checkId)
  ElMessage.success('盘点已完成')
  execDialog.value = false
  load()
  Object.assign(execCheck.value, result)
}

/* ---- 盘盈：录入盘点范围外资产（实盘发现、台账里没有的编号） ---- */
const surplusDialog = ref(false)
const surplusForm = reactive({ assetId: '', remark: '' })

function openSurplus() {
  surplusForm.assetId = ''
  surplusForm.remark = ''
  surplusDialog.value = true
}

async function submitSurplus() {
  const assetId = Number(surplusForm.assetId)
  if (!Number.isInteger(assetId) || assetId <= 0) {
    ElMessage.warning('请填写实盘编号（正整数）')
    return
  }
  await addCheckSurplus({
    checkId: execCheck.value.checkId,
    assetId,
    remark: surplusForm.remark
  })
  ElMessage.success('已录入账外资产，结算时自动补建台账')
  surplusDialog.value = false
  details.value = await listCheckDetails(execCheck.value.checkId)
  execCheck.value.totalCount = details.value.length
}

const RESULT_TYPE = { '正常': 'success', '盘亏': 'danger', '毁损': 'warning', '状态异常': 'danger' }
</script>

<template>
  <el-card>
    <div class="toolbar">
      <el-input v-model="q.keyword" placeholder="盘点名称" clearable style="width: 220px"
                @keyup.enter="q.page = 1; load()" />
      <el-button @click="q.page = 1; load()">查询</el-button>
      <el-button type="primary" @click="openAdd">新建盘点</el-button>
    </div>
    <el-table :data="records" v-loading="loading" stripe>
      <el-table-column prop="checkName" label="盘点名称" min-width="100" />
      <el-table-column prop="checkTime" label="盘点日期" width="92" />
      <el-table-column label="盘点范围" width="96">
        <template #default="{ row }">{{ scopeText(row) }}</template>
      </el-table-column>
      <el-table-column prop="totalCount" label="应盘总数" width="64" />
      <el-table-column prop="matchedCount" label="账实相符" width="64" />
      <el-table-column prop="missingCount" label="盘亏" width="50" />
      <el-table-column prop="damagedCount" label="毁损" width="50" />
      <el-table-column prop="abnormalCount" label="状态异常" width="64" />
      <el-table-column prop="status" label="状态" width="70">
        <template #default="{ row }">
          <el-tag :type="row.status === '0' ? 'warning' : 'success'" size="small">
            {{ row.status === '0' ? '进行中' : '已完成' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="216" fixed="right">
        <template #default="{ row }">
          <el-button v-if="row.status === '0'" link type="primary" @click="openExec(row)">执行盘点</el-button>
          <el-button v-else link type="primary" @click="openExec(row, true)">盘点报告 / 导出</el-button>
          <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
          <el-button link type="danger" @click="del(row)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>
    <div class="pager">
      <el-pagination v-model:current-page="q.page" v-model:page-size="q.size" :total="total"
                     layout="total, prev, pager, next" @current-change="load" />
    </div>
  </el-card>

  <el-dialog v-model="dialog" :title="editing ? '编辑盘点单' : '新建盘点单'" width="560px">
    <el-form ref="formRef" :model="form" :rules="rules" label-width="90px">
      <el-form-item label="盘点名称" prop="checkName" :rules="rules.checkName"><el-input v-model="form.checkName" /></el-form-item>
      <el-form-item label="盘点日期" prop="checkTime" :rules="rules.checkTime">
        <el-date-picker v-model="form.checkTime" type="date" value-format="YYYY-MM-DD" />
      </el-form-item>
      <el-form-item label="盘点范围" prop="departmentId" :rules="rules.departmentId">
        <el-select v-model="form.departmentId" clearable placeholder="部门（可选）" style="width: 48%">
          <el-option v-for="d in deptOptions" :key="d.id" :label="d.itemName" :value="d.id" />
        </el-select>
        <el-select v-model="form.scopeCategory" clearable filterable allow-create
                   placeholder="分类（可选）" style="width: 48%; margin-left: 4%">
          <el-option v-for="c in categoryOptions" :key="c.id" :label="c.itemName" :value="c.itemName" />
        </el-select>
        <div class="hint-dim">留空 = 全部未报废资产；生成明细时按范围圈定</div>
      </el-form-item>
      <el-form-item label="备注" prop="remark" :rules="rules.remark"><el-input v-model="form.remark" type="textarea" :rows="2" /></el-form-item>
    </el-form>
    <template #footer>
      <el-space>
        <el-button @click="dialog = false">取消</el-button>
        <el-button type="primary" @click="save">保存</el-button>
      </el-space>
    </template>
  </el-dialog>

  <el-dialog
    v-model="execDialog"
    :title="`执行盘点：${execCheck?.checkName || ''}`"
    width="860px"
  >
    <div class="exec-stats">
      <el-tag type="success">账实相符 {{ liveStats['正常'] || 0 }}</el-tag>
      <el-tag type="danger">盘亏 {{ liveStats['盘亏'] || 0 }}</el-tag>
      <el-tag type="warning">毁损 {{ liveStats['毁损'] || 0 }}</el-tag>
      <el-tag type="info">状态异常 {{ liveStats['状态异常'] || 0 }}</el-tag>
    </div>
    <el-table :data="details" v-loading="detailsLoading" max-height="420" size="small">
      <el-table-column label="编号" width="120">
        <template #default="{ row }">{{ row.assetCode || '账外 ' + row.assetId }}</template>
      </el-table-column>
      <el-table-column label="资产" min-width="150">
        <template #default="{ row }">{{ row.assetName || '账外资产（盘盈候选）' }}</template>
      </el-table-column>
      <el-table-column prop="expectedStatus" label="账面状态" width="90" />
      <el-table-column label="实盘状态" width="130">
        <template #default="{ row }">
          <el-select
            v-model="row.actualStatus"
            size="small"
            :disabled="execCheck?.readonly || execCheck?.status === '1'"
            @change="onActualChange(row)"
          >
            <el-option label="正常（与账面一致）" value="正常" />
            <el-option label="在用" value="在用" />
            <el-option label="借出" value="借出" />
            <el-option label="维修中" value="维修中" />
            <el-option label="缺失" value="缺失" />
            <el-option label="毁损" value="毁损" />
          </el-select>
        </template>
      </el-table-column>
      <el-table-column label="判定" width="80">
        <template #default="{ row }">
          <el-tag :type="RESULT_TYPE[row.result] || 'info'" size="small">{{ row.result }}</el-tag>
        </template>
      </el-table-column>
    </el-table>
    <template #footer>
      <el-space>
        <el-button @click="execDialog = false">关闭</el-button>
        <el-button v-if="execCheck?.status === '1'" type="primary" plain @click="exportReport">导出盘点报告 (xlsx)</el-button>
        <el-button v-if="execCheck?.status === '0'" plain @click="openSurplus">录入账外资产（盘盈）</el-button>
        <el-button
          v-if="execCheck?.status === '0'"
          type="primary"
          @click="finish"
        >完成盘点并生成差异统计</el-button>
      </el-space>
    </template>
  </el-dialog>

  <el-dialog v-model="surplusDialog" title="录入账外资产（盘盈）" width="460px">
    <el-form label-width="80px">
      <el-form-item label="实盘编号" required>
        <el-input v-model="surplusForm.assetId" placeholder="离线标签上的编号，如 990002" />
      </el-form-item>
      <el-form-item label="备注">
        <el-input v-model="surplusForm.remark" type="textarea" :rows="2"
                  placeholder="发现地点 / 经手人（可选）" />
      </el-form-item>
    </el-form>
    <div class="hint-dim">
      台账中不存在的编号才可录入；结算时按 0 原值、未分类补建台账，需管理员事后完善档案。
    </div>
    <template #footer>
      <el-space>
        <el-button @click="surplusDialog = false">取消</el-button>
        <el-button type="primary" @click="submitSurplus">录入</el-button>
      </el-space>
    </template>
  </el-dialog>
</template>

<style scoped>
.toolbar { display: flex; gap: 8px; margin-bottom: 12px; }
.pager { display: flex; justify-content: flex-end; margin-top: 12px; }
/* H1 缺陷修复：收窄单元格左右留白，使 1200px 视口下各列宽度合计不超过容器 */
:deep(.el-table .cell) { padding-left: 6px; padding-right: 6px; }
.exec-stats { display: flex; gap: 8px; margin-bottom: 10px; }
.hint-dim { color: var(--c-hint); font-size: 0.72rem; line-height: 1.5; }
</style>
