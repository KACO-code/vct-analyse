<script setup lang="ts">
import { computed, defineAsyncComponent, nextTick, ref, shallowRef, watch } from 'vue'
import { useRoute, useRouter, type RouteLocationRaw } from 'vue-router'
import { apiQuery, fetchJson, useResource, type EventRow } from './api'
import { agentLabel, mapLabel, queryValue, regions } from './labels'
import type { PlayerPage } from './playerMetrics'
import PlayerAvatar from './PlayerAvatar.vue'
import MediaImage from './MediaImage.vue'
import { graphRegionColors, nodeKey, nodeTypes, type Connection, type GraphNode, type Network, type SceneLink } from './graph'

const GraphCanvas = defineAsyncComponent(() => import('./GraphCanvas.vue'))
const route = useRoute()
const router = useRouter()
const edition = computed(() => queryValue(route.query.season) || '2026')
const region = computed(() => queryValue(route.query.region) || '')
const isPlayers = computed(() => route.query.view === 'players')
const initialType = computed(() => isPlayers.value ? 'player' : (route.query.eventId ? 'event' : 'season'))
const initialId = computed(() => isPlayers.value ? queryValue(route.query.playerId) : queryValue(route.query.eventId) || edition.value)
const search = ref('')
const searchTerm = ref('')
const canvas = ref<InstanceType<typeof GraphCanvas>>()
const webglUnavailable = ref(false)
const autoRotate = ref(false)
const minRotationStep = 2
const maxRotationStep = 8
const rotationStep = ref(4)
const rotationMultiplier = computed(() => rotationStep.value / 4)
const selection = shallowRef<GraphNode>()
const visibleNodes = shallowRef<GraphNode[]>([])
const visibleLinks = shallowRef<SceneLink[]>([])
const branches = new Map<string, Network>()
const rootKey = ref('')
const selectedKey = computed(() => selection.value ? nodeKey(selection.value) : '')
const inspectorNode = computed(() => active.value?.root ?? selection.value)
const notice = ref('')
const maxNodes = 150

function load(node: Pick<GraphNode, 'type' | 'id' | 'eventId' | 'matchId' | 'season'>, signal: AbortSignal) {
  return fetchJson<Network>(apiQuery('graph', {
    type: node.type, id: node.id, eventId: node.type === 'player' || node.type === 'team' ? node.eventId ?? undefined : undefined,
    matchId: node.matchId ?? undefined, season: node.season ?? edition.value,
    region: node.type === 'season' && node.season == null ? region.value || undefined : undefined,
  }), signal)
}

const { data: initial, loading, error, retry } = useResource([initialId, initialType, edition, region], signal =>
  initialId.value ? load({ type: initialType.value, id: initialId.value }, signal) : Promise.resolve(undefined))
const { data: results, loading: searching, error: searchError } = useResource([isPlayers, searchTerm, edition, region], async signal => {
  if (!searchTerm.value) return []
  if (isPlayers.value) {
    const page = await fetchJson<PlayerPage>(apiQuery('players', { q: searchTerm.value, season: edition.value, region: region.value }), signal)
    return page.items.map(p => ({ id: String(p.id), name: p.name, detail: p.maps + ' 张地图' }))
  }
  const events = await fetchJson<EventRow[]>(apiQuery('events', { q: searchTerm.value, season: edition.value, region: region.value }), signal)
  return events.map(event => ({ id: String(event.id), name: event.displayName, detail: event.matches + ' 场系列赛' }))
})
const { data: active, loading: inspecting, error: inspectError, retry: retryInspect } = useResource(selection, async signal => {
  if (!selection.value) return
  const node = selection.value
  const cached = branches.get(nodeKey(node))
  if (cached) return cached
  const branch = await load(node, signal)
  if (!signal.aborted) branches.set(nodeKey(node), branch)
  return branch
})

function spread(node: GraphNode, relations: Connection[]) {
  const nodes = new Map(visibleNodes.value.map(item => [nodeKey(item), item]))
  const links = new Map(visibleLinks.value.map(link => [[link.source, link.target].sort().join('|'), link]))
  const source = nodeKey(node)
  if (!nodes.has(source)) nodes.set(source, node)
  for (const item of relations) {
    const target = nodeKey(item.node)
    if (target === source || (!nodes.has(target) && nodes.size >= maxNodes)) continue
    if (!nodes.has(target)) nodes.set(target, item.node)
    const id = [source, target].sort().join('|')
    if (!links.has(id)) links.set(id, { source, target })
  }
  visibleNodes.value = [...nodes.values()]
  visibleLinks.value = [...links.values()]
  notice.value = nodes.size >= maxNodes ? '已显示 150 个节点，可重置图谱后继续探索。' : ''
}

