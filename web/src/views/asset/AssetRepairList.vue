<script setup>
import { reactive, ref, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useRoute } from 'vue-router'
import { listAssets, listRepairs, addRepair, completeRepair, dispatchRepair, removeRepairs } from '../../api/asset'

const q = reactive({ keyword: '', status: '', page: 1, size: 10 })
/* 流程带直达：URL 上的筛选参数作为首屏默认值（无参数时行为不变） */
const route = useRoute()
if (route.query.status) q.status = String(route.query.status)
if (route.query.keyword) q.keyword = String(route.query.keyword)
const records = ref([])
const total = ref(0)
const loading = ref(false)
const dialog = ref(false)
const form = reactive({ assetId: null, faultDesc: '', faultLevel: '1', cost: 0, repairCompany: '', repairPerson: '' })
const assetOptions = ref([])
const formRef = ref()
const dispatchFormRef = ref()
const completeFormRef = ref()

/* A4 表单校验：报修资产与故障描述必填，费用非负；等级有默认值 */
const rules = {
  assetId: [{ required: true, message: '请选择报修资产', trigger: 'change' }],
  faultDesc: [
    { required: true, message: '请填写故障描述', trigger: 'blur' },
    { max: 500, message: '故障描述不超过 500 个字符', trigger: 'blur' }
  ],
  faultLevel: [{ required: true, message: '请选择故障等级', trigger: 'change' }],
  cost: [{ type: 'number', min: 0, max: 9999999, message: '费用须在 0 ~ 9999999 之间', trigger: 'change' }]
}

const LEVELS = {
  '1': { text: '一般', type: 'info' },
  '2': { text: '紧急', type: 'warning' },
  '3': { text: '重大', type: 'danger' }
}

/* G3 保养提醒：保养日期已过期或 7 日内到期的已完结维修，行内标黄 */
function maintenanceClass({ row }) {
  if (row.status !== '1' || !row.nextMaintenance) return ''
  const due = new Date(String(row.nextMaintenance).replace(' ', 'T'))
  const diff = (due.getTime() - Date.now()) / 86400000
  return diff <= 7 ? 'row-maintenance' : ''
}

async function load() {
  loading.value = true
  try {
    const data = await listRepairs(q)
    records.value = data.records
    total.value = data.total
  } finally {
    loading.value = false
  }
}
onMounted(load)

async function openAdd() {
  Object.assign(form, { assetId: null, faultDesc: '', faultLevel: '1', cost: 0, repairCompany: '', repairPerson: '' })
  const data = await listAssets({ status: '0', size: 100 })
  assetOptions.value = data.records
  dialog.value = true
}

async function save() {
  try {
    await formRef.value.validate()
  } catch (e) {
    return
  }
  await addRepair(form)
  dialog.value = false
  ElMessage.success('报修已登记')
  load()
}

/* N3 派工 */
const dispatchDialog = ref(false)
const dispatchTarget = ref(null)
const dispatchForm = reactive({ repairPerson: '', repairCompany: '' })
const dispatchRules = {
  repairPerson: [
    { required: true, message: '请填写维修人员', trigger: 'blur' },
    { max: 64, message: '维修人员不超过 64 个字符', trigger: 'blur' }
  ],
  repairCompany: [{ max: 100, message: '维修单位不超过 100 个字符', trigger: 'blur' }]
}
function openDispatch(row) {
  dispatchTarget.value = row
  Object.assign(dispatchForm, { repairPerson: row.repairPerson || '', repairCompany: row.repairCompany || '' })
  dispatchDialog.value = true
}
async function saveDispatch() {
  try {
    await dispatchFormRef.value.validate()
  } catch (e) {
    ElMessage.warning('维修人员不能为空')
    return
  }
  await dispatchRepair(dispatchTarget.value.repairId, dispatchForm)
  dispatchDialog.value = false
  ElMessage.success('已派工')
  load()
}

