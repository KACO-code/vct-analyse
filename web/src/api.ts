import { ref, shallowRef, watch, type WatchSource } from 'vue'

export type Region = 'Americas' | 'EMEA' | 'Pacific' | 'China' | 'International'
export interface EventRow {
  id: number
  season: number
  name: string
  displayName: string
  region: Region
  matches: number
  maps: number
  firstDate: string
  lastDate: string
}
export interface Series {
  id: string
  eventId: number
  date: string
  stage: string | null
  format: string | null
  patch: string | null
  team0Id: number
  team0: string
  score0: number | null
  team1Id: number
  team1: string
  score1: number | null
  winnerId: number | null
  sourceUrl: string | null
}
export interface PlayerStat {
  id: number
  name: string
  teamId: number
  agent: string | null
  kills: number | null
  deaths: number | null
  assists: number | null
  acs: number | null
  adr: number | null
  kast: number | null
}
export interface Game {
  id: string
  mapName: string
  score0: number | null
  score1: number | null
  winnerId: number | null
  rounds: number | null
  pickedByTeam: number | null
  roundStatus: string
  players: PlayerStat[]
}
export interface MatchDetail { series: Series; maps: Game[] }
export interface Team {
  id: number
  name: string
  seriesPlayed: number
  seriesWins: number
  mapsPlayed: number
  mapWins: number
}
export interface TeamDetail {
  id: number
  name: string
  history: { eventId: number; eventName: string; stats: Team }[]
  roster: { id: number; name: string; maps: number }[]
}
export interface Usage {
  maps: { mapName: string; samples: number }[]
  picks: { mapName: string; agent: string; picks: number; wins: number | null }[]
  patches: string[]
}
export interface PatchTrend { patch: string; samples: number; picks: number }
export interface Evidence {
  matchId: string
  gameId: string
  eventId: number
  mapName: string
  date: string
  team0: string
  team1: string
  score0: number
  score1: number
  team0Picked: boolean
  team1Picked: boolean
}
export interface EvidencePage { games: Evidence[]; hasNext: boolean }

export class ApiError extends Error {
  constructor(readonly status: number) { super('API request failed') }
}

export async function fetchJson<T>(url: string, signal?: AbortSignal): Promise<T> {
  const response = await fetch(url, { signal })
  if (!response.ok) throw new ApiError(response.status)
  return response.json()
}

export function apiQuery(path: string, inputs: Record<string, string | number | undefined>) {
  const params = new URLSearchParams()
  for (const [key, value] of Object.entries(inputs)) {
    if (value !== undefined && value !== '') params.set(key, String(value))
  }
  const query = params.toString()
  return '/api/' + path + (query ? '?' + query : '')
}

export function useResource<T>(source: WatchSource | WatchSource[], load: (signal: AbortSignal) => Promise<T>) {
  const data = shallowRef<T>()
  const loading = ref(true)
  const error = ref('')
  const revision = ref(0)
  watch([...(Array.isArray(source) ? source : [source]), revision], async (_, __, cleanup) => {
    const controller = new AbortController()
    cleanup(() => controller.abort())
    loading.value = true
    error.value = ''
    data.value = undefined
    try {
      const result = await load(controller.signal)
      if (!controller.signal.aborted) data.value = result
    } catch (failure) {
      if (!controller.signal.aborted) {
        error.value = failure instanceof ApiError && failure.status === 404 ? '没有找到这条记录。' : '读取数据失败。'
      }
    } finally {
      if (!controller.signal.aborted) loading.value = false
    }
  }, { immediate: true })
  return { data, loading, error, retry: () => revision.value++ }
}
