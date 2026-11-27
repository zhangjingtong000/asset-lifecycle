<script setup>
import { ref, watch, onMounted } from 'vue'

const props = defineProps({
  value: { type: Number, default: 0 },
  decimals: { type: Number, default: 0 },
  duration: { type: Number, default: 550 }
})
const display = ref(0)

function format(n) {
  return n.toLocaleString('zh-CN', { minimumFractionDigits: props.decimals, maximumFractionDigits: props.decimals })
}

function animate(to) {
  const from = display.value
  const start = performance.now()
  function tick(now) {
    const t = Math.min((now - start) / props.duration, 1)
    const eased = 1 - Math.pow(1 - t, 3)
    display.value = from + (to - from) * eased
    if (t < 1) requestAnimationFrame(tick)
    else display.value = to
  }
  requestAnimationFrame(tick)
}

watch(() => props.value, v => animate(Number(v) || 0))
onMounted(() => animate(Number(props.value) || 0))
</script>

<template>
  <span>{{ format(display) }}</span>
</template>
