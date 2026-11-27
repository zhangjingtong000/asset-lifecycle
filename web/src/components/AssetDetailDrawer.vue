<script setup>
import { ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import http from '../api/request'
import { listAttachments, downloadAttachment, removeAttachment } from '../api/asset'

const props = defineProps({ assetId: { type: Number, default: null } })
const visible = defineModel({ type: Boolean, default: false })

const asset = ref(null)
const timeline = ref([])
const loading = ref(false)
const attachments = ref([])

async function loadAttachments(id) {
  attachments.value = await listAttachments(id).catch(() => [])
}

async function uploadAtt(option) {
  const fd = new FormData()
  fd.append('file', option.file.raw || option.file.file || option.file)
  try {
    await http.post(`/asset/attachment/upload/${props.assetId}`, fd)
    ElMessage.success('附件已上传')
    loadAttachments(props.assetId)
  } catch (e) { /* 错误提示由拦截器统一处理 */ }
}

async function delAtt(att) {
  await removeAttachment(att.id)
  ElMessage.success('附件已删除')
  loadAttachments(props.assetId)
}

function fmtSize(n) {
  if (!n) return ''
  return n > 1024 * 1024 ? (n / 1024 / 1024).toFixed(1) + ' MB' : Math.ceil(n / 1024) + ' KB'
}

const STATUS = { '0': '在用', '1': '借出', '2': '维修中', '3': '已报废' }
const CLS_COLOR = { info: '#8d96a5', warning: '#b7791f', success: '#2f855a', danger: '#b54334' }

async function load(id) {
  loading.value = true
  try {
    const d = await http.get(`/asset/info/${id}/timeline`)
    asset.value = d.asset
    timeline.value = d.timeline
  } finally {
    loading.value = false
  }
}

watch(visible, v => { if (v && props.assetId) { load(props.assetId); loadAttachments(props.assetId) } })
</script>

<template>
  <el-drawer v-model="visible" size="460px" :with-header="false">
    <div v-if="asset" class="d360">
      <div class="d360-head">
        <div>
          <div class="eyebrow">Asset 360°</div>
          <h2 class="serif-title d360-name">{{ asset.assetName }}</h2>
          <div class="mono d360-code">{{ asset.assetCode }}</div>
        </div>
        <el-tag :type="asset.status === '0' ? 'success' : asset.status === '1' ? 'warning' : asset.status === '2' ? 'danger' : 'info'">
          {{ STATUS[asset.status] }}
        </el-tag>
      </div>

      <div class="d360-money">
        <div><span class="micro-label">原值</span><b class="mono">¥{{ asset.purchasePrice }}</b></div>
        <div><span class="micro-label">月折旧</span><b class="mono">¥{{ asset.monthlyDepre }}</b></div>
        <div><span class="micro-label">当前净值</span><b class="mono net">¥{{ asset.netValue }}</b></div>
      </div>

      <div class="d360-meta">
        <span>分类：{{ asset.category }}</span>
        <span v-if="asset.model">型号：{{ asset.model }}</span>
        <span>位置：{{ asset.location || '未登记' }}</span>
        <span>最近盘点：{{ asset.lastCheckDate || '尚未盘点' }}</span>
      </div>

      <div class="d360-tl-head">
        <span class="serif-title" style="font-size: 0.95rem">附件</span>
        <span class="micro-label">发票 / 现场照片</span>
      </div>
      <div class="att-list">
        <div v-for="att in attachments" :key="att.id" class="att-row">
          <span class="att-name clickable" @click="downloadAttachment(att)">{{ att.fileName }}</span>
          <span class="micro-label">{{ fmtSize(att.fileSize) }}</span>
          <el-button link type="danger" size="small" @click="delAtt(att)">删除</el-button>
        </div>
        <el-upload :show-file-list="false" :http-request="uploadAtt" accept=".pdf,.png,.jpg,.jpeg,.gif,.webp,.bmp,.zip">
          <el-button size="small" style="width: 100%">上传附件（≤10MB）</el-button>
        </el-upload>
      </div>

      <div class="d360-tl-head">
        <span class="serif-title" style="font-size: 0.95rem">生命周期</span>
        <span class="micro-label">{{ timeline.length }} 条记录</span>
      </div>
      <el-timeline v-loading="loading" class="d360-timeline">
        <el-timeline-item
          v-for="(t, i) in timeline"
          :key="i"
          :timestamp="t.time"
          placement="top"
          :color="CLS_COLOR[t.cls] || '#8d96a5'"
        >
          <span class="tl-type mono">{{ t.type }}</span>
          <span class="tl-text">{{ t.text }}</span>
        </el-timeline-item>
      </el-timeline>
    </div>
  </el-drawer>
</template>

<style scoped>
.d360 { padding: 4px 6px; }
.d360-head { display: flex; justify-content: space-between; align-items: flex-start; }
.d360-name { font-size: 1.2rem; margin: 6px 0 4px; }
.d360-code { color: var(--c-brass-deep); font-size: 0.75rem; letter-spacing: 0.06em; }
.d360-money {
  display: flex;
  justify-content: space-between;
  background: var(--c-paper-2);
  border: 1px solid var(--c-line);
  border-radius: var(--r-sm);
  padding: 10px 14px;
  margin: 14px 0;
}
.d360-money b { display: block; margin-top: 4px; color: var(--c-ink); }
.d360-money .net { color: var(--c-navy); }
.d360-meta { display: flex; flex-direction: column; gap: 4px; color: var(--c-text); font-size: 0.78rem; margin-bottom: 16px; }
.d360-tl-head { display: flex; align-items: baseline; gap: 8px; margin-bottom: 10px; }
.d360-timeline { padding-left: 4px; }
.tl-type {
  font-size: 0.62rem;
  border: 1px solid var(--c-line);
  border-radius: 4px;
  padding: 1px 6px;
  margin-right: 8px;
  color: var(--c-hint);
}
.tl-text { font-size: 0.8rem; color: var(--c-text); }
.att-list { margin-bottom: 16px; }
.att-row {
  display: flex; align-items: center; gap: 10px;
  padding: 7px 0;
  border-bottom: 1px dashed var(--c-line-light);
  font-size: 0.8rem;
}
.att-name { flex: 1; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; color: var(--c-navy); }
</style>
