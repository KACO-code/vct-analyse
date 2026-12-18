import type { EChartsOption, TooltipComponentFormatterCallbackParams } from 'echarts'
import type { EventRow, Region, Team } from './api'
import { agentLabel, mapLabel, percent, regions } from './labels'
import { axes, displayValue, rankOf, type Performance } from './playerMetrics'

export interface DataCenter {
  snapshot: { publishedAtUtc: string }
  events: EventRow[]
  players: number
  matches: { month: string | null; hour: number | null; region: Region; format: string; winnerScore: number; loserScore: number; count: number }[]
  veto: { map: string; action: string; count: number }[]
  rounds: { map: string; rounds: number; count: number }[]
  economy: { map: string; band: string; rounds: number; wins: number }[]
  teams: Team[]
  agents: { month: string; agent: string; picks: number; samples: number }[]
}

export const regionKeys = Object.keys(regions) as Region[]
export const regionTones: Record<Region, string> = {
  Americas: '#fb9f70', EMEA: '#f5cb74', Pacific: '#7bbcf9', China: '#ff7182', International: '#baa2fa',
}
export const agentTones = ['#51d8bc', '#7bbcf9', '#ff7d8c', '#f5cb74', '#baa2fa', '#6d96ed']
export const scoreTones = ['#54dcbf', '#7bbcf9', '#aa9af4']
export const vetoLegend = [
  { key: 'pick', label: '选用', color: '#54dcbf' },
  { key: 'ban', label: '禁用', color: '#ff7d8c' },
  { key: 'remains', label: '剩余图', color: '#7f9cf3' },
]
export const nf = new Intl.NumberFormat('zh-CN')
export const count = (value: number) => nf.format(value)
const axisColor = '#a5b9cd'
const gridColor = '#273b4c'
const textColor = '#e6f1f9'
const line = { lineStyle: { color: gridColor } }
const noTicks = { show: false }
const valueAxis = {
  type: 'value' as const, minInterval: 1, axisLabel: { color: axisColor, hideOverlap: true }, splitLine: line,
}
const categoryAxis = {
  type: 'category' as const, axisLine: line, axisTick: noTicks,
  axisLabel: { color: axisColor, hideOverlap: true },
}
const cartesian = { left: 42, right: 16, top: 15, bottom: 32 }
const base: EChartsOption = {
  useUTC: true,
  animation: false,
  textStyle: { color: textColor, fontFamily: 'Segoe UI, Microsoft YaHei UI, sans-serif', fontSize: 12 },
  tooltip: {
    renderMode: 'richText', confine: true, backgroundColor: '#162838', borderColor: '#445e72',
    textStyle: { color: textColor, fontSize: 12, lineHeight: 21 }, padding: [9, 12],
  },
}
type TooltipPoint = Exclude<TooltipComponentFormatterCallbackParams, unknown[]>
const points = (input: TooltipComponentFormatterCallbackParams): TooltipPoint[] => Array.isArray(input) ? input : [input]
const lines = (...items: (string | undefined)[]) => items.filter(Boolean).join('\n')
function tooltip(trigger: 'axis' | 'item', formatter: (params: TooltipComponentFormatterCallbackParams) => string) {
  return { ...base.tooltip, trigger, formatter }
}

function monthsBetween(all: (string | null)[]) {
  const months = all.filter((m): m is string => m !== null).sort()
  if (!months.length) return []
  const result: string[] = []
  const first = new Date(months[0] + '-01T00:00:00Z')
  const last = months[months.length - 1]
  for (const date = first; date.toISOString().slice(0, 7) <= last; date.setUTCMonth(date.getUTCMonth() + 1)) {
    result.push(date.toISOString().slice(0, 7))
  }
  return result
}

