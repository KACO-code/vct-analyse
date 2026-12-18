import type { Region } from './api'

export interface PlayerRow { id: number; name: string; maps: number; events: number; regions: Region[] }
export interface PlayerPage { items: PlayerRow[]; total: number; pageSize: number }
export interface Appearance { eventId: number; season: number; eventName: string; maps: number; regions: Region[]; teams: string }
export interface Profile { id: number; name: string; events: Appearance[]; agents: { eventId: number; agent: string; maps: number }[] }
export interface Metric { value: number | null; rounds: number }
export interface Performance {
  id: number; name: string; regions: Region[]; teams: string; maps: number; rounds: number;
  kills: number; deaths: number; assists: number; rating: Metric; acs: Metric; adr: Metric; kast: Metric
}
export const regionColors: Record<Region, string> = {
  Americas: '#ff943e', EMEA: '#f2cc54', Pacific: '#74b7ff', China: '#ff6272', International: '#c5a9ff',
}
export const axes = [
  { key: 'rating', label: 'Rating' }, { key: 'acs', label: 'ACS' }, { key: 'adr', label: 'ADR' },
  { key: 'kast', label: 'KAST' }, { key: 'kd', label: 'K/D' },
] as const
export type Axis = (typeof axes)[number]['key']
export function valueOf(player: Performance, key: Axis): number | null {
  return key === 'kd' ? (player.deaths ? player.kills / player.deaths : null) : player[key].value
}
export function displayValue(player: Performance, key: Axis) {
  const value = valueOf(player, key)
  return value === null ? '—' : value.toFixed(key === 'rating' || key === 'kd' ? 2 : 1) + (key === 'kast' ? '%' : '')
}
export function rankOf(player: Performance, key: Axis, cohort: Performance[]) {
  const value = valueOf(player, key)
  if (value === null) return null
  const values = cohort.map(p => valueOf(p, key)).filter((x): x is number => x !== null)
  if (values.length === 1) return 50
  const below = values.filter(x => x < value).length
  const tied = values.filter(x => x === value).length - 1
  return 100 * (below + tied / 2) / (values.length - 1)
}
