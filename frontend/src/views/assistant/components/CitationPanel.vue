<script setup lang="ts">
import type { CitationItem } from '@/types/assistant'

interface Props {
  citations: CitationItem[]
}

defineProps<Props>()

const emit = defineEmits<{
  jump: [citation: CitationItem]
}>()
</script>

<template>
  <div class="citation-panel">
    <div v-if="citations.length === 0" class="panel-empty">
      回答通过引用校验后，证据会显示在这里，点击可跳转原文页码。
    </div>
    <ul v-else class="citation-list">
      <li v-for="citation in citations" :key="citation.id" class="citation-item">
        <button
          type="button"
          class="citation-link"
          :data-feature="citation.evidenceType === 'RELATION' ? 'agent.relation-citation' : undefined"
          @click="emit('jump', citation)"
        >
          <span class="citation-title">
            {{ citation.evidenceType === 'RELATION'
              ? '关系引用'
              : (citation.paperTitle || `文献 #${citation.paperId}`) }}
          </span>
          <span v-if="citation.evidenceType === 'RELATION'" class="citation-page">
            关系 #{{ citation.relationId ?? '-' }}
          </span>
          <span v-else class="citation-page">第 {{ citation.pageNumber ?? '-' }} 页</span>
          <span v-if="citation.score !== null" class="citation-score">
            相关度 {{ citation.score.toFixed(3) }}
          </span>
        </button>
        <p v-if="citation.evidenceText" class="citation-evidence">{{ citation.evidenceText }}</p>
      </li>
    </ul>
  </div>
</template>

<style scoped>
.citation-panel {
  display: flex;
  flex-direction: column;
  height: 100%;
  overflow-y: auto;
}

.panel-empty {
  padding: var(--space-4);
  font-size: var(--font-size-sm);
  color: var(--color-text-tertiary);
}

.citation-list {
  margin: 0;
  padding: 0;
  list-style: none;
}

.citation-item {
  padding: var(--space-3);
  border-bottom: 1px solid var(--color-border);
}

.citation-link {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
  padding: 0;
  font-size: var(--font-size-sm);
  text-align: left;
  cursor: pointer;
  background: none;
  border: none;
}

.citation-title {
  font-weight: var(--font-weight-bold);
  color: var(--color-primary);
}

.citation-page,
.citation-score {
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.citation-evidence {
  display: -webkit-box;
  margin: var(--space-2) 0 0;
  overflow: hidden;
  font-size: var(--font-size-xs);
  line-height: 1.6;
  color: var(--color-text-secondary);
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 3;
}
</style>
