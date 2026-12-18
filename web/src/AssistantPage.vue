<script setup lang="ts">
import { computed, onBeforeUnmount, ref, shallowRef } from 'vue'
import { useRoute } from 'vue-router'
import { apiQuery, fetchJson, useResource, type EventRow, type Team, type Usage } from './api'
import { agentLabel, mapLabel, patchLabel, queryValue } from './labels'
import { analysisTypes, number, readRecords, writeRecords, type AnalysisRecord, type Answer, type Ask, type Intent } from './analysisData'
import type { Performance } from './playerMetrics'

const route = useRoute()
const restoredId = queryValue(route.query.record)
let restored: AnalysisRecord | undefined
const restoreError = ref('')
if (restoredId) {
  try {
    restored = readRecords().find(row => row.id === restoredId)
    if (!restored) restoreError.value = '没有找到这条分析记录。'
  } catch {
    restoreError.value = '当前浏览器无法读取分析记录。'
  }
}
const initial = restored?.request
const intent = ref<Intent>(initial?.intent ?? 'event')
const question = ref(initial?.question ?? analysisTypes.event.question)
const season = ref(String(initial?.season ?? queryValue(route.query.season) ?? ''))
const eventId = ref(String(initial?.eventId ?? queryValue(route.query.eventId) ?? ''))
const first = ref(String(initial?.playerIds?.[0] ?? ''))
const second = ref(String(initial?.playerIds?.[1] ?? ''))
const teamId = ref(String(initial?.teamId ?? ''))
const agent = ref(initial?.agent ?? '')
const map = ref(initial?.map ?? '')
const patch = ref(initial?.patch ?? '')
const useModel = ref(initial?.useModel ?? false)
const scope = computed(() => ({ season: season.value, eventId: eventId.value }))
const { data: events, error: eventsError, loading: eventsLoading, retry: retryEvents } = useResource(season,
  signal => fetchJson<EventRow[]>(apiQuery('events', { season: season.value }), signal))
const { data: usage, error: usageError, loading: usageLoading, retry: retryUsage } = useResource([intent, scope],
  signal => intent.value === 'agent' || (intent.value === 'players' && eventId.value)
    ? fetchJson<Usage>(apiQuery('agents/usage', scope.value), signal) : Promise.resolve(undefined))
const { data: choices, error: playersError, loading: playersLoading, retry: retryPlayers } = useResource([intent, eventId],
  signal => intent.value === 'players' && eventId.value
    ? fetchJson<Performance[]>(apiQuery('players/compare', { eventId: eventId.value }), signal) : Promise.resolve([]))
const { data: teams, error: teamsError, loading: teamsLoading, retry: retryTeams } = useResource([intent, scope],
  signal => intent.value === 'team' ? fetchJson<Team[]>(apiQuery('teams', scope.value), signal) : Promise.resolve([]))
const agents = computed(() => [...new Set(usage.value?.picks.map(row => row.agent))]
  .sort((a, b) => agentLabel(a).localeCompare(agentLabel(b), 'zh-CN')))
const pending = ref(false)
const error = ref('')
const saveStatus = ref('')
const answer = shallowRef<AnalysisRecord | undefined>(restored)
const saved = ref(Boolean(restored))
let controller: AbortController | undefined
onBeforeUnmount(() => controller?.abort())

function clearAnswer() {
  controller?.abort()
  pending.value = false
  error.value = ''
  saveStatus.value = ''
  answer.value = undefined
  saved.value = false
}
function changeIntent(value: Intent) {
  if (value === intent.value) return
  intent.value = value
  question.value = analysisTypes[value].question
  map.value = ''
  patch.value = ''
  clearAnswer()
}
function changeScope() {
  first.value = second.value = teamId.value = agent.value = map.value = patch.value = ''
  clearAnswer()
}
const canSubmit = computed(() => question.value.trim().length > 0 && (!eventId.value || !eventsLoading.value)
  && (intent.value !== 'players' || (Boolean(eventId.value && first.value && second.value) && first.value !== second.value))
  && (intent.value !== 'agent' || Boolean(agent.value))
  && (intent.value !== 'team' || Boolean(teamId.value)))

