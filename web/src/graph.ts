import type { Region } from './api'

export type NodeType = 'season' | 'region' | 'event' | 'team' | 'player' | 'match' | 'map'

export interface GraphNode {
  type: NodeType
  id: string
  name: string
  region?: Region | null
  eventId?: number | null
  season?: number | null
  matchId?: string | null
  summary?: string | null
}
export interface Connection { relation: string; node: GraphNode }
export interface Network { root: GraphNode; relations: Connection[] }
export interface SceneLink { source: string; target: string }

export const nodeTypes: Record<NodeType, { label: string; color: string; size: number }> = {
  season: { label: '赛季', color: '#e9f3ff', size: 12 },
  region: { label: '赛区', color: '#a1bcdb', size: 7 },
  event: { label: '赛事', color: '#bca6fb', size: 8 },
  team: { label: '战队', color: '#83bfff', size: 5 },
  player: { label: '选手', color: '#75d6bf', size: 4 },
  match: { label: '系列赛', color: '#ebc67c', size: 4 },
  map: { label: '地图', color: '#a8b6cc', size: 3 },
}

// Primary colors sampled from the local region logos. International uses the Masters logo.
export const graphRegionColors: Record<Region, string> = {
  Americas: '#ff570c',
  EMEA: '#f1cc54',
  Pacific: '#01d2d7',
  China: '#e73056',
  International: '#9564f7',
}

export function nodeKey(node: GraphNode) {
  const context = node.type === 'team' || node.type === 'player'
    ? node.eventId ?? node.season
    : node.type === 'region' ? node.season : undefined
  return [node.type, node.id, node.matchId, context].filter(value => value != null).join(':')
}