watch(initial, (network) => {
  selection.value = undefined
  visibleNodes.value = []
  visibleLinks.value = []
  branches.clear()
  notice.value = ''
  if (!network) return
  rootKey.value = nodeKey(network.root)
  branches.set(rootKey.value, network)
  spread(network.root, network.relations)
  selection.value = network.root
})

function reset() {
  if (!initial.value) return
  visibleNodes.value = []
  visibleLinks.value = []
  spread(initial.value.root, initial.value.relations)
  selection.value = initial.value.root
  void nextTick(() => canvas.value?.fit())
}

function select(node: GraphNode) {
  if (selectedKey.value !== nodeKey(node)) selection.value = node
}
function reveal(item: Connection) {
  if (!selection.value) return
  spread(selection.value, [item])
  const next = visibleNodes.value.find(node => nodeKey(node) === nodeKey(item.node))
  if (next) select(next)
}

function chooseView(players: boolean) {
  search.value = ''
  searchTerm.value = ''
  void router.replace({ query: { season: edition.value, view: players ? 'players' : undefined,
    region: region.value === 'International' && players ? undefined : region.value || undefined } })
}
function filter(key: 'season' | 'region', value: string) {
  search.value = ''
  searchTerm.value = ''
  void router.replace({ query: { ...route.query, eventId: undefined, playerId: undefined, [key]: value || undefined } })
}
function openResult(id: string) {
  search.value = ''
  searchTerm.value = ''
  void router.replace({ query: { ...route.query, [isPlayers.value ? 'playerId' : 'eventId']: id } })
}
function detail(node: GraphNode): RouteLocationRaw | undefined {
  const eventId = node.eventId ?? undefined
  switch (node.type) {
    case 'event': return { name: 'event', params: { eventId: node.id } }
    case 'team': return { name: 'team', params: { teamId: node.id }, query: { eventId, season: node.season } }
    case 'player': return { name: 'player', params: { playerId: node.id }, query: { eventId, season: node.season } }
    case 'match': return { name: 'match', params: { matchId: node.id } }
    case 'map': return { name: 'match', params: { matchId: node.matchId }, query: { game: node.id } }
    default: return undefined
  }
}
const detailLink = computed(() => selection.value ? detail(selection.value) : undefined)

function label(node: GraphNode) {
  if (node.type === 'map') return mapLabel(node.name)
  if (node.type === 'region' && node.region) return regions[node.region].name
  return node.name
}
</script>