/* N3 维修完成：结果 + 下次保养日期，时长由后端自动计算 */
const completeDialog = ref(false)
const completeTarget = ref(null)
const completeForm = reactive({ result: '', nextMaintenance: '' })
const completeRules = {
  result: [
    { required: true, message: '请填写维修结果', trigger: 'blur' },
    { max: 500, message: '维修结果不超过 500 个字符', trigger: 'blur' }
  ],
  nextMaintenance: []
}
function openComplete(row) {
  completeTarget.value = row
  Object.assign(completeForm, { result: '更换部件，恢复正常', nextMaintenance: '' })
  completeDialog.value = true
}
async function saveComplete() {
  try {
    await completeFormRef.value.validate()
  } catch (e) {
    ElMessage.warning('维修结果不能为空')
    return
  }
  // 日期选择器在不同交互路径下可能给出 Date 或字符串，统一转 ISO 日期串
  const nm = completeForm.nextMaintenance
  const nextMaintenance = nm
    ? (typeof nm === 'string' ? nm : new Date(nm).toISOString().slice(0, 10))
    : null
  await completeRepair(completeTarget.value.repairId, {
    result: completeForm.result,
    nextMaintenance
  })
  completeDialog.value = false
  ElMessage.success('维修已完结')
  load()
}

async function del(row) {
  await ElMessageBox.confirm('确认删除该维修记录？', '提示', { type: 'warning' })
  await removeRepairs(row.repairId)
  ElMessage.success('已删除')
  load()
}
</script>

