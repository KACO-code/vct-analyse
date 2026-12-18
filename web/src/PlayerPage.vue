<script setup lang="ts">
import { computed, defineAsyncComponent } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { apiQuery, fetchJson, useResource, type Series } from './api'
import { axes, displayValue, rankOf, type Performance, type Profile } from './playerMetrics'
import PlayerAvatar from './PlayerAvatar.vue'
import MatchList from './MatchList.vue'
import RegionLabel from './RegionLabel.vue'

const PlayerCharts = defineAsyncComponent(() => import('./PlayerCharts.vue'))
const PlayerAgentChart = defineAsyncComponent(() => import('./PlayerAgentChart.vue'))
const route = useRoute()
const router = useRouter()
const playerId = computed(() => String(route.params.playerId))
const { data: profile, loading, error, retry } = useResource(playerId, signal =>
  fetchJson<Profile>('/api/players/' + encodeURIComponent(playerId.value), signal))
const appearance = computed(() => profile.value?.events.find(item => String(item.eventId) === route.query.eventId)
  ?? profile.value?.events.find(item => String(item.season) === route.query.season)
  ?? profile.value?.events[0])
const eventId = computed(() => appearance.value?.eventId)
const { data: matches, loading: matchesLoading, error: matchesError, retry: retryMatches } = useResource([playerId, eventId], signal =>
  eventId.value ? fetchJson<Series[]>(apiQuery('matches', { eventId: eventId.value, playerId: playerId.value }), signal) : Promise.resolve([]))
const { data: cohort, loading: performanceLoading, error: performanceError, retry: retryPerformance } =
  useResource(eventId, signal => eventId.value ? fetchJson<Performance[]>(apiQuery('players/compare', { eventId: eventId.value }), signal) : Promise.resolve([]))
const selected = computed(() => (cohort.value || []).filter(item => String(item.id) === playerId.value))
const stats = computed(() => selected.value[0])
const agents = computed(() => profile.value?.agents.filter(item => item.eventId === eventId.value) || [])
function selectEvent(id: string) { void router.replace({ query: { ...route.query, eventId: id } }) }
</script>
<template>
  <main class="detail-page">
    <div class="breadcrumbs"><RouterLink :to="{name:'players'}">选手</RouterLink></div>
    <p v-if="loading" class="status" role="status">正在读取选手档案…</p>
    <p v-else-if="error" class="status" role="alert">{{ error }} <button class="link-button" @click="retry">重试</button></p>
    <template v-else-if="profile">
      <header class="detail-heading">
        <div class="player-hero"><PlayerAvatar :player-id="profile.id" /><h1>{{ profile.name }}</h1></div>
        <div class="detail-actions" v-if="appearance">
          <div class="region-legend">
            <span>{{ appearance.teams }}</span>
            <RegionLabel v-for="code in appearance.regions" :key="code" :code="code" />
          </div>
          <div class="inline-actions">
            <RouterLink class="action-link" :to="{ name:'player-compare', query:{eventId,players:profile.id} }">加入同赛事对比</RouterLink>
            <RouterLink class="action-link secondary-action" :to="{ name:'graph', query:{view:'players',season:appearance.season,playerId:profile.id} }">查看选手网络</RouterLink>
          </div>
        </div>
      </header>
      <div v-if="appearance" class="detail-filters wide-filters">
        <label>赛事 <select :value="eventId" @change="selectEvent(($event.target as HTMLSelectElement).value)">
          <option v-for="item in profile.events" :key="item.eventId" :value="item.eventId">{{ item.eventName }}</option>
        </select></label>
        <RouterLink class="text-link related-event" :to="{ name:'event', params:{eventId} }">查看赛事详情</RouterLink>
      </div>
      <p v-if="performanceLoading" class="status">正在读取赛事表现…</p>
      <p v-else-if="performanceError" class="status" role="alert">{{ performanceError }} <button class="link-button" @click="retryPerformance">重试</button></p>
      <div v-else-if="stats && cohort" class="event-columns">
        <section>
          <div class="section-heading"><h2>赛事表现雷达</h2><span>{{ cohort.length }} 位参赛选手</span></div>
          <PlayerCharts :cohort="cohort" :selected="selected" mode="radar" />
          <p class="metric-note">同赛事有效数据百分位（0–100）。</p>
        </section>
        <section>
          <div class="section-heading"><h2>指标与样本</h2><span>{{ stats.maps }} 张地图 / {{ stats.rounds }} 回合</span></div>
          <table class="data-table">
            <thead><tr><th>指标</th><th>实际值</th><th>百分位</th><th>有效回合</th></tr></thead>
            <tbody><tr v-for="axis in axes" :key="axis.key">
              <th scope="row">{{ axis.label }}</th><td>{{ displayValue(stats,axis.key) }}</td>
              <td>{{ rankOf(stats,axis.key,cohort) === null ? '—' : 'P' + Math.round(rankOf(stats,axis.key,cohort)!) }}</td>
              <td>{{ axis.key === 'kd' ? stats.rounds : stats[axis.key].rounds }}</td>
            </tr></tbody>
          </table>
          <div class="agent-use">
            <h3>赛事常用特工</h3>
            <PlayerAgentChart v-if="agents.length" :agents="agents" />
            <p v-else class="metric-note">当前赛事没有特工出场记录。</p>
          </div>
        </section>
      </div>
      <p v-else-if="appearance" class="status">当前赛事没有符合统计条件的选手表现数据。</p>
      <section v-if="appearance" class="detail-section">
        <div class="section-heading"><h2>参赛比赛</h2><span v-if="matches">{{ matches.length }} 场</span></div>
        <p v-if="matchesLoading" class="status" role="status">正在读取参赛比赛…</p>
        <p v-else-if="matchesError" class="status" role="alert">{{ matchesError }} <button class="link-button" @click="retryMatches">重试</button></p>
        <MatchList v-else-if="matches" :matches="matches" />
      </section>
      <section class="detail-section">
        <div class="section-heading"><h2>参赛历史</h2><span>{{ profile.events.length }} 项赛事</span></div>
        <div class="table-wrap"><table class="data-table history-table">
          <thead><tr><th scope="col">赛事</th><th scope="col">代表战队</th><th scope="col">出场地图</th></tr></thead>
          <tbody><tr v-for="item in profile.events" :key="item.eventId">
            <th scope="row"><button class="link-button left-link" :aria-pressed="item.eventId === eventId" @click="selectEvent(String(item.eventId))">{{ item.eventName }}</button></th>
            <td>{{ item.teams || '—' }}</td><td>{{ item.maps }}</td>
          </tr></tbody>
        </table></div>
      </section>
    </template>
  </main>
</template>
