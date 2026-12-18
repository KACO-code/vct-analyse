<script setup lang="ts">
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { apiQuery, fetchJson, useResource, type EventRow } from './api'
import { queryValue } from './labels'
import { number, snapshotTime, type Quality, type QualityRow } from './analysisData'

const route = useRoute()
const router = useRouter()
const season = computed(() => queryValue(route.query.season) || '')
const eventId = computed(() => queryValue(route.query.eventId) || '')
const { data: choices, error: choicesError, retry: retryChoices } = useResource(season,
  signal => fetchJson<EventRow[]>(apiQuery('events', {season: season.value}), signal))
const { data, loading, error, retry } = useResource([season, eventId],
  signal => fetchJson<Quality>(apiQuery('quality', {season: season.value, eventId: eventId.value}), signal))
const summary = computed(() => {
  const sum = (metric: keyof Pick<QualityRow, 'matches' | 'maps' | 'missingPatch' | 'missingRounds' | 'mismatchedRounds' | 'missingEconomy'>) =>
    (data.value?.events || []).reduce((total, row) => total + row[metric], 0)
  return [
    { label: '缺少版本的系列赛', count: sum('missingPatch'), total: sum('matches') },
    { label: '缺少回合明细的地图', count: sum('missingRounds'), total: sum('maps') },
    { label: '回合数不符的地图', count: sum('mismatchedRounds'), total: sum('maps') },
    { label: '缺少经济数据的地图', count: sum('missingEconomy'), total: sum('maps') },
  ]
})

function change(key: 'season' | 'eventId', value: string) {
  void router.replace({ query: { ...route.query, ...(key === 'season' ? { eventId: undefined } : {}), [key]: value || undefined } })
}
</script>

<template>
  <main class="detail-page">
    <header class="detail-heading"><h1>数据说明</h1><p class="original-name">查看快照版本、指标口径与每项赛事的数据覆盖情况。</p></header>
    <div class="detail-filters">
      <label>赛季 <select :value="season" @change="change('season', ($event.target as HTMLSelectElement).value)">
        <option value="">全部赛季</option><option v-for="year in [2026, 2025, 2024]" :key="year">{{ year }}</option>
      </select></label>
      <label>赛事 <select :value="eventId" :disabled="!choices" @change="change('eventId', ($event.target as HTMLSelectElement).value)">
        <option value="">全部赛事</option><option v-for="event in choices" :key="event.id" :value="event.id">{{ event.displayName }}</option>
      </select></label>
    </div>
    <p v-if="choicesError" class="metric-note" role="alert">{{ choicesError }} <button class="link-button" @click="retryChoices">重试赛事列表</button></p>
    <p v-if="loading" class="status" role="status">正在读取数据质量…</p>
    <p v-else-if="error" class="status" role="alert">{{ error }} <button class="link-button" @click="retry">重试</button></p>
    <template v-else-if="data">
      <p class="metric-note snapshot-line">快照 <code :title="data.snapshot.snapshotSha">{{ data.snapshot.snapshotSha.slice(0, 12) }}</code>
        · 发布时间 {{ snapshotTime.format(new Date(data.snapshot.publishedAtUtc)) }}（北京时间） · 来源记录 {{ number.format(data.snapshot.sourceRows) }} 条</p>
      <dl class="overview-totals">
        <div v-for="row in summary" :key="row.label"><dt>{{ row.label }}</dt><dd>{{ number.format(row.count) }} <small>／ {{ number.format(row.total) }}</small></dd></div>
      </dl>
      <div class="section-heading"><h2>赛事覆盖</h2><span>{{ data.events.length }} 项赛事</span></div>
      <p class="metric-note">缺失类别可能在同一张地图上同时出现。</p>
      <div v-if="data.events.length" class="table-wrap">
        <table class="data-table">
          <thead><tr><th>赛事</th><th>系列赛</th><th>缺少版本</th><th>地图</th><th>缺回合明细</th><th>回合数不符</th><th>缺经济数据</th></tr></thead>
          <tbody><tr v-for="row in data.events" :key="row.id">
            <td><RouterLink class="text-link" :to="{name:'event',params:{eventId:row.id}}">{{ row.name }}</RouterLink></td>
            <td>{{ row.matches }}</td><td>{{ row.missingPatch }}</td><td>{{ row.maps }}</td>
            <td>{{ row.missingRounds }}</td><td>{{ row.mismatchedRounds }}</td><td>{{ row.missingEconomy }}</td>
          </tr></tbody>
        </table>
      </div>
      <p v-else class="metric-note">当前范围没有赛事质量记录。</p>
    </template>
    <section class="detail-section">
      <div class="section-heading"><h2>指标口径</h2></div>
      <dl class="method-list">
        <div><dt>数据范围</dt><dd>收录发布快照中的 2024–2026 VCT 赛事。比赛和选手统计以该快照为准。</dd></div>
        <div><dt>选手指标</dt><dd>ACS、ADR、KAST 和 Rating 分别按该指标有值的回合加权。K/D 为击杀总数除以死亡总数。雷达图使用所选赛事及地图范围内的百分位。</dd></div>
        <div><dt>特工登场率</dt><dd>登场次数除以有效阵容数。每支队伍在每张地图上计一套阵容，有效阵容包含五位不同选手和五个不同特工。</dd></div>
        <div><dt>战队胜率</dt><dd>系列赛胜率和地图胜率各自采用对应的胜场及有效样本。</dd></div>
      </dl>
    </section>
  </main>
</template>
