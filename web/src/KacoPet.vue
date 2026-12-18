<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { Crown, Grip, RotateCcw, Send, X } from '@lucide/vue'
import { useRoute, type RouteLocationRaw } from 'vue-router'
import { mapLabel, queryValue } from './labels'

type Link = { type: 'team' | 'player' | 'event' | 'match' | 'web'; id: string; label: string; eventId: number | null; gameId?: string | null; url?: string | null }
type MapLine = { id: string; name: string; kills: number | null; deaths: number | null; assists: number | null; acs: number | null }
type MetricReference = { metric: string; value: string; median: string; percentile: number | null }
type EventOption = { id: number; label: string }
type Reply = {
  kind: 'agent' | 'champion' | 'performance' | 'identity' | 'wave' | 'clarify'
  text: string
  eventId: number | null
  roster: Link[]
  maps: MapLine[]
  links: Link[]
  suggestions: string[]
  mode: 'agent' | 'model' | 'fallback' | 'snapshot' | 'research'
  explanation: string | null
  comparisons: MetricReference[]
  eventOptions: EventOption[]
}
type Turn = { question: string; eventId?: number; selectedEvent?: EventOption; reply?: Reply; failed?: boolean; retry?: boolean }
type Position = { x: number; y: number }

const route = useRoute()
const open = ref(false)
const draft = ref('')
const turns = ref<Turn[]>([])
const busy = ref(false)
const mood = ref<string>('idle')
const eventContext = ref<number>()
const dock = ref<HTMLElement>()
const trigger = ref<HTMLButtonElement>()
const input = ref<HTMLInputElement>()
const log = ref<HTMLElement>()
const position = ref<Position>()
const viewport = ref({ width: document.documentElement.clientWidth, height: window.innerHeight })
const storageKey = 'vct.kaco.position'
const prompts = ['2024 全球冠军赛冠军是谁？', '康康和 Meteor 在曼谷大师赛打得有什么区别？']
const narrow = computed(() => viewport.value.width <= 640)
const petSize = { width: 62, height: 66 }
const margin = 10
const size = computed(() => open.value ? {
  width: Math.min(390, viewport.value.width - margin * 2),
  height: Math.min(540, viewport.value.height - (narrow.value ? 100 : margin * 2)),
} : petSize)
const dragging = ref(false)
let gesture: { id: number; startX: number; startY: number; origin: Position; launcher: boolean } | undefined
let suppressClick = false
let controller: AbortController | undefined

function bounded(point: Position, { width, height }: typeof petSize): Position {
  return {
    x: Math.max(margin, Math.min(point.x, viewport.value.width - width - margin)),
    y: Math.max(margin, Math.min(point.y, viewport.value.height - height - margin)),
  }
}
const dockStyle = computed(() => {
  const anchor = bounded(position.value ?? {
    x: viewport.value.width - petSize.width - 22,
    y: viewport.value.height - petSize.height - 18,
  }, petSize)
  const { width, height } = size.value
  const { x, y } = bounded({ x: anchor.x + petSize.width - width, y: anchor.y + petSize.height - height }, size.value)
  return { left: x + 'px', top: y + 'px', width: width + 'px', height: height + 'px' }
})

function resize() {
  viewport.value = { width: document.documentElement.clientWidth, height: window.innerHeight }
}
onMounted(() => {
  window.addEventListener('resize', resize)
  try {
    const saved = JSON.parse(localStorage.getItem(storageKey) || 'null')
    if (saved && Number.isFinite(saved.x) && Number.isFinite(saved.y)) position.value = saved
  } catch { /* The default dock still works. */ }
})
onBeforeUnmount(() => {
  window.removeEventListener('resize', resize)
  controller?.abort()
})
watch(() => route.path, () => { open.value = false })

function pointerDown(event: PointerEvent, launcher = false) {
  if (!dock.value || gesture || event.button !== 0 || !event.isPrimary) return
  if (!launcher && (event.target as Element).closest('button')) return
  const rect = dock.value.getBoundingClientRect()
  gesture = { id: event.pointerId, startX: event.clientX, startY: event.clientY, origin: { x: rect.left, y: rect.top }, launcher }
  suppressClick = false
  ;(event.currentTarget as HTMLElement).setPointerCapture(event.pointerId)
}
function pointerMove(event: PointerEvent) {
  if (!gesture || event.pointerId !== gesture.id) return
  const dx = event.clientX - gesture.startX
  const dy = event.clientY - gesture.startY
  if (!dragging.value && Math.hypot(dx, dy) < 5) return
  dragging.value = true
  const { x, y } = bounded({ x: gesture.origin.x + dx, y: gesture.origin.y + dy }, size.value)
  position.value = { x: x + size.value.width - petSize.width, y: y + size.value.height - petSize.height }
}
function pointerEnd(event: PointerEvent) {
  if (!gesture || event.pointerId !== gesture.id) return
  suppressClick = event.type === 'pointerup' && gesture.launcher && dragging.value
  if (dragging.value && position.value) {
    try { localStorage.setItem(storageKey, JSON.stringify(position.value)) } catch { /* Position remains available in memory. */ }
  }
  dragging.value = false
  gesture = undefined
}