<template>
  <main class="detail-page graph-page">
    <header class="detail-heading"><h1>全景图谱</h1><p class="original-name">探索赛事、队伍、选手与比赛地图之间的关系。</p></header>
    <div class="graph-controls">
      <div class="chart-switch" role="group" aria-label="图谱类型">
        <button type="button" :aria-pressed="!isPlayers" @click="chooseView(false)">赛事网络</button>
        <button type="button" :aria-pressed="isPlayers" @click="chooseView(true)">选手网络</button>
      </div>
      <div class="detail-filters">
        <label>赛季 <select :value="edition" @change="filter('season', ($event.target as HTMLSelectElement).value)">
          <option v-for="year in ['2026', '2025', '2024']" :key="year">{{ year }}</option>
        </select></label>
        <label>{{ isPlayers ? '搜索赛区' : '起点赛区' }} <select :value="region" @change="filter('region', ($event.target as HTMLSelectElement).value)">
          <option value="">全部赛区</option>
          <template v-for="(item, code) in regions" :key="code">
            <option v-if="!isPlayers || code !== 'International'" :value="code">{{ item.name }}</option>
          </template>
        </select></label>
      </div>
      <form class="graph-search" @submit.prevent="searchTerm = search.trim()">
        <input v-model="search" :aria-label="isPlayers ? '搜索选手' : '搜索赛事'" type="search" maxlength="100"
          :placeholder="isPlayers ? '输入选手昵称' : '输入赛事中英文名称'" @input="!search && (searchTerm = '')" />
        <button class="search-button" type="submit">搜索</button>
      </form>
    </div>
    <section v-if="searchTerm" class="graph-search-results" aria-label="搜索结果">
      <p v-if="searching" role="status">正在搜索…</p>
      <p v-else-if="searchError" role="alert">{{ searchError }}</p>
      <p v-else-if="!results?.length">没有匹配结果。</p>
      <ul v-else><li v-for="item in results" :key="item.id">
        <button type="button" @click="openResult(item.id)"><strong>{{ item.name }}</strong><small>{{ item.detail }}</small></button>
      </li></ul>
    </section>
    <p v-if="loading" class="status" role="status">正在读取关系…</p>
    <p v-else-if="error" class="status" role="alert">{{ error }} <button class="link-button" type="button" @click="retry">重试</button></p>
    <p v-else-if="!initial" class="status">搜索选手并选择结果，查看参赛赛事和代表战队。</p>
    <div v-else class="graph-workspace">
      <section class="graph-panel" aria-label="关系网络">
        <div class="graph-toolbar">
          <strong>{{ visibleNodes.length }} 个节点 · {{ visibleLinks.length }} 条关系</strong>
          <div class="chart-switch">
            <button v-if="!webglUnavailable" type="button" @click="canvas?.fit()">适应画布</button>
            <button v-if="!webglUnavailable" type="button" @click="canvas?.center()">定位节点</button>
            <button v-if="!webglUnavailable" type="button" :aria-pressed="autoRotate" @click="autoRotate = !autoRotate">自动旋转</button>
            <div v-if="!webglUnavailable" class="graph-rotation-speed" role="group" aria-label="自动旋转速度">
              <button type="button" aria-label="降低转速" title="降低转速" :disabled="rotationStep <= minRotationStep"
                @click="rotationStep--">−</button>
              <output>{{ rotationMultiplier }}×</output>
              <button type="button" aria-label="提高转速" title="提高转速" :disabled="rotationStep >= maxRotationStep"
                @click="rotationStep++">+</button>
            </div>
            <button type="button" @click="reset">重置图谱</button>
          </div>
        </div>
        <GraphCanvas v-if="!webglUnavailable" :key="rootKey" ref="canvas" :nodes="visibleNodes" :links="visibleLinks" :selected="selectedKey"
          :auto-rotate="autoRotate" :rotation-multiplier="rotationMultiplier"
          @select="select" @unavailable="webglUnavailable = true" />
        <div v-else class="graph-preview-fallback">
          <p class="metric-note">当前浏览器无法启动 WebGL，可继续使用节点列表。</p>
          <button v-for="node in visibleNodes" :key="nodeKey(node)" type="button" :aria-pressed="selectedKey === nodeKey(node)" @click="select(node)">
            {{ label(node) }} <small>{{ nodeTypes[node.type].label }}</small>
          </button>
        </div>
        <div class="graph-legend">
          <span v-for="(item, key) in nodeTypes" :key="key">
            <template v-if="key === 'region'">
              <i v-for="(color, code) in graphRegionColors" :key="code" :title="regions[code].name" :style="{ backgroundColor: color }"></i>
            </template>
            <i v-else :style="{ backgroundColor: item.color }"></i>{{ item.label }}
          </span>
          <span class="graph-legend-note">赛区按标志配色，有图的节点显示标志或头像。</span>
        </div>
        <p v-if="notice" class="metric-note" role="status">{{ notice }}</p>
      </section>
      <aside v-if="selection && inspectorNode" class="graph-inspector" aria-label="节点详情">
        <p class="scope-label">{{ nodeTypes[selection.type].label }}</p>
        <div class="graph-node-title">
          <PlayerAvatar v-if="selection.type === 'player'" :player-id="Number(selection.id)" />
          <MediaImage v-else-if="selection.type === 'team'" group="teams" :media-key="selection.id" />
          <MediaImage v-else-if="selection.type === 'event'" class="compact-logo" group="events" :media-key="selection.id" />
          <MediaImage v-else-if="selection.type === 'region' && selection.region" group="regions" :media-key="selection.region" />
          <h2>{{ label(inspectorNode) }}</h2>
        </div>
        <p class="metric-note" v-if="inspectorNode.summary">{{ inspectorNode.summary }}</p>
        <div class="graph-node-actions">
          <RouterLink v-if="detailLink" class="action-link" :to="detailLink">打开{{ nodeTypes[selection.type].label }}详情</RouterLink>
          <button v-if="active?.relations.length" class="action-link secondary-action" type="button" @click="spread(selection!, active.relations)">展开一跳</button>
        </div>
        <div class="section-heading"><h3>直接关系</h3><span v-if="active">{{ active.relations.length }} 条</span></div>
        <p v-if="inspecting" class="metric-note" role="status">正在查找相邻节点…</p>
        <p v-else-if="inspectError" class="metric-note" role="alert">{{ inspectError }} <button class="link-button" type="button" @click="retryInspect">重试</button></p>
        <ul v-else-if="active?.relations.length" class="graph-neighbors">
          <li v-for="item in active.relations" :key="item.relation + nodeKey(item.node)">
            <button type="button" @click="reveal(item)">
              <strong>{{ label(item.node) }}</strong>
              <small>{{ item.relation }}<template v-if="item.node.summary"> · {{ item.relation === '该图出场' ? agentLabel(item.node.summary) : item.node.summary }}</template></small>
            </button>
          </li>
        </ul>
        <p v-else class="metric-note">当前范围内没有可展开的节点。</p>
      </aside>
    </div>
  </main>
</template>
