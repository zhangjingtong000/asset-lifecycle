<script setup>
import { reactive, ref, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useRoute } from 'vue-router'
import { listAssets, listScraps, addScrap, approveScrap, removeScraps } from '../../api/asset'

const q = reactive({ keyword: '', status: '', page: 1, size: 10 })
/* 流程带直达：URL 上的筛选参数作为首屏默认值（无参数时行为不变） */
const route = useRoute()
if (route.query.status) q.status = String(route.query.status)
if (route.query.keyword) q.keyword = String(route.query.keyword)
const records = ref([])
const total = ref(0)
const loading = ref(false)
const dialog = ref(false)
const form = reactive({ assetId: null, scrapReason: '', scrapValue: 0 })
const assetOptions = ref([])
const formRef = ref()

/* A4 表单校验：资产与报废原因必填，残值为非负数 */
const rules = {
  assetId: [{ required: true, message: '请选择报废资产', trigger: 'change' }],
  scrapReason: [
    { required: true, message: '请填写报废原因', trigger: 'blur' },
    { max: 500, message: '报废原因不超过 500 个字符', trigger: 'blur' }
  ],
  scrapValue: [
    { type: 'number', min: 0, max: 99999999, message: '残值须在 0 ~ 99999999 之间', trigger: 'change' }
  ]
}

async function load() {
  loading.value = true
  try {
    const data = await listScraps(q)
    records.value = data.records
    total.value = data.total
  } finally {
    loading.value = false
  }
}
onMounted(load)

async function openAdd() {
  Object.assign(form, { assetId: null, scrapReason: '', scrapValue: 0 })
  const data = await listAssets({ size: 100 })
  assetOptions.value = data.records
  dialog.value = true
}

async function save() {
  try {
    await formRef.value.validate()
  } catch (e) {
    return
  }
  await addScrap(form)
  dialog.value = false
  ElMessage.success('报废申请已提交')
  load()
}

async function approve(row) {
  await ElMessageBox.confirm(`批准报废「${row.assetName}」？批准后资产状态变为已报废。`, '报废审批', { type: 'warning' })
  await approveScrap(row.scrapId)
  ElMessage.success('已批准')
  load()
}

async function del(row) {
  await ElMessageBox.confirm('确认删除该报废申请？', '提示', { type: 'warning' })
  await removeScraps(row.scrapId)
  ElMessage.success('已删除')
  load()
}
</script>

<template>
  <el-card>
    <div class="toolbar">
      <el-input v-model="q.keyword" placeholder="资产名称 / 报废原因" clearable style="width: 220px"
                @keyup.enter="q.page = 1; load()" />
      <el-select v-model="q.status" placeholder="状态" clearable style="width: 120px">
        <el-option label="待审批" value="0" />
        <el-option label="已批准" value="1" />
      </el-select>
      <el-button @click="q.page = 1; load()">查询</el-button>
      <el-button type="primary" @click="openAdd">报废申请</el-button>
    </div>
    <el-table :data="records" v-loading="loading" stripe>
      <el-table-column prop="assetName" label="资产" min-width="110" />
      <el-table-column prop="scrapReason" label="报废原因" min-width="110" show-overflow-tooltip />
      <el-table-column prop="netValueAtScrap" label="报废时净值" width="96">
        <template #default="{ row }">¥{{ row.netValueAtScrap }}</template>
      </el-table-column>
      <el-table-column prop="scrapValue" label="残值" width="72">
        <template #default="{ row }">¥{{ row.scrapValue }}</template>
      </el-table-column>
      <el-table-column prop="applyTime" label="申请时间" width="156" />
      <el-table-column prop="status" label="状态" width="72">
        <template #default="{ row }">
          <el-tag :type="row.status === '0' ? 'warning' : 'success'" size="small">
            {{ row.status === '0' ? '待审批' : '已批准' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="104" fixed="right">
        <template #default="{ row }">
          <el-button v-if="row.status === '0'" link type="primary" @click="approve(row)">审批</el-button>
          <el-button link type="danger" @click="del(row)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>
    <div class="pager">
      <el-pagination v-model:current-page="q.page" v-model:page-size="q.size" :total="total"
                     layout="total, prev, pager, next" @current-change="load" />
    </div>
  </el-card>

  <el-dialog v-model="dialog" title="报废申请" width="500px">
    <el-form ref="formRef" :model="form" :rules="rules" label-width="80px">
      <el-form-item label="资产" prop="assetId" :rules="rules.assetId">
        <el-select v-model="form.assetId" filterable placeholder="选择资产" style="width: 100%">
          <el-option v-for="a in assetOptions" :key="a.assetId"
                     :label="`${a.assetName}（${a.assetCode}）`" :value="a.assetId" />
        </el-select>
      </el-form-item>
      <el-form-item label="报废原因" prop="scrapReason" :rules="rules.scrapReason"><el-input v-model="form.scrapReason" type="textarea" :rows="3" /></el-form-item>
      <el-form-item label="残值" prop="scrapValue" :rules="rules.scrapValue">
        <el-input-number v-model="form.scrapValue" :min="0" :precision="2" style="width: 100%" />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-space>
        <el-button @click="dialog = false">取消</el-button>
        <el-button type="primary" @click="save">提交申请</el-button>
      </el-space>
    </template>
  </el-dialog>
</template>

<style scoped>
.toolbar { display: flex; gap: 8px; margin-bottom: 12px; }
.pager { display: flex; justify-content: flex-end; margin-top: 12px; }
/* H1 缺陷修复：收窄单元格左右留白，使 1200px 视口下各列宽度合计不超过容器 */
:deep(.el-table .cell) { padding-left: 6px; padding-right: 6px; }
</style>
