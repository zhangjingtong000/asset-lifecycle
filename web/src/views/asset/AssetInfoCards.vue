<script setup>
import { reactive, ref, computed, onMounted } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import * as XLSX from 'xlsx'
import http from '../../api/request'
import {
  listAssets, addAsset, updateAsset, removeAssets,
  assetDepreciation, depreciationPreview, assetCurve,
  listDict, transferAsset, importAssets
} from '../../api/asset'
import AssetDetailDrawer from '../../components/AssetDetailDrawer.vue'
import SparkLine from '../../components/SparkLine.vue'
import StatusTag from '../../components/StatusTag.vue'
import SkeletonBlocks from '../../components/SkeletonBlocks.vue'
import RuleWall from '../../components/RuleWall.vue'

/* H1：分类/部门/地点来自基础数据字典；保管人来自用户表 */
const CATEGORIES = ref([])
const DEPTS = ref([])
const LOCATIONS = ref([])
const USERS = ref([])
const deptName = id => DEPTS.value.find(d => d.id === id)?.itemName || ''
const STATUS = {
  '0': { text: '在用', type: 'success' },
  '1': { text: '借出', type: 'warning' },
  '2': { text: '维修中', type: 'danger' },
  '3': { text: '已报废', type: 'info' }
}
const METHODS = { '1': '直线法', '2': '双倍余额递减法' }
const STATUS_COLOR = { '0': '#2f855a', '1': '#b7791f', '2': '#b54334', '3': '#8d96a5' }

/* ── 头图区统计 ── */
const headStats = ref({ totalAssets: 0, inUse: 0, totalValue: 0 })

/* ── 列表 ── */
const q = reactive({ keyword: '', category: '', status: '', page: 1, size: 9 })
/* 流程带直达：URL 上的筛选参数作为首屏默认值（无参数时行为不变） */
const route = useRoute()
if (route.query.status) q.status = String(route.query.status)
if (route.query.category) q.category = String(route.query.category)
if (route.query.keyword) q.keyword = String(route.query.keyword)
const records = ref([])
const total = ref(0)
const loading = ref(false)
const curves = ref({})

/* ── 筛选 chips 与保存视图 ── */
const VIEW_KEY = 'asset-views'
const activeChips = computed(() => {
  const chips = []
  if (q.keyword) chips.push({ key: 'keyword', label: `关键词：${q.keyword}` })
  if (q.category) chips.push({ key: 'category', label: `分类：${q.category}` })
  if (q.status) chips.push({ label: `状态：${STATUS[q.status]?.text || q.status}`, key: 'status' })
  return chips
})
function clearChip(key) {
  q[key] = ''
  q.page = 1
  load()
}
const savedViews = ref(JSON.parse(localStorage.getItem(VIEW_KEY) || '{}'))
const currentView = ref('')
const VIEW_PRESETS = {
  全部: { keyword: '', category: '', status: '' },
  在用: { keyword: '', category: '', status: '0' },
  借出: { keyword: '', category: '', status: '1' },
  维修中: { keyword: '', category: '', status: '2' },
  已报废: { keyword: '', category: '', status: '3' }
}
function applyView(name) {
  const v = VIEW_PRESETS[name] || savedViews.value[name]
  if (!v) return
  Object.assign(q, v, { page: 1 })
  load()
}
async function saveView() {
  const { value } = await ElMessageBox.prompt('给当前筛选组合起个名字', '保存视图', {
    inputValue: '我的视图',
    inputValidator: v => (v && v.trim() ? true : '名称不能为空')
  })
  savedViews.value[value.trim()] = { keyword: q.keyword, category: q.category, status: q.status }
  localStorage.setItem(VIEW_KEY, JSON.stringify(savedViews.value))
  currentView.value = value.trim()
  ElMessage.success('视图已保存')
}
function removeView() {
  if (!currentView.value || VIEW_PRESETS[currentView.value]) return
  delete savedViews.value[currentView.value]
  localStorage.setItem(VIEW_KEY, JSON.stringify(savedViews.value))
  currentView.value = ''
  ElMessage.success('视图已删除')
}

