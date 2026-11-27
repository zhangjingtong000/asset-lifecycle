<template>
  <div ref="hostRef" class="sculpt3d" />
</template>

<script setup>
/**
 * 三维资产数据雕塑：按分类的发光玻璃柱矩阵，柱高 ∝ 分类资产原值。
 * 与 gradexam 的分子球棍模型在几何、材质、视角上完全区分（不同源）。
 */
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import * as THREE from 'three'
import { OrbitControls } from 'three/examples/jsm/controls/OrbitControls.js'
import { EffectComposer } from 'three/examples/jsm/postprocessing/EffectComposer.js'
import { RenderPass } from 'three/examples/jsm/postprocessing/RenderPass.js'
import { UnrealBloomPass } from 'three/examples/jsm/postprocessing/UnrealBloomPass.js'

const props = defineProps({
  bars: { type: Array, default: () => [] },   // [{ label, value, count, color }]
  autoRotate: { type: Boolean, default: true }
})

const hostRef = ref(null)
let renderer, scene, camera, controls, composer, raf, group
const disposables = []

const MIN_H = 0.7
const MAX_H = 4.3

function buildBars(bars) {
  const g = new THREE.Group()
  const list = bars.length ? bars : [{ label: '暂无', value: 1, count: 0, color: '#5AC8FA' }]
  const max = Math.max(1, ...list.map(b => Number(b.value) || 0))
  const step = 1.52
  const total = list.length

  list.forEach((b, i) => {
    const h = MIN_H + (Number(b.value) || 0) / max * (MAX_H - MIN_H)
    const x = (i - (total - 1) / 2) * step
    const color = new THREE.Color(b.color || '#5AC8FA')

    // 柱体：半透明玻璃 + 自发光边缘
    const geo = new THREE.BoxGeometry(0.92, h, 0.92)
    disposables.push(geo)
    const mat = new THREE.MeshPhysicalMaterial({
      color, transparent: true, opacity: 0.66,
      roughness: 0.16, metalness: 0.42,
      clearcoat: 1, clearcoatRoughness: 0.12,
      emissive: color, emissiveIntensity: 0.24
    })
    disposables.push(mat)
    const col = new THREE.Mesh(geo, mat)
    col.position.set(x, h / 2, 0)
    g.add(col)

    // 柱顶发光盖
    const capGeo = new THREE.BoxGeometry(0.98, 0.07, 0.98)
    disposables.push(capGeo)
    const capMat = new THREE.MeshStandardMaterial({ color, emissive: color, emissiveIntensity: 0.42, roughness: 0.34, metalness: 0.45 })
    disposables.push(capMat)
    const cap = new THREE.Mesh(capGeo, capMat)
    cap.position.set(x, h + 0.035, 0)
    g.add(cap)

    // 底座光环
    const ringGeo = new THREE.RingGeometry(0.72, 0.9, 44)
    disposables.push(ringGeo)
    const ringMat = new THREE.MeshBasicMaterial({ color, transparent: true, opacity: 0.5, side: THREE.DoubleSide })
    disposables.push(ringMat)
    const ring = new THREE.Mesh(ringGeo, ringMat)
    ring.rotation.x = -Math.PI / 2
    ring.position.set(x, 0.012, 0)
    g.add(ring)

    // 柱顶补光（让柱体自身发光）
    const pl = new THREE.PointLight(color, 1.1, 4)
    pl.position.set(x, h + 0.35, 0)
    g.add(pl)
  })

  return g
}

function frameModel() {
  if (!camera || !controls) return
  const bars = props.bars.length || 1
  const width = bars * 1.52 + 1.5
  const vFov = camera.fov * Math.PI / 180
  const hFov = 2 * Math.atan(Math.tan(vFov / 2) * camera.aspect)
  const r = Math.max(width, MAX_H * 1.1) / 2
  const dist = (r / Math.sin(Math.min(vFov, hFov) / 2)) * 1.02
  camera.position.set(0, MAX_H * 0.66, dist)
  camera.lookAt(0, MAX_H * 0.42, 0)
  controls.target.set(0, MAX_H * 0.42, 0)
  controls.update()
}

