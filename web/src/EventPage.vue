<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { apiQuery, fetchJson, useResource, type EventRow, type Series, type Team } from './api'
import { regions, shortDate, stageLabel } from './labels'
import MatchList from './MatchList.vue'
import TeamTable from './TeamTable.vue'
import MediaImage from './MediaImage.vue'
import RegionLabel from './RegionLabel.vue'

const route = useRoute()
const eventId = computed(() => String(route.params.eventId))
const stage = ref('')
const teamId = ref('')
const { data, loading, error, retry } = useResource(eventId, async (signal) => {
  const [event, matches, teams] = await Promise.all([
    fetchJson<EventRow>(apiQuery('events/' + eventId.value, {}), signal),
    fetchJson<Series[]>(apiQuery('matches', { eventId: eventId.value }), signal),
    fetchJson<Team[]>(apiQuery('teams', { eventId: eventId.value }), signal),
  ])
  return { event, matches, teams }
})
watch(eventId, () => { stage.value = ''; teamId.value = '' })
const stages = computed(() => [...new Set(data.value?.matches.flatMap(item => item.stage ? [item.stage] : []) || [])])
const matches = computed(() => data.value?.matches.filter(item =>
  (!stage.value || item.stage === stage.value)
  && (!teamId.value || [item.team0Id, item.team1Id].includes(Number(teamId.value)))) || [])
</script>

<template>
  <main class="detail-page">
    <p v-if="loading" class="status" role="status">正在读取赛事…</p>
    <p v-else-if="error" class="status" role="alert">{{ error }} <button class="link-button" @click="retry">重试</button> <RouterLink class="text-link" to="/events">返回赛事</RouterLink></p>
    <template v-else-if="data">
      <div class="breadcrumbs"><RouterLink :to="{ name: 'events', query: { season: data.event.season, region: data.event.region } }">赛事</RouterLink></div>
      <header class="detail-heading" :data-region="data.event.region">
        <p class="scope-label event-scope"><RegionLabel :code="data.event.region" /> · {{ shortDate(data.event.firstDate) }}–{{ shortDate(data.event.lastDate) }}</p>
        <div class="event-hero" :data-region="data.event.region">
          <MediaImage class="event-symbol" group="events" :media-key="data.event.id" :fallback="regions[data.event.region].short" />
          <h1>{{ data.event.displayName }}</h1>
        </div>
        <p class="original-name" v-if="data.event.displayName !== data.event.name">{{ data.event.name }}</p>
        <div class="detail-actions">
          <span>{{ data.event.matches }} 场系列赛 · {{ data.event.maps }} 张地图 · {{ data.teams.length }} 支战队</span>
          <div class="inline-actions">
            <RouterLink class="action-link" :to="{ name: 'agents', query: { eventId } }">查看地图与特工</RouterLink>
            <RouterLink class="action-link secondary-action" :to="{ name: 'player-compare', query: { eventId } }">对比参赛选手</RouterLink>
            <RouterLink class="action-link secondary-action" :to="{ name: 'graph', query: { eventId, season: data.event.season } }">查看赛事网络</RouterLink>
          </div>
        </div>
      </header>
      <div class="event-columns">
        <section>
          <div class="section-heading"><h2>系列赛</h2><span>{{ matches.length }} 场</span></div>
          <div class="detail-filters">
            <label>阶段 <select v-model="stage"><option value="">全部阶段</option><option v-for="item in stages" :key="item" :value="item">{{ stageLabel(item) }}</option></select></label>
            <label>战队 <select v-model="teamId"><option value="">全部战队</option><option v-for="team in data.teams" :key="team.id" :value="team.id.toString()">{{ team.name }}</option></select></label>
          </div>
          <MatchList :matches="matches" />
        </section>
        <section><div class="section-heading"><h2>参赛战队</h2></div>
          <TeamTable :teams="data.teams" :event-id="eventId" />
        </section>
      </div>
    </template>
  </main>
</template>
