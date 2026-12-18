<script setup lang="ts">
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { apiQuery, fetchJson, useResource, type EventRow, type MatchDetail } from './api'
import { agentLabel, mapLabel, matchTime, queryValue, stageLabel } from './labels'
import MediaImage from './MediaImage.vue'

const route = useRoute()
const router = useRouter()
const matchId = computed(() => String(route.params.matchId))
const { data, loading, error, retry } = useResource(matchId, async (signal) => {
  const match = await fetchJson<MatchDetail>('/api/matches/' + encodeURIComponent(matchId.value), signal)
  const event = await fetchJson<EventRow>(apiQuery('events/' + match.series.eventId, {}), signal)
  return { match, event }
})
const game = computed(() => data.value?.match.maps.find(item => item.id === route.query.game) ?? data.value?.match.maps[0])
const teams = computed(() => data.value ? [
  { id: data.value.match.series.team0Id, name: data.value.match.series.team0, score: game.value?.score0 },
  { id: data.value.match.series.team1Id, name: data.value.match.series.team1, score: game.value?.score1 },
] : [])
const agent = computed(() => queryValue(route.query.agent))

function selectGame(id: string) {
  void router.replace({ query: { ...route.query, game: id } })
}
</script>

<template>
  <main class="detail-page">
    <p v-if="loading" class="status" role="status">正在读取比赛…</p>
    <p v-else-if="error" class="status" role="alert">{{ error }} <button class="link-button" @click="retry">重试</button> <RouterLink class="text-link" to="/events">返回赛事</RouterLink></p>
    <template v-else-if="data">
      <div class="breadcrumbs">
        <RouterLink to="/events">赛事</RouterLink><span aria-hidden="true">/</span>
        <RouterLink :to="{ name: 'event', params: { eventId: data.event.id } }">{{ data.event.displayName }}</RouterLink>
      </div>
      <header class="detail-heading score-heading">
        <p class="scope-label">{{ stageLabel(data.match.series.stage) }} · {{ data.match.series.format || '—' }} · {{ matchTime(data.match.series.date) }}（北京时间）</p>
        <h1>
          <span class="media-label"><MediaImage group="teams" :media-key="data.match.series.team0Id" />{{ data.match.series.team0 }}</span>
          <strong>{{ data.match.series.score0 ?? '—' }} : {{ data.match.series.score1 ?? '—' }}</strong>
          <span class="media-label"><MediaImage group="teams" :media-key="data.match.series.team1Id" />{{ data.match.series.team1 }}</span>
        </h1>
        <p class="original-name">比赛 ID {{ data.match.series.id }}<template v-if="data.match.series.patch"> · 版本 {{ data.match.series.patch.replace(/^Patch /i, '') }}</template></p>
      </header>
      <section class="detail-section">
        <div class="section-heading"><h2>比赛地图</h2><span>{{ data.match.maps.length }} 张</span></div>
        <div v-if="data.match.maps.length" class="game-selector" role="group" aria-label="选择对局地图">
          <button v-for="item in data.match.maps" :key="item.id" type="button" :aria-pressed="game?.id === item.id" @click="selectGame(item.id)">
            <MediaImage group="maps" :media-key="item.mapName" />
            <span class="map-choice-name">{{ mapLabel(item.mapName) }} <small>{{ item.mapName !== mapLabel(item.mapName) ? item.mapName : '' }}</small></span>
            <strong>{{ item.score0 ?? '—' }} : {{ item.score1 ?? '—' }}</strong>
          </button>
        </div>
        <p v-else class="status">没有地图记录。</p>
      </section>
      <section v-if="game" class="detail-section">
        <div class="section-heading"><h2>{{ mapLabel(game.mapName) }} · 逐图表现</h2><span>地图 ID {{ game.id }}<template v-if="game.rounds"> · {{ game.rounds }} 回合</template></span></div>
        <div class="lineup-columns">
          <section v-for="team in teams" :key="team.id" class="lineup" :class="{ 'map-winner': game.winnerId === team.id }">
            <h3>
              <RouterLink class="text-link media-label" :to="{ name: 'team', params: { teamId: team.id }, query: { eventId: data.event.id } }">
                <MediaImage group="teams" :media-key="team.id" />{{ team.name }}
              </RouterLink>
              <strong>{{ team.score ?? '—' }}</strong>
            </h3>
            <div class="table-wrap">
              <table class="data-table compact">
                <thead><tr><th scope="col">选手</th><th scope="col">特工</th><th scope="col">击杀/死亡/助攻</th><th scope="col">ACS</th><th scope="col">ADR</th><th scope="col">KAST</th></tr></thead>
                <tbody>
                  <tr v-for="player in game.players.filter(item => item.teamId === team.id)" :key="player.id"
                    :class="{ 'selected-agent': agent && player.agent === agent }">
                    <th scope="row"><RouterLink class="text-link" :to="{ name: 'player', params: { playerId: player.id }, query: { eventId: data.event.id } }">{{ player.name }}</RouterLink></th>
                    <td><span class="media-label"><MediaImage v-if="player.agent" group="agents" :media-key="player.agent" />{{ agentLabel(player.agent) }}</span></td>
                    <td>{{ player.kills ?? '—' }}/{{ player.deaths ?? '—' }}/{{ player.assists ?? '—' }}</td>
                    <td>{{ player.acs ?? '—' }}</td><td>{{ player.adr ?? '—' }}</td><td>{{ player.kast == null ? '—' : player.kast + '%' }}</td>
                  </tr>
                </tbody>
              </table>
            </div>
          </section>
        </div>
      </section>
    </template>
  </main>
</template>