export function cadence(data: DataCenter) {
  const months = monthsBetween(data.matches.map(m => m.month))
  const totals = new Map<string, number>()
  for (const m of data.matches) {
    const key = m.region + m.month
    totals.set(key, (totals.get(key) ?? 0) + m.count)
  }
  const keys = regionKeys.filter(key => data.events.some(event => event.region === key))
  const option: EChartsOption = {
    ...base, grid: cartesian, color: keys.map(key => regionTones[key]),
    tooltip: tooltip('axis', input => {
      const rows = points(input)
      return lines(rows[0]?.name, ...rows.map(row => row.seriesName + '  ' + count(Number(row.value)) + ' 场'))
    }),
    xAxis: { ...categoryAxis, boundaryGap: false, data: months, axisLabel: {
      ...categoryAxis.axisLabel, formatter: (month: string) => month.slice(2).replace('-', '.'),
    } },
    yAxis: valueAxis,
    series: keys.map(key => ({
      type: 'line', name: regions[key].name, symbol: 'circle', symbolSize: 5, showSymbol: months.length <= 2,
      lineStyle: { width: 2 }, data: months.map(month => totals.get(key + month) ?? 0),
    })),
  }
  return { option: months.length ? option : undefined, keys }
}

function shortEvent(event: EventRow) {
  const name = event.displayName
  const label = name.includes('启点赛') ? '启点' : name.includes('第一赛段') ? '一段'
    : name.includes('第二赛段') ? '二段' : name.includes('全球冠军赛') ? '冠军赛'
    : name.replace(/^(VCT\s*)?\d{4}\s*/i, '').replace(/大师赛$/, '')
  return String(event.season).slice(-2) + ' ' + label
}
export function scale(data: DataCenter): EChartsOption | undefined {
  const groups = regionKeys.flatMap(key => {
    const events = data.events.filter(event => event.region === key && event.maps > 0)
    if (!events.length) return []
    return [{
      name: regions[key].name, itemStyle: { color: '#192c3b' },
      value: events.reduce((sum, event) => sum + event.maps, 0),
      children: events.map(event => ({
        name: shortEvent(event), fullName: event.displayName, drillId: event.id, value: event.maps,
        itemStyle: { color: regionTones[key] },
      })),
    }]
  })
  if (!groups.length) return undefined
  return {
    ...base,
    tooltip: tooltip('item', input => {
      const [point] = points(input)
      const data = point.data as { fullName?: string }
      return lines(data?.fullName ?? point.name, count(Number(point.value)) + ' 张地图')
    }),
    series: [{
      type: 'treemap', data: groups, left: 0, right: 0, top: 0, bottom: 0, roam: false, nodeClick: false,
      breadcrumb: { show: false }, visibleMin: 45, sort: 'desc',
      itemStyle: { borderColor: '#142532', borderWidth: 2, gapWidth: 2 },
      upperLabel: { show: true, height: 20, color: '#dcebf7', fontSize: 11, padding: [0, 4] },
      label: { show: true, position: 'insideTopLeft', color: '#071924', fontSize: 11, fontWeight: 'bold', overflow: 'truncate', ellipsis: '' },
      levels: [
        { itemStyle: { borderWidth: 0, gapWidth: 4 }, upperLabel: { show: false } },
        { itemStyle: { borderWidth: 1, gapWidth: 2, borderColor: '#142532' } },
        { colorSaturation: [0.52, 0.76] },
      ],
    }],
  }
}

export function scores(data: DataCenter, format: 'BO3' | 'BO5') {
  const winningScore = format === 'BO3' ? 2 : 3
  const counts = Array.from({ length: winningScore }, (_, lost) =>
    data.matches.reduce((sum, m) => sum + (m.format === format && m.winnerScore === winningScore && m.loserScore === lost ? m.count : 0), 0))
  const total = counts.reduce((sum, value) => sum + value, 0)
  const items = counts.map((value, i) => ({ name: winningScore + '–' + i, value, color: scoreTones[i] }))
  const option: EChartsOption = {
    ...base, color: scoreTones,
    title: {
      text: count(total), subtext: '场系列赛', left: 'center', top: 'center', itemGap: 4,
      textStyle: { color: textColor, fontSize: 29, fontWeight: 'bold' },
      subtextStyle: { color: axisColor, fontSize: 11 },
    },
    tooltip: tooltip('item', input => {
      const [point] = points(input)
      return lines(point.name, count(Number(point.value)) + ' 场（' + percent(Number(point.value), total) + '）')
    }),
    series: [{
      type: 'pie', radius: ['61%', '86%'], startAngle: 90, data: items, label: { show: false },
      itemStyle: { borderColor: '#142532', borderWidth: 3, borderRadius: 4 },
    }],
  }
  return { option: total ? option : undefined, total, items }
}