function init() {
  const host = hostRef.value
  if (!host) return
  const w = host.clientWidth || 600
  const h = host.clientHeight || 380

  renderer = new THREE.WebGLRenderer({ antialias: true, alpha: true })
  renderer.setPixelRatio(Math.min(window.devicePixelRatio, 2))
  renderer.setSize(w, h)
  renderer.setClearColor(0x000000, 0)
  renderer.toneMapping = THREE.ACESFilmicToneMapping
  renderer.toneMappingExposure = 1.1
  host.appendChild(renderer.domElement)

  scene = new THREE.Scene()
  camera = new THREE.PerspectiveCamera(40, w / h, 0.1, 200)

  scene.add(new THREE.AmbientLight(0x3d5468, 1.9))
  scene.add(new THREE.HemisphereLight(0x9fc4e8, 0x241c10, 1.1))
  const key = new THREE.DirectionalLight(0xffe9c8, 1.9)
  key.position.set(5, 9, 6)
  scene.add(key)
  const rim = new THREE.DirectionalLight(0x74c8ff, 1.1)
  rim.position.set(-6, 4, -5)
  scene.add(rim)

  // 地台网格
  const grid = new THREE.GridHelper(24, 24, 0x2b5878, 0x14324a)
  grid.position.y = -0.005
  disposables.push(grid.material)
  scene.add(grid)

  group = buildBars(props.bars)
  scene.add(group)

  controls = new OrbitControls(camera, renderer.domElement)
  controls.enableDamping = true
  controls.dampingFactor = 0.07
  controls.enablePan = false
  controls.enableZoom = false
  controls.autoRotate = props.autoRotate
  controls.autoRotateSpeed = 0.5
  controls.minPolarAngle = Math.PI * 0.22
  controls.maxPolarAngle = Math.PI * 0.46
  const n = (props.bars || []).length
  lastCount = n
  if (n > 0) frameModel()

  composer = new EffectComposer(renderer)
  composer.setSize(w, h)
  composer.addPass(new RenderPass(scene, camera))
  const bloom = new UnrealBloomPass(new THREE.Vector2(w, h), 0.46, 0.6, 0.92)
  composer.addPass(bloom)
  disposables.push(bloom)

  const loop = () => {
    controls.update()
    composer.render()
    raf = requestAnimationFrame(loop)
  }
  loop()
  window.addEventListener('resize', onResize)
}

function onResize() {
  const host = hostRef.value
  if (!host || !renderer) return
  const w = host.clientWidth || 600
  const h = host.clientHeight || 380
  camera.aspect = w / h
  camera.updateProjectionMatrix()
  renderer.setSize(w, h)
  composer.setSize(w, h)
  frameModel()
}

let lastSig = ''
let lastCount = -1

function barsSig() {
  return JSON.stringify((props.bars || []).map(b => [b.label, b.value, b.count, b.color]))
}

function rebuild() {
  if (!scene) return
  const sig = barsSig()
  if (sig === lastSig) return   // 数据未变：完全不重建，保持相机与柱位
  lastSig = sig
  const count = (props.bars || []).length
  const needFrame = count !== lastCount && count > 0   // 仅在柱数变化时重新取景
  lastCount = count
  if (group) {
    scene.remove(group)
    group.traverse(o => {
      if (o.isMesh) {
        o.geometry?.dispose?.()
        o.material?.dispose?.()
      }
    })
  }
  group = buildBars(props.bars)
  scene.add(group)
  if (needFrame) frameModel()
}

onMounted(() => {
  lastSig = barsSig()
  init()
})

watch(() => props.bars, rebuild, { deep: true })

onBeforeUnmount(() => {
  window.removeEventListener('resize', onResize)
  if (raf) cancelAnimationFrame(raf)
  controls?.dispose()
  disposables.forEach(d => d.dispose?.())
  scene?.traverse(o => {
    if (o.isMesh) {
      o.geometry?.dispose?.()
      if (Array.isArray(o.material)) o.material.forEach(m => m.dispose?.())
      else o.material?.dispose?.()
    }
  })
  renderer?.dispose()
  renderer?.domElement?.remove()
})
</script>

<style scoped>
.sculpt3d { width: 100%; height: 100%; cursor: grab; }
.sculpt3d:active { cursor: grabbing; }
</style>
