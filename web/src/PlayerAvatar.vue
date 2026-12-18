<script setup lang="ts">
import MediaImage from './MediaImage.vue'

defineProps<{ playerId: number }>()
</script>

<template>
  <MediaImage class="avatar" group="players" :media-key="playerId" fallback="?" />
</template>