export function veto(data: DataCenter): EChartsOption | undefined {
  const maps = [...new Set(data.veto.map(row => row.map))]
  if (!maps.length) return undefined
  const values = (map: string, action?: string) => data.veto.reduce(
    (sum, row) => sum + (row.map === map && (!action || row.action === action) ? row.count : 0), 0)
  maps.sort((a, b) => values(b) - values(a))
  return {
    ...base, grid: { ...cartesian, bottom: 56 }, color: vetoLegend.map(item => item.color),
    tooltip: tooltip('axis', input => {
      const rows = points(input)
      return lines(rows[0]?.name, ...rows.map(row => row.seriesName + '  ' + count(Number(row.value)) + ' 次'))
    }),
    xAxis: { ...categoryAxis, data: maps.map(mapLabel), axisLabel: { ...categoryAxis.axisLabel, rotate: 36, fontSize: 11 } },
    yAxis: valueAxis,
    series: vetoLegend.map(item => ({
      type: 'bar', stack: 'veto', name: item.label, barMaxWidth: 26, data: maps.map(map => values(map, item.key)),
    })),
  }
}

export function agents(data: DataCenter) {
  const months = monthsBetween(data.agents.map(row => row.month))
  // Give a single monthly aggregate enough width to render as a band.
  const stamps = months.length === 1 ? [months[0] + '-01', months[0] + '-28'] : months.map(month => month + '-01')
  const totals = new Map<string, number>()
  const samples = new Map<string, number>()
  const monthly = new Map<string, number>()
  for (const row of data.agents) {
    totals.set(row.agent, (totals.get(row.agent) ?? 0) + row.picks)
    samples.set(row.month, row.samples)
    monthly.set(row.month + row.agent, row.picks)
  }
  const top = [...totals].sort((a, b) => b[1] - a[1] || a[0].localeCompare(b[0])).slice(0, 6).map(([agent]) => agent)
  const option: EChartsOption = {
    ...base, color: agentTones,
    singleAxis: {
      type: 'time', top: 18, bottom: 28, left: 12, right: 12, axisLine: line,
      axisPointer: { show: true, label: { show: false } },
      axisLabel: { color: axisColor, hideOverlap: true, formatter: '{yy}.{MM}' },
    },
    tooltip: tooltip('axis', input => {
      const rows = points(input)
      if (!rows.length) return ''
      const month = String((rows[0].value as [string, number, string])[0]).slice(0, 7)
      const denominator = samples.get(month) ?? 0
      return lines(month + ' · ' + count(denominator) + ' 个完整阵容', ...rows.map(row => {
        const [, picks, name] = row.value as [string, number, string]
        return name + '  ' + count(picks) + ' 次 / ' + percent(picks, denominator)
      }))
    }),
    series: [{
      type: 'themeRiver', label: { show: false }, boundaryGap: ['4%', '9%'],
      data: top.flatMap(agent => stamps.map((stamp): [string, number, string] =>
        [stamp, monthly.get(stamp.slice(0, 7) + agent) ?? 0, agentLabel(agent)])),
    }],
  }
  return { option: months.length ? option : undefined, top }
}

const bands: Record<string, string> = {
  '00000-04999': '低于 5,000', '05000-09999': '5,000–9,999',
  '10000-19999': '10,000–19,999', '20000+': '20,000 及以上',
}
export function economy(data: DataCenter, map: string) {
  const grouped = new Map<string, { rounds: number; wins: number }>()
  for (const row of data.economy) {
    if (map && row.map !== map) continue
    const value = grouped.get(row.band) ?? { rounds: 0, wins: 0 }
    value.rounds += row.rounds
    value.wins += row.wins
    grouped.set(row.band, value)
  }
  const items = [...grouped].sort(([a], [b]) => a.localeCompare(b)).map(([band, stats]) => ({
    name: bands[band] ?? band, value: 100 * stats.wins / stats.rounds, ...stats,
  }))
  const option: EChartsOption = {
    ...base,
    grid: { ...cartesian, left: 107, right: 38 }, color: ['#54dcbf'],
    tooltip: tooltip('item', input => {
      const [point] = points(input)
      const row = items[point.dataIndex]
      return row ? lines('装备差 ' + row.name, '高装备方胜率 ' + percent(row.wins, row.rounds),
        count(row.wins) + ' 胜 / ' + count(row.rounds) + ' 回合') : ''
    }),
    xAxis: { ...valueAxis, min: 0, max: 100, interval: 25, axisLabel: { ...valueAxis.axisLabel, formatter: '{value}%' } },
    yAxis: { ...categoryAxis, inverse: true, data: items.map(item => item.name), axisLabel: { color: axisColor, fontSize: 11 } },
    series: [{
      type: 'bar', barMaxWidth: 21, showBackground: true, backgroundStyle: { color: '#203649', borderRadius: 3 },
      itemStyle: { borderRadius: [0, 3, 3, 0] },
      label: { show: true, position: 'right', color: textColor, fontSize: 11,
        formatter: row => percent(items[row.dataIndex].wins, items[row.dataIndex].rounds) },
      data: items,
    }],
  }
  return { option: items.length ? option : undefined, samples: items.reduce((sum, row) => sum + row.rounds, 0) }
}

