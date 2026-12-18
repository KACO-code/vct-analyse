<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ArrowUpRight, Crosshair, Flag, Layers3, Maximize, Minimize, RotateCcw, Scan, Users, X } from '@lucide/vue'
import { apiQuery, fetchJson, useResource, type EventRow } from './api'
import { mapLabel, agentLabel, queryValue, regions } from './labels'
import { axes, valueOf, displayValue, type Performance } from './playerMetrics'
import { agents, agentTones, cadence, count, economy, hours, hourLabel, radar, regionKeys, regionTones, rounds, scale, scores, teams, veto, vetoLegend, type DataCenter } from './dataCenterCharts'
import DataCenterChart from './DataCenterChart.vue'
import MediaImage from './MediaImage.vue'
import './data-center.css'

const route = useRoute()
const router = useRouter()
const seasons = ['2026', '2025', '2024']
const season = computed(() => seasons.find(year => year === queryValue(route.query.season)) || '')
const region = computed(() => regionKeys.find(key => key === queryValue(route.query.region)) || '')
const requestedEvent = computed(() => /^\d{1,12}$/.test(queryValue(route.query.eventId) ?? '') ? Number(route.query.eventId) : 0)
const { data: eventList, error: eventError, retry: retryEvents } = useResource([season, region], signal =>
  fetchJson<EventRow[]>(apiQuery('events', { season: season.value, region: region.value }), signal))
const selectedEvent = computed(() => eventList.value?.find(event => event.id === requestedEvent.value))
const { data, loading, error, retry } = useResource([season, region, requestedEvent], signal =>
  fetchJson<DataCenter>(apiQuery('data-center', { season: season.value, region: region.value, eventId: requestedEvent.value || undefined }), signal))
const scopeTitle = computed(() => selectedEvent.value?.displayName ||
  [season.value ? season.value + ' 赛季' : '全部赛季', region.value ? regions[region.value].name : '全部赛区'].join(' / '))
const published = computed(() => data.value?.snapshot.publishedAtUtc ? new Intl.DateTimeFormat('zh-CN', {
  timeZone: 'Asia/Shanghai', year: 'numeric', month: '2-digit', day: '2-digit',
}).format(new Date(data.value.snapshot.publishedAtUtc)) : '')
const filtersActive = computed(() => !!(season.value || region.value || requestedEvent.value))
const changeFilter = (key: 'season' | 'region' | 'eventId', value: string) => {
  void router.replace({ query: { ...route.query, eventId: undefined, [key]: value || undefined } })
}
const selectValue = (event: Event) => (event.target as HTMLSelectElement).value
const reset = () => { void router.replace({ query: {} }) }

const scoreFormat = ref<'BO3' | 'BO5'>('BO3')
const economyMap = ref('')
const economyMaps = computed(() => [...new Set(data.value?.economy.map(row => row.map))].sort())
watch([season, region, requestedEvent], () => { economyMap.value = '' })
const scoreFormats = ['BO3', 'BO5'] as const
const countSeries = computed(() => data.value?.matches.reduce((sum, row) => sum + row.count, 0) ?? 0)
const mapCount = computed(() => data.value?.events.reduce((sum, event) => sum + event.maps, 0) ?? 0)
const totals = computed(() => [
  { title: '覆盖赛事', value: data.value?.events.length, unit: '项', icon: Flag },
  { title: '已完成系列赛', value: data.value ? countSeries.value : undefined, unit: '场', icon: Crosshair },
  { title: '已打地图', value: data.value ? mapCount.value : undefined, unit: '张', icon: Layers3 },
  { title: '参赛选手', value: data.value?.players, unit: '人', icon: Users },
])

const radarOverride = ref(0)
watch([season, region, requestedEvent], () => { radarOverride.value = 0 })
const radarEvent = computed(() => {
  const events = eventList.value ?? []
  if (requestedEvent.value) return selectedEvent.value?.id ?? 0
  return (events.some(event => event.id === radarOverride.value) ? radarOverride.value : events[0]?.id) ?? 0
})
const { data: cohort, loading: radarLoading, error: radarError, retry: retryRadar } = useResource(radarEvent, signal => radarEvent.value
  ? fetchJson<Performance[]>(apiQuery('players/compare', { eventId: radarEvent.value }), signal) : Promise.resolve([]))