async function ask() {
  if (!canSubmit.value || pending.value) return
  clearAnswer()
  controller = new AbortController()
  const { signal } = controller
  pending.value = true
  const request: Ask = {
    intent: intent.value,
    question: question.value.trim(),
    season: season.value ? Number(season.value) : undefined,
    eventId: eventId.value ? Number(eventId.value) : undefined,
    playerIds: intent.value === 'players' ? [Number(first.value), Number(second.value)] : undefined,
    teamId: intent.value === 'team' ? Number(teamId.value) : undefined,
    agent: intent.value === 'agent' ? agent.value : undefined,
    map: ['players', 'agent'].includes(intent.value) ? map.value || undefined : undefined,
    patch: intent.value === 'agent' ? patch.value || undefined : undefined,
    useModel: useModel.value,
  }
  const label = events.value?.find(event => String(event.id) === eventId.value)?.displayName
    || (season.value ? season.value + ' 赛季' : '全部赛季')
  const scopeLabel = [label, request.map ? mapLabel(request.map) : '', request.patch ? patchLabel(request.patch) : '']
    .filter(Boolean).join(' · ')
  try {
    const response = await fetch('/api/assistant/ask', {
      method: 'POST', signal, headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(request),
    })
    if (!response.ok) {
      const body = response.status === 400 ? await response.json().catch(() => null) : null
      throw new Error(body?.message || '查询失败，请检查筛选条件或重试。')
    }
    const result: Answer = await response.json()
    if (!signal.aborted) answer.value = { id: crypto.randomUUID(), savedAt: '', scope: scopeLabel, request, answer: result }
  } catch (failure) {
    if (!signal.aborted) error.value = failure instanceof Error && failure.message !== 'Failed to fetch'
      ? failure.message : '查询失败，请检查连接后重试。'
  } finally {
    if (!signal.aborted) pending.value = false
  }
}

function save() {
  if (!answer.value || saved.value) return
  try {
    const entry = { ...answer.value, savedAt: new Date().toISOString() }
    const records = readRecords()
    if (!records.some(row => row.id === entry.id)) writeRecords([entry, ...records])
    saved.value = true
    saveStatus.value = '已保存到分析记录。'
  } catch {
    saveStatus.value = '保存失败。请检查浏览器存储设置或可用空间。'
  }
}
</script>

