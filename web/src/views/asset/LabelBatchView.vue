<script setup>
import { ref, onMounted } from 'vue'
import { useRoute } from 'vue-router'
import QRCode from 'qrcode'
import { listAssets } from '../../api/asset'

/* G8 批量打印标签：勾选多台资产后一次出全部标签 */
const route = useRoute()
const assets = ref([])
const labels = ref([])
const missing = ref(false)

const STATUS = { '0': '在用', '1': '借出', '2': '维修中', '3': '已报废' }

onMounted(async () => {
  try {
    const ids = String(route.params.ids || '').split(',').map(Number).filter(Boolean)
    const data = await listAssets({ page: 1, size: 1000 })
    assets.value = data.records.filter(a => ids.includes(a.assetId))
    if (assets.value.length === 0) {
      missing.value = true
      return
    }
    labels.value = await Promise.all(assets.value.map(async a => ({
      ...a,
      qr: await QRCode.toDataURL(
        `${location.origin}${location.pathname}#/label/${a.assetCode}`,
        { width: 140, margin: 1 }
      )
    })))
  } catch (e) {
    missing.value = true
  }
})

function print() {
  window.print()
}
</script>

<template>
  <div class="batch-page">
    <div v-if="missing" class="missing">未找到待打印资产</div>
    <template v-else>
      <div class="batch-grid">
        <div v-for="l in labels" :key="l.assetId" class="label-card">
          <div class="brand">固定资产标签</div>
          <div class="asset-name">{{ l.assetName }}</div>
          <div class="code mono">{{ l.assetCode }}</div>
          <img v-if="l.qr" :src="l.qr" class="qr" alt="" />
          <div class="fields">
            <div><span>分类</span>{{ l.category }}</div>
            <div><span>状态</span>{{ STATUS[l.status] || l.status }}</div>
          </div>
        </div>
      </div>
      <el-button class="print-btn" type="primary" @click="print">打印（{{ labels.length }} 张）</el-button>
    </template>
  </div>
</template>

<style scoped>
.batch-page {
  min-height: 100vh;
  background: #eef1f5;
  padding: 24px 40px 60px;
}
.batch-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, 250px);
  gap: 16px;
  justify-content: center;
}
.label-card {
  background: #fff;
  border: 2px solid #2b4c7e;
  border-radius: 8px;
  padding: 14px 16px;
  text-align: center;
  page-break-inside: avoid;
}
.brand {
  background: #2b4c7e;
  color: #fff;
  margin: -14px -16px 10px;
  border-radius: 6px 6px 0 0;
  padding: 6px 0;
  font-weight: 600;
  letter-spacing: 3px;
  font-size: 13px;
}
.asset-name { font-size: 15px; font-weight: 700; color: #303133; }
.code { color: #909399; font-size: 11px; margin: 3px 0 8px; letter-spacing: 1px; }
.qr { width: 120px; height: 120px; }
.fields { text-align: left; font-size: 12px; color: #606266; border-top: 1px dashed #dcdfe6; padding-top: 6px; margin-top: 6px; }
.fields div { padding: 2px 0; }
.fields span { display: inline-block; width: 34px; color: #909399; }
.print-btn { margin: 20px auto 0; display: block; }
.missing { color: #909399; padding-top: 100px; text-align: center; }

@media print {
  .batch-page { background: #fff; padding: 10px; }
  .print-btn { display: none; }
  .label-card { border-width: 1px; }
}
</style>