const candidates = computed(() => (cohort.value ?? [])
  .filter(player => axes.every(axis => valueOf(player, axis.key) !== null))
  .sort((a, b) => b.rounds - a.rounds || a.name.localeCompare(b.name)))
const playerA = ref(0)
const playerB = ref(0)
watch(candidates, players => {
  playerA.value = players[0]?.id ?? 0
  playerB.value = players[1]?.id ?? 0
}, { immediate: true })
const pickedPlayers = computed(() => [playerA.value, playerB.value].flatMap(id => {
  const player = candidates.value.find(candidate => candidate.id === id)
  return player ? [player] : []
}))

const cadenceData = computed(() => data.value && cadence(data.value))
const scoreData = computed(() => data.value && scores(data.value, scoreFormat.value))
const agentData = computed(() => data.value && agents(data.value))
const economyData = computed(() => data.value && economy(data.value, economyMap.value))
const hourData = computed(() => data.value && hours(data.value))
const options = {
  cadence: computed(() => cadenceData.value?.option),
  scale: computed(() => data.value && scale(data.value)),
  scores: computed(() => scoreData.value?.option),
  veto: computed(() => data.value && veto(data.value)),
  agents: computed(() => agentData.value?.option),
  economy: computed(() => economyData.value?.option),
  rounds: computed(() => data.value && rounds(data.value)),
  hours: computed(() => hourData.value?.option),
  teams: computed(() => data.value && teams(data.value)),
  radar: computed(() => radar(cohort.value ?? [], pickedPlayers.value)),
}
type ChartId = keyof typeof options
type Panel = { id: ChartId; title: string; note: string }
const groups: { title: string; key: string; panels: Panel[] }[] = [
  { title: '赛事全景', key: 'events', panels: [
    { id: 'scale', title: '赛事规模', note: '每块面积代表已打地图数。点击赛事查看详情。' },
    { id: 'cadence', title: '赛事节奏', note: '按赛区统计每月已完成的系列赛场数。' },
    { id: 'scores', title: '系列赛比分构成', note: '按赛制统计符合完赛比分的系列赛。' },
  ] },
  { title: '地图与特工', key: 'maps', panels: [
    { id: 'veto', title: '地图选禁偏好', note: '同一地图的选用、禁用与剩余次数。' },
    { id: 'agents', title: '特工登场变化', note: '登场次数前六。登场率以当月完整的五人单图阵容为分母。' },
  ] },
  { title: '回合与赛程', key: 'rounds', panels: [
    { id: 'economy', title: '装备差与回合胜率', note: '按双方装备价值差分档，统计高装备方的回合胜率。' },
    { id: 'rounds', title: '地图回合数分布', note: '箱体表示中间 50%，粉色圆点表示 1.5 倍四分位距规则下的离群值。' },
    { id: 'hours', title: '几点开赛最集中', note: '按北京时间的开赛小时统计已完成系列赛。' },
  ] },
  { title: '战队与选手', key: 'performance', panels: [
    { id: 'teams', title: '战队系列赛与地图表现', note: '横轴是系列赛胜率，纵轴是地图胜率，气泡面积代表地图场数。' },
    { id: 'radar', title: '同赛事选手能力对比', note: '各指标使用同赛事有效样本的百分位，并列取平均名次。' },
  ] },
]
const legends = computed<Partial<Record<ChartId, { key: string | number; label: string; color: string; group?: 'agents' | 'teams'; value?: string }[]>>>(() => ({
  cadence: cadenceData.value?.keys.map(key => ({ key, label: regions[key].name, color: regionTones[key] })),
  scores: scoreData.value?.items.map(item => ({ key: item.name, label: item.name, color: item.color, value: count(item.value) + ' 场' })),
  agents: agentData.value?.top.map((key, i) => ({ key, label: agentLabel(key), color: agentTones[i], group: 'agents' })),
  veto: vetoLegend,
  radar: pickedPlayers.value.map((player, i) => ({ key: player.id, label: player.name, color: i === 0 ? '#54dcbf' : '#ff8293' })),
}))
const drillEvent = ref(0)
const drillTeam = ref(0)
watch(data, () => { drillEvent.value = 0; drillTeam.value = 0 })
const teamChoices = computed(() => [...(data.value?.teams ?? [])].sort((a, b) => a.name.localeCompare(b.name)))
const asRoute = (chart: 'scale' | 'teams', id: number) => chart === 'scale'
  ? { name: 'event', params: { eventId: id } } : { name: 'team', params: { teamId: id } }