function quantile(sorted: number[], fraction: number) {
  const index = (sorted.length - 1) * fraction
  const low = Math.floor(index)
  return sorted[low] + (sorted[Math.ceil(index)] - sorted[low]) * (index - low)
}
export function rounds(data: DataCenter): EChartsOption | undefined {
  const groups = new Map<string, number[]>()
  for (const bin of data.rounds) {
    const values = groups.get(bin.map) ?? []
    for (let i = 0; i < bin.count; i++) values.push(bin.rounds)
    groups.set(bin.map, values)
  }
  if (!groups.size) return undefined
  const boxes = [...groups].map(([map, values]) => {
    values.sort((a, b) => a - b)
    const q1 = quantile(values, 0.25)
    const mid = quantile(values, 0.5)
    const q3 = quantile(values, 0.75)
    const fence = 1.5 * (q3 - q1)
    const inside = values.filter(val => val >= q1 - fence && val <= q3 + fence)
    return {
      name: mapLabel(map), size: values.length, value: [inside[0], q1, mid, q3, inside[inside.length - 1]],
      outliers: [...new Set(values.filter(val => val < q1 - fence || val > q3 + fence))]
        .map(val => ({ val, count: values.filter(round => round === val).length })),
    }
  }).sort((a, b) => b.value[2] - a.value[2] || b.size - a.size)
  const outliers = boxes.flatMap((box, i) => box.outliers.map(point => [i, point.val, point.count]))
  return {
    ...base, grid: { ...cartesian, bottom: 55 },
    tooltip: tooltip('item', input => {
      const [point] = points(input)
      if (point.seriesType === 'scatter') {
        const [index, val, freq] = point.value as number[]
        return lines(boxes[index].name + ' · 统计离群点', val + ' 回合（' + count(freq) + ' 张地图）')
      }
      const box = boxes[point.dataIndex]
      if (!box) return ''
      const [low, q1, mid, q3, high] = box.value
      return lines(box.name + ' · ' + count(box.size) + ' 张地图', '中位数 ' + mid + ' 回合',
        '四分位范围 ' + q1 + '–' + q3 + ' 回合', '须线范围 ' + low + '–' + high + ' 回合')
    }),
    xAxis: { ...categoryAxis, data: boxes.map(box => box.name), axisLabel: { ...categoryAxis.axisLabel, rotate: 36, fontSize: 11 } },
    yAxis: { ...valueAxis, scale: true },
    series: [
      { type: 'boxplot', data: boxes.map(box => box.value), boxWidth: [5, 25],
        itemStyle: { color: '#234b60', borderColor: '#7dc8f4', borderWidth: 1.5 } },
      { type: 'scatter', data: outliers, symbolSize: 5, itemStyle: { color: '#ff8a9a', opacity: 0.9 } },
    ],
  }
}

