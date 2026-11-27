<script setup>
import { ref, onMounted } from 'vue'
import { listMenus } from '../api/menu'

const records = ref([])
const loading = ref(false)

onMounted(async () => {
  loading.value = true
  try {
    records.value = await listMenus()
  } finally {
    loading.value = false
  }
})

function typeName(t) {
  return t === 'M' ? '目录' : '菜单'
}
</script>

<template>
  <el-card>
    <el-table :data="records" v-loading="loading" row-key="id" :tree-props="{ children: 'children' }">
      <el-table-column prop="menuName" label="菜单名称" min-width="180" />
      <el-table-column prop="path" label="路由路径" min-width="160" />
      <el-table-column prop="perms" label="权限标识" min-width="180" />
      <el-table-column prop="menuType" label="类型" width="100">
        <template #default="{ row }">
          <el-tag :type="row.menuType === 'M' ? 'info' : 'success'">{{ typeName(row.menuType) }}</el-tag>
        </template>
      </el-table-column>
    </el-table>
  </el-card>
</template>