function drill(chart: ChartId, id: number) {
  if (chart === 'scale' || chart === 'teams') void router.push(asRoute(chart, id))
}

const surface = ref<HTMLElement>()
const dialog = ref<HTMLDialogElement>()
const focused = ref<Panel>()
const nativeFull = ref(false)
const theater = ref(false)
const isFullscreen = computed(() => nativeFull.value || theater.value)
const onFullscreen = () => { nativeFull.value = document.fullscreenElement === surface.value }
function onEscape(event: KeyboardEvent) {
  if (event.key === 'Escape' && theater.value && !dialog.value?.open && !event.defaultPrevented) theater.value = false
}
onMounted(() => {
  document.addEventListener('fullscreenchange', onFullscreen)
  window.addEventListener('keydown', onEscape)
})
onBeforeUnmount(() => {
  document.removeEventListener('fullscreenchange', onFullscreen)
  window.removeEventListener('keydown', onEscape)
})
async function toggleFullscreen() {
  if (nativeFull.value) {
    await document.exitFullscreen()
  } else if (theater.value) {
    theater.value = false
  } else {
    try {
      if (!surface.value?.requestFullscreen) throw new Error()
      await surface.value.requestFullscreen()
    } catch {
      theater.value = true
    }
  }
}
function expand(panel: Panel) {
  focused.value = panel
  dialog.value?.showModal()
}
function closeChart() {
  dialog.value?.close()
}
</script>