<template>
  <main class="detail-page">
    <header class="detail-heading">
      <h1>问数</h1><p class="original-name">从 VCT 快照查询比赛数据，打开证据复核结果。</p>
    </header>
    <p v-if="restoreError" role="alert" class="metric-note">{{ restoreError }}</p>
    <div class="analysis-workspace">
      <form class="analysis-form" @submit.prevent="ask">
        <div class="section-heading"><h2>查询条件</h2></div>
        <div class="chart-switch" role="group" aria-label="分析类型">
          <button v-for="(type, key) in analysisTypes" :key="key" type="button" :aria-pressed="intent === key" @click="changeIntent(key)">{{ type.label }}</button>
        </div>
        <div class="analysis-fields">
          <label>问题 <input v-model="question" required maxlength="200" aria-describedby="question-scope" @input="clearAnswer" /></label>
          <p id="question-scope" class="metric-note">查询按所选分析类型和筛选条件执行。</p>
          <div class="analysis-field-pair">
            <label>赛季 <select v-model="season" @change="eventId = ''; changeScope()">
              <option value="">全部赛季</option><option v-for="year in [2026, 2025, 2024]" :key="year">{{ year }}</option>
            </select></label>
            <label>赛事 <select v-model="eventId" :disabled="!events" @change="changeScope">
              <option value="">{{ intent === 'players' ? '请选择赛事' : '全部赛事' }}</option>
              <option v-for="event in events" :key="event.id" :value="String(event.id)">{{ event.displayName }}</option>
            </select></label>
          </div>
          <p v-if="eventsError" class="metric-note" role="alert">赛事列表读取失败。<button type="button" class="link-button" @click="retryEvents">重试</button></p>
          <template v-if="intent === 'players'">
            <p v-if="!eventId" class="metric-note">先选择一项赛事，再选择两位参赛选手。</p>
            <div v-else class="analysis-field-pair">
              <label>选手 A <select v-model="first" :disabled="playersLoading" @change="clearAnswer">
                <option value="">请选择</option>
                <option v-for="row in choices" :key="row.id" :value="String(row.id)" :disabled="String(row.id) === second">{{ row.name }}</option>
              </select></label>
              <label>选手 B <select v-model="second" :disabled="playersLoading" @change="clearAnswer">
                <option value="">请选择</option>
                <option v-for="row in choices" :key="row.id" :value="String(row.id)" :disabled="String(row.id) === first">{{ row.name }}</option>
              </select></label>
            </div>
            <p v-if="playersError" class="metric-note" role="alert">选手读取失败。<button type="button" class="link-button" @click="retryPlayers">重试</button></p>
          </template>
          <template v-if="intent === 'agent'">
            <label>特工 <select v-model="agent" :disabled="usageLoading" @change="clearAnswer">
              <option value="">请选择</option>
              <option v-for="key in agents" :key="key" :value="key">{{ agentLabel(key) }}</option>
            </select></label>
            <label>版本 <select v-model="patch" :disabled="usageLoading" @change="clearAnswer">
              <option value="">全部版本</option>
              <option v-for="version in usage?.patches" :key="version" :value="version">{{ patchLabel(version) }}</option>
            </select></label>
          </template>
          <label v-if="intent === 'agent' || (intent === 'players' && eventId)">地图 <select v-model="map" :disabled="usageLoading" @change="clearAnswer">
            <option value="">全部地图</option>
            <option v-for="row in usage?.maps" :key="row.mapName" :value="row.mapName">{{ mapLabel(row.mapName) }}</option>
          </select></label>
          <p v-if="usageError" class="metric-note" role="alert">特工与地图选项读取失败。<button type="button" class="link-button" @click="retryUsage">重试</button></p>
          <template v-if="intent === 'team'">
            <label>战队 <select v-model="teamId" :disabled="teamsLoading" @change="clearAnswer">
              <option value="">请选择</option><option v-for="row in teams" :key="row.id" :value="String(row.id)">{{ row.name }}</option>
            </select></label>
            <p v-if="teamsError" class="metric-note" role="alert">战队读取失败。<button type="button" class="link-button" @click="retryTeams">重试</button></p>
          </template>
          <label class="model-choice"><input v-model="useModel" type="checkbox" @change="clearAnswer" /> 请求模型解读</label>
        </div>
        <button class="search-button" :disabled="!canSubmit || pending" type="submit">{{ pending ? '查询中…' : '查询' }}</button>
      </form>

      <section class="analysis-result" aria-labelledby="answer-heading">
        <div class="section-heading"><h2 id="answer-heading">查询结果</h2></div>
        <p v-if="pending" class="metric-note" role="status">正在查询快照数据…</p>
        <p v-else-if="error" class="metric-note" role="alert">{{ error }}</p>
        <template v-else-if="answer">
          <p class="metric-note">{{ answer.scope }} · {{ analysisTypes[answer.request.intent].label }}</p>
          <p class="analysis-conclusion">{{ answer.answer.conclusion }}</p>
          <dl class="method-list">
            <div><dt>样本量</dt><dd>{{ number.format(answer.answer.samples) }} {{ answer.answer.sampleUnit }}</dd></div>
            <div><dt>指标口径</dt><dd>{{ answer.answer.metric }}</dd></div>
            <div><dt>快照</dt><dd><code>{{ answer.answer.snapshot.snapshotSha.slice(0, 12) }}</code></dd></div>
          </dl>
          <details v-if="answer.answer.explanation" class="model-explanation" open>
            <summary>模型解读</summary>
            <ul>
              <li v-for="(line, index) in answer.answer.explanation.split(/\r?\n/).map(text => text.trim()).filter(Boolean)" :key="index">
                {{ line.replace(/^(?:[-*•]|\d+[.、)]|[一二三四五]、)\s*/, '') }}
              </li>
            </ul>
          </details>
          <p v-else-if="answer.request.useModel" class="metric-note">
            {{ answer.answer.mode === 'fallback' ? '模型暂时不可用，已返回快照查询结果。' : '当前显示快照查询结果。' }}
          </p>
          <div class="overview-links">
            <RouterLink class="action-link" :to="answer.answer.evidence.path">{{ answer.answer.evidence.label }}</RouterLink>
            <button class="action-link secondary-action" type="button" :disabled="saved" @click="save">{{ saved ? '已保存' : '保存分析' }}</button>
          </div>
          <p v-if="saveStatus" class="metric-note" role="status">{{ saveStatus }} <RouterLink v-if="saved" class="text-link" to="/records">查看记录</RouterLink></p>
        </template>
        <p v-else class="metric-note">选好分析类型与统计范围后，点击查询。</p>
      </section>
    </div>
  </main>
</template>
