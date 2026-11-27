<script setup>
import { reactive, ref, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { listDict, addDict, updateDict, removeDict } from '../../api/asset'

/* H1 基础数据：分类 / 部门 / 存放地点（台账下拉与筛选的唯一来源） */
const TABS = [
  { key: 'category', label: '资产分类', hint: '台账"分类"下拉与筛选的数据源，被引用的条目不可删除' },
  { key: 'dept', label: '使用部门', hint: '台账"使用部门"与调拨目标的下拉数据源' },
  { key: 'location', label: '存放地点', hint: '台账"存放位置"的下拉数据源' }
]
const active = ref('category')
const records = ref([])
const loading = ref(false)
const dialog = ref(false)
const editing = ref(null)
const form = reactive({ itemName: '', remark: '' })
const formRef = ref()

/* A4 表单校验：名称为唯一必填项（台账下拉数据的完整性入口） */
const rules = {
  itemName: [
    { required: true, message: '请输入名称', trigger: 'blur' },
    { max: 50, message: '名称不超过 50 个字符', trigger: 'blur' }
  ],
  remark: [
    { max: 200, message: '备注不超过 200 个字符', trigger: 'blur' }
  ]
}

const currentTab = () => TABS.find(t => t.key === active.value)

async function load() {
  loading.value = true
  try {
    records.value = await listDict(active.value)
  } finally {
    loading.value = false
  }
}
onMounted(load)

function openAdd() {
  editing.value = null
  Object.assign(form, { itemName: '', remark: '' })
  dialog.value = true
}

function openEdit(row) {
  editing.value = row
  Object.assign(form, { itemName: row.itemName, remark: row.remark })
  dialog.value = true
}

async function save() {
  try {
    await formRef.value.validate()
  } catch (e) {
    return
  }
  if (editing.value) {
    await updateDict(active.value, { id: editing.value.id, itemName: form.itemName, remark: form.remark })
  } else {
    await addDict(active.value, { itemName: form.itemName, remark: form.remark })
  }
  dialog.value = false
  ElMessage.success('已保存')
  load()
}

async function del(row) {
  await ElMessageBox.confirm(`确认删除「${row.itemName}」？被引用的条目会被拒绝删除。`, '提示', { type: 'warning' })
  await removeDict(active.value, row.id)
  ElMessage.success('已删除')
  load()
}
</script>

<template>
  <div class="page-head">
    <div>
      <div class="eyebrow">Master Data</div>
      <h2 class="serif-title head-title">基础数据</h2>
      <p class="head-sub">{{ currentTab().hint }}</p>
    </div>
    <el-button type="primary" @click="openAdd">新增{{ currentTab().label }}</el-button>
  </div>

  <el-card>
    <el-tabs v-model="active" @tab-change="load">
      <el-tab-pane v-for="t in TABS" :key="t.key" :label="t.label" :name="t.key" />
    </el-tabs>

    <el-table :data="records" v-loading="loading" stripe>
      <el-table-column prop="itemName" label="名称" min-width="180" />
      <el-table-column prop="remark" label="备注" min-width="220" show-overflow-tooltip />
      <el-table-column prop="createTime" label="创建时间" width="170" />
      <el-table-column label="操作" width="140" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
          <el-button link type="danger" @click="del(row)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>
    <el-empty v-if="!loading && records.length === 0" description="暂无条目，点右上角新增" />
  </el-card>

  <el-dialog v-model="dialog" :title="(editing ? '编辑' : '新增') + currentTab().label" width="440px">
    <el-form ref="formRef" :model="form" :rules="rules" label-width="70px">
      <el-form-item label="名称" prop="itemName" :rules="rules.itemName"><el-input v-model="form.itemName" maxlength="50" /></el-form-item>
      <el-form-item label="备注" prop="remark" :rules="rules.remark"><el-input v-model="form.remark" type="textarea" :rows="2" /></el-form-item>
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
.page-head { display: flex; align-items: flex-end; justify-content: space-between; margin-bottom: 14px; }
.head-title { font-size: 1.3rem; margin: 6px 0 4px; }
.head-sub { color: var(--c-hint); font-size: 0.78rem; }
</style>
