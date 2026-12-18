export interface Snapshot {
  snapshotSha: string
  publishedAtUtc: string
  sourceRows: number
}

export interface Overview {
  snapshot: Snapshot
  events: number
  matches: number
  maps: number
  players: number
  minAcsRounds: number
  rankings: { id: number; name: string; maps: number; rounds: number; acs: number }[]
  patches: { patch: string; samples: number; agent: string | null; picks: number }[]
  agents: { agent: string; picks: number; samples: number }[]
}

export interface QualityRow {
  id: number
  season: number
  name: string
  matches: number
  missingPatch: number
  maps: number
  missingRounds: number
  mismatchedRounds: number
  missingEconomy: number
}

export interface Quality { snapshot: Snapshot; events: QualityRow[] }

export const number = new Intl.NumberFormat('zh-CN')
export const oneDecimal = new Intl.NumberFormat('zh-CN', { minimumFractionDigits: 1, maximumFractionDigits: 1 })
export const snapshotTime = new Intl.DateTimeFormat('zh-CN', {
  dateStyle: 'medium', timeStyle: 'short', timeZone: 'Asia/Shanghai',
})

export const analysisTypes = {
  event: { label: '赛事概览', question: '这个范围收录了多少场系列赛？' },
  players: { label: '选手对比', question: '对比这两位选手在同一赛事中的 ACS。' },
  agent: { label: '特工登场率', question: '这位特工的登场率是多少？' },
  team: { label: '战队战绩', question: '这支战队的系列赛胜率是多少？' },
} as const
export type Intent = keyof typeof analysisTypes

export interface Ask {
  question: string
  intent: Intent
  season?: number
  eventId?: number
  playerIds?: number[]
  teamId?: number
  agent?: string
  map?: string
  patch?: string
  useModel: boolean
}

export interface Answer {
  intent: Intent
  conclusion: string
  metric: string
  samples: number
  sampleUnit: string
  evidence: { label: string; path: string }
  snapshot: Snapshot
  explanation: string | null
  mode: 'model' | 'fallback' | 'snapshot'
}

export interface AnalysisRecord {
  id: string
  savedAt: string
  scope: string
  request: Ask
  answer: Answer
}

const storageKey = 'vct.analysis-records.v1'
export function readRecords(): AnalysisRecord[] {
  const value: unknown = JSON.parse(localStorage.getItem(storageKey) || '[]')
  if (!Array.isArray(value)) throw new Error('Invalid analysis records')
  return value
}

export function writeRecords(records: AnalysisRecord[]) {
  localStorage.setItem(storageKey, JSON.stringify(records))
}