/* ── 批量选择 ── */
const selection = ref(new Set())
const selectionRecords = computed(() => records.value.filter(r => selection.value.has(r.assetId)))
function toggleSelect(a) {
  if (selection.value.has(a.assetId)) selection.value.delete(a.assetId)
  else selection.value.add(a.assetId)
  selection.value = new Set(selection.value)
}
const batchBar = computed(() => selection.value.size > 0)
function clearSelection() { selection.value = new Set() }
function exportSelected() {
  const rows = selectionRecords.value.map((a, i) => ({
    序号: i + 1, 资产编号: a.assetCode, 资产名称: a.assetName, 分类: a.category,
    原值: Number(a.purchasePrice), 月折旧额: Number(a.monthlyDepre), 净值: Number(a.netValue),
    状态: STATUS[a.status]?.text, 存放位置: a.location
  }))
  const book = XLSX.utils.book_new()
  XLSX.utils.book_append_sheet(book, XLSX.utils.json_to_sheet(rows), '选中资产')
  XLSX.writeFile(book, `选中资产_${new Date().toISOString().slice(0, 10)}.xlsx`)
}
async function batchRemove() {
  await ElMessageBox.confirm(`确认删除选中的 ${selection.value.size} 项资产？`, '批量删除', { type: 'warning' })
  await removeAssets([...selection.value].join(','))
  ElMessage.success('已删除')
  clearSelection()
  load()
}

/* ---- G5 调拨（单条或批量） ---- */
const transferDialog = ref(false)
const transferForm = reactive({ departmentId: null, location: '', reason: '' })
const transferTargets = ref([])
const transferFormRef = ref()

/* A4 表单校验：调拨目标（部门/位置）至少一项，跨字段用自定义校验器表达 */
const transferRules = {
  departmentId: [],
  location: [
    {
      validator: (rule, value, callback) =>
        (transferForm.departmentId || (value && String(value).trim()))
          ? callback()
          : callback(new Error('调入部门与新位置至少填一项')),
      trigger: 'change'
    }
  ],
  reason: [{ max: 300, message: '调拨原因不超过 300 个字符', trigger: 'blur' }]
}
function openTransfer(row) {
  transferTargets.value = row ? [row] : selectionRecords.value
  Object.assign(transferForm, { departmentId: null, location: '', reason: '' })
  transferDialog.value = true
}
async function saveTransfer() {
  try {
    await transferFormRef.value.validate()
  } catch (e) {
    ElMessage.warning('调拨目标（部门/位置）至少填一项')
    return
  }
  for (const a of transferTargets.value) {
    await transferAsset(a.assetId, { ...transferForm, location: transferForm.location || null })
  }
  transferDialog.value = false
  ElMessage.success(`已调拨 ${transferTargets.value.length} 项资产`)
  clearSelection()
  load()
}

/* ---- G8 批量打印标签 ---- */
function printLabels() {
  const ids = selectionRecords.value.map(a => a.assetId).join(',')
  window.open(`${location.origin}${location.pathname}#/label/batch/${ids}`, '_blank')
}

/* ---- N1 批量导入（CSV） ---- */
const importDialog = ref(false)
const importResult = ref(null)
const importing = ref(false)
function downloadTemplate() {
  const rows = [
    '资产编号,资产名称,分类,型号,规格,购置日期,购置价格,使用年限(月),折旧方法,数量,存放位置,备注',
    'ZC-2026-101,示例激光打印机,办公设备,HP M429,黑白激光,2026-01-15,2899,60,直线,2,综合办公室,批量导入示例',
    ',示例数码相机,电子设备,索尼 A7M4,全画幅,2026-02-01,15999,60,双倍,1,宣传科器材柜,编号留空自动生成'
  ]
  const csv = '\uFEFF' + rows.join('\r\n')
  const blob = new Blob([csv], { type: 'text/csv;charset=utf-8' })
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = '资产批量导入模板.csv'
  a.click()
  URL.revokeObjectURL(url)
}
async function submitImport(file) {
  importing.value = true
  importResult.value = null
  try {
    const fd = new FormData()
    fd.append('file', file.raw || file.file || file)
    importResult.value = await importAssets(fd)
    if (importResult.value.success > 0) {
      ElMessage.success(`成功导入 ${importResult.value.success} 项`)
      load()
    }
  } finally {
    importing.value = false
    return false
  }
}

