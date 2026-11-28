<script setup>
import { ref, onMounted } from 'vue'
import { useRoute } from 'vue-router'
import QRCode from 'qrcode'
import http from '../../api/request'

const route = useRoute()
const asset = ref(null)
const missing = ref(false)
const qrUrl = ref('')

const STATUS = { '0': '在用', '1': '借出', '2': '维修中', '3': '已报废' }

onMounted(async () => {
  const code = route.params.assetCode
  try {
    asset.value = await http.get(`/asset/info/code/${code}`)
    const scanUrl = `${location.origin}${location.pathname}#/label/${code}`
    qrUrl.value = await QRCode.toDataURL(scanUrl, { width: 180, margin: 1 })
  } catch (e) {
    missing.value = true
  }
})

function print() {
  window.print()
}
</script>

<template>
  <div class="label-page">
    <div v-if="missing" class="missing">资产不存在或编号有误</div>
    <div v-else-if="asset" class="label-card">
      <div class="brand">固定资产标签</div>
      <div class="asset-name">{{ asset.assetName }}</div>
      <div class="code">{{ asset.assetCode }}</div>
      <img v-if="qrUrl" :src="qrUrl" class="qr" alt="资产二维码" />
      <div class="scan-tip">扫码查看资产信息</div>
      <div class="fields">
        <div><span>分类</span>{{ asset.category }}</div>
        <div><span>状态</span>{{ STATUS[asset.status] || asset.status }}</div>
        <div v-if="asset.location"><span>位置</span>{{ asset.location }}</div>
        <div v-if="asset.custodianName"><span>保管人</span>{{ asset.custodianName }}</div>
      </div>
      <div class="foot">固定资产全生命周期管理系统</div>
    </div>

    <el-button v-if="asset" class="print-btn" type="primary" @click="print">打印标签</el-button>
  </div>
</template>

<style scoped>
.label-page {
  min-height: 100vh;
  background: #eef1f5;
  display: flex;
  flex-direction: column;
  align-items: center;
  padding-top: 40px;
}
.label-card {
  width: 320px;
  background: #fff;
  border: 2px solid #2b4c7e;
  border-radius: 10px;
  padding: 20px 22px;
  text-align: center;
}
.brand {
  background: #2b4c7e;
  color: #fff;
  margin: -20px -22px 14px;
  border-radius: 8px 8px 0 0;
  padding: 8px 0;
  font-weight: 600;
  letter-spacing: 4px;
}
.asset-name { font-size: 18px; font-weight: 700; color: #303133; }
.code { color: #909399; font-size: 13px; margin: 4px 0 12px; letter-spacing: 1px; }
.qr { width: 170px; height: 170px; }
.scan-tip { color: #909399; font-size: 12px; margin-bottom: 12px; }
.fields { text-align: left; font-size: 13px; color: #606266; border-top: 1px dashed #dcdfe6; padding-top: 10px; }
.fields div { padding: 3px 0; }
.fields span { display: inline-block; width: 40px; color: #909399; }
.foot { margin-top: 12px; color: #c0c4cc; font-size: 11px; }
.print-btn { margin-top: 24px; }
.missing { color: #909399; padding-top: 100px; }

@media print {
  .label-page { background: #fff; padding-top: 20px; }
  .print-btn { display: none; }
  .label-card { border-width: 1px; }
}
</style>
