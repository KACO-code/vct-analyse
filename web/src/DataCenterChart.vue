<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { init, use } from 'echarts/core'
import type { EChartsOption } from 'echarts'
import { BarChart, BoxplotChart, LineChart, PieChart, RadarChart, ScatterChart, ThemeRiverChart, TreemapChart } from 'echarts/charts'
import { GridComponent, RadarComponent, SingleAxisComponent, TitleComponent, TooltipComponent } from 'echarts/components'
import { CanvasRenderer } from 'echarts/renderers'

use([BarChart, BoxplotChart, LineChart, PieChart, RadarChart, ScatterChart, ThemeRiverChart, TreemapChart,
  GridComponent, RadarComponent, SingleAxisComponent, TitleComponent, TooltipComponent, CanvasRenderer])

const props = defineProps<{ option: EChartsOption; label: string }>()
const emit = defineEmits<{ drill: [id: number] }>()
const target = ref<HTMLDivElement>()
let chart: ReturnType<typeof init> | undefined
let observer: ResizeObserver | undefined

function draw() {
  if (target.value && !chart && target.value.clientWidth > 0 && target.value.clientHeight > 0) {
    chart = init(target.value)
    chart.on('click', params => {
      const id = (params.data as { drillId?: number } | undefined)?.drillId
      if (typeof id === 'number') emit('drill', id)
    })
  }
  chart?.setOption(props.option, true)
}

onMounted(() => {
  draw()
  observer = new ResizeObserver(() => chart ? chart.resize() : draw())
  if (target.value) observer.observe(target.value)
})
watch(() => props.option, draw)
onBeforeUnmount(() => {
  observer?.disconnect()
  chart?.dispose()
})
</script>

<template>
  <div ref="target" class="dc-chart" role="img" :aria-label="label"></div>
</template>
