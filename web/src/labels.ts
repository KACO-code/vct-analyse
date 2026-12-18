import type { Region } from './api'

export const regions: Record<Region, { name: string; short: string }> = {
  Americas: { name: '美洲', short: 'AM' },
  EMEA: { name: 'EMEA', short: 'EM' },
  Pacific: { name: '太平洋', short: 'PA' },
  China: { name: 'CN', short: 'CN' },
  International: { name: '国际赛', short: 'INT' },
}

const stageNames: Record<string, string> = {
  'Group Stage': '小组赛', 'Main Event': '正赛', 'Play-In Stage': '入围赛', 'Play-Ins': '入围赛',
  Playoffs: '淘汰赛', 'Regular Season': '常规赛', 'Swiss Stage': '瑞士轮',
}
const mapNames: Record<string, string> = {
  Abyss: '幽邃地窟', Ascent: '亚海悬城', Bind: '源工重镇', Breeze: '微风岛屿', Corrode: '盐海矿镇',
  Fracture: '裂变峡谷', Haven: '隐世修所', Icebox: '森寒冬港', Lotus: '莲华古城',
  Pearl: '深海明珠', Split: '霓虹町', Sunset: '日落之城',
}
const agentNames: Record<string, string> = {
  astra: '星礈', breach: '铁臂', brimstone: '炼狱', chamber: '尚勃勒', clove: '暮蝶', cypher: '零',
  deadlock: '钢锁', fade: '黑梦', gekko: '盖可', harbor: '海神', iso: '壹决', jett: '捷风', kayo: 'K/O',
  killjoy: '奇乐', neon: '霓虹', omen: '幽影', phoenix: '不死鸟', raze: '雷兹', reyna: '芮娜',
  sage: '贤者', skye: '斯凯', sova: '猎枭', tejo: '钛狐', viper: '蝰蛇', vyse: '维斯', waylay: '幻棱', yoru: '夜露',
}

const timeFormatter = new Intl.DateTimeFormat('zh-CN', {
  timeZone: 'Asia/Shanghai', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', hourCycle: 'h23',
})

export const shortDate = (date: string) => date.slice(5).replace('-', '/')
export const matchTime = (date: string) => Number.isNaN(Date.parse(date)) ? '—' : timeFormatter.format(new Date(date))
export const stageLabel = (stage: string | null) => stage ? stageNames[stage] || stage : '—'
export const mapLabel = (name: string) => mapNames[name] || name
export const agentLabel = (id: string | null) => id ? agentNames[id] || id[0].toUpperCase() + id.slice(1) : '—'
export const patchLabel = (patch: string) => patch.replace(/^Patch /i, '')
export const percent = (numerator: number, denominator: number) =>
  denominator ? new Intl.NumberFormat('zh-CN', { style: 'percent', maximumFractionDigits: 1 }).format(numerator / denominator) : '—'
export const queryValue = (value: unknown) => typeof value === 'string' ? value : undefined
