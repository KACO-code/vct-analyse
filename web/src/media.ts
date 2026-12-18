import { computed, shallowRef, watch, type Ref } from 'vue'
import { fetchJson } from './api'

const names = { players: 'portrait', events: 'logo', agents: 'icon', maps: 'cover', teams: 'logo', regions: 'logo' } as const
export type MediaGroup = keyof typeof names
export interface MediaAsset { src: string; lightBackground: boolean }
const requests = new Map<MediaGroup, Promise<Record<string, unknown>>>()

export function loadMediaIndex(group: MediaGroup) {
  const existing = requests.get(group)
  if (existing) return existing
  const request = fetchJson<Record<string, unknown>>('/sucai/' + group + '/index.json').catch(() => {
    requests.delete(group)
    return {}
  })
  requests.set(group, request)
  return request
}

export function findMedia(group: MediaGroup, key: string, index: Record<string, unknown>): MediaAsset | null {
  if (!/^[A-Za-z0-9_-]+$/.test(key) || !Object.hasOwn(index, key)) return null
  const entry = index[key]
  const metadata = typeof entry === 'object' && entry !== null ? entry as Record<string, unknown> : null
  const filename = metadata ? metadata.file : entry
  const allowed = new RegExp('^' + names[group] + '\\.(webp|jpg|jpeg|png|avif)$', 'i')
  if (typeof filename !== 'string' || !allowed.test(filename)) return null
  return {
    src: '/sucai/' + group + '/' + key + '/' + filename,
    lightBackground: group === 'teams' && metadata?.background === 'light',
  }
}

export function useMedia(group: Ref<MediaGroup>, key: Ref<string>) {
  const index = shallowRef<Record<string, unknown>>({})
  watch(group, async (value, _, cleanup) => {
    let active = true
    cleanup(() => { active = false })
    index.value = {}
    const data = await loadMediaIndex(value)
    if (active) index.value = data
  }, { immediate: true })
  return computed(() => findMedia(group.value, key.value, index.value))
}
