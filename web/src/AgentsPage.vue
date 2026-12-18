<script setup lang="ts">
import { computed, defineAsyncComponent, nextTick, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { apiQuery, fetchJson, useResource, type EventRow, type EvidencePage, type PatchTrend, type Usage } from './api'
import { agentLabel, mapLabel, matchTime, patchLabel, percent, queryValue } from './labels'
import MediaImage from './MediaImage.vue'
const PatchChart = defineAsyncComponent(() => import('./PatchChart.vue'))

const route = useRoute()
const router = useRouter()
const season = computed(() => queryValue(route.query.season) || '')
const eventId = computed(() => queryValue(route.query.eventId) || '')
const mapName = computed(() => queryValue(route.query.map) || '')
const patch = computed(() => queryValue(route.query.patch) || '')
const agent = computed(() => queryValue(route.query.agent) || '')
const page = computed(() => Math.max(1, Number(queryValue(route.query.page)) || 1))
const scope = computed(() => ({ season: season.value, eventId: eventId.value, patch: patch.value }))
const { data: events } = useResource(season, signal => fetchJson<EventRow[]>(apiQuery('events', { season: season.value }), signal))
const { data: usage, loading, error, retry } = useResource(scope, signal => fetchJson<Usage>(apiQuery('agents/usage', scope.value), signal))
const agentScope = computed(() => ({ season: season.value, eventId: eventId.value, mapName: mapName.value, agent: agent.value }))
const { data: trend, error: trendError } = useResource(agentScope, signal => agent.value
  ? fetchJson<PatchTrend[]>(apiQuery('agents/trend', agentScope.value), signal) : Promise.resolve([]))
const { data: evidence, loading: loadingEvidence, error: evidenceError, retry: retryEvidence } =
  useResource([agentScope, patch, page], signal => agent.value
    ? fetchJson<EvidencePage>(apiQuery('agents/evidence', { ...agentScope.value, patch: patch.value, page: page.value }), signal)
    : Promise.resolve({ games: [], hasNext: false }))

const selectedEvent = computed(() => events.value?.find(item => String(item.id) === eventId.value))
const activeMaps = computed(() => (usage.value?.maps || []).filter(item => !mapName.value || item.mapName === mapName.value))
const sampleCount = computed(() => activeMaps.value.reduce((sum, row) => sum + row.samples, 0))
const pickIndex = computed(() => new Map((usage.value?.picks || []).map(row => [row.mapName + '/' + row.agent, row.picks])))
const ranking = computed(() => {
  const entries = new Map<string, { agent: string; picks: number; wins: number | null }>()
  for (const entry of usage.value?.picks || []) {
    if (mapName.value && entry.mapName !== mapName.value) continue
    const row = entries.get(entry.agent) ?? { agent: entry.agent, picks: 0, wins: patch.value ? null : 0 }
    row.picks += entry.picks
    if (row.wins !== null && entry.wins !== null) row.wins += entry.wins
    entries.set(entry.agent, row)
  }
  return [...entries.values()].sort((a, b) => b.picks - a.picks || a.agent.localeCompare(b.agent))
})
const selected = computed(() => ranking.value.find(row => row.agent === agent.value))
const picked = computed(() => selected.value?.picks || 0)

watch(() => !!usage.value && !!agent.value && route.hash === '#agent-evidence-heading', ready => {
  if (ready) document.getElementById('agent-evidence-heading')?.focus()
}, { flush: 'post' })

function update(values: Record<string, string | undefined>) {
  void router.replace({ query: { ...route.query, page: undefined, ...values } })
}
function chooseScope(key: 'season' | 'eventId' | 'patch' | 'map', value: string) {
  const resets = key === 'season' ? { eventId: undefined, patch: undefined, map: undefined }
    : key === 'eventId' ? { patch: undefined, map: undefined } : key === 'patch' ? { map: undefined } : {}
  update({ ...resets, [key]: value || undefined })
}
async function inspectAgent(key: string, map?: string) {
  await router.replace({ query: { ...route.query, ...(map ? { map } : {}), page: undefined, agent: key } })
  await nextTick()
  const detail = document.getElementById('agent-evidence-heading')
  detail?.focus()
}
</script>

<template>
  <main class="detail-page">
    <div v-if="selectedEvent" class="breadcrumbs">
      <RouterLink :to="{ name: 'event', params: { eventId: selectedEvent.id } }">{{ selectedEvent.displayName }}</RouterLink>
    </div>
    <header class="detail-heading"><h1>地图与特工</h1></header>
    <div class="detail-filters wide-filters">
      <label>赛季 <select :value="season" @change="chooseScope('season', ($event.target as HTMLSelectElement).value)">
        <option value="">全部赛季</option><option v-for="year in [2026, 2025, 2024]" :key="year">{{ year }}</option>
      </select></label>
      <label>赛事 <select :value="eventId" @change="chooseScope('eventId', ($event.target as HTMLSelectElement).value)">
        <option value="">全部赛事</option><option v-for="item in events" :key="item.id" :value="item.id">{{ item.displayName }}</option>
      </select></label>
      <label>地图 <select :value="mapName" @change="chooseScope('map', ($event.target as HTMLSelectElement).value)">
        <option value="">全部地图</option><option v-for="item in usage?.maps || []" :key="item.mapName" :value="item.mapName">{{ mapLabel(item.mapName) }}{{ mapLabel(item.mapName) !== item.mapName ? ' · ' + item.mapName : '' }}</option>
      </select></label>
      <label>版本 <select :value="patch" @change="chooseScope('patch', ($event.target as HTMLSelectElement).value)">
        <option value="">全部版本</option><option v-for="item in usage?.patches || []" :key="item" :value="item">{{ patchLabel(item) }}</option>
      </select></label>
    </div>
    <p v-if="loading" class="status" role="status">正在计算登场率…</p>
    <p v-else-if="error" class="status" role="alert">{{ error }} <button class="link-button" @click="retry">重试</button></p>
    <template v-else-if="usage">
      <div class="section-heading"><h2>特工登场率</h2><span>{{ sampleCount }} 套完整阵容</span></div>
      <p class="metric-note">登场率 = 选用次数 ÷ 完整阵容数。同一张对局地图的两支战队分别计入样本。</p>
      <div v-if="sampleCount && ranking.length" class="table-wrap">
        <table class="data-table agent-table">
          <thead><tr><th scope="col">特工</th><th scope="col">登场次数 / 样本</th><th scope="col">登场率</th><th v-if="!patch" scope="col">地图胜率</th></tr></thead>
          <tbody><tr v-for="row in ranking" :key="row.agent" :class="{ 'selected-agent': row.agent === agent }">
            <th scope="row"><button class="link-button left-link media-label" :aria-pressed="row.agent === agent" @click="inspectAgent(row.agent)"><MediaImage group="agents" :media-key="row.agent" />{{ agentLabel(row.agent) }}</button></th>
            <td>{{ row.picks }}/{{ sampleCount }}</td>
            <td><span class="rate"><span class="rate-track" aria-hidden="true"><span :style="{ width: percent(row.picks, sampleCount) }"></span></span>{{ percent(row.picks, sampleCount) }}</span></td>
            <td v-if="!patch">{{ row.wins == null ? '—' : percent(row.wins, row.picks) }}</td>
          </tr></tbody>
        </table>
      </div>
      <p v-else class="status">当前筛选范围没有完整阵容样本。</p>
      <section v-if="agent" class="detail-section">
        <div class="section-heading"><h2 id="agent-evidence-heading" tabindex="-1">{{ agentLabel(agent) }} · 比赛证据</h2>
          <span v-if="sampleCount">{{ picked }}/{{ sampleCount }} · {{ percent(picked, sampleCount) }}</span>
        </div>
        <p v-if="loadingEvidence" class="status" role="status">正在读取地图对局…</p>
        <p v-else-if="evidenceError" class="status" role="alert">{{ evidenceError }} <button class="link-button" @click="retryEvidence">重试</button></p>
        <ul v-else-if="evidence?.games.length" class="match-list" aria-label="选用特工的地图对局">
          <li v-for="game in evidence.games" :key="game.matchId + '/' + game.gameId">
            <RouterLink class="match-row evidence-row" :to="{ name: 'match', params: { matchId: game.matchId }, query: { game: game.gameId, agent } }">
              <span class="match-meta">{{ mapLabel(game.mapName) }}<small>{{ matchTime(game.date) }}</small></span>
              <span class="match-team">{{ game.team0 }}<small v-if="game.team0Picked" class="picked">选用 {{ agentLabel(agent) }}</small></span>
              <strong class="match-score">{{ game.score0 }} : {{ game.score1 }}</strong>
              <span class="match-team">{{ game.team1 }}<small v-if="game.team1Picked" class="picked">选用 {{ agentLabel(agent) }}</small></span>
            </RouterLink>
          </li>
        </ul>
        <p v-else class="status">当前范围没有符合条件的地图对局。</p>
        <div v-if="evidence && (page > 1 || evidence.hasNext)" class="pagination">
          <button :disabled="page === 1" @click="update({ page: String(page - 1) })">上一页</button><span>第 {{ page }} 页</span>
          <button :disabled="!evidence.hasNext" @click="update({ page: String(page + 1) })">下一页</button>
        </div>
      </section>
      <section v-if="agent" class="detail-section">
        <div class="section-heading"><h2>{{ agentLabel(agent) }} · 版本趋势</h2><span>当前赛季、赛事和地图范围</span></div>
        <p v-if="trendError" class="status" role="alert">{{ trendError }}</p>
        <PatchChart v-else-if="trend?.length" :key="agent" :values="trend" :title="agentLabel(agent)" />
        <p v-else-if="trend" class="status">当前范围没有带版本的完整阵容。</p>
      </section>
      <section v-if="!mapName && usage.maps.length > 1 && ranking.length" class="detail-section">
        <div class="section-heading"><h2>地图登场率热力图</h2><span>登场次数前 8 的特工</span></div>
        <div class="table-wrap"><table class="data-table heatmap">
          <thead><tr><th scope="col">特工</th><th v-for="map in usage.maps" :key="map.mapName" scope="col">{{ mapLabel(map.mapName) }}</th></tr></thead>
          <tbody><tr v-for="row in ranking.slice(0, 8)" :key="row.agent">
            <th scope="row">{{ agentLabel(row.agent) }}</th>
            <td v-for="map in usage.maps" :key="map.mapName">
              <button v-if="map.samples" class="heat-cell"
                :style="{ backgroundColor: 'rgb(58 136 215 / ' + (0.08 + 0.55 * (pickIndex.get(map.mapName + '/' + row.agent) || 0) / map.samples) + ')' }"
                :aria-label="mapLabel(map.mapName) + ' ' + agentLabel(row.agent) + ' ' + (pickIndex.get(map.mapName + '/' + row.agent) || 0) + '/' + map.samples"
                @click="inspectAgent(row.agent, map.mapName)">{{ percent(pickIndex.get(map.mapName + '/' + row.agent) || 0, map.samples) }}</button>
              <span v-else>—</span>
            </td>
          </tr></tbody>
        </table></div>
      </section>
    </template>
  </main>
</template>
