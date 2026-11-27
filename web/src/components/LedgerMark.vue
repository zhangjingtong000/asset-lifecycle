<script setup>
defineProps({ size: { type: Number, default: 38 } })
</script>

<template>
  <!-- 账本标志：黄铜书脊 + 纸页 + 藏青账线 -->
  <svg :width="size" :height="size" viewBox="0 0 48 48" aria-label="资产管理系统">
    <rect x="9" y="4" width="31" height="40" rx="5" fill="#f4f3ec" stroke="#b8933d" stroke-width="2.6" />
    <rect x="9" y="4" width="10" height="40" rx="5" fill="#b8933d" />
    <line x1="26" y1="14" x2="35" y2="14" stroke="#1f3a61" stroke-width="2.6" stroke-linecap="round" />
    <line x1="26" y1="22" x2="35" y2="22" stroke="#1f3a61" stroke-width="2.6" stroke-linecap="round" />
    <line x1="26" y1="30" x2="31" y2="30" stroke="#1f3a61" stroke-width="2.6" stroke-linecap="round" />
  </svg>
</template>
