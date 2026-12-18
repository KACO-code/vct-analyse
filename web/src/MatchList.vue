<script setup lang="ts">
import type { Series } from './api'
import { matchTime, stageLabel } from './labels'
import MediaImage from './MediaImage.vue'

defineProps<{ matches: Series[] }>()
</script>

<template>
  <ul v-if="matches.length" class="match-list" aria-label="系列赛列表">
    <li v-for="match in matches" :key="match.id">
      <RouterLink :to="{ name: 'match', params: { matchId: match.id } }" class="match-row">
        <span class="match-meta">{{ matchTime(match.date) }}<small>{{ stageLabel(match.stage) }} · {{ match.format || '—' }}</small></span>
        <span class="match-team match-team-logo match-team-home" :class="{ winner: match.winnerId === match.team0Id }">
          <span>{{ match.team0 }}</span><MediaImage group="teams" :media-key="match.team0Id" />
        </span>
        <strong class="match-score">{{ match.score0 ?? '—' }} : {{ match.score1 ?? '—' }}</strong>
        <span class="match-team match-team-logo" :class="{ winner: match.winnerId === match.team1Id }">
          <MediaImage group="teams" :media-key="match.team1Id" /><span>{{ match.team1 }}</span>
        </span>
      </RouterLink>
    </li>
  </ul>
  <p v-else class="status" role="status">没有符合条件的系列赛。</p>
</template>
