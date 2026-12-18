<script setup lang="ts" generic="Row extends { key: string | number }">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'

const props = defineProps<{ rows: Row[]; label: string; empty: string }>()
const pageSize = 10
const pixelsPerSecond = 1000 / 35
const viewport = ref<HTMLElement>()
const list = ref<HTMLElement>()
const paused = ref(false)
const hovered = ref(false)
const focused = ref(false)
const reducedMotion = ref(false)
const hidden = ref(false)
const canRotate = computed(() => props.rows.length > pageSize)
const rotating = computed(() => canRotate.value && !paused.value && !hovered.value && !focused.value && !reducedMotion.value && !hidden.value)
let frame = 0
let lastFrame: number | undefined
let remainder = 0
let loopHeight = 0
let motion: MediaQueryList | undefined

function scrollTo(offset: number) {
  if (!viewport.value || !loopHeight) return
  viewport.value.scrollTop = ((offset % loopHeight) + loopHeight) % loopHeight
}

function move(step: number) {
  if (!viewport.value || !loopHeight) return
  const rowHeight = loopHeight / props.rows.length
  scrollTo((Math.round(viewport.value.scrollTop / rowHeight) + step) * rowHeight)
  remainder = 0
}

function tick(now: number) {
  if (viewport.value && lastFrame !== undefined) {
    remainder += Math.min(now - lastFrame, 50) * pixelsPerSecond / 1000
    const pixels = Math.floor(remainder)
    if (pixels) {
      scrollTo(viewport.value.scrollTop + pixels)
      remainder -= pixels
    }
  }
  lastFrame = now
  frame = window.requestAnimationFrame(tick)
}

function setRotating(enabled: boolean) {
  window.cancelAnimationFrame(frame)
  lastFrame = undefined
  if (enabled) frame = window.requestAnimationFrame(tick)
}

function syncMotion() { reducedMotion.value = motion?.matches ?? false }
function syncVisibility() { hidden.value = document.hidden }
function updateFocus(event: FocusEvent) {
  focused.value = event.currentTarget instanceof HTMLElement && event.relatedTarget instanceof Node
    && event.currentTarget.contains(event.relatedTarget)
}

watch(() => props.rows, () => {
  if (viewport.value) viewport.value.scrollTop = 0
  loopHeight = list.value?.offsetHeight ?? 0
  remainder = 0
}, { flush: 'post' })
onMounted(() => {
  motion = window.matchMedia('(prefers-reduced-motion: reduce)')
  syncMotion()
  syncVisibility()
  motion.addEventListener('change', syncMotion)
  document.addEventListener('visibilitychange', syncVisibility)
  loopHeight = list.value?.offsetHeight ?? 0
  watch(rotating, setRotating, { immediate: true })
})
onUnmounted(() => {
  window.cancelAnimationFrame(frame)
  motion?.removeEventListener('change', syncMotion)
  document.removeEventListener('visibilitychange', syncVisibility)
})
</script>

<template>
  <div class="overview-carousel" @mouseenter="hovered = true" @mouseleave="hovered = false"
    @focusin="focused = true" @focusout="updateFocus">
    <div ref="viewport" class="overview-carousel-window">
      <ul v-if="rows.length" ref="list" class="overview-ranks" :aria-label="label">
        <li v-for="row in rows" :key="row.key" class="overview-carousel-row">
          <slot :row="row" :clone="false" />
        </li>
      </ul>
      <p v-else class="metric-note overview-carousel-empty">{{ empty }}</p>
      <ul v-if="canRotate" class="overview-ranks" aria-hidden="true">
        <li v-for="row in rows.slice(0, pageSize)" :key="row.key" class="overview-carousel-row">
          <slot :row="row" :clone="true" />
        </li>
      </ul>
    </div>
    <div class="overview-carousel-footer">
      <span>共 {{ rows.length }} 位</span>
      <div v-if="canRotate" class="overview-carousel-controls" role="group" :aria-label="label + '滚动控制'">
        <button type="button" :aria-label="label + '向上翻一行'" @click="move(-1)">↑</button>
        <button v-if="!reducedMotion" type="button" :aria-label="label + (paused ? '恢复轮播' : '暂停轮播')" @click="paused = !paused">
          {{ paused ? '继续' : '暂停' }}
        </button>
        <button type="button" :aria-label="label + '向下翻一行'" @click="move(1)">↓</button>
      </div>
    </div>
  </div>
</template>
