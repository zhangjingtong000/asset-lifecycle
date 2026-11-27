<script setup>
import { ref, onMounted } from 'vue'
import { useRoute } from 'vue-router'
import { listBorrows } from '../../api/asset'

/* G6 借用单打印：一式两联（资产管理联 / 借用人联），三方签字栏 */
const route = useRoute()
const record = ref(null)
const missing = ref(false)

onMounted(async () => {
  try {
    const data = await listBorrows({ keyword: '', page: 1, size: 200 })
    record.value = data.records.find(b => String(b.borrowId) === String(route.params.id))
    if (!record.value) missing.value = true
  } catch (e) {
    missing.value = true
  }
})

function fmt(t) {
  return t ? String(t).replace('T', ' ').slice(0, 16) : '—'
}

function print() {
  window.print()
}
</script>

<template>
  <div class="print-page">
    <div v-if="missing" class="missing">借用记录不存在</div>
    <template v-else-if="record">
      <div v-for="copy in ['第一联 · 资产管理留存', '第二联 · 借用人留存']" :key="copy" class="slip">
        <div class="slip-head">
          <span class="slip-title">固定资产借用单</span>
          <span class="slip-copy">{{ copy }}</span>
        </div>
        <div class="slip-no mono">单号：JC-{{ String(record.borrowId).padStart(6, '0') }}</div>
        <table class="slip-table">
          <tr>
            <th>资产名称</th><td>{{ record.assetName }}</td>
            <th>资产编号</th><td class="mono">{{ record.assetCode || '—' }}</td>
          </tr>
          <tr>
            <th>借用人</th><td>{{ record.borrowerName || '—' }}</td>
            <th>借用时间</th><td>{{ fmt(record.borrowTime) }}</td>
          </tr>
          <tr>
            <th>预计归还</th><td>{{ fmt(record.expectReturn) }}</td>
            <th>实际归还</th><td>{{ fmt(record.actualReturn) }}</td>
          </tr>
          <tr>
            <th>借用事由</th><td colspan="3">{{ record.purpose || '—' }}</td>
          </tr>
        </table>
        <div class="sign-row">
          <span>借用人签字：____________</span>
          <span>资产管理员签字：____________</span>
          <span>部门负责人签字：____________</span>
        </div>
        <div class="slip-note">注：借用资产请按时归还；归还时由资产管理员验收并在本单登记。</div>
      </div>
      <el-button class="print-btn" type="primary" @click="print">打印（两联）</el-button>
    </template>
  </div>
</template>

<style scoped>
.print-page {
  min-height: 100vh;
  background: #eef1f5;
  display: flex;
  flex-direction: column;
  align-items: center;
  padding: 30px 0 60px;
  gap: 22px;
}
.slip {
  width: 680px;
  background: #fff;
  border: 1px solid #b9c4d4;
  padding: 18px 24px;
}
.slip-head { display: flex; justify-content: space-between; align-items: baseline; border-bottom: 3px double #2b4c7e; padding-bottom: 8px; }
.slip-title { font-size: 20px; font-weight: 700; letter-spacing: 6px; color: #1c2a3f; }
.slip-copy { font-size: 12px; color: #2b4c7e; border: 1px solid #2b4c7e; padding: 1px 8px; border-radius: 3px; }
.slip-no { font-size: 12px; color: #606266; margin: 8px 0; }
.slip-table { width: 100%; border-collapse: collapse; font-size: 13px; }
.slip-table th, .slip-table td { border: 1px solid #c9d2de; padding: 7px 10px; text-align: left; }
.slip-table th { background: #f2f5f9; color: #4c5a6d; font-weight: 600; width: 90px; }
.sign-row { display: flex; justify-content: space-between; margin-top: 16px; font-size: 13px; color: #303133; }
.slip-note { margin-top: 12px; font-size: 11px; color: #909399; }
.missing { color: #909399; padding-top: 100px; }

@media print {
  .print-page { background: #fff; padding: 10px 0; gap: 16px; }
  .print-btn { display: none; }
  .slip { border-width: 1px; page-break-inside: avoid; }
}
</style>