/* ── 列表加载 ── */
async function load() {
  loading.value = true
  try {
    const data = await listAssets(q)
    records.value = data.records
    total.value = data.total
    // 折旧曲线 sparkline：每卡一条，异步补齐
    records.value.forEach(a => {
      if (!curves.value[a.assetId]) {
        assetCurve(a.assetId).then(d => {
          curves.value = { ...curves.value, [a.assetId]: d }
        }).catch(() => {})
      }
    })
  } finally {
    loading.value = false
  }
}
onMounted(async () => {
  load()
  listDict('category').then(v => { CATEGORIES.value = v }).catch(() => {})
  listDict('dept').then(v => { DEPTS.value = v }).catch(() => {})
  listDict('location').then(v => { LOCATIONS.value = v }).catch(() => {})
  http.get('/system/user/list', { params: { page: 1, size: 200 } })
    .then(d => { USERS.value = d.records })
    .catch(() => {})
  http.get('/asset/stats/dashboard').then(d => {
    headStats.value = d.overview
  }).catch(() => {})
})

/* ── 新增/编辑 ── */
const dialog = ref(false)
const editing = ref(null)
const form = reactive({})
const assetFormRef = ref()

/* A4 表单校验：编号/名称/分类必填（其余为可选补充信息），数值项限定范围 */
const assetRules = {
  assetCode: [
    { required: true, message: '请输入资产编号', trigger: 'blur' },
    { max: 30, message: '资产编号不超过 30 个字符', trigger: 'blur' }
  ],
  assetName: [
    { required: true, message: '请输入资产名称', trigger: 'blur' },
    { max: 100, message: '资产名称不超过 100 个字符', trigger: 'blur' }
  ],
  category: [{ required: true, message: '请选择资产分类', trigger: 'change' }],
  model: [{ max: 100, message: '型号不超过 100 个字符', trigger: 'blur' }],
  purchaseDate: [],
  purchasePrice: [{ type: 'number', min: 0, max: 99999999, message: '购置价格须在 0 ~ 99999999 之间', trigger: 'change' }],
  usefulLife: [{ type: 'number', min: 1, max: 240, message: '使用年限须在 1 ~ 240 个月', trigger: 'change' }],
  depreciationMethod: [{ required: true, message: '请选择折旧方法', trigger: 'change' }],
  departmentId: [],
  custodianId: [],
  location: [{ max: 200, message: '存放位置不超过 200 个字符', trigger: 'change' }],
  remark: [{ max: 500, message: '备注不超过 500 个字符', trigger: 'blur' }]
}

function openAdd() {
  editing.value = null
  Object.assign(form, {
    assetCode: '', assetName: '', category: CATEGORIES.value[0]?.itemName || '办公设备', model: '', specs: '',
    purchaseDate: '', purchasePrice: 0, usefulLife: 60,
    depreciationMethod: '1', location: '', departmentId: null, custodianId: null, remark: ''
  })
  dialog.value = true
}

function openEdit(row) {
  editing.value = row
  Object.assign(form, {
    assetId: row.assetId, assetCode: row.assetCode, assetName: row.assetName,
    category: row.category, model: row.model, specs: row.specs,
    purchaseDate: row.purchaseDate, purchasePrice: Number(row.purchasePrice),
    usefulLife: row.usefulLife, depreciationMethod: row.depreciationMethod,
    location: row.location, departmentId: row.departmentId, custodianId: row.custodianId,
    remark: row.remark
  })
  dialog.value = true
}

async function save() {
  try {
    await assetFormRef.value.validate()
  } catch (e) {
    return
  }
  if (editing.value) {
    await updateAsset(form)
  } else {
    await addAsset(form)
  }
  dialog.value = false
  ElMessage.success('已保存')
  load()
}

async function del(row) {
  await ElMessageBox.confirm(`确认删除资产「${row.assetName}」？`, '提示', { type: 'warning' })
  await removeAssets(row.assetId)
  ElMessage.success('已删除')
  load()
}

