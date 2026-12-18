import { createApp } from 'vue'
import { createRouter, createWebHistory } from 'vue-router'
import App from './App.vue'
import CatalogPage from './CatalogPage.vue'
import './style.css'

const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/', name: 'overview', component: () => import('./OverviewPage.vue') },
    { path: '/data-center', name: 'data-center', component: () => import('./DataCenterPage.vue') },
    { path: '/events', name: 'events', component: CatalogPage },
    { path: '/players', name: 'players', component: CatalogPage },
    { path: '/players/compare', name: 'player-compare', component: () => import('./PlayerComparison.vue') },
    { path: '/players/:playerId', name: 'player', component: () => import('./PlayerPage.vue') },
    { path: '/events/:eventId', name: 'event', component: () => import('./EventPage.vue') },
    { path: '/matches/:matchId', name: 'match', component: () => import('./MatchPage.vue') },
    { path: '/teams', name: 'teams', component: () => import('./TeamsPage.vue') },
    { path: '/teams/:teamId', name: 'team', component: () => import('./TeamsPage.vue') },
    { path: '/agents', name: 'agents', component: () => import('./AgentsPage.vue') },
    { path: '/graph', name: 'graph', component: () => import('./GraphPage.vue') },
    { path: '/assistant', name: 'assistant', component: () => import('./AssistantPage.vue') },
    { path: '/records', name: 'records', component: () => import('./RecordsPage.vue') },
    { path: '/quality', name: 'quality', component: () => import('./QualityPage.vue') },
    { path: '/:pathMatch(.*)*', redirect: '/' },
  ],
  scrollBehavior(to, from, savedPosition) {
    return savedPosition ?? (to.path === from.path ? undefined : { top: 0 })
  },
})

createApp(App).use(router).mount('#app')
