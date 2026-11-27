<script setup>
import { reactive, ref, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { listRoles, addRole, updateRole, removeRoles } from '../api/role'

const records = ref([])
const loading = ref(false)
const dialog = ref(false)
const editing = ref(null)
const form = reactive({ roleName: '', roleKey: '', remark: '' })
const formRef = ref()

/* A4 表单校验：角色名称/权限字符必填，权限字符限字母数字中划线 */
const rules = {
  roleName: [
    { required: true, message: '请输入角色名称', trigger: 'blur' },
    { max: 50, message: '角色名称不超过 50 个字符', trigger: 'blur' }
  ],
  roleKey: [
    { required: true, message: '请输入权限字符', trigger: 'blur' },
    { max: 50, message: '权限字符不超过 50 个字符', trigger: 'blur' },
    { pattern: /^[A-Za-z0-9_-]+$/, message: '权限字符仅支持字母、数字、中划线与下划线', trigger: 'blur' }
  ],
  remark: [
    { max: 200, message: '备注不超过 200 个字符', trigger: 'blur' }
  ]
}

async function load() {
  loading.value = true
  try {
    records.value = await listRoles()
  } finally {
    loading.value = false
  }
}
onMounted(load)

function openAdd() {
  editing.value = null
  Object.assign(form, { roleName: '', roleKey: '', remark: '' })
  dialog.value = true
}

function openEdit(row) {
  editing.value = row
  Object.assign(form, { roleName: row.roleName, roleKey: row.roleKey, remark: row.remark })
  dialog.value = true
}

async function save() {
  try {
    await formRef.value.validate()
  } catch (e) {
    return
  }
  if (editing.value) {
    await updateRole({ id: editing.value.id, ...form })
  } else {
    await addRole(form)
  }
  dialog.value = false
  ElMessage.success('已保存')
  load()
}

async function del(row) {
  await ElMessageBox.confirm(`确认删除角色 ${row.roleName}？`, '提示', { type: 'warning' })
  await removeRoles(row.id)
  ElMessage.success('已删除')
  load()
}
</script>

<template>
  <el-card>
    <div class="toolbar">
      <el-button type="primary" @click="openAdd">新增角色</el-button>
    </div>
    <el-table :data="records" v-loading="loading" stripe>
      <el-table-column prop="roleName" label="角色名称" width="180" />
      <el-table-column prop="roleKey" label="权限字符" width="180" />
      <el-table-column prop="remark" label="备注" min-width="200" />
      <el-table-column label="操作" width="140" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
          <el-button link type="danger" @click="del(row)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>
  </el-card>

  <el-dialog v-model="dialog" :title="editing ? '编辑角色' : '新增角色'" width="480px">
    <el-form ref="formRef" :model="form" :rules="rules" label-width="80px">
      <el-form-item label="角色名称" prop="roleName" :rules="rules.roleName"><el-input v-model="form.roleName" /></el-form-item>
      <el-form-item label="权限字符" prop="roleKey" :rules="rules.roleKey"><el-input v-model="form.roleKey" /></el-form-item>
      <el-form-item label="备注" prop="remark" :rules="rules.remark"><el-input v-model="form.remark" /></el-form-item>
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
</style>
