<script setup lang="ts">
import { computed, ref, toRef, watch } from 'vue'
import { useMedia, type MediaGroup } from './media'

const props = defineProps<{ group: MediaGroup; mediaKey: number | string; fallback?: string }>()
const media = useMedia(toRef(props, 'group'), computed(() => String(props.mediaKey)))
const failed = ref(false)
watch(() => media.value?.src, () => { failed.value = false })
</script>

<template>
  <span v-if="(media && !failed) || fallback"
    :class="['media-image', 'media-' + group, { 'media-light-background': media?.lightBackground && !failed }]"
    aria-hidden="true">
    <img v-if="media && !failed" :src="media.src" alt="" loading="lazy" decoding="async" @error="failed = true" />
    <span v-else>{{ fallback }}</span>
  </span>
</template>
