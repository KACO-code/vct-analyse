<script setup lang="ts">
import { defineAsyncComponent, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ChartNoAxesCombined, Crown, Database, GitCompareArrows, LayoutDashboard, Map, MessageSquareText, Network, NotebookPen, UserRound, Users } from '@lucide/vue'
import { MorphIcon } from 'morphicons/vue'

const KacoPet = defineAsyncComponent(() => import('./KacoPet.vue'))
const route = useRoute()
const menuOpen = ref(false)
const menuButton = ref<HTMLButtonElement>()
const menuIcon = [['path', { d: 'M4 6h16 M4 12h16 M4 18h16' }]] as const
const closeIcon = [['path', { d: 'M6 6l12 12 M6 18L18 6' }]] as const
const items = [
  { path: '/', label: '总览', icon: LayoutDashboard, routes: ['overview'] },
  { path: '/data-center', label: '数据中心', icon: ChartNoAxesCombined, routes: ['data-center'] },
  { path: '/events', label: '赛事', icon: Crown, routes: ['events', 'event', 'match'] },
  { path: '/players', label: '选手', icon: UserRound, routes: ['players', 'player'] },
  { path: '/players/compare', label: '选手对比', icon: GitCompareArrows, routes: ['player-compare'] },
  { path: '/teams', label: '战队', icon: Users, routes: ['teams', 'team'] },
  { path: '/agents', label: '地图与特工', icon: Map, routes: ['agents'] },
  { path: '/graph', label: '全景图谱', icon: Network, routes: ['graph'] },
  { path: '/assistant', label: '问数', icon: MessageSquareText, routes: ['assistant'] },
  { path: '/records', label: '分析记录', icon: NotebookPen, routes: ['records'] },
  { path: '/quality', label: '数据说明', icon: Database, routes: ['quality'] },
]

watch(() => route.fullPath, () => { menuOpen.value = false })
function closeMenu() {
  if (!menuOpen.value) return
  menuOpen.value = false
  menuButton.value?.focus()
}
</script>

<template>
  <div class="shell">
    <header class="top" @keydown.esc="closeMenu">
      <div class="top-inner">
        <RouterLink class="brand" to="/">
          <img class="brand-mark" src="/vct-mark.png" alt="" width="36" height="36" />
          <span>VCT <strong>赛事分析</strong></span>
        </RouterLink>
        <button ref="menuButton" class="nav-toggle" type="button" aria-controls="main-nav" :aria-expanded="menuOpen"
          @click="menuOpen = !menuOpen">
          <MorphIcon :icon="menuOpen ? closeIcon : menuIcon" :size="19" reduced-motion="user" /> 菜单
        </button>
        <nav id="main-nav" aria-label="主导航" :class="{ 'is-open': menuOpen }">
          <RouterLink v-for="item in items" :key="item.path" :to="item.path"
            :class="{ active: item.routes.includes(String(route.name)) }" @click="menuOpen = false">
            <component :is="item.icon" :size="17" :stroke-width="1.75" aria-hidden="true" />
            <span>{{ item.label }}</span>
          </RouterLink>
        </nav>
      </div>
    </header>
    <RouterView />
    <KacoPet />
  </div>
</template>