/* ── 详情抽屉 / 折旧 / 试算 / 标签 ── */
const drawerOpen = ref(false)
const drawerId = ref(null)
function openDetail(row) {
  drawerId.value = row.assetId
  drawerOpen.value = true
}

const depreDialog = ref(false)
const depreResult = ref({})
async function showDepre(row) {
  depreResult.value = await assetDepreciation(row.assetId)
  depreDialog.value = true
}

const calcDialog = ref(false)
const calcForm = reactive({ price: 10000, life: 60, method: '1', purchaseDate: '' })
const calcResult = ref(null)
const calcFormRef = ref()

/* A4 表单校验：试算器原值与年限必须有意义 */
const calcRules = {
  price: [{ type: 'number', min: 1, max: 99999999, message: '原值须在 1 ~ 99999999 之间', trigger: 'change' }],
  life: [{ type: 'number', min: 1, max: 240, message: '使用年限须在 1 ~ 240 个月', trigger: 'change' }],
  method: [],
  purchaseDate: []
}
async function calc() {
  try {
    await calcFormRef.value.validate()
  } catch (e) {
    return
  }
  const params = { ...calcForm }
  if (!params.purchaseDate) delete params.purchaseDate
  calcResult.value = await depreciationPreview(params)
}
function openLabel(row) {
  window.open(`${location.origin}${location.pathname}#/label/${row.assetCode}`, '_blank')
}
</script>

