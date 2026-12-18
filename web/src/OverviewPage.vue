<script setup lang="ts">
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { apiQuery, fetchJson, useResource, type EventRow } from './api'
import { agentLabel, percent, queryValue, regions, shortDate } from './labels'
import { number, oneDecimal, snapshotTime, type Overview } from './analysisData'
import { hasPortraitColor } from './colorPortrait'
import { findMedia, loadMediaIndex } from './media'
import MediaImage from './MediaImage.vue'
import OverviewCarousel from './OverviewCarousel.vue'

const route = useRoute()
const router = useRouter()
const season = computed(() => queryValue(route.query.season) || '')
const eventId = computed(() => queryValue(route.query.eventId) || '')
const scope = computed(() => ({ season: season.value, eventId: eventId.value }))
const { data: events, error: eventsError, retry: retryEvents } = useResource(season,
  signal => fetchJson<EventRow[]>(apiQuery('events', { season: season.value }), signal))
const { data, error, loading, retry } = useResource(scope,
  signal => fetchJson<Overview>(apiQuery('overview', scope.value), signal))
const { data: playerRows, loading: loadingPortraits } = useResource(data, async signal => {
  if (!data.value?.rankings.length) return []
  const rankings = data.value.rankings
  const portraits = await loadMediaIndex('players')
  if (signal.aborted) return []
  const rows = await Promise.all(rankings.map(async (row, index) => {
    const portrait = findMedia('players', String(row.id), portraits)
    if (!portrait || !await hasPortraitColor(portrait.src)) return null
    return { ...row, key: row.id, rank: index + 1, portrait: portrait.src }
  }))
  return rows.filter(row => row !== null)
})
const agentRows = computed(() => (data.value?.agents ?? []).map((row, index) => ({
  ...row, key: row.agent, rank: index + 1,
})))
const visibleEvents = computed(() => (events.value || []).filter(row => !eventId.value || String(row.id) === eventId.value).slice(0, 6))

function change(key: 'season' | 'eventId', value: string) {
  void router.replace({ query: { ...route.query, ...(key === 'season' ? { eventId: undefined } : {}), [key]: value || undefined } })
}
</script>

<template>
  <main class="detail-page">
    <header class="detail-heading overview-heading">
      <div><h1>赛事总览</h1><p class="original-name">2024–2026 VCT 职业赛事快照</p></div>
      <div class="overview-links">
        <RouterLink class="action-link secondary-action" :to="{name:'events',query:{season:season || undefined}}">浏览全部赛事</RouterLink>
        <RouterLink class="action-link" :to="{name:'assistant',query:scope}">问数</RouterLink>
      </div>
    </header>
    <div class="detail-filters">
      <label>赛季 <select :value="season" @change="change('season', ($event.target as HTMLSelectElement).value)">
        <option value="">全部赛季</option><option v-for="year in [2026, 2025, 2024]" :key="year">{{ year }}</option>
      </select></label>
      <label>赛事 <select :value="eventId" :disabled="!events" @change="change('eventId', ($event.target as HTMLSelectElement).value)">
        <option value="">全部赛事</option><option v-for="event in events" :key="event.id" :value="event.id">{{ event.displayName }}</option>
      </select></label>
    </div>
    <p v-if="eventsError" class="metric-note" role="alert">{{ eventsError }} <button class="link-button" @click="retryEvents">重试赛事列表</button></p>
    <p v-if="loading" class="status" role="status">正在读取总览…</p>
    <p v-else-if="error" class="status" role="alert">{{ error }} <button class="link-button" @click="retry">重试</button></p>
    <template v-else-if="data">
      <dl class="overview-totals">
        <div><dt>赛事</dt><dd>{{ number.format(data.events) }}</dd></div>
        <div><dt>系列赛</dt><dd>{{ number.format(data.matches) }}</dd></div>
        <div><dt>比赛地图</dt><dd>{{ number.format(data.maps) }}</dd></div>
        <div><dt>职业选手</dt><dd>{{ number.format(data.players) }}</dd></div>
      </dl>
      <div class="overview-grid">
        <section class="overview-board" aria-labelledby="overview-ranks">
          <div class="section-heading"><h2 id="overview-ranks">选手榜</h2><span>ACS 前 50</span></div>
          <p class="metric-note">仅展示彩色头像，ACS 按有效回合加权，入榜门槛 {{ data.minAcsRounds }} 回合。</p>
          <OverviewCarousel :rows="playerRows ?? []" label="选手榜"
            :empty="loadingPortraits ? '正在读取选手头像…' : '当前榜单没有符合条件的彩色头像。'">
            <template #default="{ row, clone }">
              <RouterLink class="overview-rank" :tabindex="clone ? -1 : undefined"
                :to="{name:'player',params:{playerId:row.id},query:{eventId:eventId || undefined,season:season || undefined}}">
                <span class="rank-number">{{ row.rank }}</span>
                <span class="avatar overview-portrait" aria-hidden="true"><img :src="row.portrait" alt="" /></span>
                <span><strong>{{ row.name }}</strong><small>{{ row.maps }} 张地图 · {{ number.format(row.rounds) }} 个有效回合</small></span>
                <strong class="rank-value">{{ oneDecimal.format(row.acs) }}</strong>
              </RouterLink>
            </template>
          </OverviewCarousel>
        </section>
        <section class="overview-board" aria-labelledby="overview-agents">
          <div class="section-heading"><h2 id="overview-agents">特工概览</h2><span>全部特工 · 按登场次数</span></div>
          <OverviewCarousel :rows="agentRows" label="特工概览" empty="当前没有特工数据。">
            <template #default="{ row, clone }">
              <RouterLink class="overview-rank" :tabindex="clone ? -1 : undefined"
                :to="{name:'agents',query:{eventId:eventId || undefined,season:season || undefined,agent:row.agent},hash:'#agent-evidence-heading'}">
                <span class="rank-number">{{ row.rank }}</span>
                <MediaImage class="overview-agent-icon" group="agents" :media-key="row.agent" fallback="?" />
                <span>
                  <strong>{{ agentLabel(row.agent) }}</strong>
                  <small>{{ number.format(row.picks) }} 次登场</small>
                </span>
                <strong class="rank-value">{{ percent(row.picks, row.samples) }}</strong>
              </RouterLink>
            </template>
          </OverviewCarousel>
        </section>
      </div>
      <section v-if="visibleEvents.length" class="detail-section" aria-labelledby="overview-events">
        <div class="section-heading"><h2 id="overview-events">{{ eventId ? '所选赛事' : '近期赛事' }}</h2></div>
        <ul class="events overview-events">
          <li v-for="item in visibleEvents" :key="item.id" :data-region="item.region">
            <RouterLink class="event-row" :to="{name:'event',params:{eventId:item.id}}">
              <MediaImage class="event-symbol" group="events" :media-key="item.id" :fallback="regions[item.region].short" />
              <span class="event-title"><strong>{{ item.displayName }}</strong><small>{{ shortDate(item.firstDate) }}–{{ shortDate(item.lastDate) }}</small></span>
              <span>{{ item.matches }} 场</span>
            </RouterLink>
          </li>
        </ul>
      </section>
      <p class="metric-note snapshot-line">快照 {{ data.snapshot.snapshotSha.slice(0, 12) }} · {{ snapshotTime.format(new Date(data.snapshot.publishedAtUtc)) }}（北京时间）
        <RouterLink class="text-link" :to="{name:'quality',query:scope}">查看数据说明</RouterLink>
      </p>
    </template>
  </main>
</template>
