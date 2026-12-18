<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { apiQuery, fetchJson, useResource, type EventRow, type Series, type Team, type TeamDetail } from './api'
import { percent, queryValue } from './labels'
import MatchList from './MatchList.vue'
import PlayerAvatar from './PlayerAvatar.vue'
import TeamTable from './TeamTable.vue'
import MediaImage from './MediaImage.vue'

const route = useRoute()
const router = useRouter()
const teamId = computed(() => queryValue(route.params.teamId))
const season = computed(() => queryValue(route.query.season) || '')
const eventId = computed(() => queryValue(route.query.eventId) || '')
const search = ref('')
const events = ref<EventRow[]>([])
const { data, loading, error, retry } = useResource([teamId, season, eventId], async (signal) => {
  const scope = { season: season.value, eventId: eventId.value }
  if (!teamId.value) {
    return { teams: await fetchJson<Team[]>(apiQuery('teams', scope), signal), team: undefined, matches: [] }
  }
  const [team, matches] = await Promise.all([
    fetchJson<TeamDetail>(apiQuery('teams/' + encodeURIComponent(teamId.value), scope), signal),
    fetchJson<Series[]>(apiQuery('matches', { ...scope, teamId: teamId.value }), signal),
  ])
  return { team, matches, teams: [] }
})
watch(season, async (value, _, cleanup) => {
  const controller = new AbortController()
  cleanup(() => controller.abort())
  try {
    events.value = await fetchJson<EventRow[]>(apiQuery('events', { season: value }), controller.signal)
  } catch {
    if (!controller.signal.aborted) events.value = []
  }
}, { immediate: true })

const teams = computed(() => data.value?.teams.filter(team => team.name.toLowerCase().includes(search.value.trim().toLowerCase())) || [])
function select(key: 'season' | 'eventId', value: string) {
  void router.replace({ query: { ...route.query, ...(key === 'season' ? { eventId: undefined } : {}), [key]: value || undefined } })
}
</script>

<template>
  <main class="detail-page">
    <div v-if="teamId" class="breadcrumbs"><RouterLink :to="{ name: 'teams', query: route.query }">战队</RouterLink></div>
    <header class="detail-heading">
      <h1 class="team-heading">
        <MediaImage v-if="data?.team" group="teams" :media-key="data.team.id" />
        {{ teamId ? data?.team?.name || '战队详情' : '职业战队' }}
      </h1>
    </header>
    <div class="detail-filters wide-filters">
      <label>赛季 <select :value="season" @change="select('season', ($event.target as HTMLSelectElement).value)">
        <option value="">全部赛季</option><option v-for="year in [2026, 2025, 2024]" :key="year">{{ year }}</option>
      </select></label>
      <label>赛事 <select :value="eventId" @change="select('eventId', ($event.target as HTMLSelectElement).value)">
        <option value="">全部赛事</option><option v-for="item in events" :key="item.id" :value="item.id">{{ item.displayName }}</option>
      </select></label>
      <label v-if="!teamId" class="team-search">
        <span>战队名称</span>
        <input v-model="search" type="search" placeholder="搜索战队" />
      </label>
    </div>
    <p v-if="loading" class="status" role="status">正在读取战队数据…</p>
    <p v-else-if="error" class="status" role="alert">{{ error }} <button class="link-button" @click="retry">重试</button></p>
    <TeamTable v-else-if="!teamId" :teams="teams" :season="season || undefined" :event-id="eventId || undefined" />
    <template v-else-if="data?.team">
      <div class="event-columns team-sections">
        <section>
          <div class="section-heading"><h2>参赛记录</h2><span>{{ data.team.history.length }} 项赛事</span></div>
          <div v-if="data.team.history.length" class="table-wrap">
            <table class="data-table">
              <thead><tr><th scope="col">赛事</th><th scope="col">系列赛胜负</th><th scope="col">地图胜率</th></tr></thead>
              <tbody><tr v-for="item in data.team.history" :key="item.eventId">
                <th scope="row">
                  <RouterLink class="text-link media-label" :to="{ name: 'event', params: { eventId: item.eventId } }">
                    <MediaImage class="compact-logo" group="events" :media-key="item.eventId" />{{ item.eventName }}
                  </RouterLink>
                </th>
                <td>{{ item.stats.seriesWins }}–{{ item.stats.seriesPlayed - item.stats.seriesWins }}</td>
                <td>{{ percent(item.stats.mapWins, item.stats.mapsPlayed) }} <small>({{ item.stats.mapWins }}/{{ item.stats.mapsPlayed }})</small></td>
              </tr></tbody>
            </table>
          </div>
          <p v-else class="status">当前范围内没有参赛记录。</p>
        </section>
        <section>
          <div class="section-heading"><h2>出场阵容</h2><span>{{ data.team.roster.length }} 位</span></div>
          <ul v-if="data.team.roster.length" class="players team-roster" aria-label="战队选手阵容">
            <li v-for="player in data.team.roster" :key="player.id">
              <RouterLink class="player-row" :to="{ name: 'player', params: { playerId: player.id }, query: { season: season || undefined, eventId: eventId || undefined } }">
                <PlayerAvatar :player-id="player.id" />
                <span class="player-row-text"><strong>{{ player.name }}</strong><small>{{ player.maps }} 张地图</small></span>
              </RouterLink>
            </li>
          </ul>
          <p v-else class="status">当前范围内没有选手出场记录。</p>
        </section>
      </div>
      <section class="detail-section">
        <div class="section-heading"><h2>系列赛</h2><span>{{ data.matches.length }} 场</span></div>
        <MatchList :matches="data.matches" />
      </section>
    </template>
  </main>
</template>
