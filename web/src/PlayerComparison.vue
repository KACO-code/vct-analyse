<script setup lang="ts">
import { computed, defineAsyncComponent, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { apiQuery, fetchJson, useResource, type EventRow, type Usage } from './api'
import { axes, displayValue, rankOf, type Performance } from './playerMetrics'
import { mapLabel, queryValue, regions } from './labels'
import PlayerAvatar from './PlayerAvatar.vue'
const PlayerCharts = defineAsyncComponent(() => import('./PlayerCharts.vue'))
const route = useRoute()
const router = useRouter()
const season = computed(() => queryValue(route.query.season) || '')
const eventId = computed(() => queryValue(route.query.eventId) || '')
const mapName = computed(() => queryValue(route.query.map) || '')
const chosenIds = computed(() => [...new Set((queryValue(route.query.players) || '').split(',')
  .filter(id => /^\d+$/.test(id)).map(Number))].slice(0, 4))
const query = ref('')
const mode = ref<'radar' | 'scatter'>('radar')
const { data: events, error: eventError, retry: retryEvents } = useResource(season, signal => fetchJson<EventRow[]>(apiQuery('events', { season: season.value }), signal))
const { data: mapScope } = useResource(eventId, signal => eventId.value
  ? fetchJson<Usage>(apiQuery('agents/usage', { eventId: eventId.value }), signal) : Promise.resolve(undefined))
const { data: cohort, loading, error, retry } = useResource([eventId, mapName], signal => eventId.value
  ? fetchJson<Performance[]>(apiQuery('players/compare', { eventId: eventId.value, mapName: mapName.value }), signal) : Promise.resolve([]))
const selected = computed(() => (cohort.value || []).filter(p => chosenIds.value.includes(p.id)))
const unavailable = computed(() => chosenIds.value.length - selected.value.length)
const candidates = computed(() => (cohort.value || []).filter(p =>
  !chosenIds.value.includes(p.id) && (p.name + ' ' + p.teams).toLowerCase().includes(query.value.trim().toLowerCase())).slice(0, 16))

function choose(key: 'season' | 'eventId', value: string) {
  query.value = ''
  void router.replace({ query: { ...route.query, ...(key === 'season' ? { eventId: undefined } : {}), players: undefined, map: undefined, [key]: value || undefined } })
}
function chooseMap(value: string) {
  void router.replace({ query: { ...route.query, map: value || undefined } })
}
function openPlayer(id: number) {
  void router.push({ name: 'player', params: { playerId: id }, query: { eventId: eventId.value } })
}
function toggle(id: number) {
  const ids = chosenIds.value.includes(id) ? chosenIds.value.filter(x => x !== id) : [...chosenIds.value, id]
  if (ids.length <= 4) void router.replace({ query: { ...route.query, players: ids.length ? ids.join(',') : undefined } })
}
</script>
<template>
  <main class="detail-page">
    <header class="detail-heading"><h1>选手对比</h1><p class="original-name">选择同一赛事中的选手，比较实际表现与赛事内相对排名。</p></header>
    <div class="detail-filters wide-filters">
      <label>赛季 <select :value="season" @change="choose('season', ($event.target as HTMLSelectElement).value)"><option value="">全部赛季</option><option v-for="y in [2026,2025,2024]" :key="y">{{ y }}</option></select></label>
      <label>赛事 <select :value="eventId" @change="choose('eventId', ($event.target as HTMLSelectElement).value)"><option value="">请选择赛事</option><option v-for="event in events" :key="event.id" :value="event.id">{{ event.displayName }}</option></select></label>
      <label v-if="eventId">地图 <select :value="mapName" :disabled="!mapScope" @change="chooseMap(($event.target as HTMLSelectElement).value)">
        <option value="">全部地图</option>
        <option v-for="map in mapScope?.maps || []" :key="map.mapName" :value="map.mapName">{{ mapLabel(map.mapName) }}</option>
      </select></label>
    </div>
    <p v-if="eventError" class="status">{{ eventError }} <button class="link-button" @click="retryEvents">重试</button></p>
    <p v-else-if="!eventId" class="status">请先选择一项赛事。</p>
    <p v-else-if="loading" class="status">正在读取选手数据…</p>
    <p v-else-if="error" class="status" role="alert">{{ error }} <button class="link-button" @click="retry">重试</button></p>
    <template v-else-if="cohort">
      <div class="compare-workspace">
        <aside class="compare-picker">
          <div class="section-heading"><h2>选择选手</h2><span>{{ chosenIds.length }}/4</span></div>
          <div class="chosen-players"><button v-for="player in selected" :key="player.id" class="chosen-player" :aria-label="'移除 ' + player.name" @click="toggle(player.id)">{{ player.name }} ×</button></div>
          <p v-if="unavailable" class="metric-note">{{ unavailable }} 位已选选手在当前范围内无数据。
            <button class="link-button" @click="router.replace({ query: { ...route.query, players: selected.map(p => p.id).join(',') || undefined } })">移除无数据选手</button>
          </p>
          <input v-model="query" aria-label="搜索参赛选手" type="search" placeholder="搜索选手昵称或战队" />
          <ul class="candidate-list"><li v-for="player in candidates" :key="player.id">
            <button :disabled="chosenIds.length >= 4" @click="toggle(player.id)">
              <PlayerAvatar :player-id="player.id" /><span><strong>{{ player.name }}</strong><small>{{ player.teams }} · {{ player.maps }} 张地图</small></span><span aria-hidden="true">+</span>
            </button>
          </li></ul>
          <p v-if="!candidates.length" class="status">没有匹配的未选选手。</p>
        </aside>
        <section class="compare-chart-section">
          <div class="section-heading"><h2>{{ mode === 'radar' ? '赛事表现雷达' : '参赛选手分布' }}</h2><span>{{ cohort.length }} 位参赛选手</span></div>
          <div class="chart-switch" role="group" aria-label="图表类型">
            <button :aria-pressed="mode === 'radar'" @click="mode='radar'">雷达图</button>
            <button :aria-pressed="mode === 'scatter'" @click="mode='scatter'">散点图</button>
          </div>
          <p v-if="!selected.length && mode === 'radar'" class="status">搜索并选择选手后查看雷达图。</p>
          <PlayerCharts v-else :cohort="cohort" :selected="selected" :mode="mode" @open-player="openPlayer" />
          <p class="metric-note">{{ mode === 'radar' ? '雷达轴为同赛事有效数据的百分位（0–100），并列取平均名次。' : '横轴 ACS，纵轴 K/D，点大小表示 ADR。高亮已选选手。' }}</p>
          <div class="region-legend"><span v-for="(label, key) in regions" v-show="key !== 'International'" :key="key" :data-region="key"><i class="region-color"></i>{{ label.name }}</span></div>
        </section>
      </div>
      <section v-if="selected.length" class="detail-section">
        <div class="section-heading"><h2>指标与样本</h2></div>
        <div class="table-wrap"><table class="data-table">
          <thead><tr><th>指标</th><th v-for="p in selected" :key="p.id"><RouterLink class="text-link" :to="{name:'player',params:{playerId:p.id}, query:{eventId}}">{{ p.name }}</RouterLink></th></tr></thead>
          <tbody>
            <tr><th>出场地图 / 回合</th><td v-for="p in selected" :key="p.id">{{ p.maps }} / {{ p.rounds }}</td></tr>
            <tr><th>击杀 / 死亡 / 助攻</th><td v-for="p in selected" :key="p.id">{{ p.kills }}/{{ p.deaths }}/{{ p.assists }}</td></tr>
            <tr v-for="axis in axes" :key="axis.key"><th>{{ axis.label }}</th><td v-for="p in selected" :key="p.id">{{ displayValue(p,axis.key) }}
              <small v-if="rankOf(p,axis.key,cohort) !== null">（P{{ Math.round(rankOf(p,axis.key,cohort)!) }}）</small>
              <small v-if="axis.key !== 'kd'" class="metric-sample">{{ p[axis.key].rounds }} 有效回合</small>
            </td></tr>
          </tbody>
        </table></div>
      </section>
    </template>
  </main>
</template>