<template>
  <main ref="surface" class="dc-board" :class="{ 'dc-theater': theater }">
    <div class="dc-inner">
      <header class="dc-masthead">
        <div class="dc-masthead-copy">
          <div class="dc-brandline"><img src="/vct-mark.png" alt="" width="24" height="24" /> VCT 数据中心</div>
          <h1>赛事分析大屏</h1>
          <p>2024–2026 赛季 · 从赛程与地图到战队表现</p>
        </div>
        <div class="dc-masthead-tools">
          <span v-if="published" class="dc-snapshot"><i></i> 数据快照 {{ published }}</span>
          <button type="button" class="dc-fullscreen" :aria-pressed="isFullscreen" @click="toggleFullscreen">
            <Minimize v-if="isFullscreen" :size="17" aria-hidden="true" />
            <Maximize v-else :size="17" aria-hidden="true" />
            {{ isFullscreen ? '退出全屏' : '全屏展示' }}
          </button>
        </div>
      </header>

      <section class="dc-filters" aria-label="大屏筛选">
        <span class="dc-filter-title"><span aria-hidden="true"></span> 分析范围</span>
        <label>赛季<select :value="season" @change="changeFilter('season', selectValue($event))">
          <option value="">全部赛季</option>
          <option v-for="year in seasons" :key="year" :value="year">{{ year }} 赛季</option>
        </select></label>
        <label>赛区<select :value="region" @change="changeFilter('region', selectValue($event))">
          <option value="">全部赛区</option>
          <option v-for="key in regionKeys" :key="key" :value="key">{{ regions[key].name }}</option>
        </select></label>
        <label class="dc-event-filter">赛事<select :value="requestedEvent || ''" :disabled="!eventList?.length" @change="changeFilter('eventId', selectValue($event))">
          <option value="">全部赛事</option>
          <option v-if="requestedEvent && !selectedEvent" :value="requestedEvent">赛事 #{{ requestedEvent }}</option>
          <option v-for="event in eventList" :key="event.id" :value="event.id">{{ event.displayName }}</option>
        </select></label>
        <button v-if="filtersActive" type="button" class="dc-quiet-button" @click="reset">
          <RotateCcw :size="14" aria-hidden="true" /> 重置
        </button>
        <button v-if="eventError" type="button" class="dc-quiet-button" @click="retryEvents">重试读取赛事</button>
      </section>

      <dl class="dc-kpis" aria-label="覆盖统计">
        <div v-for="tile in totals" :key="tile.title" class="dc-kpi">
          <span class="dc-kpi-icon" aria-hidden="true"><component :is="tile.icon" :size="22" :stroke-width="1.6" /></span>
          <dt>{{ tile.title }}</dt>
          <dd>{{ tile.value === undefined ? '—' : count(tile.value) }} <small>{{ tile.unit }}</small></dd>
        </div>
      </dl>

      <div class="dc-content" :aria-busy="loading">
        <div v-if="loading" class="dc-page-status" role="status">正在汇总{{ scopeTitle }}的数据…</div>
        <div v-else-if="error" class="dc-page-status" role="alert">
          数据大屏读取失败。 <button class="dc-quiet-button" type="button" @click="retry">重试</button>
        </div>
        <div v-else-if="!data?.events.length" class="dc-page-status" role="status">
          当前筛选范围没有赛事。 <button v-if="filtersActive" class="dc-quiet-button" type="button" @click="reset">重置筛选</button>
        </div>

        <section v-for="group in data?.events.length ? groups : []" :key="group.key" class="dc-section" :aria-labelledby="'dc-section-' + group.key">
          <div class="dc-section-heading">
            <h2 :id="'dc-section-' + group.key">{{ group.title }}</h2>
            <span v-if="group.key === 'events'">{{ scopeTitle }}</span>
          </div>
          <div class="dc-grid" :class="'dc-grid-' + group.key">
            <article v-for="panel in group.panels" :key="panel.id" class="dc-panel" :class="'dc-panel-' + panel.id">
              <header class="dc-panel-head">
                <div>
                  <h3 :id="'dc-title-' + panel.id">{{ panel.title }}</h3>
                  <p>{{ panel.note }}</p>
                </div>
                <button type="button" class="dc-icon-button" :disabled="!options[panel.id].value"
                  :aria-label="'放大' + panel.title" :title="'放大' + panel.title" @click="expand(panel)">
                  <Scan :size="17" aria-hidden="true" />
                </button>
              </header>
              <div v-if="panel.id === 'scores'" class="dc-switch" role="group" aria-label="系列赛赛制">
                <button v-for="format in scoreFormats" :key="format" type="button"
                  :aria-pressed="scoreFormat === format" @click="scoreFormat = format">{{ format }}</button>
              </div>
              <div v-else-if="panel.id === 'economy'" class="dc-chart-controls">
                <label>地图<select v-model="economyMap">
                  <option value="">全部地图</option>
                  <option v-for="map in economyMaps" :key="map" :value="map">{{ mapLabel(map) }}</option>
                </select></label>
                <MediaImage v-if="economyMap" :key="economyMap" group="maps" :media-key="economyMap" class="dc-map-cover" />
              </div>
              <div v-else-if="panel.id === 'radar'" class="dc-chart-controls dc-radar-controls">
                <label v-if="!requestedEvent" class="dc-radar-event">对比赛事
                  <select :value="radarEvent" @change="radarOverride = Number(selectValue($event))">
                    <option v-for="event in eventList" :key="event.id" :value="event.id">{{ event.displayName }}</option>
                  </select>
                </label>
                <label>选手 A
                  <select v-model="playerA" :disabled="candidates.length < 2">
                    <option v-if="!candidates.length" :value="0">—</option>
                    <option v-for="player in candidates" :key="player.id" :value="player.id" :disabled="player.id === playerB">{{ player.name }}</option>
                  </select>
                </label>
                <label>选手 B
                  <select v-model="playerB" :disabled="candidates.length < 2">
                    <option v-if="!candidates.length" :value="0">—</option>
                    <option v-for="player in candidates" :key="player.id" :value="player.id" :disabled="player.id === playerA">{{ player.name }}</option>
                  </select>
                </label>
              </div>

              <div v-if="legends[panel.id]?.length" class="dc-legend" :class="'dc-legend-' + panel.id" aria-label="图例">
                <span v-for="item in legends[panel.id]" :key="item.key">
                  <i :style="{ background: item.color }" aria-hidden="true"></i>
                  <MediaImage v-if="item.group" :group="item.group" :media-key="item.key" class="dc-legend-media" />
                  {{ item.label }}<small v-if="item.value">{{ item.value }}</small>
                </span>
              </div>
              <div v-if="panel.id === 'radar' && radarLoading" class="dc-empty" role="status">正在读取该赛事的选手表现…</div>
              <div v-else-if="panel.id === 'radar' && radarError" class="dc-empty" role="alert">
                选手表现读取失败。 <button class="dc-quiet-button" type="button" @click="retryRadar">重试</button>
              </div>
              <DataCenterChart v-else-if="options[panel.id].value" :option="options[panel.id].value!" :label="panel.title"
                @drill="drill(panel.id, $event)" />
              <div v-else class="dc-empty" role="status">
                {{ panel.id === 'radar' ? '该赛事中具有完整指标的选手不足两位。'
                  : panel.id === 'scores' ? '当前范围没有 ' + scoreFormat + ' 的完赛比分。' : '当前范围暂无可绘制的数据。' }}
              </div>

              <div v-if="panel.id === 'scale' && options.scale.value" class="dc-panel-foot dc-drill">
                <select v-model="drillEvent" aria-label="查看赛事详情">
                  <option :value="0">选择赛事</option>
                  <option v-for="event in data?.events" :key="event.id" :value="event.id">{{ event.displayName }}</option>
                </select>
                <RouterLink v-if="drillEvent" :to="asRoute('scale', drillEvent)">赛事详情 <ArrowUpRight :size="14" aria-hidden="true" /></RouterLink>
              </div>
              <div v-else-if="panel.id === 'teams' && options.teams.value" class="dc-panel-foot dc-drill">
                <span>{{ count(teamChoices.length) }} 支战队</span>
                <MediaImage v-if="drillTeam" group="teams" :media-key="drillTeam" class="dc-team-media" />
                <select v-model="drillTeam" aria-label="查看战队详情">
                  <option :value="0">选择战队</option>
                  <option v-for="team in teamChoices" :key="team.id" :value="team.id">{{ team.name }}</option>
                </select>
                <RouterLink v-if="drillTeam" :to="asRoute('teams', drillTeam)">战队详情 <ArrowUpRight :size="14" aria-hidden="true" /></RouterLink>
              </div>
              <div v-else-if="panel.id === 'economy' && economyData?.samples" class="dc-panel-foot">
                {{ count(economyData.samples) }} 个有效回合
              </div>
              <div v-else-if="panel.id === 'hours' && hourData?.total" class="dc-panel-foot dc-hour-foot">
                <span>开赛最多 <strong>{{ hourData.peaks.map(hourLabel).join(' / ') }}</strong></span>
                <span>{{ count(hourData.max) }} 场 · 共 {{ count(hourData.total) }} 场</span>
              </div>
              <details v-else-if="panel.id === 'radar' && options.radar.value" class="dc-panel-foot dc-raw">
                <summary>查看指标原值与样本</summary>
                <table>
                  <thead><tr><th scope="col">指标</th><th v-for="player in pickedPlayers" :key="player.id" scope="col">{{ player.name }}</th></tr></thead>
                  <tbody><tr v-for="axis in axes" :key="axis.key"><th scope="row">{{ axis.label }}</th>
                    <td v-for="player in pickedPlayers" :key="player.id">{{ displayValue(player, axis.key) }}
                      <small>{{ count(axis.key === 'kd' ? player.rounds : player[axis.key].rounds) }} 回合</small></td>
                  </tr></tbody>
                </table>
              </details>
            </article>
          </div>
        </section>
      </div>
    </div>

    <dialog ref="dialog" class="dc-modal" aria-labelledby="dc-modal-title" @close="focused = undefined">
      <template v-if="focused">
        <header class="dc-panel-head">
          <div><h2 id="dc-modal-title">{{ focused.title }}</h2><p>{{ scopeTitle }} · {{ focused.note }}</p></div>
          <button type="button" class="dc-icon-button" aria-label="关闭放大图表" autofocus @click="closeChart"><X :size="21" /></button>
        </header>
        <div v-if="legends[focused.id]?.length" class="dc-legend" aria-label="图例">
          <span v-for="item in legends[focused.id]" :key="item.key"><i :style="{ background: item.color }"></i>{{ item.label }}
            <small v-if="item.value">{{ item.value }}</small></span>
        </div>
        <DataCenterChart v-if="options[focused.id].value" :option="options[focused.id].value!" :label="focused.title"
          @drill="drill(focused.id, $event)" />
      </template>
    </dialog>
  </main>
</template>
