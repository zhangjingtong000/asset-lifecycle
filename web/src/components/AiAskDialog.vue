<script setup>
import { ref, computed } from 'vue'
import { Promotion } from '@element-plus/icons-vue'
import { aiAsk } from '../api/asset'
import StatusTag from './StatusTag.vue'

/* 防御性 AI 层：自然语言查资产。结果与台账列表同构，source 徽标标明数据来源通道 */
const props = defineProps({ modelValue: Boolean })
const emit = defineEmits(['update:modelValue'])

const visible = computed({
  get: () => props.modelValue,
  set: v => emit('update:modelValue', v)
})

const question = ref('')
const loading = ref(false)
const asked = ref(false)
const result = ref(null)

const SOURCE_BADGE = {
  ai: { text: '智能解析', type: 'success' },
  cache: { text: '缓存回放', type: 'info' },
  keyword: { text: '关键词匹配', type: 'warning' }
}
const STATUS = {
  '0': { text: '在用', color: '#2f855a' },
  '1': { text: '借出', color: '#b7791f' },
  '2': { text: '维修中', color: '#b54334' },
  '3': { text: '已报废', color: '#8d96a5' }
}

const badge = computed(() => SOURCE_BADGE[result.value?.source] || null)
const money = v => '¥' + Number(v || 0).toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })

async function ask() {
  const q = question.value.trim()
  if (!q || loading.value) return
  loading.value = true
  try {
    result.value = await aiAsk(q)
    asked.value = true
  } finally {
    loading.value = false
  }
}

function statusOf(row) {
  return STATUS[row.status] || { text: row.status || '未知', color: '#8d96a5' }
}
</script>

<template>
  <el-dialog v-model="visible" title="智能查询" width="680px" class="ai-ask-dialog" @open="asked = false">
    <div class="ai-intro">
      用一句话描述你想查的资产，例如「维修中的设备有哪些？」「系统里一共有多少台资产？」
    </div>
    <div class="ai-bar">
      <el-input
        v-model="question"
        placeholder="例如：维修中的设备有哪些？"
        clearable
        maxlength="200"
        @keyup.enter="ask"
      />
      <el-button type="primary" :loading="loading" :disabled="!question.trim()" @click="ask">
        <el-icon v-if="!loading" style="margin-right: 4px"><Promotion /></el-icon>发送
      </el-button>
    </div>

    <div v-if="loading" v-loading="loading" class="ai-loading">正在解析意图并查询台账…</div>

    <template v-else-if="result">
      <div class="ai-summary">
        <el-tag :type="badge?.type" size="small" class="ai-badge" effect="dark">{{ badge?.text }}</el-tag>
        <span>{{ result.summary }}</span>
      </div>

      <!-- 统计形态：概览数字 + 状态/分类分布 -->
      <template v-if="result.intent === 'stats'">
        <div class="ai-stats">
          <div class="ai-stat">
            <div class="v serif-title">{{ result.total }}</div>
            <div class="k">资产总数</div>
          </div>
          <div class="ai-stat">
            <div class="v serif-title">{{ money(result.stats?.totalValue) }}</div>
            <div class="k">原值合计</div>
          </div>
          <div class="ai-stat" v-for="s in result.stats?.statusDist || []" :key="s.k">
            <div class="v serif-title">{{ s.v }}</div>
            <div class="k">{{ s.text }}</div>
          </div>
        </div>
        <div class="ai-dist">
          <span class="dist-label">分类分布：</span>
          <el-tag
            v-for="c in result.stats?.categoryDist || []"
            :key="c.k"
            size="small"
            type="info"
            effect="plain"
          >{{ c.k }} · {{ c.v }}</el-tag>
        </div>
      </template>

      <!-- 列表形态：复用台账列表同构字段 -->
      <template v-else>
        <el-table :data="result.rows" size="small" max-height="360" empty-text="没有符合条件的资产">
          <el-table-column prop="assetCode" label="资产编号" width="130" />
          <el-table-column prop="assetName" label="资产名称" min-width="150" show-overflow-tooltip />
          <el-table-column prop="category" label="分类" width="100" />
          <el-table-column label="净值" width="110" align="right">
            <template #default="{ row }">{{ money(row.netValue) }}</template>
          </el-table-column>
          <el-table-column label="状态" width="90">
            <template #default="{ row }">
              <StatusTag :label="statusOf(row).text" :color="statusOf(row).color" />
            </template>
          </el-table-column>
          <el-table-column prop="location" label="存放位置" min-width="110" show-overflow-tooltip />
        </el-table>
      </template>
    </template>

    <el-empty v-else-if="asked" description="未取得结果，请换个问法" />
  </el-dialog>
</template>

<style scoped>
.ai-intro {
  font-size: 0.78rem;
  color: var(--c-hint);
  margin-bottom: 10px;
}
.ai-bar { display: flex; gap: 10px; }
.ai-bar .el-input { flex: 1; }
.ai-loading {
  height: 120px;
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--c-hint);
  font-size: 0.8rem;
}
.ai-summary {
  display: flex;
  align-items: center;
  gap: 8px;
  margin: 14px 0 10px;
  font-size: 0.88rem;
  color: var(--c-text);
}
.ai-badge { flex-shrink: 0; }
.ai-stats {
  display: flex;
  gap: 12px;
  flex-wrap: wrap;
  margin-bottom: 10px;
}
.ai-stat {
  border: 1px solid var(--c-line);
  border-radius: 10px;
  padding: 10px 16px;
  min-width: 96px;
  text-align: center;
  background: var(--c-card);
}
.ai-stat .v { font-size: 1.05rem; color: var(--c-navy); }
.ai-stat .k { font-size: 0.7rem; color: var(--c-hint); margin-top: 2px; }
.ai-dist { display: flex; align-items: center; gap: 6px; flex-wrap: wrap; }
.dist-label { font-size: 0.78rem; color: var(--c-hint); }
</style>