export function teams(data: DataCenter): EChartsOption | undefined {
  if (!data.teams.length) return undefined
  const maxMaps = Math.max(...data.teams.map(team => team.mapsPlayed))
  const percentAxis = { ...valueAxis, min: 0, max: 100, interval: 25, axisLabel: { ...valueAxis.axisLabel, formatter: '{value}%' } }
  return {
    ...base, grid: { ...cartesian, top: 24, bottom: 35, right: 30 },
    tooltip: tooltip('item', input => {
      const [point] = points(input)
      const { team } = point.data as { team: Team }
      return lines(team.name, '系列赛  ' + percent(team.seriesWins, team.seriesPlayed) + ' · ' +
        count(team.seriesWins) + ' 胜 ' + count(team.seriesPlayed - team.seriesWins) + ' 负 / ' + count(team.seriesPlayed) + ' 场',
      '地图  ' + percent(team.mapWins, team.mapsPlayed) + ' · ' + count(team.mapWins) + ' 胜 ' +
        count(team.mapsPlayed - team.mapWins) + ' 负 / ' + count(team.mapsPlayed) + ' 张')
    }),
    xAxis: percentAxis,
    yAxis: percentAxis,
    series: [{
      type: 'scatter', cursor: 'pointer',
      data: data.teams.map(team => ({
        name: team.name, team, drillId: team.id,
        value: [100 * team.seriesWins / team.seriesPlayed, 100 * team.mapWins / team.mapsPlayed, team.mapsPlayed],
      })),
      symbolSize: value => 34 * Math.sqrt(value[2] / maxMaps),
      itemStyle: { color: '#5eb9ef', opacity: 0.64, borderColor: '#b4ebff', borderWidth: 0.8 },
      emphasis: { itemStyle: { color: '#54dcbf', opacity: 1 } },
    }],
  }
}

export function radar(cohort: Performance[], picked: Performance[]): EChartsOption | undefined {
  if (picked.length < 2 || picked.some(player => axes.some(axis => rankOf(player, axis.key, cohort) === null))) return undefined
  return {
    ...base, color: ['#54dcbf', '#ff8293'],
    tooltip: tooltip('item', input => {
      const [point] = points(input)
      const player = picked[point.dataIndex]
      if (!player) return ''
      return lines(player.name + ' · ' + count(player.maps) + ' 张地图', ...axes.map(axis => {
        const samples = axis.key === 'kd' ? player.rounds : player[axis.key].rounds
        const rank = rankOf(player, axis.key, cohort)
        return axis.label + '  ' + displayValue(player, axis.key) +
          ' · P' + Math.round(rank ?? 0) + ' / ' + count(samples) + ' 回合'
      }))
    }),
    radar: {
      center: ['50%', '51%'], radius: '67%', splitNumber: 4,
      indicator: axes.map(axis => ({ name: axis.label, min: 0, max: 100 })),
      axisName: { color: axisColor }, axisLine: line, splitLine: line, splitArea: { show: false },
    },
    series: [{
      type: 'radar', symbol: 'circle', symbolSize: 5, lineStyle: { width: 2 },
      areaStyle: { opacity: 0.13 },
      data: picked.map(player => ({ name: player.name, value: axes.map(axis => rankOf(player, axis.key, cohort) ?? 0) })),
    }],
  }
}

export const hourLabel = (hour: number) => String(hour).padStart(2, '0') + ':00'
export function hours(data: DataCenter) {
  const totals = Array<number>(24).fill(0)
  for (const m of data.matches) {
    if (m.hour !== null) totals[m.hour] += m.count
  }
  const max = Math.max(...totals)
  const total = totals.reduce((sum, value) => sum + value, 0)
  const peaks = totals.flatMap((value, hour) => value === max && value > 0 ? [hour] : [])
  const option: EChartsOption = {
    ...base,
    tooltip: tooltip('item', input => {
      const [point] = points(input)
      return lines(point.name + '–' + hourLabel((point.dataIndex + 1) % 24) + ' 北京时间',
        count(Number(point.value)) + ' 场（' + percent(Number(point.value), total) + '）')
    }),
    series: [{
      type: 'pie', roseType: 'area', radius: ['9%', '72%'], startAngle: 97.5,
      minAngle: 0, label: { show: true, color: axisColor, fontSize: 11, formatter: point => point.dataIndex % 6 === 0 ? point.name : '' },
      labelLine: { length: 7, length2: 5, lineStyle: { color: '#658297' } },
      itemStyle: { borderColor: '#142532', borderWidth: 1.3 },
      data: totals.map((value, hour) => ({
        name: hourLabel(hour), value,
        labelLine: { show: hour % 6 === 0 },
        itemStyle: { color: value === max ? '#54dcbf' : ['#65a0ef', '#91a2f7', '#70cabf', '#66b9f5'][Math.floor(hour / 6)] },
      })),
    }],
  }
  return { option: total ? option : undefined, total, peaks, max }
}
