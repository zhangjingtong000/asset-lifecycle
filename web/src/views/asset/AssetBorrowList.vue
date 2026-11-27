<script setup>
import { reactive, ref, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useRoute } from 'vue-router'
import { listAssets, listBorrows, addBorrow, returnBorrow, removeBorrows } from '../../api/asset'

const q = reactive({ keyword: '', status: '', page: 1, size: 10 })
/* 流程带直达：URL 上的筛选参数作为首屏默认值（无参数时行为不变） */
const route = useRoute()
if (route.query.status) q.status = String(route.query.status)
if (route.query.keyword) q.keyword = String(route.query.keyword)
const records = ref([])
const total = ref(0)
const loading = ref(false)
const dialog = ref(false)
const form = reactive({ assetId: null, purpose: '', expectReturn: '' })
const assetOptions = ref([])
const formRef = ref()

/* A4 表单校验：借用资产必填（状态机入口），用途与预计归还为可选补充 */
const rules = {
  assetId: [{ required: true, message: '请选择借用资产', trigger: 'change' }],
  purpose: [{ max: 500, message: '用途不超过 500 个字符', trigger: 'blur' }],
  expectReturn: []
}

/* G6 借用单打印（一式两联） */
function openPrint(row) {
  window.open(`${location.origin}${location.pathname}#/print/borrow/${row.borrowId}`, '_blank')
}

async function load() {
  loading.value = true
  try {
    const data = await listBorrows(q)
    records.value = data.records
    total.value = data.total
  } finally {
    loading.value = false
  }
}
onMounted(load)

async function openAdd() {
  Object.assign(form, { assetId: null, purpose: '', expectReturn: '' })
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
  await addBorrow(form)
  dialog.value = false
  ElMessage.success('借用已登记')
  load()
}

async function giveBack(row) {
  await ElMessageBox.confirm(`确认「${row.assetName}」已归还？`, '提示', { type: 'warning' })
  // 乐观更新：先改本地行立刻可见，后台调接口，失败时回滚到真实数据
  row.status = '1'
  row.actualReturn = new Date().toLocaleString('zh-CN', { hour12: false }).replace(/\//g, '-')
  ElMessage.success('已归还')
  returnBorrow(row.borrowId).catch(() => {
    ElMessage.error('归还失败，已还原为实际状态')
    load()
  })
  setTimeout(load, 800)
}

async function del(row) {
  await ElMessageBox.confirm('确认删除该借用记录？', '提示', { type: 'warning' })
  await removeBorrows(row.borrowId)
  ElMessage.success('已删除')
  load()
}
</script>

<template>
  <el-card>
    <div class="toolbar">
      <el-input v-model="q.keyword" placeholder="资产名称 / 用途" clearable style="width: 220px"
                @keyup.enter="q.page = 1; load()" />
      <el-select v-model="q.status" placeholder="状态" clearable style="width: 120px">
        <el-option label="在借" value="0" />
        <el-option label="已归还" value="1" />
      </el-select>
      <el-button @click="q.page = 1; load()">查询</el-button>
      <el-button type="primary" @click="openAdd">登记借用</el-button>
    </div>
    <el-table :data="records" v-loading="loading" stripe>
      <el-table-column prop="assetName" label="资产" min-width="70" />
      <el-table-column prop="borrowerName" label="借用人" width="56">
        <template #default="{ row }">{{ row.borrowerName || '—' }}</template>
      </el-table-column>
      <el-table-column prop="purpose" label="用途" min-width="60" show-overflow-tooltip />
      <el-table-column prop="borrowTime" label="借用时间" width="156" />
      <el-table-column prop="expectReturn" label="预计归还" width="156" />
      <el-table-column prop="actualReturn" label="实际归还" width="156" />
      <el-table-column prop="status" label="状态" width="66">
        <template #default="{ row }">
          <el-tag :type="row.status === '0' ? 'warning' : 'success'" size="small">
            {{ row.status === '0' ? '在借' : '已归还' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="144" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" @click="openPrint(row)">打印</el-button>
          <el-button v-if="row.status === '0'" link type="primary" @click="giveBack(row)">归还</el-button>
          <el-button link type="danger" @click="del(row)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>
    <div class="pager">
      <el-pagination v-model:current-page="q.page" v-model:page-size="q.size" :total="total"
                     layout="total, prev, pager, next" @current-change="load" />
    </div>
  </el-card>

  <el-dialog v-model="dialog" title="登记借用" width="500px">
    <el-form ref="formRef" :model="form" :rules="rules" label-width="80px">
      <el-form-item label="资产" prop="assetId" :rules="rules.assetId">
        <el-select v-model="form.assetId" filterable placeholder="选择在用资产" style="width: 100%">
          <el-option v-for="a in assetOptions" :key="a.assetId"
                     :label="`${a.assetName}（${a.assetCode}）`" :value="a.assetId" />
        </el-select>
      </el-form-item>
      <el-form-item label="用途" prop="purpose" :rules="rules.purpose"><el-input v-model="form.purpose" type="textarea" :rows="2" /></el-form-item>
      <el-form-item label="预计归还" prop="expectReturn" :rules="rules.expectReturn">
        <el-date-picker v-model="form.expectReturn" type="datetime" value-format="YYYY-MM-DDTHH:mm:ss" />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-space>
        <el-button @click="dialog = false">取消</el-button>
        <el-button type="primary" @click="save">保存</el-button>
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
