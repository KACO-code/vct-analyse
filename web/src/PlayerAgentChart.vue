<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { init, use } from 'echarts/core'
import { PieChart } from 'echarts/charts'
import { TooltipComponent } from 'echarts/components'
import { CanvasRenderer } from 'echarts/renderers'
import { agentLabel, percent } from './labels'
import MediaImage from './MediaImage.vue'

use([PieChart, TooltipComponent, CanvasRenderer])

const props = defineProps<{ agents: { agent: string; maps: number }[] }>()
const colors = ['#68caff', '#efa957', '#87dfb8', '#c4a0fc', '#f1859e', '#e1cf76', '#83a1ff', '#5ad9d8']
const entries = computed(() => props.agents.map((item, index) => ({
  ...item,
  name: agentLabel(item.agent),
  color: colors[index % colors.length],
})))
const total = computed(() => entries.value.reduce((sum, item) => sum + item.maps, 0))
const target = ref<HTMLDivElement>()
let chart: ReturnType<typeof init> | undefined
let observer: ResizeObserver | undefined

function draw() {
  chart?.setOption({
    animation: false,
    tooltip: {
      trigger: 'item', renderMode: 'richText', confine: true, formatter: '{b}\n{c} 张地图',
    },
    series: [{
      type: 'pie',
      radius: ['58%', '94%'],
      stillShowZeroSum: false,
      label: { show: false },
      emphasis: { scaleSize: 3 },
      itemStyle: { borderColor: '#101927', borderWidth: 2 },
      data: entries.value.map(item => ({
        name: item.name, value: item.maps, itemStyle: { color: item.color },
      })),
    }],
  }, true)
}

onMounted(() => {
  if (!target.value) return
  chart = init(target.value)
  observer = new ResizeObserver(() => chart?.resize())
  observer.observe(target.value)
  draw()
})
watch(entries, draw)
onBeforeUnmount(() => {
  observer?.disconnect()
  chart?.dispose()
})
</script>

<template>
  <div class="agent-distribution">
    <div class="agent-donut" aria-hidden="true">
      <div ref="target" class="agent-donut-chart" />
      <div class="agent-donut-total"><strong>{{ total }}</strong><span>张地图</span></div>
    </div>
    <ul class="agent-distribution-legend" aria-label="特工出场地图数与占比">
      <li v-for="item in entries" :key="item.agent">
        <span class="agent-swatch" :style="{ backgroundColor: item.color }" aria-hidden="true"></span>
        <MediaImage group="agents" :media-key="item.agent" fallback="?" />
        <strong>{{ item.name }}</strong>
        <span class="agent-maps">{{ item.maps }} 张</span>
        <span class="agent-share">{{ percent(item.maps, total) }}</span>
      </li>
    </ul>
  </div>
</template>

<style scoped>
.agent-distribution { display: flex; align-items: center; flex-wrap: wrap; justify-content: center; gap: 10px 14px; }
.agent-donut { position: relative; flex: 0 0 116px; }
.agent-donut-chart { width: 116px; height: 116px; }
.agent-donut-total { position: absolute; inset: 0; display: flex; flex-direction: column; align-items: center; justify-content: center; pointer-events: none; }
.agent-donut-total strong { font-size: 1.25rem; line-height: 1.15; }
.agent-donut-total span { color: var(--muted); font-size: .72rem; }
.agent-distribution-legend { flex: 1 1 145px; min-width: 0; list-style: none; margin: 0; padding: 0; }
.agent-distribution-legend li { display: grid; grid-template-columns: 6px 22px minmax(0, 1fr) max-content minmax(35px, max-content); align-items: center; gap: 6px; min-height: 34px; border-bottom: 1px solid var(--line); font-size: .84rem; }
.agent-distribution-legend li:last-child { border-bottom: 0; }
.agent-distribution-legend .media-image { width: 22px; height: 22px; }
.agent-distribution-legend strong { overflow-wrap: anywhere; }
.agent-swatch { width: 6px; height: 6px; border-radius: 50%; }
.agent-maps { color: var(--muted); }
.agent-share { text-align: right; font-variant-numeric: tabular-nums; }
</style>
