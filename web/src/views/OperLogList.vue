<script setup>
import { reactive, ref, onMounted } from 'vue'
import { listOperLogs } from '../api/asset'

/* G1 操作日志：所有写操作留痕，谁在何时动了什么 */
const q = reactive({ keyword: '', status: '', page: 1, size: 10 })
const records = ref([])
const total = ref(0)
const loading = ref(false)

async function load() {
  loading.value = true
  try {
    const data = await listOperLogs(q)
    records.value = data.records
    total.value = data.total
  } finally {
    loading.value = false
  }
}
onMounted(load)
</script>

<template>
  <div class="page-head">
    <div>
      <div class="eyebrow">Audit Trail</div>
      <h2 class="serif-title head-title">操作日志</h2>
      <p class="head-sub">所有写操作自动留痕：谁在何时对哪个模块做了什么、结果如何。</p>
    </div>
  </div>

  <el-card>
    <div class="toolbar">
      <el-input v-model="q.keyword" placeholder="模块 / 动作 / 操作人" clearable style="width: 220px"
                @keyup.enter="q.page = 1; load()" />
      <el-select v-model="q.status" placeholder="结果" clearable style="width: 120px">
        <el-option label="成功" value="成功" />
        <el-option label="失败" value="失败" />
      </el-select>
      <el-button @click="q.page = 1; load()">查询</el-button>
    </div>
    <el-table :data="records" v-loading="loading" stripe>
      <el-table-column prop="operTime" label="时间" width="170" />
      <el-table-column prop="module" label="模块" width="120" />
      <el-table-column prop="action" label="动作" min-width="260" show-overflow-tooltip />
      <el-table-column prop="operator" label="操作人" width="110" />
      <el-table-column prop="status" label="结果" width="100">
        <template #default="{ row }">
          <el-tag :type="row.status === '成功' ? 'success' : 'danger'" size="small">{{ row.status }}</el-tag>
        </template>
      </el-table-column>
    </el-table>
    <el-empty v-if="!loading && records.length === 0" description="暂无日志" />
    <div class="pager">
      <el-pagination v-model:current-page="q.page" v-model:page-size="q.size" :total="total"
                     layout="total, prev, pager, next" @current-change="load" />
    </div>
  </el-card>
</template>

<style scoped>
.page-head { display: flex; align-items: flex-end; justify-content: space-between; margin-bottom: 14px; }
.head-title { font-size: 1.3rem; margin: 6px 0 4px; }
.head-sub { color: var(--c-hint); font-size: 0.78rem; }
.toolbar { display: flex; gap: 8px; margin-bottom: 12px; }
.pager { display: flex; justify-content: flex-end; margin-top: 12px; }
</style>
