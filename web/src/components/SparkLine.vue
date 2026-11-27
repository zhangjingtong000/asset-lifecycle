<script setup>
const props = defineProps({
  points: { type: Array, default: () => [] },   // [{i, v}]
  elapsedIndex: { type: Number, default: 0 },
  height: { type: Number, default: 26 }
})

function build(points, elapsedIndex, w, h) {
  const vs = points.map(p => Number(p.v))
  if (vs.length < 2) return null
  const max = Math.max(...vs)
  const min = Math.min(...vs)
  const span = max - min || 1
  const x = i => (i / (vs.length - 1)) * (w - 4) + 2
  const y = v => h - 3 - ((v - min) / span) * (h - 8)
  const pts = vs.map((v, i) => `${x(i)},${y(v)}`)
  const split = Math.min(Math.max(elapsedIndex, 0), vs.length - 1)
  const past = pts.slice(0, split + 1)
  const future = pts.slice(split)
  return {
    pastLine: past.join(' '),
    futureLine: future.join(' '),
    dotX: x(split), dotY: y(vs[split]),
    area: `${past.join(' ')} ${x(split)},${h - 2} ${x(0)},${h - 2}`
  }
}
</script>

<template>
  <svg
    :viewBox="`0 0 100 ${height}`"
    preserveAspectRatio="none"
    :style="{ width: '100%', height: height + 'px', display: 'block' }"
  >
    <template v-if="build(points, elapsedIndex, 100, height)">
      <polygon :points="build(points, elapsedIndex, 100, height).area" fill="rgba(31,58,97,0.10)" />
      <polyline
        :points="build(points, elapsedIndex, 100, height).pastLine"
        fill="none" stroke="var(--c-navy)" stroke-width="1.6"
        vector-effect="non-scaling-stroke"
      />
      <polyline
        :points="build(points, elapsedIndex, 100, height).futureLine"
        fill="none" stroke="var(--c-brass)" stroke-width="1.4" stroke-dasharray="3 3"
        vector-effect="non-scaling-stroke" opacity="0.85"
      />
      <circle
        :cx="build(points, elapsedIndex, 100, height).dotX"
        :cy="build(points, elapsedIndex, 100, height).dotY"
        r="2" fill="var(--c-brass)"
      />
    </template>
  </svg>
</template>
