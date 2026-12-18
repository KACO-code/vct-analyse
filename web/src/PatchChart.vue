<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { init, use } from 'echarts/core'
import { LineChart } from 'echarts/charts'
import { GridComponent, TooltipComponent } from 'echarts/components'
import { CanvasRenderer } from 'echarts/renderers'
import type { PatchTrend } from './api'
import { patchLabel, percent } from './labels'

use([LineChart, GridComponent, TooltipComponent, CanvasRenderer])

const props = defineProps<{ values: PatchTrend[]; title: string }>()
const canvas = ref<HTMLDivElement>()
let chart: ReturnType<typeof init> | undefined
let observer: ResizeObserver | undefined

function draw() {
  chart?.setOption({
    animation: false,
    textStyle: { color: '#b9cbe0' },
    grid: { top: 20, right: 14, bottom: 15, left: 12, containLabel: true },
    tooltip: { trigger: 'axis', valueFormatter: (value: unknown) => Number(value).toFixed(1) + '%' },
    xAxis: { type: 'category', data: props.values.map(item => patchLabel(item.patch)), axisLabel: { color: '#b9cbe0' } },
    yAxis: { type: 'value', min: 0, max: 100, interval: 25, axisLabel: { color: '#b9cbe0', formatter: '{value}%' }, splitLine: { lineStyle: { color: '#34445a' } } },
    series: [{ type: 'line', name: '登场率', data: props.values.map(item => 100 * item.picks / item.samples),
      symbol: 'circle', symbolSize: 7, itemStyle: { color: '#9acbff' }, lineStyle: { width: 2 } }],
  })
}

onMounted(() => {
  if (!canvas.value) return
  chart = init(canvas.value)
  observer = new ResizeObserver(() => chart?.resize())
  observer.observe(canvas.value)
  draw()
})
watch(() => props.values, draw)
onBeforeUnmount(() => { observer?.disconnect(); chart?.dispose() })
</script>

<template>
  <div ref="canvas" class="patch-chart" role="img" :aria-label="title + '版本登场率趋势'" />
  <details class="trend-data">
    <summary>查看逐版本数据</summary>
    <div class="table-wrap"><table class="data-table">
      <thead><tr><th scope="col">版本</th><th scope="col">登场次数 / 完整阵容</th><th scope="col">登场率</th></tr></thead>
      <tbody><tr v-for="item in values" :key="item.patch">
        <th scope="row">{{ patchLabel(item.patch) }}</th><td>{{ item.picks }}/{{ item.samples }}</td><td>{{ percent(item.picks, item.samples) }}</td>
      </tr></tbody>
    </table></div>
  </details>
</template>
