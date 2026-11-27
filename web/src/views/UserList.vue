<script setup>
import { reactive, ref, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { listUsers, addUser, updateUser, removeUsers, resetPwd } from '../api/user'

const q = reactive({ keyword: '', page: 1, size: 10 })
const records = ref([])
const total = ref(0)
const loading = ref(false)
const dialog = ref(false)
const pwdDialog = ref(false)
const editing = ref(null)
const pwdTarget = ref(null)
const form = reactive({ username: '', nickname: '', password: '', status: '0' })
const pwdForm = reactive({ password: '' })
const formRef = ref()
const pwdFormRef = ref()

/* A4 表单校验：新增时口令必填（≥6 位），编辑时口令不参与校验 */
const rules = computed(() => ({
  username: [
    { required: true, message: '请输入用户名', trigger: 'blur' },
    { max: 50, message: '用户名不超过 50 个字符', trigger: 'blur' },
    { pattern: /^[A-Za-z0-9_.-]+$/, message: '用户名仅支持字母、数字、下划线、中划线与点', trigger: 'blur' }
  ],
  nickname: [
    { max: 50, message: '昵称不超过 50 个字符', trigger: 'blur' }
  ],
  password: editing.value
    ? []
    : [
        { required: true, message: '请输入初始密码', trigger: 'blur' },
        { min: 6, max: 64, message: '密码长度 6 ~ 64 位', trigger: 'blur' }
      ],
  status: []
}))
const pwdRules = {
  password: [
    { required: true, message: '请输入新密码', trigger: 'blur' },
    { min: 6, max: 64, message: '密码长度 6 ~ 64 位', trigger: 'blur' }
  ]
}

async function load() {
  loading.value = true
  try {
    const data = await listUsers(q)
    records.value = data.records
    total.value = data.total
  } finally {
    loading.value = false
  }
}
onMounted(load)

function openAdd() {
  editing.value = null
  Object.assign(form, { username: '', nickname: '', password: '', status: '0' })
  dialog.value = true
}

function openEdit(row) {
  editing.value = row
  Object.assign(form, { username: row.username, nickname: row.nickname, password: '', status: row.status })
  dialog.value = true
}

async function save() {
  try {
    await formRef.value.validate()
  } catch (e) {
    return
  }
  if (editing.value) {
    await updateUser({ id: editing.value.id, nickname: form.nickname, status: form.status })
  } else {
    await addUser(form)
  }
  dialog.value = false
  ElMessage.success('已保存')
  load()
}

function openPwd(row) {
  pwdTarget.value = row
  pwdForm.password = ''
  pwdDialog.value = true
}

async function savePwd() {
  try {
    await pwdFormRef.value.validate()
  } catch (e) {
    return
  }
  await resetPwd(pwdTarget.value.id, pwdForm.password)
  pwdDialog.value = false
  ElMessage.success('密码已重置')
}

async function del(row) {
  await ElMessageBox.confirm(`确认删除用户 ${row.username}？`, '提示', { type: 'warning' })
  await removeUsers(row.id)
  ElMessage.success('已删除')
  load()
}
</script>

<template>
  <el-card>
    <div class="toolbar">
      <el-input
        v-model="q.keyword"
        placeholder="用户名 / 昵称"
        clearable
        style="width: 240px"
        @keyup.enter="q.page = 1; load()"
      />
      <el-button @click="q.page = 1; load()">查询</el-button>
      <el-button type="primary" @click="openAdd">新增用户</el-button>
    </div>
    <el-table :data="records" v-loading="loading" stripe>
      <el-table-column prop="username" label="用户名" width="140" />
      <el-table-column prop="nickname" label="昵称" width="160" />
      <el-table-column prop="status" label="状态" width="100">
        <template #default="{ row }">
          <el-tag :type="row.status === '0' ? 'success' : 'info'">
            {{ row.status === '0' ? '正常' : '停用' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="createTime" label="创建时间" width="180" />
      <el-table-column label="操作" width="220" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
          <el-button link type="warning" @click="openPwd(row)">重置密码</el-button>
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

  <el-dialog v-model="dialog" :title="editing ? '编辑用户' : '新增用户'" width="480px">
    <el-form ref="formRef" :model="form" :rules="rules" label-width="80px">
      <el-form-item label="用户名" prop="username" :rules="rules.username">
        <el-input v-model="form.username" :disabled="!!editing" />
      </el-form-item>
      <el-form-item label="昵称" prop="nickname" :rules="rules.nickname"><el-input v-model="form.nickname" /></el-form-item>
      <el-form-item v-if="!editing" label="密码" prop="password" :rules="rules.password">
        <el-input v-model="form.password" type="password" show-password />
      </el-form-item>
      <el-form-item label="状态" prop="status" :rules="rules.status">
        <el-switch v-model="form.status" active-value="0" inactive-value="1"
                   active-text="正常" inactive-text="停用" />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-space>
        <el-button @click="dialog = false">取消</el-button>
        <el-button type="primary" @click="save">保存</el-button>
      </el-space>
    </template>
  </el-dialog>

  <el-dialog v-model="pwdDialog" :title="`重置密码：${pwdTarget?.username || ''}`" width="420px">
    <el-form ref="pwdFormRef" :model="pwdForm" :rules="pwdRules" label-width="80px">
      <el-form-item label="新密码" prop="password" :rules="pwdRules.password">
        <el-input v-model="pwdForm.password" type="password" show-password />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-space>
        <el-button @click="pwdDialog = false">取消</el-button>
        <el-button type="primary" @click="savePwd">确定</el-button>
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
