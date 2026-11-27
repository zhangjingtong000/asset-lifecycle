<script setup>
const props = defineProps({ label: String, color: { type: String, default: '#8d96a5' } })
</script>

<template>
  <span class="status-tag">
    <span class="dot" :style="{ background: color }"></span>{{ label }}
  </span>
</template>

<style scoped>
.status-tag {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 0.75rem;
  color: var(--c-text);
}
.dot { width: 7px; height: 7px; border-radius: 50%; flex-shrink: 0; }
</style>