async function scrollToLatest() {
  await nextTick()
  if (log.value) log.value.scrollTop = log.value.scrollHeight
}
async function show(event: MouseEvent) {
  const wasDragged = suppressClick && event.detail !== 0
  suppressClick = false
  if (wasDragged) return
  open.value = true
  await scrollToLatest()
  if (!narrow.value) input.value?.focus()
}
async function close() {
  if (!open.value) return
  open.value = false
  await nextTick()
  trigger.value?.focus({ preventScroll: true })
}
function clear() {
  eventContext.value = undefined
  turns.value = []
  draft.value = ''
  mood.value = 'idle'
  input.value?.focus()
}
function pageEvent() {
  const value = route.name === 'event' ? route.params.eventId : queryValue(route.query.eventId)
  return typeof value === 'string' && /^\d+$/.test(value) ? Number(value) : undefined
}

async function send(question = draft.value, retryIndex?: number, selectedEvent?: EventOption) {
  const text = question.trim()
  if (!text || text.length > 240 || busy.value) return
  if (!narrow.value) input.value?.focus({ preventScroll: true })
  draft.value = ''
  let index = retryIndex ?? turns.value.length
  if (retryIndex == null && index >= 24) {
    turns.value.shift()
    index--
  }
  const previous = retryIndex == null ? undefined : turns.value[retryIndex]
  const turn: Turn = {
    question: text,
    eventId: previous ? previous.eventId : eventContext.value ?? pageEvent(),
    selectedEvent: previous?.selectedEvent ?? selectedEvent,
  }
  const history = turns.value.slice(0, index)
    .flatMap(past => past.reply && (!selectedEvent || past.reply.eventOptions.length === 0)
      ? [{ question: past.question, answer: past.reply.text }] : [])
    .slice(-5)
  turns.value[index] = turn
  busy.value = true
  mood.value = 'thinking'
  void scrollToLatest()
  controller = new AbortController()
  const { signal } = controller
  try {
    const response = await fetch('/api/kaco/chat', {
      method: 'POST', headers: { 'Content-Type': 'application/json' }, signal,
      body: JSON.stringify({ question: text, eventId: turn.eventId, selectedEventId: turn.selectedEvent?.id, history }),
    })
    if (!response.ok) throw new Error('KACO request failed')
    const reply: Reply = await response.json()
    turns.value[index] = { ...turn, reply, retry: reply.mode === 'fallback' }
    if (reply.eventId) eventContext.value = reply.eventId
    mood.value = reply.kind
  } catch {
    if (!signal.aborted) {
      turns.value[index] = { ...turn, failed: true, retry: true }
      mood.value = 'clarify'
    }
  } finally {
    if (!signal.aborted) {
      busy.value = false
      void scrollToLatest()
    }
  }
}

function target(link: Link): RouteLocationRaw {
  if (link.type === 'team') return { name: 'team', params: { teamId: link.id }, query: { eventId: link.eventId } }
  if (link.type === 'player') return { name: 'player', params: { playerId: link.id }, query: { eventId: link.eventId } }
  if (link.type === 'match') return { name: 'match', params: { matchId: link.id }, query: { game: link.gameId } }
  return { name: 'event', params: { eventId: link.id } }
}
</script>

