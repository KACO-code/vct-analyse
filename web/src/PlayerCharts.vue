<script setup lang="ts">
import { onMounted, onBeforeUnmount, ref, watch } from 'vue'
import { init, use } from 'echarts/core'
import { RadarChart, ScatterChart } from 'echarts/charts'
import { GridComponent, TooltipComponent, LegendComponent } from 'echarts/components'
import { CanvasRenderer } from 'echarts/renderers'
import { axes, rankOf, valueOf, regionColors, type Performance } from './playerMetrics'
use([RadarChart, ScatterChart, GridComponent, TooltipComponent, LegendComponent, CanvasRenderer])

const props = defineProps<{ cohort: Performance[]; selected: Performance[]; mode: 'radar' | 'scatter' }>()
const emit = defineEmits<{ openPlayer: [id: number] }>()
const target = ref<HTMLDivElement>()
let chart: ReturnType<typeof init> | undefined
let observer: ResizeObserver | undefined

function color(p: Performance) { return p.regions.length === 1 ? regionColors[p.regions[0]] : '#aebfd4' }
function draw() {
  if (!chart) return
  const eligible = props.selected.filter(p => axes.every(axis => valueOf(p, axis.key) !== null))
  if (props.mode === 'radar') {
    chart.setOption({
      animation: false,
      legend: { bottom: 4, textStyle: { color: '#eef4fc' } },
      tooltip: { trigger: 'item', confine: true },
      radar: {
        indicator: axes.map(axis => ({ name: axis.label, max: 100 })),
        center: ['50%', '45%'], radius: '66%', splitNumber: 4,
        axisName: { color: '#d8eaff' }, splitLine: { lineStyle: { color: '#34445a' } },
        axisLine: { lineStyle: { color: '#34445a' } }, splitArea: { areaStyle: { color: ['#172435', '#1c2d42'] } },
      },
      series: [{
        type: 'radar',
        data: eligible.map((p, index) => ({ name: p.name,
          value: axes.map(axis => Math.round(rankOf(p, axis.key, props.cohort) || 0)),
          symbol: ['circle', 'diamond', 'rect', 'triangle'][index],
          itemStyle: { color: color(p) },
          lineStyle: { color: color(p), width: 2, type: index % 2 ? 'dashed' : 'solid' },
          areaStyle: { color: color(p), opacity: .12 } })),
      }],
    }, true)
  } else {
    const chosen = new Set(props.selected.map(p => p.id))
    const points = props.cohort.filter(p => valueOf(p, 'acs') !== null && valueOf(p, 'kd') !== null && valueOf(p, 'adr') !== null)
    chart.setOption({
      animation: false,
      textStyle: { color: '#b9cbe0' },
      grid: { top: 25, right: 22, bottom: 40, left: 54 },
      tooltip: { trigger: 'item', confine: true, formatter: '{b}' },
      xAxis: { name: 'ACS', nameLocation: 'middle', nameGap: 26, type: 'value', scale: true, splitLine: { lineStyle: { color: '#34445a' } } },
      yAxis: { name: 'K/D', type: 'value', scale: true, splitLine: { lineStyle: { color: '#34445a' } } },
      series: [{
        type: 'scatter', data: points.map(p => ({ playerId: p.id, name: p.name, value: [valueOf(p, 'acs'), valueOf(p, 'kd'), valueOf(p, 'adr')],
          symbolSize: 6 + Math.min(20, Number(valueOf(p, 'adr')) / 12),
          itemStyle: { color: color(p), opacity: chosen.size && !chosen.has(p.id) ? .23 : .85,
          borderColor: chosen.has(p.id) ? '#fff' : 'transparent', borderWidth: 2 },
          label: { show: chosen.has(p.id), position: 'top', color: '#eef4fc', formatter: '{b}' } })),
      }],
    }, true)
  }
}
onMounted(() => {
  if (!target.value) return
  chart = init(target.value)
  chart.on('click', params => {
    const data = params.data
    if (data && typeof data === 'object' && 'playerId' in data && typeof data.playerId === 'number') {
      emit('openPlayer', data.playerId)
    }
  })
  observer = new ResizeObserver(() => chart?.resize())
  observer.observe(target.value)
  draw()
})
watch(() => [props.mode, props.cohort, props.selected], draw)
onBeforeUnmount(() => { observer?.disconnect(); chart?.dispose() })
</script>
<template>
  <div>
    <div ref="target" class="player-chart" role="img" :aria-label="mode === 'radar' ? '选手赛事百分位雷达图' : 'ACS 与 K/D 散点图，点大小表示 ADR'" />
    <p v-if="mode === 'radar' && selected.some(p => axes.some(axis => valueOf(p,axis.key) === null))" class="metric-note">部分选手指标缺失，暂无法绘制完整雷达图。</p>
  </div>
</template>
