<script setup lang="ts">
import type { Region } from './api'
import { regions } from './labels'
import MediaImage from './MediaImage.vue'

defineProps<{ code: Region }>()
</script>

<template>
  <span class="region-label" :data-region="code">
    <MediaImage v-if="code !== 'International'" group="regions" :media-key="code" fallback="◆" />
    <i v-else class="region-color" aria-hidden="true"></i>
    {{ regions[code].name }}
  </span>
</template>