<template>
  <div ref="dock" class="kaco-dock" :class="{ 'kaco-dragging': dragging }" :style="dockStyle" @keydown.esc.stop="close">
    <button v-if="!open" ref="trigger" class="kaco-trigger" type="button" aria-label="KACO 对话" aria-haspopup="dialog"
      @pointerdown="pointerDown($event, true)" @pointermove="pointerMove" @pointerup="pointerEnd"
      @pointercancel="pointerEnd" @lostpointercapture="pointerEnd" @click="show">
      <span class="kaco-robot" :class="'kaco-' + mood" aria-hidden="true">
        <span class="kaco-antenna"></span><span class="kaco-head"><span class="kaco-visor"><i></i><i></i></span></span>
      </span>
      <span class="kaco-name">KACO</span>
    </button>

    <section v-else id="kaco-panel" class="kaco-panel" role="dialog" aria-labelledby="kaco-title">
      <header class="kaco-panel-head" title="拖动标题栏移动对话框"
        @pointerdown="pointerDown($event)" @pointermove="pointerMove" @pointerup="pointerEnd"
        @pointercancel="pointerEnd" @lostpointercapture="pointerEnd">
        <div class="kaco-panel-brand">
          <span class="kaco-robot" :class="'kaco-' + mood" aria-hidden="true">
            <span class="kaco-antenna"></span><span class="kaco-head"><span class="kaco-visor"><i></i><i></i></span></span>
          </span>
          <div><h2 id="kaco-title">KACO</h2><p>VCT 观赛助手</p></div>
        </div>
        <Grip class="kaco-grip" :size="17" aria-hidden="true" />
        <div class="kaco-actions">
          <button v-if="turns.length" type="button" :disabled="busy" aria-label="新对话" title="新对话" @click="clear"><RotateCcw :size="17" /></button>
          <button type="button" aria-label="关闭对话" title="关闭对话" @click="close"><X :size="19" /></button>
        </div>
      </header>
      <div ref="log" class="kaco-log" role="log" aria-label="KACO 对话记录">
        <div v-if="!turns.length" class="kaco-welcome">
          <p>可以问我 VCT 赛果和选手数据，也可以聊其他话题或让我联网查资料。</p>
          <button v-for="prompt in prompts" :key="prompt" type="button" @click="send(prompt)">{{ prompt }}</button>
        </div>
        <div v-for="(turn, index) in turns" :key="index" class="kaco-turn">
          <p class="kaco-user">{{ turn.selectedEvent?.label ?? turn.question }}</p>
          <template v-if="turn.reply">
            <div v-if="turn.reply.kind === 'champion' && turn.reply.links[0]" class="kaco-champion">
              <Crown :size="16" aria-hidden="true" />
              <RouterLink :to="target(turn.reply.links[0])" @click="close">{{ turn.reply.links[0].label }}</RouterLink>
            </div>
            <p class="kaco-answer">{{ turn.reply.text }}</p>
            <dl v-if="turn.reply.comparisons.length" class="kaco-comparisons">
              <div v-for="metric in turn.reply.comparisons" :key="metric.metric">
                <dt>{{ metric.metric }}</dt>
                <dd>{{ metric.value }}
                  <small v-if="metric.percentile != null">赛事中位数 {{ metric.median }} · 第 {{ metric.percentile }} 百分位</small>
                  <small v-else>数据缺失</small>
                </dd>
              </div>
            </dl>
            <div v-if="turn.reply.roster.length" class="kaco-roster">
              <strong>决赛登场选手</strong>
              <div><RouterLink v-for="player in turn.reply.roster" :key="player.id" :to="target(player)" @click="close">{{ player.label }}</RouterLink></div>
            </div>
            <table v-if="turn.reply.maps.length" class="kaco-map-list">
              <thead><tr><th scope="col">地图</th><th scope="col">击杀/死亡/助攻</th><th scope="col">ACS</th></tr></thead>
              <tbody><tr v-for="map in turn.reply.maps" :key="map.id">
                <th scope="row">
                  <RouterLink v-if="turn.reply.links[1]?.type === 'match'" class="text-link"
                    :to="{ name: 'match', params: { matchId: turn.reply.links[1].id }, query: { game: map.id } }"
                    @click="close">{{ mapLabel(map.name) }}</RouterLink>
                  <span v-else>{{ mapLabel(map.name) }}</span>
                </th>
                <td>{{ map.kills ?? '—' }}/{{ map.deaths ?? '—' }}/{{ map.assists ?? '—' }}</td><td>{{ map.acs ?? '—' }}</td>
              </tr></tbody>
            </table>
            <p v-if="turn.reply.explanation" class="kaco-explanation">{{ turn.reply.explanation }}</p>
            <div v-if="turn.reply.links.length" class="kaco-links">
              <template v-for="link in turn.reply.links.filter(item => turn.reply?.kind !== 'champion' || item.type !== 'team')"
                :key="`${link.type}:${link.id}:${link.gameId ?? ''}`">
                <a v-if="link.type === 'web' && link.url" :href="link.url" target="_blank" rel="noopener noreferrer">{{ link.label }}</a>
                <RouterLink v-else-if="link.type !== 'web'" :to="target(link)" @click="close">{{ link.label }}</RouterLink>
              </template>
            </div>
            <div v-if="turn.reply.suggestions.length" class="kaco-links">
              <button v-for="prompt in turn.reply.suggestions" :key="prompt" type="button" :disabled="busy" @click="send(prompt)">{{ prompt }}</button>
            </div>
            <div v-if="turn.reply.eventOptions?.length && index === turns.length - 1" class="kaco-links" aria-label="选择赛事">
              <button v-for="event in turn.reply.eventOptions" :key="event.id" type="button" :disabled="busy"
                @click="send(turn.question, undefined, event)">{{ event.label }}</button>
            </div>
          </template>
          <p v-else-if="turn.failed">连接暂时中断，可以重试这条问题。</p>
          <p v-else class="kaco-status">KACO 正在处理你的问题…</p>
          <p v-if="turn.retry && index === turns.length - 1" class="kaco-status">
            {{ turn.reply?.mode === 'fallback' ? '模型暂时无法整理这条回答。' : '' }}
            <button type="button" class="link-button" :disabled="busy" @click="send(turn.question, index)">重试</button>
          </p>
        </div>
      </div>
      <form class="kaco-form" @submit.prevent="send()">
        <input ref="input" v-model="draft" aria-label="给 KACO 的问题" maxlength="240" placeholder="给 KACO 发消息" />
        <button type="submit" aria-label="发送问题" :disabled="busy || !draft.trim()"><Send :size="17" /></button>
      </form>
    </section>
  </div>
</template>

<style scoped src="./kaco.css"></style>