<template>
  <el-card>
    <div class="toolbar">
      <el-input v-model="q.keyword" placeholder="资产名称 / 故障描述" clearable style="width: 220px"
                @keyup.enter="q.page = 1; load()" />
      <el-select v-model="q.status" placeholder="状态" clearable style="width: 120px">
        <el-option label="维修中" value="0" />
        <el-option label="已完成" value="1" />
      </el-select>
      <el-button @click="q.page = 1; load()">查询</el-button>
      <el-button type="primary" @click="openAdd">登记报修</el-button>
    </div>
    <el-table :data="records" v-loading="loading" stripe :row-class-name="maintenanceClass">
      <el-table-column prop="assetName" label="资产" min-width="70" />
      <el-table-column prop="faultDesc" label="故障描述" min-width="58" show-overflow-tooltip />
      <el-table-column label="等级" width="60">
        <template #default="{ row }">
          <el-tag :type="LEVELS[row.faultLevel]?.type || 'info'" size="small">
            {{ LEVELS[row.faultLevel]?.text || '一般' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="报修 / 派工时间" width="132">
        <template #default="{ row }">
          <div class="time-cell">{{ String(row.createTime || '').replace('T', ' ').slice(0, 16) }}</div>
          <div class="time-cell dim">{{ row.dispatchTime ? String(row.dispatchTime).replace('T', ' ').slice(0, 16) : '未派工' }}</div>
        </template>
      </el-table-column>
      <el-table-column label="时长(时)" width="62">
        <template #default="{ row }">
          <span v-if="row.status === '1'" class="mono hours">{{ row.responseHours }}/{{ row.repairHours }}</span>
          <span v-else class="hint-dim">—</span>
        </template>
      </el-table-column>
      <el-table-column prop="cost" label="费用" width="58">
        <template #default="{ row }">¥{{ row.cost }}</template>
      </el-table-column>
      <el-table-column prop="repairPerson" label="维修人" width="56" />
      <el-table-column prop="result" label="维修结果" min-width="56" show-overflow-tooltip />
      <el-table-column prop="nextMaintenance" label="下次保养" width="92">
        <template #default="{ row }">
          <span v-if="row.nextMaintenance">{{ row.nextMaintenance }}</span>
          <span v-else>—</span>
        </template>
      </el-table-column>
      <el-table-column prop="status" label="状态" width="68">
        <template #default="{ row }">
          <el-tag :type="row.status === '0' ? 'danger' : 'success'" size="small">
            {{ row.status === '0' ? '维修中' : '已完成' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="150" fixed="right">
        <template #default="{ row }">
          <template v-if="row.status === '0'">
            <el-button v-if="!row.dispatchTime" link type="primary" @click="openDispatch(row)">派工</el-button>
            <el-button link type="primary" @click="openComplete(row)">维修完成</el-button>
          </template>
          <el-button link type="danger" @click="del(row)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>
    <el-empty v-if="!loading && records.length === 0" description="暂无维修记录" />
    <div class="pager">
      <el-pagination v-model:current-page="q.page" v-model:page-size="q.size" :total="total"
                     layout="total, prev, pager, next" @current-change="load" />
    </div>
  </el-card>

  <el-dialog v-model="dialog" title="登记报修" width="520px">
    <el-form ref="formRef" :model="form" :rules="rules" label-width="80px">
      <el-form-item label="资产" prop="assetId" :rules="rules.assetId">
        <el-select v-model="form.assetId" filterable placeholder="选择在用资产" style="width: 100%">
          <el-option v-for="a in assetOptions" :key="a.assetId"
                     :label="`${a.assetName}（${a.assetCode}）`" :value="a.assetId" />
        </el-select>
      </el-form-item>
      <el-form-item label="故障等级" prop="faultLevel" :rules="rules.faultLevel">
        <el-radio-group v-model="form.faultLevel">
          <el-radio value="1">一般</el-radio>
          <el-radio value="2">紧急</el-radio>
          <el-radio value="3">重大</el-radio>
        </el-radio-group>
      </el-form-item>
      <el-form-item label="故障描述" prop="faultDesc" :rules="rules.faultDesc"><el-input v-model="form.faultDesc" type="textarea" :rows="2" /></el-form-item>
      <el-form-item label="预估费用" prop="cost" :rules="rules.cost">
        <el-input-number v-model="form.cost" :min="0" :precision="2" style="width: 100%" />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-space>
        <el-button @click="dialog = false">取消</el-button>
        <el-button type="primary" @click="save">保存</el-button>
      </el-space>
    </template>
  </el-dialog>

  <el-dialog v-model="dispatchDialog" :title="`派工：${dispatchTarget?.assetName || ''}`" width="440px">
    <el-form ref="dispatchFormRef" :model="dispatchForm" :rules="dispatchRules" label-width="80px">
      <el-form-item label="维修人员" prop="repairPerson" :rules="dispatchRules.repairPerson"><el-input v-model="dispatchForm.repairPerson" /></el-form-item>
      <el-form-item label="维修单位" prop="repairCompany" :rules="dispatchRules.repairCompany"><el-input v-model="dispatchForm.repairCompany" /></el-form-item>
    </el-form>
    <template #footer>
      <el-space>
        <el-button @click="dispatchDialog = false">取消</el-button>
        <el-button type="primary" @click="saveDispatch">确认派工</el-button>
      </el-space>
    </template>
  </el-dialog>

  <el-dialog v-model="completeDialog" :title="`维修完成：${completeTarget?.assetName || ''}`" width="440px">
    <el-form ref="completeFormRef" :model="completeForm" :rules="completeRules" label-width="90px">
      <el-form-item label="维修结果" prop="result" :rules="completeRules.result">
        <el-input v-model="completeForm.result" type="textarea" :rows="2" />
      </el-form-item>
      <el-form-item label="下次保养" prop="nextMaintenance" :rules="completeRules.nextMaintenance">
        <el-date-picker v-model="completeForm.nextMaintenance" type="date" value-format="YYYY-MM-DD"
                        placeholder="登记保养日期（可选）" style="width: 100%" />
        <div class="hint-dim">登记后到期前 7 天将在看板与列表提醒</div>
      </el-form-item>
    </el-form>
    <template #footer>
      <el-space>
        <el-button @click="completeDialog = false">取消</el-button>
        <el-button type="primary" @click="saveComplete">确认完结</el-button>
      </el-space>
    </template>
  </el-dialog>
</template>

<style scoped>
.toolbar { display: flex; gap: 8px; margin-bottom: 12px; }
.pager { display: flex; justify-content: flex-end; margin-top: 12px; }
/* H1 缺陷修复：收窄单元格左右留白，使 1200px 视口下各列宽度合计不超过容器 */
:deep(.el-table .cell) { padding-left: 6px; padding-right: 6px; }
.hours { font-size: 0.78rem; }
.time-cell { font-size: 0.78rem; line-height: 1.5; white-space: nowrap; }
.time-cell.dim { color: var(--c-hint); }
.hint-dim { color: var(--c-hint); font-size: 0.72rem; }
:deep(.row-maintenance) { background: rgba(212, 175, 90, 0.12) !important; }
html.dark :deep(.row-maintenance) { background: rgba(212, 175, 90, 0.10) !important; }
</style>
