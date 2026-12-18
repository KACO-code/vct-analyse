<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { fetchJson, type EventRow, type Region } from './api'
import { queryValue, regions, shortDate } from './labels'
import type { PlayerPage } from './playerMetrics'
import PlayerAvatar from './PlayerAvatar.vue'
import MediaImage from './MediaImage.vue'
import RegionLabel from './RegionLabel.vue'

const route = useRoute()
const router = useRouter()
const isPlayers = computed(() => route.name === 'players')
const seasons = ['', '2026', '2025', '2024']
const season = computed(() => queryValue(route.query.season) || '')
const region = computed(() => queryValue(route.query.region) as Region | undefined)
const regionOptions = computed(() => (Object.keys(regions) as Region[]).filter(code => !isPlayers.value || code !== 'International'))
const query = computed(() => queryValue(route.query.q) || '')
const page = computed(() => Math.max(1, Number(queryValue(route.query.page)) || 1))
const draft = ref(query.value)
const refresh = ref(0)
const loading = ref(true)
const failed = ref(false)
const events = ref<EventRow[]>([])
const players = ref<PlayerPage>({ items: [], total: 0, pageSize: 24 })
const hasNext = computed(() => page.value * players.value.pageSize < players.value.total)
const totals = computed(() => ({
  matches: events.value.reduce((count, event) => count + event.matches, 0),
  maps: events.value.reduce((count, event) => count + event.maps, 0),
}))
const number = new Intl.NumberFormat('zh-CN')
function filters(values: Record<string, string | undefined>) {
  void router.replace({ query: { ...route.query, ...values } })
}

function search() {
  filters({ page: undefined, q: draft.value.trim() || undefined })
}

watch([isPlayers, query], () => { draft.value = query.value })

watch([isPlayers, season, region, query, page, refresh], async (_, __, cleanup) => {
  const controller = new AbortController()
  cleanup(() => controller.abort())
  loading.value = true
  failed.value = false
  const params = new URLSearchParams()
  if (season.value) params.set('season', season.value)
  if (query.value) params.set('q', query.value)
  if (region.value) params.set('region', region.value)
  try {
    if (isPlayers.value) {
      params.set('page', String(page.value))
      players.value = await fetchJson<PlayerPage>('/api/players?' + params, controller.signal)
    } else {
      events.value = await fetchJson<EventRow[]>('/api/events?' + params, controller.signal)
    }
  } catch {
    if (!controller.signal.aborted) failed.value = true
  } finally {
    if (!controller.signal.aborted) loading.value = false
  }
}, { immediate: true })

</script>

<template>
    <main>
      <div class="masthead">
        <div>
          <p class="period">2024–2026 赛季</p>
          <h1>{{ isPlayers ? '职业选手' : '职业赛事' }}</h1>
        </div>
        <dl v-if="!isPlayers && !loading && !failed" class="totals">
          <div><dt>赛事</dt><dd>{{ number.format(events.length) }}</dd></div>
          <div><dt>系列赛</dt><dd>{{ number.format(totals.matches) }}</dd></div>
          <div><dt>比赛地图</dt><dd>{{ number.format(totals.maps) }}</dd></div>
        </dl>
      </div>

      <section class="catalog" :aria-busy="loading">
        <div class="regions" role="group" aria-label="筛选赛区">
          <button type="button" :aria-pressed="!region" @click="filters({ region: undefined, page: undefined })">全部赛区</button>
          <button v-for="code in regionOptions" :key="code" type="button"
            :data-region="code" :aria-pressed="region === code" @click="filters({ region: code, page: undefined })">
            <RegionLabel :code="code" />
          </button>
        </div>
        <form class="filters" @submit.prevent="search">
          <label class="season-select">
            <span>赛季</span>
            <select :value="season" @change="filters({ season: ($event.target as HTMLSelectElement).value || undefined, page: undefined })">
              <option v-for="year in seasons" :key="year" :value="year">{{ year || '全部赛季' }}</option>
            </select>
          </label>
          <label class="search-box">
            <span class="sr-only">{{ isPlayers ? '选手昵称' : '赛事名称' }}</span>
            <input v-model="draft" type="search" maxlength="100"
              :placeholder="isPlayers ? '搜索选手昵称' : '搜索赛事中英文名称'"
              @search="!draft && search()" />
          </label>
          <button class="search-button" type="submit">搜索</button>
        </form>

        <p v-if="loading" class="status" role="status">正在读取数据…</p>
        <p v-else-if="failed" class="status" role="alert">
          读取数据失败。<button class="link-button" type="button" @click="refresh++">重试</button>
        </p>
        <p v-else-if="isPlayers ? !players.items.length : !events.length" class="status" role="status">
          没有符合条件的{{ isPlayers ? '选手' : '赛事' }}。
        </p>

        <template v-else-if="isPlayers">
          <p class="result-count">找到 {{ number.format(players.total) }} 位选手</p>
          <ul class="players" aria-label="选手列表">
            <li v-for="player in players.items" :key="player.id">
              <RouterLink class="player-row" :to="{name:'player',params:{playerId:player.id}}">
              <PlayerAvatar :player-id="player.id" />
              <div class="player-row-text">
                <h2>{{ player.name }}</h2>
                <p>{{ player.events }} 项赛事 · {{ player.maps }} 张地图</p>
                <p class="region-legend"><RegionLabel v-for="code in player.regions" :key="code" :code="code" /></p>
              </div>
              </RouterLink>
            </li>
          </ul>
          <div class="pagination" aria-label="选手列表分页">
            <button type="button" :disabled="page === 1" @click="filters({ page: String(page - 1) })">上一页</button>
            <span>第 {{ page }} 页</span>
            <button type="button" :disabled="!hasNext" @click="filters({ page: String(page + 1) })">下一页</button>
          </div>
        </template>

        <ul v-else class="events" aria-label="赛事列表">
          <li v-for="event in events" :key="event.id" :data-region="event.region">
            <RouterLink class="event-row" :to="{ name: 'event', params: { eventId: event.id } }">
            <MediaImage class="event-symbol" group="events" :media-key="event.id" :fallback="regions[event.region]?.short || 'VCT'" />
            <div class="event-title">
              <h2>{{ event.displayName }}</h2>
              <p>{{ regions[event.region]?.name || event.region }} · {{ shortDate(event.firstDate) }}–{{ shortDate(event.lastDate) }}</p>
            </div>
            <dl class="event-stats">
              <div><dt>系列赛</dt><dd>{{ event.matches }}</dd></div>
              <div><dt>地图</dt><dd>{{ event.maps }}</dd></div>
            </dl>
            </RouterLink>
          </li>
        </ul>
      </section>
    </main>
</template>
