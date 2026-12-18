<script setup lang="ts">
import type { Team } from './api'
import { percent } from './labels'
import MediaImage from './MediaImage.vue'

defineProps<{ teams: Team[]; eventId?: number | string; season?: string }>()
</script>

<template>
  <div v-if="teams.length" class="table-wrap">
    <table class="data-table">
      <thead><tr><th scope="col">战队</th><th scope="col">系列赛胜负</th><th scope="col">地图胜率</th></tr></thead>
      <tbody>
        <tr v-for="team in teams" :key="team.id">
          <th scope="row">
            <RouterLink class="text-link media-label" :to="{ name: 'team', params: { teamId: team.id }, query: { eventId, season } }">
              <MediaImage group="teams" :media-key="team.id" />{{ team.name }}
            </RouterLink>
          </th>
          <td>{{ team.seriesWins }}–{{ team.seriesPlayed - team.seriesWins }}</td>
          <td>{{ percent(team.mapWins, team.mapsPlayed) }} <small>({{ team.mapWins }}/{{ team.mapsPlayed }})</small></td>
        </tr>
      </tbody>
    </table>
  </div>
  <p v-else class="status" role="status">没有符合条件的战队。</p>
</template>
