<script setup>
import { reactive, ref, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { listNotice, addNotice, updateNotice, removeNotice } from '../api/notice'

const q = reactive({ keyword: '', page: 1, size: 10 })
const records = ref([])
const total = ref(0)
const loading = ref(false)
const dialog = ref(false)
const editing = ref(null)
const form = reactive({ title: '', content: '' })
const formRef = ref()

/* A4 表单校验：仅标题必填，内容可选（编辑历史公告可能无正文） */
const rules = {
  title: [
    { required: true, message: '请输入公告标题', trigger: 'blur' },
    { max: 100, message: '标题不超过 100 个字符', trigger: 'blur' }
  ],
  content: [
    { max: 2000, message: '内容不超过 2000 个字符', trigger: 'blur' }
  ]
}

async function load() {
  loading.value = true
  try {
    const data = await listNotice(q)
    records.value = data.records
    total.value = data.total
  } finally {
    loading.value = false
  }
}
onMounted(load)

function openAdd() {
  editing.value = null
  Object.assign(form, { title: '', content: '' })
  dialog.value = true
}

function openEdit(row) {
  editing.value = row
  Object.assign(form, { title: row.title, content: row.content })
  dialog.value = true
}

async function save() {
  try {
    await formRef.value.validate()
  } catch (e) {
    return
  }
  if (editing.value) {
    await updateNotice({ id: editing.value.id, ...form })
  } else {
    await addNotice(form)
  }
  dialog.value = false
  ElMessage.success('已保存')
  load()
}

async function del(row) {
  await ElMessageBox.confirm('确认删除该公告？', '提示', { type: 'warning' })
  await removeNotice(row.id)
  ElMessage.success('已删除')
  load()
}
</script>

<template>
  <el-card>
    <div class="toolbar">
      <el-input
        v-model="q.keyword"
        placeholder="按标题搜索"
        clearable
        style="width: 240px"
        @keyup.enter="q.page = 1; load()"
      />
      <el-button @click="q.page = 1; load()">查询</el-button>
      <el-button type="primary" @click="openAdd">新增公告</el-button>
    </div>
    <el-table :data="records" v-loading="loading" stripe>
      <el-table-column prop="title" label="标题" min-width="160" />
      <el-table-column prop="content" label="内容" min-width="240" show-overflow-tooltip />
      <el-table-column prop="createBy" label="创建人" width="120" />
      <el-table-column prop="createTime" label="创建时间" width="180" />
      <el-table-column label="操作" width="140" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
          <el-button link type="danger" @click="del(row)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>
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

  <el-dialog v-model="dialog" :title="editing ? '编辑公告' : '新增公告'" width="560px">
    <el-form ref="formRef" :model="form" :rules="rules" label-width="70px">
      <el-form-item label="标题" prop="title" :rules="rules.title"><el-input v-model="form.title" /></el-form-item>
      <el-form-item label="内容" prop="content" :rules="rules.content">
        <el-input v-model="form.content" type="textarea" :rows="4" />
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
.toolbar {
  display: flex;
  gap: 8px;
  margin-bottom: 12px;
}
.pager {
  display: flex;
  justify-content: flex-end;
  margin-top: 12px;
}
</style>
