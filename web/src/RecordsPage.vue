<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { analysisTypes, readRecords, snapshotTime, type AnalysisRecord } from './analysisData'

const records = ref<AnalysisRecord[]>([])
const error = ref('')
onMounted(() => {
  try {
    records.value = readRecords()
  } catch {
    error.value = '当前浏览器无法读取分析记录。'
  }
})
</script>

<template>
  <main class="detail-page">
    <header class="detail-heading">
      <h1>分析记录</h1><p class="original-name">查看在当前浏览器保存的查询、筛选条件和证据。</p>
    </header>
    <p v-if="error" class="status" role="alert">{{ error }}</p>
    <div v-else-if="!records.length">
      <p class="status">还没有保存的分析。运行一次查询后可保存结果。</p>
      <RouterLink class="action-link" to="/assistant">去问数</RouterLink>
    </div>
    <ul v-else class="saved-analyses">
      <li v-for="entry in records" :key="entry.id">
        <p class="metric-note">{{ analysisTypes[entry.request.intent].label }} · {{ entry.scope }} · {{ snapshotTime.format(new Date(entry.savedAt)) }}（北京时间）</p>
        <h2>{{ entry.request.question }}</h2>
        <p>{{ entry.answer.conclusion }}</p>
        <div class="overview-links">
          <RouterLink class="action-link secondary-action" :to="{name:'assistant',query:{record:entry.id}}">恢复查询</RouterLink>
          <RouterLink class="action-link secondary-action" :to="entry.answer.evidence.path">{{ entry.answer.evidence.label }}</RouterLink>
        </div>
      </li>
    </ul>
  </main>
</template>