<template>
  <!-- 头图区：先回答这一页最重要的信息 -->
  <div class="page-head">
    <div>
      <div class="eyebrow">Asset Ledger</div>
      <h2 class="serif-title head-title">资产台账</h2>
      <p class="head-sub">全部登记在册的固定资产，点击资产名可查看完整生命周期。</p>
    </div>
    <div class="head-right">
      <div class="head-stats mono">
        <span>共 <b>{{ headStats.totalAssets }}</b> 项</span>
        <span class="divider">|</span>
        <span>在用 <b>{{ headStats.inUse }}</b></span>
        <span class="divider">|</span>
        <span>原值 <b>¥{{ headStats.totalValue }}</b></span>
      </div>
      <el-button type="primary" @click="openAdd">新增资产</el-button>
    </div>
  </div>

  <!-- 规则反例墙：教"系统会拒绝什么"，只触发必然失败的请求（不改任何业务数据） -->
  <RuleWall />

  <el-card>
    <div class="toolbar">
      <el-input
        v-model="q.keyword"
        placeholder="资产名称 / 编号"
        clearable
        style="width: 190px"
        @keyup.enter="q.page = 1; load()"
      />
      <el-select v-model="q.category" placeholder="分类" clearable style="width: 130px">
        <el-option v-for="c in CATEGORIES" :key="c.id" :label="c.itemName" :value="c.itemName" />
      </el-select>
      <el-select v-model="q.status" placeholder="状态" clearable style="width: 110px">
        <el-option v-for="(v, k) in STATUS" :key="k" :label="v.text" :value="k" />
      </el-select>
      <el-button @click="q.page = 1; load()">查询</el-button>
      <el-button @click="calcDialog = true">折旧试算器</el-button>
      <el-button @click="importDialog = true">批量导入</el-button>
      <div class="toolbar-right">
        <el-select v-model="currentView" placeholder="视图" style="width: 130px" @change="applyView">
          <el-option v-for="name in [...Object.keys(VIEW_PRESETS), ...Object.keys(savedViews)]" :key="name" :label="name" :value="name" />
        </el-select>
        <el-button link type="primary" @click="saveView">保存视图</el-button>
        <el-button v-if="currentView && !VIEW_PRESETS[currentView]" link type="danger" @click="removeView">删除</el-button>
      </div>
    </div>

    <div v-if="activeChips.length" class="chips">
      <el-tag
        v-for="c in activeChips"
        :key="c.key"
        closable
        effect="plain"
        @close="clearChip(c.key)"
      >
        {{ c.label }}
      </el-tag>
    </div>

    <div>
      <SkeletonBlocks v-if="loading" type="cards" />
      <el-row v-else :gutter="14">
        <el-col
          v-for="(a, i) in records"
          :key="a.assetId"
          :span="8"
          class="card-in"
          :style="{ marginBottom: '14px', animationDelay: i * 45 + 'ms' }"
        >
          <el-card shadow="never" class="asset-card lift" :class="{ picked: selection.has(a.assetId) }">
            <div class="card-head">
              <div class="card-title">
                <el-checkbox
                  :model-value="selection.has(a.assetId)"
                  @change="toggleSelect(a)"
                  @click.stop
                />
                <span class="asset-name clickable" @click="openDetail(a)">{{ a.assetName }}</span>
              </div>
              <StatusTag :label="STATUS[a.status]?.text" :color="STATUS_COLOR[a.status]" />
            </div>
            <div class="asset-code mono">{{ a.assetCode }}</div>
            <div class="meta">
              <el-tag size="small" effect="plain">{{ a.category }}</el-tag>
              <span class="model">{{ a.model }}<template v-if="a.specs"> · {{ a.specs }}</template></span>
            </div>
            <div class="meta">
              <span>📍 {{ a.location || '—' }}</span>
              <span v-if="a.departmentId" class="dim-dept">· {{ deptName(a.departmentId) }}</span>
            </div>
            <div v-if="curves[a.assetId]" class="card-spark">
              <SparkLine
                :points="curves[a.assetId].points"
                :elapsed-index="curves[a.assetId].elapsedIndex"
                :height="24"
              />
            </div>
            <div class="money-row">
              <span>原值 <b class="mono">¥{{ a.purchasePrice }}</b></span>
              <span class="net">净值 <b class="mono">¥{{ a.netValue }}</b></span>
            </div>
            <div class="card-foot">
              <el-button link type="primary" @click="showDepre(a)">折旧</el-button>
              <el-button link type="primary" @click="openDetail(a)">详情</el-button>
              <el-button link type="primary" @click="openLabel(a)">标签</el-button>
              <el-button link type="primary" @click="openTransfer(a)">调拨</el-button>
              <el-button link type="primary" @click="openEdit(a)">编辑</el-button>
              <el-button link type="danger" @click="del(a)">删除</el-button>
            </div>
          </el-card>
        </el-col>
      </el-row>
      <el-empty v-if="!loading && records.length === 0" description="没有符合条件的资产" />
    </div>

    <div class="pager">
      <el-pagination
        v-model:current-page="q.page"
        v-model:page-size="q.size"
        :total="total"
        layout="total, prev, pager, next"
        @current-change="load"
      />
    </div>
  </el-card>

  <!-- 批量操作条 -->
  <transition name="bar-in">
    <div v-if="batchBar" class="batch-bar">
      <span>已选 <b class="mono">{{ selection.size }}</b> 项</span>
      <el-button link type="primary" @click="exportSelected">导出 Excel</el-button>
      <el-button link type="primary" @click="openTransfer(null)">调拨</el-button>
      <el-button link type="primary" @click="printLabels">打印标签</el-button>
      <el-button link type="danger" @click="batchRemove">批量删除</el-button>
      <el-button link @click="clearSelection">取消选择</el-button>
    </div>
  </transition>

  <AssetDetailDrawer v-model="drawerOpen" :asset-id="drawerId" />

  <el-dialog v-model="dialog" :title="editing ? '编辑资产' : '新增资产'" width="620px">
    <el-form ref="assetFormRef" :model="form" :rules="assetRules" label-width="90px">
      <el-row :gutter="10">
        <el-col :span="12">
          <el-form-item label="资产编号" prop="assetCode" :rules="assetRules.assetCode"><el-input v-model="form.assetCode" :disabled="!!editing" /></el-form-item>
        </el-col>
        <el-col :span="12">
          <el-form-item label="资产名称" prop="assetName" :rules="assetRules.assetName"><el-input v-model="form.assetName" /></el-form-item>
        </el-col>
        <el-col :span="12">
          <el-form-item label="分类" prop="category" :rules="assetRules.category">
            <el-select v-model="form.category" style="width: 100%">
              <el-option v-for="c in CATEGORIES" :key="c.id" :label="c.itemName" :value="c.itemName" />
            </el-select>
          </el-form-item>
        </el-col>
        <el-col :span="12">
          <el-form-item label="型号" prop="model" :rules="assetRules.model"><el-input v-model="form.model" /></el-form-item>
        </el-col>
        <el-col :span="12">
          <el-form-item label="购置日期" prop="purchaseDate" :rules="assetRules.purchaseDate">
            <el-date-picker v-model="form.purchaseDate" type="date" value-format="YYYY-MM-DD" style="width: 100%" />
          </el-form-item>
        </el-col>
        <el-col :span="12">
          <el-form-item label="购置价格" prop="purchasePrice" :rules="assetRules.purchasePrice">
            <el-input-number v-model="form.purchasePrice" :min="0" :precision="2" style="width: 100%" />
          </el-form-item>
        </el-col>
        <el-col :span="12">
          <el-form-item label="使用年限" prop="usefulLife" :rules="assetRules.usefulLife">
            <el-input-number v-model="form.usefulLife" :min="1" :max="240" style="width: 100%" />
            <div class="hint">单位：月</div>
          </el-form-item>
        </el-col>
        <el-col :span="12">
          <el-form-item label="折旧方法" prop="depreciationMethod" :rules="assetRules.depreciationMethod">
            <el-radio-group v-model="form.depreciationMethod">
              <el-radio value="1">直线法</el-radio>
              <el-radio value="2">双倍余额递减</el-radio>
            </el-radio-group>
          </el-form-item>
        </el-col>
        <el-col :span="12">
          <el-form-item label="使用部门" prop="departmentId" :rules="assetRules.departmentId">
            <el-select v-model="form.departmentId" clearable placeholder="选择部门" style="width: 100%">
              <el-option v-for="d in DEPTS" :key="d.id" :label="d.itemName" :value="d.id" />
            </el-select>
          </el-form-item>
        </el-col>
        <el-col :span="12">
          <el-form-item label="保管人" prop="custodianId" :rules="assetRules.custodianId">
            <el-select v-model="form.custodianId" clearable filterable placeholder="选择保管人" style="width: 100%">
              <el-option v-for="u in USERS" :key="u.id" :label="u.nickname || u.username" :value="u.id" />
            </el-select>
          </el-form-item>
        </el-col>
        <el-col :span="12">
          <el-form-item label="存放位置" prop="location" :rules="assetRules.location">
            <el-select v-model="form.location" filterable allow-create default-first-option
                       placeholder="选择或输入地点" style="width: 100%">
              <el-option v-for="l in LOCATIONS" :key="l.id" :label="l.itemName" :value="l.itemName" />
            </el-select>
          </el-form-item>
        </el-col>
        <el-col :span="24">
          <el-form-item label="备注" prop="remark" :rules="assetRules.remark"><el-input v-model="form.remark" type="textarea" :rows="2" /></el-form-item>
        </el-col>
      </el-row>
    </el-form>
    <template #footer>
      <el-space>
        <el-button @click="dialog = false">取消</el-button>
        <el-button type="primary" @click="save">保存</el-button>
      </el-space>
    </template>
  </el-dialog>

  <el-dialog v-model="transferDialog" title="资产调拨" width="440px">
    <el-alert
      :title="`对 ${transferTargets.length} 项资产执行调拨：${transferTargets.map(a => a.assetName).join('、')}`"
      type="info"
      :closable="false"
      style="margin-bottom: 14px"
    />
    <el-form ref="transferFormRef" :model="transferForm" :rules="transferRules" label-width="80px">
      <el-form-item label="调入部门" prop="departmentId" :rules="transferRules.departmentId">
        <el-select v-model="transferForm.departmentId" clearable placeholder="选择部门" style="width: 100%">
          <el-option v-for="d in DEPTS" :key="d.id" :label="d.itemName" :value="d.id" />
        </el-select>
      </el-form-item>
      <el-form-item label="新位置" prop="location" :rules="transferRules.location">
        <el-select v-model="transferForm.location" filterable allow-create default-first-option
                   clearable placeholder="选择或输入存放地点" style="width: 100%">
          <el-option v-for="l in LOCATIONS" :key="l.id" :label="l.itemName" :value="l.itemName" />
        </el-select>
      </el-form-item>
      <el-form-item label="调拨原因" prop="reason" :rules="transferRules.reason">
        <el-input v-model="transferForm.reason" type="textarea" :rows="2" placeholder="如：科室搬迁 / 使用调整" />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-space>
        <el-button @click="transferDialog = false">取消</el-button>
        <el-button type="primary" @click="saveTransfer">确认调拨</el-button>
      </el-space>
    </template>
  </el-dialog>

  <el-dialog v-model="importDialog" title="批量导入资产（CSV）" width="640px">
    <el-alert type="info" :closable="false" style="margin-bottom: 12px">
      <p>1. 先下载模板，按模板填列；单元格内不要使用英文逗号。</p>
      <p>2. 编号留空自动生成；"数量"大于 1 时按台拆件（编号追加 -01、-02…）。</p>
      <p>3. 分类必须已存在于"基础数据"；逐行校验，失败行不影响其余行。</p>
    </el-alert>
    <el-button link type="primary" @click="downloadTemplate">下载 CSV 模板</el-button>
    <el-upload
      drag
      accept=".csv"
      :http-request="submitImport"
      :show-file-list="false"
      :disabled="importing"
      style="margin-top: 10px"
    >
      <div style="padding: 16px 0">
        <p v-if="importing">导入中…</p>
        <p v-else>将 CSV 文件拖到此处，或点击选择文件</p>
      </div>
    </el-upload>
    <template v-if="importResult">
      <el-alert
        :type="importResult.failed === 0 ? 'success' : 'warning'"
        :closable="false"
        style="margin-top: 12px"
        :title="`导入完成：成功 ${importResult.success} 行，失败 ${importResult.failed} 行`"
      />
      <el-table v-if="importResult.failRows?.length" :data="importResult.failRows" size="small" max-height="200" style="margin-top: 8px">
        <el-table-column prop="line" label="行号" width="80" />
        <el-table-column prop="reason" label="失败原因" />
      </el-table>
    </template>
    <template #footer>
      <el-button @click="importDialog = false">关闭</el-button>
    </template>
  </el-dialog>

  <el-dialog v-model="depreDialog" title="折旧明细" width="480px">
    <el-descriptions :column="1" border>
      <el-descriptions-item label="资产">{{ depreResult.assetName }}</el-descriptions-item>
      <el-descriptions-item label="折旧方法">{{ depreResult.methodName }}</el-descriptions-item>
      <el-descriptions-item label="原值">¥{{ depreResult.purchasePrice }}</el-descriptions-item>
      <el-descriptions-item label="已使用">{{ depreResult.elapsedMonths }} 个月（共 {{ depreResult.usefulLife }} 个月）</el-descriptions-item>
      <el-descriptions-item label="月折旧额">¥{{ depreResult.monthlyDepre }}</el-descriptions-item>
      <el-descriptions-item label="当前净值">
        <b style="color: var(--c-navy)">¥{{ depreResult.netValue }}</b>
      </el-descriptions-item>
    </el-descriptions>
  </el-dialog>

  <el-dialog v-model="calcDialog" title="折旧试算器" width="520px">
    <el-form ref="calcFormRef" :model="calcForm" :rules="calcRules" label-width="90px">
      <el-form-item label="原值" prop="price" :rules="calcRules.price">
        <el-input-number v-model="calcForm.price" :min="1" :precision="2" style="width: 100%" />
      </el-form-item>
      <el-form-item label="使用年限" prop="life" :rules="calcRules.life">
        <el-input-number v-model="calcForm.life" :min="1" :max="240" style="width: 100%" />
        <div class="hint">单位：月</div>
      </el-form-item>
      <el-form-item label="折旧方法" prop="method" :rules="calcRules.method">
        <el-radio-group v-model="calcForm.method">
          <el-radio value="1">直线法</el-radio>
          <el-radio value="2">双倍余额递减</el-radio>
        </el-radio-group>
      </el-form-item>
      <el-form-item label="购置日期" prop="purchaseDate" :rules="calcRules.purchaseDate">
        <el-date-picker v-model="calcForm.purchaseDate" type="date" value-format="YYYY-MM-DD" />
      </el-form-item>
    </el-form>
    <el-button type="primary" @click="calc" style="width: 100%">开始试算</el-button>
    <el-descriptions v-if="calcResult" :column="1" border style="margin-top: 14px">
      <el-descriptions-item label="折旧方法">{{ calcResult.methodName }}</el-descriptions-item>
      <el-descriptions-item label="已使用">{{ calcResult.elapsedMonths }} 个月</el-descriptions-item>
      <el-descriptions-item label="月折旧额">¥{{ calcResult.monthlyDepre }}</el-descriptions-item>
      <el-descriptions-item label="当前净值"><b>¥{{ calcResult.netValue }}</b></el-descriptions-item>
    </el-descriptions>
  </el-dialog>
