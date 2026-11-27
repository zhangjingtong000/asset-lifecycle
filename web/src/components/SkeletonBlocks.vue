<script setup>
defineProps({
  type: { type: String, default: 'chart' }, // chart | cards | table
  rows: { type: Number, default: 5 }
})
</script>

<template>
  <div v-if="type === 'chart'" class="skl chart-skl">
    <div class="skl-line w40"></div>
    <div class="skl-fill"></div>
  </div>
  <div v-else-if="type === 'table'" class="skl table-skl">
    <div v-for="i in rows" :key="i" class="skl-line" :style="{ width: 88 - (i % 3) * 9 + '%', animationDelay: i * 80 + 'ms' }"></div>
  </div>
  <div v-else class="skl cards-skl">
    <div v-for="i in 3" :key="i" class="skl-block" :style="{ animationDelay: i * 80 + 'ms' }"></div>
  </div>
</template>

<style scoped>
.skl-line {
  height: 14px;
  border-radius: 4px;
  background: linear-gradient(90deg, var(--c-line-light) 25%, var(--c-paper-2) 50%, var(--c-line-light) 75%);
  background-size: 200% 100%;
  animation: skl 1.2s ease-in-out infinite;
  margin-bottom: 10px;
}
.skl-fill { height: 78%; border-radius: 6px; background: linear-gradient(90deg, var(--c-line-light) 25%, var(--c-paper-2) 50%, var(--c-line-light) 75%); background-size: 200% 100%; animation: skl 1.2s ease-in-out infinite; }
.skl-block {
  flex: 1;
  height: 200px;
  border-radius: 8px;
  background: linear-gradient(90deg, var(--c-line-light) 25%, var(--c-paper-2) 50%, var(--c-line-light) 75%);
  background-size: 200% 100%;
  animation: skl 1.2s ease-in-out infinite;
}
.cards-skl { display: flex; gap: 14px; }
.chart-skl { height: 280px; }
@keyframes skl { 0% { background-position: 200% 0; } 100% { background-position: -200% 0; } }
</style>