</template>

<style scoped>
/* 头图区：信息层级第一层 */
.page-head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  margin-bottom: 14px;
}
.head-title { font-size: 1.3rem; margin: 6px 0 4px; }
.head-sub { color: var(--c-hint); font-size: 0.78rem; }
.head-right { display: flex; align-items: center; gap: 18px; }
.head-stats { color: var(--c-text); font-size: 0.8rem; display: flex; gap: 10px; align-items: center; }
.head-stats b { color: var(--c-ink); }
.head-stats .divider { color: var(--c-line); }

.toolbar {
  display: flex;
  gap: 8px;
  margin-bottom: 10px;
  align-items: center;
}
.toolbar-right { margin-left: auto; display: flex; align-items: center; gap: 4px; }
.chips { display: flex; gap: 6px; margin-bottom: 10px; }
.pager { display: flex; justify-content: flex-end; margin-top: 6px; }

.asset-card {
  background: var(--c-card);
  border: 1px solid var(--c-line);
  border-radius: var(--r);
  position: relative;
}
.asset-card.picked { border-color: var(--c-brass); box-shadow: 0 0 0 2px var(--c-brass-light); }
.asset-card::before {
  content: '';
  position: absolute;
  top: 0; left: 14px; right: 14px;
  border-top: 3px double rgba(31, 58, 97, 0.35);
}
.asset-card :deep(.el-card__body) { padding: 14px; }
.card-head { display: flex; justify-content: space-between; align-items: center; }
.card-title { display: flex; align-items: center; gap: 4px; }
.asset-name { font-weight: 700; font-size: 15px; color: var(--c-ink); }
.clickable { cursor: pointer; }
.clickable:hover { color: var(--c-navy); text-decoration: underline; }
.asset-code {
  color: var(--c-brass-deep);
  font-size: 0.72rem;
  margin: 4px 0 8px;
  letter-spacing: 0.06em;
}
.meta {
  color: var(--c-text);
  font-size: 0.8rem;
  margin-bottom: 6px;
  display: flex;
  gap: 6px;
  align-items: center;
}
.model { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.dim-dept { color: var(--c-hint); font-size: 0.72rem; }
.card-spark { margin: 4px 0 2px; }

.money-row {
  display: flex;
  justify-content: space-between;
  font-size: 0.82rem;
  color: var(--c-hint);
  margin: 10px 0 6px;
  padding-top: 10px;
  border-top: 1px dashed var(--c-line);
}
.money-row b { color: var(--c-ink); }
.net b { color: var(--c-navy); }
.card-foot { text-align: right; }
.hint { color: #999; font-size: 12px; line-height: 1.4; }

/* 批量操作条 */
.batch-bar {
  position: fixed;
  bottom: 26px;
  left: 50%;
  transform: translateX(-50%);
  background: var(--c-navy-deep);
  color: #d7deea;
  border-radius: 999px;
  padding: 10px 26px;
  display: flex;
  align-items: center;
  gap: 16px;
  box-shadow: var(--shadow-lift);
  z-index: 50;
}
.batch-bar :deep(.el-button.is-link) { color: #e8dfc0; }
.batch-bar b { color: #f2e6c4; }
.bar-in-enter-active, .bar-in-leave-active { transition: all 0.2s ease; }
.bar-in-enter-from, .bar-in-leave-to { opacity: 0; transform: translateX(-50%) translateY(20px); }
</style>
